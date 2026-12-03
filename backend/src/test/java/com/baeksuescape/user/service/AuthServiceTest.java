package com.baeksuescape.user.service;

import static com.baeksuescape.user.service.UserFixtures.CLOCK;
import static com.baeksuescape.user.service.UserFixtures.CRYPTO;
import static com.baeksuescape.user.service.UserFixtures.ENCODER;
import static com.baeksuescape.user.service.UserFixtures.HMAC;
import static com.baeksuescape.user.service.UserFixtures.PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionOperations;

import com.baeksuescape.admin.service.AdminAuthService;
import com.baeksuescape.global.TestKeys;
import com.baeksuescape.global.exception.ApiException;
import com.baeksuescape.global.exception.ErrorResponse.FieldErrorItem;
import com.baeksuescape.global.log.SystemLogMapper;
import com.baeksuescape.global.log.SystemLogService;
import com.baeksuescape.global.security.JwtTokenProvider;
import com.baeksuescape.notification.service.NotificationService;
import com.baeksuescape.user.dto.AuthRequests;
import com.baeksuescape.user.dto.AuthResponses;
import com.baeksuescape.user.dto.UserAccount;
import com.baeksuescape.user.mapper.UserAccountMapper;
import com.baeksuescape.user.mapper.UserConsentMapper;
import com.baeksuescape.user.mapper.UserSocialAccountMapper;
import com.baeksuescape.user.service.social.DevSocialStore;

