package com.baeksuescape.community.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import com.baeksuescape.community.dto.PostRow;
import com.baeksuescape.community.mapper.BoardMapper;
import com.baeksuescape.global.search.SearchClient;
import com.baeksuescape.global.search.SearchProperties;
import com.baeksuescape.global.search.SearchUnavailableException;

/**
 * FP-306 라운지 검색 색인 동기화 테스트 — 바뀐 글이 보이는 글이면 넣고 아니면 지우는지, 꺼져 있으면 아무것도 안 하는지,
 * Elasticsearch가 실패해도 예외가 밖으로 나가지 않는지(글 저장은 성공), 서버를 켤 때 색인을 다시 만드는 순서를 본다.
 */
class LoungeSearchIndexerTest {

    private final SearchClient client = mock(SearchClient.class);
    private final BoardMapper boardMapper = mock(BoardMapper.class);
    private final SearchProperties properties = new SearchProperties();
    private final LoungeSearchService search = new LoungeSearchService(properties, client);
    private final LoungeSearchIndexer indexer = new LoungeSearchIndexer(search, client, boardMapper);

    private static PostRow post(long postId, String status) {
        PostRow row = new PostRow();
        row.setPostId(postId);
        row.setUserId(7L);
        row.setTitle("제목" + postId);
        row.setContent("내용" + postId);
        row.setCategoryCode("FREE");
        row.setStatusCode(status);
        row.setCreatedAt(LocalDateTime.of(2026, 11, 28, 10, 0));
        return row;
    }

    @Test
    @DisplayName("꺼져 있으면(기본) 글이 바뀌어도, 서버를 켜도 아무것도 부르지 않는다")
    void disabled() {
        indexer.onPostChanged(new LoungePostChangedEvent(1L));
        indexer.onReady();

        verifyNoInteractions(client, boardMapper);
    }

    @Test
    @DisplayName("바뀐 글이 보이는 글이면 색인에 넣는다(덮어쓰기)")
    void visiblePostIndexed() {
        properties.setEnabled(true);
        search.markReady(true);
        when(boardMapper.selectPost(5L)).thenReturn(post(5L, "VISIBLE"));

        indexer.onPostChanged(new LoungePostChangedEvent(5L));

        verify(client).indexDocument("lounge_posts", "5", LoungeSearchService.document(post(5L, "VISIBLE")));
        verify(client, never()).deleteDocument(anyString(), anyString());
    }

    @Test
    @DisplayName("숨김·삭제됐거나 DB에 없으면 색인에서 지운다")
    void notVisibleRemoved() {
        properties.setEnabled(true);
        search.markReady(true);
        when(boardMapper.selectPost(1L)).thenReturn(post(1L, "HIDDEN_BY_REPORT"));
        when(boardMapper.selectPost(2L)).thenReturn(post(2L, "DELETED"));
        when(boardMapper.selectPost(3L)).thenReturn(null);

        indexer.onPostChanged(new LoungePostChangedEvent(1L));
        indexer.onPostChanged(new LoungePostChangedEvent(2L));
        indexer.onPostChanged(new LoungePostChangedEvent(3L));

        verify(client).deleteDocument("lounge_posts", "1");
        verify(client).deleteDocument("lounge_posts", "2");
        verify(client).deleteDocument("lounge_posts", "3");
        verify(client, never()).indexDocument(anyString(), anyString(), anyMap());
    }

    @Test
    @DisplayName("Elasticsearch가 실패해도 예외가 밖으로 나가지 않고(글 저장은 이미 성공), 색인을 준비 안 됨으로 돌려 기존 검색을 쓴다")
    void failureSwallowed() {
        properties.setEnabled(true);
        search.markReady(true);
        when(boardMapper.selectPost(5L)).thenReturn(post(5L, "VISIBLE"));
        doThrow(new SearchUnavailableException("연결 안 됨")).when(client).indexDocument(anyString(), anyString(), anyMap());

        assertThatCode(() -> indexer.onPostChanged(new LoungePostChangedEvent(5L))).doesNotThrowAnyException();
        assertThat(search.searchable()).isFalse();
    }

    @Test
    @DisplayName("커밋 뒤 DB 조회가 실패해도 예외가 밖으로 나가지 않는다(이미 저장된 글이 화면에 오류로 보이지 않게)")
    void dbFailureSwallowed() {
        properties.setEnabled(true);
        search.markReady(true);
        when(boardMapper.selectPost(5L)).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("DB 끊김"));

