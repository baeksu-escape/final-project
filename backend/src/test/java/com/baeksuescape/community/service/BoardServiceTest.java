package com.baeksuescape.community.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;

import com.baeksuescape.community.dto.BoardDtos;
import com.baeksuescape.community.dto.CommentRow;
import com.baeksuescape.community.dto.PostRow;
import com.baeksuescape.community.mapper.BoardMapper;
import com.baeksuescape.global.exception.ApiException;
import com.baeksuescape.global.search.SearchUnavailableException;
import com.baeksuescape.notification.service.NotificationService;

// FP-192 N-06 신용 라운지 글·댓글 규칙 — 목록·상세(N-06-1), 작성(N-06-2), 댓글(N-06-3), 내 글 수정·삭제(N-06-5·6). DB는 mock으로 대신한다.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BoardServiceTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-15T01:00:00Z"), ZoneId.of("Asia/Seoul"));
    static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 15, 10, 0);
    static final long ME = 7L;
    static final long OTHER = 8L;

    @Mock
    private BoardMapper boardMapper;
    @Mock
    private ApplicationEventPublisher events;
    @Mock
    private LoungeSearchService loungeSearch;
    @Mock
    private NotificationService notificationService;

    private BoardService service;

    @BeforeEach
    void setUp() {
        service = new BoardService(boardMapper, new ContentStatusService(boardMapper, events), events, loungeSearch, CLOCK, notificationService);
    }

    static PostRow post(long postId, long userId, String status) {
        PostRow row = new PostRow();
        row.setPostId(postId);
        row.setUserId(userId);
        row.setTitle("제목" + postId);
        row.setContent("내용" + postId);
        row.setStatusCode(status);
        row.setCategoryCode("LOAN");
        row.setNickname("닉네임");
        row.setCreatedAt(NOW);
        return row;
    }

    private void assertError(Runnable call, int status, String code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.getStatus().value()).isEqualTo(status);
            assertThat(e.getCode()).isEqualTo(code);
        });
    }

    @Test
    void 목록은_10개씩_나누고_숨김_글은_제목을_비운다() {
        given(boardMapper.countPosts(null, null, null)).willReturn(12);
        given(boardMapper.selectPosts(null, null, null, 10, 10))
                .willReturn(List.of(post(2, ME, "VISIBLE"), post(1, OTHER, "HIDDEN_BY_REPORT")));

        BoardDtos.PostPage page = service.list(ME, 2, 0, "  ", null, null);

        assertThat(page.page()).isEqualTo(2);
        assertThat(page.size()).isEqualTo(10);
        assertThat(page.totalCount()).isEqualTo(12);
        assertThat(page.items().get(0).title()).isEqualTo("제목2");
        assertThat(page.items().get(0).mine()).isTrue();
        assertThat(page.items().get(0).categoryCode()).isEqualTo("LOAN");
        assertThat(page.items().get(1).title()).isNull();
        assertThat(page.items().get(1).categoryCode()).isNull();
        assertThat(page.items().get(1).hidden()).isTrue();
        assertThat(page.items().get(1).mine()).isFalse();
    }

    @Test
    void 검색어의_퍼센트와_밑줄은_글자_그대로_찾는다() {
        assertThat(BoardService.toLikePattern(" 10%_적금 ")).isEqualTo("%10\\%\\_적금%");
        assertThat(BoardService.toLikePattern("")).isNull();
        assertThat(BoardService.toLikePattern(null)).isNull();
    }

    @Test
    void 없거나_삭제된_글은_404() {
        given(boardMapper.selectPost(5L)).willReturn(post(5, OTHER, "DELETED"));
        assertError(() -> service.detail(ME, 5L), 404, "POST_NOT_FOUND");
        assertError(() -> service.detail(ME, 99L), 404, "POST_NOT_FOUND");
    }

    @Test
    void 숨김_글과_숨김_댓글은_제목과_내용을_비운다() {
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "HIDDEN_BY_REPORT"));
        CommentRow hiddenComment = new CommentRow();
        hiddenComment.setCommentId(3L);
        hiddenComment.setUserId(ME);
        hiddenComment.setContent("숨긴 댓글");
        hiddenComment.setStatusCode("HIDDEN_BY_REPORT");
        given(boardMapper.selectComments(1L)).willReturn(List.of(hiddenComment));

        BoardDtos.PostDetail detail = service.detail(ME, 1L);

        assertThat(detail.hidden()).isTrue();
        assertThat(detail.title()).isNull();
        assertThat(detail.categoryCode()).isNull();
        assertThat(detail.content()).isNull();
        assertThat(detail.comments().get(0).content()).isNull();
        assertThat(detail.comments().get(0).mine()).isTrue();
    }

    @Test
    void 글을_쓰면_저장하고_CREATE_기록을_남긴다() {
        willAnswer(invocation -> {
            invocation.<PostRow>getArgument(0).setPostId(11L);
            return 1;
        }).given(boardMapper).insertPost(any());

        BoardDtos.PostCreated created = service.create(ME, new BoardDtos.PostWrite("  첫 글  ", "\n 안녕하세요 \n", "LOAN"));

        assertThat(created.postId()).isEqualTo(11L);
        // 제목·댓글처럼 본문도 앞뒤 공백을 지우고 저장한다
        verify(boardMapper).insertPost(argThat(row -> "첫 글".equals(row.getTitle()) && "안녕하세요".equals(row.getContent())
                && "LOAN".equals(row.getCategoryCode())));
        verify(boardMapper).insertPostLog(11L, "CREATE", "USER", ME, null, "VISIBLE", null, NOW);
    }

    @Test
    void 카테고리를_고르지_않으면_작성은_자유로_수정은_기존_값으로_둔다() {
        given(boardMapper.selectPost(1L)).willReturn(post(1, ME, "VISIBLE"));
        given(boardMapper.updatePostContent(1L, "LOAN", "t", "c", NOW)).willReturn(1);
        willAnswer(invocation -> {
            invocation.<PostRow>getArgument(0).setPostId(11L);
            return 1;
        }).given(boardMapper).insertPost(any());

        service.create(ME, new BoardDtos.PostWrite("t", "c", null));
        service.update(ME, 1L, new BoardDtos.PostWrite("t", "c", null));

        verify(boardMapper).insertPost(argThat(row -> "FREE".equals(row.getCategoryCode())));
        verify(boardMapper).updatePostContent(1L, "LOAN", "t", "c", NOW);
    }

    @Test
    void 카테고리를_고르면_목록과_개수를_같은_조건으로_읽는다() {
        given(boardMapper.countPosts("%적금%", null, "LOAN")).willReturn(1);
        given(boardMapper.selectPosts("%적금%", null, "LOAN", 0, 10)).willReturn(List.of(post(1, OTHER, "VISIBLE")));

        BoardDtos.PostPage page = service.list(ME, 1, 10, "적금", null, "LOAN");

        assertThat(page.totalCount()).isEqualTo(1);
        assertThat(page.items()).hasSize(1);
    }

    @Test
    void 내가_쓴_댓글은_검색어와_카테고리를_목록과_개수에_함께_쓴다() {
        given(boardMapper.countMyComments(ME, "%10\\%%", "LOAN")).willReturn(1);
        given(boardMapper.selectMyComments(ME, "%10\\%%", "LOAN", 0, 10)).willReturn(List.of(myComment(1, "VISIBLE", "제목3")));

        BoardDtos.MyCommentPage page = service.myComments(ME, 1, 10, " 10% ", "LOAN");

        assertThat(page.totalCount()).isEqualTo(1);
        assertThat(page.items()).hasSize(1);
    }

    @Test
    void 남의_글은_수정하거나_삭제할_수_없다() {
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "VISIBLE"));
        assertError(() -> service.update(ME, 1L, new BoardDtos.PostWrite("t", "c", null)), 403, "NOT_OWNER");
        assertError(() -> service.delete(ME, 1L), 403, "NOT_OWNER");
        verify(boardMapper, never()).updatePostContent(anyLong(), any(), anyString(), anyString(), any());
    }

    @Test
    void 내_글을_수정하면_UPDATE_기록을_남긴다() {
        given(boardMapper.selectPost(1L)).willReturn(post(1, ME, "VISIBLE"));
        given(boardMapper.updatePostContent(1L, "CARD", "새 제목", "새 내용", NOW)).willReturn(1);

        service.update(ME, 1L, new BoardDtos.PostWrite(" 새 제목 ", "새 내용", "CARD"));

        verify(boardMapper).insertPostLog(1L, "UPDATE", "USER", ME, "VISIBLE", "VISIBLE", null, NOW);
    }

    @Test
    void 신고로_숨겨진_글은_수정할_수_없다() {
        given(boardMapper.selectPost(1L)).willReturn(post(1, ME, "HIDDEN_BY_REPORT"));
        assertError(() -> service.update(ME, 1L, new BoardDtos.PostWrite("t", "c", null)), 409, "POST_HIDDEN");
        verify(boardMapper, never()).updatePostContent(anyLong(), any(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("내 글을 지우면 상태를 DELETED로 바꾸고 DELETE 기록을 남긴다")
    void deletePost_ok() {
        given(boardMapper.selectPost(1L)).willReturn(post(1, ME, "VISIBLE"));
        given(boardMapper.updatePostStatus(1L, "VISIBLE", "DELETED", NOW)).willReturn(1);

        service.delete(ME, 1L);

        verify(boardMapper).insertPostLog(1L, "DELETE", "USER", ME, "VISIBLE", "DELETED", null, NOW);
    }

    @Test
    @DisplayName("신고로 숨겨진 글은 작성자도 지울 수 없다(409 POST_HIDDEN, 11/25 결정)")
    void deletePost_hidden_conflict() {
        given(boardMapper.selectPost(1L)).willReturn(post(1, ME, "HIDDEN_BY_REPORT"));

        assertError(() -> service.delete(ME, 1L), 409, "POST_HIDDEN");
        verify(boardMapper, never()).updatePostStatus(anyLong(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("지우는 사이 글이 숨겨졌으면 409 STATUS_CHANGED이고 기록을 남기지 않는다")
    void deletePost_changedMeanwhile_conflict() {
        given(boardMapper.selectPost(1L)).willReturn(post(1, ME, "VISIBLE"));
        given(boardMapper.updatePostStatus(1L, "VISIBLE", "DELETED", NOW)).willReturn(0);

        assertError(() -> service.delete(ME, 1L), 409, "STATUS_CHANGED");
        verify(boardMapper, never()).insertPostLog(anyLong(), anyString(), anyString(), any(), any(), anyString(), any(), any());
    }

    @Test
    void 숨겨진_글에는_댓글을_달_수_없다() {
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "HIDDEN_BY_REPORT"));
        assertError(() -> service.addComment(ME, 1L, new BoardDtos.CommentWrite("댓글")), 409, "POST_HIDDEN");
        verify(boardMapper, never()).insertComment(any());
    }

    @Test
    void 댓글을_달면_작성자와_시각을_저장한다() {
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "VISIBLE"));
        willAnswer(invocation -> {
            CommentRow row = invocation.getArgument(0);
            assertThat(row.getUserId()).isEqualTo(ME);
            assertThat(row.getContent()).isEqualTo("좋은 정보네요");
            assertThat(row.getCreatedAt()).isEqualTo(NOW);
            row.setCommentId(21L);
            return 1;
        }).given(boardMapper).insertComment(any());

        assertThat(service.addComment(ME, 1L, new BoardDtos.CommentWrite(" 좋은 정보네요 ")).commentId()).isEqualTo(21L);
        verify(notificationService).notifyCommentQuietly(OTHER, "제목1", 1L);
        verify(boardMapper, never()).insertPostLog(anyLong(), anyString(), anyString(), any(), any(), anyString(), isNull(), eq(NOW));
    }

    @Test
    void commentByAuthor_doesNotNotify() {
        given(boardMapper.selectPost(1L)).willReturn(post(1, ME, "VISIBLE"));
        willAnswer(invocation -> {
            ((CommentRow) invocation.getArgument(0)).setCommentId(22L);
            return 1;
        }).given(boardMapper).insertComment(any());

        service.addComment(ME, 1L, new BoardDtos.CommentWrite("내 글에 다는 댓글"));

        verify(notificationService, never()).notifyQuietly(anyLong(), anyString(), anyString(), anyString(), anyString());
        verify(notificationService, never()).notifyCommentQuietly(anyLong(), anyString(), anyLong());
    }

    // N-06-3 글쓴이가 NULL인 글에 댓글을 달아도 댓글은 저장되고, 알림 대상이 없어 알림은 보내지 않는다.
    @Test
    @DisplayName("작성자가 NULL인 글에 댓글을 달아도 댓글은 저장되고 알림은 안 보낸다")
    void 작성자가_NULL인_글에_댓글을_달아도_알림은_안_보낸다() {
        PostRow orphan = post(1, OTHER, "VISIBLE");
        orphan.setUserId(null);
        given(boardMapper.selectPost(1L)).willReturn(orphan);
        willAnswer(invocation -> {
            ((CommentRow) invocation.getArgument(0)).setCommentId(23L);
            return 1;
        }).given(boardMapper).insertComment(any());

        assertThat(service.addComment(ME, 1L, new BoardDtos.CommentWrite("좋은 글이에요")).commentId()).isEqualTo(23L);
        verify(boardMapper).insertComment(any());
        verify(notificationService, never()).notifyQuietly(anyLong(), anyString(), anyString(), anyString(), anyString());
        verify(notificationService, never()).notifyCommentQuietly(anyLong(), anyString(), anyLong());
    }

    @Test
    @DisplayName("filter=mine은 내 글만 읽고 개수도 같은 조건으로 센다")
    void list_filterMine() {
        given(boardMapper.countPosts(null, ME, null)).willReturn(3);
        given(boardMapper.selectPosts(null, ME, null, 0, 10)).willReturn(List.of(post(1, ME, "VISIBLE")));

        BoardDtos.PostPage mine = service.list(ME, 1, 10, null, "mine", null);

        assertThat(mine.totalCount()).isEqualTo(3);
        assertThat(mine.items().get(0).mine()).isTrue();
    }

    @Test
    @DisplayName("정해진 값이 아닌 filter는 무시하고 전체 글을 읽는다")
    void list_unknownFilter_ignored() {
        given(boardMapper.countPosts(null, null, null)).willReturn(1);
        given(boardMapper.selectPosts(null, null, null, 0, 10)).willReturn(List.of(post(1, OTHER, "VISIBLE")));

        assertThat(service.list(ME, 1, 10, null, "other", " ").items()).hasSize(1);
    }

    // 1번 글(postStatus)과 21번 댓글을 준비한다.
    private void givenComment(String postStatus, long commentUserId, long commentPostId, String commentStatus) {
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, postStatus));
        CommentRow row = new CommentRow();
        row.setCommentId(21L);
        row.setPostId(commentPostId);
        row.setUserId(commentUserId);
        row.setContent("댓글");
        row.setStatusCode(commentStatus);
        given(boardMapper.selectComment(21L)).willReturn(row);
    }

    // 댓글 수정·삭제가 같은 오류로 막히고 DB를 바꾸지 않는지 본다.
    private void assertCommentBlocked(int status, String code) {
        assertError(() -> service.updateComment(ME, 1L, 21L, new BoardDtos.CommentWrite("새 댓글")), status, code);
        assertError(() -> service.deleteComment(ME, 1L, 21L), status, code);
        verify(boardMapper, never()).updateCommentContent(anyLong(), anyString(), any());
        verify(boardMapper, never()).deleteMyComment(anyLong(), any());
    }

    @Test
    @DisplayName("내 댓글을 고치면 앞뒤 공백을 지우고 저장한다")
    void updateComment_ok() {
        givenComment("VISIBLE", ME, 1L, "VISIBLE");
        given(boardMapper.updateCommentContent(21L, "새 댓글", NOW)).willReturn(1);

        service.updateComment(ME, 1L, 21L, new BoardDtos.CommentWrite(" 새 댓글 "));

        verify(boardMapper).updateCommentContent(21L, "새 댓글", NOW);
    }

    @Test
    @DisplayName("내 댓글을 지우면 상태만 DELETED로 바꾼다")
    void deleteComment_ok() {
        givenComment("VISIBLE", ME, 1L, "VISIBLE");
        given(boardMapper.deleteMyComment(21L, NOW)).willReturn(1);

        service.deleteComment(ME, 1L, 21L);

        verify(boardMapper).deleteMyComment(21L, NOW);
    }

    @Test
    @DisplayName("지워진 글의 댓글은 404 POST_NOT_FOUND다")
    void comment_postDeleted_notFound() {
        givenComment("DELETED", ME, 1L, "VISIBLE");
        assertCommentBlocked(404, "POST_NOT_FOUND");
    }

    @Test
    @DisplayName("없는 댓글은 404 COMMENT_NOT_FOUND다")
    void comment_notFound() {
        given(boardMapper.selectPost(1L)).willReturn(post(1, OTHER, "VISIBLE"));
        assertCommentBlocked(404, "COMMENT_NOT_FOUND");
    }

    @Test
    @DisplayName("지워진 댓글은 404 COMMENT_NOT_FOUND다")
    void comment_deleted_notFound() {
        givenComment("VISIBLE", ME, 1L, "DELETED");
        assertCommentBlocked(404, "COMMENT_NOT_FOUND");
    }

    @Test
    @DisplayName("다른 글에 달린 댓글이면 404 COMMENT_NOT_FOUND다")
    void comment_ofOtherPost_notFound() {
        givenComment("VISIBLE", ME, 2L, "VISIBLE");
        assertCommentBlocked(404, "COMMENT_NOT_FOUND");
    }

    @Test
    @DisplayName("남의 댓글은 고치거나 지울 수 없다(403 NOT_OWNER)")
    void comment_notOwner_forbidden() {
        givenComment("VISIBLE", OTHER, 1L, "VISIBLE");
        assertCommentBlocked(403, "NOT_OWNER");
    }

    @Test
    @DisplayName("신고로 숨겨진 댓글은 본인도 고치거나 지울 수 없다(409 COMMENT_HIDDEN)")
    void comment_hidden_conflict() {
        givenComment("VISIBLE", ME, 1L, "HIDDEN_BY_REPORT");
        assertCommentBlocked(409, "COMMENT_HIDDEN");
    }

    @Test
    @DisplayName("숨겨진 글에 달린 내 댓글도 고치거나 지울 수 없다(409 POST_HIDDEN)")
    void comment_ofHiddenPost_conflict() {
        givenComment("HIDDEN_BY_REPORT", ME, 1L, "VISIBLE");
        assertCommentBlocked(409, "POST_HIDDEN");
    }

    @Test
    @DisplayName("고치거나 지우는 사이 댓글이 숨겨졌으면 409 STATUS_CHANGED다")
    void comment_changedMeanwhile_conflict() {
        givenComment("VISIBLE", ME, 1L, "VISIBLE");
        given(boardMapper.updateCommentContent(21L, "새 댓글", NOW)).willReturn(0);
        given(boardMapper.deleteMyComment(21L, NOW)).willReturn(0);

        assertError(() -> service.updateComment(ME, 1L, 21L, new BoardDtos.CommentWrite("새 댓글")), 409, "STATUS_CHANGED");
        assertError(() -> service.deleteComment(ME, 1L, 21L), 409, "STATUS_CHANGED");
    }

    // COMM-09 내가 쓴 댓글 한 행
    private static CommentRow myComment(long commentId, String status, String postTitle) {
        CommentRow row = new CommentRow();
        row.setCommentId(commentId);
        row.setPostId(3L);
        row.setUserId(ME);
        row.setContent("댓글" + commentId);
        row.setStatusCode(status);
        row.setNickname("닉네임");
        row.setCreatedAt(NOW);
        row.setPostTitle(postTitle);
        row.setPostNickname("글쓴이");
        row.setCategoryCode("LOAN");
        return row;
    }

    @Test
    void 내가_쓴_댓글은_쪽을_나누고_숨김_댓글은_내용을_비운다() {
        given(boardMapper.countMyComments(ME, null, null)).willReturn(12);
        given(boardMapper.selectMyComments(ME, null, null, 10, 10))
                .willReturn(List.of(myComment(2, "VISIBLE", null), myComment(1, "HIDDEN_BY_REPORT", "제목3")));

        BoardDtos.MyCommentPage page = service.myComments(ME, 2, 10, null, null);

        assertThat(page.page()).isEqualTo(2);
        assertThat(page.size()).isEqualTo(10);
        assertThat(page.totalCount()).isEqualTo(12);
        assertThat(page.items().get(0)).isEqualTo(new BoardDtos.MyComment(2L, 3L, "LOAN", null, "글쓴이", "댓글2", NOW, false));
        assertThat(page.items().get(1)).isEqualTo(new BoardDtos.MyComment(1L, 3L, "LOAN", "제목3", "글쓴이", null, NOW, true));
    }

    @Test
    void 내가_쓴_댓글은_쪽_값이_이상하면_첫_쪽_10개로_본다() {
        given(boardMapper.selectMyComments(ME, null, null, 0, 10)).willReturn(List.of(myComment(1, "VISIBLE", "제목3")));

        BoardDtos.MyCommentPage page = service.myComments(ME, 0, 51, " ", " ");

        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(10);
        assertThat(page.items()).hasSize(1);
    }

    // ---- FP-306 검색 서버(Elasticsearch) ----

    @Test
    @DisplayName("글을 쓰거나 고치거나 지우면 검색 색인을 맞추라고 알린다")
    void postChanges_publishEvents() {
        willAnswer(invocation -> {
            invocation.<PostRow>getArgument(0).setPostId(11L);
            return 1;
        }).given(boardMapper).insertPost(any());
        given(boardMapper.selectPost(1L)).willReturn(post(1, ME, "VISIBLE"));
        given(boardMapper.updatePostContent(1L, "CARD", "새 제목", "새 내용", NOW)).willReturn(1);
        given(boardMapper.updatePostStatus(1L, "VISIBLE", "DELETED", NOW)).willReturn(1);

        service.create(ME, new BoardDtos.PostWrite("첫 글", "안녕하세요", "LOAN"));
        service.update(ME, 1L, new BoardDtos.PostWrite("새 제목", "새 내용", "CARD"));
        service.delete(ME, 1L);

        verify(events).publishEvent(new LoungePostChangedEvent(11L));
        // 수정과 삭제(ContentStatusService) 두 번
        verify(events, times(2)).publishEvent(new LoungePostChangedEvent(1L));
    }

    @Test
    @DisplayName("검색 서버를 켜고 검색하면 ES 관련도 순서대로 주고, DB에서 숨김·삭제된 글은 뺀다")
    void search_elasticsearchOrder() {
        given(loungeSearch.searchable()).willReturn(true);
        given(loungeSearch.search("대출 금리", null, null, 0, 10))
                .willReturn(new LoungeSearchService.SearchHits(List.of(3L, 1L, 2L, 9L), 4));
        // DB는 번호 순으로 돌려줘도 ES 순서(3, 1, 2)로 놓는다. 2는 그사이 숨겨졌고 9는 없다.
        given(boardMapper.selectPostsByIds(List.of(3L, 1L, 2L, 9L)))
                .willReturn(List.of(post(1, OTHER, "VISIBLE"), post(2, OTHER, "HIDDEN_BY_REPORT"), post(3, ME, "VISIBLE")));

        BoardDtos.PostPage page = service.list(ME, 1, 10, " 대출 금리 ", null, null);

        assertThat(page.items()).extracting(BoardDtos.PostSummary::postId).containsExactly(3L, 1L);
        assertThat(page.items().get(0).mine()).isTrue();
        assertThat(page.totalCount()).isEqualTo(4);
        verify(boardMapper, never()).selectPosts(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("검색 서버에도 내 글·카테고리·쪽 조건을 그대로 넘긴다")
    void search_passesConditions() {
        given(loungeSearch.searchable()).willReturn(true);
        given(loungeSearch.search("적금", ME, "LOAN", 10, 10)).willReturn(new LoungeSearchService.SearchHits(List.of(), 10));

        BoardDtos.PostPage page = service.list(ME, 2, 10, "적금", "mine", "LOAN");

        assertThat(page.items()).isEmpty();
        assertThat(page.page()).isEqualTo(2);
        assertThat(page.totalCount()).isEqualTo(10);
        verify(boardMapper, never()).selectPostsByIds(any());
        verify(boardMapper, never()).selectPosts(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("ES가 한 건도 못 찾으면(글자 일부만 맞는 글 등) 기존 LIKE 검색으로 한 번 더 찾는다(11/30 동주)")
    void search_noHits_fallbackToLike() {
        given(loungeSearch.searchable()).willReturn(true);
        given(loungeSearch.search("asd", null, null, 0, 10)).willReturn(new LoungeSearchService.SearchHits(List.of(), 0));
        given(boardMapper.countPosts("%asd%", null, null)).willReturn(1);
        given(boardMapper.selectPosts("%asd%", null, null, 0, 10)).willReturn(List.of(post(6, OTHER, "VISIBLE")));

        BoardDtos.PostPage page = service.list(ME, 1, 10, "asd", null, null);

        assertThat(page.items()).extracting(BoardDtos.PostSummary::postId).containsExactly(6L);
        assertThat(page.totalCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("색인이 준비 안 됐으면 검색 서버를 부르지 않고 기존 LIKE 검색을 쓴다")
    void search_notReady_usesLike() {
        given(loungeSearch.searchable()).willReturn(false);
        given(boardMapper.countPosts("%대출%", null, null)).willReturn(0);

        service.list(ME, 1, 10, "대출", null, null);

        verify(loungeSearch, never()).search(any(), any(), any(), anyInt(), anyInt());
        verify(boardMapper).selectPosts("%대출%", null, null, 0, 10);
    }

    @Test
    @DisplayName("검색 서버가 실패하면 기존 LIKE 검색으로 대신한다")
    void search_fallbackToLike() {
        given(loungeSearch.searchable()).willReturn(true);
        given(loungeSearch.search(anyString(), any(), any(), anyInt(), anyInt()))
                .willThrow(new SearchUnavailableException("연결 안 됨"));
        given(boardMapper.countPosts("%대출%", null, null)).willReturn(1);
        given(boardMapper.selectPosts("%대출%", null, null, 0, 10)).willReturn(List.of(post(5, OTHER, "VISIBLE")));

        BoardDtos.PostPage page = service.list(ME, 1, 10, "대출", null, null);

        assertThat(page.items()).extracting(BoardDtos.PostSummary::postId).containsExactly(5L);
        assertThat(page.totalCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("검색 서버를 켜도 검색어가 없으면 기존 목록(최신순)을 쓴다")
    void search_noKeyword_usesList() {
        given(loungeSearch.searchable()).willReturn(true);
        given(boardMapper.countPosts(null, null, null)).willReturn(0);

        service.list(ME, 1, 10, "  ", null, null);

        verify(loungeSearch, never()).search(any(), any(), any(), anyInt(), anyInt());
        verify(boardMapper).selectPosts(null, null, null, 0, 10);
    }
}
