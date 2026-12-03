> 짧은 안내는 [README.md](README.md)를 본다. 이 파일은 상세 내용 전문이다.

# 서비스 DB 구성과 합성 데이터 사용 안내

이 문서는 DB 구조, 모델 학습용 합성 데이터, 서비스 시연용 더미 데이터를 구분하고 상황에 맞는 실행 순서를 안내한다. 모든 고객·회원 데이터는 합성 데이터이며 실제 신용평가·대출 심사에 사용하지 않는다.

## 왜 이렇게 나눴나

전체 서비스 DDL이 나오기 전에는 실험과 화면 개발에 필요한 데이터를 먼저 사용하려고 더미 DB에 테이블 생성과 시드 적재를 함께 묶었다. 현재는 전체 서비스 DDL이 있으므로 **테이블 구조의 기준과 데이터를 채우는 절차를 분리**한다.

- **DDL:** 테이블·열·제약을 정의한다. 기준 파일은 [avenue_ddl.sql](avenue_ddl.sql)이다.
- **시드:** 이미 정의된 테이블에 개발·시연용 데이터를 넣는다. 회원 시드는 [dummy_db/](dummy_db/README.md)에 둔다.
- **ALTER:** 이미 데이터를 사용 중인 DB의 구조를 필요한 부분만 바꾼다. 해당 변경용 SQL을 별도로 적용한다.

`dummy_db/01_create_tables.sql`은 별도로 설계한 DB가 아니라 원본 DDL의 바이트 동일 사본이다. 생성기가 원본 DDL을 복사해 묶음을 만들며, 사본만 독립적으로 수정하지 않는다. `run_all.sql`은 실험용 DB를 한 번에 초기화하기 위한 편의 경로로 남긴다.

## 데이터는 두 용도로 구분한다

| 구분 | 모델 학습용 합성 데이터 | 서비스용 더미 회원 데이터 |
|---|---|---|
| 목적 | 모델 학습·평가, 합성 규칙과 가정 검증 | 가입·입력·조회·기관 불러오기·점수 산출 흐름 시연 |
| 사용하는 형태 | CSV 모델 표·상세 원천·열 역할표 | DB 적재용 SQL 시드·기관 응답 JSONL |
| 위치·사용법 | [fastapi_server/data/README.md](../../../fastapi_server/data/README.md)의 전달 묶음을 받아 `fastapi_server/data/training/`에 둔다 | [dummy_db/README.md](dummy_db/README.md)의 적재 절차를 따른다 |
| 생성 과정 | [data_generation/README.md](../../../fastapi_server/data_generation/README.md)의 생성·검증·전달 묶음 절차 | 같은 생성 패키지의 `service_dummy/` 원천을 `dummy_db/tools/build_db.py`로 DB 시드에 매핑 |

학습용 CSV를 회원 테이블에 적재하는 것이 아니며, 서비스 더미 회원(`MEM…`)은 모델 학습에 쓰지 않는다. 서비스용 더미도 원천에는 CSV 등이 있지만 DB에서 사용할 때 SQL 시드로 바꾼다. [기관 응답 더미](dummy_db/external_api/README.md)는 회원이 동의하고 불러오는 과정을 시연하기 위한 자료다.

## 처음 준비하는 경우 (새 로컬 DB) — 여기서 시작

내 PC의 Oracle에 **빈 스키마**를 새로 쓰는 경우다. 처음에는 `setup_empty_db.sql` 하나를 SQL Developer에서 열어 F5로 실행한다. 아래 1·2 표는 그 파일이 차례로 실행하는 내용이다. 12/02 작성자가 로컬 빈 계정에서 `setup_empty_db.sql`(이름 변경 후)을 끝까지 실행했고, 오류 없이 끝났으며 `99_check`의 기대·실제 행 수가 모든 표에서 일치했다(작성자 보고). 이름 변경 전 파일(`setup_new_db.sql`)도 같은 결과였다. 아래 「먼저 내 상황에 맞는 경로를 고른다」 표는 **이미 데이터가 있는 기존 DB**를 고칠 때만 본다(새 DDL에는 대부분 이미 반영돼 있다).

**준비:** 이 저장소를 받은 상태에서 `docs/spec/sql/` 폴더 구조를 그대로 둔다(시드 파일이 서로의 상대 위치를 쓴다). 개인정보 암호화 키는 시드에 이미 반영돼 있어 SQL 실행에는 필요 없고, backend를 켤 때만 필요하다.

**A. 기본 준비 (화면·로그인·점수 산출 확인용, 모델은 Mock `DEV-DUMMY`)**

| 순서 | 실행할 파일 | 하는 일 |
|---|---|---|
| 1 | [avenue_ddl.sql](avenue_ddl.sql) | 테이블 50개와 기준 데이터(등급 구간 `CUT-0.4` ACTIVE, 모델 `DEV-DUMMY` ACTIVE, `LGBM-BASE-0.1` CANDIDATE 등) 생성 |
| 2 | [dummy_db/run_seed_only.sql](dummy_db/run_seed_only.sql) | 더미 회원 400명·상품·피처 사전 시드 적재. 마지막에 `99_check.sql`이 행 수를 보여 준다 |

시드에는 근무기간과 v3.7.0 소득·지출 값이 이미 들어 있어 `update_seed_*`·`alter_*` 파일은 실행하지 않는다. 용어 사전·질문 버튼·정책금리(run_seed_only.sql에 포함)은 `run_seed_only.sql`(`dummy_db/27`~`29`)이 시드에 이미 포함한다. `99_check.sql`의 기대값은 GLOSSARY_TERM 21, CHATBOT_PRESET_QUESTION 4, FACT_POLICY_RATE 34다.

**B. (선택) 실제 모델 0.3로 점수를 내려는 경우** — 먼저 fastapi_server에 모델 파일을 받아 `/v1/health`가 `"modelLoaded": true`, 모델 버전 0.3인지 확인한다([fastapi_server/README.md](../../../fastapi_server/README.md)). 그다음 위 A를 마친 DB에서 `register_model_lgbm_base_0_3.sql` → `load_model_eval_sample_lgbm_base_0_3.sql` → `update_model_metrics_same_label_lgbm_base_0_3.sql` → `activate_model_lgbm_base_0_3.sql` → `load_seed_assessment_lgbm_base_0_3.sql` 순서로 실행한다(자세한 조건은 아래 표 각 행). 이 단계를 안 해도 화면은 Mock 모델로 동작한다. 공용 DB는 따로 정한 일정에 맞춰 적용한다.

