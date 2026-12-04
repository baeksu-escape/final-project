package com.baeksuescape.chat.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.baeksuescape.chat.dto.ChatMessageRow;
import com.baeksuescape.chat.dto.ChatRoomRow;
import com.baeksuescape.chat.dto.ChatRoomSummaryRow;

/**
 * FP-287 ChatMapper를 실제 Oracle DB에 붙여 SQL과 컬럼 매핑을 확인하는 통합 테스트(-Ddb.it=true일 때만 실행).
 * CHAT_ROOM·CHAT_MESSAGE가 있어야 하고(create_chat_tables.sql), 넣은 행은 끝나면 되돌린다(@Transactional).
 */
@SpringBootTest
@Transactional
@EnabledIfSystemProperty(named = "db.it", matches = "true")
class ChatMapperIT {

    // 기존 문의보다 항상 최근이 되게 하는 시각
    private static final LocalDateTime FUTURE = LocalDateTime.of(2099, 1, 1, 0, 0);

    @Autowired
    private ChatMapper mapper;
    @Autowired
    private JdbcTemplate jdbc;

    private long userId;
    private long roomId;

    // 아직 채팅방이 없는 회원에게 방을 하나 만든다.
    @BeforeEach
    void createRoom() {
        userId = jdbc.queryForObject("""
                SELECT MIN(U.USER_ID) FROM APP_USER U
                 WHERE U.ACCOUNT_STATUS_CODE = 'ACTIVE' AND U.ROLE_CODE = 'ROLE_USER'
                   AND NOT EXISTS (SELECT 1 FROM CHAT_ROOM R WHERE R.USER_ID = U.USER_ID)
                """, Long.class);
        ChatRoomRow room = new ChatRoomRow();
        room.setUserId(userId);
        room.setCreatedAt(FUTURE);
        mapper.insertRoom(room);
        roomId = room.getRoomId();
    }

    private long add(String senderType, String content) {
        ChatMessageRow row = new ChatMessageRow();
        row.setRoomId(roomId);
        row.setSenderUserId(userId);
        row.setSenderTypeCode(senderType);
        row.setContent(content);
        row.setCreatedAt(FUTURE);
        mapper.insertMessage(row);
        return row.getMessageId();
    }

    @Test
    @DisplayName("방을 회원 번호와 방 번호로 찾고, 회원당 하나만 만들 수 있다")
    void room() {
        ChatRoomRow byUser = mapper.selectRoomByUserId(userId);
        assertEquals(roomId, byUser.getRoomId());
        assertEquals("ACTIVE", byUser.getOwnerStatusCode());
        assertEquals(userId, mapper.selectRoom(roomId).getUserId());
        assertNull(mapper.selectRoom(-1L));

        ChatRoomRow again = new ChatRoomRow();
        again.setUserId(userId);
        again.setCreatedAt(FUTURE);
        assertThrows(DuplicateKeyException.class, () -> mapper.insertRoom(again));
    }

    @Test
    @DisplayName("500자 한글 메시지를 저장하고 번호순으로 앞뒤를 나눠 읽는다")
    void messages() {
        String longText = "가".repeat(500);
        long first = add("USER", longText);
        long second = add("ADMIN", "둘째");
        long third = add("USER", "셋째");
        assertTrue(first < second && second < third);

        List<ChatMessageRow> after = mapper.selectMessagesAfter(roomId, first, 10);
        assertEquals(List.of(second, third), after.stream().map(ChatMessageRow::getMessageId).toList());
        assertEquals("ADMIN", after.get(0).getSenderTypeCode());
        assertNotNull(after.get(0).getCreatedAt());

        List<ChatMessageRow> latest = mapper.selectMessagesBefore(roomId, null, 2);
        assertEquals(List.of(third, second), latest.stream().map(ChatMessageRow::getMessageId).toList());
        List<ChatMessageRow> older = mapper.selectMessagesBefore(roomId, second, 10);
        assertEquals(List.of(first), older.stream().map(ChatMessageRow::getMessageId).toList());
        assertEquals(longText, older.get(0).getContent());
    }

    @Test
    @DisplayName("읽은 위치는 방의 번호까지만 앞으로 옮기고, 안 읽은 수는 상대 메시지만 센다")
    void readAndUnread() {
        int adminBefore = mapper.countAdminUnread();
        long first = add("USER", "문의");
        long second = add("ADMIN", "답변 1");
        long third = add("ADMIN", "답변 2");
        assertEquals(2, mapper.countUserUnread(userId));
        assertEquals(adminBefore + 1, mapper.countAdminUnread());

        assertEquals(1, mapper.updateUserRead(roomId, second));
        assertEquals(1, mapper.countUserUnread(userId));
        assertEquals(0, mapper.updateUserRead(roomId, first), "뒤로 가지 않는다");
        assertEquals(1, mapper.updateUserRead(roomId, third + 1000), "방의 마지막 번호까지만");
        assertEquals(third, jdbc.queryForObject(
                "SELECT USER_LAST_READ_MESSAGE_ID FROM CHAT_ROOM WHERE ROOM_ID = ?", Long.class, roomId));
        assertEquals(0, mapper.countUserUnread(userId));

        assertEquals(1, mapper.updateAdminRead(roomId, third));
        assertEquals(adminBefore, mapper.countAdminUnread());
    }

    @Test
    @DisplayName("보내기 제한은 기준 시각 뒤에 회원이 보낸 글만 센다")
    void countUserMessagesSince() {
        add("USER", "첫 글");
        add("USER", "둘째 글");
        add("ADMIN", "답변");

        assertEquals(2, mapper.countUserMessagesSince(roomId, FUTURE.minusMinutes(1)));
        assertEquals(0, mapper.countUserMessagesSince(roomId, FUTURE), "기준 시각과 같은 글은 세지 않는다");
    }

    @Test
    @DisplayName("문의 목록은 마지막 메시지가 최근인 방부터 닉네임·마지막 글·안 읽은 수를 준다")
    void rooms() {
        int before = mapper.countRooms(null);
        add("USER", "첫 글");
        add("USER", "마지막 글");
        mapper.touchRoom(roomId, FUTURE.plusDays(1));

        ChatRoomSummaryRow top = mapper.selectRooms(0, 1, null).get(0);

        assertEquals(roomId, top.getRoomId());
        assertEquals("마지막 글", top.getLastMessage());
        assertEquals(2, top.getUnreadCount());
        assertEquals(FUTURE.plusDays(1), top.getLastMessageAt());
        assertNotNull(top.getNickname());
        assertEquals("ACTIVE", top.getOwnerStatusCode());
        assertEquals(before, mapper.countRooms(null), "방은 setUp에서 만든 것까지 센다");
    }

    @Test
    @DisplayName("닉네임 일부로 대소문자 구분 없이 찾고, 특수문자는 글자 그대로 본다")
    void searchByNickname() {
        add("USER", "문의");
        mapper.touchRoom(roomId, FUTURE.plusDays(1));
        // 다른 회원과 겹치지 않는 닉네임으로 바꾼다(롤백된다)
        jdbc.update("UPDATE APP_USER SET NICKNAME = 'Zq9_검색' WHERE USER_ID = ?", userId);

        assertEquals(roomId, mapper.selectRooms(0, 20, "%zQ9\\_%").get(0).getRoomId());
        assertEquals(1, mapper.countRooms("%zQ9\\_%"));
        assertEquals(0, mapper.countRooms("%Zq9\\%%"), "%는 와일드카드가 아니다");
        assertTrue(mapper.selectRooms(0, 20, "%없는닉네임zz%").isEmpty());
    }
}
