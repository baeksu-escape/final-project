# FP-299 인증·회원 시스템 로그 보강 (N-28-1)

- **날짜:** 2026-11-30
- **작성자:** 우찬 / Claude Code
- **브랜치:** `feature-A/FP-299-auth-logs`. `feature-A/FP-297-lock-type`(#205, 병합 전)에서 갈라졌다. 같은 파일 충돌을 피하려고 그 위에서 작업했다.
- **관련 N-ID:** N-28-1, N-03-1·N-03-2·N-03-3, N-02-3, N-01-6, N-04-3, N-27-1
- **관련 결정:** Q8·Q9(이번에 남길 로그 범위)

## 무엇을, 왜 바꿨나
- 지금까지 시스템 로그(SYSTEM_LOG)에는 로그인·관리자 2단계 인증·관리자 잠금·회원 탈퇴 정도만 남았다. 아이디·비밀번호 찾기, 재설정, 인증코드 발송, 간편 로그인 연결, 마이페이지 변경은 관리자가 추적할 수 없었다.
- 이 동작들이 성공·거절에 맞게 한 줄씩 남는다. 접근·감사 로그 화면의 시스템 로그 탭에서 구분(AUTH·INFO·WARN)별로 볼 수 있다.

## 새로 남기는 로그
아이디는 기존처럼 앞 2자 + `***`(`SystemLogService.maskLoginId`)만 넣는다. 이름·이메일·휴대폰·인증코드·비밀번호·토큰은 넣지 않는다.

| 동작 | 구분 | 글 예시 | 관련 회원 |
|------|------|---------|-----------|
| 비밀번호 재설정 완료 | AUTH | `비밀번호 재설정 (ab***)` | 그 회원 |
| 재설정으로 10회 실패 잠금이 풀림 | AUTH | `비밀번호 재설정, 10회 실패 잠금 해제 (ab***)` | 그 회원 |
| 관리자가 잠근 계정의 재설정 시도(인증코드 확인 단계, 423) | WARN | `비밀번호 찾기 거절 — 관리자 잠금 계정 (ab***)` | 그 회원 |
| 관리자가 잠근 계정의 재설정 시도(재설정 단계, 423) | WARN | `비밀번호 재설정 거절 — 관리자 잠금 계정 (ab***)` | 그 회원 |
| 아이디 찾기 성공 | AUTH | `아이디 찾기 (휴대폰, ab***)` | 그 회원 |
| 아이디 찾기 정보 불일치(404) | WARN | `아이디 찾기 정보 불일치 (이메일)` | 없음 |
| 비밀번호 찾기 정보 불일치(인증코드 확인 단계, 404) | WARN | `비밀번호 찾기 정보 불일치 (ab***)`(입력한 아이디를 가린 값) | 없음 |
| 인증코드 발송 | INFO | `인증코드 발송 (이메일·가입)`. 목적: 가입·아이디 찾기·비밀번호 찾기·이메일 변경. 휴대폰은 `(휴대폰·가입)`·`(휴대폰·아이디 찾기)` | 없음 |
| 간편 로그인 연결(AUTH-05) | AUTH | `간편 로그인 연결 (KAKAO, ab***)` | 그 회원 |
| 간편 로그인으로 가입하며 연결(AUTH-06) | AUTH | `간편 로그인 연결 — 가입 (GOOGLE, ab***)` | 새 회원 |
| 마이페이지 비밀번호 변경 | AUTH | `비밀번호 변경 (ab***)`(출처 member-service) | 그 회원 |
| 마이페이지 이메일 변경 | INFO | `이메일 변경 (ab***)`(출처 member-service) | 그 회원 |

- 구분은 기존 기준을 따랐다:
  - AUTH: 인증·계정 보안이 바뀐 성공. 로그인 성공, 관리자 비밀번호 변경과 같다.
  - WARN: 거절·의심. 로그인 실패와 같다.
  - INFO: 일반 정보 변경·안내. 직군 변경, 회원 탈퇴와 같다.
- 관리자 로그인 번호 발송은 원래 남기지 않았고, 이번에도 바꾸지 않았다.

### 남기지 않는 것(이유)
- **접속지 제한(ClientRateLimiter)에 걸린 요청**
  - 컨트롤러에서 서비스 전에 429로 끝나므로 로그가 없다. 인증코드 발송과 간편 로그인 연결이 여기에 해당한다.
  - 하루 상한·형식·중복으로 거절된 발송도 남기지 않는다.
- **비밀번호 재설정 요청(AUTH-10)의 정보 불일치 404**
  - 토큰을 확인하기 전에 나는 오류라, 누구나 토큰 없이 대량으로 보낼 수 있다.
  - 비밀번호 찾기의 불일치는 코드를 맞힌 뒤인 인증코드 확인(AUTH-08) 단계에서만 남긴다. 화면 흐름에서는 이 단계에서 먼저 걸린다.
- **찾기의 400**(이름·방법·토큰 없음): 인증을 거치지 않은 요청이라 남기지 않는다.
- **간편 로그인 연결 해제**: 해제 기능(API·화면)이 아직 없다. 연결은 탈퇴할 때 함께 지워지고, 탈퇴 로그는 이미 있다.

## 로그를 남기는 방식
- **새 `user/service/AuthEventLog`가 순서를 맡는다**
  1. 업무를 자기 트랜잭션(TransactionTemplate)으로 실행한다.
  2. 커밋·롤백이 끝나 DB 연결을 돌려준다.
  3. 업무가 적어 둔 로그 한 줄(Draft)을 남긴다.
  - 트랜잭션 안에서 로그(REQUIRES_NEW)를 남기면 요청 하나가 연결 두 개를 쥐어, 몰린 요청이 풀을 바닥낸다(PR #173). 그래서 이렇게 했다.
- **`@Transactional`을 `AuthEventLog.run`으로 바꿨다**: `AuthService.signup`·`findId`·`resetPassword`, `MyPageService.changeEmail`.
  - 거절 오류는 트랜잭션 안에서 던져 예전처럼 되돌아간다. 토큰도 다시 쓸 수 있다.
- **`EmailVerificationService.verify`는 `runCommittingApiErrors`를 쓴다**
  - ApiException이어도 커밋하고 던진다. 예전 `@Transactional(noRollbackFor = ApiException.class)`와 같아서, 틀린 코드의 시도 횟수는 지금처럼 저장된다.
- **트랜잭션 없이 한 문장만 저장하는 곳은 저장 뒤 바로 남긴다**
  - 인증코드 발송: `CodeSendGuard` 잠금·트랜잭션이 끝난 뒤
  - 간편 로그인 연결
  - 마이페이지 비밀번호 변경
- **로그 저장이 실패해도** `SystemLogService`가 예외를 삼키므로 응답(성공·오류)은 바뀌지 않는다.
- **부르는 쪽 조건**: 이 메서드들은 컨트롤러에서 트랜잭션 없이 부른다. 다른 트랜잭션 안에서 부르면 로그가 그 트랜잭션 안에서 남으니 그렇게 쓰지 않는다.

## 바뀐 파일
| 파일 | 변경 내용 (1줄) |
|------|-----------------|
| `backend/.../user/service/AuthEventLog.java` (새 파일) | 트랜잭션을 끝낸 뒤 로그 한 줄을 남기는 도우미, 출처 상수 |
| `backend/.../user/service/AuthService.java` | 가입(간편 로그인 연결)·아이디 찾기·재설정 로그, `@Transactional` → `AuthEventLog.run` |
| `backend/.../user/service/EmailVerificationService.java` | 발송 INFO, 재설정 목적 확인의 불일치·관리자 잠금 WARN, `verify` → `runCommittingApiErrors` |
| `backend/.../user/service/PhoneVerificationService.java` | 발송 INFO |
| `backend/.../user/service/social/SocialLoginService.java` | 간편 로그인 연결 AUTH |
| `backend/.../user/service/MyPageService.java` | 비밀번호 변경 AUTH, 이메일 변경 INFO(`AuthEventLog.run`) |
| 백엔드 시험 5개 + 새 `SystemLogAssertions` | 아래 「확인」 |
| `backend/.../CodeSendDailyLimitConcurrencyIT.java` | `SystemLogService`를 `@MockBean`으로. 발송 성공 로그가 로컬 SYSTEM_LOG(수정·삭제 금지)에 남지 않게 |
| `frontend/.../auth/mocks/authMockHandlers.js`·`myPageMockHandlers.js`·`socialLoginMockHandlers.js`·`socialLoginMockData.js` | 서버와 같은 구분·글로 mock 로그를 낸다(`addMockAuthLog`). 연결 키 → 제공자 기억 |
| `frontend/.../admin/mocks/adminMockShared.js` | 인증 mock 로그를 시스템 로그 목록에 쌓는다(`onMockAuthLog`, 가져오기 순환을 피하려고 받는 쪽이 등록) |
| `frontend/.../admin/pages/AdminAccountsPage.jsx` | 버튼이 하나도 없는 관리 칸(잠기지 않은 다른 관리자)에 다른 빈 칸처럼 "—" |
| `docs/ai/features.md` | N-28-1에 남기는 이벤트 목록 🆕 11/30 |
| `docs/logs/features-A/FP-297-lock-type.md` | "잠긴 관리자 [잠금 해제] 화면 미확인"을 "11/30 화면 확인 완료"로 |

## DB·API 변경
- **DB**: 없다. SYSTEM_LOG를 그대로 쓰고, DDL·제약은 바꾸지 않았다.
- **API**: 경로·요청·응답은 그대로다. 오류 순서와 code도 같다.
- **영향 받는 기능·팀원**: 관리자 접근·감사 로그 화면(시스템 로그 탭)에 줄이 늘어난다. 다른 팀 파일은 바꾸지 않았다.

## 확인
- **확인함**
  - 단위 시험: 14개 클래스 205건 통과(`-Dtest`, 전체 `mvnw test`는 돌리지 않음).

    | 클래스 | 건수 |
    |---|---|
    | AuthServiceTest | 56 |
    | EmailVerificationServiceTest | 21 |
    | PhoneVerificationServiceTest | 13 |
    | SocialAndMyPageServiceTest | 18 |
    | WithdrawalServiceTest | 12 |
    | LoginAttemptServiceTest | 9 |
    | AdminAccountServiceTest | 13 |
    | AdminAuthServiceTest | 13 |
    | AdminMemberServiceTest | 5 |
    | UserAccountMapperLoginFailXmlTest | 5 |
    | UserApiContractTest | 16 |
    | SecurityConfigTest | 14 |
    | LockedAccountTokenTest | 4 |
    | ClientRateLimiterTest | 6 |

    새로 넣은 시험:
    - 위 표의 각 동작이 성공·거절에 맞는 구분·글·관련 회원으로 한 줄 남는다.
    - 거절된 발송·토큰 전 재설정 404·찾기 400은 남지 않는다.
    - 로그 글에 이름·이메일·휴대폰·아이디 원문·코드·비밀번호·토큰이 없다.
    - `insertLog`가 예외를 던져도 찾기·재설정·발송·확인·연결·변경의 응답이 그대로다.
  - IT(로컬 DB, `-Ddb.it=true`): 6개 클래스 11건 통과. 시험 계정은 시험 안에서 만들고 지웠다.

    | 클래스 | 건수 |
    |---|---|
    | AdminNeverLockedSqlIT | 3 |
    | UserAccountLoginFailIT | 2 |
    | UserAccountLoginFailConcurrencyIT | 1 |
    | LoginFailPoolIT | 2 |
    | LoginSuccessFailureRaceIT | 1 |
    | CodeSendDailyLimitConcurrencyIT | 2 |
  - 프론트: `npm run lint` 오류 0, `npm run build` 성공.
  - mock 개발 서버와 헤드리스 Edge에서 확인했다.
    - 앱의 API 함수(mock)로 동작을 일으켰다: 발송, 비밀번호 찾기 불일치·관리자 잠금, 10회 실패 잠금 계정 재설정, 휴대폰 아이디 찾기 불일치·성공, 가입 발송.
    - 관리자로 로그인해 접근·감사 로그 > 시스템 로그 탭을 열었다. 전체·AUTH·INFO·WARN 구분마다 새 줄이 맞는 구분으로 보였다.
    - 계정 목록에서 다른 관리자 행(admin_park·admin_lee)의 관리 칸이 "—"였다. 끝난 뒤 개발 서버·Edge를 껐다.
- **확인 못 함**: 마이페이지 변경과 간편 로그인 연결의 mock 로그는 화면 흐름으로 돌리지 않았다. 데모 계정에 비밀번호가 없고, 연결은 소셜 흐름이 필요하다. 서버 단위 시험과 lint·build로만 확인했다.

## 다음 사람이 알아야 할 것
- 새 인증·회원 로그를 더할 때는 `AuthEventLog`를 쓴다. 트랜잭션이 있으면 `run`으로 감싸고 `Draft`에 적는다. 없으면 저장 뒤 `record`를 부른다. 트랜잭션 안에서 `SystemLogService.record`를 직접 부르지 않는다.
- 아이디 찾기 404는 같은 인증 토큰으로 되풀이할 수 있다. 404면 되돌려 토큰이 남기 때문이고, 그때마다 WARN이 남는다. 토큰 수명(10분) 안에서만 그렇다.
- `MyPageService.selectJobType`의 직군 변경 로그는 예전부터 트랜잭션 안에서 남는다. 이번 범위가 아니라 그대로 두었다.

## 검수
> 검수 담당: 문서 담당자 · 형상 관리자 · 조장 (`README.md` 참고)

| 이름 | 역할 | 날짜 | 의견 |
|------|------|------|------|
| | | | |
