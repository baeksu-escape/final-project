# Avenue 백엔드 (Spring Boot)

## 실행 준비

1. `src/main/resources/application.properties.example`를 같은 폴더에 `application.properties`로 복사하고 DB 접속 정보를 채운다. `application.properties`는 커밋하지 않는다.
2. 비밀값은 환경변수로 넣는다. 값은 디스코드 비공개 채널의 팀 개발 env 파일에 있다. 더미 시드와 같은 키여야 암호문 복호화와 HMAC 검색이 맞는다.

| 환경변수 | 설정 이름 | 형식 |
|---|---|---|
| `AVENUE_JWT_SECRET` | `avenue.auth.jwt.secret` | Base64, 32바이트 이상 |
| `AVENUE_DEV_AES_KEY` | `avenue.pii.aes-key` | Base64, 정확히 32바이트 (AES-256-GCM) |
| `AVENUE_DEV_HMAC_KEY` | `avenue.pii.hmac-key` | Base64, 32바이트 이상. AES 키와 달라야 한다 |

키가 없거나 형식이 틀리면 서버가 시작할 때 설정 이름을 알려 주는 오류로 멈춘다. 오류에 키 값은 나오지 않는다.

이메일 인증코드(`avenue.auth.email.mode`)는 다음과 같이 고른다.
- 기본값 `LOG`: 메일을 보내지 않고 서버 로그에 `[개발용 인증코드] … 코드=123456`을 남긴다. 받는 주소는 가린 값으로 남는다.
- `FIXED`: `avenue.auth.email.fixed-code`를 코드로 쓴다.
- `SMTP`: 아래 설정이 없으면 시작할 때 멈춘다.
  - `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`(환경변수)
  - `avenue.auth.email.from`(보내는 주소) — 🆕 12/01 FP-295 비워 두면 `SPRING_MAIL_USERNAME`(보내는 계정)을 쓴다. 둘 다 없을 때만 멈춘다.
  - 🆕 12/01 FP-295 `avenue.auth.email.from-name`(보낸 사람 표시 이름, 선택)
    - 비워 두면 `Avenue`라서 받는 메일함에 "Avenue"가 먼저 보인다.
    - 이름 없이 주소만 보내려면 `\u0020`(공백 한 칸)을 넣는다. properties 파일은 `=` 뒤 공백을 버리므로 그냥 띄우면 빈 값(Avenue)이 된다.
    - `from`에 이미 "이름 <주소>"가 있으면 그 이름을 쓴다.
    - 표시 이름만 바뀌고, 받는 사람이 보낸 사람을 누르면 실제 주소가 보인다. 개인 주소를 숨기려면 전용 Gmail 계정을 만들어 `SPRING_MAIL_USERNAME`·`SPRING_MAIL_PASSWORD`를 그 계정 것으로 바꾼다.

🆕 12/01 FP-295 **Gmail로 실제 메일 보내기(SMTP)**
1. 보내는 Gmail 계정에서 2단계 인증을 켜고 [앱 비밀번호]를 만든다. 계정 비밀번호가 아니라 이 앱 비밀번호를 쓴다. 값은 저장소·채팅·문서에 올리지 않는다.
2. `application.properties`에 견본(`application.properties.example`)의 `spring.mail.properties.mail.smtp.*` 여섯 줄을 복사하고 `avenue.auth.email.mode=SMTP`로 바꾼다. 여섯 줄은 로그인·STARTTLS와 연결·읽기·쓰기 5초 제한이다.
3. 환경변수 4개를 넣는다. STS는 Run Configurations → Environment, Docker는 저장소 맨 위 `.env`다.
   - `SPRING_MAIL_HOST`: Gmail은 `smtp.gmail.com`
   - `SPRING_MAIL_PORT`: `587`
   - `SPRING_MAIL_USERNAME`: 보내는 Gmail 주소
   - `SPRING_MAIL_PASSWORD`: 앱 비밀번호
