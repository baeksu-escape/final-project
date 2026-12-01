package com.baeksuescape.user.service;

import static com.baeksuescape.user.service.UserFixtures.CLOCK;
import static com.baeksuescape.user.service.UserFixtures.CRYPTO;
import static com.baeksuescape.user.service.UserFixtures.ENCODER;
import static com.baeksuescape.user.service.UserFixtures.HMAC;
import static com.baeksuescape.user.service.UserFixtures.PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.mockito.BDDMockito.given;

import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.baeksuescape.global.TestKeys;
import com.baeksuescape.global.config.AvenueProperties;
import com.baeksuescape.global.exception.ApiException;
import com.baeksuescape.global.log.SystemLogMapper;
import com.baeksuescape.global.log.SystemLogService;
import com.baeksuescape.global.security.JwtTokenProvider;
import com.baeksuescape.notification.service.NotificationService;
import com.baeksuescape.user.dto.AuthRequests;
import com.baeksuescape.user.dto.AuthResponses;
import com.baeksuescape.user.dto.UserAccount;
import com.baeksuescape.user.mapper.UserAccountMapper;
import com.baeksuescape.user.mapper.UserConsentMapper;
import com.baeksuescape.user.mapper.UserSocialAccountMapper;
import com.baeksuescape.user.service.social.DevSocialStore;
import com.baeksuescape.user.service.social.GoogleOAuthTestSupport;
import com.baeksuescape.user.service.social.SocialLoginService;

/**
 * FP-291 N-01-6 간편 로그인 REAL 모드(Google) — 시작 주소 → state 확인 → 흉내 낸 Google(MockRestServiceServer) 토큰·사용자 정보 → 연결 로그인 / LINK_REQUIRED.
 * 키 없음·모르는 제공자, state 없음·틀림·재사용·만료, Google 오류·시간 초과, email_verified=false, 관리자·잠김·탈퇴, REAL 연결(AUTH-05)을 본다. DB는 mock으로 대신한다.
 */
@ExtendWith({ MockitoExtension.class, OutputCaptureExtension.class })
@MockitoSettings(strictness = Strictness.LENIENT)
class SocialLoginRealModeTest {

    private static final String CLIENT_ID = "test-client-id.apps.example";
    private static final String CLIENT_SECRET = "test-secret-not-real-5508";
    private static final String CODE = "test-google-code-4/0Xyz";
    private static final String ACCESS_TOKEN = "test-access-token-ya29-6604";
    private static final String CALLBACK = "http://localhost:5173/oauth/callback";
    // FP-291 시작한 브라우저가 sessionStorage에 두는 일회용 값(프론트는 32바이트 Base64URL 43자)
    private static final String NONCE = "test-browser-nonce-Q2hlY2tNZUluVGhlTG9ncw";

    @Mock
    private UserAccountMapper userMapper;
    @Mock
    private UserConsentMapper consentMapper;
    @Mock
    private UserSocialAccountMapper socialMapper;
    @Mock
    private EmailVerificationService emailVerification;

    private final AvenueProperties properties = TestKeys.properties();
    private final JwtTokenProvider tokenProvider = new JwtTokenProvider(properties);
    private final MovableClock storeClock = new MovableClock(CLOCK.instant());
    private final DevSocialStore store = new DevSocialStore(storeClock);
    private AuthService auth;
    private AuthEventLog authLog;
    private MockRestServiceServer google;
    private SocialLoginService social;

    // state 만료를 보려고 저장소 시계만 앞으로 돌린다.
    private static final class MovableClock extends Clock {
        private Instant now;

        MovableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return CLOCK.getZone();
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @BeforeEach
    void setUp() {
        properties.getAuth().getSocial().setMode(AvenueProperties.SocialMode.REAL);
        properties.getAuth().getSocial().getGoogle().setClientId(CLIENT_ID);
        properties.getAuth().getSocial().getGoogle().setClientSecret(CLIENT_SECRET);
        // FP-299 develop 병합: AuthService·SocialLoginService가 인증 로그(AuthEventLog)를 함께 받는다.
        SystemLogService systemLog = new SystemLogService(mock(SystemLogMapper.class), TransactionOperations.withoutTransaction(), CLOCK);
        authLog = new AuthEventLog(systemLog, TransactionOperations.withoutTransaction());
        auth = new AuthService(userMapper, consentMapper, socialMapper, emailVerification, null, store, new UserViewFactory(userMapper, CRYPTO),
                tokenProvider, ENCODER, CRYPTO, HMAC, CLOCK, null, systemLog,
                new LoginAttemptService(userMapper, ENCODER, CLOCK), mock(NotificationService.class), authLog);
        newGoogle();
    }

    // 흉내 낸 Google을 새로 만들고 그 클라이언트로 서비스를 다시 만든다(저장소·매퍼는 그대로).
    private void newGoogle() {
        RestClient.Builder builder = RestClient.builder();
        google = MockRestServiceServer.bindTo(builder).build();
        social = new SocialLoginService(properties, store, socialMapper, userMapper, auth, authLog,
                List.of(GoogleOAuthTestSupport.client(builder.build())));
    }

    private static String codeOf(Runnable action) {
        try {
            action.run();
        } catch (ApiException e) {
            assertThat(e.getMessage()).doesNotContain(CLIENT_SECRET, CODE, ACCESS_TOKEN, NONCE);
            return e.getStatus().value() + " " + e.getCode();
        }
        return "no error";
    }

    // 시작 주소를 부르고 Google 인증 주소인지 본 뒤 state를 꺼낸다.
    private String startGoogle() {
        return startGoogle(NONCE);
    }

    private String startGoogle(String nonce) {
        String location = social.authorizationRedirect("google", nonce).toString();
        assertThat(location).startsWith(GoogleOAuthTestSupport.AUTHORIZATION_URI + "?");
        Map<String, String> query = UriComponentsBuilder.fromUriString(location).build().getQueryParams().toSingleValueMap();
        assertThat(query).containsEntry("client_id", CLIENT_ID).containsEntry("redirect_uri", CALLBACK)
                .containsEntry("response_type", "code").containsEntry("scope", "openid%20email%20profile").containsKey("state");
        assertThat(location).doesNotContain(CLIENT_SECRET).doesNotContain(nonce);
        return query.get("state");
    }

    private void expectGoogle(String sub, boolean emailVerified) {
        google.expect(requestTo(GoogleOAuthTestSupport.TOKEN_URI))
                .andRespond(withSuccess("{\"access_token\":\"" + ACCESS_TOKEN + "\",\"token_type\":\"Bearer\"}", MediaType.APPLICATION_JSON));
        google.expect(requestTo(GoogleOAuthTestSupport.USERINFO_URI))
                .andExpect(header("Authorization", "Bearer " + ACCESS_TOKEN))
                .andRespond(withSuccess("{\"sub\":\"" + sub + "\",\"name\":\"구글 시험\",\"email\":\"qa.google@example.com\",\"email_verified\":"
                        + emailVerified + "}", MediaType.APPLICATION_JSON));
    }

    // 시작 → 흉내 낸 Google → 교환을 한 번에 한다.
    private AuthResponses.SocialExchange signIn(String sub, boolean emailVerified) {
        newGoogle();
        String state = startGoogle();
        expectGoogle(sub, emailVerified);
        AuthResponses.SocialExchange result = social.exchange(new AuthRequests.SocialExchange(CODE, state, NONCE));
        google.verify();
        return result;
    }

    private String signInError(String sub) {
        return codeOf(() -> signIn(sub, true));
    }

