# FP-297 1차 — 잠금 종류 분리(10회 실패 잠금 / 관리자 잠금)

- **날짜:** 2026-11-30
- **작성자:** 우찬 / Claude Code
- **브랜치:** `feature-A/FP-297-lock-type`
- **관련 N-ID:** N-01-3, N-01-6, N-03-1, N-03-2, N-03-3, N-27-3
- **관련 결정:** 11/30 우찬 결정(아래 「결정」)

## 무엇을, 왜 바꿨나
- 문제: 비밀번호 10회 실패 잠금과 관리자 잠금이 같은 `ACCOUNT_STATUS_CODE='LOCKED'` 하나로 저장돼 있었다.
  - ① 비밀번호 재설정(`updatePasswordAndUnlock`)이 관리자가 잠근 회원까지 풀었다.
  - ② 관리자 계정이 10회 실패로 잠기면 풀 사람이 없었다. 통합 관리자는 1명이고 재설정 대상이 아니다.
  - ③ 잠긴 계정은 맞는 비밀번호에만 423, 틀리면 401이고 횟수도 세지 않았다. 그래서 대입으로 정답을 알아낼 수 있었다.
- 결정(11/30 우찬):
  - 잠금 종류 열 `LOCK_TYPE_CODE`(`AUTO_FAIL`=10회 실패, `ADMIN`=관리자)를 새로 둔다. `ACCOUNT_STATUS_CODE` 값·이름은 그대로 둔다.
  - 재설정은 `AUTO_FAIL`만 푼다. `ADMIN` 잠금 회원은 재설정을 거절하고 "관리자에게 문의"를 안내한다.
  - 관리자 계정은 10회 실패에도 잠그지 않는다. 대신 30분 제한을 걸고, 그 뒤에도 틀릴 때마다 30분이다. 회원의 5회째 5분·10회째 잠금은 그대로다.
  - 관리자가 관리자 계정을 잠그지 못한다. 해제는 할 수 있다.
  - 잠긴 계정은 비밀번호와 상관없이 늘 423과 잠금 종류별 안내를 준다. 횟수는 세지 않는다.
  - 관리자 화면 상태를 "잠김(10회 실패)"·"잠김(관리자)"로 나눈다.
  - 아이디·비밀번호 찾기의 이름은 가입 형식 검사 없이 저장된 이름과 같은지만 본다. 시연 회원 "합성회원000001"처럼 숫자가 든 이름도 찾게 하려는 것이다. 가입 규칙은 그대로다.

