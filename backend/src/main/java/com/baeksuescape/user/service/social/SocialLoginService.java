package com.baeksuescape.user.service.social;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import com.baeksuescape.global.config.AvenueProperties;
import com.baeksuescape.global.exception.ApiException;
import com.baeksuescape.global.log.SystemLogService;
import com.baeksuescape.user.dto.AuthRequests;
import com.baeksuescape.user.dto.AuthResponses;
import com.baeksuescape.user.dto.UserAccount;
import com.baeksuescape.user.mapper.UserAccountMapper;
import com.baeksuescape.user.mapper.UserSocialAccountMapper;
import com.baeksuescape.user.service.AuthErrors;
import com.baeksuescape.user.service.AuthEventLog;
import com.baeksuescape.user.service.AuthService;

// FP-87 N-01-6 간편 로그인(AUTH-04·05) — avenue.auth.social.mode=DEV에서 실제 제공자 대신 개발용 가짜 제공자로 프론트 흐름을 끝까지 돌린다.
//   시작 주소 → 프론트 콜백(?code) → 교환: 연결된 계정이면 바로 로그인, 처음이면 LINK_REQUIRED(기존 계정 연결 또는 가입).
//   제공자마다 가짜 사용자가 하나라서, DEV에서는 먼저 연결한 계정 하나로만 그 제공자 로그인이 된다.
// FP-291 avenue.auth.social.mode=REAL이면 시작 주소가 실제 제공자(Google·카카오·네이버, SocialOAuthClient 구현)로 보내고,
//   교환이 state(10분·1회용·시작한 제공자와 시작한 브라우저의 nonce 해시에 묶음)를 확인한 뒤 code를 제공자 토큰·사용자 정보로 바꿔 같은 처리(연결 로그인 / LINK_REQUIRED)로 넘긴다.
//   클라이언트 ID·시크릿은 환경변수로만 받는다(AvenueProperties.Social). 키가 없는 제공자는 프론트 콜백에 error를 붙여 돌려보낸다.
@Service
public class SocialLoginService {

    // 사용자가 취소하거나 실패했을 때 프론트 콜백이 읽는 error 값과 다른, 서버 설정 문제 표시.
    // FP-291 REAL을 지원하면서 더 쓰지 않는다(예전 값, 프론트는 설정 오류 안내로 보여 준다).
    static final String MODE_NOT_SUPPORTED_ERROR = "social_mode_not_supported";
    // FP-291 REAL 모드 콜백 error 값 — 모르는 제공자 / 그 제공자 구현·키 없음 / state가 너무 많이 쌓임
    static final String INVALID_PROVIDER_ERROR = "invalid_provider";
    static final String PROVIDER_NOT_CONFIGURED_ERROR = "social_provider_not_configured";
    static final String BUSY_ERROR = "social_busy";
    // FP-291 REAL 시작에 브라우저 nonce가 없거나 길이가 틀림(프론트는 32바이트 Base64URL = 43자를 만든다)
    static final String NONCE_MISSING_ERROR = "social_nonce_missing";
    static final int NONCE_MIN = 16;
    static final int NONCE_MAX = 128;

    private final AvenueProperties properties;
    private final DevSocialStore store;
    private final UserSocialAccountMapper socialMapper;
    private final UserAccountMapper userMapper;
    private final AuthService authService;
    // FP-299 N-28-1 간편 로그인 연결 로그
    private final AuthEventLog authLog;
    private final Map<SocialProvider, SocialOAuthClient> clients = new EnumMap<>(SocialProvider.class);

    // DEV 모드만 쓰는 곳(제공자 구현 없음)·FP-299 시험용.
    public SocialLoginService(AvenueProperties properties, DevSocialStore store, UserSocialAccountMapper socialMapper,
            UserAccountMapper userMapper, AuthService authService, AuthEventLog authLog) {
        this(properties, store, socialMapper, userMapper, authService, authLog, List.of());
    }

    // FP-291 REAL 모드 제공자 구현(@Component SocialOAuthClient)을 모두 받아 제공자별로 둔다. FP-299 연결 로그도 함께 받는다.
    @Autowired
    public SocialLoginService(AvenueProperties properties, DevSocialStore store, UserSocialAccountMapper socialMapper,
            UserAccountMapper userMapper, AuthService authService, AuthEventLog authLog, List<SocialOAuthClient> oauthClients) {
        this.properties = properties;
        this.store = store;
        this.socialMapper = socialMapper;
        this.userMapper = userMapper;
        this.authService = authService;
        this.authLog = authLog;
        oauthClients.forEach(client -> clients.put(client.provider(), client));
    }

