package com.baeksuescape.user.service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baeksuescape.user.dto.UserAccount;
import com.baeksuescape.user.mapper.UserAccountMapper;

// FP-258 N-01-3 로그인 확인의 DB 부분 — 계정 조회·행 잠금·실패 횟수 갱신만 자기 트랜잭션에서 하고 결과를 돌려준다.
// 로그·오류 응답은 AuthService.authenticate가 커넥션을 돌려준 뒤 처리한다(잠근 채 로그가 커넥션을 더 기다리면 몰린 요청이 풀을 바닥낸다).
@Service
public class LoginAttemptService {

    // 확인 결과. SUCCESS 말고는 모두 로그인 실패이고, 무엇을 알릴지는 AuthService가 정한다.
    public enum Outcome {
        SUCCESS,
        REJECTED,      // 없는 계정·탈퇴·비밀번호 없는 계정 → 401(횟수 안 셈)
        LOCKED,        // FP-297 잠긴 계정(비밀번호를 확인하지 않음) → 423, 잠금 종류별 안내(횟수 안 셈)
        BLOCKED,       // 5분 제한(관리자 10회 이상이면 30분 제한) 중, 비밀번호와 상관없이 → 429(횟수 안 셈)
        FAILED,        // 틀린 비밀번호, 횟수를 올림 → 401
        TEMP_BLOCKED,  // 이번이 5회째 → 429(5분 제한 시작)
        AUTO_LOCKED,   // 회원의 이번이 10회째 → 잠금(AUTO_FAIL), 423
        ADMIN_BLOCKED  // FP-297 관리자의 10회째와 그 뒤 실패 → 잠그지 않고 429(30분 제한 시작)
    }

    // FP-297 LOGIN_FAIL_COUNT는 NUMBER(2)라 99에서 멈춘다(잠기지 않는 관리자는 계속 셀 수 있다).
    private static final int MAX_STORED_FAILURES = 99;

    // account: 찾은 계정(REJECTED면 없을 수 있음), failures: 이번에 저장한 실패 횟수, blockedMinutes: 제한의 남은 분(또는 이번에 시작한 제한의 분).
    public record Attempt(Outcome outcome, UserAccount account, int failures, long blockedMinutes) {
    }

