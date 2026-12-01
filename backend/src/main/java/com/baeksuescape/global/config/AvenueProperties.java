package com.baeksuescape.global.config;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import lombok.Getter;
import lombok.Setter;

// FP-87 avenue.* 설정 — 인증·CORS·대안 데이터·개인정보 키 설정을 한곳에서 읽는다.
// 비밀값(JWT 키, AES·HMAC 키)은 application.properties에서 ${AVENUE_JWT_SECRET} 같은 환경변수로 채운다. 시작할 때 형식을 검사하고, 틀리면 값은 빼고 이름만 적은 오류로 멈춘다.
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "avenue")
public class AvenueProperties implements InitializingBean {

    private Auth auth = new Auth();
    private Cors cors = new Cors();
    private Altdata altdata = new Altdata();
    private Pii pii = new Pii();

    // 이메일 인증코드 보내는 방식. LOG: 서버 로그에만 남김(개발용) / FIXED: 정해진 코드 / SMTP: 실제 메일
    public enum EmailMode { LOG, FIXED, SMTP }

    // 휴대폰 인증번호 보내는 방식(11/18 1차 시연 후속). LOG: 서버 로그에만 남김(개발용, 기본) / FIXED: 정해진 번호.
    // TODO(2차: 실제 문자 발송 업체 연동 — 업체·키는 팀 결정) 업체를 정하면 모드를 하나 더 둔다.
    public enum PhoneMode { LOG, FIXED }

    // 소셜 로그인 방식. DEV: 개발용 가짜 제공자 / REAL: 실제 OAuth 제공자
    public enum SocialMode { DEV, REAL }

    // 더미 기관 응답에 회원 자료가 없을 때. EMPTY: 빈 결과 / BORROW: 다른 더미 회원 자료를 빌려 씀
    public enum MissingMemberMode { EMPTY, BORROW }

    @Getter
    @Setter
    public static class Auth {
        private Jwt jwt = new Jwt();
        private Email email = new Email();
        private Phone phone = new Phone();
        private Social social = new Social();
        // 다른 팀 경로를 인증 없이 임시로 열어 두는 목록. 그 팀이 로그인을 붙이면 인증 담당이 목록에서 뺀다.
        private List<String> temporaryOpenPaths = new ArrayList<>(List.of("/api/finance/**", "/api/diagnosis/**", "/api/simulation/**"));
    }

    @Getter
    @Setter
    public static class Jwt {
        private String secret;
        private long expiresMinutes = 60;
    }

    @Getter
    @Setter
    public static class Email {
        private EmailMode mode = EmailMode.LOG;
        private String fixedCode;
        // SMTP 모드에서 보내는 사람 주소
        private String from;
        // FP-295 SMTP 모드에서 보낸 사람 표시 이름. 비어 있으면 "Avenue", 공백만이면 이름 없이 주소만 보낸다(해석은 SmtpEmailCodeSender).
        private String fromName;
        // FP-295 같은 이메일로 인증코드를 다시 받기까지 기다릴 초(목적 무관, 관리자 번호 제외). 0이면 기다리지 않는다.
        private int resendWaitSeconds = 60;
        // FP-295 SMTP 모드에서 서비스 전체가 하루(한국 시간 0시부터)에 보낼 인증 메일 수 상한(Gmail 계정 정지 방지). LOG·FIXED 모드는 보지 않는다.
        private int dailyGlobalLimit = 300;
    }

    // avenue.auth.phone.mode(기본 LOG), avenue.auth.phone.fixed-code(FIXED일 때 필요). 이메일 설정과 같은 모양이다.
    @Getter
    @Setter
    public static class Phone {
        private PhoneMode mode = PhoneMode.LOG;
        private String fixedCode;
    }

    @Getter
    @Setter
    public static class Social {
        private SocialMode mode = SocialMode.DEV;
        // 간편 로그인을 마친 뒤 돌려보낼 프론트 콜백 주소(프론트 SOCIAL_PATHS.CALLBACK)
        private String callbackUrl = "http://localhost:5173/oauth/callback";
        // FP-291 REAL 모드 Google 키 — application.properties에서 ${AVENUE_SOCIAL_GOOGLE_CLIENT_ID:}·${AVENUE_SOCIAL_GOOGLE_CLIENT_SECRET:}로 채운다.
        private ProviderKeys google = new ProviderKeys();
        // FP-291 카카오(REST API 키·Client Secret)·네이버(Client ID·Secret) — ${AVENUE_SOCIAL_KAKAO_CLIENT_ID:} 등 환경변수로 채운다. 없으면 그 제공자만 쓸 수 없다.
        private ProviderKeys kakao = new ProviderKeys();
        private ProviderKeys naver = new ProviderKeys();
    }