4. 메일 내용:
   - 목적별 제목이다(회원가입·아이디 찾기·비밀번호 찾기·이메일 변경·관리자 로그인 인증코드).
   - UTF-8 HTML에 텍스트 대안을 함께 넣는다.
   - 본문은 인증코드, 유효 시간, "본인이 요청하지 않았다면 무시" 안내다. 이름·아이디는 넣지 않는다.
5. 발송 실패(메일 서버 오류·시간 초과):
   - 응답은 503 `EMAIL_SEND_FAILED` "인증 메일을 보내지 못했습니다. 잠시 후 다시 시도해 주세요."다.
   - 그 요청의 인증 기록과 하루 발송 횟수는 되돌려 남지 않는다.
   - 앱 로그에는 목적과 오류 종류만 남는다(받는 주소 없음).
   - 접속지별 1시간 요청 제한은 요청 수라 실패한 요청도 센다.
6. 잠금 알림:
   - 일반 회원이 비밀번호 10회 실패로 잠기는 순간, 한 번만 본인 이메일로 "계정이 잠겼고 비밀번호 찾기로 풀 수 있다" 메일을 보낸다.
   - 관리자 계정(잠기지 않음)과 관리자가 잠근 회원에는 보내지 않는다.
   - 발송이 실패해도 423·잠금은 그대로이고, 시스템 로그에 WARN "잠금 알림 메일 발송 실패 (ab***)"만 남는다.
   - `LOG`·`FIXED`는 메일 대신 서버 로그 한 줄이다.
7. 🆕 12/01 FP-295 악용 방지(새 설정 두 줄, 선택이고 기본값이 있어 넣지 않아도 된다):
   - `avenue.auth.email.resend-wait-seconds=60`: 같은 이메일은 60초에 한 번만 인증코드를 받는다(목적 무관, 모든 모드). 더 빨리 부르면 429 `CODE_SEND_COOLDOWN`이고 화면은 남은 초 동안 [인증코드 받기]를 막는다. 0이면 기다리지 않는다. 관리자 인증번호는 기존 1분 규칙 그대로다.
   - `avenue.auth.email.daily-global-limit=300`: SMTP 모드에서만, 오늘(한국 시간 0시부터) 서비스 전체 인증 메일이 300통 이상이면 503 `EMAIL_DAILY_LIMIT`이고 시스템 로그에 WARN이 남는다. 관리자 인증번호도 같고, 잠금 알림 메일은 보내지 않고 WARN만 남긴다.
   - 상한은 인증 기록 수로 센다. 동시 요청으로 몇 통 넘을 수 있고, 잠금 알림 메일은 수에 들어가지 않는다.
- 메일은 요청 처리 중에 보내므로, 메일 서버가 느리면 응답이 최대 몇 초 늦어질 수 있다.
- 프론트 mock으로 실패를 보려면 이메일 앞부분을 `mailfail`로 시작하게 넣는다(예: 비밀번호 찾기 화면).

간편 로그인은 `avenue.auth.social.mode=DEV`(기본)일 때 **개발용 가짜 제공자**로만 동작한다.
- 외부 제공자로 나가지 않는다.
- 제공자마다 가짜 사용자가 하나라서, 먼저 연결한 계정 하나로만 그 제공자 로그인이 된다.
- 응답에는 `devMode: true`가 붙는다.

🆕 12/01 FP-291 `REAL`이면 **실제 Google·카카오·네이버**로 로그인한다(3차에서 카카오·네이버 추가). 키를 넣은 제공자만 쓰이고, 키가 없는 제공자는 "쓸 수 없음" 안내로 돌아온다.

