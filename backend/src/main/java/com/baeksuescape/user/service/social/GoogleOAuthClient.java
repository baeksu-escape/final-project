package com.baeksuescape.user.service.social;

import java.net.URI;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import com.baeksuescape.global.config.AvenueProperties.ProviderKeys;
import com.baeksuescape.global.exception.ApiException;

/**
 * FP-291 N-01-6 Google OAuth 2.0(OpenID Connect) 인가 코드 방식 — 인증 주소를 만들고, code를 토큰으로 바꾼 뒤 사용자 정보(sub·email·name)를 받는다.
 * Spring RestClient(새 라이브러리 없음)에 연결 3초·읽기 5초 제한을 둔다. 실패는 모두 502 SOCIAL_PROVIDER_FAILED 하나로 바꾼다.
 * 로그에는 단계와 상태 코드·예외 종류만 남기고, 시크릿·code·액세스 토큰·응답 본문은 남기지 않는다.
 */
@Component
public class GoogleOAuthClient implements SocialOAuthClient {

    public static final String PROVIDER_FAILED = "SOCIAL_PROVIDER_FAILED";
    public static final String PROVIDER_FAILED_MESSAGE = "간편 로그인에 실패했습니다. 다시 시도해 주세요.";

    static final String AUTHORIZATION_URI = "https://accounts.google.com/o/oauth2/v2/auth";
    static final String TOKEN_URI = "https://oauth2.googleapis.com/token";
    static final String USERINFO_URI = "https://openidconnect.googleapis.com/v1/userinfo";
    static final String SCOPE = "openid email profile";
    static final int CONNECT_TIMEOUT_MILLIS = 3_000;
    static final int READ_TIMEOUT_MILLIS = 5_000;
    // USER_SOCIAL_ACCOUNT.PROVIDER_USER_ID 칸 길이(VARCHAR2(100 CHAR))
    private static final int PROVIDER_USER_ID_MAX = 100;

    private static final Logger log = LoggerFactory.getLogger(GoogleOAuthClient.class);

    private final RestClient restClient;

    public GoogleOAuthClient() {
        this(RestClient.builder().requestFactory(timeoutFactory()).build());
    }

    // 시험에서 MockRestServiceServer에 묶은 RestClient를 넣는다.
    GoogleOAuthClient(RestClient restClient) {
        this.restClient = restClient;
    }

    private static SimpleClientHttpRequestFactory timeoutFactory() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
        factory.setReadTimeout(READ_TIMEOUT_MILLIS);
        return factory;
    }

    @Override
    public SocialProvider provider() {
        return SocialProvider.GOOGLE;
    }

    @Override
    public URI authorizationUri(ProviderKeys keys, String redirectUri, String state) {
        return UriComponentsBuilder.fromUriString(AUTHORIZATION_URI)
                .queryParam("response_type", "code")
                .queryParam("client_id", keys.getClientId().trim())
                .queryParam("redirect_uri", redirectUri)
                .queryParam("scope", SCOPE)
                .queryParam("state", state)
                .encode()
                .build()
                .toUri();
    }

    @Override
    public SocialUser fetchUser(ProviderKeys keys, String code, String redirectUri) {
        String accessToken = text(exchangeCode(keys, code, redirectUri), "access_token");
        if (accessToken == null) throw failed("token", "access_token 없음");
        Map<?, ?> info = call("userinfo", () -> restClient.get()
                .uri(USERINFO_URI)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .retrieve()
                .body(Map.class));
        String sub = text(info, "sub");
        if (sub == null || sub.length() > PROVIDER_USER_ID_MAX) throw failed("userinfo", "sub 없음 또는 너무 긺");
        // 확인되지 않은 이메일은 가입 화면에 채우지 않는다(Google은 true/false, 드물게 문자열로 준다).
        Object verified = info.get("email_verified");
        boolean emailVerified = Boolean.TRUE.equals(verified) || "true".equals(verified);
        return new SocialUser(sub, text(info, "name"), emailVerified ? text(info, "email") : null);
    }

    private Map<?, ?> exchangeCode(ProviderKeys keys, String code, String redirectUri) {
        MultiValueMap<String, String> form = new HiddenForm();
        form.add("code", code);
        form.add("client_id", keys.getClientId().trim());
        form.add("client_secret", keys.getClientSecret().trim());
        form.add("redirect_uri", redirectUri);
        form.add("grant_type", "authorization_code");
        return call("token", () -> restClient.post()
                .uri(TOKEN_URI)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .accept(MediaType.APPLICATION_JSON)
                .body(form)
                .retrieve()
                .body(Map.class));
    }

    // 호출 하나를 실행하고 실패를 502로 바꾼다. 예외 메시지(응답 본문이 들어갈 수 있음)는 로그에 넣지 않는다.
    private static Map<?, ?> call(String step, java.util.function.Supplier<Map<?, ?>> request) {
        Map<?, ?> body;
        try {
            body = request.get();
        } catch (RestClientResponseException e) {
            log.warn("간편 로그인 Google {} 거절 status={}", step, e.getStatusCode().value());
            throw failedException();
        } catch (RestClientException e) {
            log.warn("간편 로그인 Google {} 실패 type={}", step, e.getClass().getSimpleName());
            throw failedException();
        }
        if (body == null) throw failed(step, "빈 응답");
        return body;
    }

    private static String text(Map<?, ?> body, String key) {
        return body.get(key) instanceof String value && !value.isBlank() ? value : null;
    }

    private static ApiException failed(String step, String reason) {
        log.warn("간편 로그인 Google {} 응답 이상: {}", step, reason);
        return failedException();
    }

    static ApiException failedException() {
        return new ApiException(HttpStatus.BAD_GATEWAY, PROVIDER_FAILED, PROVIDER_FAILED_MESSAGE);
    }

    // 토큰 요청 폼(code·client_secret 포함). RestClient가 DEBUG 로그에 본문을 toString으로 찍으므로 값 대신 이름만 보이게 한다.
    private static final class HiddenForm extends LinkedMultiValueMap<String, String> {
        @Override
        public String toString() {
            return "[가린 폼 " + keySet() + "]";
        }
    }
}
