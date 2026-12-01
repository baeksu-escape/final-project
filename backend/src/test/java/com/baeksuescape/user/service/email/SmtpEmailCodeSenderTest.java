package com.baeksuescape.user.service.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import com.baeksuescape.global.TestKeys;
import com.baeksuescape.global.config.AvenueProperties;
import com.baeksuescape.global.exception.ApiException;

import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

/**
 * FP-295 SmtpEmailCodeSender — 실제 메일 서버 대신 mock JavaMailSender로 만든 메일(MimeMessage)을 들여다본다(실제 발송 없음, 실제 주소·비밀번호 없음).
 * 목적별 제목, UTF-8 텍스트·HTML, 인증코드·유효 시간·무시 안내, 개인정보 없음, 보내는 주소 규칙, 발송 실패 503, 잠금 알림 메일을 본다.
 */
@ExtendWith(OutputCaptureExtension.class)
class SmtpEmailCodeSenderTest {

    private static final String TO = "receiver.test@example.com";
    private static final String SENDER_ACCOUNT = "sender.test@example.com";

    private final JavaMailSender mailSender = mock(JavaMailSender.class);
    private AvenueProperties properties;

    @BeforeEach
    void setUp() {
        properties = TestKeys.properties();
        given(mailSender.createMimeMessage()).willAnswer(invocation -> new MimeMessage(Session.getInstance(new Properties())));
    }