// FP-87 AuthService — 로그인 잠금·관리자 차단, 가입 검사·중복·동의, 아이디 찾기, 비밀번호 재설정. DB는 mock으로 대신한다.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthServiceTest {

    @Mock
    private UserAccountMapper userMapper;
    @Mock
    private UserConsentMapper consentMapper;
    @Mock
    private UserSocialAccountMapper socialMapper;
    @Mock
    private EmailVerificationService emailVerification;
    @Mock
    private PhoneVerificationService phoneVerification;
    @Mock
    private AdminAuthService adminAuth;
    @Mock
    private SystemLogMapper systemLogMapper;
    @Mock
    private NotificationService notificationService;

    private final JwtTokenProvider tokenProvider = new JwtTokenProvider(TestKeys.properties());
    private final DevSocialStore socialStore = new DevSocialStore(CLOCK);
    private AuthService service;

    @BeforeEach
    void setUp() {
        service = new AuthService(userMapper, consentMapper, socialMapper, emailVerification, phoneVerification, socialStore,
                new UserViewFactory(userMapper, CRYPTO), tokenProvider, ENCODER, CRYPTO, HMAC, CLOCK, adminAuth,
                new SystemLogService(systemLogMapper, TransactionOperations.withoutTransaction(), CLOCK),
                new LoginAttemptService(userMapper, ENCODER, CLOCK), notificationService, new AuthEventLog(new SystemLogService(systemLogMapper, TransactionOperations.withoutTransaction(), CLOCK), TransactionOperations.withoutTransaction()));
        // FP-297 재설정 SQL은 기본으로 1행을 바꾼다(0행이면 예외 — 0행 시험은 따로 0을 준다).
        given(userMapper.updatePasswordAndUnlock(anyLong(), anyString(), any())).willReturn(1);
    }

    // FP-299 실제 트랜잭션 틀(TransactionTemplate)을 쓰는 AuthEventLog로 만든 서비스 — 트랜잭션 관리자는 mock이라 시작·커밋·되돌림 호출을 볼 수 있다.
    private AuthService serviceWithTransaction(PlatformTransactionManager transactionManager) {
        return new AuthService(userMapper, consentMapper, socialMapper, emailVerification, phoneVerification, socialStore,
                new UserViewFactory(userMapper, CRYPTO), tokenProvider, ENCODER, CRYPTO, HMAC, CLOCK, adminAuth,
                new SystemLogService(systemLogMapper, TransactionOperations.withoutTransaction(), CLOCK),
                new LoginAttemptService(userMapper, ENCODER, CLOCK), notificationService,
                new AuthEventLog(new SystemLogService(systemLogMapper, TransactionOperations.withoutTransaction(), CLOCK), transactionManager));
    }

    private static String codeOf(Runnable action) {
        try {
            action.run();
        } catch (ApiException e) {
            return e.getStatus().value() + " " + e.getCode();
        }
        return "no error";
    }

    // ---- AUTH-01 로그인 ----

    @Test
    void 로그인_성공하면_토큰과_가린_이름을_주고_실패_횟수를_비운다() {
        UserAccount account = UserFixtures.user(7L, "employee");
        account.setLoginFailCount(3);
        given(userMapper.selectByLoginId("employee")).willReturn(account);
        given(userMapper.countScoredAssessments(7L)).willReturn(1);

        AuthResponses.Login result = (AuthResponses.Login) service.login(new AuthRequests.Login("employee", PASSWORD));

        assertThat(tokenProvider.parse(result.accessToken())).isPresent();
        assertThat(result.user()).isEqualTo(new AuthResponses.UserView(7L, "홍*동", "ROLE_USER", "EMPLOYEE", true));
        assertThat(result.devMode()).isNull();
        verify(userMapper).updateLoginSuccess(eq(7L), any());
        // FP-258 성공 처리는 확인과 같은 행 잠금 안에서 한 번만 한다(잠금을 푼 뒤 다시 0으로 만들지 않는다).
        InOrder order = inOrder(userMapper);
        order.verify(userMapper).lockUser(7L);
        order.verify(userMapper).updateLoginSuccess(eq(7L), any());
    }

    // FP-258 로그인 아이디는 앞뒤 공백을 빼고 소문자로 바꿔 조회한다(시드 demo_employee처럼 밑줄이 있는 아이디 포함).
    @Test
    void 로그인_아이디는_대문자로_입력해도_소문자로_조회한다() {
        given(userMapper.selectByLoginId("demo_employee")).willReturn(UserFixtures.user(7L, "demo_employee"));
        AuthResponses.Login result = (AuthResponses.Login) service.login(new AuthRequests.Login(" Demo_Employee ", PASSWORD));
        assertThat(tokenProvider.parse(result.accessToken())).isPresent();
        // FP-258 행을 잠근 뒤 한 번 더 읽으므로 두 번 모두 소문자 아이디로 조회한다.
        verify(userMapper, org.mockito.Mockito.times(2)).selectByLoginId("demo_employee");
        verify(userMapper, never()).selectByLoginId(" Demo_Employee ");
    }

    @Test
    void 비밀번호가_틀리면_401이고_실패_횟수를_올린다() {
        given(userMapper.selectByLoginId("employee")).willReturn(UserFixtures.user(7L, "employee"));
        assertThat(codeOf(() -> service.login(new AuthRequests.Login("employee", "wrong1234")))).isEqualTo("401 LOGIN_FAILED");
        verify(userMapper).updateLoginFailure(eq(7L), eq(1), eq(false), any());
    }

    // FP-258 단계적 제한 — 5회째 실패하면 429(5분), 제한 중에는 맞는 비밀번호도 429이고 횟수를 올리지 않는다.
    @Test
    void 다섯_번째로_틀리면_5분_제한_429이고_잠그지_않는다() {
        UserAccount account = UserFixtures.user(7L, "employee");
        account.setLoginFailCount(4);
        given(userMapper.selectByLoginId("employee")).willReturn(account);
        assertThatThrownBy(() -> service.login(new AuthRequests.Login("employee", "wrong1234")))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(429);
                    assertThat(e.getCode()).isEqualTo("LOGIN_TEMPORARILY_BLOCKED");
                    assertThat(e.getMessage()).contains("5분");
                });
        verify(userMapper).updateLoginFailure(eq(7L), eq(5), eq(false), any());
    }

    // FP-290 동시 로그인 순서 재현 — 잠그기 전에 읽은 횟수(3회)는 다른 요청이 그사이 올렸을 수 있다.
    // 행을 잠근(lockUser) 뒤 다시 읽은 횟수(앞선 요청이 커밋한 4회)에 1을 더해 5회째 429가 되어야 한다(예전에는 3+1=4로 덜 올라갔다).
    @Test
    void 동시에_보낸_실패는_행을_잠근_뒤_다시_읽은_횟수로_센다() {
        UserAccount readBeforeLock = UserFixtures.user(7L, "employee");
        readBeforeLock.setLoginFailCount(3);
        UserAccount readAfterLock = UserFixtures.user(7L, "employee");
        readAfterLock.setLoginFailCount(4);
        given(userMapper.selectByLoginId("employee")).willReturn(readBeforeLock, readAfterLock);

        assertThat(codeOf(() -> service.login(new AuthRequests.Login("employee", "wrong1234")))).isEqualTo("429 LOGIN_TEMPORARILY_BLOCKED");
        InOrder order = inOrder(userMapper);
        order.verify(userMapper).selectByLoginId("employee");
        order.verify(userMapper).lockUser(7L);
        order.verify(userMapper).selectByLoginId("employee");
        order.verify(userMapper).updateLoginFailure(eq(7L), eq(5), eq(false), any());
    }

    // FP-258 앞선 요청이 5회째로 제한을 건 뒤 잠금이 풀린 요청은, 다시 읽은 값으로 제한 중임을 알고 횟수를 올리지 않는다.
    @Test
    void 잠금을_기다린_요청은_앞선_요청이_건_5분_제한을_보고_횟수를_올리지_않는다() {
        UserAccount readBeforeLock = UserFixtures.user(7L, "employee");
        readBeforeLock.setLoginFailCount(4);
        UserAccount readAfterLock = UserFixtures.user(7L, "employee");
        readAfterLock.setLoginFailCount(5);
        readAfterLock.setLastLoginFailAt(java.time.LocalDateTime.now(CLOCK));
        given(userMapper.selectByLoginId("employee")).willReturn(readBeforeLock, readAfterLock);

        assertThat(codeOf(() -> service.login(new AuthRequests.Login("employee", "wrong1234")))).isEqualTo("429 LOGIN_TEMPORARILY_BLOCKED");
        verify(userMapper, never()).updateLoginFailure(anyLong(), anyInt(), anyBoolean(), any());
    }

    @Test
    void 제한_중에는_맞는_비밀번호도_429이고_횟수를_올리지_않으며_남은_분을_올림해_알린다() {
        UserAccount account = UserFixtures.user(7L, "employee");
        account.setLoginFailCount(5);
        account.setLastLoginFailAt(java.time.LocalDateTime.now(CLOCK).minusSeconds(61));
        given(userMapper.selectByLoginId("employee")).willReturn(account);

        assertThatThrownBy(() -> service.login(new AuthRequests.Login("employee", PASSWORD)))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("LOGIN_TEMPORARILY_BLOCKED");
                    assertThat(e.getMessage()).contains("4분");
                });
        assertThat(codeOf(() -> service.login(new AuthRequests.Login("employee", "wrong1234")))).isEqualTo("429 LOGIN_TEMPORARILY_BLOCKED");
        verify(userMapper, never()).updateLoginFailure(anyLong(), anyInt(), anyBoolean(), any());
        verify(userMapper, never()).updateLoginSuccess(anyLong(), any());
    }

    @Test
    void 제한이_끝나면_맞는_비밀번호로_로그인되고_틀리면_6회째는_401() {
        UserAccount account = UserFixtures.user(7L, "employee");
        account.setLoginFailCount(5);
        account.setLastLoginFailAt(java.time.LocalDateTime.now(CLOCK).minusMinutes(5));
        given(userMapper.selectByLoginId("employee")).willReturn(account);

        assertThat(codeOf(() -> service.login(new AuthRequests.Login("employee", "wrong1234")))).isEqualTo("401 LOGIN_FAILED");
        verify(userMapper).updateLoginFailure(eq(7L), eq(6), eq(false), any());
        assertThat(codeOf(() -> service.login(new AuthRequests.Login("employee", PASSWORD)))).isEqualTo("no error");
    }

    // FP-258 5분 제한은 마지막 실패 시각으로만 잰다. 닉네임·이메일 변경으로 UPDATED_AT이 바뀌어도 늘어나거나 다시 시작되지 않는다.
    @Test
    void 다섯_번_실패_뒤_다른_정보를_고쳐도_제한은_마지막_실패_5분_뒤에_끝난다() {
        java.time.LocalDateTime now = java.time.LocalDateTime.now(CLOCK);
        UserAccount changedAfterFailure = UserFixtures.user(7L, "employee");
        changedAfterFailure.setLoginFailCount(5);
        changedAfterFailure.setLastLoginFailAt(now.minusMinutes(5));
        changedAfterFailure.setUpdatedAt(now); // 방금 닉네임을 바꿈
        given(userMapper.selectByLoginId("employee")).willReturn(changedAfterFailure);
        assertThat(codeOf(() -> service.login(new AuthRequests.Login("employee", PASSWORD)))).isEqualTo("no error");

        UserAccount recentFailure = UserFixtures.user(8L, "seconduser");
        recentFailure.setLoginFailCount(5);
        recentFailure.setLastLoginFailAt(now.minusSeconds(61));
        recentFailure.setUpdatedAt(now.minusDays(1));
        given(userMapper.selectByLoginId("seconduser")).willReturn(recentFailure);
        assertThatThrownBy(() -> service.login(new AuthRequests.Login("seconduser", PASSWORD)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).contains("4분"));
    }

    @Test
    void 열_번째로_틀리면_잠그고_423() {
        UserAccount account = UserFixtures.user(7L, "employee");
        account.setLoginFailCount(9);
        given(userMapper.selectByLoginId("employee")).willReturn(account);
        assertThat(codeOf(() -> service.login(new AuthRequests.Login("employee", "wrong1234")))).isEqualTo("423 ACCOUNT_LOCKED");
        verify(userMapper).updateLoginFailure(eq(7L), eq(10), eq(true), any());
    }

    // FP-297 잠긴 계정은 비밀번호와 상관없이 423(횟수 안 셈). 10회 실패 잠금(AUTO_FAIL)은 비밀번호 찾기 안내(ACCOUNT_LOCKED).
    @Test
    void 잠긴_계정은_비밀번호가_틀려도_423_ACCOUNT_LOCKED() {
        UserAccount locked = UserFixtures.account(8L, "locked", UserAccount.ROLE_USER, UserAccount.LOCKED);
        locked.setLockTypeCode(UserAccount.LOCK_AUTO_FAIL);
        given(userMapper.selectByLoginId("locked")).willReturn(locked);
        assertThat(codeOf(() -> service.login(new AuthRequests.Login("locked", PASSWORD)))).isEqualTo("423 ACCOUNT_LOCKED");
        assertThat(codeOf(() -> service.login(new AuthRequests.Login("locked", "wrong1234")))).isEqualTo("423 ACCOUNT_LOCKED");
        verify(userMapper, never()).updateLoginFailure(anyLong(), anyInt(), anyBoolean(), any());
        verify(userMapper, never()).updateLoginSuccess(anyLong(), any());
    }

    // FP-297 관리자가 잠근 회원(ADMIN)은 재설정으로 풀 수 없어 관리자에게 문의 안내(423 ACCOUNT_LOCKED_BY_ADMIN), 비밀번호와 상관없다.
    @Test
    void 관리자가_잠근_회원은_423_ACCOUNT_LOCKED_BY_ADMIN과_관리자_문의_안내() {
        UserAccount locked = UserFixtures.account(8L, "locked", UserAccount.ROLE_USER, UserAccount.LOCKED);
        locked.setLockTypeCode(UserAccount.LOCK_ADMIN);
        given(userMapper.selectByLoginId("locked")).willReturn(locked);
        for (String password : new String[] { PASSWORD, "wrong1234" }) {
            assertThatThrownBy(() -> service.login(new AuthRequests.Login("locked", password)))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.getStatus().value()).isEqualTo(423);
                        assertThat(e.getCode()).isEqualTo("ACCOUNT_LOCKED_BY_ADMIN");
                        assertThat(e.getMessage()).isEqualTo("관리자가 잠근 계정입니다. 관리자에게 문의해 주세요.");
                    });
        }
    }

    // FP-258 관리자는 비밀번호 찾기로 잠금을 풀 수 없어 관리자 안내(423 ADMIN_ACCOUNT_LOCKED)다. FP-297 비밀번호가 틀려도 같다.
    @Test
    void 잠긴_관리자는_비밀번호와_상관없이_423_ADMIN_ACCOUNT_LOCKED() {
        given(userMapper.selectByLoginId("admin")).willReturn(UserFixtures.account(1L, "admin", UserAccount.ROLE_ADMIN, UserAccount.LOCKED));
        for (String password : new String[] { PASSWORD, "wrong1234" }) {
            assertThatThrownBy(() -> service.login(new AuthRequests.Login("admin", password)))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.getStatus().value()).isEqualTo(423);
                        assertThat(e.getCode()).isEqualTo("ADMIN_ACCOUNT_LOCKED");
                        assertThat(e.getMessage()).isEqualTo("잠긴 관리자 계정입니다. 다른 관리자에게 잠금 해제를 요청해 주세요.");
                    });
        }
        verify(adminAuth, never()).startLogin(any());
        verify(userMapper, never()).updateLoginFailure(anyLong(), anyInt(), anyBoolean(), any());
    }

    // FP-297 관리자는 10회째·11회째 실패에도 잠그지 않고 30분 제한(429 LOGIN_TEMPORARILY_BLOCKED "30분 뒤"), 로그도 30분 제한으로 남긴다.
    @Test
    void 관리자는_10회째와_11회째_실패에도_잠기지_않고_429_30분() {
        UserAccount admin = UserFixtures.account(1L, "admin", UserAccount.ROLE_ADMIN, UserAccount.ACTIVE);
        given(userMapper.selectByLoginId("admin")).willReturn(admin);
        for (int before : new int[] { 9, 10 }) {
            admin.setLoginFailCount(before);
            admin.setLastLoginFailAt(java.time.LocalDateTime.now(CLOCK).minusMinutes(AuthService.ADMIN_BLOCK_MINUTES));
            assertThatThrownBy(() -> service.login(new AuthRequests.Login("admin", "wrong1234")))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.getStatus().value()).isEqualTo(429);
                        assertThat(e.getCode()).isEqualTo("LOGIN_TEMPORARILY_BLOCKED");
                        assertThat(e.getMessage()).contains("30분");
                    });
            verify(userMapper).updateLoginFailure(eq(1L), eq(before + 1), eq(false), any());
        }
        verify(systemLogMapper).insertLog(eq("WARN"), eq("auth-service"), eq("관리자 로그인 10회 실패로 30분 제한 (ad***)"), eq(1L), any());
        verify(systemLogMapper).insertLog(eq("WARN"), eq("auth-service"), eq("관리자 로그인 11회 실패로 30분 제한 (ad***)"), eq(1L), any());
        verify(userMapper, never()).updateLoginFailure(anyLong(), anyInt(), eq(true), any());
        verify(adminAuth, never()).startLogin(any());
    }

    // FP-80 관리자는 비밀번호가 맞아도 토큰을 주지 않고 2단계 인증 대기 응답(AdminAuthService.startLogin)으로 넘어간다.
    @Test
    void 관리자는_비밀번호가_맞아도_토큰_없이_2단계_인증으로_넘어간다() {
        UserAccount admin = UserFixtures.account(1L, "admin", UserAccount.ROLE_ADMIN, UserAccount.ACTIVE);
        given(userMapper.selectByLoginId("admin")).willReturn(admin);
        given(adminAuth.startLogin(admin)).willReturn(new AuthResponses.AdminChallenge(true, "challenge-1", "ad***@example.com"));

        AuthResponses.LoginResult result = service.login(new AuthRequests.Login("admin", PASSWORD));

        assertThat(result).isEqualTo(new AuthResponses.AdminChallenge(true, "challenge-1", "ad***@example.com"));
        verify(userMapper, never()).updateLoginSuccess(anyLong(), any());
    }

    // FP-80 N-28-1 로그인 성공(AUTH)·실패 n/10회(WARN)·5분 제한(WARN, FP-258)·자동 잠금(WARN)을 남긴다. 아이디는 앞 2자 + *** 만.
    @Test
    void 로그인_성공_실패_제한_자동_잠금을_시스템_로그에_가린_아이디로_남긴다() {
        UserAccount account = UserFixtures.user(7L, "employee");
        given(userMapper.selectByLoginId("employee")).willReturn(account);
        service.login(new AuthRequests.Login("employee", PASSWORD));
        verify(systemLogMapper).insertLog(eq("AUTH"), eq("auth-service"), eq("로그인 성공 (em***)"), eq(7L), any());

        account.setLoginFailCount(4);
        assertThat(codeOf(() -> service.login(new AuthRequests.Login("employee", "wrong1234")))).isEqualTo("429 LOGIN_TEMPORARILY_BLOCKED");
        verify(systemLogMapper).insertLog(eq("WARN"), eq("auth-service"), eq("로그인 실패 5/10회 (em***)"), eq(7L), any());
        verify(systemLogMapper).insertLog(eq("WARN"), eq("auth-service"), eq("로그인 5회 실패로 5분 제한 (em***)"), eq(7L), any());

        account.setLoginFailCount(9);
        assertThat(codeOf(() -> service.login(new AuthRequests.Login("employee", "wrong1234")))).isEqualTo("423 ACCOUNT_LOCKED");
        verify(systemLogMapper).insertLog(eq("WARN"), eq("auth-service"), eq("로그인 실패 10/10회 (em***)"), eq(7L), any());
        verify(systemLogMapper).insertLog(eq("WARN"), eq("auth-service"), eq("로그인 10회 실패로 계정 자동 잠금 (em***)"), eq(7L), any());
    }

    // ---- FP-295 10회 실패 잠금 알림 메일 ----

    // 알림 메일을 보내는 서비스(발송기는 mock). 시스템 로그는 기본 서비스와 같은 mapper에 남는다.
    private AuthService serviceWithLockMail(com.baeksuescape.user.service.email.EmailCodeSender lockMail) {
        SystemLogService logs = new SystemLogService(systemLogMapper, TransactionOperations.withoutTransaction(), CLOCK);
        return new AuthService(userMapper, consentMapper, socialMapper, emailVerification, phoneVerification, socialStore,
                new UserViewFactory(userMapper, CRYPTO), tokenProvider, ENCODER, CRYPTO, HMAC, CLOCK, adminAuth, logs,
                new LoginAttemptService(userMapper, ENCODER, CLOCK), notificationService, new AuthEventLog(logs, TransactionOperations.withoutTransaction()),
                new AccountLockNotifier(lockMail, CRYPTO, logs));
    }

    // 10회째 실패로 잠기는 순간 한 번만 본인 주소로 알림. 그다음 시도(이미 잠김, LOCKED)는 423이어도 다시 보내지 않는다.
    @Test
    void 열_번째로_틀려_잠기는_순간_한_번만_잠금_알림_메일을_보낸다() {
        com.baeksuescape.user.service.email.EmailCodeSender lockMail = mock(com.baeksuescape.user.service.email.EmailCodeSender.class);
        AuthService withMail = serviceWithLockMail(lockMail);
        UserAccount account = UserFixtures.user(7L, "employee");
        account.setLoginFailCount(9);
        given(userMapper.selectByLoginId("employee")).willReturn(account);
        assertThat(codeOf(() -> withMail.login(new AuthRequests.Login("employee", "wrong1234")))).isEqualTo("423 ACCOUNT_LOCKED");
        verify(userMapper).updateLoginFailure(eq(7L), eq(10), eq(true), any());
        verify(lockMail).sendAccountLocked("employee@example.com");

        UserAccount locked = UserFixtures.account(7L, "employee", UserAccount.ROLE_USER, UserAccount.LOCKED);
        locked.setLockTypeCode(UserAccount.LOCK_AUTO_FAIL);
        locked.setLoginFailCount(10);
        given(userMapper.selectByLoginId("employee")).willReturn(locked);
        assertThat(codeOf(() -> withMail.login(new AuthRequests.Login("employee", "wrong1234")))).isEqualTo("423 ACCOUNT_LOCKED");
        assertThat(codeOf(() -> withMail.login(new AuthRequests.Login("employee", PASSWORD)))).isEqualTo("423 ACCOUNT_LOCKED");
        verify(lockMail).sendAccountLocked(anyString());
    }

    // 관리자는 10회째에도 잠기지 않으므로(429 30분) 알림을 보내지 않는다. 9회째 이하 실패에도 보내지 않는다.
    @Test
    void 관리자_10회_실패와_잠기기_전_실패에는_알림_메일이_없다() {
        com.baeksuescape.user.service.email.EmailCodeSender lockMail = mock(com.baeksuescape.user.service.email.EmailCodeSender.class);
        AuthService withMail = serviceWithLockMail(lockMail);
        UserAccount admin = UserFixtures.account(1L, "admin01", UserAccount.ROLE_ADMIN, UserAccount.ACTIVE);
        admin.setLoginFailCount(9);
        given(userMapper.selectByLoginId("admin01")).willReturn(admin);
        assertThat(codeOf(() -> withMail.login(new AuthRequests.Login("admin01", "wrong1234")))).isEqualTo("429 LOGIN_TEMPORARILY_BLOCKED");

        UserAccount member = UserFixtures.user(7L, "employee");
        member.setLoginFailCount(7);
        given(userMapper.selectByLoginId("employee")).willReturn(member);
        assertThat(codeOf(() -> withMail.login(new AuthRequests.Login("employee", "wrong1234")))).isEqualTo("401 LOGIN_FAILED");
        verify(lockMail, never()).sendAccountLocked(anyString());
    }

    // 알림 발송이 실패해도 로그인 응답(423)과 잠금은 그대로고, 시스템 로그에 주소 없는 WARN만 더한다.
    @Test
    void 잠금_알림_발송이_실패해도_423과_잠금은_그대로다() {
        com.baeksuescape.user.service.email.EmailCodeSender lockMail = mock(com.baeksuescape.user.service.email.EmailCodeSender.class);
        willThrow(AuthErrors.emailSendFailed()).given(lockMail).sendAccountLocked(anyString());
        AuthService withMail = serviceWithLockMail(lockMail);
        UserAccount account = UserFixtures.user(7L, "employee");
        account.setLoginFailCount(9);
        given(userMapper.selectByLoginId("employee")).willReturn(account);

        assertThat(codeOf(() -> withMail.login(new AuthRequests.Login("employee", "wrong1234")))).isEqualTo("423 ACCOUNT_LOCKED");
        verify(userMapper).updateLoginFailure(eq(7L), eq(10), eq(true), any());
        assertThat(SystemLogAssertions.lines(systemLogMapper)).containsExactly(
                "WARN|로그인 실패 10/10회 (em***)|7",
                "WARN|로그인 10회 실패로 계정 자동 잠금 (em***)|7",
                "WARN|잠금 알림 메일 발송 실패 (em***)|7");
        SystemLogAssertions.assertNoPersonalData(systemLogMapper, "employee@example.com", "@");
    }

    // FP-80 시스템 로그 저장이 실패해도 로그인은 성공한다(별도 트랜잭션, 예외를 삼키고 앱 로그에 경고만).
    @Test
    void 시스템_로그_저장이_실패해도_로그인은_성공한다() {
        given(userMapper.selectByLoginId("employee")).willReturn(UserFixtures.user(7L, "employee"));
        given(systemLogMapper.insertLog(anyString(), anyString(), anyString(), any(), any())).willThrow(new IllegalStateException("db down"));

        AuthResponses.Login result = (AuthResponses.Login) service.login(new AuthRequests.Login("employee", PASSWORD));

        assertThat(result.accessToken()).isNotBlank();
        verify(userMapper).updateLoginSuccess(eq(7L), any());
    }

    @Test
    void 없는_계정과_탈퇴_회원과_비밀번호_없는_계정은_같은_401() {
        UserAccount withdrawn = UserFixtures.account(9L, "wd_9", UserAccount.ROLE_USER, UserAccount.WITHDRAWN);
        UserAccount noPassword = UserFixtures.user(10L, "socialonly");
        noPassword.setPasswordHash(null);
        given(userMapper.selectByLoginId("wd_9")).willReturn(withdrawn);
        given(userMapper.selectByLoginId("socialonly")).willReturn(noPassword);
        assertThat(codeOf(() -> service.login(new AuthRequests.Login("nobody", PASSWORD)))).isEqualTo("401 LOGIN_FAILED");
        assertThat(codeOf(() -> service.login(new AuthRequests.Login("wd_9", PASSWORD)))).isEqualTo("401 LOGIN_FAILED");
        assertThat(codeOf(() -> service.login(new AuthRequests.Login("socialonly", PASSWORD)))).isEqualTo("401 LOGIN_FAILED");
    }

    @Test
    void 관리자의_사용자_정보에는_hasScore가_없다() {
        AuthResponses.UserView view = new UserViewFactory(userMapper, CRYPTO)
                .of(UserFixtures.account(1L, "admin", UserAccount.ROLE_ADMIN, UserAccount.ACTIVE));
        assertThat(view.hasScore()).isNull();
    }

    // ---- AUTH-06 가입 ----

    // 11/18 1차 시연 후속: 휴대폰이 필수가 되어 기본 가입 요청은 인증받은 휴대폰 번호와 휴대폰 인증 토큰을 함께 보낸다.
    private static final String PHONE = "010-1234-5678";
    private static final String PHONE_TOKEN = "phone-token";

    private static AuthRequests.Signup signup(String nickname, Integer birthYear, String phone, Boolean agree, String socialLinkKey) {
        return signup("홍길동", nickname, birthYear, phone, agree, socialLinkKey, PHONE_TOKEN);
    }

    private static AuthRequests.Signup signup(String name, String nickname, Integer birthYear, String phone, Boolean agree, String socialLinkKey,
            String phoneToken) {
        return new AuthRequests.Signup("newbie01", name, nickname, phone, "Newbie@Example.com", "abcd1234", birthYear, "AGE_30S",
                null, "token", socialLinkKey, phoneToken, agree, agree);
    }

    private void givenInsertReturnsId(long userId) {
        doAnswer(invocation -> {
            invocation.<UserAccount>getArgument(0).setUserId(userId);
            return 1;
        }).when(userMapper).insertUser(any());
    }

    @Test
    void 가입하면_암호문_HMAC_필수_동의를_저장하고_인증_토큰을_쓴다() {
        givenInsertReturnsId(100L);
        AuthResponses.Signup result = service.signup(signup("  새닉네임  ", 1990, PHONE, true, null));

        assertThat(result.userId()).isEqualTo(100L);
        verify(notificationService).notifyQuietly(100L, "WELCOME", "Avenue에 오신 것을 환영해요",
                "내 정보를 입력하고 재무 진단을 시작해 보세요.", "/data-input");
        // 소셜 연결 없이 가입하면 연결 알림은 보내지 않는다.
        verify(notificationService, never()).notifyQuietly(100L, "WELCOME", "간편 로그인이 연결됐어요",
                "이제 연결한 계정으로 바로 로그인할 수 있어요.", "/mypage");
        ArgumentCaptor<UserAccount> saved = ArgumentCaptor.forClass(UserAccount.class);
        verify(userMapper).insertUser(saved.capture());
        UserAccount account = saved.getValue();
        assertThat(account.getNickname()).isEqualTo("새닉네임");
        assertThat(account.getNameEnc()).startsWith("v1:").doesNotContain("홍길동");
        // FP-258 대문자로 보낸 이메일(Newbie@Example.com)은 소문자로 바꿔 암호문·HMAC·토큰 확인에 쓴다.
        assertThat(CRYPTO.decrypt(account.getEmailEnc())).isEqualTo("newbie@example.com");
        assertThat(account.getEmailHmac()).isEqualTo(HMAC.email("newbie@example.com"));
        assertThat(account.getPhoneHmac()).isEqualTo(HMAC.phone("01012345678"));
        assertThat(ENCODER.matches("abcd1234", account.getPasswordHash())).isTrue();
        verify(emailVerification).consume("token", EmailPurpose.SIGNUP, "newbie@example.com", null);
        verify(phoneVerification).consume(PHONE_TOKEN, PhonePurpose.SIGNUP, "01012345678");
        verify(consentMapper).insertSignupConsent(eq(100L), eq("TERMS_OF_SERVICE"), eq("Y"), eq("Y"), any(), any());
        verify(consentMapper).insertSignupConsent(eq(100L), eq("PRIVACY_COLLECTION"), eq("Y"), eq("Y"), any(), any());
        // 선택 동의는 체크하지 않아도 N·동의 시각 없음으로 한 행을 남긴다(시드 3행 모양).
        verify(consentMapper).insertSignupConsent(eq(100L), eq("NOTIFICATION_MARKETING"), eq("N"), eq("N"), isNull(), any());
    }

    // FP-258 N-02-2 필수 동의 2개·선택 1개를 따로 받는다 — 필수가 빠지면 그 칸 400, 모두 체크하면 3행(선택은 Y·동의 시각 있음).
    @Test
    void 필수_동의를_따로_받아_빠진_칸을_알리고_선택_동의를_기록한다() {
        AuthRequests.Signup noPrivacy = consentSignup(true, false, false);
        assertThat(fieldOf(() -> service.signup(noPrivacy))).isEqualTo("agreePrivacy");
        AuthRequests.Signup noTerms = consentSignup(false, true, true);
        assertThat(fieldOf(() -> service.signup(noTerms))).isEqualTo("agreeTerms");
        verify(userMapper, never()).insertUser(any());

        givenInsertReturnsId(100L);
        service.signup(consentSignup(true, true, true));
        verify(consentMapper).insertSignupConsent(eq(100L), eq("TERMS_OF_SERVICE"), eq("Y"), eq("Y"), any(), any());
        verify(consentMapper).insertSignupConsent(eq(100L), eq("PRIVACY_COLLECTION"), eq("Y"), eq("Y"), any(), any());
        verify(consentMapper).insertSignupConsent(eq(100L), eq("NOTIFICATION_MARKETING"), eq("N"), eq("Y"), notNull(), any());
    }

    private static AuthRequests.Signup consentSignup(boolean terms, boolean privacy, boolean marketing) {
        return new AuthRequests.Signup("newbie01", "홍길동", "새닉네임", PHONE, "newbie@example.com", "abcd1234", 1990, "AGE_30S",
                marketing, "token", null, PHONE_TOKEN, terms, privacy);
    }

    // FP-258 N-02-4 서버도 새 비밀번호를 화면과 같은 규칙으로 본다 — 한글·이모지 같은 ASCII 밖 글자, 64자 초과는 password 칸 400. 공백·기호는 된다.
    @Test
    void 새_비밀번호는_ASCII_출력_문자_64자_이하만_받는다() {
        for (String password : new String[] { "abcd1234한", "abcd1234é", "abcd1234	", "a1" + "b".repeat(63) }) {
            AuthRequests.Signup request = new AuthRequests.Signup("newbie01", "홍길동", "새닉네임", PHONE, "newbie@example.com", password, 1990,
                    "AGE_30S", null, "token", null, PHONE_TOKEN, true, true);
            assertThat(fieldOf(() -> service.signup(request))).as(password).isEqualTo("password");
        }
        // FP-258 64자를 넘으면 길이 안내 문구(화면 validation.js와 같음), 그 밖의 위반은 지금 문구.
        assertThat(AccountRules.newPasswordError("a1" + "b".repeat(63), "규칙")).isEqualTo("비밀번호가 너무 깁니다. 64자 이하로 입력해 주세요.");
        assertThat(AccountRules.newPasswordError("abcd1234한", "규칙")).isEqualTo("규칙");
        assertThat(AccountRules.newPasswordError("a1" + "b".repeat(62), "규칙")).isNull();
        assertThat(AccountRules.isValidPassword("ab cd!@#1234")).isTrue();
        assertThat(AccountRules.isValidPassword("a1" + "b".repeat(62))).isTrue();
    }

    @Test
    void 휴대폰은_숫자만_남겨_암호화한다() {
        givenInsertReturnsId(100L);
        service.signup(signup("새닉네임", 1990, "010-1234-5678", true, null));
        ArgumentCaptor<UserAccount> saved = ArgumentCaptor.forClass(UserAccount.class);
        verify(userMapper).insertUser(saved.capture());
        assertThat(CRYPTO.decrypt(saved.getValue().getPhoneEnc())).isEqualTo("01012345678");
        assertThat(saved.getValue().getPhoneHmac()).isEqualTo(HMAC.phone("01012345678"));
    }

    @Test
    void 아이디_이메일_닉네임_중복은_409와_각자의_code() {
        given(userMapper.countByLoginId("newbie01")).willReturn(1);
        assertThat(codeOf(() -> service.signup(signup("새닉네임", 1990, PHONE, true, null)))).isEqualTo("409 DUPLICATE_LOGIN_ID");

        given(userMapper.countByLoginId("newbie01")).willReturn(0);
        given(userMapper.countByEmailHmac(HMAC.email("newbie@example.com"))).willReturn(1);
        assertThat(codeOf(() -> service.signup(signup("새닉네임", 1990, PHONE, true, null)))).isEqualTo("409 DUPLICATE_EMAIL");

        given(userMapper.countByEmailHmac(anyString())).willReturn(0);
        given(userMapper.countByNickname("새닉네임")).willReturn(1);
        assertThat(codeOf(() -> service.signup(signup("새닉네임", 1990, PHONE, true, null)))).isEqualTo("409 DUPLICATE_NICKNAME");
        verify(emailVerification, never()).consume(any(), any(), any(), any());
    }

    @Test
    void 출생연도는_1930부터_올해_빼기_20까지() {
        givenInsertReturnsId(100L);
        assertThat(codeOf(() -> service.signup(signup("닉네임가", 1930, PHONE, true, null)))).isEqualTo("no error");
        assertThat(codeOf(() -> service.signup(signup("닉네임나", 2006, PHONE, true, null)))).isEqualTo("no error");
        assertThat(fieldOf(() -> service.signup(signup("닉네임다", 2007, PHONE, true, null)))).isEqualTo("birthYear");
        assertThat(fieldOf(() -> service.signup(signup("닉네임라", 1929, PHONE, true, null)))).isEqualTo("birthYear");
        assertThat(fieldOf(() -> service.signup(signup("닉네임마", null, PHONE, true, null)))).isEqualTo("birthYear");
    }

    @Test
    void 닉네임은_2에서_7자이고_탈퇴로_시작할_수_없다() {
        assertThat(fieldOf(() -> service.signup(signup("탈퇴한사람", 1990, PHONE, true, null)))).isEqualTo("nickname");
        assertThat(fieldOf(() -> service.signup(signup("가", 1990, PHONE, true, null)))).isEqualTo("nickname");
        assertThat(fieldOf(() -> service.signup(signup("가나다라마바사아", 1990, PHONE, true, null)))).isEqualTo("nickname");
    }

    // 11/18 화면 확인 후속 — 닉네임 규칙(한글·영문·숫자 2~7자)을 닉네임 확인 API와 가입 검사 두 곳에서 같은 문구로 막는지 본다.
    private static final String[] NICKNAMES_OK = { "홍길동", "abc12", "가나다라마바사" };
    private static final String[] NICKNAMES_BAD_FORMAT = { "가나다라마바사아", "a", "홍 길동", "홍길동!", "ㄱㄴ" };

    @Test
    void 닉네임_확인_API는_한글_영문_숫자_2에서_7자만_통과한다() {
        for (String nickname : NICKNAMES_OK) {
            assertThat(service.checkNickname(new AuthRequests.NicknameCheck(nickname)).available()).as(nickname).isTrue();
        }
        for (String nickname : NICKNAMES_BAD_FORMAT) {
            assertThat(nicknameMessageOf(() -> service.checkNickname(new AuthRequests.NicknameCheck(nickname))))
                    .as(nickname).isEqualTo(AccountRules.NICKNAME_RULE_MESSAGE);
        }
        assertThat(nicknameMessageOf(() -> service.checkNickname(new AuthRequests.NicknameCheck("탈퇴123")))).isEqualTo("쓸 수 없는 닉네임입니다.");
        verify(userMapper, never()).countByNickname("홍 길동");
    }

    @Test
    void 가입_검사도_닉네임_확인과_같은_규칙과_문구로_막는다() {
        givenInsertReturnsId(100L);
        for (String nickname : NICKNAMES_OK) {
            assertThat(codeOf(() -> service.signup(signup(nickname, 1990, PHONE, true, null)))).as(nickname).isEqualTo("no error");
        }
        for (String nickname : NICKNAMES_BAD_FORMAT) {
            assertThat(nicknameMessageOf(() -> service.signup(signup(nickname, 1990, PHONE, true, null))))
                    .as(nickname).isEqualTo(AccountRules.NICKNAME_RULE_MESSAGE);
        }
        assertThat(nicknameMessageOf(() -> service.signup(signup("탈퇴123", 1990, PHONE, true, null)))).isEqualTo("쓸 수 없는 닉네임입니다.");
    }

    // 400 INVALID_INPUT의 nickname 칸 오류 문구를 꺼낸다. 오류가 없으면 "no error".
    private static String nicknameMessageOf(Runnable action) {
        try {
            action.run();
        } catch (ApiException e) {
            assertThat(e.getCode()).isEqualTo("INVALID_INPUT");
            return e.getFieldErrors().stream().filter(item -> item.field().equals("nickname")).findFirst()
                    .map(item -> item.message()).orElse("no nickname error");
        }
        return "no error";
    }

    @Test
    void 필수_동의가_없거나_휴대폰_형식이_틀리면_칸별_오류() {
        assertThat(fieldOf(() -> service.signup(signup("새닉네임", 1990, PHONE, false, null)))).isEqualTo("agreeTerms");
        assertThat(fieldOf(() -> service.signup(signup("새닉네임", 1990, "02-123-4567", true, null)))).isEqualTo("phone");
    }

    // FP-258 예전 화면처럼 agreeCreditInfo만 보내면(agreeTerms·agreePrivacy 없음) 필수 동의 두 칸 모두 400이고 가입하지 않는다.
    @Test
    void 필수_동의_두_항목이_없으면_agreeCreditInfo를_보내도_두_칸_모두_400() {
        assertThatThrownBy(() -> service.signup(signup("새닉네임", 1990, PHONE, null, null)))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getCode()).isEqualTo("INVALID_INPUT");
                    assertThat(e.getFieldErrors()).extracting(item -> item.field()).containsExactly("agreeTerms", "agreePrivacy");
                });
        verify(userMapper, never()).insertUser(any());
    }

    // ---- 11/18 1차 시연 후속: 휴대폰 필수·인증, 이름 한글, 닉네임 중복 확인 ----

    @Test
    void 휴대폰이_없거나_휴대폰_인증_토큰이_없으면_phone_칸_오류이고_인증_토큰을_쓰지_않는다() {
        assertThat(fieldOf(() -> service.signup(signup("새닉네임", 1990, "", true, null)))).isEqualTo("phone");
        assertThat(fieldOf(() -> service.signup(signup("홍길동", "새닉네임", 1990, PHONE, true, null, null)))).isEqualTo("phone");
        assertThat(fieldOf(() -> service.signup(signup("홍길동", "새닉네임", 1990, PHONE, true, null, " ")))).isEqualTo("phone");
        verify(emailVerification, never()).consume(any(), any(), any(), any());
        verify(phoneVerification, never()).consume(any(), any(), any());
        verify(userMapper, never()).insertUser(any());
    }

    @Test
    void 다른_번호의_토큰이나_이메일_토큰이면_휴대폰_인증_단계에서_거절하고_가입하지_않는다() {
        // 토큰 종류·번호 확인은 PhoneVerificationService.consume이 한다(PhoneVerificationServiceTest). 여기서는 거절되면 가입이 멈추는지 본다.
        willThrowPhoneRequired();
        assertThat(fieldOf(() -> service.signup(signup("새닉네임", 1990, PHONE, true, null)))).isEqualTo("phone");
        verify(userMapper, never()).insertUser(any());
    }

    private void willThrowPhoneRequired() {
        org.mockito.Mockito.doThrow(PhoneVerificationService.verificationRequired())
                .when(phoneVerification).consume(any(), any(), any());
    }

    // FP-258 이메일 규칙 — 한글·기호·점 연속·처음/끝 점·밑줄 도메인·숫자 최상위 도메인은 email 칸 400이고 가입하지 않는다.
    @Test
    void 한글이나_규칙에_맞지_않는_이메일은_가입_email_칸_오류() {
        for (String email : new String[] { "홍길동@example.com", "a..b@example.com", ".ab@example.com", "ab.@example.com", "a+b@example.com",
                "ab@ex_ample.com", "ab@-example.com", "ab@example.c", "ab@example.c1", "ab@example" }) {
            AuthRequests.Signup request = new AuthRequests.Signup("newbie01", "홍길동", "새닉네임", PHONE, email, "abcd1234", 1990, "AGE_30S",
                    null, "token", null, PHONE_TOKEN, true, true);
            assertThat(fieldOf(() -> service.signup(request))).as(email).isEqualTo("email");
        }
        verify(userMapper, never()).insertUser(any());
    }

    @Test
    void 이름은_완성형_한글_2에서_20자만_통과한다() {
        givenInsertReturnsId(100L);
        assertThat(codeOf(() -> service.signup(signup("홍길동", "닉네임가", 1990, PHONE, true, null, PHONE_TOKEN)))).isEqualTo("no error");
        for (String name : new String[] { "hong", "홍길동1", "홍 길동", "ㄱㄴ", "홍", "가".repeat(21) }) {
            assertThat(fieldOf(() -> service.signup(signup(name, "닉네임나", 1990, PHONE, true, null, PHONE_TOKEN)))).as(name).isEqualTo("name");
        }
    }

    @Test
    void 닉네임_확인은_쓸_수_있음_이미_있음_형식_오류_400() {
        given(userMapper.countByNickname("새닉네임")).willReturn(0);
        given(userMapper.countByNickname("있는닉네임")).willReturn(1);
        assertThat(service.checkNickname(new AuthRequests.NicknameCheck("  새닉네임 ")).available()).isTrue();
        assertThat(service.checkNickname(new AuthRequests.NicknameCheck("있는닉네임")).available()).isFalse();
        for (String nickname : new String[] { "가", "탈퇴한사람", "", "가나다라마바사아" }) {
            assertThat(fieldOf(() -> service.checkNickname(new AuthRequests.NicknameCheck(nickname)))).as(nickname).isEqualTo("nickname");
        }
        assertThat(fieldOf(() -> service.checkNickname(new AuthRequests.NicknameCheck(null)))).isEqualTo("nickname");
    }

    // FP-258 AUTH-16 아이디 중복 확인 — 가입과 같은 중복 기준(countByLoginId)·형식 문구, 형식이 틀리면 DB를 보지 않고 400(loginId 칸)
    @Test
    void 아이디_확인은_쓸_수_있음_이미_있음_형식_오류_400() {
        given(userMapper.countByLoginId("newbie01")).willReturn(0);
        given(userMapper.countByLoginId("employee")).willReturn(1);
        assertThat(service.checkLoginId(new AuthRequests.LoginIdCheck("newbie01")).available()).isTrue();
        assertThat(service.checkLoginId(new AuthRequests.LoginIdCheck("employee")).available()).isFalse();
        for (String loginId : new String[] { "1abc", "abc", "Abcd", "abc_d", "abc d", "a".repeat(21) }) {
            assertThat(fieldOf(() -> service.checkLoginId(new AuthRequests.LoginIdCheck(loginId)))).as(loginId).isEqualTo("loginId");
            assertThat(codeOf(() -> service.checkLoginId(new AuthRequests.LoginIdCheck(loginId)))).as(loginId).isEqualTo("400 INVALID_INPUT");
            verify(userMapper, never()).countByLoginId(loginId);
        }
        assertThat(fieldOf(() -> service.checkLoginId(new AuthRequests.LoginIdCheck("")))).isEqualTo("loginId");
        assertThat(fieldOf(() -> service.checkLoginId(new AuthRequests.LoginIdCheck(null)))).isEqualTo("loginId");
    }

    @Test
    void 간편_로그인_키로_가입하면_연결_행도_만들고_키를_지운다() {
        givenInsertReturnsId(100L);
        String key = socialStore.issueLinkKey(new DevSocialStore.PendingLink("GOOGLE", "dev-google-user"));
        service.signup(signup("새닉네임", 1990, PHONE, true, key));
        verify(socialMapper).insertLink(100L, "GOOGLE", "dev-google-user");
        verify(notificationService).notifyQuietly(100L, "WELCOME", "Avenue에 오신 것을 환영해요",
                "내 정보를 입력하고 재무 진단을 시작해 보세요.", "/data-input");
        // 가입하면서 연결했으면 가입 환영 알림에 더해 연결 알림도 보낸다(같은 WELCOME 종류, 2건).
        verify(notificationService).notifyQuietly(100L, "WELCOME", "간편 로그인이 연결됐어요",
                "이제 연결한 계정으로 바로 로그인할 수 있어요.", "/mypage");
        assertThat(socialStore.findLinkKey(key)).isEmpty();
        assertThat(codeOf(() -> service.signup(signup("새닉네임", 1990, PHONE, true, "unknown-key")))).isEqualTo("400 SOCIAL_LINK_EXPIRED");
    }

    // FP-291 리뷰: 키를 확인한 뒤 같은 소셜 계정이 다른 계정에 먼저 연결되면(동시 요청, DB UNIQUE) 500 대신 409 SOCIAL_ALREADY_LINKED이고
    //   가입 트랜잭션 전체가 되돌아간다(커밋 없음). 가입 로그·환영 알림은 남지 않고, 연결 키는 지우지 않는다.
    @Test
    void 간편_로그인_가입_중_같은_소셜_계정이_먼저_연결되면_409이고_가입_전체를_되돌린다() {
        givenInsertReturnsId(100L);
        String key = socialStore.issueLinkKey(new DevSocialStore.PendingLink("KAKAO", "4123456789"));
        willThrow(new org.springframework.dao.DuplicateKeyException("UK_USA_PROVIDER_USER"))
                .given(socialMapper).insertLink(100L, "KAKAO", "4123456789");
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        TransactionStatus status = new SimpleTransactionStatus();
        given(transactionManager.getTransaction(any())).willReturn(status);

        assertThatThrownBy(() -> serviceWithTransaction(transactionManager).signup(signup("새닉네임", 1990, PHONE, true, key)))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(409);
                    assertThat(e.getCode()).isEqualTo("SOCIAL_ALREADY_LINKED");
                    assertThat(e.getMessage()).isEqualTo(AuthErrors.SOCIAL_ALREADY_LINKED_MESSAGE);
                });
        // 계정 저장·인증 토큰 사용까지 같은 트랜잭션 안에서 했고, 그 트랜잭션은 커밋 없이 되돌린다.
        InOrder order = inOrder(transactionManager, userMapper, socialMapper);
        order.verify(transactionManager).getTransaction(any());
        order.verify(userMapper).insertUser(any());
        order.verify(socialMapper).insertLink(100L, "KAKAO", "4123456789");
        order.verify(transactionManager).rollback(status);
        verify(transactionManager, never()).commit(any());
        verify(notificationService, never()).notifyQuietly(anyLong(), anyString(), anyString(), anyString(), anyString());
        assertThat(systemLogs()).noneMatch(line -> line.contains("간편 로그인 연결"));
        assertThat(socialStore.findLinkKey(key)).isPresent();
    }

    // ---- FP-299 N-28-1 찾기·재설정·간편 로그인 연결 시스템 로그 ----

    // 지금까지 남긴 시스템 로그를 "구분|글|관련 회원" 줄로 꺼낸다.
    private List<String> systemLogs() {
        return SystemLogAssertions.lines(systemLogMapper);
    }

    @Test
    void 아이디_찾기는_성공과_정보_불일치를_가린_아이디로만_남긴다() {
        given(userMapper.selectUsersByPhoneHmac(HMAC.phone("01012345678"))).willReturn(List.of(UserFixtures.user(7L, "jwc1226")));
        service.findId(new AuthRequests.FindId("홍길동", "010-1234-5678", "PHONE", null, "phone-token"));
        given(userMapper.selectUserByEmailHmac(HMAC.email("jwc1226@example.com"))).willReturn(UserFixtures.user(7L, "jwc1226"));
        assertThat(codeOf(() -> service.findId(new AuthRequests.FindId("김철수", null, "EMAIL", "jwc1226@example.com", "email-token"))))
                .isEqualTo("404 ACCOUNT_NOT_FOUND");
        // 인증을 거치지 않은 400(방법 없음)은 남기지 않는다.
        assertThat(fieldOf(() -> service.findId(new AuthRequests.FindId("홍길동", "010-1234-5678", null, null, "token")))).isEqualTo("method");

        assertThat(systemLogs()).containsExactly("AUTH|아이디 찾기 (휴대폰, jw***)|7", "WARN|아이디 찾기 정보 불일치 (이메일)|null");
        SystemLogAssertions.assertNoPersonalData(systemLogMapper, "홍길동", "김철수", "jwc1226", "01012345678", "010-1234", "@", "token");
    }

    @Test
    void 비밀번호_재설정은_완료_잠금_해제_관리자_잠금_거절을_남기고_토큰_전_정보_불일치는_남기지_않는다() {
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(UserFixtures.user(7L, "employee"));
        service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", "홍길동"));

        UserAccount autoLocked = UserFixtures.account(7L, "employee", UserAccount.ROLE_USER, UserAccount.LOCKED);
        autoLocked.setLockTypeCode(UserAccount.LOCK_AUTO_FAIL);
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(autoLocked);
        given(userMapper.updatePasswordAndUnlock(eq(7L), anyString(), any())).willReturn(1);
        service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", "홍길동"));

        UserAccount adminLocked = UserFixtures.account(7L, "employee", UserAccount.ROLE_USER, UserAccount.LOCKED);
        adminLocked.setLockTypeCode(UserAccount.LOCK_ADMIN);
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(adminLocked);
        assertThat(codeOf(() -> service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", "홍길동"))))
                .isEqualTo("423 ACCOUNT_LOCKED_BY_ADMIN");
        // 토큰을 보기 전의 정보 불일치(404)는 토큰 없이 대량으로 보낼 수 있어 남기지 않는다(인증코드 확인 단계에서 남긴다).
        assertThat(codeOf(() -> service.resetPassword(new AuthRequests.PasswordReset("nobody", "employee@example.com", "token", "newpass99", "홍길동"))))
                .isEqualTo("404 ACCOUNT_NOT_FOUND");

        assertThat(systemLogs()).containsExactly(
                "AUTH|비밀번호 재설정 (em***)|7",
                "AUTH|비밀번호 재설정, 10회 실패 잠금 해제 (em***)|7",
                "WARN|비밀번호 재설정 거절 — 관리자 잠금 계정 (em***)|7");
        SystemLogAssertions.assertNoPersonalData(systemLogMapper, "홍길동", "employee", "newpass99", "@", "token");
    }

    @Test
    void 간편_로그인_키로_가입하면_연결_로그를_남기고_일반_가입은_남기지_않는다() {
        givenInsertReturnsId(100L);
        service.signup(signup("새닉네임", 1990, PHONE, true, null));
        String key = socialStore.issueLinkKey(new DevSocialStore.PendingLink("GOOGLE", "dev-google-user"));
        service.signup(signup("새닉네임", 1990, PHONE, true, key));
        assertThat(systemLogs()).containsExactly("AUTH|간편 로그인 연결 — 가입 (GOOGLE, ne***)|100");
        SystemLogAssertions.assertNoPersonalData(systemLogMapper, "newbie01", "dev-google-user", "홍길동", "@");
    }

    // 로그 저장이 실패해도(SystemLogService가 예외를 삼킴) 찾기·재설정의 성공·오류 응답은 그대로다.
    @Test
    void 로그_저장이_실패해도_찾기와_재설정_응답은_그대로다() {
        given(systemLogMapper.insertLog(anyString(), anyString(), anyString(), any(), any())).willThrow(new IllegalStateException("db down"));
        given(userMapper.selectUsersByPhoneHmac(HMAC.phone("01012345678"))).willReturn(List.of(UserFixtures.user(7L, "jwc1226")));
        assertThat(service.findId(new AuthRequests.FindId("홍길동", "010-1234-5678", "PHONE", null, "phone-token")).loginId()).isEqualTo("jwc1226");
        assertThat(codeOf(() -> service.findId(new AuthRequests.FindId("김철수", "010-1234-5678", "PHONE", null, "phone-token"))))
                .isEqualTo("404 ACCOUNT_NOT_FOUND");

        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(UserFixtures.user(7L, "employee"));
        service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", "홍길동"));
        verify(userMapper).updatePasswordAndUnlock(eq(7L), anyString(), any());
        UserAccount adminLocked = UserFixtures.account(7L, "employee", UserAccount.ROLE_USER, UserAccount.LOCKED);
        adminLocked.setLockTypeCode(UserAccount.LOCK_ADMIN);
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(adminLocked);
        assertThat(codeOf(() -> service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", "홍길동"))))
                .isEqualTo("423 ACCOUNT_LOCKED_BY_ADMIN");
    }

    private static String fieldOf(Runnable action) {
        try {
            action.run();
        } catch (ApiException e) {
            assertThat(e.getCode()).isEqualTo("INVALID_INPUT");
            return e.getFieldErrors().get(0).field();
        }
        return "no error";
    }

    // ---- AUTH-09 아이디 찾기, AUTH-10 비밀번호 재설정 ----

    // FP-258 아이디 찾기는 이름 + 휴대폰·이메일 인증 토큰(FIND_ID). 토큰을 먼저 쓰고, 통과하면 가리지 않은 아이디도 준다.
    @Test
    void 휴대폰_인증을_마치고_이름이_맞으면_가리지_않은_아이디를_준다() {
        given(userMapper.selectUsersByPhoneHmac(HMAC.phone("01012345678"))).willReturn(List.of(UserFixtures.user(7L, "jwc1226")));
        AuthResponses.FoundId found = service.findId(new AuthRequests.FindId("홍길동", "010-1234-5678", "PHONE", null, "phone-token"));
        assertThat(found.maskedLoginId()).isEqualTo("jwc****");
        assertThat(found.loginId()).isEqualTo("jwc1226");
        verify(phoneVerification).consume("phone-token", PhonePurpose.FIND_ID, "01012345678");

        assertThat(codeOf(() -> service.findId(new AuthRequests.FindId("김철수", "010-1234-5678", "PHONE", null, "phone-token"))))
                .isEqualTo("404 ACCOUNT_NOT_FOUND");
    }

    @Test
    void 이메일_인증을_마치고_이름이_맞으면_아이디를_주고_없으면_같은_404() {
        given(userMapper.selectUserByEmailHmac(HMAC.email("jwc1226@example.com"))).willReturn(UserFixtures.user(7L, "jwc1226"));
        AuthResponses.FoundId found = service.findId(new AuthRequests.FindId("홍길동", null, "EMAIL", " jwc1226@example.com ", "email-token"));
        assertThat(found.loginId()).isEqualTo("jwc1226");
        verify(emailVerification).consume("email-token", EmailPurpose.FIND_ID, "jwc1226@example.com", null);

        assertThat(codeOf(() -> service.findId(new AuthRequests.FindId("홍길동", null, "EMAIL", "nobody@example.com", "email-token"))))
                .isEqualTo("404 ACCOUNT_NOT_FOUND");
        assertThat(codeOf(() -> service.findId(new AuthRequests.FindId("김철수", null, "EMAIL", "jwc1226@example.com", "email-token"))))
                .isEqualTo("404 ACCOUNT_NOT_FOUND");
    }

    @Test
    void 인증_토큰이_없거나_방법을_모르면_400이고_회원을_찾지_않는다() {
        assertThat(fieldOf(() -> service.findId(new AuthRequests.FindId("홍길동", "010-1234-5678", "PHONE", null, null)))).isEqualTo("phone");
        assertThat(codeOf(() -> service.findId(new AuthRequests.FindId("홍길동", null, "EMAIL", "a@example.com", " "))))
                .isEqualTo("400 EMAIL_VERIFICATION_REQUIRED");
        assertThat(fieldOf(() -> service.findId(new AuthRequests.FindId("홍길동", "010-1234-5678", null, null, "token")))).isEqualTo("method");
        verify(userMapper, never()).selectUsersByPhoneHmac(anyString());
        verify(userMapper, never()).selectUserByEmailHmac(anyString());
    }

    @Test
    void 재설정은_인증_토큰을_계정과_함께_확인하고_잠금을_푼다() {
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(UserFixtures.user(7L, "employee"));
        service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", "홍길동"));
        verify(emailVerification).consume("token", EmailPurpose.RESET_PASSWORD, "employee@example.com", 7L);
        verify(userMapper).updatePasswordAndUnlock(eq(7L), anyString(), any());

        assertThat(codeOf(() -> service.resetPassword(new AuthRequests.PasswordReset("nobody", "employee@example.com", "token", "newpass99", "홍길동"))))
                .isEqualTo("404 ACCOUNT_NOT_FOUND");
        assertThatThrownBy(() -> service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "short", "홍길동")))
                .isInstanceOf(ApiException.class);
    }

    // FP-258 아이디·이메일이 맞아도 이름이 다르면 같은 404이고, 인증 토큰을 쓰지 않는다(이름이 없거나 형식이 틀리면 400, 아래 시험).
    @Test
    void 재설정은_이름까지_같아야_하고_다르면_404() {
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(UserFixtures.user(7L, "employee"));
        assertThat(codeOf(() -> service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", "김철수"))))
                .isEqualTo("404 ACCOUNT_NOT_FOUND");
        verify(emailVerification, never()).consume(anyString(), any(), anyString(), anyLong());
        verify(userMapper, never()).updatePasswordAndUnlock(anyLong(), anyString(), any());
    }

    // FP-297 찾기 화면의 이름은 가입 형식을 보지 않는다 — 빈 값·50자 초과만 400 name 칸이고, 계정을 찾거나 토큰을 쓰지 않는다.
    @Test
    void 아이디_찾기와_재설정의_이름이_비었거나_50자를_넘으면_400_name_칸() {
        for (String name : new String[] { "", "   ", "가".repeat(AccountRules.NAME_MAX + 1) }) {
            assertThat(fieldOf(() -> service.findId(new AuthRequests.FindId(name, "010-1234-5678", "PHONE", null, "phone-token")))).as(name)
                    .isEqualTo("name");
            assertThat(fieldOf(() -> service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", name))))
                    .as(name).isEqualTo("name");
        }
        assertThat(fieldOf(() -> service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", null))))
                .isEqualTo("name");
        verify(phoneVerification, never()).consume(anyString(), any(), anyString());
        verify(userMapper, never()).selectUsersByPhoneHmac(anyString());
        verify(userMapper, never()).selectUserByLoginIdAndEmailHmac(anyString(), anyString());
        verify(emailVerification, never()).consume(anyString(), any(), anyString(), anyLong());
    }

    // FP-297 숫자가 든 시연 회원 이름("합성회원000001")도 가입 형식 검사 없이 저장된 이름과 같으면 찾기·재설정이 된다. 형식이 맞지 않는 다른 이름은 404.
    @Test
    void 숫자가_든_이름도_저장된_이름과_같으면_찾기와_재설정이_된다() {
        UserAccount seeded = UserFixtures.user(9L, "seed000001");
        seeded.setNameEnc(CRYPTO.encrypt("합성회원000001"));
        given(userMapper.selectUserByEmailHmac(HMAC.email("seed000001@example.com"))).willReturn(seeded);
        AuthResponses.FoundId found = service.findId(new AuthRequests.FindId("합성회원000001", null, "EMAIL", "seed000001@example.com", "email-token"));
        assertThat(found.loginId()).isEqualTo("seed000001");
        assertThat(codeOf(() -> service.findId(new AuthRequests.FindId("hong 1", null, "EMAIL", "seed000001@example.com", "email-token"))))
                .isEqualTo("404 ACCOUNT_NOT_FOUND");

        given(userMapper.selectUserByLoginIdAndEmailHmac("seed000001", HMAC.email("seed000001@example.com"))).willReturn(seeded);
        service.resetPassword(new AuthRequests.PasswordReset("seed000001", "seed000001@example.com", "token", "newpass99", "합성회원000001"));
        verify(userMapper).updatePasswordAndUnlock(eq(9L), anyString(), any());
    }

    // FP-297 관리자가 잠근 회원(ADMIN)은 재설정을 거절한다(423 ACCOUNT_LOCKED_BY_ADMIN, 비밀번호 그대로).
    //   PR #205 검수: 423은 토큰 확인(consume) 뒤에만 나온다. 예외로 트랜잭션이 되돌아가 토큰 사용도 취소된다(되돌림은 아래 트랜잭션 시험·db.it 시험).
    @Test
    void 관리자가_잠근_회원은_토큰이_맞을_때_재설정이_423이고_비밀번호를_바꾸지_않는다() {
        UserAccount locked = UserFixtures.account(7L, "employee", UserAccount.ROLE_USER, UserAccount.LOCKED);
        locked.setLockTypeCode(UserAccount.LOCK_ADMIN);
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(locked);
        assertThatThrownBy(() -> service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", "홍길동")))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(423);
                    assertThat(e.getCode()).isEqualTo("ACCOUNT_LOCKED_BY_ADMIN");
                    assertThat(e.getMessage()).isEqualTo(AuthErrors.ACCOUNT_LOCKED_BY_ADMIN_MESSAGE);
                });
        verify(emailVerification).consume("token", EmailPurpose.RESET_PASSWORD, "employee@example.com", 7L);
        verify(userMapper, never()).updatePasswordAndUnlock(anyLong(), anyString(), any());
    }

    // FP-297 지금 비밀번호와 같은 새 비밀번호는 마이페이지 변경과 같은 400 SAME_PASSWORD(newPassword 칸) — 비밀번호는 그대로다.
    //   PR #205 검수: 토큰 확인 뒤에만 나오고, 트랜잭션이 되돌아가 같은 토큰으로 다른 비밀번호를 다시 시도할 수 있다.
    @Test
    void 재설정은_토큰이_맞고_지금_비밀번호와_같으면_400_SAME_PASSWORD이고_바꾸지_않는다() {
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(UserFixtures.user(7L, "employee"));
        assertThatThrownBy(() -> service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", PASSWORD, "홍길동")))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(400);
                    assertThat(e.getCode()).isEqualTo("SAME_PASSWORD");
                    assertThat(e.getMessage()).isEqualTo("지금 쓰는 비밀번호와 같습니다. 다른 비밀번호를 입력해 주세요.");
                    assertThat(e.getFieldErrors()).extracting(FieldErrorItem::field).containsExactly("newPassword");
                });
        verify(emailVerification).consume("token", EmailPurpose.RESET_PASSWORD, "employee@example.com", 7L);
        verify(userMapper, never()).updatePasswordAndUnlock(anyLong(), anyString(), any());
    }

    // FP-297 PR #205 검수 토큰이 없거나 틀리면 새 비밀번호가 지금과 같든 다르든, 관리자 잠금이든 아니든 같은 400 EMAIL_VERIFICATION_REQUIRED다.
    //   그래서 토큰 없이 아이디·이메일·이름만으로 비밀번호가 맞는지(SAME_PASSWORD)나 관리자 잠금인지(423) 알아낼 수 없다.
    @Test
    void 토큰이_틀리면_비밀번호와_잠금에_상관없이_같은_토큰_오류다() {
        UserAccount active = UserFixtures.user(7L, "employee");
        UserAccount adminLocked = UserFixtures.account(8L, "locked01", UserAccount.ROLE_USER, UserAccount.LOCKED);
        adminLocked.setLockTypeCode(UserAccount.LOCK_ADMIN);
        UserAccount autoLocked = UserFixtures.account(9L, "locked02", UserAccount.ROLE_USER, UserAccount.LOCKED);
        autoLocked.setLockTypeCode(UserAccount.LOCK_AUTO_FAIL);
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(active);
        given(userMapper.selectUserByLoginIdAndEmailHmac("locked01", HMAC.email("locked01@example.com"))).willReturn(adminLocked);
        given(userMapper.selectUserByLoginIdAndEmailHmac("locked02", HMAC.email("locked02@example.com"))).willReturn(autoLocked);
        willThrow(EmailVerificationService.verificationRequired()).given(emailVerification).consume(eq("bad-token"), any(), anyString(), anyLong());
        willThrow(EmailVerificationService.verificationRequired()).given(emailVerification).consume(isNull(), any(), anyString(), anyLong());

        List<String> codes = new java.util.ArrayList<>();
        for (String loginId : new String[] { "employee", "locked01", "locked02" }) {
            for (String token : new String[] { "bad-token", null }) {
                for (String newPassword : new String[] { PASSWORD, "newpass99" }) {
                    codes.add(codeOf(() -> service.resetPassword(
                            new AuthRequests.PasswordReset(loginId, loginId + "@example.com", token, newPassword, "홍길동"))));
                }
            }
        }
        assertThat(codes).hasSize(12).containsOnly("400 EMAIL_VERIFICATION_REQUIRED");
        verify(userMapper, never()).updatePasswordAndUnlock(anyLong(), anyString(), any());
    }

    // FP-297 PR #205 검수 재설정은 한 트랜잭션이라, 토큰 확인 뒤의 423·SAME_PASSWORD·0행 예외는 토큰 사용(VERIFICATION_CODE의 EXPIRES_AT 갱신)까지 되돌린다.
    // FP-299 병합: @Transactional 대신 authLog.run(TransactionTemplate — 예외면 되돌림)이다. 토큰 확인이 그 트랜잭션 안에서 일어나고,
    //   예외면 커밋 없이 되돌린 뒤 로그를 남기는지 실제 TransactionTemplate과 mock 트랜잭션 관리자로 본다. 실제 DB는 PasswordResetLockTypeIT.
    @Test
    void 재설정은_예외가_나면_토큰_사용까지_되돌리는_트랜잭션이다() {
        UserAccount adminLocked = UserFixtures.account(7L, "employee", UserAccount.ROLE_USER, UserAccount.LOCKED);
        adminLocked.setLockTypeCode(UserAccount.LOCK_ADMIN);
        java.util.Map<String, Runnable> failures = new java.util.LinkedHashMap<>();
        failures.put("423 ACCOUNT_LOCKED_BY_ADMIN", () -> given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com")))
                .willReturn(adminLocked));
        failures.put("400 SAME_PASSWORD", () -> given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com")))
                .willReturn(UserFixtures.user(7L, "employee")));
        failures.forEach((expected, arrange) -> {
            arrange.run();
            PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
            TransactionStatus status = new SimpleTransactionStatus();
            given(transactionManager.getTransaction(any())).willReturn(status);
            String newPassword = expected.contains("SAME_PASSWORD") ? PASSWORD : "newpass99";
            assertThat(codeOf(() -> serviceWithTransaction(transactionManager)
                    .resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", newPassword, "홍길동"))))
                    .isEqualTo(expected);
            InOrder order = inOrder(transactionManager, emailVerification);
            order.verify(transactionManager).getTransaction(any());
            order.verify(emailVerification).consume("token", EmailPurpose.RESET_PASSWORD, "employee@example.com", 7L);
            order.verify(transactionManager).rollback(status);
            verify(transactionManager, never()).commit(any());
            org.mockito.Mockito.clearInvocations(emailVerification);
        });

        // 0행도 되돌린다(성공처럼 커밋하지 않는다).
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(UserFixtures.user(7L, "employee"));
        given(userMapper.updatePasswordAndUnlock(eq(7L), anyString(), any())).willReturn(0);
        PlatformTransactionManager zeroRows = mock(PlatformTransactionManager.class);
        TransactionStatus zeroStatus = new SimpleTransactionStatus();
        given(zeroRows.getTransaction(any())).willReturn(zeroStatus);
        assertThat(codeOf(() -> serviceWithTransaction(zeroRows)
                .resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", "홍길동"))))
                .isEqualTo("404 ACCOUNT_NOT_FOUND");
        verify(zeroRows).rollback(zeroStatus);
        verify(zeroRows, never()).commit(any());

        // 성공이면 커밋한다.
        given(userMapper.updatePasswordAndUnlock(eq(7L), anyString(), any())).willReturn(1);
        PlatformTransactionManager success = mock(PlatformTransactionManager.class);
        TransactionStatus successStatus = new SimpleTransactionStatus();
        given(success.getTransaction(any())).willReturn(successStatus);
        serviceWithTransaction(success).resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", "홍길동"));
        verify(success).commit(successStatus);
        verify(success, never()).rollback(any());
    }

    // FP-299 병합: 재설정 SQL이 0행이면 어떤 경우에도 성공 로그("비밀번호 재설정 …")를 남기지 않는다.
    //   다시 읽은 행이 관리자 잠금(또는 종류 없는 잠금)이면 423과 거절 로그(WARN)만, 탈퇴·다시 ACTIVE·행 없음이면 404이고 로그도 없다.
    @Test
    void 재설정_SQL이_0행이면_성공_로그가_없다() {
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(UserFixtures.user(7L, "employee"));
        given(userMapper.updatePasswordAndUnlock(eq(7L), anyString(), any())).willReturn(0);
        UserAccount adminLockedNow = UserFixtures.account(7L, "employee", UserAccount.ROLE_USER, UserAccount.LOCKED);
        adminLockedNow.setLockTypeCode(UserAccount.LOCK_ADMIN);
        UserAccount lockedNoType = UserFixtures.account(7L, "employee", UserAccount.ROLE_USER, UserAccount.LOCKED);
        java.util.List<UserAccount> rereads = java.util.Arrays.asList(adminLockedNow, lockedNoType,
                UserFixtures.account(7L, "employee", UserAccount.ROLE_USER, UserAccount.WITHDRAWN), UserFixtures.user(7L, "employee"), null);
        List<String> codes = new java.util.ArrayList<>();
        for (UserAccount reread : rereads) {
            given(userMapper.selectById(7L)).willReturn(reread);
            codes.add(codeOf(() -> service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", "홍길동"))));
        }
        assertThat(codes).containsExactly("423 ACCOUNT_LOCKED_BY_ADMIN", "423 ACCOUNT_LOCKED_BY_ADMIN", "404 ACCOUNT_NOT_FOUND", "404 ACCOUNT_NOT_FOUND",
                "404 ACCOUNT_NOT_FOUND");
        assertThat(systemLogs()).containsExactly(
                "WARN|비밀번호 재설정 거절 — 관리자 잠금 계정 (em***)|7",
                "WARN|비밀번호 재설정 거절 — 관리자 잠금 계정 (em***)|7");
        assertThat(systemLogs()).noneMatch(line -> line.startsWith("AUTH|비밀번호 재설정"));
    }

    // FP-297 PR #205 검수 재설정 SQL이 0행이면 200을 주지 않는다: 다시 읽어 관리자 잠금(또는 종류 없는 잠금)이면 423, 없거나 탈퇴했거나 상태가 바뀌었으면 404.
    @Test
    void 재설정_SQL이_0행이면_항상_예외다() {
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(UserFixtures.user(7L, "employee"));
        given(userMapper.updatePasswordAndUnlock(eq(7L), anyString(), any())).willReturn(0);
        UserAccount lockedNoType = UserFixtures.account(7L, "employee", UserAccount.ROLE_USER, UserAccount.LOCKED);
        UserAccount withdrawn = UserFixtures.account(7L, "employee", UserAccount.ROLE_USER, UserAccount.WITHDRAWN);
        UserAccount activeAgain = UserFixtures.user(7L, "employee");
        java.util.Map<String, UserAccount> rereads = new java.util.LinkedHashMap<>();
        rereads.put("종류 없는 잠금", lockedNoType);
        rereads.put("탈퇴", withdrawn);
        rereads.put("다시 ACTIVE", activeAgain);
        rereads.put("행 없음", null);
        java.util.Map<String, String> expected = java.util.Map.of("종류 없는 잠금", "423 ACCOUNT_LOCKED_BY_ADMIN", "탈퇴", "404 ACCOUNT_NOT_FOUND",
                "다시 ACTIVE", "404 ACCOUNT_NOT_FOUND", "행 없음", "404 ACCOUNT_NOT_FOUND");
        rereads.forEach((label, reread) -> {
            given(userMapper.selectById(7L)).willReturn(reread);
            assertThat(codeOf(() -> service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", "홍길동"))))
                    .as(label).isEqualTo(expected.get(label));
        });
    }

    // FP-297 10회 실패로 잠긴 회원이 같은 비밀번호로 재설정해도 400 SAME_PASSWORD이고 잠금은 그대로(풀리지 않음). 토큰 확인 뒤라 트랜잭션이 되돌린다.
    @Test
    void 잠긴_회원도_같은_비밀번호로는_재설정되지_않고_잠금이_남는다() {
        UserAccount locked = UserFixtures.account(7L, "employee", UserAccount.ROLE_USER, UserAccount.LOCKED);
        locked.setLockTypeCode(UserAccount.LOCK_AUTO_FAIL);
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(locked);
        assertThat(codeOf(() -> service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", PASSWORD, "홍길동"))))
                .isEqualTo("400 SAME_PASSWORD");
        verify(userMapper, never()).updatePasswordAndUnlock(anyLong(), anyString(), any());
        verify(emailVerification).consume("token", EmailPurpose.RESET_PASSWORD, "employee@example.com", 7L);
    }

    // FP-297 관리자가 잠근 회원은 같은 비밀번호여도 423이 먼저다(순서: 관리자 잠금 거절 → 같은 비밀번호 검사).
    @Test
    void 관리자가_잠근_회원은_같은_비밀번호여도_423이_먼저다() {
        UserAccount locked = UserFixtures.account(7L, "employee", UserAccount.ROLE_USER, UserAccount.LOCKED);
        locked.setLockTypeCode(UserAccount.LOCK_ADMIN);
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(locked);
        assertThat(codeOf(() -> service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", PASSWORD, "홍길동"))))
                .isEqualTo("423 ACCOUNT_LOCKED_BY_ADMIN");
    }

    // FP-297 10회 실패로 잠긴 회원(AUTO_FAIL)은 지금처럼 재설정하면 풀린다.
    @Test
    void 열_번_실패로_잠긴_회원은_재설정하면_풀린다() {
        UserAccount locked = UserFixtures.account(7L, "employee", UserAccount.ROLE_USER, UserAccount.LOCKED);
        locked.setLockTypeCode(UserAccount.LOCK_AUTO_FAIL);
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(locked);
        given(userMapper.updatePasswordAndUnlock(eq(7L), anyString(), any())).willReturn(1);
        service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", "홍길동"));
        verify(emailVerification).consume("token", EmailPurpose.RESET_PASSWORD, "employee@example.com", 7L);
        verify(userMapper).updatePasswordAndUnlock(eq(7L), anyString(), any());
    }

    // FP-297 확인한 뒤 그사이 관리자가 잠가 SQL이 0행이면(ADMIN 잠금은 SQL이 바꾸지 않음) 423으로 되돌린다.
    @Test
    void 재설정_중에_관리자가_잠그면_423() {
        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(UserFixtures.user(7L, "employee"));
        UserAccount lockedNow = UserFixtures.account(7L, "employee", UserAccount.ROLE_USER, UserAccount.LOCKED);
        lockedNow.setLockTypeCode(UserAccount.LOCK_ADMIN);
        given(userMapper.updatePasswordAndUnlock(eq(7L), anyString(), any())).willReturn(0);
        given(userMapper.selectById(7L)).willReturn(lockedNow);
        assertThat(codeOf(() -> service.resetPassword(new AuthRequests.PasswordReset("employee", "employee@example.com", "token", "newpass99", "홍길동"))))
                .isEqualTo("423 ACCOUNT_LOCKED_BY_ADMIN");
    }

    // FP-258 아이디 찾기·재설정의 이메일과 재설정 아이디는 앞뒤 공백을 빼고 소문자로 바꿔 찾는다.
    @Test
    void 찾기와_재설정은_대문자_이메일과_아이디를_소문자로_바꿔_찾는다() {
        given(userMapper.selectUserByEmailHmac(HMAC.email("jwc1226@example.com"))).willReturn(UserFixtures.user(7L, "jwc1226"));
        service.findId(new AuthRequests.FindId("홍길동", null, "EMAIL", " JWC1226@Example.COM ", "email-token"));
        verify(emailVerification).consume("email-token", EmailPurpose.FIND_ID, "jwc1226@example.com", null);

        given(userMapper.selectUserByLoginIdAndEmailHmac("employee", HMAC.email("employee@example.com"))).willReturn(UserFixtures.user(7L, "employee"));
        service.resetPassword(new AuthRequests.PasswordReset(" Employee ", "Employee@Example.com", "token", "newpass99", "홍길동"));
        verify(emailVerification).consume("token", EmailPurpose.RESET_PASSWORD, "employee@example.com", 7L);
    }

    // FP-80 관리자는 공개 비밀번호 찾기(AUTH-10)·아이디 찾기(AUTH-09)를 쓸 수 없다 — 조회가 일반 회원만 찾으므로 "없는 계정"과 같은 응답이다.
    @Test
    void 관리자_아이디로_비밀번호_찾기를_하면_없는_계정과_같은_응답() throws java.io.IOException {
        // 매퍼 SQL이 일반 회원(ROLE_USER)만 찾는다 → 관리자 아이디면 조회 결과가 없다(mock은 기본 null).
        String xml = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/mapper/user/UserAccountMapper.xml"));
        for (String id : new String[] { "selectUserByLoginIdAndEmailHmac", "selectUsersByPhoneHmac", "selectUserByEmailHmac" }) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("<select id=\"" + id + "\"[^>]*>(.*?)</select>", java.util.regex.Pattern.DOTALL)
                    .matcher(xml);
            assertThat(m.find()).isTrue();
            assertThat(m.group(1)).contains("ROLE_CODE = 'ROLE_USER'");
        }

        String admin = codeOf(() -> service.resetPassword(new AuthRequests.PasswordReset("admin01", "admin01@example.com", "token", "newpass99", "홍길동")));
        String unknown = codeOf(() -> service.resetPassword(new AuthRequests.PasswordReset("nobody", "nobody@example.com", "token", "newpass99", "홍길동")));
        assertThat(admin).isEqualTo(unknown).isEqualTo("404 ACCOUNT_NOT_FOUND");
        verify(emailVerification, never()).consume(anyString(), any(), anyString(), anyLong());
    }
}
