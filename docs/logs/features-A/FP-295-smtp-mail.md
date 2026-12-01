# FP-295 인증코드 메일 Gmail SMTP 발송 보강 + 10회 실패 잠금 알림 메일

- **날짜:** 2026-12-01
- **작성자:** 우찬 / Claude Code
- **브랜치:** `feature-A/FP-295-smtp-mail` (develop b8f84345에서 만듦)
- **관련 N-ID:** N-02-3 (인증코드 메일), N-01-3 (10회 실패 잠금 알림 — FP-290에서 옮겨 옴), N-03-1·N-03-2·N-04-3·관리자 2단계 인증(같은 발송 기능)
- **관련 결정:** 없음

## 무엇을, 왜 바꿨나
- 지금 SMTP 모드로는 Gmail에 보낼 수 없었다.
  - 보내는 주소가 필수였다.
  - 메일은 평문에 제목 하나였다.
  - 메일 서버 오류는 500이었다.
- 이번에는 환경변수 4개(`SPRING_MAIL_HOST·PORT·USERNAME·PASSWORD`)와 견본의 `spring.mail.properties.mail.smtp.*` 여섯 줄만으로 Gmail 발송이 되게 했다.
- 메일 서버 오류는 503 `EMAIL_SEND_FAILED`로 바꾸고, 그 요청의 기록이 남지 않게 했다.
- 비밀번호 10회 실패로 잠기는 순간 본인에게 알림 메일을 보내는 기능을 같은 발송 기능에 넣었다.
- 기본 `LOG` 모드와 `FIXED` 모드(시연: 서버 기록·고정 코드)는 그대로다.

## 바뀐 파일
| 파일 | 변경 내용 (1줄) |
|------|-----------------|
| `backend/.../user/service/email/EmailCodeSender.java` | 유효 시간을 받는 `send(…, validSeconds)`·`sendAccountLocked` 기본 메서드 추가(기존 3인자 `send` 그대로) |
| `backend/.../user/service/email/SmtpEmailCodeSender.java` | UTF-8 HTML+텍스트 메일, 목적별 제목, from 비면 보내는 계정, 실패 503, 잠금 알림 메일. 🆕 보낸 사람 "Avenue <주소>"(UTF-8), 주소 형식이 틀리면 시작 때 멈춤 |
| `backend/.../global/config/AvenueProperties.java` | 🆕 `avenue.auth.email.from-name`(보낸 사람 표시 이름) 필드 하나 추가 |
| `backend/.../user/service/email/LogEmailCodeSender.java`·`FixedEmailCodeSender.java` | 잠금 알림은 가린 주소로 서버 로그 한 줄 |
| `backend/.../user/service/AuthErrors.java` | `EMAIL_SEND_FAILED`(503)와 문구 |
| `backend/.../user/service/EmailVerificationService.java` | 4인자 발송(유효 시간), 실패 시 롤백 주석 |
| `backend/.../admin/service/AdminAuthService.java` | 관리자 인증번호도 4인자 발송 |
| `backend/.../user/service/AccountLockNotifier.java` (새) | 10회 실패 잠금 알림(일반 회원만, 커밋 뒤, 실패하면 WARN만) |
| `backend/.../user/service/AuthService.java` | AUTO_LOCKED 분기에서 알림. 알림을 받는 생성자 추가(기존 생성자 유지) |
| `backend/src/main/resources/application.properties.example` | SMTP 로그인·STARTTLS·시간 제한 6줄, from 생략 안내. 🆕 `avenue.auth.email.from-name=`과 안내 |
| 시험 `SmtpEmailCodeSenderTest`·`AccountLockNotifierTest` (새), `AuthServiceTest`·`EmailVerificationServiceTest`·`AdminAuthServiceTest` | 아래 「확인」 |
| `frontend/src/features/auth/authConstants.js`·`pages/LoginPage.jsx`·`mocks/authMockHandlers.js` | 발송 실패 code·문구, 관리자 로그인 발송 실패 안내, mock 실패 흉내(`mailfail…`) |
| `docs/spec/api/api_definition.md`, `backend/README.md` | 503 `EMAIL_SEND_FAILED`, 잠금 알림, Gmail 설정 순서. 🆕 README에 표시 이름 설정 안내 |
| `docs/spec/api/api_spec_a.md` | 최근 변경 한 줄, AUTH-01·07 행 표시, 5장 오류 목록에 503 `EMAIL_SEND_FAILED` (정의서와 같은 표기) |

