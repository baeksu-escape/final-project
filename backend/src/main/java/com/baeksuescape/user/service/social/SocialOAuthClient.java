package com.baeksuescape.user.service.social;

import java.net.URI;

import com.baeksuescape.global.config.AvenueProperties.ProviderKeys;

// FP-291 N-01-6 REAL 모드 제공자 하나의 OAuth 2.0 연동 — 제공자마다 이 인터페이스 구현(@Component) 하나를 둔다(지금은 GoogleOAuthClient).
// 네이버·카카오를 더할 때 구현 클래스를 하나 만들면 SocialLoginService가 provider()로 찾아 쓴다.
public interface SocialOAuthClient {

    SocialProvider provider();

    // 브라우저를 보낼 제공자 인증 주소(response_type=code). 시크릿은 넣지 않는다.
    URI authorizationUri(ProviderKeys keys, String redirectUri, String state);

    // 콜백이 받은 code를 토큰으로 바꾸고 사용자 정보를 받는다. 실패하면 ApiException(502 SOCIAL_PROVIDER_FAILED).
    SocialUser fetchUser(ProviderKeys keys, String code, String redirectUri);
}
