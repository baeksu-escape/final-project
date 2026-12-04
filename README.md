# 3조 백수 탈출기 — Avenue (대안 신용평가 서비스)

연령·직군(급여소득자·자영업자·프리랜서)별로 **기존 신용평가 항목만 쓴 점수**와 **대안 데이터(통신비·공과금·간편결제·국민연금·건강보험료)를 더한 점수**를 나란히 보여 주는 웹 서비스다. 합성 데이터로 만든 **교육용 프로토타입**이라 점수·금리·한도는 실제 신용평가·대출 심사 결과가 아니다.

```
브라우저(React, 5173) → Spring Boot(8080: 인증·DB) → FastAPI(8000: 점수·SHAP 계산)
                              └→ Oracle DB
```

## 빠른 시작 — 어느 길로 갈까

| 하고 싶은 것 | 필요한 것 | 길 |
|---|---|---|
| 화면만 보고 싶다(화면 작업·시연 연습) | Node.js | A. 화면만 |
| 내 PC에서 전체를 돌린다(backend·점수 계산 포함) | Node.js, Java, Python, Oracle | B. 로컬 전체 |
| 한 번에 켜서 시연한다 | Docker Desktop, Oracle | C. 아래 「Docker로 켜기」 |

**준비물**

| 도구 | 버전 | 어디에 쓰나 |
|---|---|---|
| Node.js | 20.19 이상 또는 22.12 이상 | frontend(Vite 8) |
| Java | 17 | backend(Spring Boot 3.2.5, Maven은 `backend/mvnw`) |
| Python | 3.11 | fastapi_server(가상환경) |
| Oracle Database | 21c | DB(내 PC의 로컬 DB를 쓴다) |
| Docker Desktop | Compose 2.24 이상 | C 길에서만 |

### A. 화면만 (mock, 서버·DB 없이)
```
cd frontend
npm install
copy .env.example .env      # Mac·Linux는 cp
npm run dev                 # http://localhost:5173
```
기본값이 `VITE_USE_MOCK=true`라 화면 안의 mock 응답으로 움직인다. 로그인 아이디(`employee`·`self`·`freelancer`·`newbie`·`admin`·`locked`)로 계정이 정해지고 비밀번호는 아무 값이나 넣는다. 자세한 것은 [frontend/README.md](frontend/README.md).

### B. 로컬 전체 (내 PC에서 서버 3개)
1. **DB:** [docs/spec/sql/README.md](docs/spec/sql/README.md)의 「처음 준비하는 경우」를 따른다(내 로컬 스키마에 DDL → 시드 → 용어 사전 등).
2. **backend:** `application.properties`를 만들고 환경변수 3개를 넣어 켠다 — 아래 「실행 환경 공통 설정」, [backend/README.md](backend/README.md).
3. **fastapi_server:** 가상환경을 만들어 켠다 — [fastapi_server/README.md](fastapi_server/README.md). 실제 모델 파일은 팀 채널에서 받는다.
4. **frontend:** `frontend/.env`에서 `VITE_USE_MOCK=false`, `VITE_API_BASE_URL=http://localhost:8080`으로 바꿔 `npm run dev` — [frontend/README.md](frontend/README.md).

## 문서 위치
| 위치 | 누가 읽나 | 내용 |
|------|-----------|------|
| `AGENTS.md`, `CLAUDE.md`, `GEMINI.md` | AI (자동) | AI 공통 규칙 |
| `docs/ai/` | AI (작업 전) | 기능 명세, 확정·미정 사항, 웹 채팅용 붙여넣기 |
| `docs/spec/` | 사람·AI | 팀이 합의한 API 명세([docs/spec/api/](docs/spec/api/README.md): 정의서·팀별 명세서), 피처 정의서, DB 스크립트 |
| [DOCKER.md](DOCKER.md) | 사람 | Docker로 켜는 방법·문제 해결·시연 전 확인 |
| `docs/logs/` | 사람·AI | 작업 로그와 검수 |
| `docs/guide/` | 사람 | 바이브 코딩 팀 가이드(PDF)를 두는 폴더. 지금은 PDF가 저장소에 없다(받은 사람이 이 폴더에 넣어 쓴다) |