    private final UserAccountMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public LoginAttemptService(UserAccountMapper userMapper, PasswordEncoder passwordEncoder, Clock clock) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    // 같은 계정 행을 잠근(lockUser, 1차 캐시도 비움) 뒤 다시 읽은 횟수로 판단한다. 동시에 보낸 로그인은 커밋까지 줄을 서므로 횟수가 덜 오르지 않는다(FP-290).
    // 예외를 던지지 않고 결과만 돌려주므로 실패 횟수 갱신은 늘 커밋된다.
    // FP-258 recordSuccess면 비밀번호가 맞은 일반 회원의 성공 처리(실패 횟수 0·마지막 로그인 시각)도 같은 잠금 안에서 한다(성공·실패가 동시에 와도 서로 지우지 않게).
    //   관리자는 2단계 인증을 마친 뒤(recordSuccess(userId)) 성공 처리한다. 간편 로그인 연결은 연결을 저장한 뒤 따로 한다.
    @Transactional
    public Attempt attempt(String loginId, String password, boolean recordSuccess) {
        // FP-258 가입 아이디는 소문자만 받으므로 소문자로 바꿔 조회한다.
        String normalizedLoginId = AccountRules.normalizeLoginId(loginId);
        UserAccount account = userMapper.selectByLoginId(normalizedLoginId);
        if (account == null) return new Attempt(Outcome.REJECTED, null, 0, 0);
        userMapper.lockUser(account.getUserId());
        account = userMapper.selectByLoginId(normalizedLoginId);
        if (account == null || account.isWithdrawn() || account.getPasswordHash() == null) return new Attempt(Outcome.REJECTED, account, 0, 0);
        // FP-297 잠긴 계정은 비밀번호를 확인하지 않고 늘 423이다(맞을 때만 423이면 대입으로 정답을 알아낼 수 있었다).
        if (account.isLocked()) return new Attempt(Outcome.LOCKED, account, account.getLoginFailCount(), 0);
        // FP-258 제한(5분, 관리자 10회 이상은 30분) 중이면 BCrypt를 돌리지 않고 막는다(제한 중 몰린 요청이 잠금을 오래 쥐지 않게).
        LocalDateTime now = LocalDateTime.now(clock);
        long blockedMinutes = remainingBlockMinutes(account, now);
        if (blockedMinutes > 0) return new Attempt(Outcome.BLOCKED, account, account.getLoginFailCount(), blockedMinutes);
        if (passwordEncoder.matches(password, account.getPasswordHash())) {
            if (recordSuccess && !account.isAdmin()) userMapper.updateLoginSuccess(account.getUserId(), now);
            return new Attempt(Outcome.SUCCESS, account, account.getLoginFailCount(), 0);
        }

        int failures = Math.min(account.getLoginFailCount() + 1, MAX_STORED_FAILURES);
        // FP-297 관리자는 10회째부터 잠그지 않고 틀릴 때마다 30분 제한(통합 관리자를 풀 사람이 없어지지 않게).
        if (account.isAdmin() && failures >= AuthService.MAX_LOGIN_FAILURES) {
            userMapper.updateLoginFailure(account.getUserId(), failures, false, now);
            return new Attempt(Outcome.ADMIN_BLOCKED, account, failures, AuthService.ADMIN_BLOCK_MINUTES);
        }
        boolean lock = failures >= AuthService.MAX_LOGIN_FAILURES;
        userMapper.updateLoginFailure(account.getUserId(), failures, lock, now);
        if (lock) return new Attempt(Outcome.AUTO_LOCKED, account, failures, 0);
        if (failures == AuthService.TEMP_BLOCK_FAILURES) return new Attempt(Outcome.TEMP_BLOCKED, account, failures, AuthService.TEMP_BLOCK_MINUTES);
        return new Attempt(Outcome.FAILED, account, failures, 0);
    }

    // FP-258 비밀번호 확인 없이 들어오는 로그인 성공(간편 로그인·관리자 2단계 인증 완료) — 행을 잠그고 다시 읽어, 그사이 잠겼거나 없어졌으면 false.
    // 아니면 같은 잠금 안에서 실패 횟수 0·마지막 로그인 시각을 남긴다. 로그는 부르는 쪽이 이 트랜잭션이 끝난 뒤 남긴다.
    @Transactional
    public boolean recordSuccess(long userId) {
        userMapper.lockUser(userId);
        UserAccount account = userMapper.selectById(userId);
        if (account == null || account.isWithdrawn() || account.isLocked()) return false;
        userMapper.updateLoginSuccess(userId, LocalDateTime.now(clock));
        return true;
    }

    // FP-258 제한의 남은 분(올림). 마지막 실패 시각(LAST_LOGIN_FAIL_AT)부터 잰다. 실패가 정확히 5회면 5분,
    // FP-297 관리자이고 실패가 10회 이상이면 30분. 그 밖이거나 시간이 지났으면 0.
    private static long remainingBlockMinutes(UserAccount account, LocalDateTime now) {
        if (account.getLastLoginFailAt() == null) return 0;
        int minutes;
        if (account.isAdmin() && account.getLoginFailCount() >= AuthService.MAX_LOGIN_FAILURES) minutes = AuthService.ADMIN_BLOCK_MINUTES;
        else if (account.getLoginFailCount() == AuthService.TEMP_BLOCK_FAILURES) minutes = AuthService.TEMP_BLOCK_MINUTES;
        else return 0;
        long seconds = Duration.between(now, account.getLastLoginFailAt().plusMinutes(minutes)).getSeconds();
        if (seconds <= 0) return 0;
        return (seconds + 59) / 60;
    }
}