> **팀 안내(간편 로그인 REAL)**
> - `application.properties`는 각자 파일이다. REAL을 쓰려면 견본의 google 두 줄을 내 파일에 넣고, 환경변수 `AVENUE_SOCIAL_GOOGLE_CLIENT_ID`·`AVENUE_SOCIAL_GOOGLE_CLIENT_SECRET`을 넣는다. 키 값은 담당자에게 따로 받는다.
> - 키가 없으면 `avenue.auth.social.mode=DEV`(기본)로 쓴다. 화면 흐름은 같고, 가짜 제공자로 로그인된다.
> - Google 콘솔이 "테스트" 상태라 **테스트 사용자로 등록한 Google 계정만** 로그인된다. 다른 계정은 Google 화면에서 막힌다. 등록은 콘솔 담당자에게 요청한다.
> - 로그인을 시작한 브라우저 탭에서만 끝까지 진행된다(로그인 CSRF 막기). 다른 창에서 콜백 주소를 열면 "처음부터 다시" 안내가 나온다.
1. Google Cloud 콘솔에서 다음을 한다(키는 팀 담당자가 가지고 있다. 저장소·채팅에 올리지 않는다).
   - [API 및 서비스] → [OAuth 동의 화면]을 만든다. 상태가 "테스트"면 [테스트 사용자]에 로그인할 Google 계정을 넣는다(넣은 계정만 로그인된다).
   - [사용자 인증 정보] → [OAuth 클라이언트 ID] → 유형 "웹 애플리케이션"을 만든다.
   - [승인된 리디렉션 URI]에 `http://localhost:5173/oauth/callback`(STS + `npm run dev`)과 `http://localhost:18888/oauth/callback`(Docker)을 넣는다. 이 값은 `avenue.auth.social.callback-url`과 글자까지 같아야 한다.
2. `application.properties`에 견본의 두 줄(`avenue.auth.social.google.client-id`·`client-secret`)을 넣고 `avenue.auth.social.mode=REAL`로 바꾼다.
3. 키는 환경변수로 넣는다. STS는 Run Configurations → Environment, Docker는 저장소 맨 위 `.env`다.

| 환경변수 | 설정 이름 | 형식 |
|---|---|---|
| `AVENUE_SOCIAL_GOOGLE_CLIENT_ID` | `avenue.auth.social.google.client-id` | Google OAuth 클라이언트 ID |
| `AVENUE_SOCIAL_GOOGLE_CLIENT_SECRET` | `avenue.auth.social.google.client-secret` | Google OAuth 클라이언트 보안 비밀번호 |
| `AVENUE_SOCIAL_KAKAO_CLIENT_ID` 🆕 | `avenue.auth.social.kakao.client-id` | 카카오 앱 REST API 키 |
| `AVENUE_SOCIAL_KAKAO_CLIENT_SECRET` 🆕 | `avenue.auth.social.kakao.client-secret` | 카카오 Client Secret(콘솔에서 켠 값) |
| `AVENUE_SOCIAL_NAVER_CLIENT_ID` 🆕 | `avenue.auth.social.naver.client-id` | 네이버 애플리케이션 Client ID |
| `AVENUE_SOCIAL_NAVER_CLIENT_SECRET` 🆕 | `avenue.auth.social.naver.client-secret` | 네이버 애플리케이션 Client Secret |

- 키가 없어도 서버는 켜진다. 그 제공자 버튼을 누르면 콜백이 `error=social_provider_not_configured`를 받아 "지금은 이 간편 로그인을 쓸 수 없습니다." 안내가 나온다.
- 서버는 제공자 토큰·사용자 정보 주소를 부른다(연결 3초·읽기 5초, 세 제공자 같음 — `OAuthHttpSupport`). 시크릿·code·토큰은 로그에 남기지 않는다.

🆕 12/01 FP-291 3차 **카카오·네이버 설정** (키는 팀 담당자가 가지고 있다. 저장소·채팅에 올리지 않는다)
1. 카카오 developers:
   - [내 애플리케이션] → 앱을 만들고 [플랫폼] → Web에 `http://localhost:5173`·`http://localhost:18888`을 넣는다.
   - [카카오 로그인]을 켜고 [Redirect URI]에 `http://localhost:5173/oauth/callback`·`http://localhost:18888/oauth/callback`을 넣는다.
   - [동의항목]에서 닉네임을 켠다.
   - [보안] → Client Secret을 만들고 "사용함"으로 둔다. ID는 [앱 키]의 REST API 키다.
   - 비즈 앱이 아니면 이메일 동의항목이 없어 이메일이 오지 않는다. 처음 연결해 가입하면 이름·이메일 칸이 비고 닉네임 칸에만 카카오 닉네임이 들어간다. 이메일은 가입 화면에서 직접 입력·인증한다("카카오 계정에서는 이메일을 받지 못했어요…" 안내).
