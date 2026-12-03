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

import com.baeksuescape.community.dto.PendingReport;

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


    // N-34-3 신고자 번호가 없어도 처리 대상에는 들어가고, 한 건씩 닫을 때 미처리인 행만 바뀐다.
    @Test
    void selectPendingReports_신고자가_없어도_포함하고_닫기는_미처리만_된다() {
        jdbc.update("INSERT INTO CONTENT_REPORT (TARGET_TYPE_CODE, POST_ID, REASON_CODE) VALUES ('POST', ?, 'SPAM')", postId);
        insertOpen(userIds.get(0), "IN_REVIEW");
        insertHandled(userIds.get(1));
        sqlSession.clearCache();

        List<PendingReport> pending = mapper.selectPendingReports("POST", postId);
        assertThat(pending).extracting(PendingReport::reporterUserId).contains(userIds.get(0)).containsNull();

        LocalDateTime now = LocalDateTime.now();
        long first = pending.get(0).reportId();
        assertThat(mapper.closeOpenReport(first, "REJECTED", "REJECT", userIds.get(0), null, now)).isEqualTo(1);
        assertThat(mapper.closeOpenReport(first, "DONE", "DELETE", userIds.get(0), null, now)).isZero();
        assertThat(mapper.selectPendingReports("POST", postId)).extracting(PendingReport::reportId).doesNotContain(first);
    }

    // D-23 FP-301 처리 완료된 신고는 처리 대상 목록에서 빠지고, 같은 대상의 미처리 신고만 남는다.
    @Test
    void selectPendingReports_처리_완료_신고는_제외한다() {
        insertHandled(userIds.get(1));
        insertOpen(userIds.get(2), "RECEIVED");
        sqlSession.clearCache();

        List<PendingReport> pending = mapper.selectPendingReports("POST", postId);
        assertThat(pending).extracting(PendingReport::reporterUserId).contains(userIds.get(2)).doesNotContain(userIds.get(1));
    }

    // N-33-2·N-38-3 자동 숨김 알림 수신자에서는 처리 완료된 옛 신고자를 제외한다.
    @Test
    void selectReporterUserIdsByTarget_처리_완료된_신고자는_제외한다() {
        insertHandled(userIds.get(1));
        insertOpen(userIds.get(0), "RECEIVED");
        sqlSession.clearCache();

        assertThat(mapper.selectReporterUserIdsByTarget("POST", postId))
                .containsExactly(userIds.get(0))
                .doesNotContain(userIds.get(1));
    }

    // D-23 FP-301 한 건씩 닫기는 그 신고만 바꾸고, 다른 대상의 미처리 신고는 그대로 둔다.
    @Test
    void closeOpenReport_닫은_신고만_바뀌고_다른_대상은_그대로다() {
        insertOpen(userIds.get(0), "RECEIVED");
        insertOpen(userIds.get(1), "IN_REVIEW");
        insertHandled(userIds.get(2));
        long otherPostId = insertOpenOnOtherPost(userIds.get(0));
        sqlSession.clearCache();
        int otherOpenBefore = mapper.countOpenByTarget("POST", otherPostId);

        LocalDateTime now = LocalDateTime.now();
        List<PendingReport> pending = mapper.selectPendingReports("POST", postId);
        assertThat(pending).hasSize(2);
        for (PendingReport row : pending) {
            assertThat(mapper.closeOpenReport(row.reportId(), "REJECTED", "REJECT", userIds.get(0), null, now)).isEqualTo(1);
        }
        assertThat(mapper.selectPendingReports("POST", postId)).isEmpty();
        assertThat(mapper.closeOpenReport(pending.get(0).reportId(), "REJECTED", "REJECT", userIds.get(0), null, now)).isZero();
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
