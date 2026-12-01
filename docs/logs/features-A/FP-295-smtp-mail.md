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

## DB·API 변경
- DB: 없음
- API:
  - 새 오류 503 `EMAIL_SEND_FAILED` — AUTH-07, AUTH-01 관리자 인증번호(다시 보내기 포함), 관리자 재확인 번호
  - AUTH-01·05가 10회째 잠기면 알림 메일을 보낸다(응답은 그대로 423)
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
  - properties 파일은 `=` 뒤 공백을 버린다(Spring Boot 3.2.5 로더로 직접 읽어 확인). 그래서 "주소만"은 `from-name= `으로 쓴다.
- 🆕 12/01 표시 이름 실제 확인: 서버 재시작 뒤 아이디 찾기(이메일) 인증코드를 다시 보내 받은편지함에서 보낸 사람이 "Avenue <보내는 계정>"으로 보이는 것을 확인했다. 받은 코드로 인증도 통과했다.
- 확인 못 함:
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

## 다음 사람이 알아야 할 것
- **남은 한계:**
  - 메일은 요청 처리 중에(인증코드는 발송 트랜잭션·잠금 안에서) 보낸다. 메일 서버가 느리면 응답이 최대 몇 초(시간 제한 5초씩) 늦어진다. 오래 걸리면 비동기 발송을 검토한다.
  - 접속지(IP)별 1시간 요청 상한(`ClientRateLimiter` CODE_SEND)은 요청 수라 실패한 요청도 센다(남용 방지). 이메일별 하루 10회 상한은 인증 기록 수라 실패는 세지 않는다.
  - 🆕 보낸 사람 표시 이름("Avenue")은 메일함에 먼저 보이는 이름만 바꾼다. 주소는 숨기지 못한다. 받는 사람이 보낸 사람을 누르면 실제 보내는 주소가 보인다. 개인 주소를 숨기려면 전용 계정으로 `SPRING_MAIL_USERNAME`·`SPRING_MAIL_PASSWORD`를 바꾼다.
- 잠금 알림은 로그인(AUTH-01)과 간편 로그인 연결(AUTH-05)이 같은 확인(`authenticate`)을 쓰므로 둘 다 적용된다.
- `docs/spec/api/api_spec_a.md`에는 12/01 503 `EMAIL_SEND_FAILED`를 반영했다. `features.md`는 이번 범위가 아니라 고치지 않았다.

## 검수
> 검수 담당: 문서 담당자 · 형상 관리자 · 조장 (`README.md` 참고)

| 이름 | 역할 | 날짜 | 의견 |
|------|------|------|------|
| | | | |