🆕 12/01 보안 보강(재요청 대기 60초·SMTP 하루 전체 상한 300통)에서 더 바꾼 파일:

| 파일 | 변경 내용 (1줄) |
|------|-----------------|
| `backend/.../global/config/AvenueProperties.java` | `resend-wait-seconds`(기본 60, 0이면 없음)·`daily-global-limit`(기본 300) 추가, 틀린 값이면 시작 때 멈춤 |
| `backend/.../user/mapper/VerificationCodeMapper.java`·`resources/mapper/user/VerificationCodeMapper.xml` | 조회 2개 추가: `selectLatestSentAt`(관리자 번호 제외 마지막 발송 시각), `countChannelSince`(오늘 그 채널 전체 수) |
| `backend/.../user/service/AuthErrors.java` | 429 `CODE_SEND_COOLDOWN`(문구 끝 "N초 뒤"), 503 `EMAIL_DAILY_LIMIT` |
| `backend/.../user/service/EmailVerificationService.java` | 재요청 대기·전체 상한 검사(저장 전), 상한 WARN(트랜잭션 뒤), 공용 판정 `dailyGlobalLimitReached` |
| `backend/.../admin/service/AdminAuthService.java` | 관리자 인증번호·재확인 번호도 전체 상한(503·WARN). 1분 재전송 규칙은 그대로 |
| `backend/.../user/service/AccountLockNotifier.java` | 상한이면 잠금 알림을 보내지 않고 WARN. 상한을 보는 생성자 추가(기존 3인자 생성자 유지) |
| `backend/src/main/resources/application.properties.example`·`backend/README.md` | 새 설정 두 줄(선택, 기본값 있음)과 설명. 표시 이름 "주소만" 값의 `\u0020`이 지난 커밋에서 공백으로 바뀌어 있던 것을 되돌림 |
| 시험 `EmailVerificationServiceTest`·`AdminAuthServiceTest`·`AccountLockNotifierTest`·`AvenuePropertiesTest`, 새 `VerificationCodeSendSqlTest`, `CodeSendDailyLimitConcurrencyIT`(대기 0으로 한 줄) | 아래 「확인」 |
| `frontend/src/features/auth/useResendCooldown.js`(새)·`components/EmailVerification.jsx`·`components/SplitEmailField.jsx` | [인증코드 받기]를 보낸 뒤·429 뒤 남은 초 동안 막고 "(N초)" 표시 |
| `frontend/src/features/auth/authConstants.js`·`mocks/authMockHandlers.js` | 새 code·문구·대기 60초 상수, mock도 같은 이메일 60초 대기(429) |
| `docs/spec/api/api_definition.md`·`api_spec_a.md` | 429 `CODE_SEND_COOLDOWN`·503 `EMAIL_DAILY_LIMIT` 행, AUTH-01·07 표시, 공통 규칙 설명(두 문서 같은 표기) |

## DB·API 변경
- DB: 없음
- API:
  - 새 오류 503 `EMAIL_SEND_FAILED` — AUTH-07, AUTH-01 관리자 인증번호(다시 보내기 포함), 관리자 재확인 번호
  - AUTH-01·05가 10회째 잠기면 알림 메일을 보낸다(응답은 그대로 423)
  - 🆕 12/01 보안 보강:
    - 새 오류 429 `CODE_SEND_COOLDOWN` — AUTH-07, 같은 이메일 60초 안 재요청(목적 무관). 문구 끝 "N초 뒤"가 남은 초다.
    - 새 오류 503 `EMAIL_DAILY_LIMIT` — SMTP 모드에서 오늘 전체 인증 메일이 상한 이상. AUTH-07, AUTH-01 관리자 인증번호, 관리자 재확인 번호에서 난다.
    - 응답 필드는 바꾸지 않았다. 공통 오류 응답 `{ code, message, fieldErrors }` 그대로다.
    - 조회 쿼리 2개를 추가했다. DB 구조는 바꾸지 않았다.
