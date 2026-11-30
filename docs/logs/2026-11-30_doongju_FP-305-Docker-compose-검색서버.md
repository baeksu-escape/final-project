# 검색 서버(Elasticsearch)를 팀 docker compose(FP-286)에 합침 — `--profile search`로 켜면 라운지 검색이 Elasticsearch로 동작, PR #200 리뷰 반영

- **날짜:** 2026-11-30
- **작성자:** 동주(C팀) / Claude Code
- **브랜치:** `feature-C/FP-304-elasticsearch` (Jira FP-304 아래 FP-305)
- **관련 N-ID:** N-06-1 (신용 라운지 글 검색)
- **관련 결정:** D-07(2차부터 라운지 검색에 Elasticsearch 8.10.4). 11/30 동주: 검색 서버는 루트 compose에 합친다. PR #200 리뷰 뒤 **Docker에서도 검색 서버는 기본 꺼짐**(`--profile search`·`.env`의 `COMPOSE_PROFILES=search`로 켬), **ES가 0건이면 기존 검색으로 한 번 더**. STS로 켤 때의 기본값(`avenue.search.enabled=false`)은 그대로

## 무엇을, 왜 바꿨나
- 범영 님 PR #194로 화면·backend·FastAPI를 `docker compose` 한 번으로 켜게 됐는데, 검색 서버는 `elasticsearch/docker-compose.yml`에 따로 있었다. 그래서 Docker로 켜면 검색이 기존 Oracle 방식으로만 돌았다(컨테이너 안의 `localhost:9200`은 내 PC가 아니다).
- 루트 `docker-compose.yml`에 `elasticsearch` 서비스를 넣고, backend가 그 서버를 쓰게 했다. 같은 정의가 두 곳에 생기지 않게 따로 있던 compose는 지웠다.
- backend는 켜질 때 검색 색인을 DB 기준으로 다시 만들기 때문에, 검색 서버를 켰으면 준비(healthy)된 뒤 켜지게 했다.
- PR #200 리뷰(3건) 반영
  - 검색은 선택 기능인데 검색 서버가 healthy가 안 되면 backend까지 안 켜졌다. 메모리도 늘 1GB를 썼다. → 검색 서버는 `profiles: ["search"]`로 기본 꺼짐, backend 의존은 `required: false`.
  - 색인 다시 만들기가 중간에 실패하면(빈 색인·반쪽 색인) 검색이 0건이나 일부만 나오는데 기존 검색으로 넘어가지 않았다. 다시 만드는 도중에 바뀐 글은 옛 내용으로 덮일 수 있었다. → **"준비됨" 표시**: 다시 만들기가 끝까지 성공해야 검색에 색인을 쓰고, 그동안 바뀐 글은 끝난 뒤 다시 맞춘다. 글 반영이 실패하면 backend를 다시 켤 때까지 기존 검색이다.
  - 없는 색인에 글이 들어가면 ES가 nori 없는 색인을 저절로 만들어 검색이 0건이 됐다. → `action.auto_create_index=false`.
  - `avenue.search.url`에 `http://`가 없거나 주소가 잘못되면 예외가 밖으로 나갔다(잘못된 주소는 서버 시작 실패). → `http://`를 붙이고, 잘못된 주소는 경고 후 기존 검색.
  - ES는 낱말 단위라 글자 일부("asd"→"asdfs")를 못 찾았다. → ES가 한 건도 못 찾으면 기존 검색으로 한 번 더 찾는다(11/30 동주).

