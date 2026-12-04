# Avenue Docker 실행 안내

> 최근 변경 🆕 12/01 — 이 문서를 새로 만들었다(FP-318). 같은 날 간편 로그인 실제 연동(FP-291)의 Docker 설정을 6장에 더했다. 구성·처음 설정·명령·문제 해결·시연 전 확인을 한곳에 모았다.
> 짧은 요약은 [README.md](README.md) 「Docker로 켜기」, 검색 서버 자세한 내용은 [elasticsearch/README.md](elasticsearch/README.md).

`docker compose` 한 번으로 화면·backend·FastAPI(+ 선택: 검색 서버)를 켠다. STS·가상환경·Vite로 켜는 방법도 그대로 쓸 수 있고, 포트가 달라 같이 켜 둬도 된다.
**Oracle DB는 컨테이너로 만들지 않는다** — backend가 각자 `application.properties`에 적힌 DB(내 PC의 Oracle 또는 공용 DB)에 붙는다.

---

## 1. 구성

```
브라우저 ── http://localhost:18888 ──▶ frontend (nginx)
                                        ├─ /            화면 파일(React 빌드)
                                        ├─ /api/ /oauth2/ /ws/  ──▶ backend :8080
                                                                     ├─▶ fastapi :8000 (점수·SHAP·시뮬레이터)
                                                                     ├─▶ elasticsearch :9200 (켰을 때만, 라운지 검색)
                                                                     └─▶ Oracle DB (컨테이너 밖)
```

| 서비스 | 만드는 곳 | 이 PC에서 여는 주소 | 하는 일 |
|---|---|---|---|
| `frontend` | `frontend/Dockerfile` (Node 22로 빌드 → nginx 1.27) | http://localhost:18888 | 화면. `/api`·`/oauth2/`·`/ws/`를 backend로 넘긴다(`frontend/nginx.conf`) |
| `backend` | `backend/Dockerfile` (Maven 빌드 → Java 17) | http://localhost:18080 | Spring Boot API |
| `fastapi` | `fastapi_server/Dockerfile` (Python 3.11) | http://localhost:18000/docs | 모델 점수·SHAP·시뮬레이터 계산 |
| `elasticsearch` | `elasticsearch/Dockerfile` (8.10.4 + nori) | http://localhost:19200 | 라운지 글 검색. **기본으로 꺼져 있다** |

- 포트는 이 PC(127.0.0.1)에만 열린다. 18888·18080·18000·19200은 STS·가상환경·Vite·zip 검색 서버(5173·8080·8000·9200)와 겹치지 않는다.
- 켜지는 순서: `fastapi`가 healthy → `backend` → `frontend`. 검색 서버를 켰으면 `backend`는 검색 서버가 준비된 뒤 켜진다.
- 화면 이미지는 `VITE_USE_MOCK=false`, API 주소는 같은 주소(nginx가 넘김)로 빌드된다. Mock 화면은 Docker가 아니라 `npm run dev`로 본다.

### 컨테이너가 읽는 바깥 파일
| 바깥(내 PC) | 컨테이너 안 | 내용 |
|---|---|---|
| `backend/src/main/resources/` | `/app/settings` (읽기 전용) | 각자의 `application.properties`(DB 계정·JWT 등). 이미지에는 들어가지 않는다 |
| `docs/spec/sql/dummy_db/external_api/` | `/data/external_api` (읽기 전용) | 대안 데이터 [불러오기] 원천 파일 |
| `fastapi_server/artifacts/` | `/app/artifacts` (읽기 전용) | 모델 파일 5개(`.joblib`·`.meta.json`·`SHA256SUMS.txt`) |
| 저장소 맨 위 `.env` | backend 환경 변수 | 비밀 키·컨테이너용 DB 주소(Git 제외) |
| `es-data` 볼륨 | 검색 서버 데이터 | 지워도 backend가 켜질 때 DB 기준으로 다시 만든다 |

---

## 2. 처음 한 번

1. **Docker Desktop** 최신판을 설치해 켜고, 왼쪽 아래가 "Engine running"인지 본다.
   - `docker compose version`이 **2.24 이상**이어야 한다(`.env`가 없어도 켜지게 하는 설정이 2.24부터 된다).
2. `backend/src/main/resources/application.properties`가 있는지 본다(STS로 켜던 그 파일).
   - 없으면 backend가 "does not exist" 오류로 멈춘다.
   - 그 자리에 같은 이름의 **빈 폴더**가 생겨 있으면(예전 설정으로 켠 경우) 폴더를 지우고 파일을 만든다.
3. 저장소 맨 위에서 `.env.example`을 `.env`로 복사하고 키 3개를 STS Environment 탭과 **같은 값**으로 채운다.
   - `AVENUE_JWT_SECRET`, `AVENUE_DEV_AES_KEY`, `AVENUE_DEV_HMAC_KEY`
   - 개인정보 키 두 개는 팀 공용 값이어야 DB에 저장된 회원 정보를 읽을 수 있다.
   - `.env`는 Git에 올리지 않는다. 키 값은 채팅·문서에 붙여 넣지 않는다.
