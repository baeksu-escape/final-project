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
- 확인 못 함: 실제 ngrok·제공자 콘솔 동작, ngrok 주소에서의 로그인 POST 403 여부·웹소켓 연결(서버 PC·시연 PC에서 직접 확인해야 한다).

## 다음 사람이 알아야 할 것
- ngrok 무료 주소는 실행마다 바뀔 수 있어 매번 `.env` 두 줄과 콘솔 3곳을 고쳐야 한다. 시연이 끝나면 `.env` 두 줄을 지우고 `docker compose up -d`로 되돌린다.
- 서비스가 인터넷에 공개되므로 시연 때만 켠다.

## 검수
> 검수 담당: 문서 담당자 · 형상 관리자 · 조장 (`README.md` 참고)

| 이름 | 역할 | 날짜 | 의견 |
|------|------|------|------|
| | | | |
