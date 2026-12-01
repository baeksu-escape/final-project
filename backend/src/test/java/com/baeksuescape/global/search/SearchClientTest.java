package com.baeksuescape.global.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * FP-305 SearchClient 호출 테스트 — JDK에 들어 있는 HttpServer로 Elasticsearch 응답을 흉내 낸다(실제 ES 없이, OpenAiClientTest와 같은 방식).
 * 버전 읽기, 색인 있음·없음, 색인 만들기 요청, 4xx·5xx·연결 실패·모양이 다른 응답이면 SearchUnavailableException을 본다.
 */
class SearchClientTest {

    private HttpServer server;
    private final AtomicInteger status = new AtomicInteger(200);
    private final AtomicReference<String> body = new AtomicReference<>("{}");
    private final AtomicReference<String> receivedMethod = new AtomicReference<>();
    private final AtomicReference<String> receivedPath = new AtomicReference<>();
    private final AtomicReference<String> receivedQuery = new AtomicReference<>();
    private final AtomicReference<String> receivedType = new AtomicReference<>();
    private final AtomicReference<String> receivedBody = new AtomicReference<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            receivedMethod.set(exchange.getRequestMethod());
            receivedPath.set(exchange.getRequestURI().getPath());
            receivedQuery.set(exchange.getRequestURI().getQuery());
            receivedType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            receivedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            if ("HEAD".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(status.get(), -1);
                exchange.close();
                return;
            }
            byte[] bytes = body.get().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status.get(), bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private SearchClient client() {
        SearchProperties properties = new SearchProperties();
        properties.setUrl("http://localhost:" + server.getAddress().getPort() + "/");
        return new SearchClient(properties);
    }

    @Test
    @DisplayName("GET / 응답의 version.number를 돌려준다")
    void serverVersion() {
        body.set("{\"name\":\"dev\",\"version\":{\"number\":\"8.10.4\"},\"tagline\":\"You Know, for Search\"}");

        assertEquals("8.10.4", client().serverVersion());
        assertEquals("GET", receivedMethod.get());
        assertEquals("/", receivedPath.get());
    }

    @Test
    @DisplayName("응답에 버전이 없으면 SearchUnavailableException")
    void serverVersionWithoutVersion() {
        body.set("{\"name\":\"not-elasticsearch\"}");

        assertThrows(SearchUnavailableException.class, () -> client().serverVersion());
    }

    @Test
    @DisplayName("HEAD /{색인}이 200이면 있음, 404면 없음")
    void indexExists() {
        status.set(200);
        assertTrue(client().indexExists("lounge_posts"));
        assertEquals("HEAD", receivedMethod.get());
        assertEquals("/lounge_posts", receivedPath.get());

        status.set(404);
        assertFalse(client().indexExists("lounge_posts"));
    }

    @Test
    @DisplayName("색인 확인이 404 말고 다른 오류(500)면 SearchUnavailableException")
    void indexExistsServerError() {
        status.set(500);

        assertThrows(SearchUnavailableException.class, () -> client().indexExists("lounge_posts"));
    }

    @Test
    @DisplayName("색인 만들기는 PUT /{색인}에 설정 JSON을 그대로 보낸다")
    void createIndex() {
        body.set("{\"acknowledged\":true,\"index\":\"lounge_posts\"}");
        String settings = "{\"settings\":{\"number_of_shards\":1}}";

        client().createIndex("lounge_posts", settings);

        assertEquals("PUT", receivedMethod.get());
        assertEquals("/lounge_posts", receivedPath.get());
        assertTrue(receivedType.get().startsWith("application/json"), receivedType.get());
        assertEquals(settings, receivedBody.get());
    }

    @Test
    @DisplayName("색인 만들기가 400(설정 오류·nori 미설치 등)이면 SearchUnavailableException")
    void createIndexRejected() {
        status.set(400);
        body.set("{\"error\":{\"type\":\"illegal_argument_exception\"}}");

        assertThrows(SearchUnavailableException.class, () -> client().createIndex("lounge_posts", "{}"));
    }

    @Test
    @DisplayName("서버가 꺼져 있으면(연결 실패) SearchUnavailableException")
    void connectionRefused() {
        SearchClient client = client();
        server.stop(0);

        assertThrows(SearchUnavailableException.class, client::serverVersion);
        assertThrows(SearchUnavailableException.class, () -> client.indexExists("lounge_posts"));
    }

    @Test
    @DisplayName("주소가 비어 있으면 http://localhost:9200, 끝의 /는 뗀다")
    void resolvedUrl() {
        SearchProperties properties = new SearchProperties();
        assertEquals("http://localhost:9200", properties.resolvedUrl());
        properties.setUrl(" http://es:9200/ ");
        assertEquals("http://es:9200", properties.resolvedUrl());
        assertFalse(properties.isEnabled());
    }

