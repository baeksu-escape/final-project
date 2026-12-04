# FP-291 간편 로그인 실제 연동 1차 — Google OAuth 2.0(REAL 모드)

- **날짜:** 2026-12-01
- **작성자:** 우찬 / Claude Code
- **브랜치:** `feature-A/FP-291-google-login` (FP-297 `f948cae5`에서 만듦 — #205 후속 PR이 병합 전이라 같은 파일 충돌을 피하려고)
- **관련 N-ID:** N-01-6
- **관련 결정:** 없음(D-xx 미정 항목을 건드리지 않음). `USER_SOCIAL_ACCOUNT.PROVIDER_USER_ID` 원문·해시 저장은 DDL 주석대로 "결정 예정"으로 남김 → 12/01 우찬 결정: Google `sub` 그대로 저장(아래 「2차」)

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
- **(→ 2차에서 막음, 아래 「2차」) 남은 위험 — 로그인 CSRF:** state가 서버에만 있고 브라우저에 묶이지 않는다. 그래서 공격자가 자기 Google 계정으로 시작한 콜백 주소를 남에게 열게 하면, 그 사람이 공격자 연결 계정으로 로그인될 여지가 있다. 연결 키(`LINK_REQUIRED`)로 남의 계정을 연결하려면 그 계정 비밀번호가 필요하므로, 남의 계정을 빼앗는 경로는 아니다. 후속 대안: 시작 때 프론트가 sessionStorage nonce를 만들어 시작 주소와 교환에 함께 보내고, 서버가 state와 같이 확인한다.
- **(→ 12/01 결정: 원문 저장) `PROVIDER_USER_ID` 원문 저장:** DDL 주석의 "원문·해시 결정 예정" 그대로다. 해시로 바꾸려면 DEV 값과 기존 연결 행도 함께 옮겨야 한다.
- **네이버·카카오 추가:**
  - `SocialOAuthClient` 구현 하나(토큰·사용자 정보 응답 모양이 다름. 네이버는 토큰 요청에 state 필요)
  - `AvenueProperties.Social` 키 필드
  - `SocialLoginService.keysFor`에 한 줄
  - 설정 견본 두 줄
  - 각 콘솔 리디렉션 URI 등록

## 2차 (2026-12-01) — 로그인 CSRF 막기·결정·팀 안내
- **실제 Google 확인:** 사용자가 5173에서 확인을 마쳤다. 첫 로그인 → 연결 화면 미리 채움, 새로 가입, 재로그인 바로 들어감, 취소 안내까지 모두 됐다.
- **로그인 CSRF 막기**
  - 1차 state는 서버에만 있었다. 그래서 공격자가 자기 Google 계정으로 시작한 콜백 주소를 피해자가 열면, 피해자가 공격자 계정으로 로그인될 수 있었다.
  - 지금 순서:
    1. 프론트가 [Google]을 누를 때 32바이트 일회용 값(nonce)을 만든다. sessionStorage `avenue.socialLoginNonce`에 두고, 시작 주소에 `?nonce=`로 넘긴다.
    2. 서버(REAL)는 nonce 원문 대신 SHA-256만 state와 묶어 메모리에 둔다.
    3. 콜백 화면이 sessionStorage 값을 꺼내 지우고, 교환 요청에 함께 보낸다.
    4. 서버는 state를 꺼낸 뒤 해시를 `MessageDigest.isEqual`로 비교한다. 다르거나 없으면 기존과 같은 400 `INVALID_SOCIAL_STATE`이고, Google을 부르지 않는다.
  - state는 꺼낼 때 지워지므로, nonce가 틀린 state는 맞는 값으로도 다시 쓸 수 없다.
  - REAL 시작에 nonce가 없거나 16~128자가 아니면 Google로 보내지 않고 콜백 `?error=social_nonce_missing`("처음부터 다시" 안내)으로 돌려보낸다.
  - 로그·요청 `toString`에는 `***`로 가린다.
  - **DEV 기준:** DEV는 nonce를 보지 않는다. 1차 DEV가 state를 보지 않은 것과 같은 기준이다(DEV 일회용 코드는 서버가 만든 값이고 가짜 제공자뿐이다). mock은 nonce를 만들지 않고, 흐름도 그대로다.
- **결정(12/01 우찬):** `USER_SOCIAL_ACCOUNT.PROVIDER_USER_ID`에는 Google `sub`를 그대로 저장한다. 비밀 값이 아니고 DEV와 같은 방식이다. DDL 주석은 고치지 않았다.
- **팀 안내**(`backend/README.md`에도 있음)
  - `application.properties`는 각자 파일이다. REAL을 쓰려면 google 두 줄과 환경변수 `AVENUE_SOCIAL_GOOGLE_CLIENT_ID`·`AVENUE_SOCIAL_GOOGLE_CLIENT_SECRET`이 필요하다.
  - 키가 없으면 DEV로 쓴다.
  - Google 콘솔이 "테스트" 상태라, 테스트 사용자로 등록한 계정만 로그인된다.
- **바뀐 파일(2차)**

  | 영역 | 파일 | 바꾼 것 |
  |---|---|---|
  | 서버 | `SocialLoginController` | `nonce` 쿼리 파라미터 |
  | 서버 | `SocialLoginService` | `authorizationRedirect(provider, nonce)` 추가(1개짜리 유지), nonce 해시 비교, `social_nonce_missing` |
  | 서버 | `DevSocialStore` | `PendingState(provider, nonceHash)` |
  | 서버 | `AuthRequests.SocialExchange` | `nonce` 추가(기존 생성자 유지), toString 가림 |
  | 프론트 | `socialLoginApi.js` | nonce 만들기·저장, `takeSocialLoginNonce`, 교환 본문 |
  | 프론트 | `SocialCallbackPage.jsx` | 꺼내 지우고 함께 보냄 |
  | 프론트 | `socialLoginConfig.js` | `social_nonce_missing` 문구 |
  | 시험 | `SocialLoginRealModeTest` | +2 |
  | 시험 | `SocialAndMyPageServiceTest` | +1 DEV |
  | 시험 | `UserApiContractTest` | 시작 `?nonce`·교환 `nonce` 전달 |
  | 시험 | `SecurityConfigTest` | 아래 참고 |
  | 문서 | `features.md` N-01-6, `api_spec_a.md`, `api_definition.md`, `backend/README.md` | 2차 내용 |

- **확인함**
  - 백엔드 시험(이름 지정) 125건 모두 통과했다.

    | 시험 | 건수 |
    |---|---|
    | `GoogleOAuthClientTest` | 4 |
    | `SocialLoginRealModeTest` | 10 |
    | `SocialAndMyPageServiceTest` | 17 |
    | `AuthServiceTest` | 55 |
    | `UserApiContractTest` | 17 |
    | `SecurityConfigTest` | 15 |
    | `AvenuePropertiesTest` | 7 |

    - nonce 일치는 성공한다.
    - 다른 nonce는 400이고 Google을 부르지 않으며, 그 state는 맞는 값으로도 다시 못 쓴다.
    - nonce 없음(다른 브라우저)·빈 값은 400이다.
    - 성공한 뒤 재사용은 400이다.
    - 시작에 nonce가 없거나 짧거나 길면 `social_nonce_missing`이다.
    - 로그와 `toString`에 nonce 원문이 없다.
  - `npm run lint` 오류 0, `npm run build` 성공.
  - 헤드리스 mock:
    - Google 첫 로그인 → `/oauth/link`, 연결된 계정 → `/home`.
    - `takeSocialLoginNonce`는 한 번 읽고 지운다(`["n-abc",null,null]`).
    - 콜백이 실패(`access_denied`)한 뒤에도, 교환에 성공한 뒤에도 sessionStorage 값이 비어 있다.
- **SecurityConfigTest 고친 점:** 시험이 각자 `src/main/resources/application.properties`도 읽는다. 사용자 파일이 REAL이면 시작 주소가 키 없음 error로 가서, 1차의 "콜백 `?code=`" 기대가 깨졌다(파일은 열지 않았다). 시작 주소가 토큰 없이 302인지만 보도록 바꿨다.
- **확인 못 함:** 2차 nonce가 붙은 실제 Google 흐름은 사용자가 다시 확인한다.

## 3차 (2026-12-01) — develop 병합·카카오·네이버 추가
- **develop 병합 충돌 해결** (develop f71c8e05를 이 브랜치에 병합하는 중, 병합 커밋은 만들지 않고 스테이징까지만 했다)

  | 파일 | 충돌 | 해결 |
  |---|---|---|
  | `.env.example` | 같은 자리에 FP-291 Google 키 두 줄과 FP-305 검색 서버 줄(`COMPOSE_PROFILES`)이 들어옴 | 둘 다 남김(Google 블록 → 빈 줄 → 검색 서버 블록) |
  | `SocialLoginService.java` | FP-299는 연결 로그 `authLog`와 6인자 생성자(… `AuthEventLog`), FP-291은 제공자 맵과 5·6인자 생성자(… `List<SocialOAuthClient>`) | 필드는 둘 다 남김(`authLog`, `clients`). develop의 6인자 생성자는 그대로 두고, `@Autowired` 7인자 생성자(… `AuthEventLog`, `List<SocialOAuthClient>`)를 만듦. FP-291의 로그 없는 5·6인자 생성자는 연결(`link`)에서 `authLog`가 비어 오류가 나므로 7인자로 합침 |
  | `SocialLoginRealModeTest.java`(충돌 표시는 없었지만 병합 뒤 컴파일 오류) | develop에서 `AuthService` 생성자가 17인자(… `AuthEventLog`)가 됨 | 시험이 `AuthEventLog`를 만들어 `AuthService`·`SocialLoginService`(7인자)에 넘기게 고침 |

  - 그 밖의 파일(develop의 FP-299 인증 로그, FP-305 검색 등)은 자동 병합 그대로다.
  - 병합 직후 시험이 모두 통과했다: `SocialLoginRealModeTest` 10, `SocialAndMyPageServiceTest` 19, `GoogleOAuthClientTest` 4, `AuthServiceTest` 60, `AvenuePropertiesTest` 7.
- **카카오·네이버 추가** — Google과 같은 흐름이다(state 10분·1회용, nonce 해시 바인딩, 502 `SOCIAL_PROVIDER_FAILED`, 관리자 차단, 잠금·탈퇴 처리).
  - **공통:** `OAuthHttpSupport`(새)로 시간 제한(연결 3초·읽기 5초)·502 변환·로그 가림·폼 가림을 세 제공자가 함께 쓴다. `GoogleOAuthClient`는 이 도우미를 쓰게만 바꿨다(공개 상수·로그 문구 그대로).
  - **카카오:**
    - `KakaoOAuthClient`(새). 인증 주소에 scope를 넣지 않는다(동의항목에 없는 값을 요청하면 카카오가 오류를 낸다).
    - 숫자 `id`를 문자열로 저장한다.
    - 닉네임은 `kakao_account.profile.nickname`, 없으면 `properties.nickname`을 쓴다.
    - 이메일은 유효·인증된 주소일 때만 쓴다. 비즈 앱이 아니면 오지 않는다. 이름은 null이다.
  - **네이버:**
    - `NaverOAuthClient`(새). 토큰 요청에 state를 함께 보낸다.
    - 오류도 200 + `error`로 오므로 502로 바꾼다. `resultcode`가 `00`이 아니면 502다.
    - `response.id`·`name`·`email`을 쓴다.
  - **결정(12/01 우찬):**
    - 카카오 닉네임은 가입 화면 **닉네임 칸 초안**으로만 넣고, 이름 칸은 비운다(실명이 아니다).
    - 이메일을 못 받았을 때 안내는 **가입 화면** 이메일 칸 위에 둔다.
  - **응답 필드 추가:** AUTH-04 `profile.nickname`(카카오만 값, Google·네이버·DEV는 null). 기존 필드는 그대로다.
- **바뀐 파일(3차)**

  | 영역 | 파일 | 바꾼 것 |
  |---|---|---|
  | 서버 | `social/OAuthHttpSupport`(새)·`KakaoOAuthClient`(새)·`NaverOAuthClient`(새) | 공통 호출 규칙, 두 제공자 연동 |
  | 서버 | `GoogleOAuthClient` | 공통 도우미 사용(동작·로그 그대로) |
  | 서버 | `SocialOAuthClient`·`SocialUser` | state를 받는 `fetchUser` 기본 메서드, `nickname`(기존 3인자 생성자 유지) |
  | 서버 | `SocialLoginService` | 병합 해결, `keysFor`에 카카오·네이버, state·nickname 전달 |
  | 서버 | `AvenueProperties`·`AuthResponses` | `social.kakao`·`social.naver` 키, `SocialProfile.nickname`(2인자 생성자 유지) |
  | 설정 | `application.properties.example`·`.env.example` | 카카오·네이버 키 네 줄(값 없음)·Redirect URI 안내 / 병합 해결 |
  | 프론트 | `socialLoginConfig.js` | 이메일 없음 안내 문구, 주석 |
  | 프론트 | `SocialLinkPage.jsx`·`SignupPage.jsx` | 닉네임·제공자 넘기기, 닉네임 칸 초안, 이메일 없음 안내(기존 `hint` 클래스) |
  | 프론트 | `socialLoginApi.js`·`SocialCallbackPage.jsx` | 주석 |
  | 프론트 | `mocks/socialLoginMockData.js`·`socialLoginMockHandlers.js` | 처음 연결 프로필을 제공자별로(카카오는 닉네임만) |
  | 시험 | `KakaoOAuthClientTest`(새)·`NaverOAuthClientTest`(새)·`OAuthClientTestSupport`(새) | 아래 |
  | 시험 | `SocialLoginRealModeTest`·`AvenuePropertiesTest`·`UserApiContractTest` | 카카오·네이버 흐름, 기본 키 없음, `profile.nickname` |
  | 문서 | `api_definition.md`·`api_spec_a.md`·`backend/README.md` | 카카오·네이버 설정·Redirect URI·이메일 미제공 한계 |

- **확인함** (바꾼 클래스만, 실제 카카오·네이버 호출 없음 — MockRestServiceServer)

  | 시험 | 건수 | 본 것 |
  |---|---|---|
  | `KakaoOAuthClientTest` (새) | 4 | 인증 주소(scope 없음), 숫자 id → 문자열, 닉네임 두 위치, 유효·인증된 이메일만, 토큰 400·500·시간 초과·access_token 없음·사용자 401·id 없음·숫자 아님·음수·소수 → 502, 로그·오류에 시크릿·code·토큰 없음 |
  | `NaverOAuthClientTest` (새) | 3 | 인증 주소, 토큰 폼에 state, id·name·email, 200 + error·500·시간 초과·access_token 없음·401·resultcode 이상·response 없음·id 없음 → 502, 로그에 비밀값·오류 설명 없음 |
  | `GoogleOAuthClientTest` | 4 | 고치지 않고 통과(공통 도우미로 옮긴 뒤에도 로그 문구 같음) |
  | `SocialLoginRealModeTest` | 14 (새 4) | 카카오 LINK_REQUIRED(닉네임만, `PendingLink("KAKAO","4123456789")`), 네이버 토큰에 state·이름·이메일, 다른 nonce·만료 state는 제공자 호출 없이 400, 카카오 연결 관리자 403·회원 로그인, 키 없는 제공자만 `social_provider_not_configured`, 네이버 오류 502 |
  | `SocialAndMyPageServiceTest` | 19 | DEV 흐름 그대로 |
  | `AvenuePropertiesTest` | 7 | 카카오·네이버 기본 키 없음 |
  | `AuthServiceTest` | 60 | 병합 뒤 그대로 |
  | `SecurityConfigTest`·`UserApiContractTest` (`"-Davenue.auth.email.mode=LOG"`) | 15·17 | 전체 컨텍스트에서 새 빈 연결, 교환 응답 `profile.nickname` |

  - `npm run lint` 오류 0, `npm run build` 성공.
  - 헤드리스 mock(세 버튼):
    - 연결된 계정(`LINKED`)은 Google·카카오·네이버 모두 `/home`으로 간다.
    - 처음 연결(`NEW_ACCOUNT`)은 `/oauth/link`("{제공자} 계정을 처음 연결합니다") → [새로 가입] → `/signup`으로 간다.
    - 가입 화면 미리 채움:
      - 카카오: 이름 빈 값, 닉네임 "카카오테스트", 이메일 빈 값
      - Google·네이버: 이름 "소셜테스트", 이메일 채움, 닉네임 빈 값
    - 가입 3단계(이메일)까지 진행하면 카카오만 "카카오 계정에서는 이메일을 받지 못했어요. 이메일을 직접 입력하고 인증해 주세요."가 보이고, 네이버는 안내가 없다.
- **확인 못 함:**
  - 실제 카카오·네이버 로그인(다음 단계에서 사용자와 확인)
  - 실제 카카오 앱에서 이메일 동의항목이 정말 없는지(비즈 앱 여부)
  - 네이버 개발 중 상태의 멤버 제한
- **다음 사람이 알아야 할 것:**
  - 카카오 Client Secret은 콘솔에서 켜야 한다. 우리 서버는 ID·시크릿이 둘 다 있어야 그 제공자를 쓴다(Google과 같은 규칙).
  - 카카오 가입자는 닉네임을 그대로 쓰면 중복일 수 있어, 닉네임 중복 확인은 지금처럼 거친다.
  - Docker는 각자 `application.properties`(설정 폴더 연결)와 `.env` 환경변수를 읽으므로 docker-compose를 고치지 않았다. 견본의 네 줄을 내 파일에 넣어야 한다.
- **팀 안내**
  - 키가 없는 PC는 바꿀 것이 없다(DEV 그대로). REAL로 바꿔도 키 없는 제공자는 "쓸 수 없음" 안내만 나온다.
  - REAL로 카카오·네이버를 쓰는 PC만 환경변수 4개(`AVENUE_SOCIAL_KAKAO_CLIENT_ID`·`_SECRET`, `AVENUE_SOCIAL_NAVER_CLIENT_ID`·`_SECRET`)를 넣고, `application.properties`에 견본의 네 줄을 더한다.
  - DB 변경은 없다(기존 `USER_SOCIAL_ACCOUNT`).

## develop 2차 병합 (2026-12-01) — FP-295 #224 반영
develop `72f27478`(FP-295 인증 메일)을 병합하는 중이다. 해결 뒤 스테이징까지만 했고, 병합 커밋은 만들지 않았다. FP-295·FP-291 변경은 하나도 지우지 않았다.
- `application.properties.example`(충돌):
  - FP-295 메일 설정 줄을 먼저 둔다(`from-name`·`resend-wait-seconds`·`daily-global-limit`·`spring.mail.properties.mail.smtp.*` 여섯 줄).
  - 그 뒤에 FP-291의 소셜 주석("Google·카카오·네이버")을 둔다.
  - develop 쪽 옛 주석 "REAL(실제 OAuth, 아직 지원하지 않음)"은 FP-291이 고친 같은 줄이라 뺐다.
  - 표시 이름 안내의 `\u0020`은 글자 그대로 남겼다. 공백으로 바뀌지 않게 스크립트로 풀었다.
- `api_definition.md`·`api_spec_a.md` 오류 표(충돌):
  - FP-291 502 `SOCIAL_PROVIDER_FAILED` 행 다음에 FP-295 503 `EMAIL_SEND_FAILED`·`EMAIL_DAILY_LIMIT` 행을 둔다.
  - 두 문서의 행 글자와 순서가 같다(스크립트로 비교).
- `api_spec_a.md` 「최근 변경」(충돌): FP-291 3차·1차 두 줄 다음에 FP-295 보안 보강·FP-295 두 줄을 둔다.
- 자동 병합 파일(충돌 없음):
  - `AvenueProperties.java`·`AvenuePropertiesTest.java`: `email.fromName`·`resendWaitSeconds`·`dailyGlobalLimit`, `social.kakao`·`naver`, 두 쪽 시험이 모두 있다.
  - `backend/README.md`: Gmail SMTP 절과 카카오·네이버 설정 절이 모두 있다.
- AUTH-04 행의 FP-291 3차 메모는 병합 때 바뀌지 않았다. 두 문서의 메모 글자도 같다.
- 병합 뒤 시험(바꾼 클래스와 영향받는 클래스만): 단위 9개 클래스 149건이 통과했다.

  | 시험 | 건수 |
  |---|---|
  | `AvenuePropertiesTest` | 8 |
  | `SocialLoginRealModeTest` | 14 |
  | `KakaoOAuthClientTest` | 4 |
  | `NaverOAuthClientTest` | 3 |
  | `GoogleOAuthClientTest` | 4 |
  | `SocialAndMyPageServiceTest` | 19 |
  | `EmailVerificationServiceTest` | 27 |
  | `SmtpEmailCodeSenderTest` | 7 |
  | `AuthServiceTest` | 63 |

- 서버 전체 시험(`"-Davenue.auth.email.mode=LOG"`): `SecurityConfigTest` 15, `UserApiContractTest` 17, 모두 통과했다.
- 프론트: `npm run lint` 오류 0, `npm run build` 성공했다.
- 충돌 표시는 `git grep`으로 0건이다.

## 리뷰 보강 (2026-12-01) — PR 다시 올리기 전
조장님 리뷰 관점(오류 code별 화면 문구, 경계 사례, 동시성, 남용 방지)으로 다섯 가지를 고쳤다. develop은 이미 반영돼 있어(뒤처진 커밋 0) 이번에는 병합이 없다. DB·팀원 설정 변경도 없다.

| # | 무엇을 | 어떻게 |
|---|---|---|
| 1 | 카카오 닉네임 초안 | 가입 화면이 `filterNickname`(한글·영문·숫자, 7자)을 거친 값을 넣고, 2자 미만이면 비운다. 예: 이모지 → 빼고, 8자 이상 → 7자, 한 글자만 남으면 빈 값 |
| 2 | 연결 409 문구 | 서버 `AuthErrors.SOCIAL_ALREADY_LINKED`·문구 상수(응답은 그대로). 프론트 `SOCIAL_ALREADY_LINKED_MESSAGE`와 `toSocialErrorMessage` 분기 |
| 3 | 가입 중 연결 키 만료 | 연결 키 10분 → 30분. 가입·연결 화면이 "간편 로그인 연결 시간이 지났습니다. 처음부터 다시 시도해 주세요."와 [로그인 화면으로 돌아가기] 링크를 보여 준다. 화면을 옮기지 않아 입력값이 남는다 |
| 4 | 소셜 가입 동시 연결 | `AuthService` 가입의 `insertLink` `DuplicateKeyException` → 409 `SOCIAL_ALREADY_LINKED`. 트랜잭션 안이라 가입 전체가 되돌아간다 |
| 1-2 | 닉네임 칸 "입력함" 표시(후속) | 거른 초안이 비어 있지 않으면 닉네임 칸을 처음부터 입력함으로 두어 [가입하기] 전에도 형식 오류를 보여 준다(걸러서 빈 값이면 그대로). [중복 확인]·일반 가입은 같다. `features.md` N-01-6 구현 현황을 세 제공자 기준으로 고치고, N-02-1에 한 줄을 더했다 |
| 5 | 시작 주소 남용 방지 | `ClientRateLimiter.Rule.SOCIAL_START`(같은 IP 1분 30회)와 `tryHit`을 추가했다. 넘으면 state·코드 없이 콜백 `?error=social_busy`(302)로 보낸다. DEV·REAL 같다 |

- **바뀐 파일**

  | 영역 | 파일 |
  |---|---|
  | 서버 | `AuthErrors`, `AuthService`, `social/SocialLoginService`(`busyRedirect`, `alreadyLinked` 위임), `social/DevSocialStore`(30분), `ClientRateLimiter`, `controller/SocialLoginController` |
  | 시험 | `AuthServiceTest`, `SocialLoginRealModeTest`, `ClientRateLimiterTest`, `UserApiContractTest` |
  | 프론트 | `socialLoginConfig.js`, `pages/SignupPage.jsx`, `pages/SocialLinkPage.jsx` |
  | mock | `socialLoginMockData.js`(`kakaoNickname`, `alreadyLinked`, `MOCK_KAKAO_NICKNAME_CASES`), `socialLoginMockHandlers.js`, `authMockHandlers.js`(가입 400에 `SOCIAL_LINK_EXPIRED` code, 409 흉내) |
  | 문서 | `api_definition.md`·`api_spec_a.md`(두 문서 같은 문장): AUTH-06 연결 키 30분·409, 시작 주소 제한, 409 행 |

- **오류 code → 화면 문구**

  | 화면 | code | 화면 문구 |
  |---|---|---|
  | 콜백(AUTH-04) | 400 `INVALID_SOCIAL_STATE` | 간편 로그인 요청이 만료되었습니다. 처음부터 다시 시도해 주세요. |
  | 콜백 | 502 `SOCIAL_PROVIDER_FAILED` | 간편 로그인에 실패했습니다. 다시 시도해 주세요. |
  | 콜백 | 400 `SOCIAL_PROVIDER_NOT_CONFIGURED` | 지금은 이 간편 로그인을 쓸 수 없습니다. 다른 방법으로 로그인해 주세요. |
  | 콜백 | 400 `INVALID_SOCIAL_CODE` | 소셜 로그인을 완료하지 못했습니다. 다시 시도해 주세요.(일반 실패 문구) |
  | 콜백·연결 | 403 `SOCIAL_ADMIN_NOT_ALLOWED` | 관리자 계정은 소셜 로그인을 쓸 수 없습니다. |
  | 콜백·연결 | 423 `ACCOUNT_LOCKED`·`ADMIN_ACCOUNT_LOCKED`·`ACCOUNT_LOCKED_BY_ADMIN` | 로그인 화면과 같은 잠금 문구 3종 |
  | 콜백·연결 | 429 | 서버 문구 그대로(남은 분 포함) |
  | 연결(AUTH-05)·가입(AUTH-06) | 400 `SOCIAL_LINK_EXPIRED` | 🆕 간편 로그인 연결 시간이 지났습니다. 처음부터 다시 시도해 주세요. + 로그인 링크 |
  | 연결·가입 | 409 `SOCIAL_ALREADY_LINKED` | 🆕 이미 다른 계정과 연결된 간편 로그인이거나, 이 계정에 같은 간편 로그인이 연결돼 있습니다. + 로그인 링크 |
  | 연결 | 401 `LOGIN_FAILED` | 아이디 또는 비밀번호가 맞지 않습니다. |
  | 시작 주소 콜백 `error` | `social_busy`(🆕 IP 제한 포함) | 간편 로그인에 실패했습니다. 다시 시도해 주세요. |

- **시험**
  - 단위 7개 클래스 117건이 통과했다.

    | 시험 | 건수 |
    |---|---|
    | `AuthServiceTest` | 64 (새 1) |
    | `SocialLoginRealModeTest` | 16 (새 2) |
    | `ClientRateLimiterTest` | 7 (새 1) |
    | `SocialAndMyPageServiceTest` | 19 |
    | `KakaoOAuthClientTest` | 4 |
    | `NaverOAuthClientTest` | 3 |
    | `GoogleOAuthClientTest` | 4 |

    - `AuthServiceTest`: `insertLink` 중복 → 409이고, 트랜잭션 rollback이 불리며 commit은 없다. 환영 알림·가입 로그는 없고, 연결 키는 남는다.
    - `SocialLoginRealModeTest`: 연결 키가 29분 59초에는 있고 30분에 만료된다. busy 주소도 본다.
    - `ClientRateLimiterTest`: 30회까지 true, 31회째 false, 다른 IP·1분 뒤는 다시 true다.
  - 서버 전체(`"-Davenue.auth.email.mode=LOG"`): `SecurityConfigTest` 15, `UserApiContractTest` 18(새 1: 31번째 시작은 `social_busy`로 302, 서비스는 30번만 부름)이 통과했다.
  - 프론트: `npm run lint` 오류 0, `npm run build` 성공.
  - 헤드리스 mock
    - 카카오 닉네임 초안: 기본 '카카오테스트', 이모지 → '행운카카오', 8자 초과 → '카카오톡닉네임', '🍀가!' → 빈 값이다.
    - 연결 409: 연결 문구와 로그인 링크가 나온다.
    - 가입 마지막 단계(5/5)에서 연결 키를 지우면 만료 안내와 로그인 링크가 나온다. 409 흉내도 같다. 두 경우 모두 이름·닉네임·이메일·아이디·비밀번호가 그대로 남는다.
- **남은 한계**
  - 시작 주소 제한은 서버 메모리 IP 기준이다. 서버를 다시 켜면 초기화되고, 서버가 여러 대면 대마다 따로 센다(기존 `ClientRateLimiter`와 같다). Docker Desktop은 모든 사용자가 같은 IP로 보일 수 있다(FP-295 보고와 같은 11/30 nginx 결정).
  - 연결 키를 30분으로 늘린 만큼 가로챈 키를 쓸 수 있는 시간도 길어진다. 다만 키만으로는 로그인되지 않는다. 기존 계정 연결은 비밀번호가 필요하고, 가입은 휴대폰·이메일 인증이 필요하다.

## 검수
> 검수 담당: 문서 담당자 · 형상 관리자 · 조장 (`README.md` 참고)

| 이름 | 역할 | 날짜 | 의견 |
|------|------|------|------|
| | | | |
