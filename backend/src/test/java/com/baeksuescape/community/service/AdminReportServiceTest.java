package com.baeksuescape.community.service;

import static com.baeksuescape.community.service.BoardServiceTest.CLOCK;
import static com.baeksuescape.community.service.BoardServiceTest.NOW;
import static com.baeksuescape.community.service.BoardServiceTest.OTHER;
import static com.baeksuescape.community.service.BoardServiceTest.post;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import com.baeksuescape.admin.service.AppSettingService;
import com.baeksuescape.community.dto.CommentRow;
import com.baeksuescape.community.dto.PendingReport;
import com.baeksuescape.community.dto.ReportDtos;
import com.baeksuescape.community.dto.ReportRow;
import com.baeksuescape.community.mapper.BoardMapper;
import com.baeksuescape.community.mapper.ReportMapper;
import com.baeksuescape.global.exception.ApiException;
import com.baeksuescape.notification.service.NotificationService;

// FP-193 N-34 관리자 신고 처리 — 대상별로 묶은 목록(N-34-1), 신고자 가림(N-34-2), 숨김 유지·삭제·반려(N-34-3).
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AdminReportServiceTest {

    static final long ADMIN = 1L;

    @Mock
    private BoardMapper boardMapper;
    @Mock
    private ReportMapper reportMapper;
    @Mock
    private AppSettingService settings;
    @Mock
    private NotificationService notificationService;

    private AdminReportService service;

    @BeforeEach
    void setUp() {
        service = new AdminReportService(reportMapper, new ContentStatusService(boardMapper, event -> { }), settings, CLOCK, notificationService);
        given(settings.intValue("REPORT_AUTO_HIDE_COUNT", 5)).willReturn(5);
        given(reportMapper.countOpenByTarget(anyString(), anyLong())).willReturn(1);
        given(reportMapper.selectPendingReports(anyString(), anyLong())).willReturn(pendingOf((Long) null));
        given(reportMapper.closeOpenReport(anyLong(), anyString(), anyString(), anyLong(), any(), eq(NOW))).willReturn(1);
    }

    // 미처리 신고 묶음을 만든다. 신고 번호는 1부터 붙이고, null이면 신고자 번호가 없는 행이다.
    private static List<PendingReport> pendingOf(Long... reporterUserIds) {
        List<PendingReport> rows = new ArrayList<>();
        for (int i = 0; i < reporterUserIds.length; i++) {
            rows.add(new PendingReport(i + 1L, reporterUserIds[i]));
        }
        return rows;
    }

    private static ReportRow report(long reportId, String type, long targetId, String reason, String status, String targetStatus,
            LocalDateTime reportedAt) {
        ReportRow row = new ReportRow();
        row.setReportId(reportId);
        row.setTargetTypeCode(type);
        if ("POST".equals(type)) row.setPostId(targetId);
        else row.setCommentId(targetId);
        row.setReasonCode(reason);
        row.setStatusCode(status);
        row.setTargetStatusCode(targetStatus);
        row.setReportedAt(reportedAt);
        row.setReporterNickname("신고자닉");
        row.setReporterWithdrawn("N");
        return row;
    }

    // D-23 댓글 행 하나를 만든다(글 번호·작성자·상태만 채운다).
    private static CommentRow comment(long commentId, long postId, long userId, String status) {
        CommentRow comment = new CommentRow();
        comment.setCommentId(commentId);
        comment.setPostId(postId);
        comment.setUserId(userId);
        comment.setStatusCode(status);
        return comment;
    }

    private void assertError(Runnable call, int status, String code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.getStatus().value()).isEqualTo(status);
            assertThat(e.getCode()).isEqualTo(code);
        });
    }

    @Test
    void 같은_대상의_신고를_묶고_숨김_대상을_먼저_보여_준다() {
        given(reportMapper.selectReports(null, null, LocalDateTime.of(2026, 11, 1, 0, 0), LocalDateTime.of(2026, 11, 16, 0, 0)))
                .willReturn(List.of(
                        report(12, "POST", 1, "SPAM", "RECEIVED", "VISIBLE", NOW),
                        report(11, "POST", 1, "ABUSE", "RECEIVED", "VISIBLE", NOW.minusHours(1)),
                        report(5, "COMMENT", 9, "ABUSE", "RECEIVED", "HIDDEN_BY_REPORT", NOW.minusDays(1))));
        given(reportMapper.countOpenTargets()).willReturn(2);

        ReportDtos.ReportList list = service.list(" ", "", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 15));

        assertThat(list.pendingCount()).isEqualTo(2);
        assertThat(list.autoHideCount()).isEqualTo(5);
        assertThat(list.items()).extracting(ReportDtos.ReportGroup::targetType).containsExactly("COMMENT", "POST");
        ReportDtos.ReportGroup postGroup = list.items().get(1);
        assertThat(postGroup.reportId()).isEqualTo(12L);
        assertThat(postGroup.targetId()).isEqualTo(1L);
        assertThat(postGroup.reportCount()).isEqualTo(2);
        assertThat(postGroup.reasonCounts()).containsExactly(entry("ABUSE", 1), entry("SPAM", 1), entry("PRIVACY_EXPOSURE", 0),
                entry("FALSE_INFO", 0), entry("OTHER", 0));
        assertThat(postGroup.statusCode()).isEqualTo("RECEIVED");
    }

    @Test
    void 상세는_원문과_작성자를_보여_주고_신고자는_가린다() {
        given(reportMapper.selectReport(12L)).willReturn(report(12, "POST", 1, "SPAM", "RECEIVED", "VISIBLE", NOW));
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "VISIBLE"));
        ReportRow withdrawn = report(11, "POST", 1, "ABUSE", "RECEIVED", "VISIBLE", NOW.minusHours(1));
        withdrawn.setReporterWithdrawn("Y");
        given(reportMapper.selectReportsByTarget("POST", 1L))
                .willReturn(List.of(report(12, "POST", 1, "SPAM", "RECEIVED", "VISIBLE", NOW), withdrawn));

        ReportDtos.ReportDetail detail = service.detail(12L);

        assertThat(detail.title()).isEqualTo("제목1");
        assertThat(detail.content()).isEqualTo("내용1");
        assertThat(detail.authorNickname()).isEqualTo("닉네임");
        assertThat(detail.reportCount()).isEqualTo(2);
        assertThat(detail.reports()).extracting(ReportDtos.ReportLine::reporter).containsExactly("신**닉", "탈퇴한 회원");
    }

    @Test
    void 반려하면_숨김을_풀고_미처리_신고를_모두_반려로_닫는다() {
        given(reportMapper.selectReport(12L)).willReturn(report(12, "POST", 1, "SPAM", "RECEIVED", "HIDDEN_BY_REPORT", NOW));
        given(reportMapper.selectPendingReports("POST", 1L)).willReturn(pendingOf(9L, 10L));
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "HIDDEN_BY_REPORT"));
        given(boardMapper.updatePostStatus(1L, "HIDDEN_BY_REPORT", "VISIBLE", NOW)).willReturn(1);

        ReportDtos.ReportProcessed result = service.process(ADMIN, 12L, new ReportDtos.ReportProcess("REJECT", " 문제없음 "));

        assertThat(result.targetStatus()).isEqualTo("VISIBLE");
        assertThat(result.handledCount()).isEqualTo(2);
        verify(reportMapper, times(2)).closeOpenReport(anyLong(), eq("REJECTED"), eq("REJECT"), eq(ADMIN), eq("문제없음"), eq(NOW));
        verify(boardMapper).insertPostLog(1L, "RESTORE", "ADMIN", ADMIN, "HIDDEN_BY_REPORT", "VISIBLE", 12L, NOW);
        verify(notificationService).notifyQuietly(9L, "REPORT_RESULT", "신고 처리 결과가 있어요",
                "신고하신 글은 운영 정책 위반이 아니라고 판단했어요.", "/lounge?post=1");
        verify(notificationService).notifyQuietly(10L, "REPORT_RESULT", "신고 처리 결과가 있어요",
                "신고하신 글은 운영 정책 위반이 아니라고 판단했어요.", "/lounge?post=1");
        verify(notificationService, never()).notifyQuietly(eq(OTHER), eq("REPORT_RESULT"), anyString(), anyString(), anyString());
    }

    // D-23 FP-301 반려는 작성자 알림이 없으므로, 자기 글을 신고한 작성자도 신고자 결과 알림 1건을 받는다.
    @Test
    void 반려할_때_작성자가_신고자이면_신고자_결과_알림만_받는다() {
        given(reportMapper.selectReport(12L)).willReturn(report(12, "POST", 1, "SPAM", "RECEIVED", "HIDDEN_BY_REPORT", NOW));
        given(reportMapper.selectPendingReports("POST", 1L)).willReturn(pendingOf(OTHER));
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "HIDDEN_BY_REPORT"));
        given(boardMapper.updatePostStatus(1L, "HIDDEN_BY_REPORT", "VISIBLE", NOW)).willReturn(1);

        service.process(ADMIN, 12L, new ReportDtos.ReportProcess("REJECT", null));

        verify(notificationService).notifyQuietly(OTHER, "REPORT_RESULT", "신고 처리 결과가 있어요",
                "신고하신 글은 운영 정책 위반이 아니라고 판단했어요.", "/lounge?post=1");
        verify(notificationService, never()).notifyQuietly(eq(OTHER), eq("REPORT_RESULT"), eq("내 글이 운영 정책에 따라 숨겨졌어요"), anyString(), anyString());
    }

    // D-23 FP-301 신고자가 작성자이기도 하면 처리 결과·작성자 알림을 합쳐 한 건만 보낸다.
    @Test
    void 삭제하면_글을_지우고_처리_완료로_닫는다() {
        given(reportMapper.selectReport(12L)).willReturn(report(12, "POST", 1, "SPAM", "RECEIVED", "HIDDEN_BY_REPORT", NOW));
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "HIDDEN_BY_REPORT"));
        given(reportMapper.selectPendingReports("POST", 1L)).willReturn(pendingOf(9L, OTHER));
        given(boardMapper.updatePostStatus(1L, "HIDDEN_BY_REPORT", "DELETED", NOW)).willReturn(1);

        ReportDtos.ReportProcessed result = service.process(ADMIN, 12L, new ReportDtos.ReportProcess("DELETE", null));

        assertThat(result.targetStatus()).isEqualTo("DELETED");
        assertThat(result.handledCount()).isEqualTo(2);
        verify(boardMapper).insertPostLog(1L, "DELETE", "ADMIN", ADMIN, "HIDDEN_BY_REPORT", "DELETED", 12L, NOW);
        verify(notificationService).notifyQuietly(9L, "REPORT_RESULT", "신고 처리 결과가 있어요",
                "신고하신 글이 운영 정책에 따라 삭제 처리됐어요.", "/lounge");
        verify(notificationService).notifyQuietly(OTHER, "REPORT_RESULT", "내 글이 운영 정책에 따라 삭제됐어요",
                "운영 정책에 따라 글이 삭제 처리됐어요.", "/lounge");
        verify(notificationService, never()).notifyQuietly(eq(OTHER), eq("REPORT_RESULT"), eq("신고 처리 결과가 있어요"),
                anyString(), anyString());
        verify(reportMapper, times(2)).closeOpenReport(anyLong(), eq("DONE"), eq("DELETE"), eq(ADMIN), eq(null), eq(NOW));
    }

    // FP-224: 숨김 유지가 빠져서, 아직 보이는 댓글을 관리자가 내리려면 삭제한다. 댓글은 기록 표가 없어 상태만 바뀐다.
    @Test
    void 아직_보이는_댓글도_삭제하면_지우고_처리_완료로_닫는다() {
        given(reportMapper.selectReport(5L)).willReturn(report(5, "COMMENT", 9, "ABUSE", "RECEIVED", "VISIBLE", NOW));
        given(boardMapper.selectComment(9L)).willReturn(comment(9L, 1L, OTHER, "VISIBLE"));
        given(reportMapper.selectPendingReports("COMMENT", 9L)).willReturn(pendingOf(9L));
        given(boardMapper.updateCommentStatus(9L, "VISIBLE", "DELETED", NOW)).willReturn(1);

        ReportDtos.ReportProcessed result = service.process(ADMIN, 5L, new ReportDtos.ReportProcess("DELETE", null));

        assertThat(result.targetStatus()).isEqualTo("DELETED");
        verify(reportMapper).closeOpenReport(anyLong(), eq("DONE"), eq("DELETE"), eq(ADMIN), eq(null), eq(NOW));
    }

    @Test
    void 이미_처리된_신고는_다시_처리할_수_없다() {
        given(reportMapper.selectReport(12L)).willReturn(report(12, "POST", 1, "SPAM", "DONE", "HIDDEN_BY_REPORT", NOW));
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "HIDDEN_BY_REPORT"));
        given(reportMapper.countOpenByTarget("POST", 1L)).willReturn(0);

        assertError(() -> service.process(ADMIN, 12L, new ReportDtos.ReportProcess("REJECT", null)), 409, "ALREADY_HANDLED");
        verify(boardMapper, never()).updatePostStatus(anyLong(), anyString(), anyString(), any());
        verify(reportMapper, never()).closeOpenReport(anyLong(), anyString(), anyString(), anyLong(), any(), any());
    }

    // N-34-3 두 관리자가 같은 대상을 동시에 반려해도 일괄 닫기는 한 요청에서만 건수를 세고, 결과 알림은 그 요청만 보낸다.
    @Test
    void 같은_신고_묶음을_동시에_처리해도_결과_알림은_한_번만_보낸다() throws Exception {
        given(reportMapper.selectReport(12L)).willReturn(report(12, "POST", 1, "SPAM", "RECEIVED", "VISIBLE", NOW));
        given(reportMapper.selectReport(13L)).willReturn(report(13, "POST", 1, "ABUSE", "RECEIVED", "VISIBLE", NOW));
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "VISIBLE"));
        CyclicBarrier bothRead = new CyclicBarrier(2);
        given(reportMapper.selectPendingReports("POST", 1L)).willAnswer(invocation -> {
            bothRead.await(5, TimeUnit.SECONDS);
            return pendingOf(9L, 10L);
        });
        // 신고 한 건은 먼저 닫은 요청만 닫을 수 있다(DB의 미처리 조건과 같은 효과).
        Set<Long> closedIds = ConcurrentHashMap.newKeySet();
        given(reportMapper.closeOpenReport(anyLong(), anyString(), anyString(), anyLong(), any(), eq(NOW)))
                .willAnswer(invocation -> {
                    Long reportId = invocation.getArgument(0);
                    return closedIds.add(reportId) ? 1 : 0;
                });

        ExecutorService admins = Executors.newFixedThreadPool(2);
        try {
            var first = admins.submit(() -> rejectReport(ADMIN, 12L));
            var second = admins.submit(() -> rejectReport(ADMIN + 1, 13L));
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("2", "ALREADY_HANDLED");
        } finally {
            admins.shutdownNow();
        }
        verify(notificationService).notifyQuietly(eq(9L), eq("REPORT_RESULT"), anyString(), anyString(), anyString());
        verify(notificationService).notifyQuietly(eq(10L), eq("REPORT_RESULT"), anyString(), anyString(), anyString());
    }

    // N-34-3 조회 뒤 다른 요청이 먼저 닫아 한 건이라도 0이면 처리 전체가 실패하고, 상태 변경과 결과 알림이 남지 않는다.
    @Test
    void 경합에서_진_요청은_409로_실패하고_알림을_보내지_않는다() {
        given(reportMapper.selectReport(12L)).willReturn(report(12, "POST", 1, "SPAM", "RECEIVED", "VISIBLE", NOW));
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "VISIBLE"));
        given(reportMapper.selectPendingReports("POST", 1L)).willReturn(pendingOf(9L));
        given(reportMapper.closeOpenReport(anyLong(), anyString(), anyString(), anyLong(), any(), eq(NOW))).willReturn(0);

        assertError(() -> service.process(ADMIN, 12L, new ReportDtos.ReportProcess("REJECT", null)), 409, "ALREADY_HANDLED");
        verify(notificationService, never()).notifyQuietly(anyLong(), anyString(), anyString(), anyString(), anyString());
    }

    // N-34-3 신고자 번호가 비어 있는 신고는 수신자 조회에서 빠지고, 닫은 건수에는 그대로 포함된다.
    @Test
    void 신고자가_없는_신고도_닫고_수신자에서만_제외한다() {
        given(reportMapper.selectReport(12L)).willReturn(report(12, "POST", 1, "SPAM", "RECEIVED", "VISIBLE", NOW));
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "VISIBLE"));
        given(reportMapper.selectPendingReports("POST", 1L)).willReturn(pendingOf(9L, null));

        ReportDtos.ReportProcessed result = service.process(ADMIN, 12L, new ReportDtos.ReportProcess("REJECT", null));

        assertThat(result.handledCount()).isEqualTo(2);
        verify(reportMapper, times(2)).closeOpenReport(anyLong(), eq("REJECTED"), eq("REJECT"), eq(ADMIN), eq(null), eq(NOW));
        verify(notificationService).notifyQuietly(eq(9L), eq("REPORT_RESULT"), anyString(), anyString(), anyString());
        verifyNoMoreInteractions(notificationService);
    }

    // D-23 FP-301 부모 글이 숨겨진 댓글을 반려하면 결과 알림 링크는 열 수 없는 글 대신 라운지 목록이다.
    @Test
    void 부모_글이_숨겨졌거나_삭제된_댓글_신고_처리_결과_링크는_목록이다() {
        given(reportMapper.selectReport(5L)).willReturn(report(5, "COMMENT", 9, "ABUSE", "RECEIVED", "VISIBLE", NOW));
        given(boardMapper.selectComment(9L)).willReturn(comment(9L, 1L, OTHER, "VISIBLE"));
        given(reportMapper.selectPendingReports("COMMENT", 9L)).willReturn(pendingOf(9L));
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "HIDDEN_BY_REPORT"));

        service.process(ADMIN, 5L, new ReportDtos.ReportProcess("REJECT", null));

        verify(notificationService).notifyQuietly(9L, "REPORT_RESULT", "신고 처리 결과가 있어요",
                "신고하신 댓글은 운영 정책 위반이 아니라고 판단했어요.", "/lounge");
    }

    // D-23 FP-301 부모 글이 삭제된 댓글 신고도 열 수 없는 글 대신 라운지 목록으로 보낸다.
    @Test
    void 부모_글이_삭제된_댓글_신고_처리_결과_링크는_목록이다() {
        given(reportMapper.selectReport(5L)).willReturn(report(5, "COMMENT", 9, "ABUSE", "RECEIVED", "VISIBLE", NOW));
        given(boardMapper.selectComment(9L)).willReturn(comment(9L, 1L, OTHER, "VISIBLE"));
        given(reportMapper.selectPendingReports("COMMENT", 9L)).willReturn(pendingOf(9L));
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "DELETED"));

        service.process(ADMIN, 5L, new ReportDtos.ReportProcess("REJECT", null));

        verify(notificationService).notifyQuietly(9L, "REPORT_RESULT", "신고 처리 결과가 있어요",
                "신고하신 댓글은 운영 정책 위반이 아니라고 판단했어요.", "/lounge");
    }

    // D-23 FP-301 부모 글이 보이는 댓글 신고 처리 결과 링크는 그 글을 연다.
    @Test
    void 부모_글이_보이면_댓글_신고_처리_결과_링크는_글이다() {
        given(reportMapper.selectReport(5L)).willReturn(report(5, "COMMENT", 9, "ABUSE", "RECEIVED", "HIDDEN_BY_REPORT", NOW));
        given(boardMapper.selectComment(9L)).willReturn(comment(9L, 1L, OTHER, "HIDDEN_BY_REPORT"));
        given(reportMapper.selectPendingReports("COMMENT", 9L)).willReturn(pendingOf(9L));
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "VISIBLE"));
        given(boardMapper.updateCommentStatus(9L, "HIDDEN_BY_REPORT", "VISIBLE", NOW)).willReturn(1);

        service.process(ADMIN, 5L, new ReportDtos.ReportProcess("REJECT", null));

        verify(notificationService).notifyQuietly(9L, "REPORT_RESULT", "신고 처리 결과가 있어요",
                "신고하신 댓글은 운영 정책 위반이 아니라고 판단했어요.", "/lounge?post=1");
    }

    // D-23 FP-301 댓글이 삭제돼도 부모 글이 보이면 결과 알림은 그 글을 연다.
    @Test
    void 댓글이_삭제돼도_부모_글이_보이면_링크는_부모_글이다() {
        given(reportMapper.selectReport(5L)).willReturn(report(5, "COMMENT", 9, "ABUSE", "RECEIVED", "VISIBLE", NOW));
        given(boardMapper.selectComment(9L)).willReturn(comment(9L, 1L, OTHER, "VISIBLE"));
        given(reportMapper.selectPendingReports("COMMENT", 9L)).willReturn(pendingOf(9L));
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "VISIBLE"));
        given(boardMapper.updateCommentStatus(9L, "VISIBLE", "DELETED", NOW)).willReturn(1);

        service.process(ADMIN, 5L, new ReportDtos.ReportProcess("DELETE", null));

        verify(notificationService).notifyQuietly(eq(9L), eq("REPORT_RESULT"), eq("신고 처리 결과가 있어요"), anyString(), eq("/lounge?post=1"));
    }

    // D-23 FP-301 부모 글 조회 결과가 없으면 댓글 삭제 결과 링크는 라운지 목록이다.
    @Test
    void 부모_글이_없으면_댓글_삭제_결과_링크는_목록이다() {
        given(reportMapper.selectReport(5L)).willReturn(report(5, "COMMENT", 9, "ABUSE", "RECEIVED", "VISIBLE", NOW));
        given(boardMapper.selectComment(9L)).willReturn(comment(9L, 1L, OTHER, "VISIBLE"));
        given(reportMapper.selectPendingReports("COMMENT", 9L)).willReturn(pendingOf(9L));
        given(boardMapper.selectPost(1L)).willReturn(null);
        given(boardMapper.updateCommentStatus(9L, "VISIBLE", "DELETED", NOW)).willReturn(1);

        service.process(ADMIN, 5L, new ReportDtos.ReportProcess("DELETE", null));

        verify(notificationService).notifyQuietly(eq(9L), eq("REPORT_RESULT"), eq("신고 처리 결과가 있어요"), anyString(), eq("/lounge"));
    }

    // D-23 FP-301 댓글이 삭제되고 부모 글이 숨겨졌으면 결과 알림은 라운지 목록이다.
    @Test
    void 댓글_삭제_부모_글_숨김이면_링크는_목록이다() {
        given(reportMapper.selectReport(5L)).willReturn(report(5, "COMMENT", 9, "ABUSE", "RECEIVED", "VISIBLE", NOW));
        given(boardMapper.selectComment(9L)).willReturn(comment(9L, 1L, OTHER, "VISIBLE"));
        given(reportMapper.selectPendingReports("COMMENT", 9L)).willReturn(pendingOf(9L));
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "HIDDEN_BY_REPORT"));
        given(boardMapper.updateCommentStatus(9L, "VISIBLE", "DELETED", NOW)).willReturn(1);

        service.process(ADMIN, 5L, new ReportDtos.ReportProcess("DELETE", null));

        verify(notificationService).notifyQuietly(eq(9L), eq("REPORT_RESULT"), eq("신고 처리 결과가 있어요"), anyString(), eq("/lounge"));
    }

    // N-34-3 두 관리자 요청의 처리 건수와 기존 충돌 코드를 비교한다.
    private String rejectReport(long adminId, long reportId) {
        try {
            return String.valueOf(service.process(adminId, reportId, new ReportDtos.ReportProcess("REJECT", null)).handledCount());
        } catch (ApiException conflict) {
            return conflict.getCode();
        }
    }

    @Test
    void 없는_신고는_404() {
        assertError(() -> service.detail(404L), 404, "REPORT_NOT_FOUND");
    }
}
