package com.baeksuescape.chat.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import com.baeksuescape.chat.dto.ChatMessageSavedEvent;
import com.baeksuescape.global.security.JwtTokenProvider;
import com.baeksuescape.global.security.TokenScope;
import com.baeksuescape.user.mapper.UserAccountMapper;

// FP-287 N-07-6 웹소켓 — 실제 포트로 연결해 첫 메시지 인증, 커밋 뒤 신호 전달 대상, 허용하지 않은 출처 거절을 본다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ChatWebSocketTest {

    private static final String AUTH_OK = "{\"type\":\"AUTH_OK\"}";
    private static final String SIGNAL = "{\"type\":\"MESSAGE\",\"roomId\":3}";

    @LocalServerPort
    private int port;
    @Autowired
    private JwtTokenProvider tokenProvider;
    @Autowired
    private ApplicationEventPublisher publisher;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @MockBean
    private UserAccountMapper userAccountMapper;

    private final List<WebSocketSession> opened = new ArrayList<>();

    // 받은 글과 닫힌 이유를 모아 두는 시험용 화면
    private static final class Client extends TextWebSocketHandler {
        final BlockingQueue<String> received = new LinkedBlockingQueue<>();
        final CompletableFuture<CloseStatus> closed = new CompletableFuture<>();
        WebSocketSession session;

        @Override
        protected void handleTextMessage(WebSocketSession s, TextMessage message) {
            received.add(message.getPayload());
        }

        @Override
        public void afterConnectionClosed(WebSocketSession s, CloseStatus status) {
            closed.complete(status);
        }

        String next() throws InterruptedException {
            return received.poll(5, TimeUnit.SECONDS);
        }
    }

    @BeforeEach
    void active() {
        given(userAccountMapper.selectAccountStatus(anyLong())).willReturn("ACTIVE");
    }

    @AfterEach
    void closeAll() throws Exception {
        for (WebSocketSession session : opened) session.close();
    }

    private Client connect(String origin) throws Exception {
        Client client = new Client();
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        if (origin != null) headers.setOrigin(origin);
        client.session = new StandardWebSocketClient()
                .execute(client, headers, URI.create("ws://localhost:" + port + "/ws/chat")).get(5, TimeUnit.SECONDS);
        opened.add(client.session);
        return client;
    }

    private Client login(long userId, String role) throws Exception {
        Client client = connect(null);
        client.session.sendMessage(new TextMessage(
                "{\"type\":\"AUTH\",\"token\":\"" + tokenProvider.issue(userId, role) + "\"}"));
        assertEquals(AUTH_OK, client.next());
        return client;
    }

    @Test
    void 커밋_뒤_방_주인과_관리자만_신호를_받는다() throws Exception {
        Client owner = login(7L, "ROLE_USER");
        Client other = login(8L, "ROLE_USER");
        Client admin = login(1L, "ROLE_ADMIN");

        new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> publisher.publishEvent(new ChatMessageSavedEvent(3L, 7L)));

        assertEquals(SIGNAL, owner.next());
        assertEquals(SIGNAL, admin.next());
        assertNull(other.received.poll(500, TimeUnit.MILLISECONDS));
    }

    @Test
    void 되돌린_저장은_알리지_않는다() throws Exception {
        Client owner = login(7L, "ROLE_USER");

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            publisher.publishEvent(new ChatMessageSavedEvent(3L, 7L));
            status.setRollbackOnly();
        });

        assertNull(owner.received.poll(500, TimeUnit.MILLISECONDS));
    }

    @Test
    void 잘못된_토큰이면_닫는다() throws Exception {
        Client client = connect(null);

        client.session.sendMessage(new TextMessage("{\"type\":\"AUTH\",\"token\":\"wrong\"}"));

        assertEquals(4401, client.closed.get(5, TimeUnit.SECONDS).getCode());
    }

    @Test
    void 잠긴_계정은_닫는다() throws Exception {
        given(userAccountMapper.selectAccountStatus(7L)).willReturn("LOCKED");
        Client client = connect(null);

        client.session.sendMessage(new TextMessage(
                "{\"type\":\"AUTH\",\"token\":\"" + tokenProvider.issue(7L, "ROLE_USER") + "\"}"));

        assertEquals(4401, client.closed.get(5, TimeUnit.SECONDS).getCode());
    }

    // 방 3(주인 7)에 새 메시지가 커밋된 것처럼 알린다.
    private void publishSaved() {
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> publisher.publishEvent(new ChatMessageSavedEvent(3L, 7L)));
    }

    @Test
    void 연결한_뒤_잠긴_계정에는_신호를_보내지_않고_닫는다() throws Exception {
        Client owner = login(7L, "ROLE_USER");
        Client admin = login(1L, "ROLE_ADMIN");
        given(userAccountMapper.selectAccountStatus(7L)).willReturn("LOCKED");

        publishSaved();

        assertEquals(SIGNAL, admin.next());
        assertEquals(4401, owner.closed.get(5, TimeUnit.SECONDS).getCode());
        assertNull(owner.received.poll(500, TimeUnit.MILLISECONDS));
    }

    @Test
    void 연결한_뒤_토큰이_만료되면_신호를_보내지_않고_닫는다() throws Exception {
        String token = tokenProvider.issueScoped(1L, "ROLE_ADMIN", TokenScope.ACCESS, Duration.ofSeconds(2)).token();
        Client admin = connect(null);
        admin.session.sendMessage(new TextMessage("{\"type\":\"AUTH\",\"token\":\"" + token + "\"}"));
        assertEquals(AUTH_OK, admin.next());
        Thread.sleep(3_000);

        publishSaved();

        assertEquals(4401, admin.closed.get(5, TimeUnit.SECONDS).getCode());
        assertNull(admin.received.poll(500, TimeUnit.MILLISECONDS));
    }

    @Test
    void 계정_상태를_확인하지_못하면_신호_없이_1011로_닫아_다시_연결하게_한다() throws Exception {
        Client owner = login(7L, "ROLE_USER");
        given(userAccountMapper.selectAccountStatus(7L))
                .willThrow(new IllegalStateException("조회 실패")).willReturn("ACTIVE");

        publishSaved();

        // 4401이 아니어야 화면이 다시 연결한다. 다시 연결하면 AUTH_OK를 받고 대화를 다시 읽는다.
        assertEquals(1011, owner.closed.get(5, TimeUnit.SECONDS).getCode());
        assertNull(owner.received.poll(500, TimeUnit.MILLISECONDS));
        Client again = login(7L, "ROLE_USER");
        publishSaved();
        assertEquals(SIGNAL, again.next());
    }

    @Test
    void 인증_중에_계정_상태를_조회하지_못하면_4401이_아닌_코드로_닫는다() throws Exception {
        given(userAccountMapper.selectAccountStatus(7L)).willThrow(new IllegalStateException("조회 실패"));
        Client client = connect(null);

        client.session.sendMessage(new TextMessage(
                "{\"type\":\"AUTH\",\"token\":\"" + tokenProvider.issue(7L, "ROLE_USER") + "\"}"));

        assertEquals(1011, client.closed.get(5, TimeUnit.SECONDS).getCode());
    }

    @Test
    void 한_계정의_여섯_번째_연결은_가장_오래된_연결만_4409로_닫는다() throws Exception {
        Client admin = login(1L, "ROLE_ADMIN");
        List<Client> mine = new ArrayList<>();
        for (int i = 0; i < 6; i++) mine.add(login(7L, "ROLE_USER"));

        assertEquals(4409, mine.get(0).closed.get(5, TimeUnit.SECONDS).getCode());
        publishSaved();
        for (Client client : mine.subList(1, 6)) assertEquals(SIGNAL, client.next());
        // 다른 계정의 연결은 개수에 넣지 않는다.
        assertEquals(SIGNAL, admin.next());
    }

    @Test
    void JSON이_아닌_첫_메시지는_닫는다() throws Exception {
        Client client = connect(null);

        client.session.sendMessage(new TextMessage("hello"));

        assertNotNull(client.closed.get(5, TimeUnit.SECONDS));
    }

    @Test
    void 허용하지_않은_출처는_연결할_수_없다() {
        assertThrows(ExecutionException.class, () -> connect("http://evil.example.com"));
    }
}
