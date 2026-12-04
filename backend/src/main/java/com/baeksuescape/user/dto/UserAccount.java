package com.baeksuescape.user.dto;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.Setter;

// FP-87 APP_USER 한 행(DDL v0.3.2). 이름·휴대폰·이메일은 암호문(*Enc)과 검색용 HMAC만 들고 있다. 응답으로 바로 내보내지 않는다.
@Getter
@Setter
public class UserAccount {

    public static final String ROLE_USER = "ROLE_USER";
    public static final String ROLE_ADMIN = "ROLE_ADMIN";
    public static final String ACTIVE = "ACTIVE";
    public static final String LOCKED = "LOCKED";
    public static final String WITHDRAWN = "WITHDRAWN";
    // FP-297 잠금 종류(LOCK_TYPE_CODE, DDL C21) — 비밀번호 10회 실패(재설정으로 풀림)와 관리자 잠금(관리자만 해제).
    public static final String LOCK_AUTO_FAIL = "AUTO_FAIL";
    public static final String LOCK_ADMIN = "ADMIN";

    private Long userId;
    private String loginId;
    private String passwordHash;
    private String nickname;
    private String nameEnc;
    private String phoneEnc;
    private String phoneHmac;
    private String emailEnc;
    private String emailHmac;
    private Integer birthYear;
    private String workerTypeCode;
    private String roleCode;
    private String accountStatusCode;
    private int loginFailCount;
    // FP-80 관리자 첫 로그인·임시 비밀번호 재발급 뒤 'Y'(비밀번호를 바꿔야 ACCESS 토큰을 받는다)
    private String passwordChangeRequiredYn;
    private LocalDateTime lastLoginAt;
    private LocalDateTime createdAt;
    // FP-258 행을 마지막으로 고친 시각. 닉네임·이메일 변경 등으로도 바뀌므로 로그인 제한에는 쓰지 않는다.
    private LocalDateTime updatedAt;
    // FP-258 N-01-3 마지막 로그인 실패 시각(LAST_LOGIN_FAIL_AT). 5회 실패 뒤 5분 제한은 이 시각부터 잰다. 실패 횟수를 0으로 돌릴 때 함께 비운다.
    private LocalDateTime lastLoginFailAt;
    // FP-297 잠금 종류. LOCKED일 때만 AUTO_FAIL·ADMIN, 그 밖에는 null.
    private String lockTypeCode;

    public boolean isAdmin() {
        return ROLE_ADMIN.equals(roleCode);
    }

    public boolean isLocked() {
        return LOCKED.equals(accountStatusCode);
    }

    // FP-297 관리자가 잠근 계정(비밀번호 재설정으로 풀 수 없다).
    public boolean isLockedByAdmin() {
        return isLocked() && LOCK_ADMIN.equals(lockTypeCode);
    }

    public boolean isPasswordChangeRequired() {
        return "Y".equals(passwordChangeRequiredYn);
    }

    public boolean isWithdrawn() {
        return WITHDRAWN.equals(accountStatusCode);
    }
}
