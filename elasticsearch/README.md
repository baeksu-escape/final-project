# Avenue 검색 서버 (Elasticsearch)

2차 개발(FP-304)에서 **신용 라운지 글 검색**에 쓰는 검색 서버다. 한글 분석기 nori로 "대출이 어렵나요"에서 "대출"·"어렵"처럼 낱말을 나눠 찾는다.

```
브라우저(React) → Spring Boot(8080) → Oracle DB
                         └→ Elasticsearch(9200)  ← 설정으로 켰을 때만
```

- **버전 8.10.4** — Spring Boot 3.2.5가 관리하는 클라이언트 버전과 같다(`docs/ai/decisions.md` D-07).
- **띄우지 않아도 된다.** 백엔드 설정 `avenue.search.enabled`는 기본 `false`이고, 꺼져 있으면 라운지 검색은 지금처럼 Oracle로 동작한다. 검색 기능을 맡거나 시연하는 PC만 띄운다.
- 개발·시연용이라 **보안(비밀번호·HTTPS)을 끄고** 이 PC(`127.0.0.1`)에만 연다. 실제 서비스처럼 외부에 열지 않는다.
- 메모리는 zip(방법 ①)이 자바 힙 기본 1GB(부족하면 `-Heap 512m`), Docker(방법 ②)는 힙 512MB이고 컨테이너 전체로는 약 1.1GB를 쓴다(11/30 측정).

## 1. 띄우기

