package com.baeksuescape.community.service;

import static com.baeksuescape.community.service.CommunityCodes.ACTION_CREATE;
import static com.baeksuescape.community.service.CommunityCodes.ACTION_DELETE;
import static com.baeksuescape.community.service.CommunityCodes.ACTION_UPDATE;
import static com.baeksuescape.community.service.CommunityCodes.ACTOR_USER;
import static com.baeksuescape.community.service.CommunityCodes.CATEGORY_FREE;
import static com.baeksuescape.community.service.CommunityCodes.DELETED;
import static com.baeksuescape.community.service.CommunityCodes.HIDDEN;
import static com.baeksuescape.community.service.CommunityCodes.POST;
import static com.baeksuescape.community.service.CommunityCodes.VISIBLE;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baeksuescape.community.dto.BoardDtos;
import com.baeksuescape.community.dto.CommentRow;
import com.baeksuescape.community.dto.PostRow;
import com.baeksuescape.community.mapper.BoardMapper;
import com.baeksuescape.global.exception.ApiException;
import com.baeksuescape.global.search.SearchUnavailableException;
import com.baeksuescape.notification.service.NotificationService;

// FP-192 N-06 신용 라운지 글·댓글 — 목록·상세(N-06-1), 글 작성(N-06-2), 댓글(N-06-3), 내 글 수정·삭제(N-06-5·6, 11/15 추가).
// 내가 쓴 댓글 목록과 내 댓글 수정·삭제(N-06, FP-279·280). 숨김 글·댓글은 제목·내용을 비워서 보내고, 삭제 글은 목록·상세에서 뺀다.
// 신고로 숨겨진 글·댓글은 작성자도 고치거나 지울 수 없고 관리자만 처리한다(11/25 결정).
@Service
public class BoardService {

    public static final int DEFAULT_PAGE_SIZE = 10;
    public static final int MAX_PAGE_SIZE = 50;
    // COMM-01 filter 값. 이 값이 아니면 조건 없이 전체 글을 본다.
    public static final String FILTER_MINE = "mine";

    private static final Logger log = LoggerFactory.getLogger(BoardService.class);

    private final BoardMapper boardMapper;
    private final ContentStatusService contentStatus;
    private final ApplicationEventPublisher events;
    private final LoungeSearchService loungeSearch;
    private final Clock clock;
    private final NotificationService notificationService;

    public BoardService(BoardMapper boardMapper, ContentStatusService contentStatus, ApplicationEventPublisher events,
            LoungeSearchService loungeSearch, Clock clock, NotificationService notificationService) {
        this.boardMapper = boardMapper;
        this.contentStatus = contentStatus;
        this.events = events;
        this.loungeSearch = loungeSearch;
        this.clock = clock;
        this.notificationService = notificationService;
    }

    // N-06-1 글 목록 한 쪽(최신순, 기본 10개). 검색어는 보이는 글의 제목·내용에서 찾는다.
    // filter=mine이면 내 글만(FP-279), category가 있으면 그 카테고리의 보이는 글만 준다(FP-261).
    // FP-306: 검색어가 있고 검색 서버를 켰으면 Elasticsearch로 찾아 관련도순으로 준다. 실패하거나 색인이 준비 안 됐으면 아래 기존 검색으로 대신한다.
    // ES가 한 건도 못 찾으면(글자 일부·조사만 입력 등) 기존 검색으로 한 번 더 찾는다(11/30 동주).
    public BoardDtos.PostPage list(long userId, int page, int size, String keyword, String filter, String category) {
        int safePage = Math.max(page, 1);
        int safeSize = safeSize(size);
        String likePattern = toLikePattern(keyword);
        Long ownerUserId = FILTER_MINE.equals(filter) ? userId : null;
        String categoryCode = blankToNull(category);
        if (likePattern != null && loungeSearch.searchable()) {
            try {
                BoardDtos.PostPage found = searchPage(userId, keyword.trim(), ownerUserId, categoryCode, safePage, safeSize);
                if (found.totalCount() > 0) {
                    return found;
                }
            } catch (SearchUnavailableException e) {
                log.warn("라운지 검색 서버를 쓰지 못해 기존 검색으로 찾습니다.");
            }
        }
        int total = boardMapper.countPosts(likePattern, ownerUserId, categoryCode);
        List<BoardDtos.PostSummary> items = boardMapper
                .selectPosts(likePattern, ownerUserId, categoryCode, (safePage - 1) * safeSize, safeSize).stream()
                .map(row -> summary(row, userId))
                .toList();
        return new BoardDtos.PostPage(items, safePage, safeSize, total);
    }