## 바뀐 파일
| 파일 | 변경 내용 (1줄) |
|------|-----------------|
| `docs/spec/sql/avenue_ddl.sql`, `dummy_db/01_create_tables.sql`, `dummy_db/seed_report.json` | C21: `LOCK_TYPE_CODE` 열·`CK_APU_LOCK_TYPE`·열 주석, 사본 복사, `ddl_sha256` 갱신 |
| `docs/spec/sql/alter_app_user_lock_type.sql` (새 파일) | 기존 DB용 alter(다시 실행 가능) |
| `docs/spec/sql/README.md` | alter 한 줄 |
| `user/dto/UserAccount.java` | `lockTypeCode`, 상수 `LOCK_AUTO_FAIL`·`LOCK_ADMIN`, `isLockedByAdmin()` |
| `mapper/user/UserAccountMapper.xml` | 조회 열 추가. 10회 잠금 `AUTO_FAIL`, 재설정은 `AUTO_FAIL`만 풀고 종류 비움, 탈퇴도 종류 비움 |
| `mapper/admin/AdminAccountMapper.xml`, `admin/dto/AdminRows.java` | 관리자 잠금 `ADMIN`, 해제·임시 비밀번호는 종류 비움, 목록 열 추가 |
| `user/service/LoginAttemptService.java` | 잠긴 계정은 BCrypt 없이 `LOCKED`. 관리자 10회째부터 `ADMIN_BLOCKED`(30분). 횟수는 99에서 멈춤 |
| `user/service/AuthService.java` | `ADMIN_BLOCK_MINUTES = 30`, 로그 "관리자 로그인 n회 실패로 30분 제한", 잠금 종류별 안내, 재설정의 ADMIN 잠금 거절 |
| `user/service/AuthErrors.java` | `ACCOUNT_LOCKED_BY_ADMIN`(423), `lockedFor(account)`, `requireFindName` |
| `user/service/AccountRules.java` | `findNameError`(빈 값·`NAME_MAX` 50자만) |
| `user/service/EmailVerificationService.java` | 재설정 목적: 찾기 이름 검사, ADMIN 잠금이면 423(코드는 확인 처리 안 함) |
| `user/service/social/SocialLoginService.java` | 간편 로그인 잠김도 `lockedFor` |
| `admin/service/AdminAccountService.java`, `AdminMemberService.java`, `admin/dto/AdminDtos.java` | 관리자 대상 잠금 409 `CANNOT_LOCK_ADMIN`, `UserRow`·`MemberProfile`에 `lockTypeCode` |
| 백엔드 시험 6개 | 아래 「확인」 |
| `frontend/src/features/auth/authConstants.js`, `pages/LoginPage.jsx`, `pages/FindPasswordPage.jsx` | `ACCOUNT_LOCKED_BY_ADMIN` 코드·문구, `LOCK_TYPES`, `LOGIN_ADMIN_BLOCK_MINUTES`, 로그인·재설정 안내 |
| `frontend/src/features/auth/validation.js`, `useFindNameField.js` | `FIND_NAME_MAX`(50)·`filterFindName`·`validateFindName`, 찾기 이름 칸은 숫자를 지우지 않음 |
| `frontend/src/features/auth/mocks/authMockHandlers.js`, `authMockData.js`, `socialLoginMockHandlers.js` | 서버와 같은 잠금·30분·재설정 거절·찾기 이름 규칙, 데모 `locked`는 `AUTO_FAIL` |
| `frontend/src/features/admin/adminConstants.js`, `pages/AdminAccountsPage.jsx`, `components/MemberDetailPanel.jsx` | `accountStatusLabel`(잠김 종류 글자), 관리자 행 [잠금] 숨김, `CANNOT_LOCK_ADMIN` 문구 |
| `frontend/src/features/admin/mocks/adminMockHandlers.js`, `adminMockShared.js`, `adminMockData.js` | 잠금 `ADMIN`·해제 시 비움, 관리자 대상 409, 응답 `lockTypeCode`, `spam_9921`은 `ADMIN` |
| `docs/ai/features.md`, `docs/spec/api/api_definition.md`, `docs/spec/api/api_spec_a.md` | 🆕 11/30 줄 |

## DB·API 변경
- **DB(C21)**: `APP_USER.LOCK_TYPE_CODE VARCHAR2(20 CHAR) NULL`을 더했다.
  - 제약 `CK_APU_LOCK_TYPE`: LOCKED면 `AUTO_FAIL`·`ADMIN` 중 하나, 아니면 NULL.
  - 표 수(48)는 그대로다.
  - ⚠️ 지시에는 없었지만 탈퇴 SQL(`updateWithdrawn`)도 종류를 비운다. 잠긴 회원이 탈퇴하면 제약에 걸리기 때문이다.
- **API**
  - 새 오류 code 두 개:
    - 423 `ACCOUNT_LOCKED_BY_ADMIN`: AUTH-01·04·05, AUTH-08 재설정 목적, AUTH-10
    - 409 `CANNOT_LOCK_ADMIN`: ADM-06
  - 바뀐 동작:
    - 잠긴 계정은 비밀번호와 상관없이 423이다(틀린 비밀번호 401이 없어짐).
    - 관리자의 10회째와 그 뒤 실패는 429 30분이다.
    - 찾기·재설정의 이름은 빈 값·50자 초과만 400이다.
  - 응답 필드 `lockTypeCode`를 더했다: ADM-05 목록 한 줄, ADM-06 응답, ADM-08 `profile`. 기존 필드는 그대로다.
- **영향 받는 곳**
  - 이 열이 없는 DB에서 새 코드를 띄우면 로그인·회원 조회가 ORA-00904를 낸다.
  - 로그인 화면은 잠긴 계정에 틀린 비밀번호를 넣어도 이제 잠금 안내를 보인다.