- 공통 설정: `application.properties.example`에 메일 줄을 추가했다. `LOG`·`FIXED`에서는 메일 서버 설정이 없어 쓰이지 않는다.
- 영향을 받는 사람: SMTP를 켜는 PC만 각자 `application.properties`에 줄을 더한다(보고·README).

## 확인
- 확인함 — 바꾼 클래스와 생성자 영향 클래스, 10개 클래스 170건 모두 통과했다.

  | 시험 | 건수 |
  |---|---|
  | `SmtpEmailCodeSenderTest` (새) | 5 (🆕 표시 이름 추가 뒤 6) |
  | `AccountLockNotifierTest` (새) | 4 |
  | `AuthServiceTest` | 63 |
  | `EmailVerificationServiceTest` | 22 |
  | `AdminAuthServiceTest` | 13 |
  | `LoginAttemptServiceTest` | 9 |
  | `SocialAndMyPageServiceTest` | 18 |
  | `UserApiContractTest` | 16 |
  | `AvenuePropertiesTest` | 6 |
  | `SecurityConfigTest` (전체 컨텍스트로 새 빈 연결 확인) | 14 |

  - **SMTP 메일:** mock `JavaMailSender`와 실제 `MimeMessage`로 본다.
    - 목적별 제목 6개(UTF-8 인코딩)
    - text/plain·text/html 모두 UTF-8
    - 코드·"5분"(600초면 "10분")·무시 안내
    - 받는 주소·이름·아이디 없음
  - **보내는 주소·시작:** from이 비면 보내는 계정을 쓴다. 계정도 없거나 메일 서버가 없으면 시작이 멈춘다. Spring 메일 자동 설정 + `mode=SMTP`로 실제처럼 뜨는지 `ApplicationContextRunner`로 봤다(LOG면 SMTP 발송기는 뜨지 않음).
  - **발송 실패:** 503 `EMAIL_SEND_FAILED`, 문구·앱 로그에 주소·서버 문구·코드가 없다. 실제 `TransactionTemplate` + mock 트랜잭션 관리자로 `insertCode` 뒤 rollback, commit 없음, 발송 로그 없음을 확인했다.
  - **잠금 알림:**
    - 10회째 423이고 알림 1회, 그 뒤 시도(LOCKED)는 없음
    - 관리자 10회(429)·잠기기 전 실패에는 없음
    - 발송이 실패해도 423·잠금 그대로, WARN 한 줄(주소 없음)
    - 관리자 잠금 회원·이메일 없는 계정에는 안 보냄
    - 트랜잭션 안이면 커밋 뒤에 보내고, 되돌리면 안 보냄
  - `npm run lint` 오류 0, `npm run build` 성공.
  - 헤드리스 mock(비밀번호 찾기 화면): `mailfail@gmail.com`이면 "인증 메일을 보내지 못했습니다. 잠시 후 다시 시도해 주세요.", 보통 주소면 "인증코드를 보냈습니다. 5분 안에 입력해 주세요."
- 🆕 12/01 실제 Gmail 발송 확인(우찬, 로컬 STS):
  - **시험 방법:**
    - STS 실행 설정에 환경변수 4개(`SPRING_MAIL_HOST·PORT·USERNAME·PASSWORD`)를 넣었다.
    - 각자 `application.properties`에 메일 모드·연결 설정 줄을 넣었다.
    - 정보를 바꾸지 않는 아이디 찾기(이메일) 흐름으로 시험했다.
  - **발송·인증:** Gmail SMTP(587, STARTTLS)로 보낸 아이디 찾기 인증코드가 실제 메일함에 도착했다. 받은 코드로 인증까지 통과했다.
  - **받은 메일:**
    - 받은편지함에 도착했다(스팸 아님).
    - 제목 "[Avenue] 아이디 찾기 인증코드"와 HTML 본문의 한글이 정상으로 보였다.
    - 인증코드, "5분", 무시 안내, 발신 전용 문구가 보였다.
    - 이름과 아이디는 없었다.
  - **잠금 알림 메일:** 실제로 보내지 않았다. 시험 계정을 잠그지 않으려고 위 단위 테스트로만 확인했다.