## 데이터 위치
| 위치 | 누가 읽나 | 내용 |
|------|-----------|------|
| [docs/spec/sql/](docs/spec/sql/README.md) | 사람·AI | 서비스 DB 구성·합성 데이터 사용 안내. 기준 DDL은 Oracle 21c·50개 테이블이며, 최초 적재·기존 DB 변경·실험용 초기화의 실행 순서를 구분 |
| [docs/spec/sql/dummy_db/](docs/spec/sql/dummy_db/README.md) | 사람·AI | 서비스 시연용 더미 회원 시드·기관 응답·생성 도구. DDL 적용 후 빈 시드 대상에는 `run_seed_only.sql`, 실험용 전체 초기화에만 `run_all.sql` 사용 |
| `fastapi_server/data_generation/` | B조·AI | 합성 데이터 생성 코드(현재 버전은 `fastapi_server/data/README.md`). 필드 정의 기준은 `data_generation/docs/DATA_DICTIONARY.csv` |
| `fastapi_server/data/` | B조 | 학습용 데이터. **Git 제외**, 공유 드라이브에서 받아 `fastapi_server/data/training/` 안에 압축 해제. 버전·폴더 구조는 `fastapi_server/data/README.md` |
| [docs/spec/sql/dummy_db/external_api/](docs/spec/sql/dummy_db/external_api/README.md) | backend | 대안 데이터(통신·공과금·간편결제·사회보험·신용) 모의 기관 응답 원천. **Git에 포함**(약 7MB)이라 따로 받지 않는다. 사용 설정은 아래 「실행 환경 공통 설정」 |

- `column_dictionary_207.csv`가 두 곳에 있다. `data_generation/reference/`는 기존 집단(12,000명) 원본 사전, `data/training/3_reference/thinfile/`은 씬파일 집단(2,400명) 사전이다. 이름은 생성 도구가 정한 것이라 바꾸지 않는다.
- `.csv`·`.xlsx`·`.pkl`·`.joblib`는 Git에 올리지 않고 드라이브로 공유한다. 예외는 `data_generation/`의 정의서·통계 원자료 7개(약 480KB)뿐이다(`.gitignore` 참고).

## 실행 환경 공통 설정
서버별 실행·테스트 방법은 각 README([backend](backend/README.md) · [fastapi_server](fastapi_server/README.md) · [frontend](frontend/README.md))를 본다. 여기에는 여러 서버나 팀 전체가 같이 알아야 하는 것만 적는다.

**실행 순서:** DB 준비([docs/spec/sql/README.md](docs/spec/sql/README.md), 개인 개발은 로컬 DB·통합 테스트 때만 공용 DB) → backend(8080) → fastapi_server(8000, 가상환경) → frontend(5173). 세 서버를 한 번에 켜려면 아래 「Docker로 켜기」 🆕 11/30
- 선택: 라운지 검색을 Elasticsearch로 볼 때만 backend보다 먼저 [elasticsearch](elasticsearch/README.md)(9200)를 띄운다(2차 FP-304). 띄우지 않으면 기존 검색 그대로다.

| 설정 | 쓰는 곳 | 값 | 공유 |
|---|---|---|---|
| `avenue.altdata.source-dir` | backend | `application.properties`에 **절대 경로**로 적는다: `<본인 저장소 경로>/docs/spec/sql/dummy_db/external_api` (예: `C:/workspace/final-project/docs/spec/sql/dummy_db/external_api`). 윈도 경로도 `\` 대신 `/`를 쓴다(`.properties`에서 `\`는 특수 문자) | 각자 저장소 위치에 맞춤 |
| `avenue.altdata.missing-member-mode` | backend | `EMPTY`(기본) / `BORROW` — 직접 가입한 계정처럼 더미 응답에 자료가 없는 회원도 시연하려면 `BORROW` | 각자 |
| `AVENUE_DEV_AES_KEY`, `AVENUE_DEV_HMAC_KEY` | backend, 시드 생성기 | 개인정보 암호화 키. 설명은 [backend/README.md](backend/README.md), [dummy_db/README.md](docs/spec/sql/dummy_db/README.md) | **팀 공통** (env 파일로 별도 전달, 새로 만들지 않는다) |
| `AVENUE_JWT_SECRET` | backend | Base64, 32바이트 이상 — 아래 명령으로 만든다 | 각자 생성 |
| FastAPI 주소 `avenue.prediction.base-url` | backend → fastapi_server | 비우면 `http://localhost:8000`. 실행은 [fastapi_server/README.md](fastapi_server/README.md) | — |
| `avenue.search.enabled`, `avenue.search.url` | backend → elasticsearch | 기본 `false`(라운지 검색은 Oracle). `true`로 바꾸면 Elasticsearch(기본 `http://localhost:9200`)로 검색한다. 띄우는 법은 [elasticsearch/README.md](elasticsearch/README.md) | 각자 (검색 담당·시연 PC만 켬) |
| `VITE_USE_MOCK`, `VITE_API_BASE_URL` | frontend | [frontend/README.md](frontend/README.md) | 각자 |