### DB 실행 순서
- **로컬 DB**(각자 SQL Developer, 스키마 소유자로)
  1. 커밋하지 않은 작업이 없는 세션에서 `docs/spec/sql/alter_app_user_lock_type.sql`을 [스크립트 실행](F5)한다. 행 수를 보려면 먼저 [보기] → [DBMS 출력]을 켠다.
  2. 출력된 "잠금 종류를 채운 행"과 "10회 실패 잠금을 푼 관리자 행"의 수를 확인한다.
  3. 확인 SELECT 세 개를 본다. 열이 `VARCHAR2`·20·Y, 제약이 ENABLED, LOCKED 행에 종류가 모두 있고 ROLE_ADMIN·AUTO_FAIL 행이 없으면 된다.
  4. 새 코드로 백엔드를 다시 띄운다.
- **공용 DB**: PR 작성자가 병합 직후 같은 순서로 실행하고, DB 변경 채널에 위 행 수와 함께 남긴다(sql README 「공용 DB 적용 규칙」).
- 새로 DDL(`avenue_ddl.sql`)을 실행하는 DB는 alter가 필요 없다.

## 확인
- **확인함**
  - 백엔드 단위 시험: `-Dtest`로 9개 클래스 142건 통과(실패 0). 전체 `mvnw test`는 팀 지시대로 돌리지 않았다.
    - `LoginAttemptServiceTest` 9, `AuthServiceTest` 49, `AdminAccountServiceTest` 12, `UserAccountMapperLoginFailXmlTest` 4, `EmailVerificationServiceTest` 18, `AdminMemberServiceTest` 5, `SocialAndMyPageServiceTest` 16, `AdminAuthServiceTest` 13, `UserApiContractTest` 16
    - 새로 넣은 경우:
      - 잠긴 계정은 틀린 비밀번호도 423이고 BCrypt를 0회 부른다.
      - 관리자 10·11회째는 429(30분)이고 잠기지 않으며, 제한 중에는 맞는 비밀번호도 비교하지 않는다. 횟수는 99에서 멈춘다.
      - ADMIN 잠금 회원의 로그인·간편 로그인·인증코드 확인·재설정은 423 `ACCOUNT_LOCKED_BY_ADMIN`이다. 재설정은 토큰을 쓰지 않고, 확인 뒤 잠긴 경우(0행)도 423이다. (→ PR #205 검수에서 423은 토큰 확인 뒤로 옮겼다. 아래 「PR #205 검수 반영」)
      - AUTO_FAIL 잠금은 재설정으로 풀린다.
      - 관리자 대상 잠금은 409이고, 해제는 된다.
      - 숫자가 든 이름("합성회원000001")으로 찾기·인증코드 확인·재설정이 된다.
      - XML: 잠금·해제·재설정·탈퇴 SQL의 `LOCK_TYPE_CODE`, 재설정 WHERE.
  - DDL 사본·해시: `dummy_db/tools`에서 `tests.test_market_schema` 5건, `fastapi_server`에서 `tests.test_cutoff_cut_0_2` 16건 통과. pytest가 설치되어 있지 않아 같은 파일을 `python -m unittest`로 돌렸다.
  - 프론트: `npm run lint` 오류 0, `npm run build` 성공(기존 큰 chunk 경고만).
  - mock 개발 서버 + 헤드리스 Edge: 9개 항목 통과. 끝난 뒤 vite·Edge 프로세스와 5199·9337 포트가 비어 있음을 확인했다.
    - `locked` 로그인(틀린 비밀번호) → 10회 실패 안내
    - `spam_9921` 로그인 → 관리자 잠금 안내, [비밀번호 찾기] 링크 없음
    - 비밀번호 찾기 이름 칸에 "합성회원000001"이 그대로 남음
    - `spam_9921` 비밀번호 찾기 인증코드 확인 → 관리자 잠금 안내
    - 관리자 목록 "잠김(관리자)"·"잠김(10회 실패)"
    - 관리자 행 2개에 [잠금] 없음, 회원 행에는 있음
    - 회원을 잠그면 "잠김(관리자)"
- **확인 못 함**
  - DB가 필요한 IT(`…IT`)는 실행하지 않았다(지시). 로컬 DB에 alter를 실행한 뒤 아래 명령으로 돌린다. 시험 계정은 시험 안에서 `QaItAccounts`로 만들고 지운다.
    ```
    .\mvnw.cmd -s <빈 settings.xml> test -Ddb.it=true "-Dtest=UserAccountLoginFailIT,UserAccountLoginFailConcurrencyIT,LoginFailPoolIT,LoginSuccessFailureRaceIT" "-DargLine=-Ddb.it=true -Dfile.encoding=UTF-8 -Xmx512m"
    ```
  - 11/30 화면 확인 완료(STS+Vite, 관리자 10회 실패 30분 제한·[잠금] 없음·잠긴 관리자 [잠금 해제] 동작). (처음에는 mock에서 잠긴 관리자를 만들 수 없어 조건식만 코드로 확인했었다.)

## 다음 사람이 알아야 할 것
- `JwtAuthenticationFilter`(이미 받은 토큰의 401 `ACCOUNT_LOCKED`)는 바꾸지 않았다. 관리자가 잠근 회원의 남은 토큰도 "비밀번호 찾기" 문구를 받는다. 지금 프론트는 401이면 code와 상관없이 로그아웃하므로 동작 차이는 없지만, 문구를 맞추려면 공통 Security 파일을 고쳐야 한다(팀 확인 필요).
- `AuthErrors.requireValidName`은 이제 부르는 곳이 없지만 이미 있는 이름이라 지우지 않았다.
- 재설정 SQL이 0행일 때, 관리자 잠금이 아니면(그사이 탈퇴 등) 예전처럼 조용히 끝난다. (→ PR #205 검수에서 0행이면 늘 예외로 바꿨다)
- 명세 N-27-2는 "역할별 접근 제한"이라, 관리자 잠금 내용은 실제 잠금 기능인 N-27-3에 적었다.

## 보완 (2026-11-30, 화면 확인 후속)
화면을 확인하다가 세 가지가 나와 같은 브랜치에서 고쳤다. DB 구조(DDL·alter·제약)는 바꾸지 않았다.

| 지적 | 원인 | 고친 것 |
|------|------|---------|
| 계정 목록 상태 Chip "잠김(10회 실패)"·"잠김(관리자)"가 잘림 | 상태 열이 80px라 칸 안쪽이 56px였다. Chip 너비는 각각 102px·85px | `admin.css` 상태 열을 128px로 넓혔다. 늘어난 48px는 다른 고정 열의 남는 폭에서 덜었다(1280px 실측, 열마다 3px 이상 남김) |
| 비밀번호 찾기 재설정은 지금과 같은 비밀번호로 바꿀 수 있었음 | 마이페이지 변경(FP-222)에만 `SAME_PASSWORD` 검사가 있었다 | 아래 「같은 비밀번호」 |
| 관리자 계정은 서비스 검사로만 잠기지 않았음 | 잠그는 SQL 두 개에 관리자 조건이 없었다 | 아래 「관리자 잠금 SQL」 |

### 상태 열 너비 (1280px)
| 열 | 전 | 후 |
|----|----|----|
| 이름 | 104 | 98 |
| 권한 | 84 | 82 |
| 직군 | 92 | 86 |
| 최근 대안 점수 | 112 | 100 |
| 상태 | 80 | 128 |
| 작성 글 신고 | 100 | 88 |
| 가입일 | 108 | 104 |
| 관리 | 200 | 194 |

- 고정 열 합계(880px)가 같아 아이디·닉네임 열은 113px 그대로다.
- 상태 열만 넓히면 두 열이 89px로 줄어 아이디 4개·닉네임 1개가 말줄임됐다. 그래서 다른 고정 열에서 덜어 냈다.
- 상세 패널(`MemberDetailPanel`)의 상태 값은 338px 칸에 68px 한 줄이라 원래 잘리지 않았고, 고치지 않았다.

### 같은 비밀번호
- **서버**: `AuthService.resetPassword`는 관리자 잠금 거절(423) 다음, 토큰을 쓰기 전에 검사한다. 새 비밀번호가 지금 비밀번호와 같으면(BCrypt) 400 `SAME_PASSWORD`(`newPassword` 칸)다. 토큰·비밀번호·잠금은 모두 그대로다. (→ PR #205 검수에서 토큰 확인 뒤로 옮겼다. 토큰은 트랜잭션 되돌림으로 그대로 남는다)
- **문구는 한 곳에서 가져다 쓴다**: `AuthErrors.SAME_PASSWORD_MESSAGE`와 `samePassword()`로 모았다. `MyPageService.SAME_PASSWORD_MESSAGE`는 이름을 그대로 두고 이 값을 가리킨다. 마이페이지 응답은 전과 같다.
- **프론트**: `FindPasswordPage`가 이 오류를 새 비밀번호 칸 아래에 보인다. mock 재설정도 같은 응답을 준다(비밀번호가 없는 데모 계정은 비교하지 않음).

### 관리자 잠금 SQL
- **`AdminAccountMapper.updateLocked`**: `AND ROLE_CODE <> 'ROLE_ADMIN'`을 더해, 관리자 행은 0행이다.
- **`AdminAccountService.lock`**: 0행이면 다시 읽는다. 탈퇴가 아니면 409 `CANNOT_LOCK_ADMIN`, 탈퇴면 기존처럼 409 `ACCOUNT_WITHDRAWN`이다. 앞선 서비스 검사는 그대로다.
- **`UserAccountMapper.updateLoginFailure`**:
  - lock일 때 잠금 칸 네 개를 `CASE WHEN ROLE_CODE = 'ROLE_ADMIN' THEN 지금 값 ELSE 잠금 값 END`로 쓴다.
  - 관리자 행은 실패 횟수·마지막 실패 시각만 남아 30분 제한이 그대로 동작한다.
- 두 곳 모두 "서비스 검사와 별도로 SQL에서도 지킨다"는 주석을 달았다.

### 확인
- **단위 시험** 6개 클래스 111건 통과:

  | 클래스 | 건수 |
  |---|---|
  | `AuthServiceTest` | 52 |
  | `AdminAccountServiceTest` | 13 |
  | `LoginAttemptServiceTest` | 9 |
  | `UserAccountMapperLoginFailXmlTest` | 5 |
  | `SocialAndMyPageServiceTest` | 16 |
  | `UserApiContractTest` | 16 |

  새로 넣은 경우:
  - 같은 비밀번호로 재설정하면 400이다.
  - 10회 실패로 잠긴 회원이 같은 비밀번호로 재설정하면 400이고 잠금은 그대로다.
  - 관리자가 잠근 회원은 같은 비밀번호여도 423이 먼저다.
  - SQL이 0행이면 409 `CANNOT_LOCK_ADMIN`이고, 탈퇴였으면 `ACCOUNT_WITHDRAWN`이다.
  - XML에 관리자 조건이 들어 있다.
- **IT**(로컬 DB, `-Ddb.it=true`) 5개 클래스 9건 통과:

  | 클래스 | 건수 |
  |---|---|
  | 새 `AdminNeverLockedSqlIT` | 3 |
  | `UserAccountLoginFailIT` | 2 |
  | `UserAccountLoginFailConcurrencyIT` | 1 |
  | `LoginFailPoolIT` | 2 |
  | `LoginSuccessFailureRaceIT` | 1 |

  - `AdminNeverLockedSqlIT`: 관리자 행은 `updateLocked`가 0행이고, `updateLoginFailure(lock=true)`로도 ACTIVE에 실패 10회와 시각만 남는다. 회원 행은 그대로 AUTO_FAIL로 잠긴다.
  - `UserAccountLoginFailIT`는 가장 작은 USER_ID의 ACTIVE 회원(데모 계정일 수 있음)을 쓰던 것을, 시험 안에서 만든 `qa1127it` 계정으로 바꿨다(트랜잭션으로 되돌림).
- **프론트**: `npm run lint` 오류 0, `npm run build` 성공.
- **헤드리스 Edge**(1280×900, mock, 관리자 로그인):
  - 1·2쪽 모든 상태 Chip이 칸 안에 한 줄로 들어갔다. "잠김(관리자)"는 85px, "잠김(10회 실패)"는 102px이고 칸 안쪽은 104px다.
  - 다른 열에 넘치는 칸이 없다.
  - 표 1106px와 상자 1106px가 같아 가로 스크롤이 없다.
  - 전·후 캡처로 "잠김(10회 …" → "잠김(10회 실패)"를 눈으로 확인했다.
- **확인 못 함**: mock 화면의 같은 비밀번호 재설정 흐름은 헤드리스로 돌리지 않았다. 데모 계정은 비밀번호가 없어 같은 값을 만들 수 없다. 서버 시험과 lint·build만 확인했다.

## PR #205 검수 반영 (2026-11-30)
병합 전 검수에서 나온 4건을 같은 브랜치에서 고쳤다. FP-299(로그 기록) 작업은 넣지 않았다.

| 지적 | 원인 | 고친 것 |
|------|------|---------|
| [보안] 토큰 없이 비밀번호 대입 가능 | 재설정의 관리자 잠금(423)·같은 비밀번호(400 `SAME_PASSWORD`) 검사가 토큰 확인(`consume`) 앞이었다. 아이디·이메일·이름만 알면 맞는 비밀번호는 `SAME_PASSWORD`, 틀리면 `EMAIL_VERIFICATION_REQUIRED`로 갈렸다 | 두 검사를 `consume` 뒤로 옮겼다 |
| [DB] 제약의 NULL 구멍 | `CK_APU_LOCK_TYPE`은 LOCKED + 종류 NULL이면 `IN` 결과가 UNKNOWN이라 CHECK를 통과했다 | LOCKED 쪽에 `LOCK_TYPE_CODE IS NOT NULL`을 넣고 alter가 제약을 다시 만든다 |
| [DB] 재설정 SQL 0행이 200 | 0행이면 다시 읽어 관리자 잠금일 때만 423이고, 그 밖에는 조용히 끝났다 | 0행이면 늘 예외 |
| [DB] 예전 자동 잠금 사유 | 11/26 이전 코드(`accdbfa1`)는 사유를 `비밀번호 5회 연속 실패`로 저장했는데, alter는 `비밀번호 10회 실패`만 AUTO_FAIL로 분류했다 | 두 사유 모두 AUTO_FAIL |
| [화면] 간편 로그인 오류 문구 | `toSocialErrorMessage`에 `ACCOUNT_LOCKED_BY_ADMIN` 분기가 없었다. 콜백은 "다시 시도해 주세요", 계정 연결은 "아이디 또는 비밀번호가 맞지 않습니다"로 보였다 | 관리자 잠금 안내 분기 추가 |

### 재설정 검사 순서
- **새 순서**: 입력 형식(이름·새 비밀번호 규칙, 400) → 계정·이름 불일치(404) → **이메일 인증 토큰 확인**(없거나 틀리면 400 `EMAIL_VERIFICATION_REQUIRED`) → 관리자 잠금(423) → 같은 비밀번호(400 `SAME_PASSWORD`) → 비밀번호 변경.
- **토큰이 없거나 틀릴 때**: 비밀번호가 같든 다르든, 관리자 잠금이든 아니든 같은 토큰 오류다.
- **토큰이 맞을 때**:
  - 423·`SAME_PASSWORD`가 나온다.
  - 같은 `@Transactional` 안이라 예외가 나면 토큰 사용(`VERIFICATION_CODE.EXPIRES_AT` 갱신)도 되돌아간다. 같은 토큰으로 다른 비밀번호를 다시 시도할 수 있다.
- **404는 그대로 두었다**: 토큰 확인 전에 나는 정보 불일치 404다. 그 앞에는 입력 형식 검사만 있어, 토큰 없이 계정 상태(잠금·비밀번호)에 따라 응답이 달라지는 검사는 남지 않았다.
- **인증코드 확인(AUTH-08)**: 재설정 목적의 423은 원래 코드가 맞은 뒤에만 나와서 바꾸지 않았다.
- **재설정 SQL이 0행일 때**(`resetNotApplied`): 다시 읽은 행에 따라 오류를 고른다. 어느 경우든 트랜잭션은 되돌아간다.
  - 10회 실패가 아닌 잠금(관리자 잠금, 또는 종류 없는 잠금)이면 423 `ACCOUNT_LOCKED_BY_ADMIN`.
  - 행이 없거나, 탈퇴했거나, 그사이 상태가 다시 바뀌었으면 404 `ACCOUNT_NOT_FOUND`.
- **mock**:
  - `assertVerification`으로 토큰을 먼저 확인하고, 423·`SAME_PASSWORD`를 모두 통과한 뒤에 지운다. 서버의 트랜잭션 되돌림과 같은 결과다.
  - `consumeVerification`은 이름·동작 그대로다.
- **의도한 선택**: 잠긴 계정은 로그인에서 비밀번호와 상관없이 423이다. 그래서 아이디만으로 잠김 여부와 잠금 종류는 알 수 있다. 잠긴 계정에 비밀번호를 대입해 정답을 알아내는 것을 막으려고 고른 것이다(11/30 결정).

### 잠금 종류 제약·alter
- **`avenue_ddl.sql`**(C21 줄에 검수 내용 한 줄 추가):
  ```
  (ACCOUNT_STATUS_CODE = 'LOCKED' AND LOCK_TYPE_CODE IS NOT NULL AND LOCK_TYPE_CODE IN ('AUTO_FAIL', 'ADMIN'))
  OR (ACCOUNT_STATUS_CODE <> 'LOCKED' AND LOCK_TYPE_CODE IS NULL)
  ```
- **사본·해시**: `dummy_db/01_create_tables.sql`은 바이트 그대로 사본이다. `seed_report.json`의 `ddl_sha256`(CRLF→LF 기준)은 `d367da0e16d9729258d02571f2d447200d4e9ea4cbeb8bfd2b16efd035fa8fe2`다.
- **`alter_app_user_lock_type.sql`**:
  - 2) 종류 채우기: 사유가 `비밀번호 10회 실패`·`비밀번호 5회 연속 실패`면 AUTO_FAIL, 아니면 ADMIN이다.
  - 2) 바로잡기: 이전 판을 이미 실행한 DB는 `비밀번호 5회 연속 실패` 행이 ADMIN으로 채워져 있어, 그 행을 AUTO_FAIL로 바로잡는다.
    - 관리자가 사유를 이 글과 똑같이 직접 쓴 행도 바뀐다. 자동 잠금이 쓰던 글이라 그런 행은 없다고 보았다.
  - 3) 10회 실패로 잠긴 관리자 풀기: 두 사유 모두 해당한다.
  - 4) 제약 다시 만들기: 제약이 있으면 지우고 새 조건으로 다시 만든다.
    - 다시 실행해도 같은 결과다.
    - 맞지 않는 행이 남아 있으면 ORA-02293으로 멈춘다(제약은 없는 상태로 남음).
  - 확인 SELECT는 `SEARCH_CONDITION`도 보여 준다.
  - 머리말:
    - 실행한 뒤에는 이전 코드의 잠금 UPDATE(종류를 넣지 않음)가 ORA-02290으로 거절된다. 그래서 바로 새 코드로 바꾼다.
    - 그사이 생긴 LOCKED + NULL 행은 다시 실행해 채운다.
    - "제약에 걸린다"는 이전 설명을 이처럼 실제 동작에 맞게 고쳤다.