        assertThatCode(() -> indexer.onPostChanged(new LoungePostChangedEvent(5L))).doesNotThrowAnyException();
        verifyNoInteractions(client);
        assertThat(search.searchable()).isFalse();
    }

    @Test
    @DisplayName("색인이 준비 안 됐으면(다시 만들기 실패 뒤 등) 글이 바뀌어도 건너뛴다 — 다음에 서버를 켤 때 새로 만든다")
    void notReadySkipped() {
        properties.setEnabled(true);

        indexer.onPostChanged(new LoungePostChangedEvent(5L));

        verifyNoInteractions(client, boardMapper);
    }

    @Test
    @DisplayName("다시 만들기가 끝까지 성공해야 검색에 색인을 쓴다")
    void readyAfterRebuild() {
        properties.setEnabled(true);
        when(boardMapper.selectVisiblePostsForSearch()).thenReturn(List.of(post(1L, "VISIBLE")));

        assertThat(search.searchable()).isFalse();
        indexer.onReady();

        assertThat(search.searchable()).isTrue();
    }

    @Test
    @DisplayName("한꺼번에 넣기가 실패하면(빈 색인·반쪽 색인) 준비 안 됨 — 검색은 기존 방식으로 간다")
    void bulkFailureNotReady() {
        properties.setEnabled(true);
        when(boardMapper.selectVisiblePostsForSearch()).thenReturn(List.of(post(1L, "VISIBLE")));
        doThrow(new SearchUnavailableException("일부 실패")).when(client).bulkIndex(anyString(), anyMap());

        assertThatCode(indexer::onReady).doesNotThrowAnyException();
        assertThat(search.searchable()).isFalse();
    }

    @Test
    @DisplayName("다시 만드는 중에 바뀐 글은 번호만 적어 두고, 한꺼번에 넣기가 끝난 뒤 DB에서 다시 읽어 맞춘다")
    void changedDuringRebuildReplayed() {
        properties.setEnabled(true);
        // DB에서 보이는 글을 읽은 바로 뒤에 9번 글이 고쳐졌다고 본다
        when(boardMapper.selectVisiblePostsForSearch()).thenAnswer(invocation -> {
            indexer.onPostChanged(new LoungePostChangedEvent(9L));
            return List.of(post(1L, "VISIBLE"), post(9L, "VISIBLE"));
        });
        PostRow edited = post(9L, "VISIBLE");
        edited.setTitle("고친 제목");
        when(boardMapper.selectPost(9L)).thenReturn(edited);

        indexer.onReady();

        InOrder order = inOrder(client, boardMapper);
        order.verify(client).bulkIndex(eq("lounge_posts"), anyMap());
        order.verify(boardMapper).selectPost(9L);
        order.verify(client).indexDocument("lounge_posts", "9", LoungeSearchService.document(edited));
        assertThat(search.searchable()).isTrue();
    }

    @Test
    @DisplayName("다시 만든 뒤 적어 둔 글을 맞추다 실패하면 준비 안 됨")
    void replayFailureNotReady() {
        properties.setEnabled(true);
        when(boardMapper.selectVisiblePostsForSearch()).thenAnswer(invocation -> {
            indexer.onPostChanged(new LoungePostChangedEvent(9L));
            return List.of();
        });
        when(boardMapper.selectPost(9L)).thenReturn(post(9L, "VISIBLE"));
        doThrow(new SearchUnavailableException("연결 안 됨")).when(client).indexDocument(anyString(), anyString(), anyMap());

        indexer.onReady();

        assertThat(search.searchable()).isFalse();
    }

    @Test
    @DisplayName("서버를 켤 때 DB 조회가 실패해도 서버 시작은 멈추지 않는다")
    void dbFailureOnReady() {
        properties.setEnabled(true);
        when(boardMapper.selectVisiblePostsForSearch()).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("표 없음"));

        assertThatCode(indexer::onReady).doesNotThrowAnyException();
        verifyNoInteractions(client);
    }

    @Test
    @DisplayName("다시 만들기: 보이는 글을 먼저 읽고 → 색인 지우기 → 정의 파일로 만들기 → 한꺼번에 넣기")
    @SuppressWarnings("unchecked")
    void rebuild() {
        properties.setEnabled(true);
        when(boardMapper.selectVisiblePostsForSearch()).thenReturn(List.of(post(1L, "VISIBLE"), post(4L, "VISIBLE")));

        int count = indexer.rebuild();

        assertThat(count).isEqualTo(2);
        InOrder order = inOrder(boardMapper, client);
        order.verify(boardMapper).selectVisiblePostsForSearch();
        order.verify(client).deleteIndex("lounge_posts");
        order.verify(client).createIndex(eq("lounge_posts"), any());
        ArgumentCaptor<Map<String, Map<String, Object>>> documents = ArgumentCaptor.forClass(Map.class);
        order.verify(client).bulkIndex(eq("lounge_posts"), documents.capture());
        assertThat(documents.getValue()).containsOnlyKeys("1", "4");
    }

    @Test
    @DisplayName("다시 만들기가 실패해도 서버 시작은 멈추지 않는다")
    void rebuildFailureOnReady() {
        properties.setEnabled(true);
        when(boardMapper.selectVisiblePostsForSearch()).thenReturn(List.of());
        doThrow(new SearchUnavailableException("연결 안 됨")).when(client).deleteIndex("lounge_posts");

        assertThatCode(indexer::onReady).doesNotThrowAnyException();
        verify(client, never()).createIndex(anyString(), anyString());
    }
}
