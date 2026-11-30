package com.baeksuescape.community.service;

import static com.baeksuescape.community.service.CommunityCodes.VISIBLE;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.baeksuescape.community.dto.PostRow;
import com.baeksuescape.global.search.SearchClient;
import com.baeksuescape.global.search.SearchProperties;
import com.baeksuescape.global.search.SearchUnavailableException;

/**
 * FP-306 N-06-1 신용 라운지 글 검색(Elasticsearch, 2차 FP-304) — 질의를 만들고 응답에서 글 번호와 전체 건수만 꺼낸다.
 * 화면에 보일 값(작성자 닉네임·댓글 수 등)은 BoardService가 그 번호로 DB에서 읽는다(DB가 원본).
 * 결과는 관련도순(11/28 동주 결정): 낱말이 하나라도 있으면 찾고, 모두 있으면·그대로 이어지면·제목에 있으면 위로.
 */
@Service
public class LoungeSearchService {

    // 제목에 나온 낱말을 본문보다 2배로 친다
    static final List<String> FIELDS = List.of("title^2", "content");
    // 낱말이 모두 들어간 글, 낱말이 그대로 이어진 글에 더하는 점수 배율
    static final double ALL_WORDS_BOOST = 2;
    static final double PHRASE_BOOST = 3;

    private final SearchProperties properties;
    private final SearchClient client;
    // 색인이 DB와 맞는지. 서버를 켤 때 다시 만들기가 끝까지 성공해야 true, 글 반영이 한 번이라도 실패하면 false(LoungeSearchIndexer가 바꾼다)
    private volatile boolean ready;

    public LoungeSearchService(SearchProperties properties, SearchClient client) {
        this.properties = properties;
        this.client = client;
    }

    /** 검색 결과 한 쪽: ES가 매긴 순서대로의 글 번호와 조건에 맞는 전체 건수 */
    public record SearchHits(List<Long> postIds, long total) {
    }

    /** 설정(avenue.search.enabled)이 켜져 있으면 true. 꺼져 있으면 라운지 검색은 기존 Oracle LIKE다. */
    public boolean enabled() {
        return properties.isEnabled();
    }

    /** 검색에 Elasticsearch를 써도 되는지 — 켜져 있고 색인이 준비됐을 때만 true. 아니면 기존 Oracle 검색이다(PR #200 리뷰 반영). */
    public boolean searchable() {
        return enabled() && ready;
    }

    // 색인 준비 상태를 바꾼다. 같은 패키지의 LoungeSearchIndexer만 부른다.
    void markReady(boolean value) {
        this.ready = value;
    }

    /**
     * 보이는 글 중 검색어에 맞는 글 한 쪽. ownerUserId가 있으면 그 회원 글만(내 글), category가 있으면 그 카테고리만.
     * 실패하면 SearchUnavailableException — 부르는 쪽이 기존 검색으로 대신한다.
     */
    public SearchHits search(String keyword, Long ownerUserId, String category, int offset, int limit) {
        return hits(client.search(LoungeSearchIndex.INDEX_NAME, query(keyword, ownerUserId, category, offset, limit)));
    }

    // 검색 질의(ES Query DSL). 거르기(filter)는 점수에 영향이 없고, should는 맞으면 점수만 더한다.
    static Map<String, Object> query(String keyword, Long ownerUserId, String category, int offset, int limit) {
        List<Object> filters = new ArrayList<>();
        filters.add(Map.of("term", Map.of("statusCode", VISIBLE)));
        if (category != null) {
            filters.add(Map.of("term", Map.of("categoryCode", category)));
        }
        if (ownerUserId != null) {
            filters.add(Map.of("term", Map.of("userId", ownerUserId)));
        }
        Map<String, Object> anyWord = Map.of("multi_match", Map.of("query", keyword, "fields", FIELDS, "operator", "or"));
        // cross_fields: 제목·본문을 한 칸처럼 보고 낱말이 모두 있는지 본다(제목에 "대출", 본문에 "금리"여도 가산점, PR 리뷰 반영)
        Map<String, Object> allWords = Map.of("multi_match", Map.of("query", keyword, "fields", FIELDS, "type", "cross_fields",
                "operator", "and", "boost", ALL_WORDS_BOOST));
        Map<String, Object> phrase = Map.of("multi_match",
                Map.of("query", keyword, "fields", FIELDS, "type", "phrase", "boost", PHRASE_BOOST));

        Map<String, Object> bool = new LinkedHashMap<>();
        bool.put("filter", filters);
        bool.put("must", List.of(anyWord));
        bool.put("should", List.of(allWords, phrase));

        Map<String, Object> query = new LinkedHashMap<>();
        query.put("from", offset);
        query.put("size", limit);
        query.put("track_total_hits", true);
        query.put("_source", false);
        query.put("query", Map.of("bool", bool));
        // 관련도가 같으면 지금 목록처럼 최신순, 그다음 글 번호순
        query.put("sort", List.of("_score", Map.of("createdAt", "desc"), Map.of("postId", "desc")));
        return query;
    }

    // 응답 hits.total.value와 hits.hits[]._id(글 번호)를 꺼낸다. 모양이 다르면 실패로 본다.
    static SearchHits hits(Map<String, Object> body) {
        if (!(body.get("hits") instanceof Map<?, ?> hits) || !(hits.get("total") instanceof Map<?, ?> total)
                || !(total.get("value") instanceof Number count) || !(hits.get("hits") instanceof List<?> rows)) {
            throw new SearchUnavailableException("Elasticsearch 검색 응답 모양이 다릅니다.");
        }
        List<Long> postIds = new ArrayList<>();
        for (Object row : rows) {
            if (!(row instanceof Map<?, ?> hit) || !(hit.get("_id") instanceof String id)) {
                throw new SearchUnavailableException("Elasticsearch 검색 결과에 글 번호가 없습니다.");
            }
            try {
                postIds.add(Long.valueOf(id));
            } catch (NumberFormatException e) {
                throw new SearchUnavailableException("Elasticsearch 검색 결과의 글 번호가 숫자가 아닙니다.");
            }
        }
        return new SearchHits(postIds, count.longValue());
    }

    // 색인에 넣는 글 한 건(lounge-posts.json 매핑과 같은 필드). 문서 번호(_id)는 글 번호다.
    static Map<String, Object> document(PostRow row) {
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("postId", row.getPostId());
        document.put("title", row.getTitle());
        document.put("content", row.getContent());
        document.put("categoryCode", row.getCategoryCode());
        document.put("statusCode", row.getStatusCode());
        document.put("userId", row.getUserId());
        document.put("createdAt", row.getCreatedAt() == null ? null : row.getCreatedAt().toString());
        return document;
    }
}
