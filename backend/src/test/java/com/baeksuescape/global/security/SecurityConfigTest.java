package com.baeksuescape.global.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import com.baeksuescape.notification.service.NotificationStreamService;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.baeksuescape.admin.mapper.AdminAccountMapper;
import com.baeksuescape.user.mapper.UserAccountMapper;

// FP-87 보안 설정 — 401·403 JSON, 역할별 경로, 탈퇴·잠금 계정, 임시 개방 경로, CORS 미리 요청. 실제 DB 없이 계정 상태 조회는 mock으로 대신한다.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityConfigTest {

    private static final String FRONT_ORIGIN = "http://localhost:5173";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JwtTokenProvider tokenProvider;

    @MockBean
    private UserAccountMapper userAccountMapper;
    // FP-80 /api/admin/**의 비밀번호 변경 필요 확인(PasswordChangeRequiredInterceptor)이 DB 대신 쓰는 mock. 기본은 null(변경 필요 없음).
    @MockBean
    private AdminAccountMapper adminAccountMapper;
    @MockBean
    private NotificationStreamService notificationStreamService;

    @BeforeEach
    void activeByDefault() {
        given(userAccountMapper.selectAccountStatus(anyLong())).willReturn("ACTIVE");
    }

    private String bearer(long userId, String role) {
        return "Bearer " + tokenProvider.issue(userId, role);
    }

    @Test
    void 토큰이_없으면_401_JSON() throws Exception {
        mvc.perform(get("/api/members/me/__test/ping"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors").isArray());
    }

    @Test
    void 틀린_토큰은_401() throws Exception {
        mvc.perform(get("/api/members/me/__test/ping").header(HttpHeaders.AUTHORIZATION, "Bearer broken"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void 사용자_토큰으로_내_정보_경로를_부르면_USER_ID를_받는다() throws Exception {
        mvc.perform(get("/api/members/me/__test/ping").header(HttpHeaders.AUTHORIZATION, bearer(7L, "ROLE_USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(7))
                .andExpect(jsonPath("$.role").value("ROLE_USER"));
    }

    @Test
    void 사용자_토큰으로_관리자_경로는_403_JSON() throws Exception {
        mvc.perform(get("/api/admin/__test/ping").header(HttpHeaders.AUTHORIZATION, bearer(7L, "ROLE_USER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.fieldErrors").isArray());
    }

    @Test
    void 관리자_토큰은_관리자_경로를_쓰고_사용자_경로는_403() throws Exception {
        mvc.perform(get("/api/admin/__test/ping").header(HttpHeaders.AUTHORIZATION, bearer(1L, "ROLE_ADMIN")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/members/me/__test/ping").header(HttpHeaders.AUTHORIZATION, bearer(1L, "ROLE_ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    void 탈퇴_회원은_토큰이_있어도_401() throws Exception {
        given(userAccountMapper.selectAccountStatus(9L)).willReturn("WITHDRAWN");
        mvc.perform(get("/api/members/me/__test/ping").header(HttpHeaders.AUTHORIZATION, bearer(9L, "ROLE_USER")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void 없는_회원은_401() throws Exception {
        given(userAccountMapper.selectAccountStatus(10L)).willReturn(null);
        mvc.perform(get("/api/members/me/__test/ping").header(HttpHeaders.AUTHORIZATION, bearer(10L, "ROLE_USER")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    // FP-80 잠긴 계정의 기존 토큰도 쓰지 못한다. 401 code는 ACCOUNT_LOCKED로 구분한다(FP-258 관리자는 ADMIN_ACCOUNT_LOCKED와 관리자 안내).
    @Test
    void 잠긴_회원과_관리자는_토큰이_있어도_401_ACCOUNT_LOCKED() throws Exception {
        given(userAccountMapper.selectAccountStatus(11L)).willReturn("LOCKED");
        given(userAccountMapper.selectAccountStatus(12L)).willReturn("LOCKED");
        mvc.perform(get("/api/members/me/__test/ping").header(HttpHeaders.AUTHORIZATION, bearer(11L, "ROLE_USER")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"))
                .andExpect(jsonPath("$.message").value("잠긴 계정입니다. 비밀번호 찾기에서 이메일 인증 후 비밀번호를 재설정하면 풀립니다."));
        mvc.perform(get("/api/admin/__test/ping").header(HttpHeaders.AUTHORIZATION, bearer(12L, "ROLE_ADMIN")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ADMIN_ACCOUNT_LOCKED"))
                .andExpect(jsonPath("$.message").value("잠긴 관리자 계정입니다. 다른 관리자에게 잠금 해제를 요청해 주세요."));
    }

    @Test
    void 임시_개방_경로는_토큰_없이_통과() throws Exception {
        mvc.perform(get("/api/finance/__test/ping")).andExpect(status().isOk());
    }

    @Test
    void 목록에_없는_그_밖의_API는_로그인이_필요하다() throws Exception {
        mvc.perform(get("/api/other/__test/ping")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/other/__test/ping").header(HttpHeaders.AUTHORIZATION, bearer(7L, "ROLE_USER")))
                .andExpect(status().isOk());
        mvc.perform(post("/api/auth/logout")).andExpect(status().isUnauthorized());
    }

    // FP-300 인증된 SSE 응답을 완료하면 ASYNC 재디스패치가 Security 권한 검사에서 차단되지 않는다.
    @Test
    void 인증된_SSE_emitter_완료_후_asyncDispatch가_응답을_마친다() throws Exception {
        String token = tokenProvider.issue(7L, "ROLE_USER");
        AtomicReference<SseEmitter> emitterReference = new AtomicReference<>();
        given(notificationStreamService.register(anyLong(), org.mockito.ArgumentMatchers.any()))
                .willAnswer(invocation -> {
                    SseEmitter emitter = new SseEmitter();
                    emitter.send(SseEmitter.event().name("connected").data("ok"));
                    emitterReference.set(emitter);
                    return emitter;
                });

        var opened = mvc.perform(get("/api/members/me/notifications/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(request().asyncStarted())
                .andReturn();
        emitterReference.get().complete();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch(opened))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string("event:connected\ndata:ok\n\n"));
    }

    // 로그인·가입 API는 아직 없으므로(작업 2) 401이 아닌지만 본다. 지금은 404 NOT_FOUND.
    @Test
    void 인증_API는_토큰_없이_부를_수_있다() throws Exception {
        for (String path : new String[] {"/api/auth/login", "/api/auth/signup", "/api/auth/email/send", "/api/auth/email/verify",
                "/api/auth/find-id", "/api/auth/password/reset", "/api/auth/social/exchange", "/api/auth/social/link",
                "/api/auth/admin/verify-code"}) {
            int status = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse().getStatus();
            assertThat(status).as(path).isNotIn(401, 403);
        }
    }

    // FP-291 간편 로그인 시작 주소(GET)는 토큰 없이 열려 있다(anyRequest().permitAll()) — 401·403이 아니라 302.
    // 보내는 곳은 각자 application.properties의 모드(DEV면 콜백 ?code=, REAL이면 Google 또는 키 없음 error)에 따라 다르므로 보지 않는다.
    @Test
    void 간편_로그인_시작_주소는_토큰_없이_부를_수_있다() throws Exception {
        mvc.perform(get("/oauth2/authorization/google").param("nonce", "browser-nonce-1234567890"))
                .andExpect(status().isFound())
                .andExpect(header().exists(HttpHeaders.LOCATION));
    }

    @Test
    void 허용한_출처의_CORS_미리_요청은_통과한다() throws Exception {
        mvc.perform(options("/api/members/me/__test/ping")
                        .header(HttpHeaders.ORIGIN, FRONT_ORIGIN)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PUT")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONT_ORIGIN));
    }

    @Test
    void 다른_출처의_CORS_미리_요청은_거부한다() throws Exception {
        mvc.perform(options("/api/members/me/__test/ping")
                        .header(HttpHeaders.ORIGIN, "http://evil.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }
}