2. 네이버 developers:
   - [Application 등록] → 사용 API "네이버 로그인", 제공 정보는 이름·이메일.
   - 서비스 URL `http://localhost:5173`, [Callback URL]에 위 두 콜백 주소를 넣는다.
   - 개발 중 상태면 [멤버관리]에 등록한 네이버 아이디만 로그인된다.
3. `application.properties`에 견본의 네 줄(`avenue.auth.social.kakao.*`·`naver.*`)을 넣고, 위 환경변수 4개를 넣는다(STS Environment 탭, Docker는 `.env`).
- 회원 식별값(`USER_SOCIAL_ACCOUNT.PROVIDER_USER_ID`)은 카카오 숫자 `id`(문자열로), 네이버 `response.id`다. DB 변경은 없다.
- 세 제공자 모두 state(10분·1회용)·nonce(시작한 브라우저) 확인, 502 `SOCIAL_PROVIDER_FAILED`, 관리자 계정 차단 규칙이 같다.
- 제공자를 더할 때 바꿀 곳:
  - `user/service/social`에 `SocialOAuthClient` 구현(@Component)을 하나 만든다(호출은 `OAuthHttpSupport`로 — 카카오·네이버 구현 참고).
  - `AvenueProperties.Social`에 키 필드를 더한다.
  - `SocialLoginService.keysFor`에 한 줄을 더한다.
  - 설정 견본(`application.properties.example`·`.env.example`)에 두 줄을 더한다.

검색 서버(Elasticsearch, 2차 FP-304)는 기본으로 쓰지 않는다(`avenue.search.enabled=false`). 쓰려면 [elasticsearch/README.md](../elasticsearch/README.md)대로 8.10.4를 띄우고 `true`로 바꾼다. 켜면 서버가 시작할 때 연결을 확인하고 라운지 색인 `lounge_posts`가 없으면 만든다(`global/search`). 서버가 없어도 백엔드는 켜지고 경고만 남는다.

프론트를 실제 서버에 붙일 때는 프론트 `.env`에 `VITE_USE_MOCK=false`, `VITE_API_BASE_URL=http://localhost:8080`을 넣는다. Vite 프록시는 없다.

3. 테스트: `./mvnw test`. test 프로필(`src/test/resources/application-test.properties`)이 메모리 DB(H2)와 **공개 테스트 키**를 쓰므로 실제 DB·키 없이 돈다.

## 인증 사용법 (FP-87)

### 현재 사용자 받기
URL에 회원 번호를 넣지 않는다. 로그인한 사용자는 토큰에서 꺼낸 `AuthUser`로 받는다.

```java
@GetMapping("/api/members/me/profile")
public ProfileResponse profile(@AuthenticationPrincipal AuthUser user) {
    long userId = user.userId();   // APP_USER.USER_ID
    String role = user.role();     // ROLE_USER 또는 ROLE_ADMIN
    ...
}
```

### 권한 규칙 (`global/security/SecurityConfig`)
| 경로 | 권한 |
|---|---|
| `POST /api/auth/login`, `signup`, `email/**`, `find-id`, `password/reset`, `social/**`, `admin/verify-code`, `admin/password-setup` | 인증 없음 |
| `avenue.auth.temporary-open-paths`에 있는 경로 | 인증 없음 (임시) |
| `/api/admin/**` | `ROLE_ADMIN` |
| `/api/members/me/**`, `/api/report/**` | `ROLE_USER` |
| 그 밖의 `/api/**` | 로그인 필요 |

