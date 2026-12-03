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
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.baeksuescape.global.config.AvenueProperties.ProviderKeys;
import com.baeksuescape.global.exception.ApiException;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;

/**
 * FP-291 GoogleOAuthClient — 실제 Google 대신 MockRestServiceServer로 토큰·사용자 정보 주소를 흉내 낸다(실제 키·실제 호출 없음).
 * 인증 주소 파라미터, 토큰 요청 폼·Bearer 헤더, email_verified 처리, Google 오류·시간 초과·잘못된 응답의 502, 로그에 비밀값이 없는지 본다.
 */
@ExtendWith(OutputCaptureExtension.class)
class GoogleOAuthClientTest {

    static final String CLIENT_ID = "test-client-id.apps.example";
    static final String CLIENT_SECRET = "test-secret-not-real-7731";
    static final String CODE = "test-auth-code-4/0Abc";
    static final String ACCESS_TOKEN = "test-access-token-ya29-9152";
    static final String REDIRECT = "http://localhost:5173/oauth/callback";

    private MockRestServiceServer server;
    private GoogleOAuthClient client;
    private final ProviderKeys keys = keys();
    private Level springWebLevel;

    static ProviderKeys keys() {
        ProviderKeys keys = new ProviderKeys();
        keys.setClientId(CLIENT_ID);
        keys.setClientSecret(CLIENT_SECRET);
        return keys;
    }

    // 흉내 낸 Google을 새로 만든다(한 시험 안에서 경우마다 다시 부른다).
    private void newServer() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GoogleOAuthClient(builder.build());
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

    private void expectToken(org.springframework.test.web.client.ResponseCreator response) {
        server.expect(requestTo(GoogleOAuthClient.TOKEN_URI))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(content().formDataContains(Map.of(
                        "code", CODE,
                        "client_id", CLIENT_ID,
                        "client_secret", CLIENT_SECRET,
                        "redirect_uri", REDIRECT,
                        "grant_type", "authorization_code")))
                .andRespond(response);
    }

    private void expectUserInfo(org.springframework.test.web.client.ResponseCreator response) {
        server.expect(requestTo(GoogleOAuthClient.USERINFO_URI))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + ACCESS_TOKEN))
                .andRespond(response);
    }

    static String tokenJson() {
        return "{\"access_token\":\"" + ACCESS_TOKEN + "\",\"token_type\":\"Bearer\",\"expires_in\":3599,\"scope\":\"openid email profile\"}";
    }

    static String userJson(String sub, Object emailVerified) {
        String verified = emailVerified instanceof String s ? "\"" + s + "\"" : String.valueOf(emailVerified);
        return "{\"sub\":\"" + sub + "\",\"name\":\"구글 시험\",\"email\":\"qa.google@example.com\",\"email_verified\":" + verified + "}";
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
    void 인증_주소에_필요한_값이_있고_시크릿은_없다() {
        String uri = client.authorizationUri(keys, REDIRECT, "state-123").toString();
        Map<String, String> query = UriComponentsBuilder.fromUriString(uri).build().getQueryParams().toSingleValueMap();

        assertThat(uri).startsWith(GoogleOAuthClient.AUTHORIZATION_URI + "?");
        assertThat(query).containsEntry("response_type", "code")
                .containsEntry("client_id", CLIENT_ID)
                .containsEntry("redirect_uri", REDIRECT)
                .containsEntry("scope", "openid%20email%20profile")
                .containsEntry("prompt", "select_account")
                .containsEntry("state", "state-123");
        assertThat(uri).doesNotContain(CLIENT_SECRET);
    }

    @Test
    void code를_토큰으로_바꾸고_사용자_정보를_받는다(CapturedOutput output) {
        expectToken(withSuccess(tokenJson(), MediaType.APPLICATION_JSON));
        expectUserInfo(withSuccess(userJson("109876543210987654321", true), MediaType.APPLICATION_JSON));

        SocialUser user = client.fetchUser(keys, CODE, REDIRECT);

        assertThat(user).isEqualTo(new SocialUser("109876543210987654321", "구글 시험", "qa.google@example.com"));
        server.verify();
        assertThat(output.getAll()).doesNotContain(CLIENT_SECRET, CODE, ACCESS_TOKEN);
    }

    @Test
    void 확인되지_않은_이메일은_채우지_않는다() {
        for (Object verified : new Object[] { false, "false", "null" }) {
            newServer();
            expectToken(withSuccess(tokenJson(), MediaType.APPLICATION_JSON));
            expectUserInfo(withSuccess(userJson("sub-1", verified), MediaType.APPLICATION_JSON));
            SocialUser user = client.fetchUser(keys, CODE, REDIRECT);
            assertThat(user.email()).as("email_verified=" + verified).isNull();
            assertThat(user.providerUserId()).isEqualTo("sub-1");
        }
        newServer();
        expectToken(withSuccess(tokenJson(), MediaType.APPLICATION_JSON));
        expectUserInfo(withSuccess(userJson("sub-2", "true"), MediaType.APPLICATION_JSON));
        assertThat(client.fetchUser(keys, CODE, REDIRECT).email()).as("문자열 true").isEqualTo("qa.google@example.com");
    }

    @Test
    void Google_오류_시간_초과_잘못된_응답은_모두_502이고_로그에_비밀값이_없다(CapturedOutput output) {
        // 토큰 단계: 400(invalid_grant — 이미 쓴 code)·500·시간 초과·access_token 없음·JSON 아님
        expectToken(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"invalid_grant\",\"error_description\":\"Bad Request " + CODE + "\"}"));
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
        expectToken(withSuccess("{\"token_type\":\"Bearer\"}", MediaType.APPLICATION_JSON));
        assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");

        newServer();
        expectToken(withSuccess("<html>oops</html>", MediaType.TEXT_HTML));
        assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");

        // 사용자 정보 단계: 401·시간 초과·sub 없음
        newServer();
        expectToken(withSuccess(tokenJson(), MediaType.APPLICATION_JSON));
        expectUserInfo(withStatus(HttpStatus.UNAUTHORIZED));
        assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");

        newServer();
        expectToken(withSuccess(tokenJson(), MediaType.APPLICATION_JSON));
        expectUserInfo(request -> {
            throw new SocketTimeoutException("Read timed out");
        });
        assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");

        newServer();
        expectToken(withSuccess(tokenJson(), MediaType.APPLICATION_JSON));
        expectUserInfo(withSuccess("{\"email\":\"qa.google@example.com\",\"email_verified\":true}", MediaType.APPLICATION_JSON));
        assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");

        String logs = output.getAll();
        assertThat(logs).contains("간편 로그인 Google token 거절 status=400", "간편 로그인 Google userinfo 실패 type=ResourceAccessException");
        assertThat(logs).doesNotContain(CLIENT_SECRET, CODE, ACCESS_TOKEN, "invalid_grant");
    }
}