    // FP-291 리뷰: 시작 주소를 같은 IP가 너무 자주 부를 때(ClientRateLimiter SOCIAL_START) 돌려보낼 콜백 주소 — 브라우저 이동이라 JSON 429 대신
    //   기존 error 값(social_busy)을 붙인다. state·일회용 코드는 만들지 않는다.
    public URI busyRedirect() {
        return UriComponentsBuilder.fromUriString(callbackUrl()).queryParam("error", BUSY_ERROR).build().toUri();
    }

    public URI authorizationRedirect(String providerKey) {
        return authorizationRedirect(providerKey, null);
    }

    // 시작 주소(GET /oauth2/authorization/{provider}) — DEV면 일회용 코드를 붙인 프론트 콜백 주소(nonce는 보지 않는다, state와 같은 기준).
    // FP-291 REAL이면 state를 만들어 제공자 인증 주소로 보낸다. 모르는 제공자·키 없음·state 상한이면 error를 붙인 콜백 주소(서버는 멈추지 않는다).
    //   nonce: 시작한 브라우저가 sessionStorage에 둔 일회용 값. 해시만 state와 묶어 두고, 없거나 길이가 틀리면 제공자로 보내지 않는다(로그인 CSRF 막기).
    public URI authorizationRedirect(String providerKey, String nonce) {
        UriComponentsBuilder callback = UriComponentsBuilder.fromUriString(callbackUrl());
        SocialProvider provider = SocialProvider.fromKey(providerKey).orElse(null);
        if (provider == null) return callback.queryParam("error", INVALID_PROVIDER_ERROR).build().toUri();
        if (isDevMode()) return callback.queryParam("code", store.issueCode(provider)).build().toUri();

        SocialOAuthClient client = clients.get(provider);
        AvenueProperties.ProviderKeys keys = keysFor(provider);
        if (client == null || keys == null || !keys.configured()) {
            return callback.queryParam("error", PROVIDER_NOT_CONFIGURED_ERROR).build().toUri();
        }
        if (nonce == null || nonce.length() < NONCE_MIN || nonce.length() > NONCE_MAX) {
            return callback.queryParam("error", NONCE_MISSING_ERROR).build().toUri();
        }
        return store.issueState(provider, nonceHash(nonce))
                .map(state -> client.authorizationUri(keys, callbackUrl(), state))
                .orElseGet(() -> callback.queryParam("error", BUSY_ERROR).build().toUri());
    }

    // AUTH-04 일회용 코드 교환.
    // FP-258 트랜잭션을 걸지 않는다 — 조회만 하고, 성공 처리는 confirmLogin이 계정 행 잠금 안(자기 트랜잭션)에서 한 뒤 로그를 남긴다.
    // FP-291 REAL이면 state와 그 state에 묶인 nonce를 먼저 확인한다(없음·틀림·재사용·만료·다른 브라우저는 제공자를 부르지 않고 400).
    //   외부 호출 중에는 DB 커넥션을 쥐지 않는다.
    public AuthResponses.SocialExchange exchange(AuthRequests.SocialExchange request) {
        if (!isDevMode()) return exchangeReal(request);
        SocialProvider provider = store.takeCode(request.code()).orElseThrow(SocialLoginService::invalidCode);
        return resolve(provider, provider.devProviderUserId(), provider.devProfile(), true);
    }

    private AuthResponses.SocialExchange exchangeReal(AuthRequests.SocialExchange request) {
        DevSocialStore.PendingState pending = store.takeState(request.state()).orElseThrow(SocialLoginService::invalidState);
        // 시작한 브라우저가 아니면(nonce 없음·다름) 같은 거절. state는 이미 꺼내 지웠으므로 다시 쓸 수 없다.
        if (request.nonce() == null || !MessageDigest.isEqual(
                nonceHash(request.nonce()).getBytes(StandardCharsets.US_ASCII), pending.nonceHash().getBytes(StandardCharsets.US_ASCII))) {
            throw invalidState();
        }
        SocialProvider provider = pending.provider();
        SocialOAuthClient client = clients.get(provider);
        AvenueProperties.ProviderKeys keys = keysFor(provider);
        if (client == null || keys == null || !keys.configured()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SOCIAL_PROVIDER_NOT_CONFIGURED", "지금은 이 간편 로그인을 쓸 수 없습니다.");
        }
        if (request.code() == null || request.code().isBlank()) throw invalidCode();
        // FP-291 네이버는 토큰 요청에 state를 함께 보낸다(다른 제공자는 쓰지 않는다). 카카오는 이름 대신 닉네임만, 이메일은 없을 수 있다.
        SocialUser user = client.fetchUser(keys, request.code(), callbackUrl(), request.state());
        return resolve(provider, user.providerUserId(), new AuthResponses.SocialProfile(user.name(), user.email(), user.nickname()), false);
    }

