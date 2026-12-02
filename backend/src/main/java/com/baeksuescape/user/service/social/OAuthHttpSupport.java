package com.baeksuescape.user.service.social;

import java.util.Map;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.baeksuescape.global.exception.ApiException;

// FP-291 N-01-6 REAL 모드 제공자(Google·카카오·네이버) 호출이 함께 쓰는 규칙 — 같은 시간 제한, 같은 502 오류, 같은 로그 가림.
// 로그에는 제공자·단계·상태 코드·예외 종류만 남기고, 시크릿·code·액세스 토큰·응답 본문(예외 메시지 포함)은 남기지 않는다.
final class OAuthHttpSupport {

    static final int CONNECT_TIMEOUT_MILLIS = 3_000;
    static final int READ_TIMEOUT_MILLIS = 5_000;
    // USER_SOCIAL_ACCOUNT.PROVIDER_USER_ID 칸 길이(VARCHAR2(100 CHAR))
    static final int PROVIDER_USER_ID_MAX = 100;

    private static final Logger log = LoggerFactory.getLogger(OAuthHttpSupport.class);

    private OAuthHttpSupport() {
    }

    // 연결 3초·읽기 5초 제한(새 라이브러리 없이 Spring RestClient 기본 요청기).
    static SimpleClientHttpRequestFactory timeoutFactory() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
        factory.setReadTimeout(READ_TIMEOUT_MILLIS);
        return factory;
    }

    // 호출 하나를 실행하고 실패를 502로 바꾼다. 예외 메시지(응답 본문이 들어갈 수 있음)는 로그에 넣지 않는다.
    static Map<?, ?> call(String provider, String step, Supplier<Map<?, ?>> request) {
        Map<?, ?> body;
        try {
            body = request.get();
        } catch (RestClientResponseException e) {
            log.warn("간편 로그인 {} {} 거절 status={}", provider, step, e.getStatusCode().value());
            throw failedException();
        } catch (RestClientException e) {
            log.warn("간편 로그인 {} {} 실패 type={}", provider, step, e.getClass().getSimpleName());
            throw failedException();
        }
        if (body == null) throw failed(provider, step, "빈 응답");
        return body;
    }

    // 비어 있지 않은 문자열 값. 없거나 문자열이 아니면 null.
    static String text(Map<?, ?> body, String key) {
        return body != null && body.get(key) instanceof String value && !value.isBlank() ? value : null;
    }

    // 안쪽 객체(예: 카카오 kakao_account, 네이버 response). 없거나 객체가 아니면 null.
    static Map<?, ?> object(Map<?, ?> body, String key) {
        return body != null && body.get(key) instanceof Map<?, ?> value ? value : null;
    }

    // true 값(불리언 true 또는 문자열 "true")인지.
    static boolean isTrue(Map<?, ?> body, String key) {
        Object value = body == null ? null : body.get(key);
        return Boolean.TRUE.equals(value) || "true".equals(value);
    }

    // 제공자 회원 식별값이 저장할 수 있는 값인지(비어 있지 않고 칸 길이 안).
    static boolean usableProviderUserId(String id) {
        return id != null && !id.isBlank() && id.length() <= PROVIDER_USER_ID_MAX;
    }

    // 응답이 기대와 다를 때 — 이유(값 없음 등)만 로그에 남기고 502.
    static ApiException failed(String provider, String step, String reason) {
        log.warn("간편 로그인 {} {} 응답 이상: {}", provider, step, reason);
        return failedException();
    }

    static ApiException failedException() {
        return new ApiException(HttpStatus.BAD_GATEWAY, GoogleOAuthClient.PROVIDER_FAILED, GoogleOAuthClient.PROVIDER_FAILED_MESSAGE);
    }

    // 토큰 요청 폼(code·client_secret 포함). RestClient가 DEBUG 로그에 본문을 toString으로 찍으므로 값 대신 이름만 보이게 한다.
    static final class HiddenForm extends LinkedMultiValueMap<String, String> {
        @Override
        public String toString() {
            return "[가린 폼 " + keySet() + "]";
        }
    }
}