- **`docs/spec/sql/README.md`**: alter 줄을 같은 내용으로 고쳤다.
- **사유 글을 쓰는 다른 곳**: `비밀번호 5회 연속 실패`를 쓰는 코드·시험·문서는 저장소에 더 없다(`git grep`). 지금 코드가 쓰는 `비밀번호 10회 실패`(`updateLoginFailure`)는 그대로다.
- **실행 대상**: 로컬·공용 DB 모두 이 판 alter를 다시 실행해야 한다. 로컬은 사용자가 원격으로 실행한다.

### 간편 로그인 안내
- **`socialLoginConfig.toSocialErrorMessage`**: `ACCOUNT_LOCKED_BY_ADMIN`이면 "관리자가 잠근 계정입니다. 관리자에게 문의해 주세요."를 보인다. 콜백 화면과 계정 연결 화면이 함께 쓴다.
- **mock**: `mockSocialSettings.scenario`에 `LOCKED_BY_ADMIN`을 더했다. 계정 연결은 원래 관리자가 잠근 회원(`spam_9921`)에게 이 code를 준다.

### 바꾼 파일
| 파일 | 내용 |
|------|------|
| `backend/.../user/service/AuthService.java` | 재설정 검사 순서, 0행 예외(`resetNotApplied`) |
| `backend/.../user/service/AuthServiceTest.java` | 기본 1행 stub, "토큰을 쓰지 않음" 시험 3건을 새 순서로, 새 시험 3건 |
| 새 `backend/.../user/mapper/LockTypeConstraintSqlTest.java` | H2(Oracle 모드)로 DDL·alter 조건과 UPDATE를 그대로 실행 |
| 새 `backend/.../user/service/PasswordResetLockTypeIT.java` | 실제 Oracle에서 토큰 되돌림·제약 확인(db.it) |
| `docs/spec/sql/avenue_ddl.sql`, `dummy_db/01_create_tables.sql`, `dummy_db/seed_report.json` | 제약 조건, 사본, 해시 |
| `docs/spec/sql/alter_app_user_lock_type.sql`, `docs/spec/sql/README.md` | 사유 두 가지, 바로잡기, 제약 다시 만들기 |
| `frontend/src/features/auth/socialLoginConfig.js` | 관리자 잠금 안내 분기 |
| `frontend/src/features/auth/mocks/authMockHandlers.js`, `socialLoginMockHandlers.js`, `socialLoginMockData.js` | mock 재설정 순서, `LOCKED_BY_ADMIN` 시나리오 |
| `docs/ai/features.md`(N-03-3), `docs/spec/api/api_definition.md`·`api_spec_a.md`(AUTH-05·AUTH-10) | 순서·0행·간편 로그인 안내 |

