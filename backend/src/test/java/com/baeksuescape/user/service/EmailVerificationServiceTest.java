package com.baeksuescape.user.service;

import static com.baeksuescape.user.service.UserFixtures.CLOCK;
import static com.baeksuescape.user.service.UserFixtures.CRYPTO;
import static com.baeksuescape.user.service.UserFixtures.ENCODER;
import static com.baeksuescape.user.service.UserFixtures.HMAC;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.support.TransactionOperations;

import com.baeksuescape.global.TestKeys;
import com.baeksuescape.global.config.AvenueProperties;
import com.baeksuescape.global.exception.ApiException;
import com.baeksuescape.global.log.SystemLogMapper;
import com.baeksuescape.global.log.SystemLogService;
import com.baeksuescape.user.dto.AuthRequests;
import com.baeksuescape.user.dto.UserAccount;
import com.baeksuescape.user.dto.VerificationCode;
import com.baeksuescape.user.mapper.UserAccountMapper;
import com.baeksuescape.user.mapper.VerificationCodeMapper;

// FP-87 EmailVerificationService — 발송(중복 이메일·목적 짝), 확인(틀린 코드 횟수·5회·만료), 인증 토큰 한 번 쓰기.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EmailVerificationServiceTest {

    private static final String EMAIL = "newbie@example.com";
    private static final LocalDateTime NOW = LocalDateTime.now(CLOCK);

    @Mock
    private VerificationCodeMapper codeMapper;
    @Mock
    private UserAccountMapper userMapper;
    // FP-299 시스템 로그 저장(가짜)
    @Mock
    private SystemLogMapper systemLogMapper;

    private final List<String> sentCodes = new ArrayList<>();
    private AvenueProperties properties;
    private VerificationTokenService tokenService;
    private EmailVerificationService service;

    @BeforeEach
    void setUp() {
        properties = TestKeys.properties();
        tokenService = new VerificationTokenService(properties, CLOCK);
        service = new EmailVerificationService(codeMapper, userMapper, tokenService, (email, code, purpose) -> sentCodes.add(code),
                ENCODER, HMAC, CRYPTO, properties, CLOCK, new CodeSendGuard(TransactionOperations.withoutTransaction()),
                new AuthEventLog(new SystemLogService(systemLogMapper, TransactionOperations.withoutTransaction(), CLOCK), TransactionOperations.withoutTransaction()));
    }

    private static String codeOf(Runnable action) {
        try {
            action.run();
        } catch (ApiException e) {
            return e.getStatus().value() + " " + e.getCode();
        }
        return "no error";
    }

    private static VerificationCode row(long id, String purpose, String code, int attempts, LocalDateTime expiresAt) {
        VerificationCode row = new VerificationCode();
        row.setVerificationId(id);
        row.setPurposeCode(purpose);
        row.setTargetHmac(HMAC.email(EMAIL));
        row.setCodeHash(ENCODER.encode(code));
        row.setAttemptCount(attempts);
        row.setExpiresAt(expiresAt);
        return row;
    }

    // ---- AUTH-07 발송 ----

    @Test
    void 발송하면_해시와_HMAC만_저장하고_6자리_코드를_보낸다() {
        assertThat(service.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null)).expiresInSeconds()).isEqualTo(300);
        ArgumentCaptor<VerificationCode> saved = ArgumentCaptor.forClass(VerificationCode.class);
        verify(codeMapper).insertCode(saved.capture());
        assertThat(sentCodes).hasSize(1);
        String code = sentCodes.get(0);
        assertThat(code).matches("^\\d{6}$");
        assertThat(saved.getValue().getPurposeCode()).isEqualTo("SIGNUP");
        assertThat(saved.getValue().getChannelCode()).isEqualTo("EMAIL");
        assertThat(saved.getValue().getTargetHmac()).isEqualTo(HMAC.email(EMAIL));
        assertThat(saved.getValue().getCodeHash()).isNotEqualTo(code);
        assertThat(ENCODER.matches(code, saved.getValue().getCodeHash())).isTrue();
        assertThat(saved.getValue().getExpiresAt()).isEqualTo(NOW.plusSeconds(300));
    }

    @Test
    void 가입과_이메일_변경은_이미_가입된_이메일이면_409_재설정은_항상_보낸다() {
        given(userMapper.countByEmailHmac(HMAC.email(EMAIL))).willReturn(1);
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null)))).isEqualTo("409 DUPLICATE_EMAIL");
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(EMAIL, "CHANGE_EMAIL", null)))).isEqualTo("409 DUPLICATE_EMAIL");
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(EMAIL, "RESET_PASSWORD", "newbie01")))).isEqualTo("no error");
        ArgumentCaptor<VerificationCode> saved = ArgumentCaptor.forClass(VerificationCode.class);
        verify(codeMapper).insertCode(saved.capture());
        assertThat(saved.getValue().getPurposeCode()).isEqualTo("FIND_PASSWORD");
    }

    // FP-258 N-02-3 같은 이메일로 오늘 0시부터 10회 보냈으면 429이고 보내지 않는다. 가입 여부와 상관없이 보내는 아이디 찾기(FIND_ID)도 같다.
    @Test
    void 같은_이메일로_오늘_10회_보냈으면_목적과_상관없이_429() {
        LocalDateTime today = LocalDateTime.now(CLOCK).toLocalDate().atStartOfDay();
        given(codeMapper.countSentSince("EMAIL", HMAC.email(EMAIL), today)).willReturn(10);
        for (String purpose : new String[] { "FIND_ID", "RESET_PASSWORD", "SIGNUP" }) {
            assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(EMAIL, purpose, "newbie01")))).as(purpose)
                    .isEqualTo("429 CODE_SEND_DAILY_LIMIT");
        }
        verify(codeMapper, never()).insertCode(any());
        assertThat(sentCodes).isEmpty();
    }

    // ---- FP-295 재요청 대기·서비스 전체 하루 상한 ----

    // 같은 이메일로 마지막 코드를 만든 지 60초가 안 됐으면 429와 남은 초. 목적이 달라도 같은 이메일(HMAC)이면 막힌다.
    // 대기에 걸린 요청은 하루 횟수를 세지도, 기록을 남기지도 않는다.
    @Test
    void 같은_이메일로_60초_안에_다시_요청하면_목적과_상관없이_429와_남은_초이고_하루_횟수를_쓰지_않는다() {
        given(codeMapper.selectLatestSentAt("EMAIL", HMAC.email(EMAIL))).willReturn(NOW.minusSeconds(30));
        for (String purpose : new String[] { "SIGNUP", "FIND_ID", "RESET_PASSWORD", "CHANGE_EMAIL" }) {
            assertThatThrownBy(() -> service.send(new AuthRequests.EmailSend(EMAIL, purpose, "newbie01"))).as(purpose)
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.getStatus().value() + " " + e.getCode()).isEqualTo("429 CODE_SEND_COOLDOWN");
                        assertThat(e.getMessage()).isEqualTo("인증코드는 1분에 한 번 받을 수 있습니다. 30초 뒤 다시 시도해 주세요.");
                    });
        }
        verify(codeMapper, never()).countSentSince(anyString(), anyString(), any());
        verify(codeMapper, never()).insertCode(any());
        assertThat(sentCodes).isEmpty();
        assertThat(SystemLogAssertions.lines(systemLogMapper)).isEmpty();

        // 남은 시간은 올림(59.5초 남음 → 60초), 정확히 60초가 지나면 보낸다.
        given(codeMapper.selectLatestSentAt("EMAIL", HMAC.email(EMAIL))).willReturn(NOW.minusNanos(500_000_000));
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null)))).isEqualTo("429 CODE_SEND_COOLDOWN");
        given(codeMapper.selectLatestSentAt("EMAIL", HMAC.email(EMAIL))).willReturn(NOW.minusSeconds(60));
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null)))).isEqualTo("no error");
        assertThat(sentCodes).hasSize(1);
    }

    @Test
    void 재요청_대기_시간은_설정으로_바꾸고_0이면_기다리지_않는다() {
        given(codeMapper.selectLatestSentAt("EMAIL", HMAC.email(EMAIL))).willReturn(NOW.minusSeconds(30));
        properties.getAuth().getEmail().setResendWaitSeconds(10);
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null)))).isEqualTo("no error");

        properties.getAuth().getEmail().setResendWaitSeconds(90);
        assertThatThrownBy(() -> service.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null)))
                .hasMessage("인증코드는 90초에 한 번 받을 수 있습니다. 60초 뒤 다시 시도해 주세요.");

        properties.getAuth().getEmail().setResendWaitSeconds(0);
        org.mockito.Mockito.clearInvocations(codeMapper);
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null)))).isEqualTo("no error");
        verify(codeMapper, never()).selectLatestSentAt(anyString(), anyString());
    }

    // SMTP 모드에서 오늘 이메일 인증 기록이 상한(기본 300) 이상이면 503이고, 저장·발송 없이 시스템 로그 WARN 한 줄(주소 없음).
    @Test
    void SMTP_모드는_오늘_전체_발송이_상한이면_503과_WARN이고_보내지_않는다() {
        LocalDateTime today = NOW.toLocalDate().atStartOfDay();
        properties.getAuth().getEmail().setMode(AvenueProperties.EmailMode.SMTP);
        given(codeMapper.countChannelSince("EMAIL", today)).willReturn(300);

        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(EMAIL, "FIND_ID", null)))).isEqualTo("503 EMAIL_DAILY_LIMIT");
        assertThatThrownBy(() -> service.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null)))
                .hasMessage("오늘 인증 메일 발송량이 많아 잠시 보낼 수 없습니다. 내일 다시 시도해 주세요.");
        verify(codeMapper, never()).insertCode(any());
        assertThat(sentCodes).isEmpty();
        assertThat(SystemLogAssertions.lines(systemLogMapper)).containsExactly(
                "WARN|인증 메일 하루 발송 상한(300통) 도달 — 인증코드 보내지 않음 (이메일·아이디 찾기)|null",
                "WARN|인증 메일 하루 발송 상한(300통) 도달 — 인증코드 보내지 않음 (이메일·가입)|null");
        SystemLogAssertions.assertNoPersonalData(systemLogMapper, EMAIL, "@", "newbie");

        // 299통이면 보낸다. 상한은 설정으로 바꾼다.
        given(codeMapper.countChannelSince("EMAIL", today)).willReturn(299);
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null)))).isEqualTo("no error");
        properties.getAuth().getEmail().setDailyGlobalLimit(5);
        given(codeMapper.countChannelSince("EMAIL", today)).willReturn(5);
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null)))).isEqualTo("503 EMAIL_DAILY_LIMIT");
        assertThat(sentCodes).hasSize(1);
    }

    @Test
    void LOG_FIXED_모드는_전체_하루_상한을_보지_않는다() {
        given(codeMapper.countChannelSince(anyString(), any())).willReturn(1000);
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null)))).isEqualTo("no error");
        properties.getAuth().getEmail().setMode(AvenueProperties.EmailMode.FIXED);
        properties.getAuth().getEmail().setFixedCode("123456");
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend("other@example.com", "SIGNUP", null)))).isEqualTo("no error");
        verify(codeMapper, never()).countChannelSince(anyString(), any());
        assertThat(sentCodes).hasSize(2);
    }

    // FP-295 메일 발송이 실패하면(503 EMAIL_SEND_FAILED) 발송과 같은 트랜잭션이 되돌아가 인증 기록(=하루 발송 횟수)이 남지 않고, 발송 로그도 없다.
    //   실제 TransactionTemplate과 mock 트랜잭션 관리자로 되돌림·커밋 없음을 본다. 성공하면 커밋하고 발송 로그를 남긴다.
    @Test
    void 메일_발송이_실패하면_503이고_인증_기록을_되돌리고_발송_로그가_없다() {
        org.springframework.transaction.PlatformTransactionManager transactionManager =
                org.mockito.Mockito.mock(org.springframework.transaction.PlatformTransactionManager.class);
        org.springframework.transaction.TransactionStatus status = new org.springframework.transaction.support.SimpleTransactionStatus();
        given(transactionManager.getTransaction(any())).willReturn(status);
        List<Integer> validSeconds = new ArrayList<>();
        com.baeksuescape.user.service.email.EmailCodeSender failing = new com.baeksuescape.user.service.email.EmailCodeSender() {
            @Override
            public void send(String email, String code, String purpose) {
                throw new AssertionError("유효 시간을 넘기는 4인자 send를 불러야 한다");
            }

            @Override
            public void send(String email, String code, String purpose, int seconds) {
                validSeconds.add(seconds);
                throw AuthErrors.emailSendFailed();
            }
        };
        EmailVerificationService failingService = new EmailVerificationService(codeMapper, userMapper, tokenService, failing, ENCODER, HMAC, CRYPTO,
                properties, CLOCK, new CodeSendGuard(new org.springframework.transaction.support.TransactionTemplate(transactionManager)),
                new AuthEventLog(new SystemLogService(systemLogMapper, TransactionOperations.withoutTransaction(), CLOCK), TransactionOperations.withoutTransaction()));

        assertThatThrownBy(() -> failingService.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null)))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(503);
                    assertThat(e.getCode()).isEqualTo("EMAIL_SEND_FAILED");
                    assertThat(e.getMessage()).isEqualTo("인증 메일을 보내지 못했습니다. 잠시 후 다시 시도해 주세요.").doesNotContain(EMAIL);
                });
        assertThat(validSeconds).containsExactly(EmailVerificationService.CODE_TTL_SECONDS);
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(transactionManager, codeMapper);
        order.verify(transactionManager).getTransaction(any());
        order.verify(codeMapper).insertCode(any());
        order.verify(transactionManager).rollback(status);
        verify(transactionManager, never()).commit(any());
        assertThat(SystemLogAssertions.lines(systemLogMapper)).isEmpty();

        // 같은 틀로 성공하면 커밋하고 발송 로그(INFO)를 남긴다.
        org.springframework.transaction.PlatformTransactionManager okManager =
                org.mockito.Mockito.mock(org.springframework.transaction.PlatformTransactionManager.class);
        org.springframework.transaction.TransactionStatus okStatus = new org.springframework.transaction.support.SimpleTransactionStatus();
        given(okManager.getTransaction(any())).willReturn(okStatus);
        EmailVerificationService okService = new EmailVerificationService(codeMapper, userMapper, tokenService, (email, code, purpose) -> sentCodes.add(code),
                ENCODER, HMAC, CRYPTO, properties, CLOCK, new CodeSendGuard(new org.springframework.transaction.support.TransactionTemplate(okManager)),
                new AuthEventLog(new SystemLogService(systemLogMapper, TransactionOperations.withoutTransaction(), CLOCK), TransactionOperations.withoutTransaction()));
        okService.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null));
        verify(okManager).commit(okStatus);
        assertThat(SystemLogAssertions.lines(systemLogMapper)).containsExactly("INFO|인증코드 발송 (이메일·가입)|null");
    }

    @Test
    void 모르는_목적과_틀린_이메일_형식은_400() {
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(EMAIL, "UNKNOWN", null)))).isEqualTo("400 INVALID_INPUT");
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend("not-an-email", "SIGNUP", null)))).isEqualTo("400 INVALID_INPUT");
    }

    // FP-258 이메일 규칙 — 한글·점 연속·처음/끝 점·허용하지 않는 기호·밑줄 도메인·짧은 최상위 도메인은 보내지 않고 400.
    @Test
    void 규칙에_맞지_않는_이메일은_발송하지_않고_400() {
        for (String email : new String[] { "홍길동@example.com", "newbie@예시.com", "a..b@example.com", ".ab@example.com", "ab.@example.com",
                "a+b@example.com", "ab@ex_ample.com", "ab@example-.com", "ab@example.c", "ab@@example.com" }) {
            assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(email, "SIGNUP", null)))).as(email).isEqualTo("400 INVALID_INPUT");
        }
        verify(codeMapper, never()).insertCode(any());
        assertThat(sentCodes).isEmpty();
    }

    // FP-258 새 이메일 규칙은 가입·이메일 변경만. 아이디·비밀번호 찾기는 + 같은 글자가 든 기존 이메일도 보내고, 기본 형식이 틀리면 400.
    @Test
    void 찾기와_재설정은_기존_이메일_형식도_보내고_가입과_변경은_새_규칙으로_막는다() {
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(" A+B@Example.com ", "FIND_ID", null)))).isEqualTo("no error");
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend("a+b@example.com", "RESET_PASSWORD", "newbie01")))).isEqualTo("no error");
        assertThat(sentCodes).hasSize(2);
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend("a+b@example.com", "SIGNUP", null)))).isEqualTo("400 INVALID_INPUT");
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend("a+b@example.com", "CHANGE_EMAIL", null)))).isEqualTo("400 INVALID_INPUT");
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend("not-an-email", "FIND_ID", null)))).isEqualTo("400 INVALID_INPUT");
        assertThat(sentCodes).hasSize(2);
    }

    // FP-295 리뷰: 받는 주소는 하나 — 찾기·재설정 기본 형식도 주소 목록·표시 이름으로 읽힐 글자, 공백·제어 문자가 있으면 400(보내지 않음).
    @Test
    void 찾기와_재설정은_주소_구분_문자가_든_이메일을_400으로_막고_더하기_점_주소는_보낸다() {
        List<String> rejected = List.of("a,b@example.com", "a@example.com,b@example.com", "a;b@example.com", "<a@example.com>",
                "\"a\"@example.com", "a(b)@example.com", "a[b]@example.com", "a\\b@example.com", "a:b@example.com",
                "a b@example.com", "a\tb@example.com", "a" + (char) 1 + "b@example.com", "a" + (char) 0x7F + "b@example.com",
                "a" + (char) 0x3000 + "b@example.com", "a" + (char) 0xFEFF + "b@example.com", "a@example.com;b");
        for (String email : rejected) {
            assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(email, "FIND_ID", null)))).as(email).isEqualTo("400 INVALID_INPUT");
            assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(email, "RESET_PASSWORD", "newbie01")))).as(email)
                    .isEqualTo("400 INVALID_INPUT");
        }
        assertThat(sentCodes).isEmpty();

        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend("a+b@example.com", "FIND_ID", null)))).isEqualTo("no error");
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend("first.last_x-y@example.co.kr", "RESET_PASSWORD", "newbie01"))))
                .isEqualTo("no error");
        assertThat(sentCodes).hasSize(2);
    }

    // FP-258 대문자·앞뒤 공백이 있는 이메일은 소문자로 바꿔 판정하고, 그 주소로 보낸다(HMAC도 같은 값).
    @Test
    void 대문자_이메일은_소문자로_바꿔_보낸다() {
        List<String> sentTo = new ArrayList<>();
        EmailVerificationService capturing = new EmailVerificationService(codeMapper, userMapper, tokenService,
                (email, code, purpose) -> sentTo.add(email), ENCODER, HMAC, CRYPTO, properties, CLOCK,
                new CodeSendGuard(TransactionOperations.withoutTransaction()),
                new AuthEventLog(new SystemLogService(systemLogMapper, TransactionOperations.withoutTransaction(), CLOCK), TransactionOperations.withoutTransaction()));
        capturing.send(new AuthRequests.EmailSend(" NewBie@Example.COM ", "SIGNUP", null));
        assertThat(sentTo).containsExactly(EMAIL);
        ArgumentCaptor<VerificationCode> saved = ArgumentCaptor.forClass(VerificationCode.class);
        verify(codeMapper).insertCode(saved.capture());
        assertThat(saved.getValue().getTargetHmac()).isEqualTo(HMAC.email(EMAIL));
    }

    // FP-258 재설정 목적의 이름이 틀리면 코드를 보기 전에 400 name 칸이고, 시도 횟수를 올리지 않는다.
    // FP-297 가입 형식은 보지 않고 빈 값·50자 초과만 막는다.
    @Test
    void 재설정_확인의_이름이_비었거나_50자를_넘으면_400_name_칸() {
        for (String name : new String[] { "", "  ", "가".repeat(AccountRules.NAME_MAX + 1) }) {
            assertThatThrownBy(() -> service.verify(new AuthRequests.EmailVerify(EMAIL, "000000", "RESET_PASSWORD", "newbie01", name)))
                    .as(name)
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.getCode()).isEqualTo("INVALID_INPUT");
                        assertThat(e.getFieldErrors().get(0).field()).isEqualTo("name");
                    });
        }
        verify(codeMapper, never()).selectLatest(anyString(), anyString());
        verify(codeMapper, never()).increaseAttempt(anyLong());
    }

    @Test
    void FIXED_모드는_고정_코드를_쓴다() {
        properties.getAuth().getEmail().setMode(AvenueProperties.EmailMode.FIXED);
        properties.getAuth().getEmail().setFixedCode("111111");
        service.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null));
        assertThat(sentCodes).containsExactly("111111");
    }

    // ---- AUTH-08 확인 ----

    @Test
    void 맞는_코드면_확인을_기록하고_인증_토큰을_준다() {
        given(codeMapper.selectLatest("SIGNUP", HMAC.email(EMAIL))).willReturn(row(5L, "SIGNUP", "123456", 0, NOW.plusMinutes(3)));
        String token = service.verify(new AuthRequests.EmailVerify(EMAIL, "123456", "SIGNUP", null, null)).verificationToken();
        assertThat(tokenService.parse(token)).contains(new VerificationTokenService.Claim(5L, "SIGNUP", HMAC.email(EMAIL)));
        verify(codeMapper).markVerified(eq(5L), isNull(), eq(NOW), eq(NOW.plusMinutes(10)));
    }

    @Test
    void 틀린_코드는_400이고_시도_횟수를_올린다() {
        given(codeMapper.selectLatest("SIGNUP", HMAC.email(EMAIL))).willReturn(row(5L, "SIGNUP", "123456", 0, NOW.plusMinutes(3)));
        assertThat(codeOf(() -> service.verify(new AuthRequests.EmailVerify(EMAIL, "000000", "SIGNUP", null, null)))).isEqualTo("400 INVALID_VERIFICATION_CODE");
        verify(codeMapper).increaseAttempt(5L);
    }

    @Test
    void 다섯_번_틀린_코드와_만료된_코드와_이미_확인한_코드는_맞아도_400() {
        given(codeMapper.selectLatest("SIGNUP", HMAC.email(EMAIL))).willReturn(row(5L, "SIGNUP", "123456", 5, NOW.plusMinutes(3)));
        assertThat(codeOf(() -> service.verify(new AuthRequests.EmailVerify(EMAIL, "123456", "SIGNUP", null, null)))).isEqualTo("400 INVALID_VERIFICATION_CODE");

        given(codeMapper.selectLatest("SIGNUP", HMAC.email(EMAIL))).willReturn(row(6L, "SIGNUP", "123456", 0, NOW.minusSeconds(1)));
        assertThat(codeOf(() -> service.verify(new AuthRequests.EmailVerify(EMAIL, "123456", "SIGNUP", null, null)))).isEqualTo("400 INVALID_VERIFICATION_CODE");

        VerificationCode verified = row(7L, "SIGNUP", "123456", 0, NOW.plusMinutes(3));
        verified.setVerifiedAt(NOW.minusMinutes(1));
        given(codeMapper.selectLatest("SIGNUP", HMAC.email(EMAIL))).willReturn(verified);
        assertThat(codeOf(() -> service.verify(new AuthRequests.EmailVerify(EMAIL, "123456", "SIGNUP", null, null)))).isEqualTo("400 INVALID_VERIFICATION_CODE");

        verify(codeMapper, never()).increaseAttempt(anyLong());
        verify(codeMapper, never()).markVerified(anyLong(), any(), any(), any());
    }

    @Test
    void 재설정_목적은_아이디와_이메일과_이름이_같은_계정이_있어야_한다() {
        given(codeMapper.selectLatest("FIND_PASSWORD", HMAC.email(EMAIL))).willReturn(row(5L, "FIND_PASSWORD", "123456", 0, NOW.plusMinutes(3)));
        assertThat(codeOf(() -> service.verify(new AuthRequests.EmailVerify(EMAIL, "123456", "RESET_PASSWORD", "nobody", "홍길동")))).isEqualTo("404 ACCOUNT_NOT_FOUND");

        given(userMapper.selectUserByLoginIdAndEmailHmac("newbie01", HMAC.email(EMAIL))).willReturn(UserFixtures.user(42L, "newbie01"));
        // FP-258 이름이 다르면 아이디·이메일이 맞아도 같은 404이고, 코드는 확인 처리되지 않는다.
        // FP-258 이름이 비었거나 형식이 틀리면(가입과 같은 규칙) 코드를 보기 전에 400 INVALID_INPUT(name 칸)이다.
        assertThat(codeOf(() -> service.verify(new AuthRequests.EmailVerify(EMAIL, "123456", "RESET_PASSWORD", "newbie01", "김철수")))).isEqualTo("404 ACCOUNT_NOT_FOUND");
        assertThat(codeOf(() -> service.verify(new AuthRequests.EmailVerify(EMAIL, "123456", "RESET_PASSWORD", "newbie01", null)))).isEqualTo("400 INVALID_INPUT");
        verify(codeMapper, never()).markVerified(anyLong(), any(), any(), any());

        // FP-258 아이디·이메일은 소문자로 바꿔 찾는다.
        service.verify(new AuthRequests.EmailVerify(" NewBie@Example.com ", "123456", "RESET_PASSWORD", " NEWBIE01 ", "홍길동"));
        verify(codeMapper).markVerified(eq(5L), eq(42L), any(), any());
    }

    // FP-297 숫자가 든 이름(시연 회원 "합성회원000001")도 저장된 이름과 같으면 통과한다.
    @Test
    void 재설정_확인은_숫자가_든_이름도_저장된_이름과_같으면_통과한다() {
        given(codeMapper.selectLatest("FIND_PASSWORD", HMAC.email(EMAIL))).willReturn(row(5L, "FIND_PASSWORD", "123456", 0, NOW.plusMinutes(3)));
        UserAccount seeded = UserFixtures.user(42L, "newbie01");
        seeded.setNameEnc(CRYPTO.encrypt("합성회원000001"));
        given(userMapper.selectUserByLoginIdAndEmailHmac("newbie01", HMAC.email(EMAIL))).willReturn(seeded);
        service.verify(new AuthRequests.EmailVerify(EMAIL, "123456", "RESET_PASSWORD", "newbie01", "합성회원000001"));
        verify(codeMapper).markVerified(eq(5L), eq(42L), any(), any());
    }

    // FP-297 관리자가 잠근 회원은 코드가 맞아도 423 ACCOUNT_LOCKED_BY_ADMIN이고 코드는 확인 처리하지 않는다. 10회 실패 잠금(AUTO_FAIL)은 통과한다.
    @Test
    void 재설정_확인은_관리자가_잠근_회원이면_423이고_10회_실패_잠금은_통과한다() {
        given(codeMapper.selectLatest("FIND_PASSWORD", HMAC.email(EMAIL))).willReturn(row(5L, "FIND_PASSWORD", "123456", 0, NOW.plusMinutes(3)));
        UserAccount locked = UserFixtures.account(42L, "newbie01", UserAccount.ROLE_USER, UserAccount.LOCKED);
        locked.setLockTypeCode(UserAccount.LOCK_ADMIN);
        given(userMapper.selectUserByLoginIdAndEmailHmac("newbie01", HMAC.email(EMAIL))).willReturn(locked);
        assertThat(codeOf(() -> service.verify(new AuthRequests.EmailVerify(EMAIL, "123456", "RESET_PASSWORD", "newbie01", "홍길동"))))
                .isEqualTo("423 ACCOUNT_LOCKED_BY_ADMIN");
        verify(codeMapper, never()).markVerified(anyLong(), any(), any(), any());

        locked.setLockTypeCode(UserAccount.LOCK_AUTO_FAIL);
        service.verify(new AuthRequests.EmailVerify(EMAIL, "123456", "RESET_PASSWORD", "newbie01", "홍길동"));
        verify(codeMapper).markVerified(eq(5L), eq(42L), any(), any());
    }

    // ---- FP-299 N-28-1 시스템 로그 ----

    // 보낸 발송은 목적별 INFO 한 줄(이메일·코드 없이), 거절된 발송(409 중복)은 남기지 않는다.
    @Test
    void 발송은_목적별로_INFO_로그를_남기고_거절된_발송은_남기지_않는다() {
        for (String purpose : new String[] { "SIGNUP", "FIND_ID", "RESET_PASSWORD", "CHANGE_EMAIL" }) {
            service.send(new AuthRequests.EmailSend(EMAIL, purpose, null));
        }
        given(userMapper.countByEmailHmac(HMAC.email(EMAIL))).willReturn(1);
        assertThat(codeOf(() -> service.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null)))).isEqualTo("409 DUPLICATE_EMAIL");

        assertThat(SystemLogAssertions.lines(systemLogMapper)).containsExactly(
                "INFO|인증코드 발송 (이메일·가입)|null",
                "INFO|인증코드 발송 (이메일·아이디 찾기)|null",
                "INFO|인증코드 발송 (이메일·비밀번호 찾기)|null",
                "INFO|인증코드 발송 (이메일·이메일 변경)|null");
        SystemLogAssertions.assertNoPersonalData(systemLogMapper, sentCodes.toArray(String[]::new));
        SystemLogAssertions.assertNoPersonalData(systemLogMapper, EMAIL, "@", "newbie");
    }

    // 코드를 맞힌 뒤 정보가 맞지 않거나(404) 관리자가 잠근 계정(423)이면 WARN 한 줄. 틀린 코드는 남기지 않고 시도 횟수는 지금처럼 저장한다.
    @Test
    void 재설정_확인의_정보_불일치와_관리자_잠금_거절을_WARN으로_남긴다() {
        given(codeMapper.selectLatest("FIND_PASSWORD", HMAC.email(EMAIL))).willReturn(row(5L, "FIND_PASSWORD", "123456", 0, NOW.plusMinutes(3)));
        assertThat(codeOf(() -> service.verify(new AuthRequests.EmailVerify(EMAIL, "000000", "RESET_PASSWORD", "newbie01", "홍길동"))))
                .isEqualTo("400 INVALID_VERIFICATION_CODE");
        verify(codeMapper).increaseAttempt(5L);
        assertThat(codeOf(() -> service.verify(new AuthRequests.EmailVerify(EMAIL, "123456", "RESET_PASSWORD", "nobody77", "홍길동"))))
                .isEqualTo("404 ACCOUNT_NOT_FOUND");
        UserAccount locked = UserFixtures.account(42L, "newbie01", UserAccount.ROLE_USER, UserAccount.LOCKED);
        locked.setLockTypeCode(UserAccount.LOCK_ADMIN);
        given(userMapper.selectUserByLoginIdAndEmailHmac("newbie01", HMAC.email(EMAIL))).willReturn(locked);
        assertThat(codeOf(() -> service.verify(new AuthRequests.EmailVerify(EMAIL, "123456", "RESET_PASSWORD", "newbie01", "홍길동"))))
                .isEqualTo("423 ACCOUNT_LOCKED_BY_ADMIN");

        assertThat(SystemLogAssertions.lines(systemLogMapper)).containsExactly(
                "WARN|비밀번호 찾기 정보 불일치 (no***)|null",
                "WARN|비밀번호 찾기 거절 — 관리자 잠금 계정 (ne***)|42");
        SystemLogAssertions.assertNoPersonalData(systemLogMapper, "홍길동", "nobody77", "newbie01", "123456", "@");
    }

    // 로그 저장이 실패해도 발송 응답과 확인 오류(404)는 그대로다.
    @Test
    void 로그_저장이_실패해도_발송과_확인_응답은_그대로다() {
        given(systemLogMapper.insertLog(anyString(), anyString(), anyString(), any(), any())).willThrow(new IllegalStateException("db down"));
        assertThat(service.send(new AuthRequests.EmailSend(EMAIL, "SIGNUP", null)).expiresInSeconds()).isEqualTo(300);
        given(codeMapper.selectLatest("FIND_PASSWORD", HMAC.email(EMAIL))).willReturn(row(5L, "FIND_PASSWORD", "123456", 0, NOW.plusMinutes(3)));
        assertThat(codeOf(() -> service.verify(new AuthRequests.EmailVerify(EMAIL, "123456", "RESET_PASSWORD", "nobody77", "홍길동"))))
                .isEqualTo("404 ACCOUNT_NOT_FOUND");
    }

    @Test
    void 아이디_찾기_목적은_가입_여부와_상관없이_보내고_확인에서_계정을_보지_않는다() {
        given(userMapper.countByEmailHmac(HMAC.email(EMAIL))).willReturn(1);
        service.send(new AuthRequests.EmailSend(EMAIL, "FIND_ID", null));
        ArgumentCaptor<VerificationCode> saved = ArgumentCaptor.forClass(VerificationCode.class);
        verify(codeMapper).insertCode(saved.capture());
        assertThat(saved.getValue().getPurposeCode()).isEqualTo("FIND_ID");
        assertThat(sentCodes).hasSize(1);

        given(codeMapper.selectLatest("FIND_ID", HMAC.email(EMAIL))).willReturn(row(7L, "FIND_ID", "123456", 0, NOW.plusMinutes(3)));
        assertThat(service.verify(new AuthRequests.EmailVerify(EMAIL, "123456", "FIND_ID", null, null)).verificationToken()).isNotBlank();
        verify(codeMapper).markVerified(eq(7L), isNull(), any(), any());
        verify(userMapper, never()).selectUserByLoginIdAndEmailHmac(any(), any());
    }

    // ---- 인증 토큰 한 번 쓰기 ----

    private VerificationCode verifiedRow(long id, String purpose, Long userId) {
        VerificationCode row = row(id, purpose, "123456", 0, NOW.plusMinutes(10));
        row.setVerifiedAt(NOW);
        row.setUserId(userId);
        return row;
    }

    @Test
    void 인증_토큰은_목적과_이메일이_같을_때_한_번만_쓴다() {
        String token = tokenService.issue(5L, "SIGNUP", HMAC.email(EMAIL));
        given(codeMapper.selectById(5L)).willReturn(verifiedRow(5L, "SIGNUP", null));
        given(codeMapper.consume(eq(5L), any())).willReturn(1, 0);

        assertThat(codeOf(() -> service.consume(token, EmailPurpose.SIGNUP, " Newbie@Example.com ", null))).isEqualTo("no error");
        assertThat(codeOf(() -> service.consume(token, EmailPurpose.SIGNUP, EMAIL, null))).isEqualTo("400 EMAIL_VERIFICATION_REQUIRED");
    }

    @Test
    void 다른_이메일_다른_목적_다른_계정_깨진_토큰은_쓰지_못한다() {
        String token = tokenService.issue(5L, "FIND_PASSWORD", HMAC.email(EMAIL));
        given(codeMapper.selectById(5L)).willReturn(verifiedRow(5L, "FIND_PASSWORD", 42L));
        given(codeMapper.consume(eq(5L), any())).willReturn(1);

        assertThat(codeOf(() -> service.consume(token, EmailPurpose.RESET_PASSWORD, "other@example.com", 42L))).isEqualTo("400 EMAIL_VERIFICATION_REQUIRED");
        assertThat(codeOf(() -> service.consume(token, EmailPurpose.SIGNUP, EMAIL, null))).isEqualTo("400 EMAIL_VERIFICATION_REQUIRED");
        assertThat(codeOf(() -> service.consume(token, EmailPurpose.RESET_PASSWORD, EMAIL, 43L))).isEqualTo("400 EMAIL_VERIFICATION_REQUIRED");
        assertThat(codeOf(() -> service.consume("broken", EmailPurpose.RESET_PASSWORD, EMAIL, 42L))).isEqualTo("400 EMAIL_VERIFICATION_REQUIRED");
        assertThat(codeOf(() -> service.consume(token, EmailPurpose.RESET_PASSWORD, EMAIL, 42L))).isEqualTo("no error");
    }
}
