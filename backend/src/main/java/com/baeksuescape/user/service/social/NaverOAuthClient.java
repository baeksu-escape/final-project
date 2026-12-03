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

/**
 * FP-291 N-01-6 네이버 로그인(인가 코드 방식) — 인증 주소를 만들고, code를 토큰으로 바꾼 뒤(state 함께 전송) 회원 프로필(response.id·name·email)을 받는다.
 * 네이버는 토큰 오류도 HTTP 200에 error 값으로 주고, 프로필 오류는 resultcode로 알린다. 둘 다 502로 바꾸고 오류 설명은 로그에 남기지 않는다.
 * 시간 제한·502·로그 가림은 Google과 같은 OAuthHttpSupport를 쓴다.
 */
@Component
public class NaverOAuthClient implements SocialOAuthClient {

    static final String AUTHORIZATION_URI = "https://nid.naver.com/oauth2.0/authorize";
    static final String TOKEN_URI = "https://nid.naver.com/oauth2.0/token";
    static final String USER_URI = "https://openapi.naver.com/v1/nid/me";
    private static final String NAME = "네이버";
    // 프로필 조회 성공 코드
    private static final String RESULT_OK = "00";

    private final RestClient restClient;

    public NaverOAuthClient() {
        this(RestClient.builder().requestFactory(OAuthHttpSupport.timeoutFactory()).build());
    }

    // 시험에서 MockRestServiceServer에 묶은 RestClient를 넣는다.
    NaverOAuthClient(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public SocialProvider provider() {
        return SocialProvider.NAVER;
    }

    @Override
    public URI authorizationUri(ProviderKeys keys, String redirectUri, String state) {
        return UriComponentsBuilder.fromUriString(AUTHORIZATION_URI)
                .queryParam("response_type", "code")
                .queryParam("client_id", keys.getClientId().trim())
                .queryParam("redirect_uri", redirectUri)
                // N-01-6 팀 합의: 버튼을 누를 때마다 네이버 로그인을 새로 하게 한다(재인증).
                .queryParam("auth_type", "reauthenticate")
                .queryParam("state", state)
                .encode()
                .build()
                .toUri();
    }

    // state 없이 부르면 토큰 요청에 state를 넣지 않는다(교환은 늘 4인자 판을 부른다).
    @Override
    public SocialUser fetchUser(ProviderKeys keys, String code, String redirectUri) {
        return fetchUser(keys, code, redirectUri, null);
    }

    @Override
    public SocialUser fetchUser(ProviderKeys keys, String code, String redirectUri, String state) {
        Map<?, ?> token = exchangeCode(keys, code, state);
        if (OAuthHttpSupport.text(token, "error") != null) throw OAuthHttpSupport.failed(NAME, "token", "error 응답");
        String accessToken = OAuthHttpSupport.text(token, "access_token");
        if (accessToken == null) throw OAuthHttpSupport.failed(NAME, "token", "access_token 없음");
        Map<?, ?> body = OAuthHttpSupport.call(NAME, "user", () -> restClient.get()
                .uri(USER_URI)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .retrieve()
                .body(Map.class));
        if (!RESULT_OK.equals(OAuthHttpSupport.text(body, "resultcode"))) throw OAuthHttpSupport.failed(NAME, "user", "resultcode 이상");
        Map<?, ?> profile = OAuthHttpSupport.object(body, "response");
        String id = OAuthHttpSupport.text(profile, "id");
        if (!OAuthHttpSupport.usableProviderUserId(id)) throw OAuthHttpSupport.failed(NAME, "user", "id 없음 또는 너무 긺");
        return new SocialUser(id, OAuthHttpSupport.text(profile, "name"), OAuthHttpSupport.text(profile, "email"));
    }

    private Map<?, ?> exchangeCode(ProviderKeys keys, String code, String state) {
        MultiValueMap<String, String> form = new OAuthHttpSupport.HiddenForm();
        form.add("grant_type", "authorization_code");
        form.add("client_id", keys.getClientId().trim());
        form.add("client_secret", keys.getClientSecret().trim());
        form.add("code", code);
        if (state != null) form.add("state", state);
        return OAuthHttpSupport.call(NAME, "token", () -> restClient.post()
                .uri(TOKEN_URI)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .accept(MediaType.APPLICATION_JSON)
                .body(form)
                .retrieve()
                .body(Map.class));
    }
}
