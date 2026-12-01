package com.baeksuescape.user.service.social;

// FP-291 N-01-6 실제 제공자에게서 받은 사용자 — providerUserId는 USER_SOCIAL_ACCOUNT.PROVIDER_USER_ID(Google은 sub, 카카오는 숫자 id를 문자열로, 네이버는 response.id).
// email은 제공자가 확인한 주소일 때만 채우고(Google email_verified=true, 카카오 is_email_valid·is_email_verified=true), 아니면 null이라 가입 화면에 미리 채우지 않는다.
// nickname은 실명을 주지 않는 제공자(카카오)의 별명 — 가입 화면 닉네임 칸 초안으로만 쓴다. 없으면 null.
public record SocialUser(String providerUserId, String name, String email, String nickname) {

    // 닉네임이 없는 제공자(Google)·기존 시험용.
    public SocialUser(String providerUserId, String name, String email) {
        this(providerUserId, name, email, null);
    }
}