    @Test
    void 키가_있으면_Google로_보내고_state로_교환해_연결된_계정은_바로_로그인한다() {
        given(socialMapper.selectUserId("GOOGLE", "g-sub-linked")).willReturn(7L);
        given(userMapper.selectById(7L)).willReturn(UserFixtures.user(7L, "employee"));
        String state = startGoogle();
        expectGoogle("g-sub-linked", true);

        AuthResponses.SocialExchange result = social.exchange(new AuthRequests.SocialExchange(CODE, state, NONCE));

        google.verify();
        assertThat(result.result()).isEqualTo("LINKED");
        assertThat(result.devMode()).isFalse();
        assertThat(tokenProvider.parse(result.accessToken())).isPresent();
        // 같은 state는 다시 쓸 수 없고, 그때 Google을 부르지 않는다(기대하지 않은 호출이면 MockRestServiceServer가 실패시킨다).
        assertThat(codeOf(() -> social.exchange(new AuthRequests.SocialExchange(CODE, state, NONCE)))).isEqualTo("400 INVALID_SOCIAL_STATE");
    }

    @Test
    void 처음_보는_Google_사용자는_LINK_REQUIRED와_프로필이고_확인되지_않은_이메일은_비운다() {
        AuthResponses.SocialExchange first = signIn("g-sub-new", true);
        assertThat(first.result()).isEqualTo("LINK_REQUIRED");
        assertThat(first.provider()).isEqualTo("google");
        assertThat(first.devMode()).isFalse();
        assertThat(first.profile()).isEqualTo(new AuthResponses.SocialProfile("구글 시험", "qa.google@example.com"));
        assertThat(store.findLinkKey(first.linkKey())).contains(new DevSocialStore.PendingLink("GOOGLE", "g-sub-new"));

        AuthResponses.SocialExchange unverified = signIn("g-sub-unverified", false);
        assertThat(unverified.result()).isEqualTo("LINK_REQUIRED");
        assertThat(unverified.profile()).isEqualTo(new AuthResponses.SocialProfile("구글 시험", null));
    }

    @Test
    void state가_없거나_틀리거나_만료면_400이고_Google을_부르지_않는다() {
        assertThat(codeOf(() -> social.exchange(new AuthRequests.SocialExchange(CODE, null)))).isEqualTo("400 INVALID_SOCIAL_STATE");
        assertThat(codeOf(() -> social.exchange(new AuthRequests.SocialExchange(CODE)))).isEqualTo("400 INVALID_SOCIAL_STATE");
        assertThat(codeOf(() -> social.exchange(new AuthRequests.SocialExchange(CODE, "made-up-state")))).isEqualTo("400 INVALID_SOCIAL_STATE");

        String expired = startGoogle();
        storeClock.advance(Duration.ofMinutes(10));
        assertThat(codeOf(() -> social.exchange(new AuthRequests.SocialExchange(CODE, expired, NONCE)))).isEqualTo("400 INVALID_SOCIAL_STATE");

        // code가 비었으면 state는 쓰이고 Google은 부르지 않는다.
        String state = startGoogle();
        assertThat(codeOf(() -> social.exchange(new AuthRequests.SocialExchange(" ", state, NONCE)))).isEqualTo("400 INVALID_SOCIAL_CODE");
        assertThat(codeOf(() -> social.exchange(new AuthRequests.SocialExchange(CODE, state, NONCE)))).isEqualTo("400 INVALID_SOCIAL_STATE");
        google.verify();
    }

    @Test
    void 키가_없거나_구현이_없는_제공자는_콜백_error로_돌려보낸다() {
        assertThat(social.authorizationRedirect("kakao").toString()).isEqualTo(CALLBACK + "?error=social_provider_not_configured");
        assertThat(social.authorizationRedirect("naver").toString()).isEqualTo(CALLBACK + "?error=social_provider_not_configured");
        assertThat(social.authorizationRedirect("facebook").toString()).isEqualTo(CALLBACK + "?error=invalid_provider");

        String state = startGoogle();
        properties.getAuth().getSocial().getGoogle().setClientSecret(" ");
        assertThat(social.authorizationRedirect("google").toString()).isEqualTo(CALLBACK + "?error=social_provider_not_configured");
        // 시작한 뒤 키가 빠졌으면 교환도 Google을 부르지 않고 400
        assertThat(codeOf(() -> social.exchange(new AuthRequests.SocialExchange(CODE, state, NONCE)))).isEqualTo("400 SOCIAL_PROVIDER_NOT_CONFIGURED");

        properties.getAuth().getSocial().getGoogle().setClientId(null);
        properties.getAuth().getSocial().getGoogle().setClientSecret(null);
        assertThat(social.authorizationRedirect("google").toString()).isEqualTo(CALLBACK + "?error=social_provider_not_configured");
        google.verify();
    }