    // FP-306 Elasticsearch 검색 한 쪽 — 글 번호·건수는 ES에서, 화면 값은 DB에서 읽어 ES 순서대로 놓는다.
    // 색인이 늦어 DB에서 이미 숨김·삭제된 글은 빼서 숨긴 글의 제목이 검색으로 드러나지 않게 한다.
    private BoardDtos.PostPage searchPage(long userId, String keyword, Long ownerUserId, String categoryCode, int page, int size) {
        LoungeSearchService.SearchHits hits = loungeSearch.search(keyword, ownerUserId, categoryCode, (page - 1) * size, size);
        if (hits.postIds().isEmpty()) {
            return new BoardDtos.PostPage(List.of(), page, size, (int) hits.total());
        }
        Map<Long, PostRow> rows = boardMapper.selectPostsByIds(hits.postIds()).stream()
                .collect(Collectors.toMap(PostRow::getPostId, Function.identity()));
        List<BoardDtos.PostSummary> items = hits.postIds().stream()
                .map(rows::get)
                .filter(row -> row != null && VISIBLE.equals(row.getStatusCode()))
                .map(row -> summary(row, userId))
                .toList();
        return new BoardDtos.PostPage(items, page, size, (int) hits.total());
    }

    // 목록 한 줄. 숨김 글은 카테고리·제목을 비운다.
    private static BoardDtos.PostSummary summary(PostRow row, long userId) {
        boolean hidden = HIDDEN.equals(row.getStatusCode());
        return new BoardDtos.PostSummary(row.getPostId(), hidden ? null : row.getCategoryCode(), hidden ? null : row.getTitle(),
                row.getNickname(), row.getCommentCount(), row.getCreatedAt(), hidden, isMine(row.getUserId(), userId));
    }

    // N-06-1 글 상세 + 댓글. 없거나 삭제된 글은 404
    public BoardDtos.PostDetail detail(long userId, long postId) {
        PostRow post = requireLivePost(postId);
        boolean hidden = HIDDEN.equals(post.getStatusCode());
        return new BoardDtos.PostDetail(post.getPostId(), hidden ? null : post.getCategoryCode(),
                hidden ? null : post.getTitle(), hidden ? null : post.getContent(), post.getNickname(), post.getCreatedAt(), post.getUpdatedAt(), hidden, isMine(post.getUserId(), userId),
                commentViews(userId, postId));
    }

    // N-06-3 댓글 목록(오래된 순)
    public BoardDtos.CommentList comments(long userId, long postId) {
        requireLivePost(postId);
        return new BoardDtos.CommentList(commentViews(userId, postId));
    }

    // COMM-09 내가 쓴 댓글 한 쪽(최신순, 쪽 규칙은 글 목록과 같음). 삭제 댓글·삭제된 글의 댓글은 빼고, 숨김 댓글은 내용을 비운다.
    // 검색어는 보이는 댓글의 내용이나 보이는 글의 제목에서 찾고, category가 있으면 그 카테고리의 보이는 글에 쓴 댓글만 준다.
    public BoardDtos.MyCommentPage myComments(long userId, int page, int size, String keyword, String category) {
        int safePage = Math.max(page, 1);
        int safeSize = safeSize(size);
        String likePattern = toLikePattern(keyword);
        String categoryCode = blankToNull(category);
        int total = boardMapper.countMyComments(userId, likePattern, categoryCode);
        List<BoardDtos.MyComment> items = boardMapper
                .selectMyComments(userId, likePattern, categoryCode, (safePage - 1) * safeSize, safeSize).stream()
                .map(row -> {
                    boolean hidden = HIDDEN.equals(row.getStatusCode());
                    return new BoardDtos.MyComment(row.getCommentId(), row.getPostId(), row.getCategoryCode(),
                            row.getPostTitle(), row.getPostNickname(), hidden ? null : row.getContent(), row.getCreatedAt(), hidden);
                })
                .toList();
        return new BoardDtos.MyCommentPage(items, safePage, safeSize, total);
    }

