# FP-325 가입 나이를 올해 기준 19세 이상으로(2026년 기준 2007년생까지)

- **날짜:** 2026-12-03
- **작성자:** 우찬 / Claude Code
- **브랜치:** `feature-A/FP-325-age-19-signup` (develop 550c9f2f, #236 반영에서 만듦)
- **관련 N-ID:** N-02-1(회원가입 출생연도·생일)
- **관련 결정:** decisions.md '가입 나이' 줄을 이번 구현에 맞춰 고침(12/03 FP-325)

## 무엇을, 왜 바꿨나
- 가입 나이를 "올해 기준 20세 이상"에서 **"올해 기준 19세 이상(연 나이 = 올해 − 출생연도)"**으로 낮췄다. 2026년에는 2007년생까지 가입할 수 있다.
- 생일은 지금처럼 따지지 않고 출생연도만 본다(팀 결정 A안 그대로). 화면 생일 칸 상한은 (올해 − 19)년 12월 31일이다.
- 화면(`validation.js`)·서버(`AccountRules`)의 `MIN_SIGNUP_AGE`를 20 → 19로 바꿨다. 오류 문구는 이 상수로 만들어져 "올해 기준 19세 이상(2007년생까지)"가 된다.
- DB 제약 `CK_APU_BIRTH_YEAR`의 상한을 2006 → 2007로 넓혔다(DDL C23). 넓히기만 해서 기존 행은 모두 통과한다.

## 바뀐 파일
| 파일 | 변경 내용 (1줄) |
|------|-----------------|
| `frontend/src/features/auth/validation.js` | `MIN_SIGNUP_AGE` 19, 주석의 20세·2006·(올해 − 20)을 19세·2007·(올해 − 19)로 |
| `backend/.../user/service/AccountRules.java` | `MIN_SIGNUP_AGE` 19, `maxBirthYear` 주석 (올해 − 19) |
| 시험 `AuthServiceTest` | `출생연도는_1930부터_올해_빼기_19까지`: 2007 통과·2008 거절(1930 통과·1929·null 거절 그대로) |
| 시험 `UserFixtures` | 고정 시각 주석의 출생연도 상한 2007 |
| `docs/spec/sql/avenue_ddl.sql`, `dummy_db/01_create_tables.sql`, `dummy_db/seed_report.json` | C23: `CK_APU_BIRTH_YEAR` 1930~2007, `APP_USER.BIRTH_YEAR`·`ASSESSMENT.AGE_BAND_CODE` 열 주석, 머리 이력, 사본 복사, `ddl_sha256` 갱신 |
| `docs/spec/sql/alter_app_user_birth_year_2007.sql` (새 파일) | 기존 DB용 alter(제약을 지우고 다시 만듦, 열 주석, 확인 SELECT, 다시 실행 가능) |
| `docs/spec/sql/README_DETAIL.md` | 「먼저 내 상황에 맞는 경로를 고른다」 표 한 줄 (표가 README.md가 아니라 이 파일에 있다) |
| `docs/ai/decisions.md`(CRLF 유지) | '가입 나이' 줄: 19세 이상·1930~2007, 이전 값 기록 |
| `docs/ai/features.md`(CRLF 유지) | N-02 두 곳 (올해 − 20) → (올해 − 19), DB 상한 2007 |
| (후속) `assessment/service/ScoreCalculationService.java` | `ageBandCode` 주석에서 가입 나이 숫자를 빼고 구간 설명만(30 미만 20S …). 코드 그대로 |
| (후속) `docs/spec/feature_definition.md` | 나이 표현 줄 "(1930–2007, 올해 기준 19세 이상 연 나이)" |
| (후속) `docs/spec/sql/dummy_db/tools/build_db.py` | 근무기간 주석에 "20세는 근무 시작 가정, 가입 나이(19세 이상, 2007년생까지)와 별개, 시드는 2006년생까지" 한 줄. 코드 그대로 |
| (후속2) `validation.js`, `AccountRules.java` | 출생연도·생일 오류 문구 3곳의 "올해 기준"을 "2026년 기준"으로(연도 고정). 나이 계산·"(N년생까지)" 계산은 그대로 |

## DB·API 변경
- **DB(C23)**: `APP_USER` 제약 `CK_APU_BIRTH_YEAR`를 `BIRTH_YEAR BETWEEN 1930 AND 2007`로 바꿨다. 열·표 수(50)는 그대로다. 열 주석 두 개를 고쳤다.
  - 기존 DB는 `alter_app_user_birth_year_2007.sql`을 실행한다. 실행하지 않은 DB에서는 새 코드로 2007년생이 가입하면 ORA-02290으로 거절된다.
  - SQL은 실행하지 않았다. 공용 DB는 PR 병합 뒤 작성자가 실행하고 DB 변경 채널에 남긴다.
- **API**: 경로·요청·응답 필드는 그대로다. AUTH 가입의 출생연도 검사 범위와 문구만 바뀐다(1930 ~ 올해 − 19).

## 확인
- **확인함**
  - 백엔드 전체 시험(`mvnw test`): 859건 통과, 실패 0, BUILD SUCCESS. `AuthServiceTest` 64건 포함. 후속(주석·문서 3곳) 뒤에도 다시 돌렸다(아래 보고).
  - DB 도구 시험 `python -B -m unittest discover -s docs/spec/sql/dummy_db/tools/tests`: 14건 중 13건 통과(DDL 사본·해시·표 목록 포함). `test_build_db`는 이 PC에 `cryptography`가 없어 불러오지 못했다(환경 문제, 시험 실패 아님).
  - `cmp avenue_ddl.sql dummy_db/01_create_tables.sql` 같음. alter의 열 주석 두 줄이 DDL과 글자까지 같음.
  - 프론트: `npm run lint` 오류 0, `npm run build` 성공(기존 큰 chunk 경고만).
  - 화면 검사 함수(가입 화면·가입 mock이 함께 씀)를 node로 직접 불러 확인: 올해 2026, 상한 2007, 생일 범위 1930-01-01 ~ 2007-12-31. 출생연도 2007·1930 통과, 2008·1929 "올해 기준 19세 이상(2007년생까지)…", 생일 2007-12-31 통과·2008-01-01 "올해 기준 19세 이상만 가입할 수 있습니다."
  - (후속2) 문구 "2026년 기준" 변경 뒤: 백엔드 전체 859건 통과, `npm run lint` 오류 0, `npm run build` 성공. node 확인에서 출생연도 2008·1929는 "2026년 기준 19세 이상(2007년생까지)…", 생일 2008-01-01은 "2026년 기준 19세 이상만 가입할 수 있습니다."가 나왔고, 2007·2007-12-31은 통과했다. 이 문구를 그대로 비교하는 시험은 없다.
- **확인 못 함**
  - 실제 Oracle에서 DDL·alter를 실행하지 않았다(지시).
  - 브라우저로 가입 화면을 띄워 보지는 않았다. `npm run dev`로 생일 2007-12-31·2008-01-01을 넣어 확인하면 된다.

## 다음 사람이 알아야 할 것
- 19세(2007년생)는 점수 산출·비교에서 연령대 `20S`('20대')로 묶인다(`ScoreCalculationService.ageBandCode`는 30 미만을 모두 20S로 둔다). 점수 산출 나이 계산과 연령대는 지시대로 바꾸지 않았다.
- ~~`ScoreCalculationService` 208행 주석은 고치지 않았다~~ → 후속에서 가입 나이 숫자를 빼고 구간 설명만 남겼다(코드 그대로).
- FastAPI 입력 `age`에는 범위 검사가 없어 19도 받는다. 학습 데이터에 19세가 있었는지는 확인하지 않았다.
- ~~`feature_definition.md`·`build_db.py` 주석은 그대로 두었다~~ → 후속에서 맞췄다. `build_db.py`의 "20세"는 가입 나이가 아니라 근무 시작 가정이다(코드 `(2026 − 출생연도 − 20) × 12`). 코드와 맞도록 20세는 그대로 두고 가입 나이와 별개라는 설명만 더했다(12/03 사용자 결정). 시드 회원 400명의 출생연도는 1967~2006이다.
- DDL 상한은 여전히 고정 연도(2007)라 2027년이 되면 화면·서버 상한(2008)과 다시 어긋난다(기존 TODO 그대로).
