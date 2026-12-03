package com.baeksuescape.user.service.social;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.baeksuescape.global.config.AvenueProperties.ProviderKeys;
import com.baeksuescape.global.exception.ApiException;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;

/**
 * FP-291 KakaoOAuthClient — 실제 카카오 대신 MockRestServiceServer로 토큰·사용자 정보 주소를 흉내 낸다(실제 키·실제 호출 없음).
 * 인증 주소(scope 없음), 토큰 폼·Bearer, 숫자 id → 문자열, 닉네임 위치 두 곳, 인증된 이메일만, 오류·시간 초과·잘못된 응답의 502, 로그에 비밀값이 없는지 본다.
 */
@ExtendWith(OutputCaptureExtension.class)
class KakaoOAuthClientTest {

    static final String CLIENT_ID = "test-kakao-rest-api-key-3391";
    static final String CLIENT_SECRET = "test-kakao-secret-not-real-8812";
    static final String CODE = "test-kakao-code-Zx91";
    static final String ACCESS_TOKEN = "test-kakao-access-token-5520";
    static final String REDIRECT = "http://localhost:5173/oauth/callback";

    private MockRestServiceServer server;
    private KakaoOAuthClient client;
    private final ProviderKeys keys = keys();
    private Level springWebLevel;

    static ProviderKeys keys() {
        ProviderKeys keys = new ProviderKeys();
        keys.setClientId(CLIENT_ID);
        keys.setClientSecret(CLIENT_SECRET);
        return keys;
    }

