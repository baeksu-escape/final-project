# SSE 비동기 종료에서 보안 재디스패치 유지
- **날짜:** 2026-11-29
- **작성자:** Codex
- **브랜치:** `feature-A/FP-300-notification`
- **관련 N-ID:** N-19
- **관련 결정:** D-23

## 무엇을, 왜 바꿨나
- SSE timeout 뒤 ASYNC 디스패치에 기존 URI 권한 규칙이 다시 적용되어 인증된 스트림이 끝날 때 `AccessDeniedException`을 기록했다.
- ASYNC 디스패치에만 허용 규칙을 추가하고 최초 REQUEST 및 ERROR 디스패치의 인증·권한 검사는 유지한다.

## 바뀐 파일
| 파일 | 변경 내용 (1줄) |
|------|-----------------|
| `backend/src/main/java/com/baeksuescape/global/security/SecurityConfig.java` | ASYNC 재디스패치 허용 |
| `backend/src/test/java/com/baeksuescape/global/security/SecurityConfigTest.java` | 최초 인증 요청과 ASYNC 보안 규칙 검증 |
| `backend/src/test/java/com/baeksuescape/notification/controller/NotificationStreamControllerTest.java` | 기존 SSE 테스트 |
| `docs/logs/2026-11-29_codex_FP-300-sse-async-security.md` | 검증 결과와 영향 기록 |

## DB·API 변경
- DB: 없음
- API: 없음
- 영향을 받는 기능·팀원: SSE 연결 종료 후 비동기 응답 전달

## 확인
- 확인함: 수정 전 별도 HEAD 임시 복사본에서 실제 NotificationStreamService·내장 Tomcat·Security 체인으로 인증 SSE timeout 후 `AccessDeniedException` 재현. 수정 후 같은 재현 1건 통과, 연결 3초 timeout EOF 확인, ERROR 로그 없음. `SecurityConfigTest` 14건과 `NotificationStreamControllerTest` 2건 통과(실패·오류·건너뜀 0).
- 보안 범위: ASYNC 디스패치는 Spring Security 인가 규칙에서 요청의 인증 여부와 무관하게 허용한다. 이는 비동기 응답의 완료 전달에 적용되며 최초 REQUEST와 ERROR 디스패치는 기존 인증 규칙 그대로다.
- 회귀 테스트: 인증된 SSE 요청에서 `SseEmitter`를 완료한 뒤 실제 `asyncDispatch`를 실행한다. ASYNC 허용 규칙을 제거한 별도 임시 HEAD 복사본에서 응답 커밋 뒤 Spring Security 예외가 발생해 테스트가 오류로 실패했다. 원본 변경 후 같은 테스트가 통과했다.
- 최종 재실행: `SecurityConfigTest` 14건, `NotificationStreamControllerTest` 2건 통과(총 16건, 실패·오류·건너뜀 0).
- 확인 못 함: 실제 STS 재시작 또는 운영 30분 timeout 경로(사용자 지시에 따라 수행하지 않음).

## 다음 사람이 알아야 할 것
- 최초 REQUEST와 ERROR 디스패치는 계속 기존 인증 규칙을 적용한다.

## 검수
> 검수 담당: 문서 담당자 · 형상 관리자 · 조장 (`README.md` 참고)

| 이름 | 역할 | 날짜 | 의견 |
|------|------|------|------|
| | | | |