4. **내 PC의 Oracle**을 쓰면 DB 주소를 컨테이너용으로 한 줄 더 적는다(컨테이너 안의 `localhost`는 내 PC가 아니다).
   - `application.properties`의 `spring.datasource.url` 값을 복사해 `localhost`만 `host.docker.internal`로 바꾼 뒤, `.env`의 `SPRING_DATASOURCE_URL=` 뒤에 붙이고 맨 앞 `#`을 지운다.
   - 예) `jdbc:oracle:thin:@localhost:1521:xe` → `jdbc:oracle:thin:@host.docker.internal:1521:xe`
   - 끝부분(`xe`·`XEPDB1` 등)은 PC마다 다르니 내 값 그대로 둔다. 공용 DB(다른 PC IP)면 이 줄은 건드리지 않는다.
5. 실제 모델로 점수를 내려면 모델 파일 5개를 `fastapi_server/artifacts/`에 넣는다([fastapi_server/README.md](fastapi_server/README.md) 「실제 모델 파일 받기」).
6. (선택) OpenAI 키는 Windows 환경 변수 `OPENAI_API_KEY`가 있으면 그 값을 쓴다. 없을 때만 `.env`의 `OPENAI_API_KEY`. 둘 다 없으면 AI 기능(쉬운 말로 보기 등)만 꺼진다.

---

## 3. 켜기·끄기 (저장소 맨 위에서)

```bash
docker compose up -d --build     # 처음, 또는 git pull로 코드를 받은 뒤 (처음은 라이브러리를 받느라 10분 이상)
docker compose up -d             # 코드가 그대로일 때
docker compose ps                # 상태 — fastapi가 healthy가 된 뒤 backend가 켜진다
docker compose logs -f backend   # 로그 보기 (Ctrl + C로 나옴). fastapi·frontend도 같은 방법
docker compose restart fastapi   # 모델 파일을 바꾼 뒤
docker compose down              # 끄기 (다음에 PC를 켜도 다시 켜지지 않는다)
```

**검색 서버(Elasticsearch)까지 켤 때** — 메모리를 약 1.1GB 더 쓴다.
```bash
docker compose --profile search up -d --build   # 이번만 켜기 (처음은 Elastic 이미지 약 700MB를 받는다)
docker compose --profile search down            # 끌 때도 --profile search (그냥 down이면 검색 서버가 남을 수 있다)
```
늘 켜려면(배포·시연 PC) `.env`에 `COMPOSE_PROFILES=search`를 적는다.

### 한 서비스만 다시 만들기
```bash
docker compose up -d --build frontend   # 화면 코드만 바꿨을 때
docker compose up -d --build backend    # backend 코드만 바꿨을 때
```

### 자동으로 다시 켜지는 것
`restart: unless-stopped`라서 한 번 켜 두면 **PC를 다시 켜도 Docker Desktop이 켜질 때 같이 켜진다.** 도커를 안 쓰는 날에는 `docker compose down`으로 끈다.
Docker Desktop을 로그인할 때 켜려면 Settings → General → "Start Docker Desktop when you sign in".

---

## 4. 잘 켜졌는지 확인

| 확인 | 방법 | 기대 |
|---|---|---|
| 서비스 상태 | `docker compose ps` | fastapi `healthy`, 나머지 `running` |
| 모델 | http://localhost:18000/v1/health | **`"modelLoaded": true`** (healthy만으로는 모델이 있다는 뜻이 아니다) |
| 화면 | http://localhost:18888 | 메인 화면이 뜨고 로그인된다 |
| 점수 | 로그인 → 신용 리포트 | 게이지·영역별 영향도·"이런 것부터 바꿔볼 수 있어요" 숫자가 나온다 |
| 검색(켰을 때) | 라운지 검색 | 결과가 나온다. backend 로그에 Elasticsearch 경고가 없다 |

---

## 5. 문제 해결

