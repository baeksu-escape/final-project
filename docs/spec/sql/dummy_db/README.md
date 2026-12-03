# 서비스 DB DDL v0.3.2 더미 시드 — 별도 개발 스키마 권장

이 폴더는 시연용 더미 회원(400명)·기관 응답·시드 생성 도구를 둔다. 기준 DDL은 `avenue_ddl.sql`(v0.3.2 기반 개정, 표 50개)이다. 별도 Oracle 개발 스키마에 적재한다. 처음이면 [DB 구성 안내](../README.md)를 먼저 읽는다. 모델 학습용 CSV와는 용도가 다르다. 상세는 [README_DETAIL.md](README_DETAIL.md).

## 어떤 파일을 실행할까

| 상황 | 실행 |
|---|---|
| 처음 준비(빈 계정) | [setup_empty_db.sql](../setup_empty_db.sql) 하나를 F5로 실행(DDL → 시드 → 99_check). 기존 표·데이터가 있으면 중간에 멈춘다. `run_all.sql`은 기존 표를 지우고 다시 만든다 |
| 최신 표가 있고 시드 대상만 비어 있음 | `run_seed_only.sql`만 (DDL 재실행 금지) |
| 데이터가 있는 DB의 구조 변경 | 해당 ALTER SQL만 ([sql/README.md](../README.md)) |
| 버려도 되는 실험 DB 전체 초기화 | `run_all.sql` (**기존 데이터 삭제**) |

실행 후 맨 아래 `99_check.sql` 결과가 아래 「기준 행 수」와 같은지 확인한다.

**`run_seed_only.sql`은 `docs/spec/sql/dummy_db/` 폴더에서 연다.** 같은 스키마에서 실행한다. 사전 검사는 대상 표가 모두 있고 비어 있는지 확인하며, 하나라도 기존 행이 있으면 중단한다. 중간 COMMIT이 있어 오류가 나도 전체 롤백되지 않는다. 실패하면 무작정 재실행하지 말고 어디까지 적용됐는지 먼저 확인한다.

이미 시드를 적재한 DB의 소득·지출 값을 바꿀 때는 `../update_seed_user_input_v37.sql`을 실행한다.

## 기준 행 수 (99_check 기대값)

| 표 | 기대 행 수 | 표 | 기대 행 수 |
|---|---|---|---|
| 전체 표 | 50 | `USER_CONSENT` | 4000 |
| `APP_USER` | 401 (회원 400 + 관리자 1) | `USER_INCOME_MONTH` | 3304 |
| `USER_LOAN` | 203 | `USER_ASSET_SNAPSHOT` | 400 |
| `USER_CREDIT_PROFILE` | 318 | `DIM_FEATURE` | 77 (FS-DRAFT 39 + FS-V1 38) |
| `SCORE_GRADE_BAND` | 12 (CUT-0.1·0.2·0.3·0.4 × 3) | `SCORE_BAND_OFFER` | 3 (ACTIVE CUT-0.4) |
| `LOAN_PRODUCT` | 17 | `FACT_POLICY_RATE` | 34 |
| `GLOSSARY_TERM` | 21 | `CHATBOT_PRESET_QUESTION` | 4 |

나머지 표의 기대값은 `99_check.sql`에 있다.

## 바이트 동일·해시 규칙 (파일을 고칠 때)

- `01_create_tables.sql`은 `avenue_ddl.sql`의 바이트 동일 사본이다. `25_`·`26_`·`27_`~`29_`도 원본 SQL을 그대로 복사한 파일이다. 손으로 고치지 않는다. 원본을 고치면 사본도 같은 PR에서 맞춘다. 확인: `cmp docs/spec/sql/avenue_ddl.sql docs/spec/sql/dummy_db/01_create_tables.sql` (출력이 없으면 같다)
- 생성기가 쓰는 파일은 CRLF다. 원본 복사 파일(01·25~29·README)은 바이트를 그대로 둔다.
- `seed_report.json`의 `ddl_sha256`은 DDL의 CRLF를 LF로 바꾼 뒤 계산한다. PC 줄바꿈 설정과 관계없이 같은 값이 나온다. 구하는 명령:
  ```
  python -c "import hashlib,pathlib;print(hashlib.sha256(pathlib.Path('docs/spec/sql/avenue_ddl.sql').read_bytes().replace(b'\r\n',b'\n')).hexdigest())"
  ```

## 팀 개발 키로 시드 만들기 (PowerShell, 저장소 루트에서)

커밋용 시드를 새로 만드는 사람만 필요하다. 키 생성·공유, 생성 명령, 커밋 파일 목록은 [README_DETAIL.md](README_DETAIL.md)의 같은 절을 본다. 키·비밀번호는 명령 인자·로그·스크린샷에 남기지 않는다.

## 테스트

저장소 루트에서(cryptography가 설치된 Python): `python -B -m unittest discover -s docs/spec/sql/dummy_db/tools/tests -v`

생성기 명령과 옵션은 [README_DETAIL.md](README_DETAIL.md)에 있다.


## 자세한 내용

[README_DETAIL.md](README_DETAIL.md): 원천 매핑, 대출 없음·자산 NULL 규칙, 점수대 참고 범위, 카드 한도·근무기간, 납부 상태, 시연 계정, 개인정보 규격 전문, 키 생성·생성기 명령, 검사·적재 상세, 00·99 설명, 다음 사람 메모.
