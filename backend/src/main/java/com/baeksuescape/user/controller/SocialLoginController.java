package com.baeksuescape.user.controller;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.baeksuescape.user.dto.AuthRequests;
import com.baeksuescape.user.dto.AuthResponses;
import com.baeksuescape.user.service.ClientRateLimiter;
import com.baeksuescape.user.service.ClientRateLimiter.Rule;
import com.baeksuescape.user.service.social.SocialLoginService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

// FP-87 N-01-6 간편 로그인 API (AUTH-04·05) + 시작 주소. 경로는 프론트 socialLoginConfig.js SOCIAL_API와 같다.
// avenue.auth.social.mode=DEV면 개발용 가짜 제공자로 동작하고 응답에 devMode=true를 붙인다.
// FP-291 REAL이면 시작 주소가 Google 인증 주소로 보내고, 교환 요청의 state를 확인한 뒤 Google에서 사용자 정보를 받는다(devMode=false).
@RestController
public class SocialLoginController {

    private final SocialLoginService socialLoginService;
    private final ClientRateLimiter rateLimiter;

    public SocialLoginController(SocialLoginService socialLoginService, ClientRateLimiter rateLimiter) {
        this.socialLoginService = socialLoginService;
        this.rateLimiter = rateLimiter;
    }

    // N-01-6 시작 주소 — DEV는 프론트 콜백(/oauth/callback?code=…)으로 바로 돌려보내고 외부 제공자로 나가지 않는다.
    // FP-291 REAL은 제공자 인증 주소(state 포함)로 보내고, 제공자가 프론트 콜백(?code=…&state=…)으로 돌려보낸다.
    // FP-291 nonce: 프론트가 시작할 때 만든 일회용 값(sessionStorage). REAL에서 state와 묶어 로그인 CSRF를 막는다. DEV는 보지 않는다.
    // FP-291 리뷰: 같은 IP가 1분에 30회를 넘게 부르면(ClientRateLimiter SOCIAL_START) state·코드를 만들지 않고 콜백 error=social_busy로 보낸다(DEV·REAL 같음).
    @GetMapping("/oauth2/authorization/{provider}")
    public ResponseEntity<Void> start(@PathVariable("provider") String provider,
            @RequestParam(name = "nonce", required = false) String nonce, HttpServletRequest http) {
        URI target = rateLimiter.tryHit(Rule.SOCIAL_START, http.getRemoteAddr())
                ? socialLoginService.authorizationRedirect(provider, nonce)
                : socialLoginService.busyRedirect();
        return ResponseEntity.status(HttpStatus.FOUND).location(target).build();
    }

    // AUTH-04 일회용 코드 교환
    @PostMapping("/api/auth/social/exchange")
    public AuthResponses.SocialExchange exchange(@RequestBody AuthRequests.SocialExchange request) {
        return socialLoginService.exchange(request);
    }

    // AUTH-05 기존 계정에 연결
    // FP-258 아이디·비밀번호를 받으므로 로그인과 같은 IP 실패 제한을 함께 센다(ClientRateLimiter LOGIN_FAILURE).
    @PostMapping("/api/auth/social/link")
    public AuthResponses.Login link(@Valid @RequestBody AuthRequests.SocialLink request, HttpServletRequest http) {
        return rateLimiter.countFailures(Rule.LOGIN_FAILURE, http.getRemoteAddr(), () -> socialLoginService.link(request));
    }
}