    private MimeMessage sentMessage() throws Exception {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender, org.mockito.Mockito.atLeastOnce()).send(captor.capture());
        MimeMessage message = captor.getValue();
        // 실제 발송 직전처럼 머리글(Content-Type 등)을 채운다.
        message.saveChanges();
        return message;
    }

    // 메일 안의 글 부분을 "content-type → 글"로 모은다(mixed·related·alternative 안쪽까지).
    private static Map<String, String> textParts(Part part) throws Exception {
        Map<String, String> parts = new LinkedHashMap<>();
        collect(part, parts);
        return parts;
    }

    private static void collect(Part part, Map<String, String> parts) throws Exception {
        if (part.isMimeType("text/*")) {
            parts.put(part.getContentType().toLowerCase(), (String) part.getContent());
        } else if (part.getContent() instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) collect(multipart.getBodyPart(i), parts);
        }
    }

    @Test
    void 목적별_제목과_UTF8_텍스트_HTML에_코드_유효시간_무시_안내가_있고_개인정보는_없다() throws Exception {
        Map<String, String> subjects = new LinkedHashMap<>();
        subjects.put("SIGNUP", "[Avenue] 회원가입 인증코드");
        subjects.put("FIND_ID", "[Avenue] 아이디 찾기 인증코드");
        subjects.put("RESET_PASSWORD", "[Avenue] 비밀번호 찾기 인증코드");
        subjects.put("CHANGE_EMAIL", "[Avenue] 이메일 변경 인증코드");
        subjects.put("ADMIN_LOGIN", "[Avenue] 관리자 로그인 인증코드");
        subjects.put("SOMETHING_ELSE", "[Avenue] 이메일 인증코드");
        properties.getAuth().getEmail().setFrom("from.test@example.com");
        SmtpEmailCodeSender sender = new SmtpEmailCodeSender(mailSender, SENDER_ACCOUNT, properties);

        List<String> seen = new ArrayList<>();
        for (Map.Entry<String, String> entry : subjects.entrySet()) {
            org.mockito.Mockito.clearInvocations(mailSender);
            sender.send(TO, "482915", entry.getKey(), 300);
            MimeMessage message = sentMessage();
            seen.add(message.getSubject());
            assertThat(message.getHeader("Subject")[0]).as("제목은 UTF-8로 인코딩").containsIgnoringCase("UTF-8");
            assertThat(((InternetAddress) message.getFrom()[0]).getAddress()).isEqualTo("from.test@example.com");
            assertThat(((InternetAddress) message.getFrom()[0]).getPersonal()).isEqualTo("Avenue");
            assertThat(((InternetAddress) message.getAllRecipients()[0]).getAddress()).isEqualTo(TO);

            Map<String, String> parts = textParts(message);
            assertThat(parts.keySet()).as("텍스트 대안과 HTML").anyMatch(type -> type.startsWith("text/plain") && type.contains("utf-8"))
                    .anyMatch(type -> type.startsWith("text/html") && type.contains("utf-8"));
            for (String body : parts.values()) {
                assertThat(body).contains("482915", "5분", "본인이 요청하지 않았다면");
                assertThat(body).doesNotContain(TO, "홍길동", "employee");
            }
        }
        assertThat(seen).containsExactlyElementsOf(subjects.values());

        // 유효 시간은 받은 값으로 적는다(올림). 3인자 send는 이메일 인증 유효 시간(300초)을 쓴다.
        org.mockito.Mockito.clearInvocations(mailSender);
        sender.send(TO, "111111", "SIGNUP", 600);
        assertThat(textParts(sentMessage()).values()).allMatch(body -> body.contains("10분"));
        org.mockito.Mockito.clearInvocations(mailSender);
        sender.send(TO, "222222", "SIGNUP");
        assertThat(textParts(sentMessage()).values()).allMatch(body -> body.contains("5분"));
    }

    @Test
    void 보내는_주소가_비면_보내는_계정을_쓰고_둘_다_없거나_메일_서버가_없으면_시작할_때_멈춘다() throws Exception {
        properties.getAuth().getEmail().setFrom(" ");
        new SmtpEmailCodeSender(mailSender, SENDER_ACCOUNT, properties).send(TO, "123456", "SIGNUP", 300);
        assertThat(((InternetAddress) sentMessage().getFrom()[0]).getAddress()).isEqualTo(SENDER_ACCOUNT);

        assertThatThrownBy(() -> new SmtpEmailCodeSender(mailSender, null, properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("avenue.auth.email.from")
                .hasMessageContaining("SPRING_MAIL_USERNAME");
        assertThatThrownBy(() -> new SmtpEmailCodeSender(mailSender, " ", properties)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SmtpEmailCodeSender(null, SENDER_ACCOUNT, properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SPRING_MAIL_HOST");
    }

    // 보낸 사람으로 실제 보낸 From 머리글을 꺼낸다.
    private InternetAddress sentFrom(String from, String fromName) throws Exception {
        org.mockito.Mockito.clearInvocations(mailSender);
        properties.getAuth().getEmail().setFrom(from);
        properties.getAuth().getEmail().setFromName(fromName);
        new SmtpEmailCodeSender(mailSender, SENDER_ACCOUNT, properties).send(TO, "123456", "FIND_ID", 300);
        return (InternetAddress) sentMessage().getFrom()[0];
    }

    @Test
    void 보낸_사람은_표시_이름_Avenue와_보내는_주소이고_공백이면_주소만_from에_이름이_있으면_그대로다() throws Exception {
        // 설정 안 함·빈 값 → "Avenue <보내는 계정>"
        InternetAddress unset = sentFrom(null, null);
        assertThat(unset.getPersonal()).isEqualTo("Avenue");
        assertThat(unset.getAddress()).isEqualTo(SENDER_ACCOUNT);
        assertThat(sentMessage().getHeader("From")[0]).isEqualTo("Avenue <" + SENDER_ACCOUNT + ">");
        assertThat(sentFrom("", "").getPersonal()).isEqualTo("Avenue");

        // 공백만 → 이름 없이 주소만
        InternetAddress addressOnly = sentFrom(null, " ");
        assertThat(addressOnly.getPersonal()).isNull();
        assertThat(sentMessage().getHeader("From")[0]).isEqualTo(SENDER_ACCOUNT);

        // 한글 이름은 UTF-8로 인코딩해 넣는다(앞뒤 공백은 뺌).
        InternetAddress korean = sentFrom("from.test@example.com", " 에비뉴 알림 ");
        assertThat(korean.getPersonal()).isEqualTo("에비뉴 알림");
        assertThat(korean.getAddress()).isEqualTo("from.test@example.com");
        assertThat(sentMessage().getHeader("From")[0]).containsIgnoringCase("=?UTF-8?").endsWith("<from.test@example.com>");

        // from에 이미 "이름 <주소>"가 있으면 from-name보다 그 값을 쓴다.
        InternetAddress given = sentFrom("보내는곳 <named.test@example.com>", "다른이름");
        assertThat(given.getPersonal()).isEqualTo("보내는곳");
        assertThat(given.getAddress()).isEqualTo("named.test@example.com");
        assertThat(sentMessage().getHeader("From")[0]).containsIgnoringCase("=?UTF-8?").doesNotContain("다른이름");

        // 주소 형식이 틀리면 시작할 때 멈추고, 문구에 값은 없다.
        properties.getAuth().getEmail().setFrom("not an address<<");
        properties.getAuth().getEmail().setFromName(null);
        assertThatThrownBy(() -> new SmtpEmailCodeSender(mailSender, SENDER_ACCOUNT, properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("avenue.auth.email.from")
                .hasMessageNotContaining("not an address");
    }

    @Test
    void 메일_서버_오류는_503_EMAIL_SEND_FAILED이고_문구와_로그에_받는_주소가_없다(CapturedOutput output) {
        SmtpEmailCodeSender sender = new SmtpEmailCodeSender(mailSender, SENDER_ACCOUNT, properties);
        willThrow(new MailSendException("550 rejected recipient " + TO)).given(mailSender).send(any(MimeMessage.class));

        assertThatThrownBy(() -> sender.send(TO, "123456", "RESET_PASSWORD", 300))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(503);
                    assertThat(e.getCode()).isEqualTo("EMAIL_SEND_FAILED");
                    assertThat(e.getMessage()).isEqualTo("인증 메일을 보내지 못했습니다. 잠시 후 다시 시도해 주세요.").doesNotContain(TO);
                });
        assertThatThrownBy(() -> sender.sendAccountLocked(TO)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getCode()).isEqualTo("EMAIL_SEND_FAILED"));
        assertThat(output.getAll()).contains("메일 발송 실패 kind=RESET_PASSWORD type=MailSendException")
                .doesNotContain(TO, "550 rejected", "123456");
    }

    // FP-295 리뷰: 받는 주소가 여러 개·표시 이름·그룹으로 해석되면 메일을 만들거나 보내지 않고 503 EMAIL_SEND_FAILED(잠금 알림 포함).
    //   로그에는 목적과 예외 종류만 남고 주소 원문은 없다. + 주소는 받는 사람 정확히 1명으로 보낸다.
    @Test
    void 받는_주소가_하나로_해석되지_않으면_보내지_않고_503이며_로그에_주소가_없다(CapturedOutput output) throws Exception {
        SmtpEmailCodeSender sender = new SmtpEmailCodeSender(mailSender, SENDER_ACCOUNT, properties);
        List<String> bad = new ArrayList<>(List.of("a,b@example.com", "x.list@example.com, y.list@example.com", "이름 <named.to@example.com>",
                "group.to: m1@example.com;", "a;b@example.com"));
        bad.add(null);
        for (String to : bad) {
            assertThatThrownBy(() -> sender.send(to, "654321", "FIND_ID", 300)).as(String.valueOf(to))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.getStatus().value()).isEqualTo(503);
                        assertThat(e.getCode()).isEqualTo("EMAIL_SEND_FAILED");
                    });
            assertThatThrownBy(() -> sender.sendAccountLocked(to)).as(String.valueOf(to))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("EMAIL_SEND_FAILED"));
        }
        org.mockito.Mockito.verify(mailSender, org.mockito.Mockito.never()).createMimeMessage();
        org.mockito.Mockito.verify(mailSender, org.mockito.Mockito.never()).send(any(MimeMessage.class));
        assertThat(output.getAll()).contains("메일 발송 실패 kind=FIND_ID type=AddressException",
                "메일 발송 실패 kind=ACCOUNT_LOCKED type=AddressException")
                .doesNotContain("a,b@example", "x.list@", "y.list@", "named.to@", "group.to", "m1@example", "654321");

        sender.send("a+b@example.com", "123456", "FIND_ID", 300);
        MimeMessage message = sentMessage();
        assertThat(message.getAllRecipients()).hasSize(1);
        assertThat(((InternetAddress) message.getAllRecipients()[0]).getAddress()).isEqualTo("a+b@example.com");
        assertThat(message.getHeader("To")[0]).isEqualTo("a+b@example.com");
    }

    // 실제 시작과 같은 연결: Spring 메일 자동 설정(spring.mail.host·username = 환경변수 SPRING_MAIL_HOST·USERNAME) + example의 smtp 줄 + mode=SMTP.
    //   avenue.auth.email.from 없이도 뜨고 보내는 계정을 쓴다. 계정도 없으면 시작이 멈춘다. LOG 모드면 이 발송기는 뜨지 않는다.
    @Test
    void SMTP_모드는_메일_서버와_계정_설정만으로_뜨고_계정이_없으면_멈춘다() {
        org.springframework.boot.test.context.runner.ApplicationContextRunner runner = new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withConfiguration(org.springframework.boot.autoconfigure.AutoConfigurations.of(
                        org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration.class))
                .withBean(AvenueProperties.class, TestKeys::properties)
                .withUserConfiguration(SmtpEmailCodeSender.class, LogEmailCodeSender.class)
                .withPropertyValues("spring.mail.port=587", "spring.mail.properties.mail.smtp.auth=true",
                        "spring.mail.properties.mail.smtp.starttls.enable=true", "spring.mail.properties.mail.smtp.connectiontimeout=5000");

        runner.withPropertyValues("avenue.auth.email.mode=SMTP", "spring.mail.host=smtp.example.test", "spring.mail.username=" + SENDER_ACCOUNT)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(EmailCodeSender.class).getBean(EmailCodeSender.class).isInstanceOf(SmtpEmailCodeSender.class);
                    assertThat(context.getBean(JavaMailSender.class)).isInstanceOfSatisfying(
                            org.springframework.mail.javamail.JavaMailSenderImpl.class,
                            impl -> assertThat(impl.getJavaMailProperties()).containsEntry("mail.smtp.starttls.enable", "true"));
                });
        runner.withPropertyValues("avenue.auth.email.mode=SMTP", "spring.mail.host=smtp.example.test")
                .run(context -> assertThat(context).hasFailed().getFailure().hasStackTraceContaining("SPRING_MAIL_USERNAME"));
        runner.withPropertyValues("avenue.auth.email.mode=SMTP")
                .run(context -> assertThat(context).hasFailed().getFailure().hasStackTraceContaining("SPRING_MAIL_HOST"));
        runner.run(context -> assertThat(context).hasSingleBean(EmailCodeSender.class).getBean(EmailCodeSender.class)
                .isInstanceOf(LogEmailCodeSender.class));
    }

    @Test
    void 잠금_알림_메일은_잠김과_비밀번호_찾기로_푸는_법을_알린다() throws Exception {
        new SmtpEmailCodeSender(mailSender, SENDER_ACCOUNT, properties).sendAccountLocked(TO);
        MimeMessage message = sentMessage();
        assertThat(message.getSubject()).isEqualTo("[Avenue] 계정이 잠겼습니다");
        Map<String, String> parts = textParts(message);
        assertThat(parts).hasSize(2);
        for (String body : parts.values()) {
            assertThat(body).contains("10회", "잠", "비밀번호 찾기", "새 비밀번호").doesNotContain(TO);
        }
    }
}