| 증상 | 원인 | 해결 |
|---|---|---|
| backend가 바로 꺼지고 로그에 `application.properties ... does not exist` | 설정 파일이 없거나 그 자리에 빈 폴더 | 2장 2번. 빈 폴더를 지우고 파일을 만든 뒤 `docker compose up -d` |
| backend 로그에 DB 연결 실패(`ORA-`, `Connection refused`) | 컨테이너가 `localhost`로 DB를 찾음 | 2장 4번 `SPRING_DATASOURCE_URL`(host.docker.internal). Oracle 리스너가 켜져 있는지도 본다 |
| 로그인은 되는데 회원 정보·시드가 깨져 보임 | `.env`의 개인정보 키가 팀 공용 값과 다름 | 2장 3번. STS Environment 탭 값과 똑같이 |
| 점수 산출이 실패하거나 `modelLoaded: false` | 모델 파일이 없음 | 2장 5번 후 `docker compose restart fastapi` |
| backend가 한참 안 켜짐(`Waiting`) | fastapi가 아직 healthy가 아님(10초마다 확인, 최대 2분) | `docker compose logs -f fastapi`로 오류 확인 |
| 코드를 받았는데 화면이 그대로 | 이미지를 다시 만들지 않음 | `docker compose up -d --build` (화면만이면 `--build frontend`) |
| `port is already allocated` | 같은 포트(18888 등)를 다른 프로그램이 씀 | 그 프로그램을 끄거나, 예전에 켠 같은 컨테이너를 `docker compose down` |
| `.env`가 없다는 오류 | Docker Compose가 2.24보다 오래됨 | Docker Desktop을 최신판으로 올린다 |
| AI 요약·용어 도우미가 "쓸 수 없어요" | OpenAI 키 없음 | 2장 6번. 키 없이도 나머지 기능은 정상 |
| 로그인을 몇 번 틀렸더니 다른 사람도 막힘 | nginx를 거치면 모든 접속이 한 주소로 보여 반복 시도 제한(FP-258)을 함께 씀 | 잠시 기다린다(`frontend/nginx.conf` 주석) |
| 검색 서버가 켜지다 멈춤 | 메모리 부족 | Docker Desktop의 메모리를 늘리거나 검색 서버 없이 켠다(검색은 기존 Oracle 방식) |

로그는 서비스마다 `docker compose logs -f <서비스>`로 본다. 문제를 팀에 물을 때는 **로그의 오류 줄만** 붙이고, `.env`·`application.properties`의 키 값은 붙이지 않는다.

---

## 6. 주의

- 컨테이너도 `application.properties`가 가리키는 DB에 기록한다. **공용 DB를 가리키면 로그인·점수 산출 기록이 공용 DB에 남으니**, 개인 시험은 로컬 DB로 한다.
- 간편 로그인 — `application.properties`의 모드를 따른다. 🆕 12/01 FP-291
  - **개발용(DEV, 기본)**: 가짜 제공자라 따로 등록할 것이 없다. 끝나면 `http://localhost:18888/oauth/callback`으로 돌아온다.
  - **실제 연동(REAL, Google·카카오·네이버)**: 컨테이너의 콜백 주소가 `http://localhost:18888/oauth/callback`(STS·Vite와 다름)이라, 각 제공자 콘솔의 리디렉션 URI에 이 주소도 등록해야 한다. 클라이언트 ID·시크릿(`AVENUE_SOCIAL_GOOGLE_CLIENT_ID` 등)은 `.env`에 적으면 backend로 넘어간다. 값이 없으면 그 제공자 버튼만 "쓸 수 없음"으로 돌아온다. 자세한 것은 `backend/src/main/resources/application.properties.example`.
  - **다른 PC·기기에서 시연(ngrok 등 공개 https 주소)** 🆕 12/03: Google은 `192.168.x.x` 같은 사설 IP·http 콜백을 막는다(`device_id and device_name are required for private IP`). `ngrok http 18888`로 받은 `https://xxxx.ngrok-free.app`을 쓰려면 `.env`에 `AVENUE_AUTH_SOCIAL_CALLBACKURL=https://xxxx.ngrok-free.app/oauth/callback`과 `AVENUE_CORS_ALLOWEDORIGINS=https://xxxx.ngrok-free.app`(견본은 `.env.example`)을 적고 `docker compose up -d`로 backend를 다시 만든다. 같은 콜백 주소를 세 제공자 콘솔에도 등록하고 그 주소로 접속한다. CORS 줄이 없으면 로그인 POST가 403이다. 끝나면 두 줄을 지우고 다시 `docker compose up -d`(기본 `localhost:18888`로 돌아온다). 서비스가 인터넷에 공개되므로 시연 때만 켠다.
- 시뮬레이터·신용 리포트 계산 결과는 저장되지 않는다(시연 계산). 모델 파일·DB만 같으면 STS로 켠 것과 같은 숫자가 나온다.

## 7. 시연 전 확인 (12/07)

1. `git pull` 후 `docker compose up -d --build` (검색까지 보이려면 `--profile search`)
2. `docker compose ps` 모두 정상, http://localhost:18000/v1/health 에서 `modelLoaded: true`
3. 시연 계정으로 신용 리포트를 **한 번 미리 열어 둔다** — AI 요약이 처음 한 번만 만들어지고(수 초) 그 뒤로는 저장본이 바로 나온다
4. 라이트·다크 테마, 비교 분석 팝업, 시뮬레이터 계산을 한 번씩 눌러 본다
5. 끝나면 `docker compose down` (검색 서버를 켰으면 `--profile search down`)
