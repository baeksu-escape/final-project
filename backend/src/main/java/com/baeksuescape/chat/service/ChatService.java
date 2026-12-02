package com.baeksuescape.chat.service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baeksuescape.chat.dto.ChatDtos;
import com.baeksuescape.chat.dto.ChatMessageRow;
import com.baeksuescape.chat.dto.ChatMessageSavedEvent;
import com.baeksuescape.chat.dto.ChatRoomRow;
import com.baeksuescape.chat.mapper.ChatMapper;
import com.baeksuescape.global.exception.ApiException;
import com.baeksuescape.global.exception.ErrorResponse.FieldErrorItem;

// FP-287 N-07 1:1 채팅 — 회원당 방 하나이고 글자만 주고받는다. 어느 관리자든 답장할 수 있고 읽은 위치는 관리자끼리 함께 쓴다.
// 메시지 본문에는 개인정보가 섞일 수 있어 로그에 남기지 않는다.
@Service
public class ChatService {

    public static final String SENDER_USER = "USER";
    public static final String SENDER_ADMIN = "ADMIN";
    static final String WITHDRAWN = "WITHDRAWN";
    static final String LOCKED = "LOCKED";
    // 닉네임 검색어의 최대 글자 수(프론트 chatConstants.js SEARCH_MAX와 같음)
    static final int SEARCH_MAX = 20;
    // 한 번에 주는 메시지 수
    static final int MESSAGE_PAGE_SIZE = 50;
    public static final int DEFAULT_ROOM_PAGE_SIZE = 20;
    static final int MAX_ROOM_PAGE_SIZE = 50;
    // 회원이 USER_SEND_WINDOW 동안 보낼 수 있는 메시지 수. 시연에서 제한이 보이도록 작게 잡은 값이다(관리자 답장은 제한 없음).
    static final int USER_SEND_LIMIT = 5;
    static final Duration USER_SEND_WINDOW = Duration.ofMinutes(1);

