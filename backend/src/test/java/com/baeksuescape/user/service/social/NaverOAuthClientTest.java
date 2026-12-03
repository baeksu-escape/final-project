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
 * FP-291 NaverOAuthClient — 실제 네이버 대신 MockRestServiceServer로 토큰·회원 프로필 주소를 흉내 낸다(실제 키·실제 호출 없음).
 * 인증 주소, 토큰 폼에 state, response.id·name·email, 200 + error 토큰 응답·resultcode 이상·오류·시간 초과의 502, 로그에 비밀값이 없는지 본다.
 */
@ExtendWith(OutputCaptureExtension.class)
class NaverOAuthClientTest {

    static final String CLIENT_ID = "test-naver-client-id-7713";
    static final String CLIENT_SECRET = "test-naver-secret-not-real-0094";
    static final String CODE = "test-naver-code-Qw55";
    static final String STATE = "test-state-naver-1";
    static final String ACCESS_TOKEN = "test-naver-access-token-6281";
    static final String REDIRECT = "http://localhost:5173/oauth/callback";

    private MockRestServiceServer server;
    private NaverOAuthClient client;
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
        client = new NaverOAuthClient(builder.build());
    }

    @BeforeEach
    void setUp() {
        newServer();
        Logger springWeb = (Logger) LoggerFactory.getLogger("org.springframework.web");
        springWebLevel = springWeb.getLevel();
        springWeb.setLevel(Level.DEBUG);
    }

    @AfterEach
    void restoreLogLevel() {
        ((Logger) LoggerFactory.getLogger("org.springframework.web")).setLevel(springWebLevel);
    }

    private void expectToken(ResponseCreator response) {
        server.expect(requestTo(NaverOAuthClient.TOKEN_URI))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(content().formDataContains(Map.of(
                        "grant_type", "authorization_code",
                        "client_id", CLIENT_ID,
                        "client_secret", CLIENT_SECRET,
                        "code", CODE,
                        "state", STATE)))
                .andRespond(response);
    }

    private void expectUser(ResponseCreator response) {
        server.expect(requestTo(NaverOAuthClient.USER_URI))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + ACCESS_TOKEN))
                .andRespond(response);
    }

    static String tokenJson() {
        return "{\"access_token\":\"" + ACCESS_TOKEN + "\",\"refresh_token\":\"test-refresh\",\"token_type\":\"bearer\",\"expires_in\":\"3600\"}";
    }

    static String userJson(String id) {
        return "{\"resultcode\":\"00\",\"message\":\"success\",\"response\":{"
                + (id == null ? "" : "\"id\":\"" + id + "\",") + "\"name\":\"네이버시험\",\"email\":\"qa.naver@example.com\",\"nickname\":\"nv\"}}";
    }

    private String failure(Runnable action) {
        try {
            action.run();
        } catch (ApiException e) {
            assertThat(e.getMessage()).doesNotContain(CLIENT_SECRET, CODE, ACCESS_TOKEN, STATE);
            return e.getStatus().value() + " " + e.getCode();
        }
        return "no error";
    }

    @Test
    void 인증_주소에_필요한_값이_있고_시크릿은_없다() {
        String uri = client.authorizationUri(keys, REDIRECT, STATE).toString();
        Map<String, String> query = UriComponentsBuilder.fromUriString(uri).build().getQueryParams().toSingleValueMap();

        assertThat(uri).startsWith(NaverOAuthClient.AUTHORIZATION_URI + "?");
        assertThat(query).containsEntry("response_type", "code")
                .containsEntry("client_id", CLIENT_ID)
                .containsEntry("redirect_uri", REDIRECT)
                .containsEntry("auth_type", "reauthenticate")
                .containsEntry("state", STATE);
        assertThat(uri).doesNotContain(CLIENT_SECRET);
    }

@Test
    void code와_state로_토큰을_받고_회원_프로필의_id_이름_이메일을_쓴다(CapturedOutput output) {
        expectToken(withSuccess(tokenJson(), MediaType.APPLICATION_JSON));
        expectUser(withSuccess(userJson("naver-id-AbC_123"), MediaType.APPLICATION_JSON));

        SocialUser user = client.fetchUser(keys, CODE, REDIRECT, STATE);

        assertThat(user).isEqualTo(new SocialUser("naver-id-AbC_123", "네이버시험", "qa.naver@example.com", null));
        server.verify();
        assertThat(output.getAll()).doesNotContain(CLIENT_SECRET, CODE, ACCESS_TOKEN);
    }

    @Test
    void 네이버_오류_시간_초과_잘못된_응답은_모두_502이고_로그에_비밀값이_없다(CapturedOutput output) {
        // 토큰 단계: 네이버는 오류도 200 + error로 준다 · 500 · 시간 초과 · access_token 없음
        expectToken(withSuccess("{\"error\":\"invalid_request\",\"error_description\":\"no valid data in session " + CODE + "\"}",
                MediaType.APPLICATION_JSON));
        assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT, STATE))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");

        newServer();
        expectToken(withServerError());
        assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT, STATE))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");

        newServer();
        expectToken(request -> {
            throw new SocketTimeoutException("Read timed out");
        });
        assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT, STATE))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");

        newServer();
        expectToken(withSuccess("{\"token_type\":\"bearer\"}", MediaType.APPLICATION_JSON));
        assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT, STATE))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");

        // 프로필 단계: 401 · resultcode 이상 · response 없음 · id 없음
        newServer();
        expectToken(withSuccess(tokenJson(), MediaType.APPLICATION_JSON));
        expectUser(withStatus(HttpStatus.UNAUTHORIZED));
        assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT, STATE))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");

        for (String body : new String[] { "{\"resultcode\":\"024\",\"message\":\"Authentication failed\"}",
                "{\"resultcode\":\"00\",\"message\":\"success\"}", userJson(null) }) {
            newServer();
            expectToken(withSuccess(tokenJson(), MediaType.APPLICATION_JSON));
            expectUser(withSuccess(body, MediaType.APPLICATION_JSON));
            assertThat(failure(() -> client.fetchUser(keys, CODE, REDIRECT, STATE))).as(body).isEqualTo("502 SOCIAL_PROVIDER_FAILED");
        }

        String logs = output.getAll();
        assertThat(logs).contains("간편 로그인 네이버 token 응답 이상: error 응답", "간편 로그인 네이버 token 실패 type=ResourceAccessException",
                "간편 로그인 네이버 user 응답 이상: resultcode 이상");
        assertThat(logs).doesNotContain(CLIENT_SECRET, CODE, ACCESS_TOKEN, "no valid data");
    }
}
