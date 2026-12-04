package com.baeksuescape.user.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baeksuescape.global.exception.ApiException;
import com.baeksuescape.global.exception.ErrorResponse.FieldErrorItem;
import com.baeksuescape.global.log.SystemLogService;
import com.baeksuescape.global.util.PiiCrypto;
import com.baeksuescape.global.util.PiiHmac;
import com.baeksuescape.global.util.PiiMasking;
import com.baeksuescape.user.dto.AuthResponses;
import com.baeksuescape.user.dto.MyPageDtos;
import com.baeksuescape.user.dto.UserAccount;
import com.baeksuescape.user.mapper.FinancialInputMapper;
import com.baeksuescape.user.mapper.UserAccountMapper;

// FP-87 N-04 마이페이지(MEM-01~04)와 N-05-1 직군 선택(MEM-05). 로그인한 본인(USER_ID는 토큰에서)만 다룬다.
@Service
public class MyPageService {

    // DIM_WORKER_TYPE 코드(프론트 common/config/jobTypes.js와 같은 값).
    static final Set<String> JOB_TYPES = Set.of("EMPLOYEE", "SELF_EMPLOYED", "FREELANCER");
    // FP-222 MEM-04 새 비밀번호가 지금 비밀번호와 같을 때 문구(프론트 authConstants.js SAME_PASSWORD_MESSAGE와 같음).
    // FP-297 문구는 AuthErrors 한 곳에 두고(비밀번호 찾기 재설정과 함께 씀) 이 이름은 그대로 둔다.
    static final String SAME_PASSWORD_MESSAGE = AuthErrors.SAME_PASSWORD_MESSAGE;
    // FP-222 MEM-08 새 닉네임이 지금 닉네임과 같을 때 문구(프론트 authConstants.js SAME_NICKNAME_MESSAGE와 같음).
    static final String SAME_NICKNAME_MESSAGE = "지금 쓰는 닉네임과 같습니다.";
    // FP-298 N-04-8 지금 직군과 같은 직군으로 바꾸려 할 때 문구.
    static final String SAME_JOB_TYPE_MESSAGE = "지금 직군과 같습니다. 다른 직군을 골라 주세요.";
    // FP-322 MEM-05 입력을 저장한 뒤(또는 평가가 있을 때) 다른 직군으로 바꾸려 할 때 문구.
    static final String JOB_TYPE_LOCKED_MESSAGE = "입력을 저장한 뒤에는 마이페이지 [직군 변경하기]에서 바꿔 주세요.";

    private final UserAccountMapper userMapper;
    private final SystemLogService systemLog;
    private final EmailVerificationService emailVerification;
    private final UserViewFactory userViews;
    private final PasswordEncoder passwordEncoder;
    private final PiiCrypto crypto;
    private final PiiHmac hmac;
    private final Clock clock;
    // FP-299 N-28-1 비밀번호·이메일 변경 로그(트랜잭션이 끝난 뒤 남긴다).
    private final AuthEventLog authLog;
    // FP-322 MEM-05 저장한 입력이 있는지 본다(있으면 직군 변경은 MEM-09로만).
    private final FinancialInputMapper financialInputMapper;

    public MyPageService(UserAccountMapper userMapper, SystemLogService systemLog, EmailVerificationService emailVerification,
            UserViewFactory userViews, PasswordEncoder passwordEncoder, PiiCrypto crypto, PiiHmac hmac, Clock clock, AuthEventLog authLog,
            FinancialInputMapper financialInputMapper) {
        this.userMapper = userMapper;
        this.systemLog = systemLog;
        this.emailVerification = emailVerification;
        this.userViews = userViews;
        this.passwordEncoder = passwordEncoder;
        this.crypto = crypto;
        this.hmac = hmac;
        this.clock = clock;
        this.authLog = authLog;
        this.financialInputMapper = financialInputMapper;
    }

    // MEM-01 내 정보 — 이름·휴대폰·이메일은 가린 값. 휴대폰이 없으면 null, 가입일은 CREATED_AT의 날짜.
    public MyPageDtos.ProfileResponse profile(long userId) {
        UserAccount account = require(userId);
        String joinedAt = account.getCreatedAt() == null ? null : account.getCreatedAt().toLocalDate().toString();
        return new MyPageDtos.ProfileResponse(new MyPageDtos.Profile(
                account.getLoginId(),
                account.getNickname(),
                PiiMasking.name(crypto.decrypt(account.getNameEnc())),
                PiiMasking.phone(crypto.decrypt(account.getPhoneEnc())),
                PiiMasking.email(crypto.decrypt(account.getEmailEnc())),
                joinedAt,
                account.getWorkerTypeCode()));
    }

