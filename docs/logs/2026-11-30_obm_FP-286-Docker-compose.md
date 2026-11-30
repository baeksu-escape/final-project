# Docker로 화면·백엔드·점수 서버 한 번에 켜기 (docker compose)

- **날짜:** 2026-11-30
- **작성자:** 오범영 / Claude Code
- **브랜치:** `feature-B/FP-286-docker`
- **관련 N-ID:** 없음(실행 환경). 영향 기능: N-12-2 기존·대안 점수 계산(FastAPI 연결), N-01-6 간편 로그인(시작·콜백 주소)
- **관련 결정:** 11/16 "Docker는 2차 개발 후보, 1차·시연 미사용"(`2026-11-16_obm_FastAPI-실행-venv-Docker-2차후보.md`) → 11/30 2차 개발 기간 팀 합의로 개발에 Docker 사용

## 무엇을, 왜 바꿨나
- 팀원이 STS·가상환경·Vite를 따로 켜지 않고 `docker compose up -d --build` 한 줄로 세 서버를 켜게 했다. 기존 방법은 그대로 쓸 수 있고, 포트(18888·18080·18000)가 달라 같이 켜도 부딪히지 않는다. 포트는 이 PC(127.0.0.1)에만 연다.
- Oracle DB는 컨테이너로 만들지 않는다. backend가 각자 `application.properties`의 DB에 붙는다.
- 비밀값이 든 `application.properties`·`.env`와 모델 파일은 이미지·Git에 넣지 않고 실행할 때 연결한다. 모델을 바꿀 때는 파일만 바꾸고 `docker compose restart fastapi`.
- 컨테이너에서만 다른 값(점수 서버 주소, 대안 데이터 폴더, 한국 시간, 간편 로그인 콜백·CORS 주소)은 compose 환경 변수로 덮어쓴다.
- 화면 서버(nginx)가 `/api/`와 간편 로그인 시작 주소 `/oauth2/`를 backend로 넘긴다. 알림 실시간 연결(SSE)은 모아 보내지 않고 1시간까지 열어 둔다. 새로고침해도 화면이 뜨게 `index.html`을 돌려준다.
- PC를 다시 켜도 Docker Desktop이 켜지면 세 서버가 같이 켜진다(`restart: unless-stopped`).

**PR #(FP-286) 검토 반영 (11/30)**
- 간편 로그인 시작 주소 `/oauth2/authorization/{provider}`를 nginx가 넘기지 않아 "페이지 없음"이 뜨던 문제 → `location /oauth2/` 추가. 검토안의 `proxy_pass http://backend:8080/;`는 끝의 `/` 때문에 `/oauth2/`가 잘려 `/authorization/kakao`로 가므로 `/` 없이 넣었다.
- `Host $host`는 포트를 빼서 `127.0.0.1:18888`로 들어온 POST가 403 → `$http_host`로.
- `application.properties`가 없으면 Docker가 같은 이름의 빈 폴더를 만들던 문제 → 검토안의 `create_host_path: false`와 `configs`를 이 PC(Windows Docker Desktop, Compose v5.7.1)에서 시험했으나 **둘 다 빈 폴더를 만들었다**. 그래서 파일 대신 늘 있는 `backend/src/main/resources` 폴더를 `/app/settings`에 연결하고 `SPRING_CONFIG_ADDITIONAL_LOCATION=file:/app/settings/application.properties`(optional 아님)로 읽게 했다. 파일이 없으면 Spring이 "does not exist"로 멈추고 빈 폴더는 생기지 않는다.
- `.env.example`의 OpenAI 설명을 실제 순서로(Windows 환경 변수가 우선, 없을 때만 `.env`).
- FastAPI 단독 실행 명령을 `-p 127.0.0.1:8000:8000`으로(외부에 열지 않음, B팀 명세서 4장).
- README에 Docker Desktop 최신판·Compose 2.24 이상(`env_file`의 `required`), healthy여도 `/v1/health`의 `modelLoaded: true` 확인, 빈 폴더가 생겼을 때 지우는 법 추가.

