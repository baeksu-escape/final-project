package com.baeksuescape.user.service.social;

// FP-291 N-01-6 실제 제공자에게서 받은 사용자 — providerUserId는 USER_SOCIAL_ACCOUNT.PROVIDER_USER_ID(Google은 sub).
// email은 제공자가 확인한 주소일 때만 채우고(Google email_verified=true), 아니면 null이라 가입 화면에 미리 채우지 않는다.
public record SocialUser(String providerUserId, String name, String email) {
}
