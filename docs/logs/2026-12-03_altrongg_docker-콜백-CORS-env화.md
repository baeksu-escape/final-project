# Docker 콜백·CORS 주소를 .env로 바꿀 수 있게 (ngrok 시연 대응)

- **날짜:** 2026-12-03
- **작성자:** 재욱(altrongg) / Claude Code
- **브랜치:** `feature-B/social-reauth` (재인증 작업 로그와 같은 PR)
- **관련 N-ID:** N-01-6 (FP-286 Docker 설정)
- **관련 결정:** 없음

## 무엇을, 왜 바꿨나
- 다른 PC에서 시연하려면 Google이 막지 않는 공개 https 주소(ngrok)를 콜백으로 써야 한다. 그런데 `docker-compose.yml`의 콜백·CORS 주소가 `http://localhost:18888`로 고정돼 있고, compose에서 `environment:`가 `env_file`보다 우선이라 `.env`로 바꿀 수 없었다.
- 두 값을 `${이름:-기본값}`으로 바꿔 `.env`에 적으면 그 값을, 없으면 지금과 같은 `localhost:18888`을 쓰게 했다.
- CORS 주소도 함께 바꿔야 한다. 브라우저 Origin이 ngrok 주소가 되는데 허용 목록에 없으면 로그인 POST가 403, 채팅 웹소켓도 거절된다.

## 바뀐 파일
| 파일 | 변경 내용 (1줄) |
|------|-----------------|
| `docker-compose.yml` | backend의 `AVENUE_AUTH_SOCIAL_CALLBACKURL`·`AVENUE_CORS_ALLOWEDORIGINS`를 `${…:-localhost:18888 기본값}`으로 (키 이름 그대로) |
| `.env.example` | 두 변수를 주석 처리한 ngrok 견본으로 추가 |
| `DOCKER.md`·`README.md` | ngrok 등 공개 https 주소로 열 때 사용법 |

## DB·API 변경
- DB: 없음
- API: 없음
- 영향을 받는 기능·팀원: `.env`에 두 변수가 없으면 기존과 동작이 같아 다른 팀원은 영향 없다. 공통 설정 파일(`docker-compose.yml`) 변경이다.

## 확인
- 확인함: `docker compose --env-file /dev/null config` — 변수가 없으면 콜백·CORS가 `localhost:18888` 기본값, 두 변수를 지정하면 지정한 ngrok 주소로 치환됨(출력은 두 줄만 확인).
- 확인함: 개발 PC에서 `ngrok http 18888`로 공개 주소를 받아 `.env` 두 줄에 넣고 `docker compose up -d` 후, backend가 새 값을 읽는 것(`docker compose config`), ngrok 주소의 CORS 사전 요청 200과 `Access-Control-Allow-Origin` 일치, 세 제공자 시작 주소의 `redirect_uri`가 ngrok 콜백 주소인 것을 확인했다(12/03).
- 확인함: 제공자 콘솔에 ngrok 콜백 주소를 등록한 뒤 ngrok 주소에서 Google·카카오·네이버 소셜 로그인이 모두 정상 작동함을 사용자가 직접 확인했다(12/03).
- 확인 못 함: ngrok 주소에서의 1:1 채팅 웹소켓(`/ws/`) 연결, 서버 PC·다른 기기에서의 시연.
- 겪은 문제: 시연 PC용 `netsh portproxy`(127.0.0.1:18888)가 남아 있으면 frontend가 18888을 못 열어 시작되지 않는다. 무료 ngrok은 에이전트 3.30.0 미만이면 `ERR_NGROK_121`로 거절되므로 `ngrok update`가 필요하다.

## 다음 사람이 알아야 할 것
- ngrok 무료 주소는 실행마다 바뀔 수 있어 매번 `.env` 두 줄과 콘솔 3곳을 고쳐야 한다. 시연이 끝나면 `.env` 두 줄을 지우고 `docker compose up -d`로 되돌린다.
- 서비스가 인터넷에 공개되므로 시연 때만 켠다.

## 검수
> 검수 담당: 문서 담당자 · 형상 관리자 · 조장 (`README.md` 참고)

| 이름 | 역할 | 날짜 | 의견 |
|------|------|------|------|
| | | | |