### 확인
- **단위 시험** 9개 클래스 138건 통과:

  | 클래스 | 건수 |
  |---|---|
  | `AuthServiceTest` | 55 |
  | `EmailVerificationServiceTest` | 18 |
  | `SocialAndMyPageServiceTest` | 16 |
  | `UserApiContractTest` | 16 |
  | `AdminAccountServiceTest` | 13 |
  | `LoginAttemptServiceTest` | 9 |
  | `UserAccountMapperLoginFailXmlTest` | 5 |
  | 새 `LockTypeConstraintSqlTest` | 4 |
  | `UserLockSqlTest` | 2 |

  `AuthServiceTest` 새 시험:
  - 토큰이 없거나 틀리면 같은 토큰 오류다. 회원 3종(보통·관리자 잠금·10회 실패 잠금) × 토큰 2종(없음·틀림) × 비밀번호 2종(같음·다름), 12가지 모두 400 `EMAIL_VERIFICATION_REQUIRED`다.
  - 재설정은 `@Transactional`이고 `noRollbackFor`가 없다.
  - 0행이면 경우 4가지 모두 예외다(423 또는 404).

  `LockTypeConstraintSqlTest`:
  - 새 조건은 LOCKED + NULL과 종류 없이 잠그는 UPDATE를 거절한다.
  - 이전 조건은 LOCKED + NULL을 통과시켰다(구멍 재현).
  - alter는 DDL과 같은 조건으로 제약을 지우고 다시 만든다. 두 번 실행해도 된다.
  - alter의 UPDATE를 두 번 실행해도 결과가 같다. 두 사유 모두 AUTO_FAIL이 되고, 이전 판이 ADMIN으로 채운 행도 바로잡고, 관리자는 풀린다.