    // MEM-02 가림 해제 — 로그인한 본인(토큰의 USER_ID)의 원래 이름·휴대폰·이메일을 준다. 화면 [표시]를 누를 때만 부른다.
    // FP-322 내정보 비밀번호 확인을 없애며 비밀번호 확인도 뺐다(본인 토큰만 필요, 비로그인 401·관리자 403은 보안 설정이 막는다).
    public MyPageDtos.UnmaskedResponse unmask(long userId) {
        UserAccount account = require(userId);
        return new MyPageDtos.UnmaskedResponse(new MyPageDtos.UnmaskedProfile(
                crypto.decrypt(account.getNameEnc()),
                formatPhone(crypto.decrypt(account.getPhoneEnc())),
                crypto.decrypt(account.getEmailEnc())));
    }

    // MEM-03 이메일 변경 — 새 이메일의 인증 토큰(CHANGE_EMAIL)을 한 번 쓰고 암호문·HMAC을 함께 바꾼다.
    // FP-299 N-28-1 바꿨으면 트랜잭션이 끝난 뒤 INFO "이메일 변경 (ab***)"을 남긴다(이메일은 넣지 않는다).
    public void changeEmail(long userId, MyPageDtos.EmailChange request) {
        authLog.run(draft -> {
            changeEmailInTransaction(userId, request, draft);
            return null;
        });
    }

