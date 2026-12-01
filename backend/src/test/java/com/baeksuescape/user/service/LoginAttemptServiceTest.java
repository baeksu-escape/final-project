package com.baeksuescape.user.service;

import static com.baeksuescape.user.service.UserFixtures.CLOCK;
import static com.baeksuescape.user.service.UserFixtures.ENCODER;
import static com.baeksuescape.user.service.UserFixtures.PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.baeksuescape.user.dto.UserAccount;
import com.baeksuescape.user.mapper.UserAccountMapper;

// FP-258 N-01-3 로그인 확인의 DB 부분 — 5분 제한 중에는 BCrypt 전에 막고, 성공 처리는 확인과 같은 행 잠금 안에서 한다(관리자는 2단계 인증 뒤).
// FP-297 잠긴 계정은 비밀번호와 상관없이 LOCKED, 관리자는 10회째부터 잠그지 않고 30분 제한.
// 매퍼는 가짜, 비밀번호 비교는 진짜 BCrypt를 감싼 모의 객체라 호출 횟수를 셀 수 있다.
class LoginAttemptServiceTest {

    private static final long USER_ID = 7L;
    private static final String LOGIN_ID = "member07";

    private UserAccountMapper userMapper;
    private PasswordEncoder encoder;
    private LoginAttemptService service;
    private UserAccount account;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserAccountMapper.class);
        encoder = mock(PasswordEncoder.class);
        given(encoder.matches(anyString(), anyString())).willAnswer(invocation -> ENCODER.matches(invocation.getArgument(0), invocation.getArgument(1)));
        service = new LoginAttemptService(userMapper, encoder, CLOCK);
        account = UserFixtures.user(USER_ID, LOGIN_ID);
        given(userMapper.selectByLoginId(LOGIN_ID)).willAnswer(invocation -> account);
        given(userMapper.selectById(USER_ID)).willAnswer(invocation -> account);
    }

    // 마지막 실패에서 minutesAgo분 지난 5회 실패 계정
    private void blockedSince(int minutesAgo) {
        account.setLoginFailCount(AuthService.TEMP_BLOCK_FAILURES);
        account.setLastLoginFailAt(LocalDateTime.now(CLOCK).minusMinutes(minutesAgo));
    }

    @Test
    void 제한_중이면_비밀번호를_비교하지_않고_BLOCKED이며_횟수를_바꾸지_않는다() {
        blockedSince(1);
        for (String password : new String[] { PASSWORD, "wrongpass1" }) {
            LoginAttemptService.Attempt attempt = service.attempt(LOGIN_ID, password, true);
            assertThat(attempt.outcome()).isEqualTo(LoginAttemptService.Outcome.BLOCKED);
            assertThat(attempt.blockedMinutes()).isEqualTo(4);
        }
        verify(encoder, never()).matches(anyString(), anyString());
        verify(userMapper, never()).updateLoginFailure(anyLong(), anyInt(), anyBoolean(), any());
        verify(userMapper, never()).updateLoginSuccess(anyLong(), any());
    }

    // FP-297 잠긴 계정은 비밀번호를 비교하지 않고 맞든 틀리든 LOCKED(횟수 안 셈) — 맞을 때만 423이면 대입으로 정답을 알아낼 수 있었다.
    @Test
    void 잠긴_계정은_비밀번호를_비교하지_않고_맞든_틀리든_LOCKED() {
        account.setAccountStatusCode(UserAccount.LOCKED);
        account.setLockTypeCode(UserAccount.LOCK_AUTO_FAIL);
        account.setLoginFailCount(AuthService.MAX_LOGIN_FAILURES);
        for (String password : new String[] { "wrongpass1", PASSWORD }) {
            assertThat(service.attempt(LOGIN_ID, password, true).outcome()).isEqualTo(LoginAttemptService.Outcome.LOCKED);
        }
        verify(encoder, never()).matches(anyString(), anyString());
        verify(userMapper, never()).updateLoginFailure(anyLong(), anyInt(), anyBoolean(), any());
        verify(userMapper, never()).updateLoginSuccess(anyLong(), any());
    }

    // FP-297 관리자는 10회째와 그 뒤 실패에도 잠그지 않고 30분 제한(ADMIN_BLOCKED), 제한 중에는 비밀번호를 비교하지 않는다.
    @Test
    void 관리자는_10회째와_11회째_실패에도_잠그지_않고_30분_제한() {
        account.setRoleCode(UserAccount.ROLE_ADMIN);
        account.setLoginFailCount(AuthService.MAX_LOGIN_FAILURES - 1);
        LoginAttemptService.Attempt tenth = service.attempt(LOGIN_ID, "wrongpass1", true);
        assertThat(tenth.outcome()).isEqualTo(LoginAttemptService.Outcome.ADMIN_BLOCKED);
        assertThat(tenth.failures()).isEqualTo(10);
        assertThat(tenth.blockedMinutes()).isEqualTo(AuthService.ADMIN_BLOCK_MINUTES);
        verify(userMapper).updateLoginFailure(eq(USER_ID), eq(10), eq(false), any());

        // 10회째 실패 1분 뒤: 30분 제한 중이라 맞는 비밀번호도 비교하지 않고 BLOCKED(남은 29분)
        account.setLoginFailCount(10);
        account.setLastLoginFailAt(LocalDateTime.now(CLOCK).minusMinutes(1));
        LoginAttemptService.Attempt blocked = service.attempt(LOGIN_ID, PASSWORD, true);
        assertThat(blocked.outcome()).isEqualTo(LoginAttemptService.Outcome.BLOCKED);
        assertThat(blocked.blockedMinutes()).isEqualTo(29);
        verify(encoder, times(1)).matches(anyString(), anyString());

        // 30분이 지나 다시 틀리면 11회째, 이번에도 잠그지 않고 30분 제한
        account.setLastLoginFailAt(LocalDateTime.now(CLOCK).minusMinutes(AuthService.ADMIN_BLOCK_MINUTES));
        LoginAttemptService.Attempt eleventh = service.attempt(LOGIN_ID, "wrongpass1", true);
        assertThat(eleventh.outcome()).isEqualTo(LoginAttemptService.Outcome.ADMIN_BLOCKED);
        assertThat(eleventh.failures()).isEqualTo(11);
        verify(userMapper).updateLoginFailure(eq(USER_ID), eq(11), eq(false), any());
        verify(userMapper, never()).updateLoginFailure(anyLong(), anyInt(), eq(true), any());
    }

    @Test
    void 관리자_실패_횟수는_DB_열_범위인_99에서_멈춘다() {
        account.setRoleCode(UserAccount.ROLE_ADMIN);
        account.setLoginFailCount(99);
        assertThat(service.attempt(LOGIN_ID, "wrongpass1", true).outcome()).isEqualTo(LoginAttemptService.Outcome.ADMIN_BLOCKED);
        verify(userMapper).updateLoginFailure(eq(USER_ID), eq(99), eq(false), any());
    }

    // 회원 규칙은 그대로: 10회째면 잠근다(AUTO_LOCKED, 잠금 종류는 매퍼가 AUTO_FAIL로 남긴다).
    @Test
    void 회원은_10회째_실패면_잠근다() {
        account.setLoginFailCount(AuthService.MAX_LOGIN_FAILURES - 1);
        assertThat(service.attempt(LOGIN_ID, "wrongpass1", true).outcome()).isEqualTo(LoginAttemptService.Outcome.AUTO_LOCKED);
        verify(userMapper).updateLoginFailure(eq(USER_ID), eq(10), eq(true), any());
    }

    @Test
    void 제한이_끝난_뒤에는_비밀번호를_비교한다() {
        blockedSince(5);
        assertThat(service.attempt(LOGIN_ID, "wrongpass1", true).outcome()).isEqualTo(LoginAttemptService.Outcome.FAILED);
        verify(encoder).matches(anyString(), anyString());
    }

    @Test
    void 일반_회원_성공은_행을_잠근_뒤_같은_트랜잭션에서_실패_횟수를_0으로_만든다() {
        account.setLoginFailCount(9);
        LoginAttemptService.Attempt attempt = service.attempt(LOGIN_ID, PASSWORD, true);

        assertThat(attempt.outcome()).isEqualTo(LoginAttemptService.Outcome.SUCCESS);
        InOrder order = inOrder(userMapper);
        order.verify(userMapper).lockUser(USER_ID);
        order.verify(userMapper).updateLoginSuccess(eq(USER_ID), eq(LocalDateTime.now(CLOCK)));
    }

    @Test
    void 관리자와_성공_처리를_뒤로_미룬_확인은_attempt에서_초기화하지_않는다() {
        assertThat(service.attempt(LOGIN_ID, PASSWORD, false).outcome()).isEqualTo(LoginAttemptService.Outcome.SUCCESS);
        account.setRoleCode(UserAccount.ROLE_ADMIN);
        assertThat(service.attempt(LOGIN_ID, PASSWORD, true).outcome()).isEqualTo(LoginAttemptService.Outcome.SUCCESS);
        verify(userMapper, never()).updateLoginSuccess(anyLong(), any());
    }

    @Test
    void recordSuccess는_잠근_뒤_다시_읽어_잠겼으면_false이고_아니면_초기화한다() {
        assertThat(service.recordSuccess(USER_ID)).isTrue();
        InOrder order = inOrder(userMapper);
        order.verify(userMapper).lockUser(USER_ID);
        order.verify(userMapper).selectById(USER_ID);
        order.verify(userMapper).updateLoginSuccess(eq(USER_ID), any());

        account.setAccountStatusCode(UserAccount.LOCKED);
        assertThat(service.recordSuccess(USER_ID)).isFalse();
        verify(userMapper).updateLoginSuccess(eq(USER_ID), any());
    }
}
