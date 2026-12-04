package com.baeksuescape.notification.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.baeksuescape.notification.dto.NotificationRow;

/** FP-300·D-23 알림 조건 목록 SQL을 Oracle에서 확인하며 시험 자료는 트랜잭션 롤백으로 되돌린다(-Ddb.it=true 전용). */
@SpringBootTest
@Transactional
@EnabledIfSystemProperty(named = "db.it", matches = "true")
class NotificationMapperIT {
    @Autowired
    private NotificationMapper mapper;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SqlSession sqlSession;

    private long userId;

    // D-23 FP-300 Oracle 시험에 사용할 기존 회원 ID를 골라 테스트 데이터를 그 회원에 묶는다.
    @BeforeEach
    void setUp() {
        userId = jdbc.queryForObject("SELECT MIN(USER_ID) FROM APP_USER", Long.class);
    }

    // D-23 FP-300 읽음·종류·커서 조건 조합과 알림 번호 내림차순, size+1 조회를 실제 SQL로 확인한다.
    @Test
    @DisplayName("알림 필터와 커서를 함께 적용해 번호 내림차순으로 조회한다")
    void selectFiltered_combinedFiltersOrderAndLimit() {
        insert("COMMENT_NEW", false, "oldest");
        insert("WELCOME", false, "other-type");
        insert("COMMENT_NEW", true, "already-read");
        long comment1 = insert("COMMENT_NEW", false, "comment-1");
        long comment2 = insert("COMMENT_NEW", false, "comment-2");
        long comment3 = insert("COMMENT_NEW", false, "comment-3");
        long newestComment = insert("COMMENT_NEW", false, "comment-newest");
        sqlSession.clearCache();

        List<NotificationRow> rows = mapper.selectFiltered(userId, true, "COMMENT_NEW", newestComment, 2);

        assertEquals(List.of(comment3, comment2), rows.stream().map(NotificationRow::getNotificationId).toList());
        assertEquals(comment1, jdbc.queryForObject(
                "SELECT NOTIFICATION_ID FROM USER_NOTIFICATION WHERE USER_ID = ? AND TITLE = ?",
                Long.class, userId, "fp284-it-comment-1"));
    }

    // D-23 FP-300 안 읽은 목록과 같은 문장에서 센 전체 안 읽은 개수(unreadTotal)가 실제 개수와 같은지 확인한다.
    @Test
    @DisplayName("안 읽은 목록과 같은 시점의 전체 안 읽은 개수를 함께 조회한다")
    void selectUnreadWithTotal_countMatchesUnread() {
        insert("COMMENT_NEW", false, "u1");
        insert("COMMENT_NEW", true, "r1");
        long newest = insert("WELCOME", false, "u2");
        sqlSession.clearCache();
        long expected = jdbc.queryForObject(
                "SELECT COUNT(*) FROM USER_NOTIFICATION WHERE USER_ID = ? AND READ_AT IS NULL", Long.class, userId);

        List<NotificationRow> rows = mapper.selectUnreadWithTotal(userId, 1);

        assertEquals(1, rows.size());
        assertEquals(newest, rows.get(0).getNotificationId());
        assertEquals(expected, rows.get(0).getUnreadTotal());
    }