- 🆕 12/01 보낸 사람 표시 이름(`avenue.auth.email.from-name`) 추가 뒤:
  - `SmtpEmailCodeSenderTest` 6건 통과(새 시험 1건과 첫 시험의 From 확인 한 줄). 새 시험이 본 것:
    - 설정 안 함·빈 값이면 From은 `Avenue <보내는 계정>`
    - 공백만이면 이름 없이 주소만
    - 한글 이름은 UTF-8로 인코딩(`=?UTF-8?…`)
    - from에 "이름 <주소>"가 있으면 from-name보다 그 이름과 주소를 쓴다
    - 주소 형식이 틀리면 시작 때 멈추고, 문구에 값이 없다
  - 함께 돌린 시험:
    - `AvenuePropertiesTest` 6건, `AccountLockNotifierTest` 4건, `AuthServiceTest` 63건
    - `EmailVerificationServiceTest` 22건, `AdminAuthServiceTest` 13건
    - `LoginAttemptServiceTest` 9건, `SocialAndMyPageServiceTest` 18건
    - 모두 통과
  - 전체 컨텍스트 시험(`SecurityConfigTest` 14건·`UserApiContractTest` 16건)은 내 PC의 `application.properties`를 읽는다.
    - SMTP 모드로 둔 PC에서 Maven 창에 `SPRING_MAIL_HOST`가 없으면, 기존 시작 검사("spring.mail.host 필요")로 멈춘다.
    - `"-Davenue.auth.email.mode=LOG"`로 기본 모드를 주고 돌리면 모두 통과했다(LOG 기본 동작 그대로).
  - properties 파일은 `=` 뒤 공백을 버린다(Spring Boot 3.2.5 로더로 직접 읽어 확인). 그래서 "주소만"은 `from-name=\u0020`으로 쓴다.
- 🆕 12/01 표시 이름 실제 확인: 서버 재시작 뒤 아이디 찾기(이메일) 인증코드를 다시 보내 받은편지함에서 보낸 사람이 "Avenue <보내는 계정>"으로 보이는 것을 확인했다. 받은 코드로 인증도 통과했다.
- 🆕 12/01 보안 보강(재요청 대기·하루 전체 상한) 시험 — 바꾼 클래스만 돌렸다(전체 `./mvnw test` 안 함). 모두 통과했다.

  | 시험 | 건수 | 본 것 |
  |---|---|---|
  | `EmailVerificationServiceTest` | 26 (새 4) | 아래 |
  | `AdminAuthServiceTest` | 14 (새 1) | SMTP·상한이면 로그인 번호·재확인 번호 503, WARN 2줄, 저장·발송 없음. 299면 보냄. 기존 1분 규칙 시험 그대로 통과 |
  | `AccountLockNotifierTest` | 6 (새 2) | SMTP·상한이면 알림 안 보내고 WARN(주소 없음), 299면 보냄. LOG면 세지 않고 보냄 |
  | `AvenuePropertiesTest` | 7 (새 1) | 기본값 60·300, 대기 0 허용, 음수 대기·상한 0이면 시작 오류(값 없는 문구) |
  | `VerificationCodeSendSqlTest` (새, H2 Oracle 모드) | 2 | 매퍼 XML 두 SELECT를 그대로 실행. 마지막 시각은 관리자 번호·다른 대상 제외, 오늘 수는 EMAIL만(관리자 번호 포함, 휴대폰·어제 제외) |
  | `AuthServiceTest` | 63 | 잠금 알림 생성자 영향 없음 |
  | `SecurityConfigTest`·`UserApiContractTest` (`"-Davenue.auth.email.mode=LOG"`) | 14·16 | 전체 컨텍스트에서 새 생성자·설정 연결 |

  - **`EmailVerificationServiceTest` 새 시험:**
    - 대기 안·밖:
      - 30초 전에 보냈으면 네 목적 모두 429 "… 30초 뒤 다시 시도해 주세요."다. 하루 횟수 조회·저장·발송·로그가 없다.
      - 0.5초 전이면 429(남은 초 올림), 정확히 60초 지났으면 보낸다.
    - 설정:
      - 대기 10초면 30초 전 발송이 통과한다.
      - 90초면 "90초에 한 번 … 60초 뒤"다.
      - 0이면 마지막 시각을 조회하지 않는다.
    - SMTP 상한:
      - 300이면 503이고 WARN "인증 메일 하루 발송 상한(300통) 도달 — 인증코드 보내지 않음 (이메일·아이디 찾기)"가 남는다(주소 없음). 저장·발송은 없다.
      - 299면 보낸다. 상한을 5로 바꾸면 5에서 막힌다.
    - LOG·FIXED: 1000통이어도 보내고, 전체 수를 조회하지 않는다.
  - **프론트:** `npm run lint` 오류 0, `npm run build` 성공.
  - **헤드리스 mock:**
    - 비밀번호 찾기에서 보내면 버튼이 "인증코드 다시 받기 (59초)"로 막히고, 3초 뒤 "(56초)"가 된다.
    - 아이디 찾기(이메일)에서 같은 이메일로 [받기]를 누르면 429 문구 "… 55초 뒤 다시 시도해 주세요."가 나온다. 버튼은 "(55초)"로 막힌다.
    - 다른 이메일로 바꾸면 바로 누를 수 있다.
  - **실행하지 않음:** `CodeSendDailyLimitConcurrencyIT`(DB IT). 대기를 0으로 두는 한 줄만 고쳤다(오늘 만든 9건이 방금 시각이라 대기에 먼저 걸리기 때문).