- **dummy_db** `python -m unittest`(tools/tests): 54건 중 50건 통과, 3건 건너뜀, 1건 오류.
  - 오류는 `bcrypt` 모듈이 이 PC에 없어서다. 이번 변경과 상관없다.
  - DDL 사본·해시 시험(`test_market_schema`, `test_ddl_copy_matches_canonical`)은 통과했다.
- **프론트**: `npm run lint` 오류 0, `npm run build` 성공.
- **헤드리스 Edge**(mock):
  - 콜백 화면은 로그인 화면으로 돌아와 관리자 잠금 안내를 보인다.
  - 계정 연결 화면에서 `spam_9921`로 연결하면 관리자 잠금 안내가 나오고 "아이디 또는 비밀번호" 문구는 없다.
  - mock 재설정에 토큰이 없거나 틀리면 `spam_9921`·`locked` 모두 400 `EMAIL_VERIFICATION_REQUIRED`다. 맞는 토큰이면 `locked`가 풀리고, 같은 토큰을 다시 쓰면 400이다.
- **IT는 돌리지 않았다**(지시: 로컬 제약을 다시 만드는 alter는 사용자가 원격으로 실행). alter를 다시 실행한 뒤 backend 폴더에서:
  ```
  .\mvnw.cmd -q -s target\empty-settings.xml test "-Ddb.it=true" "-Dtest=PasswordResetLockTypeIT,AdminNeverLockedSqlIT,UserAccountLoginFailIT,UserAccountLoginFailConcurrencyIT,LoginFailPoolIT,LoginSuccessFailureRaceIT" "-DargLine=-Ddb.it=true -Dfile.encoding=UTF-8 -Xmx512m -Xss512k -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=96m"
  ```

## 검수
> 검수 담당: 문서 담당자 · 형상 관리자 · 조장 (`README.md` 참고)

| 이름 | 역할 | 날짜 | 의견 |
|------|------|------|------|
| | | | |
