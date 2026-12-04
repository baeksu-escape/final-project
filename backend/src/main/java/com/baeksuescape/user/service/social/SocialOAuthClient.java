package com.baeksuescape.user.service.social;

import java.net.URI;

import com.baeksuescape.global.config.AvenueProperties.ProviderKeys;

// FP-291 N-01-6 REAL 모드 제공자 하나의 OAuth 2.0 연동 — 제공자마다 이 인터페이스 구현(@Component) 하나를 둔다
// (GoogleOAuthClient·KakaoOAuthClient·NaverOAuthClient). SocialLoginService가 provider()로 찾아 쓴다.
// 시간 제한·502 SOCIAL_PROVIDER_FAILED·로그 가림은 OAuthHttpSupport 하나를 함께 쓴다.
public interface SocialOAuthClient {

    SocialProvider provider();

    // 브라우저를 보낼 제공자 인증 주소(response_type=code). 시크릿은 넣지 않는다.
    URI authorizationUri(ProviderKeys keys, String redirectUri, String state);

    // 콜백이 받은 code를 토큰으로 바꾸고 사용자 정보를 받는다. 실패하면 ApiException(502 SOCIAL_PROVIDER_FAILED).
    SocialUser fetchUser(ProviderKeys keys, String code, String redirectUri);

    // FP-291 교환이 부르는 판 — 콜백의 state도 넘긴다(네이버는 토큰 요청에 state를 함께 보낸다). 기본은 state를 쓰지 않는다.
    default SocialUser fetchUser(ProviderKeys keys, String code, String redirectUri, String state) {
        return fetchUser(keys, code, redirectUri);
    }
}