- 확인 못 함:
  - 🆕 재요청 대기·하루 상한을 실제 서버·DB(Oracle)·Gmail로 확인하지 않았다(단위·H2·mock 화면으로 확인). 대기 60초가 끝난 뒤 버튼이 다시 열리는 것도 화면에서 끝까지 기다려 보지는 않았다(코드상 남은 초가 0이면 열림).
  - 실제 메일로 보내 본 것은 아이디 찾기뿐이다. 가입·비밀번호 찾기·이메일 변경·관리자 인증번호는 같은 발송 기능이고 제목만 다르다(단위 테스트로 확인).
  - 실제 메일 서버 오류 때의 503(단위 테스트·mock 화면으로만 확인)
  - DB IT(이번 변경은 DB 문장을 바꾸지 않음)

## 팀원 안내
- **LOG 모드(기본)인 팀원:** 바꿀 것이 없다. 지금처럼 서버 로그에서 인증코드를 본다. 견본에 더한 메일 줄은 메일 서버 설정이 없으면 쓰이지 않는다.
- **SMTP를 켜는 PC만** 아래를 더한다. 값과 주소는 저장소·채팅·문서에 적지 않는다.
  - 환경변수 4개를 넣는다(STS는 Run Configurations → Environment, Docker는 저장소 맨 위 `.env`).
    - `SPRING_MAIL_HOST`
    - `SPRING_MAIL_PORT`
    - `SPRING_MAIL_USERNAME`
    - `SPRING_MAIL_PASSWORD`(Gmail 앱 비밀번호)
  - 각자 `application.properties`에 메일 모드 줄 `avenue.auth.email.mode=SMTP`를 넣는다.
  - 같은 파일에 견본(`application.properties.example`)의 `spring.mail.properties.mail.smtp.*` 연결 설정 여섯 줄을 더한다.
  - `avenue.auth.email.from`은 비워 두면 보내는 계정 주소를 쓴다.
  - 🆕 `avenue.auth.email.from-name`은 선택이다. 비워 두면 보낸 사람이 "Avenue"로 보인다.
  - SMTP PC에서 Maven으로 전체 컨텍스트 시험을 돌릴 때 메일 환경변수가 없는 창이면 `"-Davenue.auth.email.mode=LOG"`를 붙인다.
  - 자세한 순서는 `backend/README.md` 「Gmail로 실제 메일 보내기(SMTP)」에 있다.