## 바뀐 파일
| 파일 | 변경 내용 (1줄) |
|------|-----------------|
| `docker-compose.yml` | `elasticsearch` 서비스(8.10.4 + nori, 힙 512MB, `127.0.0.1:19200`, 상태 확인, `es-data` 볼륨, `profiles: ["search"]`, `action.auto_create_index=false`), backend `depends_on`(`required: false`)·`AVENUE_SEARCH_ENABLED`(기본 true)·`AVENUE_SEARCH_URL` 추가. 기존 세 서비스 설정은 그대로 |
| `elasticsearch/docker-compose.yml` | 삭제(루트 compose로 옮김) |
| `elasticsearch/README.md` | 「방법 ② Docker」를 루트 compose·`--profile search` 기준으로(켜기·끄기, 주소 19200, 첫 빌드 시간), 5장 표에 준비됨·0건이면 기존 검색 |
| `elasticsearch/run-windows.ps1` | `-Eaction.auto_create_index=false` |
| `.env.example` | 주석 처리된 `#COMPOSE_PROFILES=search`와 설명(검색 서버까지 늘 켜기) |
| `backend/src/main/resources/application.properties.example` | 검색 설정 주석: Docker로 켜면 이 값은 쓰이지 않고, STS로 켤 때만 바꾼다(Docker 검색 서버면 19200) |
| `README.md` | 「Docker로 켜기」 첫 빌드 시간, 주소 표에 19200 검색 서버, 검색 서버 켜는 법 한 줄 |
| `backend/.../community/service/LoungeSearchService.java` | `searchable()`(켜짐 + 색인 준비됨), `markReady()` |
| `backend/.../community/service/LoungeSearchIndexer.java` | 다시 만들기 성공 뒤 준비됨, 그동안 바뀐 글 다시 맞추기, 준비 안 됐으면 글 반영 건너뜀, 실패하면 준비 안 됨 |
| `backend/.../community/service/BoardService.java` | `list()`가 `searchable()`을 보고, ES 0건이면 기존 검색 |
| `backend/.../global/search/SearchProperties.java`·`SearchClient.java` | `http://` 붙이기, 잘못된 주소도 `SearchUnavailableException` |
| 테스트 4개(`LoungeSearchIndexerTest`·`LoungeSearchServiceTest`·`BoardServiceTest`·`SearchClientTest`) | 위 동작 테스트 추가(새 10개) |
| `docs/ai/decisions.md`·`docs/spec/api/api_definition.md` | D-07에 11/30 결정, COMM-01에 "0건이면 최신순 검색으로 한 번 더" |
| `docs/ai/features.md` | N-06-1 「🆕 11/28 2차」 줄에 11/30 결정(0건이면 기존 검색, Docker 기본 꺼짐) |
| `frontend/src/features/community/api/boardApi.js` | 주석만: "늘 최신순" → 검색 서버를 켜면 관련도순 |

## DB·API 변경
- DB: 없음
- API: 경로·요청·응답 필드는 그대로. COMM-01 검색어 검색에서 ES가 0건이면 기존 최신순 검색 결과를 준다(동작만, 정의서 2장 반영)
- 영향을 받는 기능·팀원: 범영(공통 compose 변경 확인, Docker 안내서에 검색 서버 켜는 법 추가 부탁), 전체(Docker는 그대로 3개만 켜짐. 검색 서버는 `--profile search`일 때만, 메모리 약 1.1GB)

