# 검색 서버(Elasticsearch)를 팀 docker compose(FP-286)에 합침 — Docker로 켜면 라운지 검색이 Elasticsearch로 동작

- **날짜:** 2026-11-30
- **작성자:** 동주(C팀) / Claude Code
- **브랜치:** `feature-C/FP-304-elasticsearch` (Jira FP-304 아래 FP-305)
- **관련 N-ID:** N-06-1 (신용 라운지 글 검색)
- **관련 결정:** D-07(2차부터 라운지 검색에 Elasticsearch 8.10.4). 11/30 동주: 검색 서버는 루트 compose에 합치고, Docker로 켤 때는 검색을 켠 채(true)로 둔다. STS로 켤 때의 기본값(`avenue.search.enabled=false`)은 그대로

## 무엇을, 왜 바꿨나
- 범영 님 PR #194로 화면·backend·FastAPI를 `docker compose` 한 번으로 켜게 됐는데, 검색 서버는 `elasticsearch/docker-compose.yml`에 따로 있었다. 그래서 Docker로 켜면 검색이 기존 Oracle 방식으로만 돌았다(컨테이너 안의 `localhost:9200`은 내 PC가 아니다).
- 루트 `docker-compose.yml`에 `elasticsearch` 서비스를 넣고, backend가 그 서버를 쓰게 했다. 같은 정의가 두 곳에 생기지 않게 따로 있던 compose는 지웠다.
- backend는 켜질 때 검색 색인을 DB 기준으로 다시 만들기 때문에, 검색 서버가 준비(healthy)된 뒤 켜지게 했다.

## 바뀐 파일
| 파일 | 변경 내용 (1줄) |
|------|-----------------|
| `docker-compose.yml` | `elasticsearch` 서비스(8.10.4 + nori, 힙 512MB, `127.0.0.1:19200`, 상태 확인, `es-data` 볼륨), backend `depends_on`·`AVENUE_SEARCH_ENABLED`(기본 true)·`AVENUE_SEARCH_URL` 추가. 기존 세 서비스 설정은 그대로 |
| `elasticsearch/docker-compose.yml` | 삭제(루트 compose로 옮김) |
| `elasticsearch/README.md` | 「방법 ② Docker」를 루트 compose 기준으로(전체·검색 서버만 켜기, 주소 19200), 메모리 문구 |
| `backend/src/main/resources/application.properties.example` | 검색 설정 주석: Docker로 켜면 이 값은 쓰이지 않고, STS로 켤 때만 바꾼다(Docker 검색 서버면 19200) |
| `README.md` | 「Docker로 켜기」 주소 표에 19200 검색 서버, 안내 한 줄 |

## DB·API 변경
- DB: 없음
- API: 없음(검색 동작은 FP-306 그대로)
- 영향을 받는 기능·팀원: 범영(공통 compose 변경 확인, Docker 안내서에 검색 서버 추가 부탁), 전체(Docker로 켜면 컨테이너가 하나 더 뜨고 메모리를 약 1GB 더 씀)

## 확인
- 확인함(11/30, 이 PC Docker 29.9.3·compose v5.7.1): `docker compose config` 통과, backend에 `AVENUE_SEARCH_ENABLED: "true"`·`AVENUE_SEARCH_URL: http://elasticsearch:9200`이 들어감. `docker compose up -d --build elasticsearch` → healthy, `http://localhost:19200`이 8.10.4, 플러그인 analysis-nori 8.10.4, nori 분석 "신용점수를 올리는 방법" → 신용·점수·를·올리·는·방법, 컨테이너 메모리 약 1.09GiB
- 확인함(11/30, 전체 Docker·로컬 DB): `docker compose up -d --build` → backend가 FastAPI·검색 서버 healthy 뒤 시작, 로그 `Elasticsearch 8.10.4 연결 (http://elasticsearch:9200)`, `라운지 검색 색인 lounge_posts을(를) 다시 만들었습니다. 글 17건`(DB 보이는 글과 같은 번호). test 계정으로 `http://localhost:18080` 검색 — "신용 점수"·"신용점수"·"점수를"·"신용" 모두 44·45번 2건. `docker compose stop elasticsearch` 상태에서는 같은 검색이 오류 없이 기존 방식으로 대신 동작("신용 점수" 1건, "asd" 4건, 최신순)
- 처음 켤 때 겪은 것: `.env`가 없으면 backend가 JWT 키 없이 재시작을 반복하고, 로컬 DB인데 `.env`의 `SPRING_DATASOURCE_URL`을 `localhost`로 두면 DB 연결이 안 돼 색인이 빈다(`host.docker.internal`로 바꿔 해결, 안내서 4·5번)

## 다음 사람이 알아야 할 것
- Docker로 켠 검색 서버는 **19200**, zip(방법 ①)으로 켠 검색 서버는 9200이다. 둘을 같이 켜도 부딪히지 않는다.
- 메모리가 부족하면 `docker compose stop elasticsearch`. backend는 그대로이고 검색은 기존 Oracle 방식으로 대신한다(11/30 확인). `.env`로 검색만 끄는 안내는 넣지 않았다 — 컨테이너는 계속 떠서 메모리가 줄지 않는다(11/30 동주).
- 검색 서버가 healthy가 되지 않으면 backend도 켜지지 않는다(`depends_on: service_healthy`). `docker compose logs elasticsearch`부터 본다.
- 색인은 `es-data` 볼륨에 남지만 지워도 된다. backend가 켜질 때 다시 만든다.
- Elasticsearch 검색은 낱말 단위라 글자 일부만 맞는 글은 안 나온다(예: "asd"로 "asdfs", "123"으로 "12312"는 안 찾음). 기존 Oracle 검색은 찾았다. 필요하면 FP-306에서 정한다.

## 검수
> 검수 담당: 문서 담당자 · 형상 관리자 · 조장 (`README.md` 참고)

| 이름 | 역할 | 날짜 | 의견 |
|------|------|------|------|
| | | | |