    // FP-301·D-23 묶기 삭제는 안 읽은 알림 한 건만 지우고, 조회 뒤 먼저 읽힌 알림은 건드리지 않는다.
    @Test
    @DisplayName("묶기 삭제는 안 읽은 알림만 지운다")
    void deleteOwned_읽은_알림은_지우지_않는다() {
        long read = insertLinked("COMMENT_NEW", true, "del-read", "/lounge?post=it-9");
        long unread = insertLinked("COMMENT_NEW", false, "del-unread", "/lounge?post=it-9");
        sqlSession.clearCache();

        assertEquals(0, mapper.deleteOwned(userId, read));
        assertEquals(1, mapper.deleteOwned(userId, unread));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM USER_NOTIFICATION WHERE NOTIFICATION_ID = ?", Long.class, read));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM USER_NOTIFICATION WHERE NOTIFICATION_ID = ?", Long.class, unread));
    }

    // FP-301·D-23 수신자 회원 행 잠금 쿼리가 같은 회원 번호를 돌려주고, 없는 회원이면 null을 돌려준다.
    @Test
    @DisplayName("수신자 회원 행 잠금은 같은 회원 번호를 돌려준다")
    void lockRecipient_회원_번호를_돌려준다() {
        assertEquals(userId, mapper.lockRecipient(userId));
        assertEquals(null, mapper.lockRecipient(-1L));
    }

    // FP-301·D-23 같은 글 링크의 안 읽은 댓글 알림만 묶기 대상으로 찾고, 읽은 알림이나 다른 글은 제외한다.
    @Test
    @DisplayName("같은 글 링크의 안 읽은 댓글 알림 한 건만 묶기 대상으로 찾는다")
    void selectUnreadByLink_같은_글의_안_읽은_댓글만_찾는다() {
        insertLinked("COMMENT_NEW", true, "link-read", "/lounge?post=it-7");
        long unread = insertLinked("COMMENT_NEW", false, "link-unread", "/lounge?post=it-7");
        insertLinked("COMMENT_NEW", false, "link-other", "/lounge?post=it-8");
        sqlSession.clearCache();

        NotificationRow found = mapper.selectUnreadByLink(userId, "COMMENT_NEW", "/lounge?post=it-7");
        assertEquals(unread, found.getNotificationId());
        assertEquals(null, mapper.selectUnreadByLink(userId, "COMMENT_NEW", "/lounge?post=it-9"));
    }

    // FP-301·D-23 종류별 상한 초과분은 읽은 알림부터 지우고, 방금 넣은 안 읽은 알림은 남긴다.
    @Test
    @DisplayName("종류별 상한을 넘은 만큼 읽은 알림부터 지운다")
    void deleteExcessByType_읽은_알림부터_지운다() {
        insert("COMMENT_NEW", true, "excess-read-1");
        insert("COMMENT_NEW", true, "excess-read-2");
        long newestUnread = insert("COMMENT_NEW", false, "excess-unread");
        sqlSession.clearCache();
        long before = mapper.countByType(userId, "COMMENT_NEW");

        mapper.deleteExcessByType(userId, "COMMENT_NEW", 2);

        assertEquals(before - 2, mapper.countByType(userId, "COMMENT_NEW"));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM USER_NOTIFICATION WHERE NOTIFICATION_ID = ?", Long.class, newestUnread));
    }

    // FP-301·D-23 같은 글 링크를 가진 알림 한 건을 넣고 생성된 알림 번호를 돌려준다.
    private long insertLinked(String typeCode, boolean read, String suffix, String linkUrl) {
        String title = "fp284-it-" + suffix;
        jdbc.update("INSERT INTO USER_NOTIFICATION (USER_ID, NOTIFICATION_TYPE_CODE, TITLE, CONTENT, LINK_URL, READ_AT, CREATED_AT) "
                + "VALUES (?, ?, ?, 'test', ?, CASE WHEN ? = 1 THEN SYSTIMESTAMP ELSE NULL END, SYSTIMESTAMP)",
                userId, typeCode, title, linkUrl, read ? 1 : 0);
        return jdbc.queryForObject("SELECT NOTIFICATION_ID FROM USER_NOTIFICATION WHERE USER_ID = ? AND TITLE = ?",
                Long.class, userId, title);
    }

    // D-23 FP-300 롤백 대상 알림 한 건을 넣고 생성된 알림 번호를 돌려준다.
    private long insert(String typeCode, boolean read, String suffix) {
        String title = "fp284-it-" + suffix;
        jdbc.update("INSERT INTO USER_NOTIFICATION (USER_ID, NOTIFICATION_TYPE_CODE, TITLE, CONTENT, READ_AT, CREATED_AT) "
                + "VALUES (?, ?, ?, 'test', CASE WHEN ? = 1 THEN SYSTIMESTAMP ELSE NULL END, SYSTIMESTAMP)",
                userId, typeCode, title, read ? 1 : 0);
        return jdbc.queryForObject("SELECT NOTIFICATION_ID FROM USER_NOTIFICATION WHERE USER_ID = ? AND TITLE = ?",
                Long.class, userId, title);
    }
}
