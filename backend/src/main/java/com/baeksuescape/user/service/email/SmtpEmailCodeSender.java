package com.baeksuescape.user.service.email;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import com.baeksuescape.global.config.AvenueProperties;
import com.baeksuescape.user.service.AuthErrors;
import com.baeksuescape.user.service.EmailVerificationService;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

// FP-87 SMTP 모드 — 실제 메일로 인증코드를 보낸다. 메일 서버는 spring.mail.*(환경변수 SPRING_MAIL_HOST·PORT·USERNAME·PASSWORD).
// FP-295 Gmail 등 실제 발송 보강:
//   - 보내는 주소는 avenue.auth.email.from, 비어 있으면 spring.mail.username(보내는 계정). 둘 다 없거나 메일 서버 설정이 없으면 서버 시작 때 오류로 멈춘다.
//   - UTF-8 HTML 메일(텍스트 대안 포함). 제목은 목적별, 본문은 인증코드·유효 시간·"본인이 요청하지 않았다면 무시" 안내. 이름·아이디는 넣지 않는다.
//   - 메일 서버 오류는 503 EMAIL_SEND_FAILED로 바꾼다. 로그에는 목적과 예외 종류만 남긴다(받는 주소·서버 오류 문구 없음).
//   - 보낸 사람은 "표시 이름 <주소>"(avenue.auth.email.from-name, 비면 Avenue, 공백만이면 주소만). from에 이미 "이름 <주소>"가 있으면 그대로 쓴다.
//     표시 이름만 바뀌고 주소는 숨기지 못한다(받는 사람이 누르면 보인다).
@Component
@ConditionalOnProperty(prefix = "avenue.auth.email", name = "mode", havingValue = "SMTP")
public class SmtpEmailCodeSender implements EmailCodeSender {

    private static final Logger log = LoggerFactory.getLogger(SmtpEmailCodeSender.class);
    static final String SUBJECT_PREFIX = "[Avenue] ";
    static final String LOCKED_SUBJECT = SUBJECT_PREFIX + "계정이 잠겼습니다";
    static final String DEFAULT_FROM_NAME = "Avenue";

    private final JavaMailSender mailSender;
    private final InternetAddress from;

    @Autowired
    public SmtpEmailCodeSender(ObjectProvider<JavaMailSender> mailSenderProvider, ObjectProvider<MailProperties> mailPropertiesProvider,
            AvenueProperties properties) {
        this(mailSenderProvider.getIfAvailable(), usernameOf(mailPropertiesProvider.getIfAvailable()), properties);
    }

    // 시험에서 mock JavaMailSender와 보내는 계정을 넣을 때.
    SmtpEmailCodeSender(JavaMailSender mailSender, String mailUsername, AvenueProperties properties) {
        if (mailSender == null) {
            throw new IllegalStateException("avenue.auth.email.mode=SMTP에는 spring.mail.host(환경변수 SPRING_MAIL_HOST) 설정이 필요합니다");
        }
        this.mailSender = mailSender;
        String configuredFrom = properties.getAuth().getEmail().getFrom();
        String rawFrom = !isBlank(configuredFrom) ? configuredFrom.trim() : isBlank(mailUsername) ? null : mailUsername.trim();
        if (rawFrom == null) {
            throw new IllegalStateException("avenue.auth.email.mode=SMTP에는 avenue.auth.email.from 또는 spring.mail.username"
                    + "(환경변수 SPRING_MAIL_USERNAME, 보내는 계정) 설정이 필요합니다");
        }
        this.from = senderAddress(rawFrom, properties.getAuth().getEmail().getFromName());
    }

    // FP-295 보낸 사람 주소에 표시 이름을 붙인다(UTF-8). from에 이미 이름이 있으면 그 이름, 없으면 from-name(비면 Avenue, 공백만이면 이름 없음).
    // 주소 형식이 틀리면 서버 시작 때 멈춘다. 오류 문구에 값은 넣지 않는다.
    static InternetAddress senderAddress(String rawFrom, String fromName) {
        try {
            InternetAddress parsed = new InternetAddress(rawFrom, true);
            String personal = parsed.getPersonal();
            if (isBlank(personal)) {
                if (fromName == null || fromName.isEmpty()) {
                    personal = DEFAULT_FROM_NAME;
                } else if (fromName.isBlank()) {
                    return new InternetAddress(parsed.getAddress(), true);
                } else {
                    personal = fromName.trim();
                }
            }
            return new InternetAddress(parsed.getAddress(), personal, StandardCharsets.UTF_8.name());
        } catch (AddressException | UnsupportedEncodingException e) {
            throw new IllegalStateException("avenue.auth.email.from(또는 spring.mail.username) 주소 형식이 맞지 않습니다");
        }
    }