**JWT 키 만들기** (PowerShell, 폴더 상관없음) — 나온 문자열을 STS 실행 설정 Environment 탭에 `AVENUE_JWT_SECRET`으로 넣는다(Common 탭은 Local file 유지). 한 번 만든 값을 계속 쓴다.
```powershell
$b = New-Object byte[] 48; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
```

- 키·비밀번호 값은 저장소·PR·채팅·스크린샷에 올리지 않는다. 견본은 `*.example` 파일에 값 없이 둔다.
- `avenue.altdata.source-dir`가 비었거나 경로가 틀리면 서버는 켜지지만 로그에 "대안 데이터 원천 폴더가 없어 불러오기를 쓸 수 없습니다" 경고가 뜨고, 데이터 입력의 [불러오기]가 503으로 실패한다. 경로의 폴더 이름 철자부터 확인한다.

## Docker로 켜기 (2차 개발, FP-286) 🆕 11/30
🆕 12/01 구성·문제 해결·시연 전 확인까지 자세한 안내는 [DOCKER.md](DOCKER.md).

화면·backend·FastAPI를 `docker compose` 한 번으로 켠다(11/30 팀 합의). 위의 STS·가상환경·Vite 방법도 그대로 쓸 수 있다. **Oracle DB는 컨테이너로 만들지 않는다** — backend가 각자 `application.properties`에 적힌 DB에 붙는다.

**처음 한 번** (단계별 설명은 [DOCKER.md](DOCKER.md))
- Docker Desktop(`docker compose version` 2.24 이상)을 켜고, `backend/src/main/resources/application.properties`를 만든다.
- 저장소 맨 위에서 `.env.example`을 `.env`로 복사해 키 3개(`AVENUE_JWT_SECRET`, `AVENUE_DEV_AES_KEY`, `AVENUE_DEV_HMAC_KEY`)를 채운다.
- DB 주소가 `localhost`면 `.env`의 `SPRING_DATASOURCE_URL`에 `localhost`만 `host.docker.internal`로 바꿔 넣는다(컨테이너 안의 `localhost`는 내 PC가 아니다).
- 실제 모델을 쓰면 모델 파일 5개를 `fastapi_server/artifacts/`에 넣는다([fastapi_server/README.md](fastapi_server/README.md)).

**켜기·끄기** (저장소 맨 위에서)
```
docker compose up -d --build     # 처음, 또는 코드를 받은 뒤(처음은 라이브러리를 받느라 10분 이상. 검색 서버까지 켜면 Elastic 이미지 약 700MB·nori를 받아 더 걸린다)
docker compose up -d             # 코드가 그대로일 때
docker compose ps                # 상태 — fastapi가 healthy가 된 뒤 backend가 켜진다
docker compose logs -f backend   # 로그 보기(Ctrl + C로 나옴)
docker compose restart fastapi   # 모델 파일을 바꾼 뒤
docker compose down              # 끄기(다음에 PC를 켜도 다시 켜지지 않는다)
docker compose --profile search down   # 검색 서버(FP-305)까지 켰다면 이걸로 끈다(그냥 down이면 검색 서버가 남을 수 있다)
```

- `docker compose ps`의 healthy는 FastAPI가 켜졌다는 뜻일 뿐, 모델 파일이 없어도 healthy다. 점수를 내려면 http://localhost:18000/v1/health 에서 **`"modelLoaded": true`** 를 확인한다(false면 모델 파일을 `fastapi_server/artifacts/`에 넣고 `docker compose restart fastapi`).
- 한 번 켜 두면 PC를 다시 켜도 세 서버가 같이 켜진다(`restart: unless-stopped`). 안 쓸 때는 `docker compose down`으로 끈다.

| 주소 | 내용 |
|---|---|
| http://localhost:18888 | 화면(nginx). `/api`, 간편 로그인 시작 주소(`/oauth2/`), 1:1 채팅 웹소켓(`/ws/`)은 backend로 넘긴다 |
| http://localhost:18080 | backend |
| http://localhost:18000/docs | FastAPI |
| http://localhost:19200 | 검색 서버(Elasticsearch, FP-305). 켰을 때만(아래). 직접 열 일은 거의 없다 |