실행하다 오류가 나면 다시 실행하거나 초기화하지 말고 어디까지 적용됐는지 먼저 확인한다(아래 「일반적인 최초 준비 순서」 끝의 COMMIT·IDENTITY 안내).

> ⚠️ 위 순서는 각 SQL 파일의 머리말을 읽고 정리한 것이며, 빈 Oracle 스키마에서 처음부터 끝까지 실제로 실행해 확인하지는 않았다. 막히면 DB 담당(범영)에게 알려 달라.

## 먼저 내 상황에 맞는 경로를 고른다

이미 사용 중인 DB(데이터가 있거나 옛 DDL로 만든 DB)에 무엇을 실행해야 하는지 고르는 표다. 새 로컬 DB는 위 「처음 준비하는 경우」를 따른다.

| 상황 | 사용할 경로 | 주의할 점 |
|---|---|---|
| 새 개발 스키마에 서비스 테이블과 더미 회원 데이터를 처음 준비 | `avenue_ddl.sql` → `dummy_db/run_seed_only.sql` | 같은 스키마에서 실행한다. DDL 내장 기준 데이터는 유지하고 시드 대상 테이블은 비어 있어야 한다 |
| 테이블은 이미 최신 DDL로 만들어졌고 시드 대상 테이블이 비어 있음 | `dummy_db/run_seed_only.sql` | 원본 DDL을 다시 실행하지 않는다. 대상 테이블이 없거나 한 곳이라도 데이터가 있으면 시드 실행 전에 중단한다 |
| 데이터가 있는 기존 DB에 이번 자산·대출 상태 변경만 적용 | [alter_user_asset_snapshot_no_loan.sql](alter_user_asset_snapshot_no_loan.sql) | 테이블·데이터를 유지한다. 기존 행의 새 `NO_LOAN_YN`은 NULL이며 Y/N 보정은 하지 않는다 |
| 데이터가 있는 기존 DB에 자산 4종 열(`USER_ASSET_SNAPSHOT` 예금·적금·투자·부동산·보증금·기타 자산, DDL C13)만 추가 | [alter_user_asset_snapshot_breakdown.sql](alter_user_asset_snapshot_breakdown.sql) | 스키마 소유자로 한 번 실행한다(공용 DB는 DB 담당). 기존 행의 새 4개 열은 NULL로 남고 총자산은 그대로다. 이미 열이 있으면 오류로 멈춘다. 새로 DDL을 실행하는 DB에는 필요 없다 |
| 데이터가 있는 기존 DB에 대출 상품 문구 보강만 적용 | [update_loan_product_copy.sql](update_loan_product_copy.sql) | LP001~LP017의 ID·코드 대응을 확인한 뒤 지정 문구와 상품 특징만 갱신한다. 자동 실행 묶음에는 연결하지 않는다 |
| 데이터가 있는 기존 DB에 시드 회원 근무기간만 채우기 🆕 11/24 | [update_seed_user_work_period.sql](update_seed_user_work_period.sql) | 시드 회원 400명(`DUMMY_YN='Y'`)의 `WORK_PERIOD_MONTHS`를 나이·직군에 맞는 회원별 합성 값(자영업자·프리랜서 최소 12개월)으로 채운다(NULL·직군 고정값 모두 덮어씀). 같은 계산식이라 다시 실행해도 결과가 같다. 직접 가입한 회원은 건드리지 않는다. |
| 11/30 전에 시드를 적재한 DB의 시드 회원 소득·총자산·지출·간편결제·사회보험 값을 새 시드로 바꾸기 🆕 11/30 | [update_seed_user_input_v37.sql](update_seed_user_input_v37.sql) | v3.7.0 소득·지출 규칙(29세 이하 총자산 0.5배)을 적용한 값이다. 자산 4종 열(DDL C13)이 먼저 있어야 한다. 시드 회원이 400명이 아니면 멈춘다. 이전 시드 값 그대로인 행만 바꾸고(화면에서 고친 값·다시 불러온 행·삭제된 행은 건너뜀) 다시 실행해도 같다. 표별 `바꿈 · 이미 새 값 · 건너뜀` 수를 확인한다. **공용 DB는 모델 0.3 전환·0.3 시드 평가 적재와 한 번에 적용한다**(먼저 적용하면 0.2 시드 평가와 입력이 어긋난다). 새로 시드를 적재하는 DB에는 필요 없다 |
| 비교 분석용 시드 회원 점수 넣기(일괄 산출 없이) 🆕 11/24 | [load_seed_assessment_lgbm_base_0_2.sql](load_seed_assessment_lgbm_base_0_2.sql) | 근무기간 SQL 다음에 실행한다. 범영 로컬에서 모델 LGBM-BASE-0.2로 일괄 산출한 시드 회원 318명(대안 데이터 동의 회원)의 평가와 항목 12,084행을 넣는다. 이미 그 회원의 같은 모델 점수가 있으면 건너뛰므로 다시 실행해도 중복이 없다. 모델이 바뀌면 [export_seed_assessment.sql](export_seed_assessment.sql)로 다시 뽑는다(로컬 일괄 산출 결과 필요). |
| (위 파일을 다시 뽑을 때만) 🆕 11/24 | [export_seed_assessment.sql](export_seed_assessment.sql) | 읽기만 한다. 일괄 산출을 마친 로컬 DB에서 F5로 실행하면 `C:\temp\load_seed_assessment.sql`이 만들어진다. |
| 데이터가 있는 기존 DB에 산출 불가 사유 `ALT_DATA_EMPTY` 1행만 추가 | [add_not_scorable_reason_alt_data_empty.sql](add_not_scorable_reason_alt_data_empty.sql) | 이미 있으면 넣지 않으므로 다시 실행해도 된다. 새로 DDL을 실행하는 DB에는 필요 없다 |
| 금융 용어 사전(쉬운 금융사전 N-30, FP-180) 넣기 | [add_glossary_term.sql](add_glossary_term.sql) | 시드에 이미 포함되어 있다(`run_seed_only.sql`이 `dummy_db/27_seed_glossary_term.sql`로 넣는다). `GLOSSARY_TERM` 21행(합성 교육용 문구)이며 같은 용어는 문구를 덮어써 다시 실행해도 같은 결과다. 🆕 11/30(FP-157) '성수기·비수기'를 '소득이 가장 많은 달·적은 달'로 이름 변경(옛 행은 파일 앞부분이 바꾸거나 지움), '순자산 대비 부채 비율' 추가. 적용 후 `99_check.sql`의 `GLOSSARY_TERM` 기대값(21)과 같아야 정상 |
| 데이터가 있는 기존 DB에 피처 세트 `FS-V1`(DRAFT)과 모델 버전 `LGBM-BASE-0.1`(CANDIDATE) 추가 | 1단계 [add_fs_v1_feature_set.sql](add_fs_v1_feature_set.sql), 2단계 [seed/avenue_seed_dim_feature_fs_v1.sql](seed/avenue_seed_dim_feature_fs_v1.sql) | 1단계는 이미 있으면 넣지 않아 다시 실행해도 된다. **2단계 `DIM_FEATURE` 38행은 한 번만** 실행한다(다시 실행하면 PK 중복). 서비스는 바뀌지 않는다(ACTIVE 모델은 그대로, 전환은 activate SQL이 따로). 새로 DDL을 실행하는 DB는 `run_seed_only.sql`이 포함한다 |
| 데이터가 있는 기존 DB에 게시글 본문 열 변경(`BOARD_POST.CONTENT` CLOB → `VARCHAR2(1300 CHAR)`, DDL C9)만 적용 | [alter_board_post_content_varchar2.sql](alter_board_post_content_varchar2.sql) | 글 데이터는 유지한다. 1300자를 넘는 글이 있으면 자르지 않고 멈춘다. 이미 바뀐 DB에서 다시 실행해도 된다. `CONTENT`는 표의 맨 뒤 열이 된다 |
| 용어 도우미 질문 버튼 4개(N-32-1, FP-181) 넣기 | [add_chatbot_preset_question.sql](add_chatbot_preset_question.sql) | 시드에 이미 포함되어 있다(`run_seed_only.sql`이 `dummy_db/28_seed_chatbot_preset_question.sql`로 넣는다). `CHATBOT_PRESET_QUESTION` 4행(합성 교육용 문구)이며 표시 순서 1~4가 같으면 문구를 덮어써 다시 실행해도 같은 결과다. 적용 후 `99_check.sql`의 `CHATBOT_PRESET_QUESTION` 기대값(4)과 같아야 정상 |
| 데이터가 있는 기존 DB에 신용 라운지 글 카테고리 열(`BOARD_POST.CATEGORY_CODE`, DDL C15)만 추가 🆕 11/25 | [alter_board_post_category.sql](alter_board_post_category.sql) | 글 데이터는 유지하고 이미 있는 글은 모두 `FREE`(자유)가 된다. **이 열이 없으면 라운지가 ORA-00904 오류를 낸다**(열만 먼저 추가해도 이전 코드는 동작한다). 이미 있으면 건너뛰어 다시 실행해도 된다 |
| 데이터가 있는 기존 DB에 인증 목적 `FIND_ID`(아이디 찾기 휴대폰·이메일 인증, `VERIFICATION_CODE.CK_VCD_PURPOSE`, DDL C17)만 추가 🆕 11/26 | [alter_verification_code_find_id.sql](alter_verification_code_find_id.sql) | 인증 기록은 그대로 두고 제약만 다시 만든다. **이 제약이 없으면 아이디 찾기 인증번호 발송이 ORA-02290 오류를 낸다**(다른 기능은 영향 없음). 다시 실행해도 된다. 공용 DB는 PR 작성자가 병합 후 실행 |
| 데이터가 있는 기존 DB에 마지막 로그인 실패 시각 열(`APP_USER.LAST_LOGIN_FAIL_AT`, DDL C18)만 추가 🆕 11/27 | [alter_app_user_last_login_fail_at.sql](alter_app_user_last_login_fail_at.sql) | 회원 행은 그대로 두고 열만 더한다(이미 있는 행은 NULL). `LOGIN_FAIL_COUNT`·`ACCOUNT_STATUS_CODE`(🆕 PR #173, 자동 잠금 10회) 열 주석도 지금 동작으로 고친다. **이 열이 없으면 새 코드의 로그인이 ORA-00904 오류를 낸다**(열만 먼저 추가해도 이전 코드는 동작한다). 이미 있으면 건너뛰어 다시 실행해도 된다. 공용 DB는 PR 작성자가 병합 직후 실행 |
| 데이터가 있는 기존 DB에 회원별 알림 번호 커서 조회 인덱스(`USER_NOTIFICATION(USER_ID, NOTIFICATION_ID)`, DDL C19) 추가 🆕 11/27 | [add_index_user_notification_id.sql](add_index_user_notification_id.sql) | 기존 알림 데이터는 그대로 두고 인덱스만 추가한다. 이미 있으면 건너뛰어 다시 실행해도 된다. 새 DDL DB에는 포함되어 있다 |
| 데이터가 있는 기존 DB에 잠금 종류 열(`APP_USER.LOCK_TYPE_CODE`, AUTO_FAIL=10회 실패·ADMIN=관리자, 제약 `CK_APU_LOCK_TYPE`, DDL C21)만 추가 🆕 11/30 | [alter_app_user_lock_type.sql](alter_app_user_lock_type.sql) | 회원 행은 지우지 않는다. 이미 잠긴 행은 사유가 `비밀번호 10회 실패`·`비밀번호 5회 연속 실패`(11/26 이전 코드)면 AUTO_FAIL, 아니면 ADMIN으로 채우고, 10회 실패로 잠긴 관리자는 풀어 둔다(행 수를 출력). 제약은 있으면 지우고 새 조건(LOCKED면 종류 NOT NULL)으로 다시 만든다(PR #205 검수, 이전 판을 실행한 DB도 다시 실행). **이 열이 없으면 새 코드의 로그인이 ORA-00904 오류를 낸다.** 다시 실행해도 된다. 공용 DB는 PR 작성자가 병합 직후 실행 |
| 데이터가 있는 기존 DB에 1:1 문의 채팅 표 `CHAT_ROOM`·`CHAT_MESSAGE`(DDL C22, N-07, FP-287)만 추가 🆕 11/27 | [create_chat_tables.sql](create_chat_tables.sql) | `APP_USER`가 있는 DB에서 한 번만 실행한다. 빈 표 2개와 인덱스를 만들며 기존 데이터는 바꾸지 않는다. 표가 이미 있으면 오류로 멈춘다. 실행하기 전에는 문의 화면이 열리지 않는다. 새로 DDL을 실행하는 DB에는 이미 들어 있다 |
| 데이터가 있는 기존 DB에 가입 나이 19세 이상(출생연도 제약 `CK_APU_BIRTH_YEAR` 상한 2006 → 2007, DDL C23, N-02-1, FP-325)만 적용 🆕 12/03 | [alter_app_user_birth_year_2007.sql](alter_app_user_birth_year_2007.sql) | 회원 행은 바꾸지 않는다. 제약은 있으면 지우고 `BETWEEN 1930 AND 2007`로 다시 만들며(범위가 넓어지기만 해 기존 행은 모두 통과), `BIRTH_YEAR`·`ASSESSMENT.AGE_BAND_CODE` 열 주석도 쓴다. **실행하지 않으면 새 코드에서 2007년생 가입이 ORA-02290으로 거절된다.** 다시 실행해도 된다. 새로 DDL을 실행하는 DB에는 이미 들어 있다. 공용 DB는 PR 작성자가 병합 직후 실행 |
| 서비스 모델을 Mock(`DEV-DUMMY`)에서 실제 모델(`LGBM-BASE-0.1`)로 전환 | [activate_model_lgbm_base_0_1.sql](activate_model_lgbm_base_0_1.sql) | **실행 전 FastAPI `/v1/health`가 `"modelLoaded": true`인지 확인**(모델 파일 없이 바꾸면 모든 점수가 503). FS-V1 기준 데이터(위 행)가 없으면 멈추고 아무것도 바꾸지 않는다. 다시 실행해도 된다. 공용 DB는 전환 PR 작성자가 실행하고 채널에 남김. 절차: `fastapi_server/README.md` 「공용 DB를 실제 모델로 전환하는 절차」 |
| 실제 모델 LGBM-BASE-0.1의 학습 데이터·모델 파일 기록(N-25 모형 성능 비교 근거) | [register_model_lgbm_base_0_1.sql](register_model_lgbm_base_0_1.sql) | `DATASET_VERSION` 1행(학습 표 해시·12,000행·252열) + `MODEL_ARTIFACT` 2행(모델 파일 해시·검증 AUC). 기록만 하고 ACTIVE는 바꾸지 않는다. 다시 실행해도 된다. 적용 후 `99_check.sql`의 두 표 기대값 0과 다르게 나오는 것은 정상 |
| 위 모델 파일 두 행의 `METRICS_JSON`에 두 모델 AUC를 같은 라벨로 맞춘 값(`same_label_comparison`) 추가(N-25, 정의서 C20) | [update_model_metrics_same_label_lgbm_base_0_1.sql](update_model_metrics_same_label_lgbm_base_0_1.sql) | 위 기록 SQL을 먼저 실행해야 한다(없으면 멈춤). `AUC_VALID`·해시는 바꾸지 않고 `METRICS_JSON`만 바꾼다. 다시 실행해도 된다. 같은 라벨 값은 라벨마다 두 모델을 새로 학습한 실험값이다 |
| 기존 DB에 모형 성능 비교용 평가 표본 표 `MODEL_EVAL_SAMPLE`(DDL C10, N-25) 추가 | [create_model_eval_sample.sql](create_model_eval_sample.sql) | 고객별 기존·대안 모델 점수와 정답 라벨을 담는 빈 표만 만든다. `MODEL_REGISTRY`·`DIM_WORKER_TYPE`이 있는 스키마에서 한 번 실행하고, 같은 표가 있으면 오류로 멈춘다. 새로 DDL을 실행하는 DB에는 필요 없다 |
| 모형 성능 비교용 평가 표본 적재(`MODEL_EVAL_SAMPLE` 3,085행) | [load_model_eval_sample_lgbm_base_0_1.sql](load_model_eval_sample_lgbm_base_0_1.sql) | 위 표를 만든 뒤 한 번만 실행한다(이 모델 버전의 행이 있으면 오류로 멈춤). 기본 시드(`run_seed_only.sql`)에는 넣지 않는다. 적용한 DB에서는 `99_check.sql`의 `MODEL_EVAL_SAMPLE` 기대값 0과 실제 3,085가 다르게 나오는 것이 정상. 원본 CSV는 `#파일공유` |
| 기존 DB에 등급 구간 버전 `CUT-0.2`(DRAFT, 25/50/25 임시 결정 D-01: 0~659 / 660~730 / 731~1000) 추가 | [add_cutoff_cut_0_2.sql](add_cutoff_cut_0_2.sql) | 버전 1행과 구간 3행을 없을 때만 넣어 다시 실행해도 된다. **서비스는 바뀌지 않는다**: ACTIVE는 계속 `CUT-0.1`이고 `CUT-0.2`를 ACTIVE로 옮기는 일(FastAPI 상수 변경 포함)은 팀이 시점을 정한 뒤 따로 한다. 새로 DDL을 실행하는 DB는 기준 데이터에 이미 들어 있다 |
| 모델 `LGBM-BASE-0.2`(단조 제약 후보 B)의 평가 표본 적재(`MODEL_EVAL_SAMPLE` 3,085행, 0.1 행은 그대로 두고 같은 표에 모델 버전으로 구분해 쌓임) | [load_model_eval_sample_lgbm_base_0_2.sql](load_model_eval_sample_lgbm_base_0_2.sql) | **0.2를 `MODEL_REGISTRY`에 등록한 뒤**(`register_model_lgbm_base_0_2.sql`)(모델 버전 FK) 한 번만 실행한다(0.2 행이 있으면 오류로 멈춤). 읽는 쪽(FP-184)은 쿼리에서 `MODEL_VERSION`으로 거른다 |
| 위 0.2 모델 파일 두 행의 `METRICS_JSON`에 같은 라벨 AUC(`same_label_comparison`) 추가 | [update_model_metrics_same_label_lgbm_base_0_2.sql](update_model_metrics_same_label_lgbm_base_0_2.sql) | 0.2 등록 SQL을 먼저 실행한다(행이 없으면 멈춤). `JSON_MERGEPATCH`로 이 키만 더해서 등록 SQL이 넣은 기존 항목은 그대로이고, 오류가 나면 두 행이 함께 취소된다. `AUC_VALID`·`AUC_TEST`는 바꾸지 않는다 |
| 기존 DB에 등급 구간 버전 `CUT-0.3`(DRAFT, 모델 0.2 분포로 다시 계산한 25/50/25 경계: 0부터 653 / 654부터 726 / 727부터 1000) 추가 | [add_cutoff_cut_0_3.sql](add_cutoff_cut_0_3.sql) | 버전 1행과 구간 3행을 없을 때만 넣어 다시 실행해도 되고, 오류가 나면 두 단계가 함께 취소된다. `CUT-0.1`·`CUT-0.2`는 건드리지 않는다. **서비스는 바뀌지 않는다**: ACTIVE는 계속 `CUT-0.1`이다. 새로 DDL을 실행하는 DB는 기준 데이터에 이미 들어 있다 |
| 서비스 등급 구간을 `CUT-0.3`(0~653 / 654~726 / 727~1000)으로 전환(FP-248, 11/23): `CUT-0.1` RETIRED, `CUT-0.3` ACTIVE, 점수대별 금리·한도 구간과 대출 상품 최소 점수(780→727, 665→654)도 같이 옮김 | [activate_cutoff_cut_0_3.sql](activate_cutoff_cut_0_3.sql) | `add_cutoff_cut_0_3.sql`로 `CUT-0.3`이 먼저 있어야 한다. **이 SQL을 먼저 실행하고 바로 FastAPI(`CUT-0.3` 상수 버전)를 배포한다**(순서가 바뀌면 FK 오류나 화면 불일치). 다시 실행해도 같은 결과이고 값이 다르면 오류로 멈춘다. 되돌리기는 [rollback_cutoff_cut_0_3_to_0_1.sql](rollback_cutoff_cut_0_3_to_0_1.sql) + FastAPI 상수. 새로 DDL을 실행하는 DB는 기준 데이터와 더미 시드에 이미 반영되어 있다 |
| 실제 모델을 `LGBM-BASE-0.1`에서 `0.2`로 전환 | [activate_model_lgbm_base_0_2.sql](activate_model_lgbm_base_0_2.sql) | **먼저 서버 PC `artifacts/`를 0.2 묶음으로 바꾸고 `/v1/health` `modelVersion`이 0.2인지 확인**(파일을 안 바꾸면 모든 점수가 409). **파일을 바꾼 뒤엔 바로 실행**한다(그 사이 점수 요청도 409라 공용 DB는 사용자가 없는 시간에). 0.2 모델 행·파일 기록이 없으면 멈추고 아무것도 바꾸지 않는다. 다시 실행해도 된다. 공용 DB는 전환 PR 작성자가 실행하고 DB 변경 채널에 남긴다(11/20 공용 DB 전환 완료) 🆕 11/20 |
| 0.2 전환 뒤 0.1로 되돌리기 | [rollback_model_lgbm_base_0_2_to_0_1.sql](rollback_model_lgbm_base_0_2_to_0_1.sql) | 파일도 0.1 묶음으로 되돌린다. 저장된 0.2 평가는 지우지 않는다. 다시 실행해도 된다 |
| 실제 모델 전환 뒤 문제가 생겨 Mock으로 되돌리기 | [rollback_model_to_dev_dummy.sql](rollback_model_to_dev_dummy.sql) | 저장된 평가는 지우지 않는다(평가마다 자기 모델 버전이 남음). 다시 실행해도 된다 |
| 기존 DB에 등급 구간 버전 `CUT-0.4`(DRAFT, 모델 0.3 분포의 25/50/25 경계: 0부터 644 / 645부터 711 / 712부터 1000) 추가 (FP-285, 11/27) | [add_cutoff_cut_0_4.sql](add_cutoff_cut_0_4.sql) | 0.3 전환의 **첫 단계**. 버전 1행과 구간 3행을 없을 때만 넣어 다시 실행해도 되고, 서비스는 바뀌지 않는다(ACTIVE는 `CUT-0.3`). FastAPI 0.3 묶음은 `CUT-0.4`로 저장하므로 파일을 바꾸기 전에 있어야 한다. 새로 DDL을 실행하는 DB에는 필요 없다 |
| 실제 모델 `LGBM-BASE-0.3` 등록(학습 데이터 v3.7.0 행·모델 CANDIDATE·파일 2행, VALID·TEST AUC) 🆕 11/27 | [register_model_lgbm_base_0_3.sql](register_model_lgbm_base_0_3.sql) | 서비스는 바뀌지 않는다. 다시 실행해도 된다. 적용 후 `99_check.sql`의 `DATASET_VERSION`·`MODEL_ARTIFACT` 기대값과 다르게 나오는 것은 정상 |
| 모델 0.3의 평가 표본 적재(`MODEL_EVAL_SAMPLE` 4,285행: 기존 집단 VALID 표본 3,000 + 씬파일 1,285) 🆕 11/27 | [load_model_eval_sample_lgbm_base_0_3.sql](load_model_eval_sample_lgbm_base_0_3.sql) | 0.3 등록 SQL 다음에 한 번만 실행한다(0.3 행이 있으면 멈춤). 기존 집단은 VALID 20,903행 중 직군×라벨 비율을 지켜 뽑은 표본이다 |
| 0.3 모델 파일 두 행의 `METRICS_JSON`에 같은 라벨 AUC(`same_label_comparison`) 추가 🆕 11/27 | [update_model_metrics_same_label_lgbm_base_0_3.sql](update_model_metrics_same_label_lgbm_base_0_3.sql) | 0.3 등록 SQL을 먼저 실행한다(행이 없으면 멈춤). 이 키만 더하며 다시 실행해도 된다 |
| 실제 모델을 `0.2`에서 `0.3`으로 전환 🆕 11/27 | [activate_model_lgbm_base_0_3.sql](activate_model_lgbm_base_0_3.sql) | **먼저 서버 PC `artifacts/`를 0.3 묶음으로 바꾸고 `/v1/health`가 0.3인지 확인한 뒤 바로 실행**(그 사이 점수 요청은 409라 사용자가 없는 시간에). 모델 등록·파일 기록·`CUT-0.4` 3행이 없으면 멈춘다. **바로 이어서 아래 구간 전환 SQL을 실행한다** |
| 서비스 등급 구간을 `CUT-0.4`(0~644 / 645~711 / 712~1000)로 전환: `CUT-0.3` RETIRED, 금리·한도 점수 구간과 상품 최소 점수(727→712, 654→645)도 같이 옮김 🆕 11/27 | [activate_cutoff_cut_0_4.sql](activate_cutoff_cut_0_4.sql) | 위 모델 전환 직후에 실행한다. 지금 ACTIVE가 `CUT-0.3`이 아니면 멈추고 아무것도 바꾸지 않는다. 다시 실행해도 같은 결과다. 그다음 아래 0.3 시드 평가를 넣는다 |
| 비교 분석·관리자 통계용 시드 회원의 0.3 평가 넣기(일괄 산출 없이) 🆕 11/27 | [load_seed_assessment_lgbm_base_0_3.sql](load_seed_assessment_lgbm_base_0_3.sql) | **공용 DB는 전환 일정이 정해지기 전에는 실행하지 않는다.** 위 모델 전환·구간 전환 직후에 실행한다. 로컬에서 모델 0.3으로 일괄 산출한 시드 회원 318명의 평가와 항목 12,084행을 넣는다. 🆕 11/30 새 시드 값(v3.7.0 소득·지출 규칙)으로 다시 산출한 파일이라, 11/30 전에 시드를 적재한 DB는 `update_seed_user_input_v37.sql`을 먼저 실행한다(이 파일은 입력값을 확인하지 않는다). 11/27 파일의 평가가 이미 있는 DB에서는 그 회원을 건너뛰므로, 새 점수로 바꾸려면 시드 회원의 0.3 평가를 지운 뒤 넣는다. 0.3이 ACTIVE이고 시드 회원 400명의 근무기간이 채워져 있으며 대상 318명의 `USER_ID`와 `LOGIN_ID`가 모두 맞아야 한다(하나라도 아니면 아무것도 넣지 않고 멈춤). 이미 그 회원의 0.3 점수가 있으면 건너뛰므로 다시 실행해도 중복이 없다. 마지막 확인 조회의 `다른_회원`이 0인지 본다 |
| 0.3 전환 뒤 0.2로 되돌리기 🆕 11/27 | [rollback_model_lgbm_base_0_3_to_0_2.sql](rollback_model_lgbm_base_0_3_to_0_2.sql), [rollback_cutoff_cut_0_4_to_0_3.sql](rollback_cutoff_cut_0_4_to_0_3.sql) | 파일을 0.2 묶음으로 되돌려 health를 확인한 뒤 두 SQL을 연달아 실행한다. 저장된 0.3 평가는 지우지 않는다. 다시 실행해도 된다 |
| 정책금리(한국은행 기준금리, 2024.01~2026.10 월별) 넣기(N-17, FP-153) | [add_policy_rate_bok_base_rate.sql](add_policy_rate_bok_base_rate.sql) | 시드에 이미 포함되어 있다(`run_seed_only.sql`이 `dummy_db/29_seed_policy_rate.sql`로 넣는다). `FACT_POLICY_RATE` 34행(월 값을 그 달 마지막 날로)이며 다시 실행해도 같은 결과다. 새 달 값은 같은 형식으로 행을 더해 다시 실행한다. `99_check.sql`의 `FACT_POLICY_RATE` 기대값은 34다. 적재된 행 수와 최신 기준금리는 이 파일 마지막의 확인 쿼리로 본다 |
| 옛 DDL로 만든 DB에서 미사용 상권 테이블 5개 제거 | [drop_unused_market_tables.sql](drop_unused_market_tables.sql) | N-24의 JSON 전환에 따라 상권 전용 표·데이터만 제거한다. 공공통계 표는 유지한다 |
| 버려도 되는 별도 실험용 스키마를 완전히 초기화 | `dummy_db/run_all.sql` | **대상 테이블을 삭제하고 재생성한 뒤 시드를 적재한다. 기존 데이터가 삭제된다** |
| 기존 회원 데이터나 시드를 일부 수정·보정 | 담당자와 별도 변경 SQL 검토 | `run_seed_only.sql`은 병합·갱신·재적재 도구가 아니다. `run_all.sql`로 해결하지 않는다 |
| 모델 학습용 데이터만 받거나 다시 생성 | 학습 데이터·생성 패키지 README | 위 DB 초기화·적재 SQL을 실행할 필요가 없다 |

`00_drop_all.sql`, `01_create_tables.sql`, 개별 `10_seed_*.sql`~`29_seed_*.sql`은 묶음의 구성 파일이다. 일반적인 최초 적재는 `run_seed_only.sql`, 전체 초기화는 `run_all.sql`을 사용한다. `init_schema.sql`은 현재 비어 있어 실행 입구로 사용하지 않는다.

## 일반적인 최초 준비 순서

실행 순서 자체는 위 「처음 준비하는 경우」에 있다. 기준은 현재 `avenue_ddl.sql`의 Oracle 21c·50개 테이블이다(상권 5개 표 제거·빈 알림 표·평가 표본 표·채팅 표 2개 추가 후). 이미 사용 중인 DB라면 위 표의 ALTER·보정 경로를 먼저 검토한다. 아래는 그 순서의 보충 설명이다.

1. `dummy_db/run_seed_only.sql`은 SQL Developer의 스크립트 실행(F5) 또는 SQL*Plus에서 실행하며, 함께 제공된 시드 파일의 상대 위치를 유지한다.
2. 마지막에 실행되는 `99_check.sql`의 기대·실제 테이블 수와 행 수를 직접 확인한다. 이는 결과 출력이며 모든 불일치를 자동 오류로 바꾸는 검사는 아니다. 생성 당시 기준은 `seed_report.json`에서 확인한다.
3. 피처 사전 FS-DRAFT 39개와 FS-V1 38개는 `run_seed_only.sql`에서 회원·상품 시드 뒤, `99_check.sql` 전에 자동 적재된다. 전체 초기화 `run_all.sql`에도 같은 순서로 포함된다.

생성기는 [seed/avenue_seed_dim_feature_fs_draft.sql](seed/avenue_seed_dim_feature_fs_draft.sql)을 변경 없이 `25_seed_dim_feature_fs_draft.sql`로, [seed/avenue_seed_dim_feature_fs_v1.sql](seed/avenue_seed_dim_feature_fs_v1.sql)을 `26_seed_dim_feature_fs_v1.sql`로 실행 묶음에 포함한다. 사전 검사는 `DIM_FEATURE`도 비어 있는지 확인하므로 기존 피처 행이나 이를 참조하는 평가 요인이 있으면 `run_seed_only.sql`은 중단된다. 평가 요인이 생긴 뒤에는 피처 시드의 DELETE가 FK 오류를 낼 수 있어 시드를 재실행하지 않는다. `99_check.sql`과 `seed_report.json`은 DIM_FEATURE 기대 행 수 77(FS-DRAFT 39 + FS-V1 38)을 표시한다.

Oracle DDL과 시드의 중간 COMMIT·IDENTITY 변경은 전체 롤백할 수 없다. `run_seed_only.sql`의 사전 검사도 동시 쓰기를 잠그지 않으므로 적재 중 같은 대상 테이블에 다른 작업이 쓰지 않게 한다. 실패한 경우 무작정 재실행하거나 초기화하지 말고, 어디까지 적용됐는지 먼저 확인한다.

## 상권 분석은 DB에 적재하지 않는다 (N-24)

C조 담당자의 결정과 사용자 승인에 따라 상권 분석은 DB·API 없이 `frontend/public/data/market/`의 정적 JSON을 읽는다. 매출·점포·생활인구와 지도용 동 좌표·보로노이 다각형도 파일로 제공하며 신용모델에는 넣지 않는다. 이 경로의 파일은 C조 작업 브랜치에서 제공되고, 현재 작업 브랜치에 병합됐는지는 별도로 확인한다.

기준 DDL에서 `DIM_ADM_DONG`, `DIM_SERVICE_CATEGORY`, `FACT_DONG_SALES`, `FACT_DONG_STORE`, `FACT_DONG_LIVING_POP`과 전용 FK·인덱스를 제거했다. C8 지도 코드 열은 추가하지 않는다. `FACT_HFS_STAT`, `FACT_HFS_WORKER_STAT`, `FACT_INDUSTRY_AGE_INCOME`, `FACT_POLICY_RATE`는 다른 기능용이므로 유지한다.

기존 DB의 상권 표는 DDL 파일을 수정해도 자동으로 사라지지 않는다. 전용 삭제 SQL은 수동 적용용이며 `run_all.sql`·`run_seed_only.sql`에 자동 연결하지 않는다. 최신 초기화 묶음은 50개 표를 대상으로 하므로, 옛 상권 표를 제거하려면 전용 SQL을 별도로 실행해야 한다. 실제 Oracle 삭제 확인은 별도다.

## 생성 코드와 설계 근거를 남기는 이유

교육용 프로젝트의 결과물은 데이터 파일뿐 아니라 **어떤 규칙·가정으로 만들었고 어떻게 검증했는지**도 포함한다. 따라서 모델 학습용 생성 코드·설계 문서·데이터 사전·검증기·실험 코드는 저장소에 보존한다. 시연할 때 생성 코드를 지우지 않는다.

사용 준비와 재생성은 다른 작업이다. 일반적인 시연 준비는 전달된 학습 CSV와 준비된 서비스 시드를 사용하고, 전체 데이터 생성·실험을 매번 실행하지 않는다. 재현이나 규칙 변경이 필요한 경우에만 [생성 패키지 README](../../../fastapi_server/data_generation/README.md)의 순서와 검증 절차를 따른다. 이 안내가 자동 실행 기능을 추가하는 것은 아니다.

학습용 생성 결과의 공유·버전은 [데이터 README](../../../fastapi_server/data/README.md)를 따르고, 서비스 시드 재생성과 개발 키 취급은 [더미 시드 README](dummy_db/README.md)를 따른다. 키·비밀번호·개인 설정 파일은 문서나 저장소에 남기지 않는다. 합성 데이터의 성능은 실제 예측력의 근거로 제시하지 않는다.

## 알림 테이블은 빈 구조만 준비한다

시드(`run_seed_only.sql`)에서 `USER_NOTIFICATION`은 0행이다(`99_check.sql` 기대값 0). 백엔드 `notification` 패키지에는 매퍼 테스트(`NotificationMapperIT`)가 있다. 기존 DB에는 [create_user_notification.sql](create_user_notification.sql)을 한 번 실행한다. `APP_USER`가 먼저 있어야 하며, 테이블이 이미 있으면 재실행하지 않는다. 새 스키마에는 기준 DDL에 포함되어 있으므로 별도 실행하지 않는다. 실제 Oracle 적용은 아직 확인하지 않았다.

## 공용 DB 적용 규칙 🆕 11/20

팀원은 각자 개발·단위 테스트를 **로컬 DB**에서 한다. 통합 테스트는 **공용 DB**(SQL Developer 접속 이름 BACKSU)에서 한다(팀 결정). 공용 DB는 최신 상태를 모아 두고 최종 발표 때도 쓴다.

1. 기존 DB용 변경 SQL(`add_*`·`alter_*`·`update_*`·`load_*`·`register_*` 등)이 들어간 PR이 **병합되면, 작성자가** 공용 DB에 직접 실행한다. 순서는 위 「먼저 내 상황에 맞는 경로를 고른다」 표와 파일 머리말을 따른다. 실행 결과 맨 아래 확인 조회가 기대값과 같은지 본다.
2. 실행한 뒤 **팀 디스코드 DB 변경 채널**에 아래 형식으로 한 줄 남기고, 그 글에 답글로 `공용 DB 적용 완료`를 단다.
   ```
   [MM/DD] / 무엇이 바뀜(표·열 이름) / 기존 DB에 실행할 SQL(여러 개면 → 로 순서) / PR #번호
     └ 왜 바꿨는지, 무엇이 달라지는지 한두 문장
   ```
   예: `[11/14] / 대출 "해당 없음" 칸(NO_LOAN_YN) 추가 / alter_user_asset_snapshot_no_loan.sql / PR #49`
   `  └ 대출이 없는 회원이 "해당 없음"을 고르면 Y로 저장. "아직 안 적음"과 "대출 없음"을 구분해서, 대출 없는 회원도 점수 산출 가능`
   다른 팀원은 이 글을 보고 자기 로컬 DB에도 같은 SQL을 실행한다.
3. **모델 전환·되돌리기(`activate_model_*`·`rollback_model_*`)와 등급 구간 ACTIVE 전환도 그 PR 작성자가 한다.** 공용 DB로 점수를 내는 PC의 모델 파일(`fastapi_server/artifacts/`)이나 FastAPI 코드와 같은 시점에 바꿔야 하므로, 실행 전에 채널에 미리 알린다. 등급 구간 ACTIVE 전환은 팀이 시점을 정한 뒤 한다.
4. 실행하다 오류가 나면 그 메시지를 채널에 남기고 멈춘다. 직접 지우거나 고치지 않는다(일부만 들어간 상태를 DB 담당과 함께 확인해 정리한다).
5. **DB 담당(범영)은 공용 DB에 SQL을 대신 실행하지 않고 검수만 한다.** PR 리뷰에서 변경 SQL·실행 순서를 보고, 적용 뒤 공용 DB가 DDL·변경 SQL과 맞는지 점검 조회로 확인해 다르면 채널에 알린다.
6. 공용 DB에는 서비스 DDL 밖의 감사 표 `ACCESS_LOG`·`DDL_CHANGE_LOG`(로그인·DDL 기록 트리거)가 있다. 지우거나 고치지 않는다.

SQL 파일 머리말의 공용 DB 실행 문구도 11/20에 이 규칙으로 맞췄다("PR 작성자가 병합 후 실행").

## DDL을 고칠 때 같이 고칠 것 (체크리스트)

`avenue_ddl.sql`을 한 글자라도 고치면 아래 짝꿍 파일도 **같은 PR에서** 함께 맞춘다. DB 생성 도구 테스트가 DDL의 지문(해시)·행 수를 고정해 두고 비교하기 때문이다. 저장소에 자동 검사(CI)가 없어서, 이 테스트는 누가 직접 돌려야만 실패가 보인다(11/16 DDL 한 줄 변경 두 건이 이 파일들을 놓쳐 테스트가 깨진 뒤 추가).

1. **사본:** `dummy_db/01_create_tables.sql`을 원본과 바이트까지 같게 맞춘다. 확인: `cmp docs/spec/sql/avenue_ddl.sql docs/spec/sql/dummy_db/01_create_tables.sql` (출력이 없으면 같다)
2. **DDL 지문:** `dummy_db/seed_report.json`의 `ddl_sha256`을 새 값으로 바꾼다. DDL을 고칠 때마다 해당한다. 줄바꿈을 LF로 바꾼 뒤 계산하므로(생성기·테스트 기준, PR #61) PC의 줄바꿈 설정과 관계없이 같은 값이 나온다. 저장소 맨 위에서 아래 명령으로 구한다.
   ```
   python -c "import hashlib,pathlib;print(hashlib.sha256(pathlib.Path('docs/spec/sql/avenue_ddl.sql').read_bytes().replace(b'\r\n',b'\n')).hexdigest())"
   ```
3. **기준 데이터 INSERT를 더하거나 뺐을 때:** 아래 두 곳을 같은 숫자로 맞춘다. 도구 테스트의 기본 INSERT 총수는 DDL에서 직접 세므로 고칠 필요가 없다.
   - `dummy_db/99_check.sql`의 그 표 `EXPECTED` 값
   - `dummy_db/seed_report.json` `rows`의 그 표 값
4. **피처 사전 시드(`seed/avenue_seed_dim_feature_fs_draft.sql`)를 고칠 때:** 생성기가 이 파일을 그대로 `dummy_db/25_seed_dim_feature_fs_draft.sql`로 복사해 쓰므로 둘을 바이트까지 같게 맞추고, `99_check.sql`·`seed_report.json`의 `DIM_FEATURE` 값도 맞춘다. 생성기는 이 파일이 39행이 아니면 오류를 낸다. 확정 피처 세트(FS-V1 등)는 이 파일을 고치지 말고 **새 파일로 추가**한다. FS-V1은 `seed/avenue_seed_dim_feature_fs_v1.sql`(38행, 사본 `26_seed_dim_feature_fs_v1.sql`)로 추가했고, 생성기(`build_db.py`의 `feature_seeds` 목록)가 두 파일을 읽는다. FS-V2 같은 새 세트도 같은 방식으로 파일과 목록 한 줄을 더하고 `99_check.sql`·`seed_report.json` 값을 맞춘다.
5. **시드(회원 데이터) 구조가 바뀔 때:** 손으로 고치지 않고 [dummy_db/README.md](dummy_db/README.md)의 `build_db.py`로 다시 만든다. 팀 키 파일이 필요하고 시드 암호문이 전부 바뀌므로 생성기 담당과 먼저 상의한다. DDL 문구나 기준 데이터만 바뀐 경우에는 위 2·3번 값만 고쳐도 생성기 결과와 같다.
6. **이미 만든 DB용 변경 SQL:** 데이터가 있는 DB에 적용할 `add_*`·`alter_*`·`update_*` SQL을 만들고, 위 「먼저 내 상황에 맞는 경로를 고른다」 표에 한 행을 추가한다.
7. **확인:** 저장소 맨 위에서 아래를 실행하고 결과를 PR 「테스트 방법」에 적는다.
   ```
   python -B -m unittest discover -s docs/spec/sql/dummy_db/tools/tests
   ```
   `No module named 'bcrypt'` 오류 1건은 PC 환경 문제다(`fastapi_server/data_generation/requirements.txt` 설치 시 사라짐). 그 밖의 실패가 없어야 한다.
8. **작업 로그:** DB 변경이므로 `docs/logs/`에 남긴다(AGENTS.md 3-4).
9. **공용 DB 적용 🆕 11/20:** PR이 병합되면 **작성자가** 아래 「공용 DB 적용 규칙」대로 공용 DB에 실행하고 DB 변경 채널에 남긴다.
