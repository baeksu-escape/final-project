package com.baeksuescape.community.dto;

/** FP-301·N-34-3 처리할 미처리 신고 한 건의 번호와 알림을 받을 신고자 번호(없으면 null). */
public record PendingReport(Long reportId, Long reporterUserId) {
}