- 포트는 이 PC에서만 열리고, STS·가상환경·Vite(8080·8000·5173)와 번호가 달라 같이 켜 둬도 된다.
- 컨테이너도 `application.properties`가 가리키는 DB에 기록한다. **공용 DB를 가리키면 로그인·점수 산출이 공용 DB에 남으니** 개인 시험은 로컬 DB로 한다.
- OpenAI 키는 Windows 환경 변수 `OPENAI_API_KEY`를 넘긴다(없을 때만 `.env` 값). 둘 다 없으면 AI 기능만 꺼진다.
- 간편 로그인은 `application.properties`의 `avenue.auth.social.mode`를 따른다. 기본(`DEV`)은 가짜 제공자(일회용 코드)라 Docker에서도 따로 등록할 것이 없다. 실제 Google·카카오·네이버로 로그인하려면(`REAL`) 제공자 콘솔에 `http://localhost:18888/oauth/callback`을 등록하고 `.env`에 키를 넣는다([DOCKER.md](DOCKER.md) 6장). 끝나면 `http://localhost:18888/oauth/callback`으로 돌아온다. 다른 PC에서 시연하려고 ngrok 같은 https 주소를 쓸 때는 `.env`의 `AVENUE_AUTH_SOCIAL_CALLBACKURL`·`AVENUE_CORS_ALLOWEDORIGINS`를 바꾼다([DOCKER.md](DOCKER.md) 6장).
- 모든 접속이 한 주소로 보여서 로그인 반복 시도 제한(FP-258)을 모든 사용자가 함께 쓴다(`frontend/nginx.conf` 주석).
- 검색 서버(Elasticsearch, FP-305)는 기본으로 켜지지 않는다(메모리 약 1.1GB). 켜는 법은 [elasticsearch/README.md](elasticsearch/README.md)와 [DOCKER.md](DOCKER.md).

처음이라면 위 「실행 환경 공통 설정」과 서버별 README부터 읽어 주세요. 팀 가이드 PDF를 받았다면 `docs/guide/`에 두고 앞쪽 **한 장 요약**을 먼저 봅니다.

---

# Git 협업 규칙

## 🌿 브랜치 전략
**각자 기능 브랜치 (`feature-조/기능`) → `develop` 브랜치 → `main` 브랜치**

- 각자 자기 조의 기능 브랜치에서 작업한다.
  - 브랜치 이름 형식: `feature-A/기능명`, `feature-B/기능명`, `feature-C/기능명` (예: `feature-A/auth`). Jira 키가 있으면 앞에 붙인다 (예: `feature-B/FP-287-admin-chat`)
- **연관된 기능 단위가 완성되면 `develop`에 머지한다.**
  - 예) 회원 인증(`feature-A/auth`): 로그인 및 회원가입 페이지 작업 (commit/push) → 백엔드 API 작업 (commit/push) → 프론트·백엔드 연동 및 테스트 완료 → **PR 생성 후 `develop` 브랜치로 머지**
- `develop`이 안정화되면 `main`에 최종 머지한다.
- `.gitignore`를 통해 보안 파일(`application.properties`, `.env`) 및 불필요한 파일 커밋을 방지한다.

## 📌 커밋 및 일일 규칙
- **Commit 메시지 형식:** `행위 - 내용` (예: `feat - 로그인 및 회원가입 JWT 연동 구현`)
- **일일 백업 Push:** 매일 **17시 30분 ~ 17시 50분** 사이에 작업 중인 개인 브랜치에 Push한다.
- **정기 코드 리뷰:** 매주 월요일 프로젝트 두 번째 시간에 코드 리뷰를 진행한다.
- **주석 작성:** 다른 팀원이 이해하기 쉽도록 코드 작성 시 핵심 로직 옆에 주석을 작성한다.

## 🔀 PR(Pull Request) 규칙
1. **연관 기능 묶음 완성 및 테스트 후 PR (기본 원칙)**
   - 단일 기능이 너무 잘게 쪼개지지 않도록 연관된 기능까지 묶어서 완성한 뒤 PR을 올린다. (예: 로그인 단독 PR 지양 → 로그인 + 회원가입 묶어서 PR)
   - 반드시 프론트·백엔드 연동 및 개별 동작 테스트까지 성공한 상태에서 PR을 요청한다.
2. **공통 작업(`common`, `util` 등)을 위해 선반영이 필요한 경우 (예외 허용)**
   - 다른 팀원의 작업을 위해 미완성 상태에서 먼저 머지가 필요한 경우, PR 메시지에 **"왜 선반영이 필요한지 사유"**를 반드시 기록하고 PR을 올린다.

---

### 💡 협업 프로세스 요약
1. 팀원은 각자 `feature-조/기능` 브랜치에서 개발한다.
2. 연관 기능 구현 및 개별 테스트가 끝나면 `develop`으로 PR을 요청한다.
3. **다른 조 팀원 1명 이상이 코드를 검토·승인하고, 형상 관리자가 확인한 뒤 병합한다.**
4. `develop`에서 충돌을 해결하고 통합 테스트를 진행한다.
5. 최종 발표 및 시연이 가능한 상태인지 검증한 후 `main`으로 PR을 요청한다.
6. 최종 승인 후 `main`에 병합한다.
