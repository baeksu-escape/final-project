package com.baeksuescape.community.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import com.baeksuescape.community.mapper.BoardMapper;

/**
 * FP-306 ContentStatusService 알림 테스트 — 글 상태가 실제로 바뀌었을 때만 검색 색인을 맞추라고 알리고,
 * 그사이 다른 처리로 안 바뀌었거나 댓글이면 알리지 않는다(작성자 삭제·자동 숨김·관리자 처리가 모두 여기를 지난다).
 */
class ContentStatusServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 28, 10, 0);

    private final BoardMapper boardMapper = mock(BoardMapper.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final ContentStatusService service = new ContentStatusService(boardMapper, events);

    @Test
    @DisplayName("글 상태가 바뀌면 그 글 번호로 알린다")
    void postChanged() {
        when(boardMapper.updatePostStatus(3L, "VISIBLE", "HIDDEN_BY_REPORT", NOW)).thenReturn(1);

        service.change("POST", 3L, "VISIBLE", "HIDDEN_BY_REPORT", "HIDE", "SYSTEM", null, 9L, NOW);

        verify(events).publishEvent(new LoungePostChangedEvent(3L));
    }

    @Test
    @DisplayName("그사이 다른 처리로 안 바뀌었으면(0행) 알리지 않는다")
    void postNotChanged() {
        when(boardMapper.updatePostStatus(3L, "VISIBLE", "DELETED", NOW)).thenReturn(0);

        service.change("POST", 3L, "VISIBLE", "DELETED", "DELETE", "USER", 7L, null, NOW);

        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    @DisplayName("댓글은 검색 색인과 무관해 알리지 않는다")
    void commentNotPublished() {
        when(boardMapper.updateCommentStatus(4L, "VISIBLE", "HIDDEN_BY_REPORT", NOW)).thenReturn(1);

        service.change("COMMENT", 4L, "VISIBLE", "HIDDEN_BY_REPORT", "HIDE", "SYSTEM", null, 9L, NOW);

        verify(events, never()).publishEvent(any(Object.class));
    }
}