## 확인
- 확인함(11/30, 이 PC Docker 29.9.3·compose v5.7.1): `docker compose config` 통과, backend에 `AVENUE_SEARCH_ENABLED: "true"`·`AVENUE_SEARCH_URL: http://elasticsearch:9200`이 들어감. `docker compose up -d --build elasticsearch` → healthy, `http://localhost:19200`이 8.10.4, 플러그인 analysis-nori 8.10.4, nori 분석 "신용점수를 올리는 방법" → 신용·점수·를·올리·는·방법, 컨테이너 메모리 약 1.09GiB
- 확인함(11/30, 전체 Docker·로컬 DB): `docker compose up -d --build` → backend가 FastAPI·검색 서버 healthy 뒤 시작, 로그 `Elasticsearch 8.10.4 연결 (http://elasticsearch:9200)`, `라운지 검색 색인 lounge_posts을(를) 다시 만들었습니다. 글 17건`(DB 보이는 글과 같은 번호). test 계정으로 `http://localhost:18080` 검색 — "신용 점수"·"신용점수"·"점수를"·"신용" 모두 44·45번 2건. `docker compose stop elasticsearch` 상태에서는 같은 검색이 오류 없이 기존 방식으로 대신 동작("신용 점수" 1건, "asd" 4건, 최신순)
- 확인함(11/30, PR #200 리뷰 반영 뒤): `./mvnw test` 713개 통과(실패 0, 새 테스트 10개). `docker compose config` — 프로필 없이 3개, `--profile search` 4개
- 확인함(11/30, Docker·로컬 DB, test 계정)
  - 프로필 없이 `docker compose up -d --build`: 3개만 뜨고 backend가 켜짐. 시작할 때 경고 4줄. "신용 점수" → 44번(기존 검색), 글을 써도 경고가 늘지 않음
  - `--profile search`(backend 다시 켬): 색인 18건 = DB, "신용 점수"·"신용점수" → 45·44번(관련도순), 새 글이 바로 검색됨
  - 검색 중 `docker compose stop elasticsearch` → 글 작성은 성공하고 경고 2줄 → ES를 다시 켜도 "신용 점수"가 44번(기존 검색) → backend를 다시 켜니 색인 19건, 45·44번
  - ES의 `action.auto_create_index`가 false, 없는 색인에 문서 넣기는 404
  - "asd"는 ES가 3건(28·2·3번)을 찾아 기존 검색으로 넘어가지 않았다. 기존 검색은 22번까지 4건이다 — 아래 "다음 사람" 마지막 줄의 한계
  - 확인용 글 47·48번은 삭제(행은 DELETED 상태로 남음)
- 처음 켤 때 겪은 것: `.env`가 없으면 backend가 JWT 키 없이 재시작을 반복하고, 로컬 DB인데 `.env`의 `SPRING_DATASOURCE_URL`을 `localhost`로 두면 DB 연결이 안 돼 색인이 빈다(`host.docker.internal`로 바꿔 해결, 안내서 4·5번)

## 다음 사람이 알아야 할 것
- Docker로 켠 검색 서버는 **19200**, zip(방법 ①)으로 켠 검색 서버는 9200이다. 둘을 같이 켜도 부딪히지 않는다.
- 검색 서버는 기본으로 안 켜진다. 배포·시연 PC는 맨 위 `.env`에 `COMPOSE_PROFILES=search`를 넣는다. `.env`의 `AVENUE_SEARCH_ENABLED=false`로 검색만 끄는 안내는 넣지 않았다 — 컨테이너는 계속 떠서 메모리가 줄지 않는다(11/30 동주).
- 검색 서버를 켰는데 healthy가 안 되면 backend는 기다리다 그대로 켜지고 검색은 기존 방식이다(`required: false`). `docker compose logs elasticsearch`부터 본다.
- 검색 중간에 ES를 끄거나 글 반영이 실패하면 **backend를 다시 켤 때까지** 기존 검색이다(색인을 다시 만들어야 DB와 맞으므로). ES를 다시 켠 뒤 `docker compose restart backend`. backend가 이미 켜진 채로 `--profile search`를 붙여 검색 서버만 나중에 켠 경우도 같다.
- 색인은 `es-data` 볼륨에 남지만 지워도 된다. backend가 켜질 때 다시 만든다.
- 색인은 이 backend를 거친 글 변경과 backend가 켜질 때만 갱신된다. 같은 DB를 쓰는 다른 PC의 backend나 SQL로 넣은 글은 다시 켜야 검색된다(PR #200 4차 리뷰, 코드는 그대로 두고 문서로 안내). **시연 전 확인은 `elasticsearch/README.md` 「6. 시연할 때」.**
- PC를 다시 켜서 Docker Desktop이 컨테이너를 알아서 켜면 켜는 순서가 지켜지지 않아 backend가 검색 서버보다 먼저 뜰 수 있다 → 다시 켤 때까지 기존 검색. 재시도 코드는 넣지 않고 6장에 `docker compose restart backend` 안내(5차 리뷰, 동주 11/30).
- 관련도 가산점 "낱말 모두"는 `cross_fields`로 제목·본문을 합쳐서 본다(5차 리뷰, 전에는 제목·본문 각각이라 나뉘어 있으면 가산점이 없었다).
  - 확인함(11/30, 바뀐 코드로 backend 다시 빌드, 로컬 DB): 제목 "대출…"+본문 "…금리…" 글(49)과 제목 "대출…"만 있는 글(50)을 쓰고 "대출 금리 크로스확인" 검색 → [49, 50]. 나중에 쓴 50보다 49가 위라 ES 관련도순으로 동작했고, backend 로그에 "라운지 검색 서버를 쓰지 못해" 경고 0건. 확인용 글 49·50은 삭제
- 실패 경고 두 줄(다시 만들기 실패·글 반영 실패)에도 색인 이름 `lounge_posts`를 넣었다. 확인 명령은 `docker compose logs --since 5m backend | findstr lounge_posts`의 마지막 줄을 본다(6차 리뷰: 예전 성공 줄에 속지 않게).
- Elasticsearch 검색은 낱말 단위라 글자 일부만 맞는 글은 못 찾는다(예: "asd"로 "asdfs"). ES가 한 건도 못 찾으면 기존 검색으로 한 번 더 찾아 이 경우는 나온다. 다만 ES가 다른 글을 한 건이라도 찾으면 일부만 맞는 글은 빠진다(일부 글자용 색인 칸은 필요하면 나중에 정한다).

## 검수
> 검수 담당: 문서 담당자 · 형상 관리자 · 조장 (`README.md` 참고)

| 이름 | 역할 | 날짜 | 의견 |
|------|------|------|------|
| | | | |
