package com.baeksuescape.user.service.social;

import org.springframework.web.client.RestClient;

// FP-291 다른 패키지 시험(SocialLoginRealModeTest)이 MockRestServiceServer에 묶은 RestClient로 GoogleOAuthClient를 만들 때 쓴다(시험 전용).
public final class GoogleOAuthTestSupport {

    private GoogleOAuthTestSupport() {
    }

    public static GoogleOAuthClient client(RestClient restClient) {
        return new GoogleOAuthClient(restClient);
    }

    public static final String TOKEN_URI = GoogleOAuthClient.TOKEN_URI;
    public static final String USERINFO_URI = GoogleOAuthClient.USERINFO_URI;
    public static final String AUTHORIZATION_URI = GoogleOAuthClient.AUTHORIZATION_URI;
}
