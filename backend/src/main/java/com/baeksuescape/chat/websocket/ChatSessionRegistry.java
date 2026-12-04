package com.baeksuescape.chat.websocket;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

import com.baeksuescape.chat.dto.ChatMessageSavedEvent;
import com.baeksuescape.global.security.AuthUser;

// FP-287 N-07-6 인증을 마친 웹소켓 연결 목록과 새 메시지 신호 보내기. 연결은 서버 메모리에만 있다(서버 한 대 전제).
// 신호에는 방 번호만 담는다. 본문은 화면이 REST로 다시 조회하므로 권한·계정 상태 검사를 그때 다시 받는다.
@Component
public class ChatSessionRegistry {

    private static final Logger log = LoggerFactory.getLogger(ChatSessionRegistry.class);
    private static final String ADMIN_ROLE = "ROLE_ADMIN";
    // 인증에 실패했거나 더는 허용되지 않는 연결을 닫는 코드. 화면은 이 코드를 받으면 다시 연결하지 않는다.
    static final CloseStatus AUTH_FAILED = new CloseStatus(4401, "AUTH_FAILED");
    // 계정당 연결 수를 넘겨 가장 오래된 연결을 닫는 코드. 화면은 다시 연결하지 않고 폴링한다(다시 연결하면 서로 밀어낸다).
    static final CloseStatus TOO_MANY_CONNECTIONS = new CloseStatus(4409, "TOO_MANY_CONNECTIONS");
    // 한 계정이 동시에 열어 둘 수 있는 연결 수(알림 SSE와 같은 값). 화면 탭 하나가 연결 하나를 쓴다.
    static final int MAX_CONNECTIONS_PER_USER = 5;
    // 한 연결에 보내는 데 걸리는 시간(밀리초)과 밀린 데이터(바이트)의 한도. 넘으면 그 연결을 포기한다.
    private static final int SEND_TIME_LIMIT_MILLIS = 5_000;
    private static final int BUFFER_SIZE_LIMIT = 16 * 1024;

    private final Map<String, Connection> connections = new ConcurrentHashMap<>();
    // 연결을 등록한 순서. 어느 연결이 가장 오래됐는지 가린다.
    private final AtomicLong order = new AtomicLong();
    // 연결 등록과 한도 넘는 연결 고르기를 한 번에 하게 묶는 잠금 대상
    private final Object registerLock = new Object();

    // 연결 하나의 주인과 보내기 통로. stillAllowed: 토큰이 만료되지 않았고 계정이 잠금·탈퇴가 아니면 true
    private record Connection(AuthUser user, WebSocketSession session, BooleanSupplier stillAllowed, long order) {
    }

    // 인증된 연결을 등록한다. 여러 스레드가 함께 보내도 안전한 통로로 감싼다.
    // 같은 계정의 연결이 한도를 넘으면 가장 오래된 것부터 닫는다.
    public void register(AuthUser user, WebSocketSession session, BooleanSupplier stillAllowed) {
        List<String> oldest;
        // 같은 계정이 동시에 연결해도 개수를 정확히 세도록 등록과 고르기를 함께 잠근다. 닫기는 잠금 밖에서 한다.
        synchronized (registerLock) {
            connections.put(session.getId(), new Connection(user,
                    new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MILLIS, BUFFER_SIZE_LIMIT),
                    stillAllowed, order.incrementAndGet()));
            oldest = overLimit(user.userId());
        }
        oldest.forEach(id -> drop(id, TOO_MANY_CONNECTIONS));
        send(session.getId(), "{\"type\":\"AUTH_OK\"}");
    }

    // 이 계정의 연결 가운데 한도를 넘는 만큼을 오래된 것부터 고른다.
    private List<String> overLimit(long userId) {
        List<Map.Entry<String, Connection>> mine = connections.entrySet().stream()
                .filter(entry -> entry.getValue().user().userId() == userId)
                .sorted(Comparator.comparingLong((Map.Entry<String, Connection> entry) -> entry.getValue().order()))
                .toList();
        return mine.stream().limit(Math.max(mine.size() - MAX_CONNECTIONS_PER_USER, 0)).map(Map.Entry::getKey).toList();
    }

    public void remove(WebSocketSession session) {
        connections.remove(session.getId());
    }

    public boolean isRegistered(WebSocketSession session) {
        return connections.containsKey(session.getId());
    }

    // 메시지 저장이 커밋된 뒤 방 주인의 연결과 모든 관리자 연결에 신호를 보낸다. 보내기 직전에 아직 허용되는 연결인지 다시 확인한다.
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMessageSaved(ChatMessageSavedEvent event) {
        String signal = "{\"type\":\"MESSAGE\",\"roomId\":" + event.roomId() + "}";
        connections.forEach((id, connection) -> {
            AuthUser user = connection.user();
            if (!ADMIN_ROLE.equals(user.role()) && user.userId() != event.ownerUserId()) return;
            boolean allowed;
            try {
                allowed = connection.stillAllowed().getAsBoolean();
            } catch (RuntimeException e) {
                // 확인하지 못하면 신호 없이 닫는다(1011). 열어 두면 화면이 폴링하지 않아 저장된 메시지가 안 보일 수 있고,
                // 닫으면 화면이 다시 연결해 다시 읽는다. 이미 저장된 메시지 요청은 실패시키지 않는다.
                log.warn("채팅 연결 확인 실패, 연결을 닫습니다: userId={}", user.userId());
                drop(id, CloseStatus.SERVER_ERROR);
                return;
            }
            if (allowed) send(id, signal);
            else drop(id, AUTH_FAILED);
        });
    }

    // 목록에서 빼고 닫는다.
    private void drop(String sessionId, CloseStatus status) {
        Connection connection = connections.remove(sessionId);
        if (connection == null) return;
        try {
            connection.session().close(status);
        } catch (IOException | RuntimeException ignored) {
            // 이미 끊긴 연결이면 무시한다.
        }
    }

    // 보내지 못한 연결은 목록에서 빼고 닫는다. 메시지 저장에는 영향이 없다.
    private void send(String sessionId, String payload) {
        Connection connection = connections.get(sessionId);
        if (connection == null) return;
        try {
            connection.session().sendMessage(new TextMessage(payload));
        } catch (IOException | RuntimeException e) {
            log.debug("채팅 신호 전송 실패, 연결을 정리합니다: userId={}", connection.user().userId());
            drop(sessionId, CloseStatus.NORMAL);
        }
    }
}
