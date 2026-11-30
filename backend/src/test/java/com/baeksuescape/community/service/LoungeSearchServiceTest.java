package com.baeksuescape.community.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.baeksuescape.community.dto.PostRow;
import com.baeksuescape.global.search.SearchClient;
import com.baeksuescape.global.search.SearchProperties;
import com.baeksuescape.global.search.SearchUnavailableException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * FP-306 라운지 검색 질의·응답 테스트 — 보이는 글만·내 글·카테고리 거르기, 관련도순 점수(낱말 하나 / 모두 / 그대로 이어짐),
 * 응답에서 글 번호·건수 꺼내기, 색인 문서 모양을 본다. 실제 Elasticsearch 없이 질의 JSON과 응답 Map만 다룬다.
 */
class LoungeSearchServiceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private JsonNode query(String keyword, Long owner, String category) {
        return JSON.valueToTree(LoungeSearchService.query(keyword, owner, category, 20, 10));
    }

    @Test
    @DisplayName("보이는 글만 찾고, 조건이 없으면 거르기는 VISIBLE 하나뿐이다")
    void visibleOnly() {
        JsonNode filters = query("대출", null, null).path("query").path("bool").path("filter");

        assertThat(filters).hasSize(1);
        assertThat(filters.get(0).path("term").path("statusCode").asText()).isEqualTo("VISIBLE");
    }

    @Test
    @DisplayName("내 글·카테고리는 점수에 영향 없는 거르기(filter)로 넣는다")
    void ownerAndCategoryFilters() {
        JsonNode filters = query("대출", 7L, "LOAN").path("query").path("bool").path("filter");

        assertThat(filters).hasSize(3);
        assertThat(filters.get(1).path("term").path("categoryCode").asText()).isEqualTo("LOAN");
        assertThat(filters.get(2).path("term").path("userId").asLong()).isEqualTo(7L);
    }

    @Test
    @DisplayName("낱말이 하나라도 있으면 찾고, 모두 있거나 그대로 이어지면 점수를 더한다(제목 2배)")
    void relevance() {
        JsonNode bool = query("대출 금리", null, null).path("query").path("bool");
        JsonNode any = bool.path("must").get(0).path("multi_match");
        JsonNode all = bool.path("should").get(0).path("multi_match");
        JsonNode phrase = bool.path("should").get(1).path("multi_match");

        assertThat(any.path("operator").asText()).isEqualTo("or");
        assertThat(any.path("fields").get(0).asText()).isEqualTo("title^2");
        assertThat(all.path("operator").asText()).isEqualTo("and");
        // 제목·본문에 나뉘어 있어도 "모두 있음"으로 본다
        assertThat(all.path("type").asText()).isEqualTo("cross_fields");
        assertThat(all.path("boost").asDouble()).isEqualTo(2.0);
        assertThat(phrase.path("type").asText()).isEqualTo("phrase");
        assertThat(phrase.path("boost").asDouble()).isEqualTo(3.0);
        assertThat(any.path("query").asText()).isEqualTo("대출 금리");
    }

    @Test
    @DisplayName("쪽·정렬: from·size를 넘기고, 관련도 → 최신순 → 글 번호 순이며 건수는 끝까지 센다")
    void pagingAndSort() {
        JsonNode query = query("대출", null, null);

        assertThat(query.path("from").asInt()).isEqualTo(20);
        assertThat(query.path("size").asInt()).isEqualTo(10);
        assertThat(query.path("track_total_hits").asBoolean()).isTrue();
        assertThat(query.path("sort").get(0).asText()).isEqualTo("_score");
        assertThat(query.path("sort").get(1).path("createdAt").asText()).isEqualTo("desc");
        assertThat(query.path("sort").get(2).path("postId").asText()).isEqualTo("desc");
    }

    @Test
    @DisplayName("응답에서 ES 순서대로 글 번호와 전체 건수를 꺼낸다")
    void hits() {
        Map<String, Object> body = Map.of("hits", Map.of(
                "total", Map.of("value", 23, "relation", "eq"),
                "hits", List.of(Map.of("_id", "12", "_score", 3.1), Map.of("_id", "4", "_score", 1.2))));

        LoungeSearchService.SearchHits hits = LoungeSearchService.hits(body);

        assertThat(hits.postIds()).containsExactly(12L, 4L);
        assertThat(hits.total()).isEqualTo(23);
    }

    @Test
    @DisplayName("응답 모양이 다르거나 글 번호가 숫자가 아니면 SearchUnavailableException")
    void badResponse() {
        assertThatThrownBy(() -> LoungeSearchService.hits(Map.of("took", 1))).isInstanceOf(SearchUnavailableException.class);
        Map<String, Object> notNumber = Map.of("hits", Map.of("total", Map.of("value", 1), "hits", List.of(Map.of("_id", "abc"))));
        assertThatThrownBy(() -> LoungeSearchService.hits(notNumber)).isInstanceOf(SearchUnavailableException.class);
    }

    @Test
    @DisplayName("search는 lounge_posts 색인에 질의를 보낸다. enabled는 설정 값을 따른다")
    void searchUsesIndex() {
        SearchClient client = mock(SearchClient.class);
        SearchProperties properties = new SearchProperties();
        LoungeSearchService service = new LoungeSearchService(properties, client);
        when(client.search(eq("lounge_posts"), eq(LoungeSearchService.query("적금", null, null, 0, 10))))
                .thenReturn(Map.of("hits", Map.of("total", Map.of("value", 1), "hits", List.of(Map.of("_id", "3")))));

        assertThat(service.search("적금", null, null, 0, 10).postIds()).containsExactly(3L);
        assertThat(service.enabled()).isFalse();
        properties.setEnabled(true);
        assertThat(service.enabled()).isTrue();
    }

    @Test
    @DisplayName("색인 문서는 매핑의 필드 7개이고 작성 시각은 ISO 글자다")
    void document() {
        PostRow row = new PostRow();
        row.setPostId(5L);
        row.setUserId(7L);
        row.setTitle("DSR 질문");
        row.setContent("대출이 어렵나요");
        row.setCategoryCode("LOAN");
        row.setStatusCode("VISIBLE");
        row.setCreatedAt(LocalDateTime.of(2026, 11, 28, 9, 30));

        Map<String, Object> document = LoungeSearchService.document(row);

        assertThat(document).containsOnlyKeys("postId", "title", "content", "categoryCode", "statusCode", "userId", "createdAt");
        assertThat(document.get("createdAt")).isEqualTo("2026-11-28T09:30");
        assertThat(document.get("title")).isEqualTo("DSR 질문");
    }

    @Test
    @DisplayName("검색에 색인을 쓰려면 설정이 켜져 있고 색인이 준비돼야 한다(PR #200 리뷰)")
    void searchableNeedsEnabledAndReady() {
        SearchProperties properties = new SearchProperties();
        LoungeSearchService service = new LoungeSearchService(properties, mock(SearchClient.class));

        service.markReady(true);
        assertThat(service.searchable()).isFalse();
        properties.setEnabled(true);
        assertThat(service.searchable()).isTrue();
        service.markReady(false);
        assertThat(service.searchable()).isFalse();
    }
}