    @Test
    @DisplayName("http:// 없이 적은 주소는 붙여 준다(PR #200 리뷰)")
    void resolvedUrlWithoutScheme() {
        SearchProperties properties = new SearchProperties();
        properties.setUrl("127.0.0.1:9200");
        assertEquals("http://127.0.0.1:9200", properties.resolvedUrl());
    }

    @Test
    @DisplayName("요청을 만들 수 없는 주소도 SearchUnavailableException — 서버 시작·검색이 기존 방식으로 간다")
    void malformedUrl() {
        SearchProperties properties = new SearchProperties();
        properties.setUrl("http://[::1:9200");
        SearchClient client = new SearchClient(properties);

        assertThrows(SearchUnavailableException.class, client::serverVersion);
        assertThrows(SearchUnavailableException.class, () -> client.search("lounge_posts", java.util.Map.of()));
    }

    // ---- FP-306 ----

    @Test
    @DisplayName("문서 넣기는 PUT /{색인}/_doc/{id}?refresh=wait_for로 JSON을 보낸다")
    void indexDocument() {
        body.set("{\"result\":\"created\"}");

        client().indexDocument("lounge_posts", "5", java.util.Map.of("title", "대출 질문"));

        assertEquals("PUT", receivedMethod.get());
        assertEquals("/lounge_posts/_doc/5", receivedPath.get());
        assertEquals("refresh=wait_for", receivedQuery.get());
        assertTrue(receivedBody.get().contains("\"title\":\"대출 질문\""), receivedBody.get());
    }

    @Test
    @DisplayName("문서·색인 지우기는 DELETE이고, 원래 없으면(404) 성공으로 본다")
    void deleteDocumentAndIndex() {
        client().deleteDocument("lounge_posts", "5");
        assertEquals("DELETE", receivedMethod.get());
        assertEquals("/lounge_posts/_doc/5", receivedPath.get());

        status.set(404);
        client().deleteDocument("lounge_posts", "5");
        client().deleteIndex("lounge_posts");
        assertEquals("/lounge_posts", receivedPath.get());

        status.set(500);
        assertThrows(SearchUnavailableException.class, () -> client().deleteDocument("lounge_posts", "5"));
        assertThrows(SearchUnavailableException.class, () -> client().deleteIndex("lounge_posts"));
    }

    @Test
    @DisplayName("한꺼번에 넣기는 /_bulk에 한 줄 JSON(NDJSON)으로 보낸다: 동작 줄 + 문서 줄")
    void bulkIndex() {
        body.set("{\"errors\":false,\"items\":[]}");
        java.util.Map<String, java.util.Map<String, Object>> documents = new java.util.LinkedHashMap<>();
        // 한글이 깨지지 않는지도 본다(charset이 없으면 '?'가 된다)
        documents.put("1", java.util.Map.of("title", "가"));
        documents.put("2", java.util.Map.of("title", "나"));

        client().bulkIndex("lounge_posts", documents);

        assertEquals("POST", receivedMethod.get());
        assertEquals("/_bulk", receivedPath.get());
        assertEquals("refresh=true", receivedQuery.get());
        assertTrue(receivedType.get().startsWith("application/x-ndjson"), receivedType.get());
        String[] lines = receivedBody.get().split("\n");
        assertEquals(4, lines.length);
        assertTrue(lines[0].contains("\"_index\":\"lounge_posts\"") && lines[0].contains("\"_id\":\"1\""), lines[0]);
        assertEquals("{\"title\":\"가\"}", lines[1]);
        assertTrue(receivedBody.get().endsWith("\n"), "NDJSON은 마지막 줄도 줄바꿈으로 끝나야 한다");
    }

    @Test
    @DisplayName("한꺼번에 넣기 응답이 errors=true면 실패, 넣을 문서가 없으면 요청하지 않는다")
    void bulkIndexErrors() {
        body.set("{\"errors\":true,\"items\":[]}");
        assertThrows(SearchUnavailableException.class,
                () -> client().bulkIndex("lounge_posts", java.util.Map.of("1", java.util.Map.of("title", "가"))));

        receivedMethod.set(null);
        client().bulkIndex("lounge_posts", java.util.Map.of());
        assertEquals(null, receivedMethod.get());
    }

    @Test
    @DisplayName("검색은 POST /{색인}/_search로 질의를 보내고 응답을 Map으로 준다. 400이면 실패")
    void search() {
        body.set("{\"hits\":{\"total\":{\"value\":1},\"hits\":[{\"_id\":\"3\"}]}}");

        java.util.Map<String, Object> result = client().search("lounge_posts", java.util.Map.of("size", 10));

        assertEquals("POST", receivedMethod.get());
        assertEquals("/lounge_posts/_search", receivedPath.get());
        assertTrue(receivedBody.get().contains("\"size\":10"), receivedBody.get());
        assertTrue(result.containsKey("hits"));

        status.set(400);
        assertThrows(SearchUnavailableException.class, () -> client().search("lounge_posts", java.util.Map.of()));
    }
}