- 요청 헤더는 `Authorization: Bearer {JWT}`다.
- 탈퇴(`WITHDRAWN`)한 계정은 토큰이 있어도 401이다. 필터가 요청마다 `APP_USER.ACCOUNT_STATUS_CODE`를 확인한다.
- 잠긴(`LOCKED`) 계정은 로그인만 막는다.
- 실패 응답: 401 `{ "code": "UNAUTHORIZED", ... }`, 403 `{ "code": "FORBIDDEN", ... }`.
- 비밀번호 해시는 `PasswordEncoder` 빈(BCrypt)을 주입받아 쓴다.
- (FP-80) JWT는 `scope` 클레임이 `ACCESS`인 토큰만 로그인으로 받는다. 관리자 2단계 인증·재확인용 짧은 토큰으로 `/api/**`를 부르면 401이다.

### 시스템 로그 남기기 (`global/log/SystemLogService`, FP-80)
- `systemLog.record(SystemLogService.Type.AUTH|INFO|WARN, "출처(예: board)", "내용", 관련 USER_ID 또는 null)`로 `SYSTEM_LOG`에 1건 남긴다.
- 부르는 쪽 트랜잭션과 따로 저장하고, 저장에 실패해도 예외를 던지지 않는다(본 요청은 그대로 성공한다).
- 내용에 이름·연락처·이메일 원문, 비밀번호·인증번호·토큰을 넣지 않는다. 아이디는 `SystemLogService.maskLoginId(loginId)`(앞 2자 + `***`)로만 쓴다.

### 오류 던지기 (`global/exception`)
모든 오류 응답은 `{ "code", "message", "fieldErrors": [{ "field", "message" }] }`이다. 프론트 `serverErrors.js`가 이 모양을 읽는다.

```java
throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_NICKNAME", "이미 사용 중인 닉네임입니다.");
throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "입력값을 확인해 주세요.",
        List.of(new ErrorResponse.FieldErrorItem("nickname", "닉네임은 2~12자로 넣어 주세요.")));
```

- `@Valid` 실패는 자동으로 400 `INVALID_INPUT`이 된다. `fieldErrors`의 `field`는 Spring 경로 그대로다(예: `loans.items[0].balanceAmount`).
- 예상 못 한 오류는 500 `INTERNAL_ERROR`와 고정 문구만 보낸다. 로그에도 예외 종류만 남긴다.

### 개인정보 (`global/util`)
- `PiiCrypto.encrypt/decrypt`: 이름·휴대폰·이메일을 AES-256-GCM으로 암호화·복호화한다. 저장값은 `v1:`로 시작한다.
- `PiiHmac.email/phone`: 검색용 HMAC을 만든다(`EMAIL_HMAC`·`PHONE_HMAC`).
- `PiiMasking.name/phone/email`: 화면·로그에 보낼 가린 값을 만든다. 값이 없으면 null이다.
- 원문은 로그에 남기지 않는다.

### 웹소켓 (N-07-6 1:1 채팅, FP-287)
- 경로는 `/ws/chat` 하나다. `/api` 밖이라 `SecurityConfig`가 막지 않고, `chat/websocket/ChatWebSocketHandler`가 연결 뒤 첫 메시지의 토큰으로 로그인을 확인한다.
- 웹소켓으로는 방 번호 신호만 보내고 채팅 글은 REST(`/api/members/me/chat/**`, `/api/admin/chat/**`)로 주고받는다. 요청·응답은 `docs/spec/api/api_spec_b.md` 10장.
- DB에 `CHAT_ROOM`·`CHAT_MESSAGE`가 필요하다(`docs/spec/sql/create_chat_tables.sql`).

### 다른 팀 경로 임시 개방
지금 기본값은 `/api/finance/**`(C팀 FP-152), `/api/diagnosis/**`(C팀 FP-183), `/api/simulation/**`(C팀 프론트 FP-176)이다. 이 경로들은 로그인 없이 열려 있다.

**빼는 방법:**
1. 자기 기능에 로그인을 붙일 준비가 되면 인증 담당(A팀 우찬)에게 말한다.
2. 인증 담당이 `AvenueProperties`의 기본값과 `application.properties.example`에서 그 경로를 뺀다.
3. 빠진 경로는 "그 밖의 `/api/**`" 규칙(로그인 필요)을 따른다. 컨트롤러에서는 `@AuthenticationPrincipal AuthUser`로 사용자를 받는다.
