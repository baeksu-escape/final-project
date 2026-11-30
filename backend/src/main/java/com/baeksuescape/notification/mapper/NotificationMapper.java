package com.baeksuescape.notification.mapper;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.baeksuescape.notification.dto.NotificationRow;

/** FP-284·D-23 회원 알림의 최신 목록, 읽음 상태, 생성 기록을 다룬다. */
@Mapper
public interface NotificationMapper {
    // FP-300·D-23 조건별 최신 목록을 조회하며 limit에는 hasMore 확인을 위한 추가 한 건이 포함된다.
    List<NotificationRow> selectFiltered(@Param("userId") long userId, @Param("unreadOnly") boolean unreadOnly,
            @Param("typeCode") String typeCode, @Param("before") Long before, @Param("limit") int limit);
    // FP-300·D-23 안 읽은 목록(최신순)과 같은 시점의 전체 안 읽은 개수(unreadTotal)를 함께 조회한다.
    List<NotificationRow> selectUnreadWithTotal(@Param("userId") long userId, @Param("limit") int limit);
    // FP-284·D-23 본인 안 읽은 알림 개수를 센다(헤더 개수 표시용).
    long countUnread(@Param("userId") long userId);
    // FP-284·D-23 본인 알림 한 건을 조회한다. 다른 회원 알림이거나 없으면 null이다.
    NotificationRow selectOwned(@Param("userId") long userId, @Param("notificationId") long notificationId);
    // FP-284·D-23 본인 알림 한 건을 현재 시각으로 읽음 처리한다. 이미 읽었거나 본인 알림이 아니면 0을 돌려준다.
    int markRead(@Param("userId") long userId, @Param("notificationId") long notificationId,
            @Param("now") LocalDateTime now);
    // FP-284·D-23 본인 안 읽은 알림을 모두 읽음 처리하고 바뀐 건수를 돌려준다.
    int markAllRead(@Param("userId") long userId, @Param("now") LocalDateTime now);
    // FP-284·D-23 새 알림 한 건을 저장하고, 생성된 알림 번호를 행 객체에 채운다.
    int insert(NotificationRow row);
    // FP-301·D-23 같은 글 링크의 안 읽은 댓글 알림 한 건을 찾는다. 없으면 null이다.
    NotificationRow selectUnreadByLink(@Param("userId") long userId, @Param("typeCode") String typeCode,
            @Param("linkUrl") String linkUrl);
    // FP-301·D-23 회원의 한 종류 알림 개수를 센다.
    long countByType(@Param("userId") long userId, @Param("typeCode") String typeCode);
    // FP-301·D-23 본인 알림 한 건을 지운다.
    int deleteOwned(@Param("userId") long userId, @Param("notificationId") long notificationId);
    // FP-301·D-23 한 종류가 상한을 넘은 만큼 읽은 알림 우선, 오래된 순으로 지운다.
    int deleteExcessByType(@Param("userId") long userId, @Param("typeCode") String typeCode, @Param("excess") long excess);
    // FP-301·D-23 수신자 회원 행을 잠가 같은 회원의 알림 생성을 직렬화한다. 행이 없으면 null이다.
    Long lockRecipient(@Param("userId") long userId);
}