    // FP-291 간편 로그인 제공자 하나의 OAuth 클라이언트 ID·시크릿. 값이 찍히지 않도록 toString을 만들지 않는다.
    @Getter
    @Setter
    public static class ProviderKeys {
        private String clientId;
        private String clientSecret;

        // 두 값이 모두 있어야 REAL 모드에서 그 제공자를 쓴다. 없으면 서버는 그대로 켜지고 그 제공자만 설정 오류로 안내한다.
        public boolean configured() {
            return !isBlank(clientId) && !isBlank(clientSecret);
        }
    }

    @Getter
    @Setter
    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>(List.of("http://localhost:5173"));
    }

    @Getter
    @Setter
    public static class Altdata {
        private String sourceDir;
        private MissingMemberMode missingMemberMode = MissingMemberMode.EMPTY;
    }

    @Getter
    @Setter
    public static class Pii {
        private String aesKey;
        private String hmacKey;
    }

    // 설정을 읽은 직후 형식을 검사한다. 키 길이 규칙은 더미 시드 생성기(build_db.py load_keys)와 같다.
    @Override
    public void afterPropertiesSet() {
        jwtSecretBytes();
        byte[] aes = aesKeyBytes();
        byte[] hmac = hmacKeyBytes();
        if (java.security.MessageDigest.isEqual(aes, hmac)) {
            throw new IllegalStateException("avenue.pii.aes-key와 avenue.pii.hmac-key는 서로 달라야 합니다");
        }
        if (auth.getJwt().getExpiresMinutes() <= 0) {
            throw new IllegalStateException("avenue.auth.jwt.expires-minutes는 1 이상이어야 합니다");
        }
        if (auth.getEmail().getMode() == EmailMode.FIXED && isBlank(auth.getEmail().getFixedCode())) {
            throw new IllegalStateException("avenue.auth.email.mode=FIXED이면 avenue.auth.email.fixed-code가 필요합니다");
        }
        if (auth.getEmail().getResendWaitSeconds() < 0) {
            throw new IllegalStateException("avenue.auth.email.resend-wait-seconds는 0 이상이어야 합니다");
        }
        if (auth.getEmail().getDailyGlobalLimit() < 1) {
            throw new IllegalStateException("avenue.auth.email.daily-global-limit는 1 이상이어야 합니다");
        }
        if (auth.getPhone().getMode() == PhoneMode.FIXED && isBlank(auth.getPhone().getFixedCode())) {
            throw new IllegalStateException("avenue.auth.phone.mode=FIXED이면 avenue.auth.phone.fixed-code가 필요합니다");
        }
    }

    // JWT 서명 키(Base64, 32바이트 이상).
    public byte[] jwtSecretBytes() {
        return decodeKey("avenue.auth.jwt.secret", "AVENUE_JWT_SECRET", auth.getJwt().getSecret(), 32, false);
    }

    // 개인정보 AES-256-GCM 키(Base64, 정확히 32바이트).
    public byte[] aesKeyBytes() {
        return decodeKey("avenue.pii.aes-key", "AVENUE_DEV_AES_KEY", pii.getAesKey(), 32, true);
    }

    // 개인정보 검색용 HMAC-SHA256 키(Base64, 32바이트 이상).
    public byte[] hmacKeyBytes() {
        return decodeKey("avenue.pii.hmac-key", "AVENUE_DEV_HMAC_KEY", pii.getHmacKey(), 32, false);
    }

    // Base64 키를 풀고 길이를 검사한다. 오류 문구에는 설정·환경변수 이름만 넣고 값은 넣지 않는다.
    private static byte[] decodeKey(String property, String envName, String value, int bytes, boolean exact) {
        String where = property + "(환경변수 " + envName + ")";
        if (isBlank(value)) {
            throw new IllegalStateException(where + " 값이 필요합니다");
        }
        byte[] key;
        try {
            key = Base64.getDecoder().decode(value.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(where + ": 올바른 Base64가 필요합니다");
        }
        if (exact ? key.length != bytes : key.length < bytes) {
            throw new IllegalStateException(where + ": " + bytes + (exact ? "바이트 키가 필요합니다" : "바이트 이상 키가 필요합니다"));
        }
        return key;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