    private void changeEmailInTransaction(long userId, MyPageDtos.EmailChange request, AuthEventLog.Draft draft) {
        UserAccount account = require(userId);
        // FP-258 암호문(EMAIL_ENC)도 소문자로 바꾼 값으로 저장한다.
        String email = AccountRules.normalizeEmail(request.email());
        if (!AccountRules.isValidEmail(email)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "이메일 형식이 올바르지 않습니다.",
                    List.of(new FieldErrorItem("email", "이메일 형식이 올바르지 않습니다.")));
        }
        String emailHmac = hmac.email(email);
        if (emailHmac.equals(account.getEmailHmac())) throw new ApiException(HttpStatus.BAD_REQUEST, "SAME_EMAIL", "지금 쓰는 이메일과 같습니다.");
        if (userMapper.countByEmailHmac(emailHmac) > 0) throw AuthErrors.duplicateEmail();
        emailVerification.consume(request.emailVerificationToken(), EmailPurpose.CHANGE_EMAIL, email, null);
        userMapper.updateEmail(userId, crypto.encrypt(email), emailHmac, LocalDateTime.now(clock));
        draft.set(SystemLogService.Type.INFO, AuthEventLog.MEMBER_SOURCE, "이메일 변경 (" + SystemLogService.maskLoginId(account.getLoginId()) + ")", userId);
    }

    // MEM-08 닉네임 변경(FP-222) — 가입과 같은 규칙(AccountRules.nicknameError)을 검사하고, 지금 닉네임과 같으면 400 SAME_NICKNAME,
    // 다른 회원이 쓰면 409 DUPLICATE_NICKNAME이다. 확인과 저장 사이에 다른 요청이 먼저 저장하면 UNIQUE 제약 오류를 같은 409로 바꾼다.
    public void changeNickname(long userId, MyPageDtos.NicknameChange request) {
        UserAccount account = require(userId);
        String nicknameError = AccountRules.nicknameError(request.nickname());
        if (nicknameError != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", nicknameError, List.of(new FieldErrorItem("nickname", nicknameError)));
        }
        String nickname = request.nickname().strip();
        if (nickname.equals(account.getNickname())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SAME_NICKNAME", SAME_NICKNAME_MESSAGE,
                    List.of(new FieldErrorItem("nickname", SAME_NICKNAME_MESSAGE)));
        }
        if (userMapper.countByNickname(nickname) > 0) throw AuthErrors.duplicateNickname();
        try {
            userMapper.updateNickname(userId, nickname, LocalDateTime.now(clock));
        } catch (DuplicateKeyException e) {
            throw AuthErrors.duplicateNickname();
        }
    }

    // MEM-04 비밀번호 변경 — 현재 비밀번호를 확인하고 새 비밀번호 규칙을 검사한다.
    // FP-222 새 비밀번호가 지금 비밀번호와 같으면(BCrypt matches) 400 SAME_PASSWORD로 막는다. 화면 검사를 거치지 않은 요청도 막기 위해서다.
    // FP-299 N-28-1 바꿨으면 AUTH "비밀번호 변경 (ab***)"을 남긴다(한 문장 저장이라 트랜잭션이 없고, 저장이 끝난 뒤 남긴다).
    public void changePassword(long userId, MyPageDtos.PasswordChange request) {
        UserAccount account = require(userId);
        if (!passwordMatches(account, request.currentPassword())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD", "현재 비밀번호가 올바르지 않습니다.");
        }
        // FP-258 64자를 넘으면 길이 안내 문구(가입·재설정과 같음).
        String passwordError = AccountRules.newPasswordError(request.newPassword(), "비밀번호 규칙을 지켜 주세요.");
        if (passwordError != null) throw AuthErrors.invalidField("newPassword", passwordError);
        if (passwordMatches(account, request.newPassword())) throw AuthErrors.samePassword();
        userMapper.updatePassword(userId, passwordEncoder.encode(request.newPassword()), LocalDateTime.now(clock));
        authLog.record(SystemLogService.Type.AUTH, AuthEventLog.MEMBER_SOURCE, "비밀번호 변경 (" + SystemLogService.maskLoginId(account.getLoginId()) + ")", userId);
    }

    // MEM-05 직군 선택(N-05-1) — 비어 있으면 저장하고, 저장한 입력도 평가도 없으면 다른 직군으로 다시 고를 수 있다(데이터 입력 1단계 [이전]).
    // FP-322 입력을 저장했거나 평가가 있으면 409 JOB_TYPE_LOCKED — 그 뒤의 직군 변경은 MEM-09([점수 산출하기] 때 확정)로만 한다.
    // 같은 직군이면 400 SAME_JOB_TYPE, 틀린 값이면 400 INVALID_INPUT. 바꾼 경우 시스템 로그(INFO)에 가린 아이디와 직군 코드만 남긴다.
    // 탈퇴·잠긴 계정은 JWT 필터가 먼저 401로 막고, 관리자는 /api/members/me/**에서 403이다.
    @Transactional
    public AuthResponses.Me selectJobType(long userId, MyPageDtos.JobType request) {
        if (request.jobType() == null || !JOB_TYPES.contains(request.jobType())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "직군을 선택해 주세요.",
                    List.of(new FieldErrorItem("jobType", "직군을 선택해 주세요.")));
        }
        // 같은 회원의 입력 저장(INP-02)도 회원 행을 먼저 잠그므로, 직군 확인과 변경 사이에 다른 직군 기준의 입력이 저장되지 않는다.
        userMapper.lockUser(userId);
        UserAccount account = require(userId);
        String current = account.getWorkerTypeCode();
        if (request.jobType().equals(current)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SAME_JOB_TYPE", SAME_JOB_TYPE_MESSAGE,
                    List.of(new FieldErrorItem("jobType", SAME_JOB_TYPE_MESSAGE)));
        }

        LocalDateTime now = LocalDateTime.now(clock);
        if (current == null) {
            if (userMapper.updateWorkerTypeIfEmpty(userId, request.jobType(), now) == 0) {
                throw new ApiException(HttpStatus.CONFLICT, "JOB_TYPE_ALREADY_SELECTED", "이미 직군이 선택되어 있습니다.");
            }
        } else {
            if (!financialInputMapper.selectSavedBaseMonths(userId).isEmpty() || userMapper.countAssessments(userId) > 0) {
                throw new ApiException(HttpStatus.CONFLICT, "JOB_TYPE_LOCKED", JOB_TYPE_LOCKED_MESSAGE);
            }
            if (userMapper.updateWorkerTypeFrom(userId, current, request.jobType(), now) == 0) {
                throw new ApiException(HttpStatus.CONFLICT, "JOB_TYPE_ALREADY_SELECTED", "이미 직군이 바뀌었습니다. 새로고침해 주세요.");
            }
            systemLog.record(SystemLogService.Type.INFO, "member-service",
                    "직군 변경 " + current + " → " + request.jobType() + " (" + SystemLogService.maskLoginId(account.getLoginId()) + ")", userId);
        }
        return new AuthResponses.Me(userViews.of(require(userId)));
    }

    private UserAccount require(long userId) {
        UserAccount account = userMapper.selectById(userId);
        if (account == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "로그인이 필요합니다.");
        return account;
    }

    // 간편 로그인으로만 가입해 비밀번호가 없는 계정은 비밀번호 확인을 통과하지 못한다.
    private boolean passwordMatches(UserAccount account, String password) {
        return password != null && !password.isEmpty() && account.getPasswordHash() != null
                && passwordEncoder.matches(password, account.getPasswordHash());
    }

    // 숫자만 있는 휴대폰에 하이픈을 넣는다(프론트 mock formatPhone과 같음). 예) 01012345678 → 010-1234-5678. 없으면 null.
    static String formatPhone(String phone) {
        if (phone == null || phone.isEmpty()) return null;
        if (phone.length() < 7) return phone;
        int middleEnd = phone.length() == 11 ? 7 : 6;
        return phone.substring(0, 3) + "-" + phone.substring(3, middleEnd) + "-" + phone.substring(middleEnd);
    }
}