    // FP-295 리뷰: 받는 주소를 InternetAddress 한 개로 만든다(strict). 여러 주소·표시 이름·그룹이거나 입력과 다른 주소로 읽히면
    // 보내지 않도록 예외를 던진다. 예외 문구에는 주소 원문을 넣지 않는다.
    static InternetAddress recipientAddress(String to) throws AddressException {
        if (to == null) throw new AddressException("받는 주소 없음");
        InternetAddress parsed;
        try {
            parsed = new InternetAddress(to, true);
        } catch (AddressException e) {
            throw new AddressException("받는 주소 형식 오류");
        }
        if (parsed.isGroup() || parsed.getPersonal() != null || !to.equals(parsed.getAddress())) {
            throw new AddressException("받는 주소가 하나로 해석되지 않음");
        }
        return parsed;
    }

    private static String usernameOf(MailProperties mailProperties) {
        return mailProperties == null ? null : mailProperties.getUsername();
    }

    @Override
    public void send(String email, String code, String purpose) {
        send(email, code, purpose, EmailVerificationService.CODE_TTL_SECONDS);
    }

    @Override
    public void send(String email, String code, String purpose, int validSeconds) {
        long minutes = Math.max(1, (validSeconds + 59) / 60);
        String title = titleOf(purpose);
        String text = "Avenue " + title + " 인증코드입니다.\n\n"
                + "인증코드: " + code + "\n"
                + minutes + "분 안에 입력해 주세요.\n\n"
                + "본인이 요청하지 않았다면 이 메일을 무시해 주세요.\n";
        String html = page(title + " 인증코드",
                "<p style=\"margin:0 0 16px\">아래 인증코드를 " + minutes + "분 안에 입력해 주세요.</p>"
                        + "<p style=\"margin:0 0 16px;font-size:28px;font-weight:700;letter-spacing:6px\">" + code + "</p>"
                        + "<p style=\"margin:0;color:#666\">본인이 요청하지 않았다면 이 메일을 무시해 주세요.</p>");
        deliver(email, SUBJECT_PREFIX + title + " 인증코드", text, html, purpose);
    }

    @Override
    public void sendAccountLocked(String email) {
        String text = "Avenue 계정이 잠겼습니다.\n\n"
                + "비밀번호가 10회 틀려 계정을 잠갔습니다.\n"
                + "로그인 화면의 [비밀번호 찾기]에서 이메일 인증 후 새 비밀번호를 정하면 잠금이 풀립니다.\n\n"
                + "본인이 시도하지 않았다면 비밀번호를 다른 사람이 알고 있을 수 있으니, 새 비밀번호로 바꿔 주세요.\n";
        String html = page("계정이 잠겼습니다",
                "<p style=\"margin:0 0 12px\">비밀번호가 10회 틀려 계정을 잠갔습니다.</p>"
                        + "<p style=\"margin:0 0 12px\">로그인 화면의 [비밀번호 찾기]에서 이메일 인증 후 새 비밀번호를 정하면 잠금이 풀립니다.</p>"
                        + "<p style=\"margin:0;color:#666\">본인이 시도하지 않았다면 비밀번호를 다른 사람이 알고 있을 수 있으니, 새 비밀번호로 바꿔 주세요.</p>");
        deliver(email, LOCKED_SUBJECT, text, html, "ACCOUNT_LOCKED");
    }

    // 목적별 제목 글(EmailPurpose 이름, 관리자 2단계 인증은 ADMIN_LOGIN).
    static String titleOf(String purpose) {
        if (purpose == null) return "이메일";
        return switch (purpose) {
            case "SIGNUP" -> "회원가입";
            case "FIND_ID" -> "아이디 찾기";
            case "RESET_PASSWORD" -> "비밀번호 찾기";
            case "CHANGE_EMAIL" -> "이메일 변경";
            case "ADMIN_LOGIN" -> "관리자 로그인";
            default -> "이메일";
        };
    }

    // 메일 틀 — 제목 띠와 본문, 맨 아래 교육용 안내. 외부 이미지·링크는 넣지 않는다.
    private static String page(String heading, String body) {
        return "<!doctype html><html lang=\"ko\"><body style=\"margin:0;padding:24px;background:#f5f6f8;font-family:sans-serif;color:#222\">"
                + "<div style=\"max-width:480px;margin:0 auto;background:#fff;border-radius:8px;padding:24px\">"
                + "<h1 style=\"margin:0 0 16px;font-size:18px\">Avenue " + heading + "</h1>"
                + body
                + "<p style=\"margin:24px 0 0;font-size:12px;color:#999\">이 메일은 발신 전용입니다. Avenue는 교육용 프로토타입입니다.</p>"
                + "</div></body></html>";
    }

    // 메일 한 통을 보낸다. 실패하면 받는 주소·서버 오류 문구 없이 503 EMAIL_SEND_FAILED.
    // FP-295 리뷰: 받는 주소가 하나로 해석되지 않으면 메일을 만들기 전에 같은 503으로 끝낸다(잠금 알림 포함).
    private void deliver(String to, String subject, String text, String html, String kind) {
        try {
            InternetAddress recipient = recipientAddress(to);
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(from);
            helper.setTo(recipient);
            helper.setSubject(subject);
            helper.setText(text, html);
            mailSender.send(message);
        } catch (MailException | MessagingException e) {
            log.warn("메일 발송 실패 kind={} type={}", kind, e.getClass().getSimpleName());
            throw AuthErrors.emailSendFailed();
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