- 🆕 12/01 보안 보강:
  - **모든 팀원:** 바꿀 설정도 DB 변경도 없다. 새 설정 두 줄(`avenue.auth.email.resend-wait-seconds=60`, `avenue.auth.email.daily-global-limit=300`)은 선택이고 기본값이 있다.
  - 달라지는 것은 같은 이메일로 인증코드를 60초 안에 다시 받을 수 없다는 것 하나다(LOG 모드 포함). 시험 중 자주 다시 받아야 하면 각자 `application.properties`에 `avenue.auth.email.resend-wait-seconds=0`을 넣는다.

## 다음 사람이 알아야 할 것
- **남은 한계:**
  - 메일은 요청 처리 중에(인증코드는 발송 트랜잭션·잠금 안에서) 보낸다. 메일 서버가 느리면 응답이 최대 몇 초(시간 제한 5초씩) 늦어진다. 오래 걸리면 비동기 발송을 검토한다.
  - 접속지(IP)별 1시간 요청 상한(`ClientRateLimiter` CODE_SEND)은 요청 수라 실패한 요청도 센다(남용 방지). 이메일별 하루 10회 상한은 인증 기록 수라 실패는 세지 않는다.
  - 🆕 보낸 사람 표시 이름("Avenue")은 메일함에 먼저 보이는 이름만 바꾼다. 주소는 숨기지 못한다. 받는 사람이 보낸 사람을 누르면 실제 보내는 주소가 보인다. 개인 주소를 숨기려면 전용 계정으로 `SPRING_MAIL_USERNAME`·`SPRING_MAIL_PASSWORD`를 바꾼다.
  - 🆕 **하루 전체 상한은 근사치다.**
    - 개수 확인과 저장 사이에 다른 이메일의 동시 요청이 들어오면 몇 통 넘을 수 있다(허용함). 서버 메모리 잠금(`CodeSendGuard`)은 같은 이메일끼리만 줄을 세운다.
    - 수는 인증 기록(`VERIFICATION_CODE`)으로 센다. 그래서 잠금 알림 메일은 상한이면 보내지 않지만 수에는 들어가지 않는다.
    - 실패한 발송은 기록이 되돌아가 세지 않는다.
  - 🆕 **재요청 대기의 범위:**
    - 같은 이메일 대기는 DB의 마지막 발송 시각으로 본다. 서버가 여러 대면 같은 이메일의 동시 요청이 대마다 따로 들어올 수 있다(지금은 서버 한 대).
    - 휴대폰 인증번호에는 대기를 넣지 않았다.
  - 🆕 **남은 초 전달:** 화면은 남은 초를 429 문구 끝 "N초 뒤"에서 읽는다. 문구를 바꾸면 `useResendCooldown.js`의 읽기도 함께 바꾼다.
    - 보낸 직후 화면 대기는 `EMAIL_RESEND_WAIT_SECONDS`(60) 상수다. 서버 값을 바꾸면 다시 누를 때 429 문구의 초로 맞춰진다.
  - 🆕 **IP별 제한(Docker Desktop):** Docker Desktop에서는 모든 사용자가 같은 IP로 보여 IP별 제한을 함께 쓴다. 11/30 nginx 담당 결정이고, 실제 서버 배포 때 재검토한다.
  - 🆕 **상한 WARN 위치:** 사용자 인증코드는 트랜잭션이 끝난 뒤 남긴다. 관리자 번호는 기존 관리자 로그와 같이 `@Transactional` 안에서 남긴다(상한일 때만, 따로 저장).
- 잠금 알림은 로그인(AUTH-01)과 간편 로그인 연결(AUTH-05)이 같은 확인(`authenticate`)을 쓰므로 둘 다 적용된다.
- `docs/spec/api/api_spec_a.md`에는 12/01 503 `EMAIL_SEND_FAILED`를 반영했다. `features.md`는 이번 범위가 아니라 고치지 않았다.

