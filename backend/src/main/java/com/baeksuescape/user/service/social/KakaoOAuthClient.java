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
 * FP-291 N-01-6 카카오 로그인(REST API, 인가 코드 방식) — 인증 주소를 만들고, code를 토큰으로 바꾼 뒤 사용자 정보(id·닉네임·이메일)를 받는다.
 * 회원 식별값은 숫자 id를 문자열로 저장한다. 실명은 주지 않아 이름은 비우고, 닉네임은 가입 화면 닉네임 칸 초안으로만 넘긴다.
 * 이메일은 동의항목이 없으면(비즈 앱 아님) 오지 않는다. 와도 유효·인증된 주소일 때만 넘긴다. scope는 넣지 않는다(동의항목에 없는 값을 요청하면 카카오가 오류를 낸다).
 * 시간 제한·502·로그 가림은 Google과 같은 OAuthHttpSupport를 쓴다.
 */
@Component
public class KakaoOAuthClient implements SocialOAuthClient {

    static final String AUTHORIZATION_URI = "https://kauth.kakao.com/oauth/authorize";
    static final String TOKEN_URI = "https://kauth.kakao.com/oauth/token";
    static final String USER_URI = "https://kapi.kakao.com/v2/user/me";
    private static final String NAME = "카카오";

    private final RestClient restClient;

    public KakaoOAuthClient() {
        this(RestClient.builder().requestFactory(OAuthHttpSupport.timeoutFactory()).build());
    }

    // 시험에서 MockRestServiceServer에 묶은 RestClient를 넣는다.
    KakaoOAuthClient(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public SocialProvider provider() {
        return SocialProvider.KAKAO;
    }

    @Override
    public URI authorizationUri(ProviderKeys keys, String redirectUri, String state) {
        return UriComponentsBuilder.fromUriString(AUTHORIZATION_URI)
                .queryParam("response_type", "code")
                .queryParam("client_id", keys.getClientId().trim())
                .queryParam("redirect_uri", redirectUri)
                // N-01-6 팀 합의: 버튼을 누를 때마다 카카오 로그인을 새로 하게 한다.
                .queryParam("prompt", "login")
                .queryParam("state", state)
                .encode()
                .build()
                .toUri();
    }

    @Override
    public SocialUser fetchUser(ProviderKeys keys, String code, String redirectUri) {
        String accessToken = OAuthHttpSupport.text(exchangeCode(keys, code, redirectUri), "access_token");
        if (accessToken == null) throw OAuthHttpSupport.failed(NAME, "token", "access_token 없음");
        Map<?, ?> info = OAuthHttpSupport.call(NAME, "user", () -> restClient.get()
                .uri(USER_URI)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .retrieve()
                .body(Map.class));
        String id = idOf(info.get("id"));
        if (!OAuthHttpSupport.usableProviderUserId(id)) throw OAuthHttpSupport.failed(NAME, "user", "id 없음 또는 형식 이상");
        Map<?, ?> account = OAuthHttpSupport.object(info, "kakao_account");
        return new SocialUser(id, null, verifiedEmail(account), nickname(info, account));
    }

    // 카카오 회원번호(숫자). JSON 숫자로 오며, 소수·음수가 아니어야 한다. 문자열로 바꿔 저장한다.
    private static String idOf(Object value) {
        if (value instanceof Number number) {
            long id = number.longValue();
            return id > 0 && number.doubleValue() == id ? Long.toString(id) : null;
        }
        return value instanceof String text && text.matches("\\d{1,30}") ? text : null;
    }

    // 닉네임 — kakao_account.profile.nickname, 없으면 예전 위치 properties.nickname.
    private static String nickname(Map<?, ?> info, Map<?, ?> account) {
        String nickname = OAuthHttpSupport.text(OAuthHttpSupport.object(account, "profile"), "nickname");
        return nickname != null ? nickname : OAuthHttpSupport.text(OAuthHttpSupport.object(info, "properties"), "nickname");
    }

    // 유효하고 인증된 이메일만. 동의항목이 없으면 email 자체가 없다.
    private static String verifiedEmail(Map<?, ?> account) {
        boolean usable = OAuthHttpSupport.isTrue(account, "is_email_valid") && OAuthHttpSupport.isTrue(account, "is_email_verified");
        return usable ? OAuthHttpSupport.text(account, "email") : null;
    }

    private Map<?, ?> exchangeCode(ProviderKeys keys, String code, String redirectUri) {
        MultiValueMap<String, String> form = new OAuthHttpSupport.HiddenForm();
        form.add("grant_type", "authorization_code");
        form.add("client_id", keys.getClientId().trim());
        form.add("redirect_uri", redirectUri);
        form.add("code", code);
        form.add("client_secret", keys.getClientSecret().trim());
        return OAuthHttpSupport.call(NAME, "token", () -> restClient.post()
                .uri(TOKEN_URI)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .accept(MediaType.APPLICATION_JSON)
                .body(form)
                .retrieve()
                .body(Map.class));
    }
}
