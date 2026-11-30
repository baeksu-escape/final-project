package com.baeksuescape.community.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** N-34-3 신고자 조회와 신고 행 갱신을 Oracle에서 확인한다. -Ddb.it=true일 때만 실행하고 입력 행은 롤백한다. */
@SpringBootTest
@Transactional
@EnabledIfSystemProperty(named = "db.it", matches = "true")
class ReportMapperIT {
    @Autowired
    private ReportMapper mapper;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SqlSession sqlSession;

    private List<Long> userIds;
    private long postId;

    // D-23 FP-301 서로 다른 신고자 세 명과 중복 신고가 없는 기존 게시글을 테스트 대상으로 고른다.
    @BeforeEach
    void setUp() {
        userIds = jdbc.queryForList(
                "SELECT USER_ID FROM (SELECT USER_ID FROM APP_USER ORDER BY USER_ID) WHERE ROWNUM <= 3", Long.class);
        Assumptions.assumeTrue(userIds.size() >= 3, "신고자 테스트용 회원 세 명이 필요합니다.");
        Long availablePostId = jdbc.queryForObject("SELECT MIN(POST_ID) FROM BOARD_POST P WHERE NOT EXISTS "
                + "(SELECT 1 FROM CONTENT_REPORT R WHERE R.POST_ID = P.POST_ID AND R.REPORTER_USER_ID IN (?, ?, ?))",
                Long.class, userIds.get(0), userIds.get(1), userIds.get(2));
        Assumptions.assumeTrue(availablePostId != null, "테스트 회원이 신고하지 않은 게시글이 필요합니다.");
        postId = availablePostId;
    }


    // N-34-3 신고자 번호가 NULL인 행은 알림 수신자에서 빠지고, 일괄 닫기는 미처리 행만 닫아 닫은 건수를 돌려준다.
    @Test
    void closeOpenReports_신고자가_없는_행은_수신자에서_빼고_미처리만_닫는다() {
        int openBefore = mapper.countOpenByTarget("POST", postId);
        jdbc.update("INSERT INTO CONTENT_REPORT (TARGET_TYPE_CODE, POST_ID, REASON_CODE) VALUES ('POST', ?, 'SPAM')", postId);
        insertOpen(userIds.get(0), "IN_REVIEW");
        insertHandled(userIds.get(1));
        sqlSession.clearCache();

        assertThat(mapper.selectOpenReporterUserIds("POST", postId)).contains(userIds.get(0)).doesNotContainNull();
        LocalDateTime now = LocalDateTime.now();
        assertThat(mapper.closeOpenReports("POST", postId, "REJECTED", "REJECT", userIds.get(0), null, now))
                .isEqualTo(openBefore + 2);
        assertThat(mapper.closeOpenReports("POST", postId, "DONE", "DELETE", userIds.get(0), null, now)).isZero();
        assertThat(mapper.selectOpenReporterUserIds("POST", postId)).doesNotContain(userIds.get(0));
    }

    // D-23 FP-301 처리 완료된 신고의 신고자는 수신자 목록에서 빠지고, 같은 대상의 미처리 신고자만 남는다.
    @Test
    void selectOpenReporterUserIds_처리_완료_신고자는_제외한다() {
        insertHandled(userIds.get(1));
        insertOpen(userIds.get(2), "RECEIVED");
        sqlSession.clearCache();

        List<Long> reporters = mapper.selectOpenReporterUserIds("POST", postId);
        assertThat(reporters).contains(userIds.get(2)).doesNotContain(userIds.get(1));
    }

    // D-23 FP-301 일괄 닫기는 같은 대상의 미처리 신고만 닫고 닫은 건수를 돌려주며, 다시 닫으면 0건이다.
    @Test
    void closeOpenReports_닫은_건수는_미처리_건수와_같고_다른_대상은_그대로다() {
        insertOpen(userIds.get(0), "RECEIVED");
        insertOpen(userIds.get(1), "IN_REVIEW");
        insertHandled(userIds.get(2));
        long otherPostId = insertOpenOnOtherPost(userIds.get(0));
        sqlSession.clearCache();
        int open = mapper.countOpenByTarget("POST", postId);
        int otherOpenBefore = mapper.countOpenByTarget("POST", otherPostId);

        LocalDateTime now = LocalDateTime.now();
        assertThat(mapper.closeOpenReports("POST", postId, "REJECTED", "REJECT", userIds.get(0), null, now)).isEqualTo(open);
        assertThat(mapper.selectOpenReporterUserIds("POST", postId)).isEmpty();
        assertThat(mapper.closeOpenReports("POST", postId, "REJECTED", "REJECT", userIds.get(0), null, now)).isZero();
        assertThat(mapper.countOpenByTarget("POST", otherPostId)).isEqualTo(otherOpenBefore);
    }

    // D-23 FP-301 같은 신고자가 아직 신고하지 않은 다른 글에 미처리 신고 한 건을 저장하고 그 글 번호를 돌려준다.
    private long insertOpenOnOtherPost(long reporterUserId) {
        Long otherPostId = jdbc.queryForObject("SELECT MIN(B.POST_ID) FROM BOARD_POST B WHERE B.POST_ID <> ? "
                + "AND NOT EXISTS (SELECT 1 FROM CONTENT_REPORT R WHERE R.POST_ID = B.POST_ID AND R.REPORTER_USER_ID = ?)",
                Long.class, postId, reporterUserId);
        Assumptions.assumeTrue(otherPostId != null, "다른 게시글이 필요합니다.");
        jdbc.update("INSERT INTO CONTENT_REPORT (TARGET_TYPE_CODE, POST_ID, REPORTER_USER_ID, REASON_CODE, STATUS_CODE, REPORTED_AT) "
                + "VALUES ('POST', ?, ?, 'SPAM', 'RECEIVED', SYSTIMESTAMP)", otherPostId, reporterUserId);
        return otherPostId;
    }

    // D-23 FP-301 테스트 대상 글의 신고 한 건을 지정한 미처리 상태로 저장한다.
    private void insertOpen(long reporterUserId, String statusCode) {
        jdbc.update("INSERT INTO CONTENT_REPORT (TARGET_TYPE_CODE, POST_ID, REPORTER_USER_ID, REASON_CODE, STATUS_CODE, REPORTED_AT) "
                + "VALUES ('POST', ?, ?, 'SPAM', ?, SYSTIMESTAMP)", postId, reporterUserId, statusCode);
    }

    // D-23 FP-301 조회에서 제외할 처리 완료 신고를 저장한다.
    private void insertHandled(long reporterUserId) {
        jdbc.update("INSERT INTO CONTENT_REPORT (TARGET_TYPE_CODE, POST_ID, REPORTER_USER_ID, REASON_CODE, STATUS_CODE, "
                + "RESULT_CODE, REPORTED_AT, HANDLED_AT) VALUES ('POST', ?, ?, 'SPAM', 'DONE', 'DELETE', SYSTIMESTAMP, SYSTIMESTAMP)",
                postId, reporterUserId);
    }
}
