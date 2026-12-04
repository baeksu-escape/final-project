package com.baeksuescape.user.controller;

import java.time.Instant;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.baeksuescape.assessment.dto.ScoreDtos;
import com.baeksuescape.global.security.AuthUser;
import com.baeksuescape.global.security.JwtTokenProvider;
import com.baeksuescape.user.dto.AuthResponses;
import com.baeksuescape.user.dto.MyPageDtos;
import com.baeksuescape.user.service.JobChangeService;
import com.baeksuescape.user.service.MyPageService;
import com.baeksuescape.user.service.WithdrawalService;

import jakarta.validation.Valid;

// FP-87 N-04 마이페이지·N-05-1 직군 API (API 정의서 v0.2 MEM-01~05). 경로·필드는 프론트 myPageApi.js·dataInputApi.js와 같다.
// /api/members/me/**는 일반 사용자(ROLE_USER)만 부르고, USER_ID는 토큰에서 받는다(URL에 넣지 않는다).
@RestController
@RequestMapping("/api/members/me")
public class MyPageController {

    private static final String BEARER = "Bearer ";

    private final MyPageService myPageService;
    private final WithdrawalService withdrawalService;
    private final JwtTokenProvider tokenProvider;
    private final JobChangeService jobChangeService;

    public MyPageController(MyPageService myPageService, WithdrawalService withdrawalService, JwtTokenProvider tokenProvider,
            JobChangeService jobChangeService) {
        this.myPageService = myPageService;
        this.withdrawalService = withdrawalService;
        this.tokenProvider = tokenProvider;
        this.jobChangeService = jobChangeService;
    }

    // MEM-01 N-04-1 내 정보 조회(가린 값)
    @GetMapping("/profile")
    public MyPageDtos.ProfileResponse profile(@AuthenticationPrincipal AuthUser user) {
        return myPageService.profile(user.userId());
    }

    // MEM-02 N-04-2 가림 해제 — 본인의 원래 이름·휴대폰·이메일. FP-322 비밀번호 확인을 없애 요청 본문이 없다(보내도 읽지 않는다).
    @PostMapping("/profile/unmask")
    public MyPageDtos.UnmaskedResponse unmask(@AuthenticationPrincipal AuthUser user) {
        return myPageService.unmask(user.userId());
    }

    // MEM-03 N-04-3 이메일 변경
    @PutMapping("/email")
    public Map<String, Object> changeEmail(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody MyPageDtos.EmailChange request) {
        myPageService.changeEmail(user.userId(), request);
        return Map.of();
    }

    // MEM-08 N-04-3 닉네임 변경(FP-222) — { nickname } → {}. 같은 값이면 400 SAME_NICKNAME, 다른 회원이 쓰면 409 DUPLICATE_NICKNAME.
    @PatchMapping("/nickname")
    public Map<String, Object> changeNickname(@AuthenticationPrincipal AuthUser user, @RequestBody MyPageDtos.NicknameChange request) {
        myPageService.changeNickname(user.userId(), request);
        return Map.of();
    }

    // MEM-04 N-04-3 비밀번호 변경
    @PutMapping("/password")
    public Map<String, Object> changePassword(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody MyPageDtos.PasswordChange request) {
        myPageService.changePassword(user.userId(), request);
        return Map.of();
    }

    // MEM-07 N-04-7 회원 탈퇴(상태 변경, DDL v0.3.2 W1). 본문 { password } → {} (프론트 myPageMockHandlers.js와 같다).
    // 간편 로그인 전용 계정의 최근 로그인 확인용으로 이 요청 토큰의 발급 시각(iat)을 함께 넘긴다. 토큰은 JWT 필터가 이미 검증했다.
    @DeleteMapping
    public Map<String, Object> withdraw(@AuthenticationPrincipal AuthUser user, @RequestBody(required = false) MyPageDtos.Withdraw request,
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization) {
        Instant issuedAt = tokenProvider.issuedAt(authorization.substring(BEARER.length()).trim()).orElse(null);
        withdrawalService.withdraw(user.userId(), request, issuedAt);
        return Map.of();
    }

    // MEM-05 N-05-1 직군 선택 — 첫 선택과 입력 저장 전 다시 고르기만 받는다(FP-322, 저장 뒤 변경은 409 JOB_TYPE_LOCKED → MEM-09). 같은 직군·틀린 값은 400
    @PatchMapping("/job-type")
    public AuthResponses.Me selectJobType(@AuthenticationPrincipal AuthUser user, @RequestBody MyPageDtos.JobType request) {
        return myPageService.selectJobType(user.userId(), request);
    }

    // MEM-09 N-04-8 직군 변경 확정(FP-322) — 새 직군·새 입력을 받아 직군 변경·입력 저장·점수 산출을 한 번에 한다.
    // 응답은 RPT-01과 같다. SCORED일 때만 바뀌고, 산출 불가(NOT_SCORABLE)·오류면 아무것도 바뀌지 않는다.
    @PostMapping("/job-change")
    public ScoreDtos.ScoreResponse changeJob(@AuthenticationPrincipal AuthUser user, @RequestBody MyPageDtos.JobChange request) {
        return jobChangeService.change(user.userId(), request);
    }
}