    private final ChatMapper chatMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public ChatService(ChatMapper chatMapper, ApplicationEventPublisher eventPublisher, Clock clock) {
        this.chatMapper = chatMapper;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    // N-07-2 회원의 대화 보기. 문의한 적이 없으면 방 번호 없이 빈 목록
    public ChatDtos.MessagePage myMessages(long userId, Long afterId, Long beforeId) {
        ChatRoomRow room = chatMapper.selectRoomByUserId(userId);
        if (room == null) return new ChatDtos.MessagePage(null, List.of(), false);
        return page(room.getRoomId(), afterId, beforeId);
    }

    // N-07-1 회원이 문의를 보낸다. 첫 메시지면 방을 만든다. 1분에 USER_SEND_LIMIT건을 넘으면 429
    @Transactional
    public ChatDtos.Message sendAsUser(long userId, String content) {
        LocalDateTime now = LocalDateTime.now(clock);
        ChatRoomRow room = chatMapper.selectRoomByUserId(userId);
        long roomId = room != null ? room.getRoomId() : createRoom(userId, now);
        return save(roomId, userId, userId, SENDER_USER, content, now);
    }

    // N-07-5 회원이 화면에 보인 곳까지 읽음 처리
    @Transactional
    public void markReadAsUser(long userId, long lastMessageId) {
        ChatRoomRow room = chatMapper.selectRoomByUserId(userId);
        if (room != null) chatMapper.updateUserRead(room.getRoomId(), lastMessageId);
    }

    // N-07-5 회원의 안 읽은 답장 수
    public ChatDtos.UnreadCount userUnreadCount(long userId) {
        return new ChatDtos.UnreadCount(chatMapper.countUserUnread(userId));
    }

    // N-07-3 관리자 문의 목록 한 쪽(최근 메시지 순). q가 있으면 닉네임에 그 글자가 든 회원만 보여 준다.
    public ChatDtos.RoomPage rooms(int page, int size, String q) {
        int safePage = Math.max(page, 1);
        int safeSize = size < 1 ? DEFAULT_ROOM_PAGE_SIZE : Math.min(size, MAX_ROOM_PAGE_SIZE);
        String nicknameLike = toNicknameLike(q);
        List<ChatDtos.RoomSummary> items = chatMapper.selectRooms((safePage - 1) * safeSize, safeSize, nicknameLike).stream()
                .map(row -> new ChatDtos.RoomSummary(row.getRoomId(), row.getNickname(), row.getLastMessage(),
                        row.getLastMessageAt(), row.getUnreadCount(), LOCKED.equals(row.getOwnerStatusCode())))
                .toList();
        return new ChatDtos.RoomPage(items, safePage, safeSize, chatMapper.countRooms(nicknameLike));
    }

    // N-07-2 관리자가 한 방의 대화 보기
    public ChatDtos.MessagePage roomMessages(long roomId, Long afterId, Long beforeId) {
        requireRoom(roomId);
        return page(roomId, afterId, beforeId);
    }

    // N-07-4 관리자 답장. 탈퇴한 회원에게는 보낼 수 없다.
    @Transactional
    public ChatDtos.Message sendAsAdmin(long adminUserId, long roomId, String content) {
        ChatRoomRow room = requireRoom(roomId);
        if (WITHDRAWN.equals(room.getOwnerStatusCode())) {
            throw new ApiException(HttpStatus.CONFLICT, "MEMBER_WITHDRAWN", "탈퇴한 회원에게는 답장할 수 없습니다.");
        }
        return save(roomId, room.getUserId(), adminUserId, SENDER_ADMIN, content, LocalDateTime.now(clock));
    }

    // N-07-5 관리자 읽음 처리
    @Transactional
    public void markReadAsAdmin(long roomId, long lastMessageId) {
        requireRoom(roomId);
        chatMapper.updateAdminRead(roomId, lastMessageId);
    }

    // N-07-5 관리자의 안 읽은 문의 메시지 수
    public ChatDtos.UnreadCount adminUnreadCount() {
        return new ChatDtos.UnreadCount(chatMapper.countAdminUnread());
    }

    // 검색어를 LIKE 패턴으로 바꾼다. 비어 있으면 null(전체). %·_·\는 글자 그대로 찾는다.
    private static String toNicknameLike(String q) {
        if (q == null || q.isBlank()) return null;
        String text = q.strip();
        if (text.length() > SEARCH_MAX) {
            String message = "검색어는 " + SEARCH_MAX + "자까지 쓸 수 있습니다.";
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", message, List.of(new FieldErrorItem("q", message)));
        }
        return "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    // 방을 만든다. 같은 회원의 첫 메시지가 동시에 들어와 다른 요청이 먼저 만들었으면 그 방을 쓴다.
    private long createRoom(long userId, LocalDateTime now) {
        ChatRoomRow row = new ChatRoomRow();
        row.setUserId(userId);
        row.setCreatedAt(now);
        try {
            chatMapper.insertRoom(row);
            return row.getRoomId();
        } catch (DuplicateKeyException e) {
            return chatMapper.selectRoomByUserId(userId).getRoomId();
        }
    }

    // 방 행을 먼저 고쳐 잠근 뒤 메시지를 넣는다. 같은 방의 메시지 번호가 차례대로 커밋돼 afterId 조회에서 빠지지 않는다.
    private ChatDtos.Message save(long roomId, long ownerUserId, long senderUserId, String senderType, String content,
            LocalDateTime now) {
        chatMapper.touchRoom(roomId, now);
        // 방이 잠긴 뒤에 세야 동시에 보낸 요청이 함께 통과하지 않는다. 거절하면 위의 시각 변경도 되돌아간다.
        if (SENDER_USER.equals(senderType)) requireUnderSendLimit(roomId, now);
        ChatMessageRow row = new ChatMessageRow();
        row.setRoomId(roomId);
        row.setSenderUserId(senderUserId);
        row.setSenderTypeCode(senderType);
        row.setContent(content.strip());
        row.setCreatedAt(now);
        chatMapper.insertMessage(row);
        eventPublisher.publishEvent(new ChatMessageSavedEvent(roomId, ownerUserId));
        return toMessage(row);
    }

    // N-07-1 도배 방지(시연용 값): 이 방에 회원이 최근 1분 안에 보낸 글이 한도에 이르면 거절한다. DB로 세어 서버를 다시 켜도 유지된다.
    private void requireUnderSendLimit(long roomId, LocalDateTime now) {
        if (chatMapper.countUserMessagesSince(roomId, now.minus(USER_SEND_WINDOW)) >= USER_SEND_LIMIT) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "CHAT_SEND_LIMIT",
                    "시연용 제한: 메시지는 1분에 " + USER_SEND_LIMIT + "건까지 보낼 수 있습니다. 잠시 후 다시 보내 주세요.");
        }
    }

    // afterId가 있으면 그 뒤의 새 메시지, 없으면 최신(beforeId가 있으면 그 앞) 메시지를 오래된 것부터 준다.
    // 한 개를 더 읽어 남은 메시지가 있는지 확인한다.
    private ChatDtos.MessagePage page(long roomId, Long afterId, Long beforeId) {
        List<ChatMessageRow> rows = afterId != null
                ? chatMapper.selectMessagesAfter(roomId, afterId, MESSAGE_PAGE_SIZE + 1)
                : chatMapper.selectMessagesBefore(roomId, beforeId, MESSAGE_PAGE_SIZE + 1);
        boolean hasMore = rows.size() > MESSAGE_PAGE_SIZE;
        List<ChatMessageRow> kept = new ArrayList<>(hasMore ? rows.subList(0, MESSAGE_PAGE_SIZE) : rows);
        if (afterId == null) Collections.reverse(kept);
        return new ChatDtos.MessagePage(roomId, kept.stream().map(ChatService::toMessage).toList(), hasMore);
    }

    private ChatRoomRow requireRoom(long roomId) {
        ChatRoomRow room = chatMapper.selectRoom(roomId);
        if (room == null) throw new ApiException(HttpStatus.NOT_FOUND, "CHAT_ROOM_NOT_FOUND", "문의를 찾을 수 없습니다.");
        return room;
    }

    private static ChatDtos.Message toMessage(ChatMessageRow row) {
        return new ChatDtos.Message(row.getMessageId(), row.getSenderTypeCode(), row.getContent(), row.getCreatedAt());
    }
}