    @Test
    void state가_상한까지_쌓이면_시작을_잠시_거절한다() {
        for (int i = 0; i < 10_000; i++) startGoogle();
        assertThat(social.authorizationRedirect("google", NONCE).toString()).isEqualTo(CALLBACK + "?error=social_busy");
        // 10분이 지나 만료된 state가 지워지면 다시 시작된다.
        storeClock.advance(Duration.ofMinutes(10));
        startGoogle();
    }

    @Test
    void Google_오류와_시간_초과는_502이고_응답과_로그에_비밀값이_없다(CapturedOutput output) {
        for (ResponseCreator tokenResponse : new ResponseCreator[] {
                withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body("{\"error\":\"invalid_grant\"}"),
                withStatus(HttpStatus.SERVICE_UNAVAILABLE),
                request -> {
                    throw new SocketTimeoutException("Read timed out");
                } }) {
            newGoogle();
            String state = startGoogle();
            google.expect(requestTo(GoogleOAuthTestSupport.TOKEN_URI)).andRespond(tokenResponse);
            assertThat(codeOf(() -> social.exchange(new AuthRequests.SocialExchange(CODE, state, NONCE)))).isEqualTo("502 SOCIAL_PROVIDER_FAILED");
            google.verify();
            // 실패한 state도 다시 쓸 수 없다(처음부터 다시 시도).
            assertThat(codeOf(() -> social.exchange(new AuthRequests.SocialExchange(CODE, state, NONCE)))).isEqualTo("400 INVALID_SOCIAL_STATE");
        }
        assertThat(output.getAll()).contains("간편 로그인 Google token").doesNotContain(CLIENT_SECRET, CODE, ACCESS_TOKEN, NONCE);
    }

    @Test
    void 관리자는_403_잠긴_계정은_종류별_423_탈퇴_회원은_다시_연결한다() {
        given(socialMapper.selectUserId("GOOGLE", "g-sub-7")).willReturn(7L);

        given(userMapper.selectById(7L)).willReturn(UserFixtures.account(7L, "admin", UserAccount.ROLE_ADMIN, UserAccount.ACTIVE));
        assertThat(signInError("g-sub-7")).isEqualTo("403 SOCIAL_ADMIN_NOT_ALLOWED");

        UserAccount autoLocked = UserFixtures.account(7L, "locked", UserAccount.ROLE_USER, UserAccount.LOCKED);
        autoLocked.setLockTypeCode(UserAccount.LOCK_AUTO_FAIL);
        given(userMapper.selectById(7L)).willReturn(autoLocked);
        assertThat(signInError("g-sub-7")).isEqualTo("423 ACCOUNT_LOCKED");

        UserAccount adminLocked = UserFixtures.account(7L, "locked", UserAccount.ROLE_USER, UserAccount.LOCKED);
        adminLocked.setLockTypeCode(UserAccount.LOCK_ADMIN);
        given(userMapper.selectById(7L)).willReturn(adminLocked);
        assertThat(signInError("g-sub-7")).isEqualTo("423 ACCOUNT_LOCKED_BY_ADMIN");

        given(userMapper.selectById(7L)).willReturn(UserFixtures.account(7L, "gone", UserAccount.ROLE_USER, UserAccount.WITHDRAWN));
        assertThat(signIn("g-sub-7", true).result()).isEqualTo("LINK_REQUIRED");
    }

    @Test
    void REAL에서도_연결_키로_기존_계정에_연결한다() {
        String linkKey = signIn("g-sub-link", true).linkKey();
        given(userMapper.selectByLoginId("employee")).willReturn(UserFixtures.user(7L, "employee"));
        given(userMapper.selectById(7L)).willReturn(UserFixtures.user(7L, "employee"));

        AuthResponses.Login login = social.link(new AuthRequests.SocialLink(linkKey, "employee", PASSWORD));

        assertThat(login.devMode()).isFalse();
        assertThat(tokenProvider.parse(login.accessToken())).isPresent();
        verify(socialMapper).insertLink(7L, "GOOGLE", "g-sub-link");
        assertThat(store.findLinkKey(linkKey)).isEmpty();
    }

