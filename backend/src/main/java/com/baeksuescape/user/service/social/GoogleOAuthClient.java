package com.baeksuescape.user.service.social;

import java.net.URI;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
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
    // FP-291 카카오·네이버를 더하며 시간 제한·502·로그 가림을 OAuthHttpSupport로 옮겨 세 제공자가 같이 쓴다(값은 그대로).
    static final int CONNECT_TIMEOUT_MILLIS = OAuthHttpSupport.CONNECT_TIMEOUT_MILLIS;
    static final int READ_TIMEOUT_MILLIS = OAuthHttpSupport.READ_TIMEOUT_MILLIS;
    private static final String NAME = "Google";

    private final RestClient restClient;

    public GoogleOAuthClient() {
        this(RestClient.builder().requestFactory(OAuthHttpSupport.timeoutFactory()).build());
    }

    // 시험에서 MockRestServiceServer에 묶은 RestClient를 넣는다.
    GoogleOAuthClient(RestClient restClient) {
        this.restClient = restClient;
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
                // N-01-6 팀 합의: 로그인된 브라우저여도 어느 계정으로 접속할지 선택 화면을 항상 보여 준다.
                .queryParam("prompt", "select_account")
                .queryParam("state", state)
                .encode()
                .build()
                .toUri();
    }

    @Override
    public SocialUser fetchUser(ProviderKeys keys, String code, String redirectUri) {
        String accessToken = text(exchangeCode(keys, code, redirectUri), "access_token");
        if (accessToken == null) throw OAuthHttpSupport.failed(NAME, "token", "access_token 없음");
        Map<?, ?> info = OAuthHttpSupport.call(NAME, "userinfo", () -> restClient.get()
                .uri(USERINFO_URI)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .retrieve()
                .body(Map.class));
        String sub = text(info, "sub");
        if (!OAuthHttpSupport.usableProviderUserId(sub)) throw OAuthHttpSupport.failed(NAME, "userinfo", "sub 없음 또는 너무 긺");
        // 확인되지 않은 이메일은 가입 화면에 채우지 않는다(Google은 true/false, 드물게 문자열로 준다).
        boolean emailVerified = OAuthHttpSupport.isTrue(info, "email_verified");
        return new SocialUser(sub, text(info, "name"), emailVerified ? text(info, "email") : null);
    }

    private Map<?, ?> exchangeCode(ProviderKeys keys, String code, String redirectUri) {
        MultiValueMap<String, String> form = new OAuthHttpSupport.HiddenForm();
        form.add("code", code);
        form.add("client_id", keys.getClientId().trim());
        form.add("client_secret", keys.getClientSecret().trim());
        form.add("redirect_uri", redirectUri);
        form.add("grant_type", "authorization_code");
        return OAuthHttpSupport.call(NAME, "token", () -> restClient.post()
                .uri(TOKEN_URI)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .accept(MediaType.APPLICATION_JSON)
                .body(form)
                .retrieve()
                .body(Map.class));
    }

    private static String text(Map<?, ?> body, String key) {
        return OAuthHttpSupport.text(body, key);
    }

    static ApiException failedException() {
        return OAuthHttpSupport.failedException();
    }
}
