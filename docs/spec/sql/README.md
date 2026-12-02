# 서비스 DB 구성과 합성 데이터 사용 안내

이 폴더는 서비스 DB 기준 DDL(`avenue_ddl.sql`, Oracle 21c, 표 50개), 기존 DB를 고치는 변경 SQL, 시연용 더미 시드(`dummy_db/`)를 둔다. 모든 데이터는 합성이며 실제 신용평가·대출 심사에 쓰지 않는다. 상세는 [README_DETAIL.md](README_DETAIL.md).

- **DDL:** 표·열·제약 정의. 기준 파일은 [avenue_ddl.sql](avenue_ddl.sql).
- **시드:** 정의된 표에 시연 데이터를 넣는다. 회원 시드는 [dummy_db/](dummy_db/README.md).
- **변경 SQL(`add_`·`alter_`·`update_` 등):** 데이터가 있는 기존 DB의 필요한 부분만 바꾼다.

## 처음 준비하는 경우 (새 로컬 DB)

빈 Oracle 계정에서 [setup_empty_db.sql](setup_empty_db.sql) 하나를 SQL Developer에서 열어 F5로 실행한다. 실행 후 맨 아래 `99_check.sql` 결과의 기대·실제 행 수가 기준 행 수와 같은지 확인한다. 12/02 작성자가 로컬 빈 계정에서 `setup_empty_db.sql`(이름 변경 후)을 끝까지 실행했고, 오류 없이 끝났으며 `99_check`의 기대·실제 행 수가 모든 표에서 일치했다(작성자 보고). 이름 변경 전 파일(`setup_new_db.sql`)도 같은 결과였다. 이 파일이 표 50개와 기준 데이터를 만들고, 더미 시드를 적재한 뒤 `99_check.sql`로 행 수를 보여 준다. `docs/spec/sql/` 폴더 구조를 그대로 둔다. 암호화 키는 SQL 실행에 필요 없고 backend를 켤 때만 필요하다.

**B. (선택) 모델 0.3으로 점수 내기:** 선택 절차는 [README_DETAIL.md](README_DETAIL.md)의 「B. (선택) 실제 모델 0.3로 점수를 내려는 경우」 절을 본다.

## 기존 DB 변경

데이터가 있는 DB에는 [README_DETAIL.md](README_DETAIL.md)의 「먼저 내 상황에 맞는 경로를 고른다」 표에서 필요한 한 행만 실행한다. `run_all.sql`은 기존 데이터를 지우므로 기존 DB에 쓰지 않는다.

## 공용 DB 적용 규칙

개발·단위 테스트는 **로컬 DB**에서 하고, 통합 테스트는 **공용 DB**(SQL Developer 접속 이름 BACKSU)에서 한다(팀 결정). 공용 DB는 최종 발표에도 쓴다.

1. 기존 DB용 변경 SQL이 든 PR이 **병합되면 작성자가** 공용 DB에 실행하고, 맨 아래 확인 조회가 기대값과 같은지 본다.
2. 실행한 뒤 **팀 디스코드 DB 변경 채널**에 한 줄(날짜 / 바뀐 것 / SQL / PR 번호)을 남기고, 그 글에 답글로 `공용 DB 적용 완료`를 단다. 형식은 [README_DETAIL.md](README_DETAIL.md).
3. 모델 전환·되돌리기(`activate_model_*`·`rollback_model_*`)와 등급 구간 ACTIVE 전환도 PR 작성자가 한다. 실행 전에 채널에 미리 알린다.
4. 오류가 나면 메시지를 채널에 남기고 멈춘다. 직접 지우거나 고치지 않는다.
5. DB 담당(범영)은 공용 DB에 SQL을 대신 실행하지 않고 검수만 한다.
6. 감사 표 `ACCESS_LOG`·`DDL_CHANGE_LOG`는 지우거나 고치지 않는다.

## DDL을 고칠 때

`avenue_ddl.sql`을 고치면 같은 PR에서 짝꿍 파일을 맞춘다. 체크리스트 전체는 [README_DETAIL.md](README_DETAIL.md).

- 사본 `dummy_db/01_create_tables.sql`은 원본과 바이트까지 같아야 한다. 확인: `cmp docs/spec/sql/avenue_ddl.sql docs/spec/sql/dummy_db/01_create_tables.sql` (출력이 없으면 같다)
- `dummy_db/seed_report.json`의 `ddl_sha256`과 `99_check.sql`의 표 기대값을 같은 숫자로 맞춘다([dummy_db/README.md](dummy_db/README.md)).
- 확인: 저장소 루트에서 `python -B -m unittest discover -s docs/spec/sql/dummy_db/tools/tests`
