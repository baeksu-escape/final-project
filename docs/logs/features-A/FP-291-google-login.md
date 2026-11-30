# FP-291 간편 로그인 실제 연동 1차 — Google OAuth 2.0(REAL 모드)

- **날짜:** 2026-12-01
- **작성자:** 우찬 / Claude Code
- **브랜치:** `feature-A/FP-291-google-login` (FP-297 `f948cae5`에서 만듦 — #205 후속 PR이 병합 전이라 같은 파일 충돌을 피하려고)
- **관련 N-ID:** N-01-6
- **관련 결정:** 없음(D-xx 미정 항목을 건드리지 않음). `USER_SOCIAL_ACCOUNT.PROVIDER_USER_ID` 원문·해시 저장은 DDL 주석대로 "결정 예정"으로 남김

## 무엇을, 왜 바꿨나
- 지금까지는 `avenue.auth.social.mode=DEV`(가짜 제공자)만 동작했다. `REAL`은 시작 주소가 `error=social_mode_not_supported`였고, 교환·연결은 501이었다.
- 이번 변경으로 `REAL`이면 그 앞단이 실제 Google OAuth 2.0(OpenID Connect, 인가 코드 방식)이다.
  - 시작 주소가 state(10분, 1회용, 시작한 제공자와 묶음)를 만들어 Google로 보낸다.
  - AUTH-04는 state를 확인한 뒤 code를 Google 토큰·사용자 정보(`sub`·`email`·`email_verified`·`name`)로 바꾼다.
  - 그다음은 기존 처리 그대로다(연결 계정 로그인 / `LINK_REQUIRED` → AUTH-05 연결 또는 가입).
- DEV 흐름과 mock은 바꾸지 않았다. DEV는 state를 보지 않는다.
- 네이버·카카오는 이번 범위가 아니다. 대신 제공자 클래스 하나(`SocialOAuthClient` 구현)와 설정 두 줄만 더하면 되게 나눴다.

## 바뀐 파일
| 파일 | 변경 내용 (1줄) |
|------|-----------------|
| `backend/.../global/config/AvenueProperties.java` | `avenue.auth.social.google.client-id·client-secret`(`ProviderKeys`, `configured()`, toString 없음) |
| `backend/src/main/resources/application.properties.example` | Google 두 줄 `${AVENUE_SOCIAL_GOOGLE_CLIENT_ID:}`·`${AVENUE_SOCIAL_GOOGLE_CLIENT_SECRET:}`, REAL 설명 |
| `.env.example` | Docker용 같은 이름 두 줄(빈 값) |
| `backend/.../user/service/social/SocialOAuthClient.java` (새) | 제공자 하나의 OAuth 연동 인터페이스(인증 주소·사용자 정보) |
| `backend/.../user/service/social/SocialUser.java` (새) | 제공자 사용자(`providerUserId`·`name`·확인된 `email`) |
| `backend/.../user/service/social/GoogleOAuthClient.java` (새) | Google 인증 주소·토큰·userinfo 호출, 연결 3초·읽기 5초, 실패는 502 `SOCIAL_PROVIDER_FAILED`, 로그에 비밀값 없음 |
| `backend/.../user/service/social/DevSocialStore.java` | `issueState`·`takeState`(10분, 1회용, 1만 건 상한, 만료 정리) |
| `backend/.../user/service/social/SocialLoginService.java` | REAL 시작·교환(state → 키 → code → Google → 공통 처리 `resolve`), AUTH-05 REAL 허용, `devMode` 모드대로 |
| `backend/.../user/controller/SocialLoginController.java` | 주석만(REAL 설명) |
| `backend/.../user/dto/AuthRequests.java` | `SocialExchange`에 `state`(1개짜리 생성자 유지), toString에서 code·state 가림 |
| `backend/.../user/dto/AuthResponses.java` | `linked`·`linkRequired`에 `devMode`를 받는 판 추가(기존 메서드 유지) |
| 시험 `GoogleOAuthClientTest`·`GoogleOAuthTestSupport`·`SocialLoginRealModeTest` (새) | 흉내 낸 Google(MockRestServiceServer)로 REAL 흐름·실패·비밀값 유출 확인 |
| 시험 `SocialAndMyPageServiceTest`·`UserApiContractTest`·`SecurityConfigTest`·`AvenuePropertiesTest` | REAL 미지원 시험 → 키 없음 시험으로 바꿈, `{code,state}` 계약, 시작 주소 공개, 키 기본값 |
| `frontend/src/features/auth/api/socialLoginApi.js` | `exchangeSocialCode(code, state)`(state 없으면 안 보냄) |
| `frontend/src/features/auth/pages/SocialCallbackPage.jsx` | 콜백 `state`를 교환에 넣음, error 문구는 `toSocialCallbackErrorMessage` |
| `frontend/src/features/auth/socialLoginConfig.js` | 새 오류 code 3개·콜백 error 값·문구, 오래된 TODO 두 줄 정리 |
| `docs/ai/features.md` N-01-6, `docs/spec/api/api_definition.md`·`api_spec_a.md`, `backend/README.md` | REAL 동작·환경변수·콘솔 등록·오류 code |

## DB·API 변경
- DB: 없음(`USER_SOCIAL_ACCOUNT` 그대로). REAL에서는 `PROVIDER_USER_ID`에 Google `sub`(21자 안팎, 칸 100자)를 원문으로 넣는다(DEV의 `dev-google-user`와 같은 방식).
- API:
  - AUTH-04 요청: `{ code }` → `{ code, state }`(REAL만 필수).
  - 새 오류: 400 `INVALID_SOCIAL_STATE`, 400 `SOCIAL_PROVIDER_NOT_CONFIGURED`, 502 `SOCIAL_PROVIDER_FAILED`.
  - REAL 응답의 `devMode`는 `false`다(AUTH-04·05).
  - 시작 주소 콜백 error 값: `invalid_provider`, `social_provider_not_configured`, `social_busy`.
  - 501 `SOCIAL_MODE_NOT_SUPPORTED`는 더 나오지 않는다.
- 공통 설정: `application.properties.example`·`.env.example`에 줄을 더했다. 기존 줄은 REAL 설명 한 줄만 바꿨다. 둘 다 FP-286(Docker)이 최근 바꾼 파일이고, 겹치지 않는 자리에 더했다.
- 영향을 받는 사람:
  - 각자 `application.properties`에 Google 두 줄을 복사해야 REAL에서 키를 읽는다. DEV만 쓰면 넣지 않아도 된다.
  - Docker 담당: `env_file: .env`가 이미 넘기므로 `docker-compose.yml` 변경은 필요 없다. `.env`에 같은 이름만 넣는다.

## 확인
- 확인함:
  - 백엔드 시험(이름 지정 실행). 모두 통과했다.

    | 시험 | 건수 |
    |------|------|
    | `GoogleOAuthClientTest` | 4 |
    | `SocialLoginRealModeTest` | 8 |
    | `SocialAndMyPageServiceTest` | 16 |
    | `AuthServiceTest` | 55 |
    | `UserApiContractTest` | 17 |
    | `SecurityConfigTest` | 15 |
    | `AvenuePropertiesTest` | 7 |

    - 로그 유출 시험은 `org.springframework.web`을 DEBUG로 켜고 돌렸다.
    - RestClient가 찍는 요청 본문은 `[가린 폼 [code, client_id, client_secret, redirect_uri, grant_type]]`으로 나왔다.
    - 시험 결과 파일 전체에서 시험용 시크릿·code·토큰 문자열은 0건이다.
  - `npm run lint` 오류 0, `npm run build` 성공(기존 큰 묶음 경고만 있음).
  - mock 개발 서버 + 헤드리스 Edge(DEV·mock 흐름이 지금과 같은지):
    - [Google] → 처음 연결이면 `/oauth/link` 연결 화면, 연결된 계정이면 `/home` 로그인.
    - 콜백 `error=social_provider_not_configured`·`social_busy`·`access_denied`·그 밖, 모르는 code+state는 각각 로그인 화면 안내.
- 확인 못 함:
  - 실제 Google 호출(키를 이 작업에 주지 않음). 사용자가 STS에서 직접 확인한다(아래).
  - Docker로 켠 상태(18888)도 확인하지 못했다.

## 다음 사람이 알아야 할 것
- **REAL로 켜기:** `backend/README.md` 「간편 로그인」을 본다. 순서는 Google 콘솔 리디렉션 URI 등록 → `application.properties` 두 줄 + `mode=REAL` → 환경변수 두 개. 콘솔 동의 화면이 "테스트"면 등록한 테스트 사용자만 로그인된다.
- **state 저장소는 서버 메모리(`DevSocialStore`)다.** 서버를 다시 켜면 진행 중이던 로그인은 "처음부터 다시"가 되고, 서버가 여러 대면 공유되지 않는다(연결 키와 같음).
- **남은 위험 — 로그인 CSRF:** state가 서버에만 있고 브라우저에 묶이지 않는다. 그래서 공격자가 자기 Google 계정으로 시작한 콜백 주소를 남에게 열게 하면, 그 사람이 공격자 연결 계정으로 로그인될 여지가 있다. 연결 키(`LINK_REQUIRED`)로 남의 계정을 연결하려면 그 계정 비밀번호가 필요하므로, 남의 계정을 빼앗는 경로는 아니다. 후속 대안: 시작 때 프론트가 sessionStorage nonce를 만들어 시작 주소와 교환에 함께 보내고, 서버가 state와 같이 확인한다.
- **`PROVIDER_USER_ID` 원문 저장:** DDL 주석의 "원문·해시 결정 예정" 그대로다. 해시로 바꾸려면 DEV 값과 기존 연결 행도 함께 옮겨야 한다.
- **네이버·카카오 추가:**
  - `SocialOAuthClient` 구현 하나(토큰·사용자 정보 응답 모양이 다름. 네이버는 토큰 요청에 state 필요)
  - `AvenueProperties.Social` 키 필드
  - `SocialLoginService.keysFor`에 한 줄
  - 설정 견본 두 줄
  - 각 콘솔 리디렉션 URI 등록

## 검수
> 검수 담당: 문서 담당자 · 형상 관리자 · 조장 (`README.md` 참고)

| 이름 | 역할 | 날짜 | 의견 |
|------|------|------|------|
| | | | |
