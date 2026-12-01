package com.baeksuescape.community.service;

import static com.baeksuescape.community.service.CommunityCodes.VISIBLE;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.baeksuescape.community.dto.PostRow;
import com.baeksuescape.community.mapper.BoardMapper;
import com.baeksuescape.global.search.SearchClient;
import com.baeksuescape.global.search.SearchIndexDefinition;

/**
 * FP-306 신용 라운지 검색 색인 동기화(2차 FP-304). 설정이 꺼져 있으면 아무것도 하지 않는다.
 * - 글이 바뀌면(작성·수정·삭제·숨김·복구) 커밋 뒤에 DB에서 그 글을 다시 읽어, 보이는 글이면 색인에 넣고 아니면 지운다.
 * - 서버를 켤 때 색인을 지우고 DB의 보이는 글로 다시 만든다(DB가 원본이라 꺼진 동안 틀어진 색인도 맞춰진다).
 * - 다시 만들기가 끝까지 성공해야 검색에 색인을 쓴다. 다시 만들기나 글 반영이 실패하면 서버를 다시 켤 때까지 기존 검색이다.
 * Elasticsearch나 DB 조회가 실패해도 글 저장·서버 시작은 그대로 성공하고 경고만 남긴다.
 */
@Component
public class LoungeSearchIndexer {

    private static final Logger log = LoggerFactory.getLogger(LoungeSearchIndexer.class);

    private final LoungeSearchService search;
    private final SearchClient client;
    private final BoardMapper boardMapper;
    private final SearchIndexDefinition definition;
    private boolean rebuilding;
    private final Set<Long> changedWhileRebuilding = new LinkedHashSet<>();

    public LoungeSearchIndexer(LoungeSearchService search, SearchClient client, BoardMapper boardMapper) {
        this.search = search;
        this.client = client;
        this.boardMapper = boardMapper;
        this.definition = new LoungeSearchIndex().loungePostsIndex();
    }

    // 글 한 건을 DB와 같게 맞춘다. 롤백된 변경이 색인에 들어가지 않게 커밋 뒤에 한다.
    // 다시 만드는 중이면 번호만 적어 두고(끝난 뒤 맞춘다), 색인이 준비 안 됐으면 건너뛴다(다음에 서버를 켤 때 새로 만든다).
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onPostChanged(LoungePostChangedEvent event) {
        if (!search.enabled() || deferIfRebuilding(event.postId()) || !search.searchable()) {
            return;
        }
        if (!syncPost(event.postId())) {
            search.markReady(false);
        }
    }

    // 서버가 다 켜진 뒤 전체 다시 만들기. 공통 색인 준비(SearchIndexInitializer)와의 순서는 정해져 있지 않지만(둘 다 순서 없음과 같은 값),
    // rebuild()가 색인을 지우고 정의 파일로 직접 다시 만들어서 어느 쪽이 먼저 돌아도 결과가 같다.
    // 끝까지 성공해야 검색에 색인을 쓰고(준비됨), 그동안 바뀐 글은 다시 맞춘다. 실패하면 서버를 다시 켤 때까지 기존 검색이다.
    @EventListener(ApplicationReadyEvent.class)
    @Order(Ordered.LOWEST_PRECEDENCE)
    public void onReady() {
        if (!search.enabled()) {
            return;
        }
        search.markReady(false);
        startRebuilding();
        int count;
        try {
            count = rebuild();
        } catch (RuntimeException e) {
            finishRebuilding();
            // ES·DB·설정 파일 어느 쪽이 실패해도 서버 시작은 멈추지 않는다
            // 색인 이름을 넣어 성공 로그와 같은 낱말(lounge_posts)로 찾을 수 있게 한다(elasticsearch/README.md 6장)
            log.warn("라운지 검색 색인 {}을(를) 다시 만들지 못했습니다({}). 라운지 검색은 기존 방식으로 동작합니다(elasticsearch/README.md).",
                    LoungeSearchIndex.INDEX_NAME, e.getClass().getSimpleName());
            return;
        }
        // 준비됨을 먼저 켜야 그 뒤의 변경은 바로 맞추고, 그 전의 변경은 아래에서 맞춰 빠지는 글이 없다
        search.markReady(true);
        for (Long postId : finishRebuilding()) {
            if (!syncPost(postId)) {
                search.markReady(false);
            }
        }
        log.info("라운지 검색 색인 {}을(를) 다시 만들었습니다. 글 {}건", LoungeSearchIndex.INDEX_NAME, count);
    }

    // 글 한 건을 DB에서 다시 읽어 보이는 글이면 넣고 아니면 지운다. 실패하면 경고만 남기고 false.
    boolean syncPost(long postId) {
        String id = String.valueOf(postId);
        try {
            PostRow post = boardMapper.selectPost(postId);
            if (post != null && VISIBLE.equals(post.getStatusCode())) {
                client.indexDocument(LoungeSearchIndex.INDEX_NAME, id, LoungeSearchService.document(post));
            } else {
                client.deleteDocument(LoungeSearchIndex.INDEX_NAME, id);
            }
            return true;
        } catch (RuntimeException e) {
            // ES뿐 아니라 DB 오류도 여기서 멈춘다. 커밋 뒤 처리의 예외가 밖으로 나가면 이미 저장된 글이 화면에는 오류로 보인다.
            log.warn("라운지 글 {} 검색 색인 {}을(를) 맞추지 못했습니다({}). 서버를 다시 켤 때까지 라운지 검색은 기존 방식으로 동작합니다.", id,
                    LoungeSearchIndex.INDEX_NAME, e.getClass().getSimpleName());
            return false;
        }
    }

    // 다시 만드는 중 표시와 그동안 바뀐 글 번호. 글 저장 요청과 동시에 불리므로 이 세 메서드로만 다룬다.
    private synchronized void startRebuilding() {
        rebuilding = true;
        changedWhileRebuilding.clear();
    }

    private synchronized boolean deferIfRebuilding(long postId) {
        if (rebuilding) {
            changedWhileRebuilding.add(postId);
        }
        return rebuilding;
    }

    private synchronized List<Long> finishRebuilding() {
        rebuilding = false;
        List<Long> postIds = List.copyOf(changedWhileRebuilding);
        changedWhileRebuilding.clear();
        return postIds;
    }

    // 색인 지우기 → 정의 파일로 다시 만들기 → 보이는 글 전부 한꺼번에 넣기. 넣은 글 수를 돌려준다.
    int rebuild() {
        List<PostRow> posts = boardMapper.selectVisiblePostsForSearch();
        client.deleteIndex(LoungeSearchIndex.INDEX_NAME);
        client.createIndex(LoungeSearchIndex.INDEX_NAME, definition.readJson());
        Map<String, Map<String, Object>> documents = new LinkedHashMap<>();
        for (PostRow post : posts) {
            documents.put(String.valueOf(post.getPostId()), LoungeSearchService.document(post));
        }
        client.bulkIndex(LoungeSearchIndex.INDEX_NAME, documents);
        return documents.size();
    }
}