    // DEV·REAL 공통 — 연결된 계정이면 로그인, 연결이 없거나 탈퇴 회원이면 LINK_REQUIRED(가입 화면에 채울 프로필과 연결 키).
    private AuthResponses.SocialExchange resolve(SocialProvider provider, String providerUserId, AuthResponses.SocialProfile profile,
            boolean devMode) {
        Long userId = socialMapper.selectUserId(provider.name(), providerUserId);
        UserAccount account = userId == null ? null : userMapper.selectById(userId);
        if (account == null || account.isWithdrawn()) {
            String linkKey = store.issueLinkKey(new DevSocialStore.PendingLink(provider.name(), providerUserId));
            return AuthResponses.SocialExchange.linkRequired(linkKey, provider.key(), profile, devMode);
        }
        // FP-297 잠금 종류별 안내(로그인과 같은 AuthErrors.lockedFor).
        if (account.isLocked()) throw AuthErrors.lockedFor(account);
        if (account.isAdmin()) throw AuthErrors.socialAdminNotAllowed();
        return AuthResponses.SocialExchange.linked(authService.confirmLogin(account), devMode);
    }

    // AUTH-05 기존 계정에 연결 — 아이디·비밀번호는 일반 로그인과 같은 규칙(실패 횟수·잠금)으로 확인한다. 관리자 계정은 연결하지 않는다.
    // FP-258 트랜잭션을 걸지 않는다 — authenticate가 계정 행 잠금을 자기 트랜잭션에서만 쥐고, 실패 로그는 커넥션을 돌려준 뒤 남기게 한다.
    //   연결 저장은 한 건 INSERT이고, 동시에 같은 연결을 넣으면 DB UNIQUE가 막아 409로 바꾼다.
    // FP-291 DEV·REAL 모두 같다(연결 키는 교환이 만든다).
    public AuthResponses.Login link(AuthRequests.SocialLink request) {
        DevSocialStore.PendingLink pending = store.findLinkKey(request.linkKey()).orElseThrow(AuthErrors::socialLinkExpired);
        UserAccount account = authService.authenticate(request.loginId(), request.password());
        if (account.isAdmin()) throw AuthErrors.socialAdminNotAllowed();
        if (socialMapper.countByUserAndProvider(account.getUserId(), pending.providerCode()) > 0) throw alreadyLinked();
        try {
            socialMapper.insertLink(account.getUserId(), pending.providerCode(), pending.providerUserId());
        } catch (DuplicateKeyException e) {
            throw alreadyLinked();
        }
        store.removeLinkKey(request.linkKey());
        // FP-299 N-28-1 연결은 한 문장 저장(트랜잭션 없음)으로 이미 끝났으므로 바로 남긴다. 제공자 코드와 가린 아이디만 넣는다.
        authLog.record(SystemLogService.Type.AUTH, AuthEventLog.AUTH_SOURCE,
                "간편 로그인 연결 (" + pending.providerCode() + ", " + SystemLogService.maskLoginId(account.getLoginId()) + ")", account.getUserId());
        AuthResponses.Login login = authService.confirmLogin(account);
        // N-38-3·N-01-6 연결이 끝난 뒤 알림을 보낸다(알림 실패는 연결 결과에 영향을 주지 않는다).
        authService.notifySocialLinked(account.getUserId());
        return new AuthResponses.Login(login.accessToken(), login.user(), isDevMode());
    }

    private boolean isDevMode() {
        return properties.getAuth().getSocial().getMode() == AvenueProperties.SocialMode.DEV;
    }

    private String callbackUrl() {
        return properties.getAuth().getSocial().getCallbackUrl();
    }

    // FP-291 제공자별 키(AvenueProperties.Social). 키가 없으면 그 제공자만 "쓸 수 없음" 안내가 나온다.
    private AvenueProperties.ProviderKeys keysFor(SocialProvider provider) {
        return switch (provider) {
            case GOOGLE -> properties.getAuth().getSocial().getGoogle();
            case KAKAO -> properties.getAuth().getSocial().getKakao();
            case NAVER -> properties.getAuth().getSocial().getNaver();
        };
    }

    private static ApiException invalidState() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SOCIAL_STATE", "간편 로그인을 처음부터 다시 시도해 주세요.");
    }

    // FP-291 nonce는 원문 대신 SHA-256(Base64URL)으로만 메모리에 둔다.
    static String nonceHash(String nonce) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(nonce.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256을 쓸 수 없습니다", e);
        }
    }

    private static ApiException invalidCode() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SOCIAL_CODE", "소셜 로그인 코드를 확인할 수 없습니다.");
    }

    // FP-291 리뷰: 가입(AuthService)과 같은 409를 쓰도록 AuthErrors로 모았다(응답 code·문구는 그대로).
    private static ApiException alreadyLinked() {
        return AuthErrors.socialAlreadyLinked();
    }
}