## 🆕 PR 리뷰 반영 (12/01)
### 무엇을, 왜
- **지적 1 — 기본 이메일 형식이 느슨했다.**
  - 아이디·비밀번호 찾기 인증코드와 관리자 업무 이메일은 기본 형식(`isBasicEmail`)을 쓴다.
  - 이 검사가 `a,b@example.com`처럼 주소 목록으로 읽히는 값을 통과시켰다.
  - 발송도 문자열 `setTo(String)`이라 받는 주소가 여러 개로 해석될 수 있었다.
  - "받는 주소는 하나"를 입력 단계와 발송 단계 양쪽에서 지키게 했다.
- **지적 2 — 관리자 로그인 상한 문구가 틀렸다.**
  - 관리자 로그인이 하루 상한(503 `EMAIL_DAILY_LIMIT`)에 걸리면 화면이 "아이디 또는 비밀번호가 맞지 않습니다."로 안내했다.
  - 상한 문구가 보이게 했다.

### 바뀐 파일
| 파일 | 변경 내용 (1줄) |
|------|-----------------|
| `backend/.../user/service/AccountRules.java` | `isBasicEmail`: 기존 구조·100자는 그대로 두고, 아래 글자가 하나라도 있으면 거절한다. `, ; < > " ( ) [ ] \ :`, 공백(유니코드 공백 포함), 제어 문자(C0·DEL·C1·BOM) |
| `frontend/src/features/auth/validation.js` | `isBasicEmail` 같은 규칙. 판정이 같아지도록 Java는 유니코드 공백 + BOM, JS는 `\s`를 쓴다 |
| `backend/.../user/service/email/SmtpEmailCodeSender.java` | 새 `recipientAddress`가 받는 주소를 `InternetAddress(주소, strict)` 한 개로 만들어 `setTo`에 넣는다(아래 설명) |
| `frontend/src/features/auth/pages/LoginPage.jsx` | `toLoginErrorMessage`에 `EMAIL_DAILY_LIMIT` → `EMAIL_DAILY_LIMIT_MESSAGE` 분기(`EMAIL_SEND_FAILED` 바로 아래) |
| `frontend/src/features/admin/mocks/adminLoginChallenges.js` | `mockAdminMailSettings.dailyLimitReached`(기본 false). 켜면 1분 재요청 검사 다음에 503 `EMAIL_DAILY_LIMIT`(서버와 같은 순서) |
| 시험 `EmailVerificationServiceTest`·`AdminAccountServiceTest`·`SmtpEmailCodeSenderTest` | 시험 1개씩 추가(아래) |

`SmtpEmailCodeSender`의 받는 주소 처리:
- 다음 경우에는 메일을 만들기 전에 503 `EMAIL_SEND_FAILED`로 끝낸다.
  - 여러 주소, 표시 이름, 그룹으로 해석된다.
  - 입력과 다른 주소로 읽힌다.
  - 주소가 null이다.
- 잠금 알림 메일도 같은 발송 함수를 거친다.
- 예외 문구와 로그에는 주소 원문이 없다. 로그는 `type=AddressException`만 남는다.

`isBasicEmail`을 쓰는 곳은 고치지 않았다.
- 찾기·재설정 인증코드(AUTH-07 `FIND_ID`·`RESET_PASSWORD`)는 400 `INVALID_INPUT` "이메일 형식이 올바르지 않습니다."다.
- 관리자 추가 업무 이메일(ADM-07)도 400 `INVALID_INPUT`이다. 문구는 기존대로 "… 예) name@example.com"이 붙는다.
- 프론트 `validateEmailParts('existing')`·`AddAdminForm`·mock 두 곳은 같은 함수라 함께 바뀐다.
- 가입·이메일 변경 규칙(`isValidEmail`)은 바꾸지 않았다.

### DB·API 변경
- DB: 없음.
- 설정: 없음.
- API:
  - 응답 모양은 그대로다.
  - AUTH-07 찾기·재설정과 ADM-07 업무 이메일은 구분 문자가 든 값을 400으로 막는다. 이 값은 원래 형식 오류에 해당한다.