    // N-06-2 글 작성 — 저장하고 글 기록(CREATE)을 남긴다.
    @Transactional
    public BoardDtos.PostCreated create(long userId, BoardDtos.PostWrite request) {
        LocalDateTime now = LocalDateTime.now(clock);
        PostRow row = new PostRow();
        row.setUserId(userId);
        row.setTitle(request.title().trim());
        row.setContent(request.content().trim());
        row.setCategoryCode(request.categoryCode() == null ? CATEGORY_FREE : request.categoryCode());
        row.setCreatedAt(now);
        boardMapper.insertPost(row);
        boardMapper.insertPostLog(row.getPostId(), ACTION_CREATE, ACTOR_USER, userId, null, VISIBLE, null, now);
        events.publishEvent(new LoungePostChangedEvent(row.getPostId()));
        return new BoardDtos.PostCreated(row.getPostId());
    }

    // N-06-5 내 글 수정 — 보이는 글만 고칠 수 있다(숨겨진 글은 수정 불가, C조 11/12 확정).
    @Transactional
    public void update(long userId, long postId, BoardDtos.PostWrite request) {
        PostRow post = requireLivePost(postId);
        requireOwner(post.getUserId(), userId, "글");
        LocalDateTime now = LocalDateTime.now(clock);
        String categoryCode = request.categoryCode() == null ? post.getCategoryCode() : request.categoryCode();
        if (!VISIBLE.equals(post.getStatusCode()) || boardMapper.updatePostContent(postId, categoryCode, request.title().trim(),
                request.content().trim(), now) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "POST_HIDDEN", "신고로 숨김 처리된 글은 수정할 수 없습니다.");
        }
        boardMapper.insertPostLog(postId, ACTION_UPDATE, ACTOR_USER, userId, VISIBLE, VISIBLE, null, now);
        events.publishEvent(new LoungePostChangedEvent(postId));
    }

    // N-06-6 내 글 삭제 — 행은 지우지 않고 상태만 DELETED로 바꾼다. 숨겨진 글은 지울 수 없다(11/25 결정, FP-280).
    @Transactional
    public void delete(long userId, long postId) {
        PostRow post = requireLivePost(postId);
        requireOwner(post.getUserId(), userId, "글");
        if (!VISIBLE.equals(post.getStatusCode())) {
            throw new ApiException(HttpStatus.CONFLICT, "POST_HIDDEN", "신고로 숨김 처리된 글은 삭제할 수 없습니다.");
        }
        boolean changed = contentStatus.change(POST, postId, VISIBLE, DELETED, ACTION_DELETE, ACTOR_USER, userId, null,
                LocalDateTime.now(clock));
        if (!changed) {
            throw new ApiException(HttpStatus.CONFLICT, "STATUS_CHANGED", "글 상태가 바뀌었습니다. 새로고침한 뒤 다시 시도해 주세요.");
        }
    }

    // N-06-3 댓글 작성. 숨겨진 글에는 댓글을 달 수 없다.
    @Transactional
    public BoardDtos.CommentCreated addComment(long userId, long postId, BoardDtos.CommentWrite request) {
        PostRow post = requireLivePost(postId);
        if (!VISIBLE.equals(post.getStatusCode())) {
            throw new ApiException(HttpStatus.CONFLICT, "POST_HIDDEN", "신고로 숨김 처리된 글에는 댓글을 달 수 없습니다.");
        }
        CommentRow row = new CommentRow();
        row.setPostId(postId);
        row.setUserId(userId);
        row.setContent(request.content().trim());
        row.setCreatedAt(LocalDateTime.now(clock));
        boardMapper.insertComment(row);
        if (post.getUserId() != null && !Objects.equals(post.getUserId(), userId)) {
            // D-23 글쓴이가 있고 본인 댓글이 아닐 때만 "글 제목 앞부분"을 넣어 새 댓글 알림을 보낸다(글쓴이가 NULL인 글은 알림 대상이 없다). 댓글이 나중에 숨김·삭제될 수 있어 댓글 내용·닉네임은 넣지 않는다.
            String excerpt = "「" + leadingText(post.getTitle(), 20) + "」에 새 댓글이 달렸어요.";
            notificationService.notifyQuietly(post.getUserId(), "COMMENT_NEW", "내 글에 새 댓글이 달렸어요", excerpt,
                    "/lounge?post=" + postId);
        }
        return new BoardDtos.CommentCreated(row.getCommentId());
    }

    // N-06 내 댓글 수정(COMM-10, FP-280) — 보이는 글의 보이는 내 댓글만 고칠 수 있다.
    // 확인한 뒤 그사이 글이 숨겨져도 고쳐지지 않게 UPDATE 조건에도 글 상태를 건다(동시 요청 대비, PR 리뷰).
    @Transactional
    public void updateComment(long userId, long postId, long commentId, BoardDtos.CommentWrite request) {
        requireEditableComment(userId, postId, commentId);
        if (boardMapper.updateCommentContent(commentId, request.content().trim(), LocalDateTime.now(clock)) == 0) {
            throw commentChanged();
        }
    }

    // N-06 내 댓글 삭제(COMM-11, FP-280) — 행은 지우지 않고 상태만 DELETED로 바꾼다. 수정과 같이 UPDATE 조건에 글 상태를 건다.
    @Transactional
    public void deleteComment(long userId, long postId, long commentId) {
        requireEditableComment(userId, postId, commentId);
        if (boardMapper.deleteMyComment(commentId, LocalDateTime.now(clock)) == 0) {
            throw commentChanged();
        }
    }

    // 검색어를 LIKE 조건으로 바꾼다. %·_·\는 글자 그대로 찾도록 \를 붙인다(XML의 ESCAPE '\'). 빈 검색어는 null
    static String toLikePattern(String keyword) {
        if (keyword == null || keyword.isBlank()) return null;
        String escaped = keyword.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }

    // 한 쪽 개수 — 1~50이 아니면 기본 10개
    private static int safeSize(int size) {
        return size < 1 || size > MAX_PAGE_SIZE ? DEFAULT_PAGE_SIZE : size;
    }

    private List<BoardDtos.Comment> commentViews(long userId, long postId) {
        return boardMapper.selectComments(postId).stream()
                .map(row -> {
                    boolean hidden = HIDDEN.equals(row.getStatusCode());
                    return new BoardDtos.Comment(row.getCommentId(), hidden ? null : row.getContent(), row.getNickname(),
                            row.getCreatedAt(), hidden, isMine(row.getUserId(), userId));
                })
                .toList();
    }

    private PostRow requireLivePost(long postId) {
        PostRow post = boardMapper.selectPost(postId);
        if (post == null || DELETED.equals(post.getStatusCode())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "POST_NOT_FOUND", "글을 찾을 수 없습니다.");
        }
        return post;
    }

    // 고치거나 지울 수 있는 내 댓글인지 확인한다. 그 글의 댓글이 아니면 없는 댓글로 보고, 글이나 댓글이 숨겨져 있으면 막는다.
    private void requireEditableComment(long userId, long postId, long commentId) {
        PostRow post = requireLivePost(postId);
        CommentRow comment = boardMapper.selectComment(commentId);
        if (comment == null || !Objects.equals(comment.getPostId(), postId) || DELETED.equals(comment.getStatusCode())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COMMENT_NOT_FOUND", "댓글을 찾을 수 없습니다.");
        }
        requireOwner(comment.getUserId(), userId, "댓글");
        if (!VISIBLE.equals(post.getStatusCode())) {
            throw new ApiException(HttpStatus.CONFLICT, "POST_HIDDEN", "신고로 숨김 처리된 글의 댓글은 고치거나 지울 수 없습니다.");
        }
        if (!VISIBLE.equals(comment.getStatusCode())) {
            throw new ApiException(HttpStatus.CONFLICT, "COMMENT_HIDDEN", "신고로 숨김 처리된 댓글은 고치거나 지울 수 없습니다.");
        }
    }

    private static ApiException commentChanged() {
        return new ApiException(HttpStatus.CONFLICT, "STATUS_CHANGED", "댓글 상태가 바뀌었습니다. 새로고침한 뒤 다시 시도해 주세요.");
    }

    // 작성자 본인이 아니면 403. kind는 오류 문구에 쓸 '글' 또는 '댓글'
    private static void requireOwner(Long ownerUserId, long userId, String kind) {
        if (!isMine(ownerUserId, userId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_OWNER", "내가 쓴 " + kind + "만 고치거나 지울 수 있습니다.");
        }
    }

    private static boolean isMine(Long ownerUserId, long userId) {
        return Objects.equals(ownerUserId, userId);
    }

    // D-23 알림 미리보기용 — 줄바꿈을 공백으로 바꾸고 앞에서 max 글자(코드 포인트)까지만 남기며, 잘리면 "…"를 붙인다.
    private static String leadingText(String text, int max) {
        String oneLine = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        int count = oneLine.codePointCount(0, oneLine.length());
        if (count <= max) return oneLine;
        return oneLine.substring(0, oneLine.offsetByCodePoints(0, max)) + "…";
    }
}