    // ---- FP-291 로그인 CSRF 막기: state는 시작한 브라우저의 nonce와 묶인다 ----

    @Test
    void 시작한_브라우저의_nonce가_맞을_때만_교환하고_다르거나_없으면_Google을_부르지_않는다(CapturedOutput output) {
        given(socialMapper.selectUserId("GOOGLE", "g-sub-csrf")).willReturn(7L);
        given(userMapper.selectById(7L)).willReturn(UserFixtures.user(7L, "employee"));

        // 다른 nonce(공격자가 시작한 콜백을 피해자 브라우저가 연 경우) — 400, Google 호출 없음, 그 state는 맞는 nonce로도 다시 못 쓴다
        String attackerState = startGoogle("attacker-browser-nonce-0001");
        assertThat(codeOf(() -> social.exchange(new AuthRequests.SocialExchange(CODE, attackerState, NONCE)))).isEqualTo("400 INVALID_SOCIAL_STATE");
        assertThat(codeOf(() -> social.exchange(new AuthRequests.SocialExchange(CODE, attackerState, "attacker-browser-nonce-0001"))))
                .isEqualTo("400 INVALID_SOCIAL_STATE");

        // 다른 브라우저(sessionStorage에 값 없음)로 연 콜백 — 400
        String otherBrowser = startGoogle();
        assertThat(codeOf(() -> social.exchange(new AuthRequests.SocialExchange(CODE, otherBrowser, null)))).isEqualTo("400 INVALID_SOCIAL_STATE");
        String emptyNonce = startGoogle();
        assertThat(codeOf(() -> social.exchange(new AuthRequests.SocialExchange(CODE, emptyNonce, "")))).isEqualTo("400 INVALID_SOCIAL_STATE");
        google.verify();

        // 같은 브라우저(nonce 일치) — 로그인, 그 뒤 같은 state·nonce 재사용은 400
        String state = startGoogle();
        expectGoogle("g-sub-csrf", true);
        assertThat(social.exchange(new AuthRequests.SocialExchange(CODE, state, NONCE)).result()).isEqualTo("LINKED");
        google.verify();
        assertThat(codeOf(() -> social.exchange(new AuthRequests.SocialExchange(CODE, state, NONCE)))).isEqualTo("400 INVALID_SOCIAL_STATE");

        // nonce 원문은 로그·요청 toString에 나오지 않는다
        assertThat(output.getAll()).doesNotContain(NONCE, "attacker-browser-nonce-0001");
        assertThat(new AuthRequests.SocialExchange(CODE, state, NONCE).toString()).doesNotContain(NONCE, CODE, state);
    }

    @Test
    void 시작에_nonce가_없거나_길이가_틀리면_Google로_보내지_않는다() {
        for (String nonce : new String[] { null, "", "short-nonce", "x".repeat(129) }) {
            assertThat(social.authorizationRedirect("google", nonce).toString()).as("nonce=" + nonce)
                    .isEqualTo(CALLBACK + "?error=social_nonce_missing");
        }
        // 1개짜리(예전 호출)도 nonce 없음과 같다
        assertThat(social.authorizationRedirect("google").toString()).isEqualTo(CALLBACK + "?error=social_nonce_missing");
        // 키 없음·모르는 제공자 안내가 nonce 안내보다 먼저다
        assertThat(social.authorizationRedirect("kakao", null).toString()).isEqualTo(CALLBACK + "?error=social_provider_not_configured");
        assertThat(social.authorizationRedirect("facebook", null).toString()).isEqualTo(CALLBACK + "?error=invalid_provider");
        // 16자·128자는 받는다
        startGoogle("n".repeat(16));
        startGoogle("n".repeat(128));
    }
}
