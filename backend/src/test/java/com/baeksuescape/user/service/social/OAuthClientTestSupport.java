package com.baeksuescape.user.service.social;

import org.springframework.web.client.RestClient;

// FP-291 다른 패키지 시험(SocialLoginRealModeTest)이 MockRestServiceServer에 묶은 RestClient로 카카오·네이버 클라이언트를 만들 때 쓴다(시험 전용).
// Google은 GoogleOAuthTestSupport를 그대로 쓴다.
public final class OAuthClientTestSupport {

    private OAuthClientTestSupport() {
    }

    public static KakaoOAuthClient kakao(RestClient restClient) {
        return new KakaoOAuthClient(restClient);
    }

    public static NaverOAuthClient naver(RestClient restClient) {
        return new NaverOAuthClient(restClient);
    }

    public static final String KAKAO_AUTHORIZATION_URI = KakaoOAuthClient.AUTHORIZATION_URI;
    public static final String KAKAO_TOKEN_URI = KakaoOAuthClient.TOKEN_URI;
    public static final String KAKAO_USER_URI = KakaoOAuthClient.USER_URI;
    public static final String NAVER_AUTHORIZATION_URI = NaverOAuthClient.AUTHORIZATION_URI;
    public static final String NAVER_TOKEN_URI = NaverOAuthClient.TOKEN_URI;
    public static final String NAVER_USER_URI = NaverOAuthClient.USER_URI;
}