## 바뀐 파일
| 파일 | 변경 내용 (1줄) |
|------|-----------------|
| `docker-compose.yml` (새) | 서비스 3개, 127.0.0.1 포트, 점수 서버 준비 뒤 backend 시작, 설정 폴더 연결·컨테이너용 환경 변수, 자동 다시 켜기 |
| `.env.example` (새) | 키 3개·DB 주소 견본(값 없음) |
| `backend/Dockerfile`, `backend/.dockerignore` (새) | Maven 빌드 → JRE 17 실행, `application*.properties`는 이미지에서 제외 |
| `frontend/Dockerfile`, `frontend/nginx.conf`, `frontend/.dockerignore` (새) | Node 빌드(mock 끔) → nginx, `/api/`·`/oauth2/` 넘김 |
| `fastapi_server/Dockerfile`, `.dockerignore` | 모델 파일을 이미지에서 빼고 연결, 주석 정리 |
| `README.md` | 「Docker로 켜기」 |
| `fastapi_server/README.md` | Docker 절을 2차 개발 기준으로(모델 폴더 연결·127.0.0.1) |
| **`docs/spec/api/api_definition.md`, `api_spec_b.md`** | "Docker는 2차 후보" 문구 정리 🆕 11/30 |
| **`backend/src/main/resources/application.properties.example`** | 공용 견본 주석 1줄(키·값 그대로) |

## 영향
- 팀원: Docker를 쓰려면 Docker Desktop 최신판, `.env`(키 3개), 모델 파일 5개가 필요하다. 쓰지 않으면 바뀌는 것이 없다.
- 컨테이너도 `application.properties`가 가리키는 DB에 기록한다. 공용 DB를 가리키면 가입·로그인·점수도 공용 DB에 남는다.
- Docker로 켜면 모든 접속이 한 주소(게이트웨이)로 보여, 같은 IP 반복 시도 제한(FP-258)을 모든 사용자가 함께 쓴다(`frontend/nginx.conf` shortcut 주석).
- 코드(백엔드·화면·FastAPI)는 바꾸지 않았다.

## 확인 (범영 PC, Docker Desktop, Compose v5.7.1, 로컬 DB)
- `docker compose config` 통과, 세 서버 Up, fastapi healthy
- `/v1/health` → `modelLoaded: true`, `LGBM-BASE-0.3` (모델 파일 없이 켰을 때는 healthy인데 `modelLoaded: false`였다 → README 안내 추가 근거)
- 간편 로그인 시작 `http://localhost:18888/oauth2/authorization/kakao` → 302, `http://localhost:18888/oauth/callback?code=…`
- 로그인 POST(틀린 계정): `localhost:18888` → 401, `127.0.0.1:18888` → 401 (403 아님)
- `/report` 새로고침 → 200, `/api/members/me`(로그인 없이) → 401
- `application.properties` 없이 backend 켜기 → "does not exist"로 멈춤, 빈 폴더 안 생김
- 컨테이너에서 점수 산출 → SCORED (LGBM-BASE-0.3 · CUT-0.4)
- 확인 못 함: 다른 팀원 PC 처음 설치·빌드, PC 재부팅 뒤 자동으로 켜지는지, 수정 전 127.0.0.1 POST가 403이었는지(검토 의견 기준)

## 남은 일
- 동주님 ES(FP-304)가 병합되면 elasticsearch 서비스를 별도 PR로 더한다.
- 실제 접속 주소가 보이는 서버에 배포할 때 nginx의 접속 주소 헤더(FP-258 반복 시도 제한)를 다시 정한다.

## 검수
> 검수 담당: 문서 담당자 · 형상 관리자 · 조장 (`README.md` 참고)

| 이름 | 역할 | 날짜 | 의견 |
|------|------|------|------|
| | | | |
