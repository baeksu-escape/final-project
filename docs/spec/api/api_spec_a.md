# API 명세서 — A팀 (회원·인증, 마이페이지, 데이터 입력, 관리자)

> A팀(우찬·경환) API의 요청·응답 상세다. 관리: A팀. 작성 규칙은 [README](README.md) 3장, 전체 목록과 ID는 [API 정의서](api_definition.md)에 있다.
>
> - **원본:** 우찬 님 「A팀 API 명세 — 반영 요청(11/16)」. develop `bfe6b94`(PR #50·#52·#53 병합 후)의 실제 Spring Controller·DTO에서 뽑은 내용이다. 🆕 11/18 이 파일로 옮겼다(그 전에는 정의서에 요약만 있었다). 그 뒤 코드가 바뀌면 A팀이 이 파일을 고친다.
> - 🆕 최근 변경 (12/03, FP-322): MEM-02 가림 해제는 비밀번호 확인 없이 본인만(요청 본문 없음). MEM-09 `POST /api/members/me/job-change` 추가 — 마이페이지 직군 변경은 [점수 산출하기] 때 확정. MEM-05는 첫 선택·입력 저장 전 다시 고르기만 받고, 저장한 회원은 409 `JOB_TYPE_LOCKED`(다시 사용). MEM-09의 이미 쓰인 requestId는 직군 변경 재전송일 때만 처음 결과, 일반 산출 번호 등은 409 `REQUEST_ID_CONFLICT`
> - 🆕 최근 변경 (12/01, FP-291 리뷰): 연결 키 30분(AUTH-05·06), AUTH-06 소셜 가입 중 동시 연결 409 `SOCIAL_ALREADY_LINKED`(가입 전체 되돌림), 시작 주소 같은 IP 1분 30회 초과면 콜백 `error=social_busy`
> - 🆕 최근 변경 (12/01, FP-291 3차): 간편 로그인 REAL 모드에 카카오·네이버 추가(Google과 같은 state·nonce·502 규칙). AUTH-04 응답 `profile.nickname` 추가(카카오 닉네임, 이메일은 `null`일 수 있음)
> - 🆕 최근 변경 (12/01, FP-291): 간편 로그인 REAL 모드(Google) — 시작 주소가 Google로 보내고, AUTH-04 요청에 `state`·`nonce` 추가(REAL 필수, 2차: 시작한 브라우저만 교환 — 로그인 CSRF 막기, 시작 주소 `?nonce=`), 새 오류 400 `INVALID_SOCIAL_STATE`·`SOCIAL_PROVIDER_NOT_CONFIGURED`, 502 `SOCIAL_PROVIDER_FAILED`, REAL 응답 `devMode: false`(AUTH-04·05)
> - 🆕 최근 변경 (12/01, FP-295 보안 보강): AUTH-07 같은 이메일 60초 재요청 대기 429 `CODE_SEND_COOLDOWN`, SMTP 모드 서비스 전체 하루 인증 메일 상한 503 `EMAIL_DAILY_LIMIT`(AUTH-07, AUTH-01 관리자 인증번호, ADM-ME-1 재확인 번호, 잠금 알림은 보내지 않고 WARN)
> - 🆕 최근 변경 (12/01, FP-295): 인증 메일 발송 실패 503 `EMAIL_SEND_FAILED`(AUTH-07, AUTH-01 관리자 인증번호, ADM-ME-1 재확인 번호 — 인증 기록·하루 발송 횟수 남지 않음). AUTH-01·05 일반 회원이 10회째로 잠기면 본인 이메일로 잠금 알림 메일 1회(실패해도 423 그대로)
> - 🆕 최근 변경 (11/30, FP-297): 잠금 종류(`lockTypeCode` `AUTO_FAIL`·`ADMIN`, DDL C21). AUTH-01·04·05 잠긴 계정은 비밀번호와 상관없이 423, 관리자가 잠근 회원 423 `ACCOUNT_LOCKED_BY_ADMIN`, 관리자 계정은 10회째부터 잠그지 않고 30분 429. AUTH-08(재설정)·10 관리자가 잠근 회원 423, 찾기 이름은 빈 값·50자만 400(가입 형식 안 봄, AUTH-09도). ADM-06 관리자 계정 잠금 409 `CANNOT_LOCK_ADMIN`, ADM-05·06·08 `lockTypeCode` 추가. 보완: AUTH-10 지금과 같은 비밀번호 400 `SAME_PASSWORD`(MEM-04와 같음), 관리자 계정은 잠그는 SQL에서도 잠기지 않음
> - 🆕 최근 변경 (11/27, FP-258 PR #173 검수): AUTH-06 필수 동의 `agreeTerms`·`agreePrivacy` 각각 검사(`agreeCreditInfo` 삭제), AUTH-06·10, MEM-04 64자 초과 문구, AUTH-01·05 10회째 잠기는 관리자·AUTH-11 잠긴 관리자 423 `ADMIN_ACCOUNT_LOCKED`, AUTH-01·05 IP 실패 제한을 요청 전에 셈, AUTH-07·14 하루 상한을 동시 요청에도 지킴
> - 🆕 최근 변경 (11/27, FP-258 13차-1): 같은 IP 반복 시도 제한 429 `TOO_MANY_REQUESTS`(AUTH-01·05·07·13·14·16), 인증코드 하루 10회 상한 429 `CODE_SEND_DAILY_LIMIT`(AUTH-07·14), AUTH-06 필수 동의 2개 따로 받기(`agreeTerms`·`agreePrivacy`), 새 비밀번호 ASCII 출력 문자만(AUTH-06·10, MEM-04), AUTH-01·05 실패 횟수를 계정 행 잠금으로 셈
> - 🆕 최근 변경 (11/27, FP-258 12차): AUTH-16 아이디 중복 확인 추가(가입 4단계 [중복 확인], AUTH-13과 같은 모양)
> - 🆕 최근 변경 (11/27, FP-258 PR #164 검수): AUTH-01·05 잠긴 관리자 423 `ADMIN_ACCOUNT_LOCKED`, AUTH-07 목적별 이메일 형식(가입·이메일 변경만 새 규칙), AUTH-14·15 `purpose` 설명 정정
> - 🆕 최근 변경 (11/26, FP-258): AUTH-01 단계적 로그인 제한(429 `LOGIN_TEMPORARILY_BLOCKED`, 10회 잠금), AUTH-09 휴대폰·이메일 인증 필수와 `loginId` 응답, AUTH-08·10 `name` 추가, 인증 목적 `FIND_ID`(DDL C17). 2차: 이메일 규칙 통일·소문자 저장(AUTH-06·07·08·09·10, MEM-03), AUTH-08(재설정)·09·10 이름 형식 400 `name` 칸, AUTH-01 아이디 소문자 조회
> - 최근 변경 (11/23, FP-222): MEM-08 닉네임 변경 추가(`SAME_NICKNAME` 추가), MEM-04가 400 `SAME_PASSWORD`를 실제로 돌려줌
> - 최근 변경 (11/19, FP-227): 자산 4종 저장(DDL C13). INP-02 요청 본문 모양은 바뀌지 않고, INP-01이 저장된 4종을 그대로 돌려준다
> - 🆕 최근 변경 (11/28, FP-298): MEM-05 저장한 회원도 직군 변경(기존 입력·평가 유지), 같은 직군 400 `SAME_JOB_TYPE`, `JOB_TYPE_LOCKED`는 쓰지 않음
> - 최근 변경 (11/19, FP-227): MEM-05 저장 전 직군 변경 허용(`JOB_TYPE_LOCKED` 추가)
> - 🆕 최근 변경 (11/19, FP-90): 7장 대출 상품 LOAN-01~05 추가(경환), 5장 오류 code에 `PRODUCT_NOT_FOUND`
> - 이전 변경 (11/18, FP-219): AUTH-06 가입 요청에 휴대폰 인증 토큰 추가·이름·닉네임 규칙, 닉네임 중복 확인·휴대폰 인증번호 발송·확인 API(AUTH-13~15) 추가
> - 11/18 확인: 아래 경로는 모두 develop `5ff443c` 코드에 있다.
> - AUTH-13~15와 AUTH-06 변경은 FP-219(PR #89, 11/19 develop 병합) 코드 기준. ID는 API 정의서 2-1에서 확정 🆕 11/19
> - 상태 표시: ✅ 구현·develop 병합 · 🟡 새로 만든 경로(원래 명세에 없던 것) · ↗ 다른 팀 담당(그 팀 명세서를 본다)
> - 프론트 코드의 `TODO(D-20) docs/spec/api/api_spec_a.md가 정해지면 …` 주석은 이 파일을 가리킨다.

---

## 0. 공통 규칙 — A팀 코드가 정한 것

정의서 1장 공통 규칙에도 같은 내용이 있다.

| 항목 | 규칙 |
|---|---|
| 오류 응답 | `{ "code", "message", "fieldErrors": [{ "field", "message" }] }`. `fieldErrors`는 입력 칸 오류일 때만 |
| 토큰 종류 | JWT에 `scope` 클레임이 있다. 일반 API는 `ACCESS`만 받는다. 관리자 2단계 인증 중 쓰는 1회용 토큰(`ADMIN_LOGIN_CHALLENGE`·`ADMIN_PASSWORD_SETUP`·`ADMIN_STEP_UP`)으로 일반 API를 부르면 401 |
| 옛 토큰 | `scope`가 없는 토큰(PR #53 이전 발급)은 401. 다시 로그인하면 된다 |
| 잠긴 계정 | `ACCOUNT_STATUS_CODE = LOCKED`인 계정은 이미 받은 토큰으로도 401 `ACCOUNT_LOCKED`. 잠금을 풀면 같은 토큰이 다시 동작 |
| 탈퇴 계정 | 이미 받은 토큰으로 401 `UNAUTHORIZED` |
| 재확인 헤더 | 관리자 민감 작업은 헤더 `X-Step-Up-Token`(`ADMIN_STEP_UP` 토큰) 필요. 없거나 만료면 401 `STEP_UP_REQUIRED`. CORS 허용 헤더에 추가됨 |
| 쪽 넘기기 | 관리자 목록은 `page`(0부터)·`size`. 응답 `{ items, page, size, totalCount }` |
| 시각 | 응답 시각은 ISO-8601 + 오프셋(`+09:00`) |

## 1. 회원·인증 (AUTH) — N-01~03

| ID | 메서드 · 경로 | 요청 | 응답 | 인증 | 상태 |
|---|---|---|---|---|---|
| AUTH-01 | `POST /api/auth/login` | `{ loginId, password }` | 일반: `{ accessToken, user }`<br>관리자: `{ twoFactorRequired: true, challengeToken, maskedEmail }` | 없음 | ✅ (관리자 응답 추가) 🆕 11/26 FP-258 틀리면 401, 5회째 실패하면 5분 동안 비밀번호와 상관없이 429 `LOGIN_TEMPORARILY_BLOCKED`(남은 분 문구, 제한 중 횟수 그대로), 누적 10회째 잠금 423. 잠긴 계정은 틀리면 401·맞으면 423 그대로. 🆕 11/27 잠긴 관리자가 맞으면 423 `ADMIN_ACCOUNT_LOCKED`(비밀번호 찾기 안내 없음). 🆕 11/30 FP-297 잠긴 계정은 **비밀번호와 상관없이 423**(횟수 안 셈): 10회 실패 `ACCOUNT_LOCKED`, 관리자가 잠근 회원 `ACCOUNT_LOCKED_BY_ADMIN`, 관리자 `ADMIN_ACCOUNT_LOCKED`. 관리자 계정은 10회째와 그 뒤 실패마다 잠그지 않고 30분 429 `LOGIN_TEMPORARILY_BLOCKED`. 🆕 12/01 FP-295 일반 회원이 10회째로 잠기는 순간 한 번 본인 이메일로 잠금 알림 메일(잠금 커밋 뒤, 비밀번호 찾기로 풀 수 있다는 안내). 발송이 실패해도 423·잠금은 그대로이고 시스템 로그 WARN만(AUTH-05 연결도 같음). 관리자 인증번호 발송 실패는 503 `EMAIL_SEND_FAILED`. 🆕 12/01 FP-295 보안 보강 SMTP 모드에서 서비스 전체 하루 인증 메일 상한(기본 300통)이면 관리자 인증번호도 503 `EMAIL_DAILY_LIMIT`(1분 재전송 규칙은 그대로), 잠금 알림 메일은 보내지 않고 시스템 로그 WARN만 |
| AUTH-02 | `POST /api/auth/logout` | — | `{}` | ACCESS | ✅ |
| AUTH-03 | `GET /api/auth/me` | — | `{ user }` | ACCESS | ✅ |
| AUTH-04 | `POST /api/auth/social/exchange` | `{ code, state, nonce }` 🆕 12/01 (`state`·`nonce`는 REAL만) | `{ result: LINKED \| LINK_REQUIRED, accessToken, user, linkKey, provider, profile, devMode }` | 없음 | ✅ 🆕 11/30 FP-297 연결된 계정이 잠겼으면 AUTH-01과 같은 잠금 종류별 423. 🆕 12/01 FP-291 3차: REAL 제공자 Google·카카오·네이버(같은 state·nonce 규칙). 응답 `profile`에 `nickname` 추가 — 카카오는 실명 대신 닉네임만(가입 화면 닉네임 칸 초안), 이메일은 비즈 앱이 아니면 `null`(가입 화면에서 직접 입력·인증). 네이버는 `name`·`email` |
| AUTH-05 | `POST /api/auth/social/link` | `{ linkKey, loginId, password }` | `{ accessToken, user }` | 없음 | ✅ 🆕 11/30 FP-297 아이디·비밀번호 확인은 AUTH-01과 같은 규칙(잠긴 계정 늘 423, 관리자 30분 제한). 관리자가 잠근 회원은 423 `ACCOUNT_LOCKED_BY_ADMIN` — 콜백·계정 연결 화면 모두 관리자 문의 안내(PR #205 검수) |
| AUTH-06 | `POST /api/auth/signup` | `{ loginId, name, nickname, phone, email, password, birthYear, ageGroup, agreeTerms, agreePrivacy, agreeMarketing, emailVerificationToken, socialLinkKey, phoneVerificationToken }` 🆕 11/27 | `{ userId }` | 없음 | ✅ (🆕 11/18 `phoneVerificationToken` 필수, 아래 설명) 🆕 12/01 FP-291 리뷰: `socialLinkKey`(간편 로그인 연결 키)는 30분(이전 10분) — 지나면 400 `SOCIAL_LINK_EXPIRED`. 가입 중 같은 소셜 계정이 다른 계정에 먼저 연결되면(동시 요청) 409 `SOCIAL_ALREADY_LINKED`이고 가입 전체가 되돌아간다(계정·동의·인증 토큰 사용) |
| AUTH-07 | `POST /api/auth/email/send` | `{ email, purpose, loginId }` | `{ expiresInSeconds }` | 없음 | ✅ 🆕 11/26 `purpose`에 `FIND_ID`(가입 여부와 상관없이 보냄). 🆕 11/27 이메일 형식은 `SIGNUP`·`CHANGE_EMAIL`만 새 규칙, `FIND_ID`·`RESET_PASSWORD`는 기본 형식(@·점·100자)만 본다(기존 이메일 허용). 🆕 12/01 FP-295 SMTP 모드는 목적별 제목의 UTF-8 HTML 메일(코드·유효 시간·무시 안내, 이름·아이디 없음), 발송 실패 503 `EMAIL_SEND_FAILED`(인증 기록·하루 횟수 남지 않음). 🆕 12/01 FP-295 보안 보강 같은 이메일은 60초에 한 번(목적 무관, `avenue.auth.email.resend-wait-seconds`) — 더 빨리 부르면 429 `CODE_SEND_COOLDOWN`(문구 끝 "N초 뒤"가 남은 초, 하루 횟수 안 씀). SMTP 모드에서 서비스 전체 오늘 인증 메일이 상한(기본 300통, `avenue.auth.email.daily-global-limit`) 이상이면 503 `EMAIL_DAILY_LIMIT` |
| AUTH-08 | `POST /api/auth/email/verify` | `{ email, code, purpose, loginId, name }` 🆕 11/26 | `{ verificationToken }` | 없음 | ✅ 🆕 11/26 `RESET_PASSWORD`는 아이디·이메일·이름이 같은 계정만(아니면 404), `FIND_ID`는 계정을 보지 않음. 🆕 11/26 2차 `RESET_PASSWORD`는 이름 형식(가입과 같은 규칙)을 코드보다 먼저 보고 틀리면 400 `INVALID_INPUT`(`name` 칸). 🆕 11/30 FP-297 이름은 가입 형식을 보지 않고 빈 값·50자 초과만 400, 찾은 회원이 관리자가 잠근 계정이면 423 `ACCOUNT_LOCKED_BY_ADMIN`(코드는 확인 처리 안 함) |
| AUTH-09 | `POST /api/auth/find-id` | `{ method, name, phone, email, verificationToken }` 🆕 11/26 | `{ maskedLoginId, loginId }` 🆕 11/26 | 없음 | ✅ (관리자 계정은 찾지 않음) 🆕 11/26 FP-258 `method` `PHONE`이면 `phone` + AUTH-15 토큰, `EMAIL`이면 `email` + AUTH-08 토큰(둘 다 목적 `FIND_ID`). 방법이 틀리면 400 `INVALID_INPUT`(`method` 칸), 토큰이 없으면 가입과 같은 400(휴대폰 `phone` 칸·이메일 `EMAIL_VERIFICATION_REQUIRED`). 이름이 같은 일반 회원이 없으면 404(토큰은 쓰지 않은 채 남음). 🆕 11/26 2차 이름 형식이 틀리면 맨 먼저 400 `INVALID_INPUT`(`name` 칸). 🆕 11/30 FP-297 이름은 가입 형식을 보지 않고 빈 값·50자 초과만 400, 같은지는 저장된 이름과 비교 |
| AUTH-10 | `POST /api/auth/password/reset` | `{ loginId, name, email, emailVerificationToken, newPassword }` 🆕 11/26 | `{}` | 없음 | ✅ (관리자 아이디는 "없는 계정"과 같은 404) 🆕 11/26 아이디·이메일·이름이 같은 계정만, 아니면 같은 404. 2차 이름 형식이 틀리면 맨 먼저 400 `INVALID_INPUT`(`name` 칸). 🆕 11/30 FP-297 이름은 빈 값·50자 초과만 400. 10회 실패 잠금(`AUTO_FAIL`)만 풀고, 관리자가 잠근 회원은 423 `ACCOUNT_LOCKED_BY_ADMIN`. 그다음 새 비밀번호가 지금 비밀번호와 같으면 400 `SAME_PASSWORD`(`newPassword` 칸, "지금 쓰는 비밀번호와 같습니다. 다른 비밀번호를 입력해 주세요.", MEM-04와 같음) — 잠금·비밀번호는 그대로. 🆕 11/30 PR #205 검수 순서: 입력 형식 400 → 계정·이름 불일치 404 → 이메일 인증 토큰 확인(없거나 틀리면 400 `EMAIL_VERIFICATION_REQUIRED`, 비밀번호·잠금과 상관없이 같음) → 423 → `SAME_PASSWORD`. 423·`SAME_PASSWORD`면 트랜잭션이 되돌아가 토큰은 쓰이지 않은 채 남는다(같은 토큰으로 다시 시도). 재설정 SQL이 0행이면 200 없이 423(관리자 잠금) 또는 404(그사이 탈퇴 등) |
| AUTH-11 | `POST /api/auth/admin/verify-code` | `{ challengeToken, code }` | 통과: `{ token, user, passwordChangeRequired: false }`<br>임시 비밀번호: `{ passwordChangeRequired: true, passwordSetupToken }` | 없음(challengeToken) | ✅ |
| AUTH-12 🟡 | `POST /api/auth/admin/password-setup` | `{ passwordSetupToken, newPassword }` | `{ token, user }` | 없음(setup 토큰) | ✅ |
| AUTH-13 | `POST /api/auth/nickname/check` | `{ nickname }` | `{ available }` | 없음 | ✅ (FP-219, PR #89 · ID는 정의서에서 확정 🆕 11/19) |
| AUTH-14 | `POST /api/auth/phone/send` | `{ phone, purpose }` | `{ expiresInSeconds }` | 없음 | ✅ (FP-219, PR #89 · ID는 정의서에서 확정 🆕 11/19) 🆕 11/26 `purpose`는 `SIGNUP`·`FIND_ID` |
| AUTH-15 | `POST /api/auth/phone/verify` | `{ phone, code, purpose }` | `{ verificationToken }` | 없음 | ✅ (FP-219, PR #89 · ID는 정의서에서 확정 🆕 11/19) 🆕 11/26 `FIND_ID` 토큰은 AUTH-09에 넣음 |
| AUTH-16 🆕 11/27 | `POST /api/auth/login-id/check` | `{ loginId }` | `{ available }` | 없음 | ✅ (FP-258 12차, 🆕 11/27 13차-1 정의서 행 추가) |

- `user` = `{ userId, name, role, jobType, hasScore }`
- 🆕 12/01 **간편 로그인 REAL 모드**(FP-291, Google·🆕 3차 카카오·네이버. `avenue.auth.social.mode=REAL`, 기본은 DEV)
  - 시작 주소 `GET /oauth2/authorization/{provider}`(302):
    - 🆕 12/01 FP-291 리뷰: 같은 IP가 1분에 30회를 넘게 부르면(DEV·REAL) state·코드 없이 콜백 `?error=social_busy`로 보낸다(JSON 429 아님, 기본값이라 팀원 설정 없음).
    - DEV는 지금처럼 프론트 콜백 `?code=`로 보낸다.
    - REAL은 서버가 state(10분, 1회용, 시작한 제공자와 묶음)를 만들어 Google 인증 주소로 보낸다(`response_type=code`, `client_id`, `redirect_uri`=`avenue.auth.social.callback-url`, `scope=openid email profile`, `state`).
    - Google은 프론트 콜백 `?code=…&state=…`으로 돌려보낸다.
    - 콜백 `error` 값:

      | 값 | 뜻 |
      |---|---|
      | `invalid_provider` | 모르는 제공자 |
      | `social_provider_not_configured` | 그 제공자 키 없음(🆕 3차: 카카오·네이버도 키가 있으면 쓴다) |
      | `social_busy` | state가 1만 건 쌓임, 🆕 12/01 같은 IP 1분 30회 초과(FP-291 리뷰) |
      | `access_denied` | 사용자가 제공자 화면에서 취소 |
      | `social_nonce_missing` | 🆕 12/01 2차: REAL 시작에 `nonce`가 없거나 16~128자가 아님 |

  - 🆕 12/01 2차 **로그인 CSRF 막기**:
    - 프론트는 시작할 때 32바이트 무작위 값(Base64URL 43자)을 만들어 sessionStorage(`avenue.socialLoginNonce`)에 둔다. 시작 주소에는 `?nonce=`로 붙인다.
    - 서버는 원문 대신 SHA-256만 state와 묶어 둔다.
    - AUTH-04에서 `nonce`가 없거나 다르면 400 `INVALID_SOCIAL_STATE`(state 문제와 같은 거절)이고 Google을 부르지 않는다. 그 state는 이미 쓰인 것으로 끝난다.
    - 콜백 화면은 값을 쓰고 나면(성공·실패 모두) sessionStorage에서 지운다.
    - DEV는 `nonce`를 보지 않는다(state를 보지 않는 것과 같은 기준). 로그·`toString`에는 `***`로 가린다.

  - AUTH-04 REAL 순서:
    1. state를 확인한다(실패하면 Google을 부르지 않고 400 `INVALID_SOCIAL_STATE`).
    2. 키를 확인한다(400 `SOCIAL_PROVIDER_NOT_CONFIGURED`).
    3. `code`가 비었으면 400 `INVALID_SOCIAL_CODE`다.
    4. Google 토큰 주소에서 code를 교환한다(같은 `redirect_uri`).
    5. 사용자 정보 `sub`·`email`·`email_verified`·`name`을 받는다. 실패·시간 초과(연결 3초·읽기 5초)·잘못된 응답은 502 `SOCIAL_PROVIDER_FAILED`다.
    6. 기존 처리로 넘긴다(연결 계정 로그인, 처음이면 `LINK_REQUIRED`, 관리자 403, 잠김은 종류별 423, 탈퇴 회원은 다시 연결).
  - `profile.email`은 `email_verified=true`일 때만 채우고, 아니면 `null`(가입 화면에 미리 채우지 않음)이다. `devMode`는 `false`다. `USER_SOCIAL_ACCOUNT.PROVIDER_USER_ID`에는 Google `sub`를 저장한다.
  - state는 한 번 쓰면(실패해도) 다시 쓸 수 없다. client secret·code·액세스 토큰은 로그·오류 문구·응답에 남기지 않는다.
  - 🆕 12/01 3차 **카카오·네이버**(같은 시작·state·nonce·교환 순서, 같은 콜백 주소 `avenue.auth.social.callback-url`):

    | | 카카오 | 네이버 |
    |---|---|---|
    | 인증 주소 | `https://kauth.kakao.com/oauth/authorize` (`response_type=code`, `client_id`(REST API 키), `redirect_uri`, `state`, scope 없음) | `https://nid.naver.com/oauth2.0/authorize` (`response_type=code`, `client_id`, `redirect_uri`, `state`) |
    | 토큰 | `POST https://kauth.kakao.com/oauth/token` (`client_secret` 포함) | `POST https://nid.naver.com/oauth2.0/token` (`state` 함께 전송, 오류도 200 + `error` → 502) |
    | 사용자 | `GET https://kapi.kakao.com/v2/user/me` | `GET https://openapi.naver.com/v1/nid/me` (`resultcode`가 `00`이 아니면 502) |
    | `PROVIDER_USER_ID` | 숫자 `id`를 문자열로 | `response.id` |
    | `profile` | `name: null`, `nickname`(닉네임 칸 초안), `email`은 유효·인증된 주소일 때만(비즈 앱이 아니면 `null`) | `name`·`email`, `nickname: null` |

    - 키: `avenue.auth.social.{kakao|naver}.client-id`·`client-secret`(환경변수 `AVENUE_SOCIAL_KAKAO_CLIENT_ID` 등). 없으면 그 제공자만 `social_provider_not_configured`.
    - 카카오 이메일이 없으면 가입 화면 이메일 칸이 비고 "카카오 계정에서는 이메일을 받지 못했어요…" 안내가 나오며, 기존 이메일 인증(AUTH-07·08)을 거친다.
- AUTH-11·12의 토큰 필드 이름은 `token`이다(AUTH-01은 `accessToken`). 화면은 둘 다 받는다.
- 관리자 [다시 보내기]는 별도 경로 없이 AUTH-01을 다시 부른다(1분에 1번, 넘으면 429).
- 🆕 11/18 **AUTH-06 가입 검사**(칸 오류는 모두 400 `INVALID_INPUT` + `fieldErrors`)
  - `name`: 완성형 한글 2~20자. 어기면 `name` 칸 `이름은 한글 2~20자로 입력해 주세요. (숫자·영문·기호 불가)`
  - `nickname`: 앞뒤 공백을 뺀 값이 한글(완성형)·영문·숫자 2~7자. 어기면 `nickname` 칸 `닉네임은 한글·영문·숫자 2~7자로 입력해 주세요.`, '탈퇴'로 시작하면 `쓸 수 없는 닉네임입니다.` AUTH-13도 같은 규칙·문구다. DDL(2~12자)보다 좁게 막는 것이라 새 가입에만 적용된다.
  - `phone`: 필수. 비면 `휴대폰 번호를 입력해 주세요.`, 형식이 틀리면 형식 오류 문구가 온다. `phoneVerificationToken`이 없거나 다른 번호·다른 목적·이메일용 토큰이거나 이미 쓴 토큰이면 `phone` 칸 `휴대폰 인증을 완료해 주세요.`
  - `birthYear`: 화면에서 고른 생일의 연도다. 생일(월·일)은 보내지도 저장하지도 않는다.
- 🆕 11/18 **AUTH-13 닉네임 중복 확인**: 닉네임을 주소에 남기지 않으려고 POST로 받는다. 형식이 틀리면 400 `INVALID_INPUT`(`nickname` 칸). 결과는 안내용이고, 가입 때 서버가 다시 막는다(409 `DUPLICATE_NICKNAME`).
- 🆕 11/27 **AUTH-16 아이디 중복 확인**(FP-258): AUTH-13과 같은 모양이고, 아이디를 주소에 남기지 않으려고 POST로 받는다.
  - 형식은 AUTH-06과 같다(영문 소문자로 시작하는 4~20자 영문 소문자·숫자). 비거나 틀리면 400 `INVALID_INPUT`(`loginId` 칸, 가입과 같은 문구)이고 DB는 보지 않는다.
  - 중복 기준은 가입 중복 검사와 같다(`countByLoginId`, 받은 값 그대로 비교). 탈퇴 회원 아이디는 표시값으로 덮여 있어 잡히지 않는다.
  - 결과는 안내용이고, 가입 때 서버가 다시 막는다(409 `DUPLICATE_LOGIN_ID`). 🆕 11/27 13차-1 같은 IP는 AUTH-13과 합쳐 1분 30회까지(넘으면 429 `TOO_MANY_REQUESTS`).
- 🆕 11/27 **FP-258 13차-1 인증 보안**(멘토링 반영, DB 변경 없음)
  - **같은 IP 반복 시도 제한**(서버 메모리 `ClientRateLimiter`, 서버를 다시 켜면 초기화, 서버가 여러 대면 대마다 따로 셈): AUTH-01·05 실패(401)는 10분 20회, AUTH-13·16은 1분 30회, AUTH-07·14는 1시간 20회. 넘으면 429 `TOO_MANY_REQUESTS`, 문구는 "로그인 시도가 너무 많습니다. / 확인 요청이 너무 많습니다. / 인증코드 요청이 너무 많습니다." + " N분 뒤에 다시 시도해 주세요."(N은 남은 분 올림). IP는 `getRemoteAddr()`로 읽으므로 프록시 뒤에서는 서버의 forward-headers 설정이 필요하다.
  - **인증코드 하루 상한**(AUTH-07·14): 같은 이메일·휴대폰으로 오늘 0시부터 10회 보냈으면 429 `CODE_SEND_DAILY_LIMIT`("오늘 이 이메일(번호)로 받을 수 있는 인증코드 10회를 모두 받았습니다. 내일 다시 시도해 주세요."). `VERIFICATION_CODE`의 발송 기록으로 세고, 목적(가입·찾기·재설정·이메일 변경)을 가리지 않는다. 관리자 로그인 번호는 세지 않는다.
  - 🆕 12/01 **이메일 재요청 대기**(AUTH-07, FP-295): 같은 이메일로 마지막 인증코드를 만든 지 60초(`avenue.auth.email.resend-wait-seconds`, 0이면 없음)가 안 됐으면 429 `CODE_SEND_COOLDOWN`. 목적(가입·찾기·재설정·이메일 변경)을 가리지 않고, 관리자 로그인 번호는 따로(기존 1분 규칙). 거절된 요청은 기록을 남기지 않아 하루 상한을 쓰지 않는다. 휴대폰 인증번호는 바꾸지 않았다.
  - 🆕 12/01 **SMTP 전체 하루 상한**(FP-295): `avenue.auth.email.mode=SMTP`일 때만, 오늘(한국 시간 0시부터) 이메일 채널 인증 기록(모든 대상·목적, 관리자 번호 포함)이 `avenue.auth.email.daily-global-limit`(기본 300) 이상이면 503 `EMAIL_DAILY_LIMIT`과 시스템 로그 WARN. 개수 확인과 저장 사이의 동시 요청으로 몇 통 넘을 수 있다. 잠금 알림 메일은 상한이면 보내지 않지만 인증 기록이 아니라 수에는 들어가지 않는다.
  - **AUTH-06 동의**: `agreeTerms`(서비스 이용약관)·`agreePrivacy`(개인정보 수집·이용)는 필수, `agreeMarketing`(점수 변동 알림·혜택 안내)은 선택이다. 필수가 빠지면 400 `INVALID_INPUT`(그 칸). `USER_CONSENT`에는 늘 3행을 남긴다(필수 2개는 Y, 선택은 체크하면 Y, 안 하면 `AGREED_YN='N'`·`AGREED_AT` 없음 — develop·시드와 같은 모양). 🆕 11/27 PR #173 필수 2개는 각각 검사한다(빠진 칸마다 오류). 예전 `agreeCreditInfo`는 읽지 않으므로 그것만 보내면 `agreeTerms`·`agreePrivacy` 두 칸 모두 400이다.
  - **새 비밀번호**(AUTH-06·10, AUTH-12, MEM-04): 영문·숫자를 섞은 8~64자이고 ASCII 출력 문자(영문·숫자·키보드 기호·공백)만 쓸 수 있다. 틀리면 지금처럼 400(`password` 또는 `newPassword` 칸). 🆕 11/27 PR #173 64자를 넘으면 AUTH-06·10, MEM-04는 "비밀번호는 64자 이하로 입력해 주세요."(그 밖의 위반은 지금 문구). 로그인·현재 비밀번호 확인·탈퇴는 검사하지 않는다.
  - **AUTH-01·05 실패 횟수**: 같은 계정의 로그인은 계정 행을 잠근(`SELECT … FOR UPDATE`) 뒤 다시 읽은 횟수로 판단해, 동시에 보내도 덜 오르지 않는다(5회째 5분 제한·10회 잠금 규칙은 그대로).
- 🆕 11/26 **FP-258 2차 이메일 규칙**(AUTH-06·07·08·09·10, MEM-03 공통): 앞뒤 공백을 빼고 소문자로 바꾼 뒤 판정·저장한다(`EMAIL_ENC`도 소문자).
  - 앞부분은 영문 소문자·숫자·`.`·`_`·`-`(64자)이고, 처음·끝은 영문·숫자, 점 연속은 안 된다.
  - 도메인은 점으로 나눈 덩어리마다 영문·숫자로 시작·끝(가운데 `-` 가능)하고, 마지막은 영문 2자 이상이다. 전체는 100자 이하.
  - 틀리면 지금처럼 400이다.
  - AUTH-01·08·10의 `loginId`는 앞뒤 공백을 빼고 소문자로 바꿔 조회한다.
- 🆕 11/18 **AUTH-14·15 휴대폰 인증번호**: 이메일 인증(AUTH-07·08)과 같은 모양이다.
  - `purpose`는 `SIGNUP`·`FIND_ID`를 받는다(🆕 11/27 정정, 다르면 400 `INVALID_INPUT`, `purpose` 칸). 번호 형식이 틀리면 400 `INVALID_INPUT`(`phone` 칸).
  - 6자리 번호, 유효 300초, 5회 틀리면 그 번호는 쓸 수 없다. 틀림·만료·5회 초과는 모두 400 `INVALID_VERIFICATION_CODE`(`인증번호가 올바르지 않거나 만료되었습니다.`).
  - 받은 `verificationToken`(10분)을 AUTH-06의 `phoneVerificationToken`에 넣는다. 번호는 HMAC과 코드 해시만 저장한다(`VERIFICATION_CODE.CHANNEL_CODE = 'PHONE'`).
  - 발송 구현은 설정 `avenue.auth.phone.mode`로 바뀐다. 기본 `LOG`는 서버 로그에 개발용 번호를 남기고(번호는 `010-****-5678`처럼 가림), `FIXED`는 `avenue.auth.phone.fixed-code`를 쓴다. 실제 문자 발송은 아직 없다.

## 2. 마이페이지 (MEM) — N-04

| ID | 메서드 · 경로 | 요청 | 응답 | 상태 |
|---|---|---|---|---|
| MEM-01 | `GET /api/members/me/profile` | — | `{ profile: { loginId, nickname, name, phone, email, joinedAt, jobType } }` (마스킹) | ✅ |
| MEM-02 | `POST /api/members/me/profile/unmask` | 없음 | `{ profile: { name, phone, email } }` | ✅ 🆕 12/03 FP-322 비밀번호 확인을 없앴다 — 요청 본문 없이 로그인한 본인(토큰의 USER_ID) 원래 이름·휴대폰·이메일만 준다(비로그인 401·관리자 403). 화면은 내정보 [표시]를 누를 때만 부르고, MEM-01은 가린 값만 싣는다 |
| MEM-03 | `PUT /api/members/me/email` | `{ email, emailVerificationToken }` | `{}` | ✅ 🆕 11/26 FP-258 2차 이메일은 앞뒤 공백을 빼고 소문자로 바꿔 판정·저장(규칙은 AUTH-06과 같음) |
| MEM-04 | `PUT /api/members/me/password` | `{ currentPassword, newPassword }` | `{}` | ✅ (ROLE_USER 전용) |
| MEM-05 | `PATCH /api/members/me/job-type` | `{ jobType }` | `{ user }` | ✅ N-05-1 직군 선택. 비어 있으면 저장 · 저장한 데이터 입력도 평가도 없으면 다른 직군으로 다시 고른다(데이터 입력 1단계 [이전]) · 입력을 저장했거나 평가가 있으면 409 `JOB_TYPE_LOCKED` "입력을 저장한 뒤에는 마이페이지 [직군 변경하기]에서 바꿔 주세요."(직군 변경 N-04-8은 MEM-09) · 같은 직군이면 400 `SAME_JOB_TYPE`, 틀린 값이면 400 `INVALID_INPUT`(둘 다 `fieldErrors` `jobType`) · 동시에 바뀌어 반영하지 못하면 409 `JOB_TYPE_ALREADY_SELECTED` · 다시 고르면 `SYSTEM_LOG` INFO(가린 아이디·직군 코드만) 🆕 12/03 FP-322 (11/28~12/03 FP-298: 저장한 회원도 변경, 그 전 FP-227: 저장한 회원은 409 `JOB_TYPE_LOCKED`) |
| MEM-06 | `GET /api/members/me/diagnoses` | — | [B팀 명세서](api_spec_b.md) 3-4 | ↗ B팀(범영) 구현 완료(FP-142), A팀 화면 연결됨 🆕 11/18 |
| MEM-07 | `DELETE /api/members/me` | `{ password }` | `{}` | ✅ |
| MEM-08 | `PATCH /api/members/me/nickname` | `{ nickname }` | `{}` | ✅ 🆕 11/23 FP-222 규칙은 AUTH-06과 같다(한글·영문·숫자 2~7자, '탈퇴'로 시작 불가, 틀리면 400 `INVALID_INPUT` `nickname` 칸). 지금 닉네임과 같으면 400 `SAME_NICKNAME`(`nickname` 칸), 다른 회원이 쓰면 409 `DUPLICATE_NICKNAME`(저장 직전 겹침도 같음). 화면은 AUTH-13으로 먼저 확인한다 |
| MEM-09 | `POST /api/members/me/job-change` | `{ requestId, jobType, input }` (input은 INP-02 본문) | RPT-01과 같음 | ✅ 🆕 12/03 FP-322 N-04-8 마이페이지 직군 변경은 새 직군으로 데이터를 모두 입력하고 [점수 산출하기]를 마쳐야 확정된다. 한 트랜잭션으로 직군 변경 → 입력 저장(INP-02 규칙) → 점수 산출(RPT-01)을 하고 SCORED일 때만 남긴다(NOT_SCORABLE·오류면 모두 되돌리고 응답은 그대로). 입력 기준월이 저장한 가장 최근 기준월보다 앞이면 400 `INVALID_INPUT`(`baseMonth`), 같은 직군 400 `SAME_JOB_TYPE`, 그사이 바뀜 409 `JOB_TYPE_ALREADY_SELECTED`, 입력 미완료 409 `INPUT_INCOMPLETE`. 이미 쓰인 requestId는 이 직군 변경 요청의 재전송일 때만 처음 결과(그 평가가 이 회원의 SCORED이고, 평가 직군 = 요청 직군 = 지금 직군이며, 바로 앞 평가가 없거나 직군이 다를 때. DB 변경 없이 평가 행으로 판별, 12/03 FP-322 검수), 일반 산출(RPT-01)·다른 회원·다른 직군의 번호면 409 `REQUEST_ID_CONFLICT` "이미 쓰인 요청 번호입니다.". 바꾸면 커밋 뒤 `SYSTEM_LOG` INFO(가린 아이디·직군 코드) |

- MEM-07: 비밀번호가 없는 간편 로그인 전용 계정은 비밀번호 대신 "토큰 발급 10분 이내"로 확인한다. 지나면 403 `RECENT_LOGIN_REQUIRED`(`password` 칸 오류).
- MEM-07 처리: 상태 `WITHDRAWN` + 개인정보 표시값 덮어쓰기, 소셜 연결·인증 기록·동의로 불러온 데이터 삭제, 직접 입력·평가는 보관. 시스템 로그 INFO 1건.

## 3. 데이터 입력·대안 데이터 (INP) — N-05

| ID | 메서드 · 경로 | 요청 | 응답 | 상태 |
|---|---|---|---|---|
| INP-01 | `GET /api/members/me/financial-input` | — | `{ input, status: { sections, altData }, altData, savedBaseMonths }` | ✅ |
| INP-02 | `PUT /api/members/me/financial-input` | `{ jobType, baseMonth, income, workPeriod, loans, creditProfile, assets, fixedExpense, otherExpenses }` | `{ savedAt, status, savedBaseMonths }` | ✅ |
| INP-03 | `POST /api/members/me/alt-data/{source}/import` | `{ baseMonth, consentId }` | `{ source, importedAt, rows, consentId, notice }` | ✅ |
| INP-04 | `GET /api/members/me/consents` | — | `{ items: [{ consentId, consentTypeCode, providerCode, itemCode, agreedAt, expiresAt, withdrawnAt }] }` | ✅ |
| INP-05 | `POST /api/members/me/consents` | `{ consentTypeCode, providerCode, itemCode }` | `{ consentId, agreedAt }` | ✅ |
| INP-06 | `DELETE /api/members/me/consents/{consentId}` | — | `{ consentId, withdrawnAt }` | ✅ |
| RPT-01 | `POST /api/members/me/score-calculation` | `{ requestId }` | [B팀 명세서](api_spec_b.md) 3-1 | ↗ B팀(범영) 구현 완료(FP-142), A팀 화면 연결됨 🆕 11/18 |

**INP-02 요청 세부**
- `income` = `{ incomeType, monthlySalary, items: [{ month, amount }] }` (급여소득자 1달, 그 외 12달)
- `workPeriod` = `{ periodMonths }`
- `loans` = `{ items: [{ loanTypeCode, balanceAmount, annualRatePercent, rateType, monthlyPaymentAmount, remainingMonths }], noItems }`
  - 필드 변경: `sectorCode` → `loanTypeCode` (`DIM_LOAN_TYPE` 6개)
  - `annualRatePercent` 0~20, `remainingMonths` 필수(0 허용)
  - `noItems: true` → `USER_ASSET_SNAPSHOT.NO_LOAN_YN = 'Y'`
- `creditProfile` 🟡 = `{ cardLimitAmount, cardMonthlySpendAmount, delinquencyCount12m, cashAdvanceMonths, newLoanCount3m, privateLenderLoanBalanceAmount, noCreditHistory }` → `USER_CREDIT_PROFILE`(`MANUAL`)
- `assets` = `{ depositAmount, investmentAmount, realEstateAmount, otherAmount }` 🆕 11/19 FP-227(DDL C13) → 4종을 `DEPOSIT_AMT`·`INVESTMENT_AMT`·`REAL_ESTATE_AMT`·`OTHER_ASSET_AMT`에 각각 그대로 저장(빈 칸 NULL, 0은 0)하고, 합계를 `TOTAL_ASSET_AMT`에 계속 저장(모두 비면 NULL). 요청 본문 모양은 그대로다
  - INP-01 응답의 `input.assets`: 저장된 4종을 그대로 돌려준다. C13 전에 저장한 행(4종이 모두 NULL)은 `otherAmount`에 총자산. `totalAmount`는 총자산
- `fixedExpense` = `{ monthlyAmount }`, `otherExpenses` = `{ items: [{ category, memo, monthlyAmount }] }` (`category`에 `INSTALLMENT`(할부) 추가)

**INP-03 세부**
- `source`: `easypay`, `telecom`, `national-pension`, `health-insurance`, `utility`
- 원천: 저장소 `docs/spec/sql/dummy_db/external_api/*.jsonl`(설정 `avenue.altdata.source-dir`). 파일에 없는 회원은 설정 `avenue.altdata.missing-member-mode`로 `EMPTY`(0건 + notice) 또는 `BORROW`(같은 직군 예시 + notice)
- 다시 불러오면 같은 동의의 이전 행을 교체한다. 기관 파일 기간을 그대로 저장한다(`baseMonth`는 형식 확인용)

**INP-05 세부**
- 동의 저장 값: `REQUIRED_YN 'N'`, `TERMS_VERSION 'DEV-0.2'`, 만료 365일
- 불러오기 성공 시 `EXTERNAL_CONSENT_ID = 'DUMMY-MEM{6자리}-{ITEM_CODE}'`

## 4. 관리자 (ADM) — N-27·N-28·N-35, 모두 ROLE_ADMIN + ACCESS 토큰

| ID | 메서드 · 경로 | 요청 | 응답 | 추가 조건 | 상태 |
|---|---|---|---|---|---|
| ADM-05 | `GET /api/admin/users?q&role&status&workerType&page&size` 🆕 11/26 | — | `{ items: [{ userId, loginId, maskedName, role, workerTypeCode, latestAltScore, status, reportedPostCount, createdAt, lastLoginAt, nickname, lockTypeCode }], page, size, totalCount }` 🆕 11/26 `nickname` 추가(탈퇴 회원은 '탈퇴'+회원 번호 표시값). 🆕 11/30 `lockTypeCode`(잠긴 계정의 잠금 종류 `AUTO_FAIL`=10회 실패·`ADMIN`=관리자, 그 밖 null, FP-297) | `size` 최대 100. 🆕 11/26 `workerType`은 직군 코드 3개 중 하나(선택), 틀리면 400 `INVALID_INPUT`(FP-273) | ✅ |
| ADM-06 | `PATCH /api/admin/users/{userId}/lock` | `{ locked, reason }` | 바뀐 행(ADM-05 `items` 한 줄) | 잠글 때 `reason` 필수. 본인 409, 탈퇴 409. 🆕 11/30 FP-297 관리자 계정을 잠그면 409 `CANNOT_LOCK_ADMIN`(해제는 됨). 잠그면 `lockTypeCode` `ADMIN`(비밀번호 재설정으로 풀리지 않음) | ✅ |
| ADM-07 | `POST /api/admin/admins` | `{ loginId, name, workEmail }` | `{ userId, loginId, temporaryPassword }` | `X-Step-Up-Token` 필요 | ✅ |
| ADM-07-1 🟡 | `POST /api/admin/admins/{userId}/temporary-password` | — | ADM-07과 같음 | `X-Step-Up-Token` 필요, 본인 불가 | ✅ (화면 버튼은 없음) |
| ADM-08 | `POST /api/admin/users/{userId}/credit-data` | `{ reason }` | 아래 「ADM-08 응답」 | `reason` 필수. `ACCESS_AUDIT_LOG`를 먼저 저장(`ACCESSED_RESOURCE = 'MEMBER_DETAIL'`) | ✅ |
| ADM-09 | `GET /api/admin/access-logs?page&size` | — | `{ items: [{ accessedAt, viewerLoginId, targetLabel, reason, resource }], … }` | 조회만 | ✅ |
| ADM-10 | `GET /api/admin/system-logs?type&page&size` | — | `{ items: [{ createdAt, type, source, message }], … }` | `type`: AUTH·INFO·WARN | ✅ |
| ADM-ME-1 🟡 | `POST /api/admin/me/step-up/send` | — | `{ expiresInSeconds, maskedEmail }` | 1분에 1번 | ✅ |
| ADM-ME-2 🟡 | `POST /api/admin/me/step-up/verify` | `{ code }` | `{ stepUpToken, expiresIn }` | 토큰 5분·1회용 | ✅ |
| ADM-ME-3 🟡 | `PUT /api/admin/me/password` | `{ currentPassword, newPassword }` | `{}` | `X-Step-Up-Token` 필요 | ✅ |

**ADM-08 응답**
```
{
  profile: { loginId, maskedName, maskedEmail, maskedPhone, workerTypeCode, status, joinedAt, lockTypeCode },   // 🆕 11/30 lockTypeCode(FP-297)
  latestAssessment: { requestId, tradScore, altScore, altGradeBandCode, assessedAt } | null,
  creditProfile: { baseDate, cardLimitAmount, cardMonthlySpendAmount, delinquencyCount12m,
                   cashAdvanceMonths, newLoanCount3m, privateLenderLoanBalanceAmount } | null,
  altDataSummary: { telecom, utility, easypay, nationalPension, healthInsurance }
}
```

- 이름·이메일·휴대폰은 가린 값만 보낸다. 복호화가 안 되면 "(복호화 불가)", 탈퇴 회원은 "(탈퇴 회원)".
- 시스템 로그(`SYSTEM_LOG`) 기록 지점: 로그인 성공·실패·자동 잠금, 관리자 2단계 인증·재확인, 잠금·해제, 관리자 추가, 첫 비밀번호 설정, 비밀번호 변경, 회원 탈퇴. 메시지에 아이디는 `qa***`처럼 가린 값만.
- `PASSWORD_CHANGE_REQUIRED_YN = 'Y'`인 관리자는 ACCESS 토큰을 받지 못하고, 혹시 가진 경우 `/api/admin/**`에서 403 `PASSWORD_CHANGE_REQUIRED`.
- 다른 팀 관리자 API: 모형 성능 ADM-01·02, 신고함 ADM-11~14는 C팀(동주) — [api_spec_c.md](api_spec_c.md)·정의서 2-10.

## 5. 오류 code 목록 (A팀 범위)

| HTTP | code | 언제 |
|---|---|---|
| 400 | `INVALID_INPUT` | 입력 형식 오류(`fieldErrors` 포함) |
| 400 | `INVALID_PASSWORD` | 비밀번호 확인 실패(MEM-07 등, 🆕 12/03 FP-322 MEM-02는 비밀번호 확인 없음) |
| 400 | `INVALID_VERIFICATION_CODE`, `VERIFICATION_CODE_EXPIRED`, `VERIFICATION_ATTEMPTS_EXCEEDED` | 인증번호 틀림·만료·5회 초과 (🆕 11/18 휴대폰 인증 포함 — 휴대폰·이메일은 세 경우 모두 `INVALID_VERIFICATION_CODE`) |
| 400 | `EMAIL_VERIFICATION_REQUIRED`, `SAME_EMAIL`, `SAME_PASSWORD`, `SAME_NICKNAME` 🆕 11/23 | 이메일 인증 누락, 같은 값으로 변경(`SAME_NICKNAME`은 MEM-08). 🆕 11/30 `SAME_PASSWORD`는 MEM-04와 AUTH-10 재설정이 같은 문구로 쓴다(FP-297) |
| 400 | `SAME_JOB_TYPE` 🆕 11/28 | 지금 직군과 같은 직군으로 변경(MEM-05·MEM-09) — "지금 직군과 같습니다. 다른 직군을 골라 주세요." |
| 400 | `ADMIN_CHALLENGE_INVALID`, `PASSWORD_SETUP_INVALID` | 관리자 1회용 토큰 만료·재사용 |
| 400 | `ACCESS_REASON_REQUIRED` | ADM-08 사유 없음 |
| 400 | `INVALID_SOCIAL_CODE`, `SOCIAL_LINK_EXPIRED` | 간편 로그인 코드·연결 키 문제 |
| 400 | `INVALID_SOCIAL_STATE`, `SOCIAL_PROVIDER_NOT_CONFIGURED` 🆕 12/01 | AUTH-04 REAL: state 없음·틀림·재사용·만료 — "간편 로그인을 처음부터 다시 시도해 주세요." / 시작 뒤 그 제공자 키가 빠짐 (FP-291) |
| 401 | `UNAUTHORIZED`, `LOGIN_FAILED` | 토큰 없음·만료·탈퇴 / 로그인 실패 |
| 401 | `ACCOUNT_LOCKED` | 잠긴 계정의 기존 토큰 |
| 401 | `STEP_UP_REQUIRED` | 재확인 토큰 없음·만료 |
| 403 | `FORBIDDEN` | 역할 권한 없음 |
| 403 | `PASSWORD_CHANGE_REQUIRED` | 관리자 비밀번호 변경 필요 |
| 403 | `RECENT_LOGIN_REQUIRED` | 간편 로그인 전용 계정 탈퇴 10분 초과 |
| 403 | `SOCIAL_ADMIN_NOT_ALLOWED` | 관리자 계정 간편 로그인 연결 |
| 404 | `NOT_FOUND`, `ACCOUNT_NOT_FOUND` | 대상 없음 |
| 404 | `PRODUCT_NOT_FOUND` | 없는 대출 상품 코드 (LOAN-02·04·05) 🆕 11/19 |
| 409 | `DUPLICATE_LOGIN_ID`, `DUPLICATE_EMAIL`, `DUPLICATE_NICKNAME`, `NICKNAME_UNAVAILABLE` | 중복 |
| 409 | `JOB_TYPE_REQUIRED`, `JOB_TYPE_ALREADY_SELECTED` | 직군 선택 전 저장 / 직군을 바꾸는 사이 다른 요청이 먼저 바꿈(MEM-05·MEM-09) |
| 409 | `JOB_TYPE_LOCKED` | 입력을 저장했거나 평가가 있는 회원의 MEM-05 직군 변경 — "입력을 저장한 뒤에는 마이페이지 [직군 변경하기]에서 바꿔 주세요." 직군 변경은 MEM-09로만 한다(12/03 FP-322 다시 사용. 11/28~12/03 FP-298에는 쓰지 않았다) 🆕 12/03 |
| 409 | `CONSENT_REQUIRED` | 동의 없이 불러오기 |
| 409 | `CREDIT_PROFILE_IMPORTED` | 같은 기준일에 불러온 신용 정보가 있어 직접 입력 저장 불가 |
| 409 | `SOCIAL_ALREADY_LINKED` | 이미 연결된 간편 로그인 — AUTH-05 연결, 🆕 12/01 AUTH-06 소셜 가입 중 같은 소셜 계정이 먼저 연결됨(동시 요청, 가입 전체 되돌림) (FP-291 리뷰) |
| 409 | `CANNOT_CHANGE_SELF`, `ACCOUNT_WITHDRAWN`, `ADMIN_EMAIL_UNAVAILABLE` | 본인 잠금, 탈퇴 계정 잠금, 관리자 업무 이메일 복호화 불가 |
| 409 | `CANNOT_LOCK_ADMIN` 🆕 11/30 | 관리자 계정 잠금 시도(ADM-06, FP-297) — "관리자 계정은 잠글 수 없습니다." |
| 423 | `ACCOUNT_LOCKED` | 잠긴 계정 로그인 시도(누적 10회 실패 자동 잠금 포함) 🆕 11/26 — "잠긴 계정입니다. 비밀번호 찾기에서 이메일 인증 후 비밀번호를 재설정하면 풀립니다." 🆕 11/30 비밀번호와 상관없이 423 |
| 423 | `ACCOUNT_LOCKED_BY_ADMIN` 🆕 11/30 | 관리자가 잠근 회원의 로그인·간편 로그인(AUTH-01·04·05)·비밀번호 찾기(AUTH-08 재설정 목적·AUTH-10, FP-297) — "관리자가 잠근 계정입니다. 관리자에게 문의해 주세요." |
| 423 | `ADMIN_ACCOUNT_LOCKED` 🆕 11/27 | 잠긴 관리자 계정이 맞는 비밀번호로 로그인(AUTH-01·05), 🆕 PR #173 10회째 실패로 잠기는 관리자(AUTH-01·05)·2단계 인증 중 잠긴 관리자(AUTH-11) — "잠긴 관리자 계정입니다. 다른 관리자에게 잠금 해제를 요청해 주세요." |
| 429 | `CODE_RESEND_TOO_SOON` | 인증번호 1분 안에 재요청 |
| 429 | `LOGIN_TEMPORARILY_BLOCKED` 🆕 11/26 | 로그인 5회 실패 뒤 5분 제한(AUTH-01·05) — "로그인 시도가 너무 많습니다. N분 뒤에 다시 시도해 주세요." 🆕 11/30 관리자 계정은 10회째와 그 뒤 실패마다 30분(FP-297) |
| 429 | `TOO_MANY_REQUESTS` 🆕 11/27 | 같은 IP 반복 시도 제한(AUTH-01·05 실패, AUTH-13·16, AUTH-07·14) — "… 요청이 너무 많습니다. N분 뒤에 다시 시도해 주세요." |
| 429 | `CODE_SEND_DAILY_LIMIT` 🆕 11/27 | 같은 이메일·휴대폰 인증코드 하루 10회 초과(AUTH-07·14) |
| 429 | `CODE_SEND_COOLDOWN` 🆕 12/01 | 같은 이메일로 재요청 대기 시간(기본 60초) 안에 인증코드를 다시 요청(AUTH-07, 목적 무관, 관리자 번호 제외) — "인증코드는 1분에 한 번 받을 수 있습니다. N초 뒤 다시 시도해 주세요." 화면은 문구 끝 N초 동안 [인증코드 받기]를 막는다. 하루 발송 횟수는 쓰지 않는다 (FP-295) |
| 503 | `ALT_DATA_SOURCE_UNAVAILABLE` | 기관 응답 파일 폴더 없음 |
| 502 | `SOCIAL_PROVIDER_FAILED` 🆕 12/01 | AUTH-04 REAL: 제공자(Google·카카오·네이버) 토큰·사용자 정보 요청 실패(제공자 오류·시간 초과·잘못된 응답, 네이버의 200 + `error` 응답 포함) — "간편 로그인에 실패했습니다. 다시 시도해 주세요." (FP-291). 501 `SOCIAL_MODE_NOT_SUPPORTED`는 더 쓰지 않는다 |
| 503 | `EMAIL_SEND_FAILED` 🆕 12/01 | 인증 메일을 보내지 못함(SMTP 모드의 메일 서버 오류·시간 초과) — AUTH-07 인증코드, AUTH-01 관리자 2단계 인증번호(다시 보내기 포함), ADM 재확인 번호 발송. "인증 메일을 보내지 못했습니다. 잠시 후 다시 시도해 주세요." 그 요청의 인증 기록·하루 발송 횟수는 되돌려 남지 않는다. 문구·로그에 받는 주소 없음 (FP-295) |
| 503 | `EMAIL_DAILY_LIMIT` 🆕 12/01 | SMTP 모드에서 서비스 전체 오늘(한국 시간 0시부터) 인증 메일이 상한(기본 300통) 이상 — AUTH-07 인증코드, AUTH-01 관리자 2단계 인증번호, ADM 재확인 번호 발송. "오늘 인증 메일 발송량이 많아 잠시 보낼 수 없습니다. 내일 다시 시도해 주세요." 시스템 로그 WARN 한 줄(주소 없음). 동시 요청으로 몇 통 넘을 수 있다. LOG·FIXED 모드는 보지 않는다 (FP-295) |

## 6. 2차로 넘긴 것

- 관리자 2단계 인증의 이메일 외 수단(TOTP 등), 1회용 토큰 저장소(DB·Redis), `VERIFICATION_CODE.PURPOSE_CODE`에 `ADMIN_STEP_UP` 추가(DDL 제안)
- 금융(대출) 불러오기, 간편 로그인 재인증 화면 (자산 4칸 개별 저장은 11/19 FP-227 DDL C13로 반영)
- N-19 지난달 대비 알림(D-25로 1차 제외), N-01-5 시연 계정 [채우기](UI 초안용이라 제외)

## 7. 대출 상품 (LOAN) — N-37 🆕 11/19

> 담당: 경환(FP-90, PR #101). 코드: `backend/.../loan/`, `resources/mapper/loan/LoanMapper.xml`. 계약 테스트: `LoanApiContractTest`. 정의서 2-7의 LOAN-01~05와 같은 ID다.

| ID | 메서드 · 경로 | 요청 | 응답 | 인증 | 상태 |
|---|---|---|---|---|---|
| LOAN-01 | `GET /api/loan-products` | — | `{ items: [상품] }` | 로그인 | ✅ (FP-90, PR #101) |
| LOAN-02 | `GET /api/loan-products/{productCode}` | 경로 `productCode` | 상품 1개 | 로그인 | ✅ (FP-90, PR #101) |
| LOAN-03 | `GET /api/members/me/favorite-loan-products` | — | `{ items: [productCode] }` | USER | ✅ (FP-90, PR #101) |
| LOAN-04 | `PUT /api/members/me/favorite-loan-products/{productCode}` | 경로 `productCode` | `{}` | USER | ✅ (FP-90, PR #101) |
| LOAN-05 | `DELETE /api/members/me/favorite-loan-products/{productCode}` | 경로 `productCode` | `{}` | USER | ✅ (FP-90, PR #101) |

### 7-1. LOAN-01 대출 상품 목록 · N-37-1

- `GET /api/loan-products`, 요청 값 없음. 인증: 로그인(`/api/**` 규칙). 응답은 `items` 배열이고 한 칸의 모양은 아래 "상품 필드"와 같다. 상품이 없으면 `items: []`.
- 시드 17종 전부를 `PRODUCT_ID` 순으로 준다. 필터(전체·지금 점수로 가능·내 직군·즐겨찾기)와 정렬은 화면이 한다.

**상품 필드** (LOAN-01 `items[]`, LOAN-02 응답 공통)

| 필드 | 형식 | 설명 | N-ID |
|---|---|---|---|
| `productId` | number | 상품 번호(`LOAN_PRODUCT.PRODUCT_ID`) | N-37-1 |
| `productCode` | string | 상품 코드(예: `LP001`). 상세·즐겨찾기 경로에 쓴다 | N-37-1 |
| `name` | string | 상품명 | N-37-1 |
| `providerName` | string | 사업자명(가상 기관) | N-37-1 |
| `summary` | string | 한 줄 설명 | N-37-1 |
| `description` | string | 상품 설명(줄바꿈 `\n` 포함) | N-37-2 |
| `eligibility` | string | 대상 설명(`ELIGIBILITY_TEXT`) | N-37-1 |
| `rateMinPct`, `rateMaxPct` | number | 연 금리 범위(%) | N-37-1 |
| `limitAmount` | number | 최대 한도(원) | N-37-1 |
| `minScore` | number \| null | 신청 가능 최소 대안 점수. `null`이면 점수 조건 없음 | N-37-1 |
| `workerTypeCodes` | string[] | 대상 직군 코드(`EMPLOYEE`·`FREELANCER`·`SELF_EMPLOYED` 중, 코드순). 직군 행이 없는 상품은 3개 모두 | N-37-1 |
| `termText` | string \| null | 대출 기간 문구 | N-37-2 |
| `repaymentMethod` | string \| null | 상환 방식 | N-37-2 |
| `requiredDocuments` | string[] | 필요 서류. DB의 '·' 구분 문자열을 나눈 배열, 없으면 `[]` | N-37-2 |
| `features` | string[] | 신청 조건과 특징(표시 순서), 없으면 `[]` | N-37-2 |
| `cautionText` | string \| null | 유의 사항 | N-37-2 |
| `dummyYn` | boolean | 더미 상품 표시. DB `DUMMY_YN`이 `N`이 아니면 `true` | N-37 |

**응답 예시** (합성 시드 값)

```json
{
  "items": [
    {
      "productId": 1,
      "productCode": "LP001",
      "name": "든든 일반 신용대출",
      "providerName": "가상은행 A",
      "summary": "직군에 관계없이 쓸 수 있는 시연용 신용대출입니다.",
      "description": "급여소득자·자영업자·프리랜서가 함께 비교해 볼 수 있는 일반 신용대출 예시입니다.\n직군을 가리지 않는 기본형이라 처음 대출 조건을 가늠해 볼 때 기준으로 삼기 좋습니다.",
      "eligibility": "모든 직군 대상(시연용)",
      "rateMinPct": 4.51,
      "rateMaxPct": 9.76,
      "limitAmount": 95000000,
      "minScore": 780,
      "workerTypeCodes": ["EMPLOYEE", "FREELANCER", "SELF_EMPLOYED"],
      "termText": "12~60개월(시연)",
      "repaymentMethod": "원리금균등",
      "requiredDocuments": ["신분증 사본", "소득 증빙"],
      "features": ["직군 구분 없이 신청 가능", "시연용 가상 상품"],
      "cautionText": "더미 상품 · 실제 상품 아님",
      "dummyYn": true
    }
  ]
}
```

| HTTP | code | 언제 |
|---|---|---|
| 401 | `UNAUTHORIZED` | 토큰 없음·만료 |

### 7-2. LOAN-02 대출 상품 상세 · N-37-2

- `GET /api/loan-products/{productCode}`. 인증: 로그인. 응답은 위 "상품 필드" 객체 하나(`items`로 감싸지 않는다).
- 응답 예시: 7-1의 `items[0]` 객체.

| HTTP | code | 언제 |
|---|---|---|
| 401 | `UNAUTHORIZED` | 토큰 없음·만료 |
| 404 | `PRODUCT_NOT_FOUND` | 없는 상품 코드 |

### 7-3. LOAN-03 내 즐겨찾기 목록 · N-37-3, N-04-5

- `GET /api/members/me/favorite-loan-products`. 인증: USER(`/api/members/me/**`). 대상은 토큰의 회원이다.

| 필드 | 형식 | 설명 | N-ID |
|---|---|---|---|
| `items` | string[] | 즐겨찾기한 상품 코드, 최근에 담은 순. 없으면 `[]` | N-04-5 |

```json
{ "items": ["LP003", "LP001"] }
```

| HTTP | code | 언제 |
|---|---|---|
| 401 | `UNAUTHORIZED` | 토큰 없음·만료 |
| 403 | `FORBIDDEN` | USER가 아닌 역할(관리자 토큰) |

### 7-4. LOAN-04·05 즐겨찾기 추가·해제 · N-37-3

- `PUT /api/members/me/favorite-loan-products/{productCode}`(추가), `DELETE …/{productCode}`(해제). 요청 본문 없음. 인증: USER. 응답은 둘 다 200 `{}`.
- 멱등이다. 이미 담았는데 PUT을 해도, 담지 않았는데 DELETE를 해도 200이다. 동시에 두 번 눌러 같은 줄이 겹쳐도 성공으로 본다.

| HTTP | code | 언제 |
|---|---|---|
| 401 | `UNAUTHORIZED` | 토큰 없음·만료 |
| 403 | `FORBIDDEN` | USER가 아닌 역할(관리자 토큰) |
| 404 | `PRODUCT_NOT_FOUND` | 없는 상품 코드 |

### 7-5. 참고

- 상품은 모두 더미 데이터이며 금리·한도는 "같은 점수대의 참고 정보"다(`dummyYn`). 점수 조건 충족은 실제 대출 가능 여부가 아니다.
- LOAN-01·02는 내 점수·즐겨찾기 여부를 넣지 않는다. 정의서 1장 "본인 자료는 `/api/members/me/**`" 원칙에 따라 화면이 신용 리포트(점수)와 LOAN-03(즐겨찾기)을 따로 불러 합친다. 점수 조건은 화면이 `minScore`와 비교한다(`null`이면 조건 없음).
- LOAN-01·02는 `/api/**` "로그인 필요" 규칙만 받는다. 관리자 토큰으로도 조회되며 문제가 없다고 보고 막지 않았다. LOAN-03~05는 `/api/members/me/**`라 USER만 된다.
- SIM-03(`/api/simulation/loans/recommend`)은 만들지 않았다. 시뮬레이터의 상품 추천은 SIM-04(점수대 금리·한도, C조 담당 — API 정의서 2-6)와 LOAN-01을 화면에서 합쳐 대신한다.
- 새 오류 code는 `PRODUCT_NOT_FOUND` 하나다(5장).