    private void newServer() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new KakaoOAuthClient(builder.build());
    }

    @BeforeEach
    void setUp() {
        newServer();
        // RestClient가 요청 본문을 찍는 DEBUG 로그까지 켜고도 비밀값이 나오지 않는지 본다.
        Logger springWeb = (Logger) LoggerFactory.getLogger("org.springframework.web");
        springWebLevel = springWeb.getLevel();
        springWeb.setLevel(Level.DEBUG);
    }

    @AfterEach
    void restoreLogLevel() {
        ((Logger) LoggerFactory.getLogger("org.springframework.web")).setLevel(springWebLevel);
    }

    private void expectToken(ResponseCreator response) {
        server.expect(requestTo(KakaoOAuthClient.TOKEN_URI))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(content().formDataContains(Map.of(
                        "grant_type", "authorization_code",
                        "client_id", CLIENT_ID,
                        "redirect_uri", REDIRECT,
                        "code", CODE,
                        "client_secret", CLIENT_SECRET)))
                .andRespond(response);
    }

    private void expectUser(ResponseCreator response) {
        server.expect(requestTo(KakaoOAuthClient.USER_URI))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + ACCESS_TOKEN))
                .andRespond(response);
    }

    static String tokenJson() {
        return "{\"access_token\":\"" + ACCESS_TOKEN + "\",\"token_type\":\"bearer\",\"expires_in\":21599}";
    }

    private SocialUser fetchWith(String userJson) {
        newServer();
        expectToken(withSuccess(tokenJson(), MediaType.APPLICATION_JSON));
        expectUser(withSuccess(userJson, MediaType.APPLICATION_JSON));
        SocialUser user = client.fetchUser(keys, CODE, REDIRECT);
        server.verify();
        return user;
    }

    private String failure(Runnable action) {
        try {
            action.run();
        } catch (ApiException e) {
            assertThat(e.getMessage()).doesNotContain(CLIENT_SECRET, CODE, ACCESS_TOKEN);
            return e.getStatus().value() + " " + e.getCode();
        }
        return "no error";
    }

    @Test
    void 인증_주소에_필요한_값이_있고_scope와_시크릿은_없다() {
        String uri = client.authorizationUri(keys, REDIRECT, "state-k1").toString();
        Map<String, String> query = UriComponentsBuilder.fromUriString(uri).build().getQueryParams().toSingleValueMap();

        assertThat(uri).startsWith(KakaoOAuthClient.AUTHORIZATION_URI + "?");
        assertThat(query).containsEntry("response_type", "code")
                .containsEntry("client_id", CLIENT_ID)
                .containsEntry("redirect_uri", REDIRECT)
                .containsEntry("prompt", "login")
                .containsEntry("state", "state-k1")
                .doesNotContainKey("scope");
        assertThat(uri).doesNotContain(CLIENT_SECRET);
    }

    // 비즈 앱이 아니면 이메일 동의항목이 없어 email이 오지 않는다 — 숫자 id는 문자열로, 닉네임은 초안, 이름·이메일은 null.
    @Test
    void 숫자_id를_문자열로_바꾸고_닉네임을_받으며_이메일이_없으면_null이다(CapturedOutput output) {
        SocialUser user = fetchWith("{\"id\":4123456789,\"connected_at\":\"2026-12-01T03:00:00Z\","
                + "\"kakao_account\":{\"profile_nickname_needs_agreement\":false,\"profile\":{\"nickname\":\"카카오시험\"}}}");

        assertThat(user).isEqualTo(new SocialUser("4123456789", null, null, "카카오시험"));
        assertThat(output.getAll()).doesNotContain(CLIENT_SECRET, CODE, ACCESS_TOKEN);
    }

    @Test
    void 닉네임은_예전_위치도_읽고_이메일은_유효하고_인증된_것만_쓴다() {
        assertThat(fetchWith("{\"id\":11,\"properties\":{\"nickname\":\"예전닉\"}}").nickname()).isEqualTo("예전닉");

        String verified = "{\"id\":12,\"kakao_account\":{\"email\":\"qa.kakao@example.com\",\"is_email_valid\":true,\"is_email_verified\":true}}";
        assertThat(fetchWith(verified).email()).isEqualTo("qa.kakao@example.com");

        String notVerified = "{\"id\":13,\"kakao_account\":{\"email\":\"qa.kakao@example.com\",\"is_email_valid\":true,\"is_email_verified\":false}}";
        assertThat(fetchWith(notVerified).email()).isNull();
        String notValid = "{\"id\":14,\"kakao_account\":{\"email\":\"qa.kakao@example.com\",\"is_email_valid\":false,\"is_email_verified\":true}}";
        assertThat(fetchWith(notValid).email()).isNull();
    }

    @Test
    void 카카오_오류_시간_초과_잘못된_응답은_모두_502이고_로그에_비밀값이_없다(CapturedOutput output) {
        // 토큰 단계: 400(KOE320 — 이미 쓴 code)·500·시간 초과·access_token 없음
        expectToken(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"invalid_grant\",\"error_description\":\"authorization code not found for code=" + CODE + "\",\"error_code\":\"KOE320\"}"));
        assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");

        newServer();
        expectToken(withServerError());
        assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");

        newServer();
        expectToken(request -> {
            throw new SocketTimeoutException("Read timed out");
        });
        assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");

        newServer();
        expectToken(withSuccess("{\"token_type\":\"bearer\"}", MediaType.APPLICATION_JSON));
        assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");

        // 사용자 정보 단계: 401·id 없음·id가 숫자가 아님
        newServer();
        expectToken(withSuccess(tokenJson(), MediaType.APPLICATION_JSON));
        expectUser(withStatus(HttpStatus.UNAUTHORIZED));
        assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");

        for (String body : new String[] { "{\"kakao_account\":{}}", "{\"id\":\"abc\"}", "{\"id\":-5}", "{\"id\":1.5}" }) {
            newServer();
            expectToken(withSuccess(tokenJson(), MediaType.APPLICATION_JSON));
            expectUser(withSuccess(body, MediaType.APPLICATION_JSON));
            assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT))).as(body).isEqualTo("502 SOCIAL_PROVIDER_FAILED");
        }

        String logs = output.getAll();
        assertThat(logs).contains("간편 로그인 카카오 token 거절 status=400", "간편 로그인 카카오 token 실패 type=ResourceAccessException",
                "간편 로그인 카카오 user 응답 이상");
        assertThat(logs).doesNotContain(CLIENT_SECRET, CODE, ACCESS_TOKEN, "KOE320");
    }
}
