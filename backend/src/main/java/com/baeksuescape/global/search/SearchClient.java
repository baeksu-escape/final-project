package com.baeksuescape.global.search;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * FP-305 Elasticsearch REST API 호출 — Spring에 원래 있는 RestClient를 쓴다(새 라이브러리 없음, OpenAiClient와 같은 방식).
 * 서버 버전 확인, 색인 만들기·지우기, 문서 넣기·지우기·한꺼번에 넣기(FP-306), 검색(FP-306)을 맡는다.
 * 실패는 모두 SearchUnavailableException 하나로 바꾸고, 로그에는 색인 이름·상태 코드·실패 종류만 남긴다(글 내용은 남기지 않는다).
 */
@Component
public class SearchClient {

    private static final Logger log = LoggerFactory.getLogger(SearchClient.class);
    // _bulk는 한 줄에 JSON 하나씩인 형식(NDJSON)으로 보낸다. charset을 적지 않으면 글자가 ISO-8859-1로 나가 한글이 '?'가 된다.
    private static final MediaType NDJSON = new MediaType("application", "x-ndjson", StandardCharsets.UTF_8);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient restClient;

    public SearchClient(SearchProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.getConnectTimeoutMillis());
        factory.setReadTimeout(properties.getReadTimeoutMillis());
        RestClient built = null;
        try {
            built = RestClient.builder()
                    .baseUrl(properties.resolvedUrl())
                    .requestFactory(factory)
                    .build();
        } catch (IllegalArgumentException e) {
            // 주소가 잘못돼도 서버 시작은 멈추지 않는다. 부를 때마다 실패로 끝나 기존 검색으로 간다(PR #200 리뷰)
            log.warn("avenue.search.url 주소가 잘못돼 Elasticsearch를 쓸 수 없습니다(elasticsearch/README.md).");
        }
        this.restClient = built;
    }

    // 주소가 잘못돼 만들지 못했으면 IllegalArgumentException — 각 호출의 catch가 SearchUnavailableException으로 바꾼다
    private RestClient rest() {
        if (restClient == null) {
            throw new IllegalArgumentException("avenue.search.url 주소가 잘못됐습니다.");
        }
        return restClient;
    }

    /** GET / — 서버 버전(예: 8.10.4). 응답 모양이 다르면 실패로 본다. */
    @SuppressWarnings("unchecked")
    public String serverVersion() {
        Map<String, Object> body;
        try {
            body = rest().get().uri("/").retrieve().body(Map.class);
        } catch (RestClientException | IllegalArgumentException e) {
            throw failed("서버 확인", e);
        }
        if (body == null || !(body.get("version") instanceof Map<?, ?> version) || !(version.get("number") instanceof String number)) {
            throw new SearchUnavailableException("Elasticsearch 응답에 버전이 없습니다.");
        }
        return number;
    }

    /** HEAD /{index} — 있으면 true, 404면 false. */
    public boolean indexExists(String index) {
        try {
            rest().head().uri("/{index}", index).retrieve().toBodilessEntity();
            return true;
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                return false;
            }
            throw failed("색인 확인 " + index, e);
        } catch (RestClientException | IllegalArgumentException e) {
            throw failed("색인 확인 " + index, e);
        }
    }

    /** PUT /{index} — 설정·매핑 JSON(resources/search/*.json)으로 색인을 만든다. */
    public void createIndex(String index, String settingsJson) {
        try {
            rest().put()
                    .uri("/{index}", index)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(settingsJson)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException | IllegalArgumentException e) {
            throw failed("색인 만들기 " + index, e);
        }
    }

    /** DELETE /{index} — 색인을 통째로 지운다(다시 만들기 전). 없으면(404) 그대로 성공으로 본다. */
    public void deleteIndex(String index) {
        try {
            rest().delete().uri("/{index}", index).retrieve().toBodilessEntity();
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() != HttpStatus.NOT_FOUND.value()) {
                throw failed("색인 지우기 " + index, e);
            }
        } catch (RestClientException | IllegalArgumentException e) {
            throw failed("색인 지우기 " + index, e);
        }
    }

    /** PUT /{index}/_doc/{id} — 문서 하나를 넣거나 덮어쓴다. 바로 검색되도록 반영될 때까지 기다린다(refresh=wait_for). */
    public void indexDocument(String index, String id, Map<String, Object> document) {
        try {
            rest().put()
                    .uri("/{index}/_doc/{id}?refresh=wait_for", index, id)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(document)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException | IllegalArgumentException e) {
            throw failed("문서 넣기 " + index, e);
        }
    }

    /** DELETE /{index}/_doc/{id} — 문서 하나를 지운다. 원래 없으면(404) 그대로 성공으로 본다. */
    public void deleteDocument(String index, String id) {
        try {
            rest().delete().uri("/{index}/_doc/{id}?refresh=wait_for", index, id).retrieve().toBodilessEntity();
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() != HttpStatus.NOT_FOUND.value()) {
                throw failed("문서 지우기 " + index, e);
            }
        } catch (RestClientException | IllegalArgumentException e) {
            throw failed("문서 지우기 " + index, e);
        }
    }

    /**
     * POST /_bulk — 문서 여러 개를 한 번에 넣는다(키 = 문서 id). 끝나면 바로 검색되게 refresh=true.
     * 응답의 errors가 true면(문서 하나라도 실패) 실패로 본다.
     */
    @SuppressWarnings("unchecked")
    public void bulkIndex(String index, Map<String, Map<String, Object>> documents) {
        if (documents.isEmpty()) {
            return;
        }
        StringBuilder lines = new StringBuilder();
        try {
            for (Map.Entry<String, Map<String, Object>> entry : documents.entrySet()) {
                lines.append(JSON.writeValueAsString(Map.of("index", Map.of("_index", index, "_id", entry.getKey())))).append('\n');
                lines.append(JSON.writeValueAsString(entry.getValue())).append('\n');
            }
        } catch (JsonProcessingException e) {
            throw new SearchUnavailableException("Elasticsearch 한꺼번에 넣기 요청을 만들지 못했습니다.");
        }
        Map<String, Object> body;
        try {
            body = rest().post()
                    .uri("/_bulk?refresh=true")
                    .contentType(NDJSON)
                    .body(lines.toString())
                    .retrieve()
                    .body(Map.class);
        } catch (RestClientException | IllegalArgumentException e) {
            throw failed("한꺼번에 넣기 " + index, e);
        }
        if (body == null || Boolean.TRUE.equals(body.get("errors"))) {
            log.warn("Elasticsearch 한꺼번에 넣기 {} 일부 실패", index);
            throw new SearchUnavailableException("Elasticsearch 한꺼번에 넣기에 실패했습니다.");
        }
    }

    /** POST /{index}/_search — 질의(Map)를 보내고 응답을 Map으로 그대로 돌려준다. 꺼내는 일은 부르는 쪽이 한다. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> search(String index, Map<String, Object> query) {
        Map<String, Object> body;
        try {
            body = rest().post()
                    .uri("/{index}/_search", index)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(query)
                    .retrieve()
                    .body(Map.class);
        } catch (RestClientException | IllegalArgumentException e) {
            throw failed("검색 " + index, e);
        }
        if (body == null) {
            throw new SearchUnavailableException("Elasticsearch 검색 응답이 비어 있습니다.");
        }
        return body;
    }

    // IllegalArgumentException은 주소가 잘못돼 요청을 만들지 못한 경우다(검색 서버 실패와 같이 다룬다)
    private static SearchUnavailableException failed(String action, RuntimeException e) {
        if (e instanceof RestClientResponseException response) {
            log.warn("Elasticsearch {} 거절 status={}", action, response.getStatusCode().value());
        } else {
            log.warn("Elasticsearch {} 실패 type={}", action, e.getClass().getSimpleName());
        }
        return new SearchUnavailableException("Elasticsearch " + action + "에 실패했습니다.");
    }
}