### 확인
- **백엔드 (바꾼 클래스만)** — `.\mvnw -s target\empty-settings.xml test "-Dtest=EmailVerificationServiceTest,AdminAccountServiceTest,SmtpEmailCodeSenderTest,AdminAuthServiceTest"` → 62건 통과.
  - `EmailVerificationServiceTest` 27건, 새 시험: 아래 16개 값을 `FIND_ID`·`RESET_PASSWORD`로 보내면 모두 400 `INVALID_INPUT`이고 발송은 0건이다.
    - 쉼표 2종, 세미콜론 2종, 꺾쇠, 따옴표
    - 괄호, 대괄호, 역슬래시, 콜론
    - 공백, 탭, 제어 문자, DEL, 전각 공백, BOM
    - `a+b@example.com`·`first.last_x-y@example.co.kr`은 보낸다.
  - `AdminAccountServiceTest` 14건, 새 시험:
    - 업무 이메일에 쉼표·세미콜론·꺾쇠·따옴표가 있으면 400 `INVALID_INPUT`(`workEmail` 칸)이다.
    - `ops+admin@avenue.example`은 형식 검사를 지나 중복 검사(409)까지 간다.
  - `SmtpEmailCodeSenderTest` 7건, 새 시험:
    - 다음 주소는 `send`·`sendAccountLocked` 모두 503 `EMAIL_SEND_FAILED`이고, 메일 생성·발송은 0번이다.
      - `a,b@…`
      - `x@…, y@…`
      - `이름 <…>`
      - 그룹(`group: m1@…;`)
      - `a;b@…`
      - null
    - 로그에는 `kind=FIND_ID·ACCOUNT_LOCKED type=AddressException`만 있고 주소·코드는 없다.
    - `a+b@example.com`은 받는 사람 1명(`To: a+b@example.com`)으로 보낸다.
  - `AdminAuthServiceTest` 14건(관리자 상한 503 포함, 그대로)
- **서버 전체 시험** — `SecurityConfigTest`·`UserApiContractTest`를 `"-Davenue.auth.email.mode=LOG"`로 실행 → 30건 통과.
- **프론트**
  - `npm run lint` 오류 0, `npm run build` 성공
  - node로 `isBasicEmail`을 확인했다. 위와 같은 값과 `name <a@example.com>`, C1 제어 문자를 더한 18개는 거절된다. `+`·점·대문자 주소 4개는 통과한다.
- **헤드리스 mock(로그인 화면)**
  - `mockAdminMailSettings.dailyLimitReached = true`로 켜고 mock `admin`으로 로그인했다. 화면에 "오늘 인증 메일 발송량이 많아 잠시 보낼 수 없습니다. 내일 다시 시도해 주세요."가 나왔다.
  - 끄면 기존처럼 "관리자 2단계 인증" 단계로 간다.
  - mock 데이터는 브라우저 메모리뿐이라 바뀐 것이 없다.
- **확인 못 함**
  - 실제 Gmail로 구분 문자 주소를 보내 보지 않았다. 입력 단계에서 막히므로 실제로는 발송 단계까지 오지 않는다.
  - 실제 서버·DB에서 관리자 상한 화면을 보지 않았다(mock 화면으로만 확인).

### 남은 한계
- 기존 DB에 구분 문자가 든 이메일이 이미 있으면 그 회원은 찾기 화면에서 400이 난다. 가입 규칙(`isValidEmail`)으로는 들어갈 수 없는 값이라 실제로는 없다고 본다.
- 2단계 인증 화면의 [다시 보내기]가 상한에 걸리면 `AdminTwoFactorStep`이 `adminErrorMessage`로 서버 문구를 보여 준다. 그래서 상한 문구가 보이고, 이 화면은 고치지 않았다(코드로 확인, 화면에서는 보지 않음).

## 검수
> 검수 담당: 문서 담당자 · 형상 관리자 · 조장 (`README.md` 참고)

| 이름 | 역할 | 날짜 | 의견 |
|------|------|------|------|
| | | | |
