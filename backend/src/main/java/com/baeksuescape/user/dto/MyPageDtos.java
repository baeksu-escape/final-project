package com.baeksuescape.user.dto;

import jakarta.validation.constraints.NotBlank;

// FP-87 N-04 마이페이지·N-05-1 직군 API 요청·응답. 모양은 프론트 myPageApi.js·myPageMockHandlers.js·dataInputApi.js와 같다.
public final class MyPageDtos {

    private MyPageDtos() {
    }

    // MEM-01 내 정보(이름·휴대폰·이메일은 가린 값, 휴대폰이 없으면 null). joinedAt은 'YYYY-MM-DD'.
    public record Profile(String loginId, String nickname, String name, String phone, String email, String joinedAt, String jobType) {
    }

    public record ProfileResponse(Profile profile) {
    }

    // MEM-02 가림 해제 결과(원래 값, 휴대폰은 010-1234-5678 꼴).
    public record UnmaskedProfile(String name, String phone, String email) {
    }

    public record UnmaskedResponse(UnmaskedProfile profile) {
    }

    // FP-322 MEM-02 요청 본문({ password })은 비밀번호 확인을 없애며 지웠다. 요청 본문 없이 부른다.

    // MEM-03 이메일 변경
    public record EmailChange(
            @NotBlank(message = "이메일을 입력해 주세요.") String email,
            @NotBlank(message = "이메일 인증을 완료해 주세요.") String emailVerificationToken) {
    }

    // MEM-04 비밀번호 변경
    public record PasswordChange(
            @NotBlank(message = "현재 비밀번호를 입력해 주세요.") String currentPassword,
            @NotBlank(message = "새 비밀번호를 입력해 주세요.") String newPassword) {
    }

    // MEM-08 N-04-3 닉네임 변경(FP-222). 규칙은 가입(AUTH-06)과 같다.
    public record NicknameChange(String nickname) {
    }

    // MEM-05 직군 선택. EMPLOYEE | SELF_EMPLOYED | FREELANCER
    // MEM-07 N-04-7 회원 탈퇴 요청. 간편 로그인 전용 계정(비밀번호 없음)은 값을 확인하지 않는다.
    public record Withdraw(String password) {
    }

    public record JobType(String jobType) {
    }

    // MEM-09 N-04-8 직군 변경 확정(FP-322) — 점수 산출 요청 번호(소문자 UUID)·바꿀 직군·새 직군으로 입력한 값(INP-02 본문과 같은 모양).
    public record JobChange(String requestId, String jobType, DataInputDtos.FinancialInput input) {
    }
}