### 방법 ① Windows zip (Docker 없이)
1. [Elastic 다운로드](https://www.elastic.co/downloads/past-releases/elasticsearch-8-10-4)에서 `elasticsearch-8.10.4-windows-x86_64.zip`을 받아 **저장소 밖**에 푼다. 예: `C:\workspace\tools\elasticsearch-8.10.4`
   - 자바가 들어 있어 따로 설치할 것이 없다.
2. 한글 분석기 설치 (처음 한 번)
   ```powershell
   & C:\workspace\tools\elasticsearch-8.10.4\bin\elasticsearch-plugin.bat install analysis-nori
   ```
3. 실행 (이 폴더에서, 창을 켜 둔다. 끄려면 `Ctrl+C`)
   ```powershell
   .\run-windows.ps1 -EsHome C:\workspace\tools\elasticsearch-8.10.4
   ```
   - 스크립트 실행이 막혀 있으면 그 창에서만 `Set-ExecutionPolicy -Scope Process Bypass` 후 다시 실행한다.

### 방법 ② Docker (팀 compose, 🆕 11/30)
검색 서버는 저장소 맨 위 `docker-compose.yml`(FP-286)에 `elasticsearch` 서비스로 들어 있다. 이 폴더의 `Dockerfile`로 이미지를 만든다(8.10.4 + nori, 자바 힙 512MB).
**기본으로는 켜지지 않는다**(`profiles: ["search"]`). 검색은 선택 기능이라 메모리가 부족한 PC도 화면·backend는 그대로 켜진다.
- Docker Desktop(Windows는 AMD64, WSL 2)을 설치하고 켠다. "Virtual Machine Platform" 오류가 나면 관리자 PowerShell에서 `wsl --install` → 재부팅 → 다시 설치.
- **설치 전에 열려 있던 터미널·VS Code는 다시 연다.** 그대로 쓰면 `docker-credential-desktop ... not found in %PATH%` 오류가 난다.

저장소 맨 위에서:
```
docker compose --profile search up -d --build        # 전체 + 검색 서버. 라운지 검색이 Elasticsearch로 켜진다
docker compose --profile search up -d elasticsearch  # 검색 서버만 (backend는 STS로 켤 때)
docker compose --profile search down                 # 검색 서버까지 끄기
```
- 늘 켜려면(배포·시연 PC) 맨 위 `.env`에 `COMPOSE_PROFILES=search`. 그러면 `--profile search` 없이 `docker compose up -d`만 해도 검색 서버까지 켜진다. 다시 끄려면 그 줄을 지우고 `docker compose --profile search down` → `docker compose up -d`.
- 처음 한 번은 Elastic 이미지(약 700MB)와 nori를 받느라 몇 분 더 걸린다.
- backend가 이미 켜져 있을 때 검색 서버만 나중에 켰으면 `docker compose restart backend`. backend는 켜질 때만 색인을 만들어서, 그 전까지는 기존 검색이다.
- Docker로 켠 검색 서버 주소는 **`http://localhost:19200`**이다(zip으로 켠 9200과 겹치지 않게). STS backend가 이 서버를 쓰려면 `application.properties`에 `avenue.search.url=http://localhost:19200`.
- 검색 서버를 켜고 전체를 Docker로 켜면 backend는 검색 서버가 준비된 뒤 켜지고, 검색 설정을 compose가 넘긴다(`AVENUE_SEARCH_ENABLED` 기본 true, 주소 `http://elasticsearch:9200`). 검색 서버를 안 켰거나 준비에 실패해도 backend는 켜지고, 시작할 때 경고 한 번만 남긴 채 기존 Oracle 검색으로 동작한다.
- 색인은 `es-data` 볼륨에 남지만, 지워도 backend가 켜질 때 DB 기준으로 다시 만든다.

## 2. 확인
```
curl http://localhost:9200                 # "number" : "8.10.4"
curl http://localhost:9200/_cat/plugins    # analysis-nori
```
Docker로 켰으면 9200 대신 19200이다(이 장의 다른 `curl`도 같다).
PowerShell에서는 `curl.exe`로 쓴다.

## 3. 백엔드와 연결
1. `backend/src/main/resources/application.properties`(각자 파일)에 한 줄을 바꾼다.
   ```
   avenue.search.enabled=true
   ```
   주소가 다르면 `avenue.search.url`도 고친다(기본 `http://localhost:9200`).
2. 백엔드를 켜면 로그에 다음이 나온다.
   - `Elasticsearch 8.10.4 연결 (http://localhost:9200)`
   - `Elasticsearch 색인 lounge_posts 만듦` (다음부터는 `있음`)
   - `라운지 검색 색인 lounge_posts을(를) 다시 만들었습니다. 글 N건` (아래 5장)
3. 한글 분석 확인
   ```
   curl -X POST http://localhost:9200/lounge_posts/_analyze -H "Content-Type: application/json" -d "{\"analyzer\":\"lounge_korean\",\"text\":\"대출이 어렵나요\"}"
   ```

Elasticsearch가 꺼져 있거나 주소가 틀리면 백엔드는 그대로 켜지고 `Elasticsearch를 준비하지 못했습니다` 경고만 남는다.

## 4. 색인 정의
| 색인 | 정의 파일 | 쓰는 곳 |
|---|---|---|
| `lounge_posts` | `backend/src/main/resources/search/lounge-posts.json` | 신용 라운지 글 검색 (FP-304) |

- 다른 기능이 검색을 쓰려면 정의 파일 하나와 `SearchIndexDefinition` 빈 하나를 더한다(예: `backend/.../community/service/LoungeSearchIndex.java`). 공통 색인 준비(`SearchIndexInitializer`)는 색인이 **없을 때만** 만든다. 연결 코드는 `backend/.../global/search/`에 있다.

## 5. 라운지 검색이 동작하는 방식 (FP-306)
**DB(Oracle)가 원본이고, Elasticsearch 색인은 검색용 사본이다.** 사본이 틀어져도 백엔드를 다시 켜면 맞춰진다.

| 언제 | 무엇을 | 코드 |
|---|---|---|
| 백엔드를 켤 때 | `lounge_posts`를 지우고 정의 파일로 다시 만든 뒤, DB의 **보이는 글 전부**를 한 번에 넣는다. **끝까지 성공해야** 검색에 색인을 쓰고(그동안 바뀐 글은 끝난 뒤 다시 맞춘다), 그 전·실패 뒤에는 기존 Oracle 검색이다. 로그: `라운지 검색 색인 lounge_posts을(를) 다시 만들었습니다. 글 N건` | `LoungeSearchIndexer.onReady` |
| 글 작성·수정·삭제, 신고 자동 숨김, 관리자 삭제·반려 | 저장이 끝난(커밋) 뒤 DB에서 그 글을 다시 읽어 **보이는 글이면 넣고, 아니면 지운다**. 실패하면 백엔드를 다시 켤 때까지 기존 검색으로 바꾼다(색인이 DB와 어긋났으므로) | `LoungeSearchIndexer.onPostChanged` |
| 라운지에서 검색어를 넣을 때 | ES에서 글 번호·건수를 받고 → DB에서 그 글들을 읽어 **관련도순**으로 보여 준다. DB에서 이미 숨겨진 글은 뺀다. **ES가 한 건도 못 찾으면** 기존 Oracle 검색으로 한 번 더 찾는다(글자 일부만 맞는 글 "asd"→"asdfs", 조사만 넣은 검색, 11/30 동주) | `BoardService.list` → `LoungeSearchService` |
| 검색 서버가 꺼져 있거나 실패할 때 | 경고 로그만 남기고 기존 Oracle 검색(최신순)으로 대신한다 | 같음 |

- 검색 서버는 없는 색인에 글이 들어오면 색인을 저절로 만들지 않게 띄운다(`action.auto_create_index=false`, compose·`run-windows.ps1`). 저절로 만든 색인은 nori가 없어 검색이 0건이 되기 때문이다.
- 주소를 `127.0.0.1:9200`처럼 `http://` 없이 적어도 붙여 준다. 그 밖의 잘못된 주소는 경고만 남기고 기존 검색이다.
- **색인은 이 backend를 거친 글 변경과, 이 backend가 켜질 때만 갱신된다.** 같은 DB를 쓰는 다른 PC의 backend나 SQL로 넣은 글은 이 backend를 다시 켜야 검색된다.
- 거의 동시에 같은 글을 두 번 고치면 색인에 옛 내용이 남을 수 있다. 숨김·삭제 글은 DB에서 다시 걸러 화면에 나오지 않고, 검색 건수만 어긋날 수 있다.

## 6. 시연할 때
검색을 켠 PC(시연 PC) 한 대로 시연한다는 기준이다.
1. 시드 SQL 등 데이터를 **다 넣은 뒤에** 시연 PC에서 켠다. 맨 위 `.env`에 `COMPOSE_PROFILES=search`를 넣고 `docker compose up -d`.
2. 색인이 만들어졌는지 본다: `docker compose logs --since 5m backend | findstr lounge_posts`의 **마지막 줄**이 `다시 만들었습니다. 글 N건`이면 된 것이다. `다시 만들지 못했습니다`·`맞추지 못했습니다`면 검색은 기존 방식이다.
   - `--since 5m`(최근 5분)을 붙여야 예전 성공 기록에 속지 않는다. 켠 지 5분이 넘었으면 숫자를 늘린다(예: `--since 30m`).
   - **PC를 다시 켰으면**(Docker Desktop이 컨테이너를 알아서 켠 경우) `docker compose restart backend` 뒤에 이 로그를 다시 본다. 이때는 검색 서버가 준비되기 전에 backend가 먼저 켜질 수 있고, 그러면 다시 켤 때까지 기존 검색이다(켜는 순서는 `docker compose up` 때만 지켜진다).
3. 글 쓰기·검색은 **시연 PC 화면에서만** 한다. 다른 PC의 backend로 같은 DB에 쓴 글은 시연 PC 검색에 안 나온다(위 5장).
4. 한 PC에서 STS backend와 Docker backend를 **같은 검색 서버(19200)에 같이 붙이지 않는다.** 나중에 켠 쪽이 자기 DB 기준으로 색인을 덮는다.
5. 시연 중 검색 서버가 꺼졌다 켜졌거나 "색인을 맞추지 못했습니다" 경고가 보이면 `docker compose restart backend`. 저절로 Elasticsearch 검색으로 돌아오지 않는다.
6. 검색 서버를 안 켠 PC에서 backend 시작 때 보이는 "Elasticsearch를 준비하지 못했습니다" 경고는 **정상**이다(기존 검색으로 동작).

**관련도순:** 낱말이 하나라도 들어간 글을 찾고, 낱말이 **모두** 들어간 글(제목·본문을 합쳐서) → 낱말이 **그대로 이어진** 글일수록 위로 올린다. 제목에 나온 낱말은 본문보다 2배로 친다. 점수가 같으면 최신순.

**직접 확인** (백엔드를 켠 뒤)
```
curl http://localhost:9200/lounge_posts/_count                       # 보이는 글 수와 같아야 한다
curl -X POST http://localhost:9200/lounge_posts/_search -H "Content-Type: application/json" -d "{\"query\":{\"match\":{\"title\":\"대출\"}}}"
```
화면에서는 신용 라운지 검색칸에 낱말을 넣어 본다(프론트 `VITE_USE_MOCK=false`). 검색어가 없는 목록과 '내가 쓴 댓글' 검색은 지금처럼 Oracle이다.
