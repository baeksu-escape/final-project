import { apiPost } from '../../../common/api/client.js'
import { API_BASE_URL, USE_MOCK } from '../../../common/config/env.js'
// mock 모드에서 쓸 응답을 등록한다(VITE_USE_MOCK=false면 등록돼도 쓰이지 않는다).
import { createMockCallbackUrl } from '../mocks/socialLoginMockHandlers.js'
import { SOCIAL_API } from '../socialLoginConfig.js'

// FP-291 로그인 CSRF 막기 — 간편 로그인을 시작한 브라우저 탭에만 두는 일회용 값의 sessionStorage 키.
const SOCIAL_NONCE_KEY = 'avenue.socialLoginNonce'

// 32바이트 무작위 값을 Base64URL(43자)로 만든다.
function createNonce() {
  const bytes = crypto.getRandomValues(new Uint8Array(32))
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}

// FP-291 시작할 때 둔 nonce를 꺼내고 바로 지운다(한 번만 사용). 없거나 저장소를 못 쓰면 null.
export function takeSocialLoginNonce() {
  try {
    const nonce = sessionStorage.getItem(SOCIAL_NONCE_KEY)
    sessionStorage.removeItem(SOCIAL_NONCE_KEY)
    return nonce
  } catch {
    return null
  }
}

// N-01-6 소셜 로그인 시작 — 실제 모드는 백엔드 시작 주소로 이동하고, mock 모드는 백엔드 없이 콜백 화면으로 바로 이동한다.
// FP-291 실제 모드는 nonce를 만들어 sessionStorage에 두고 시작 주소에 붙인다. 서버(REAL)는 그 해시를 state와 묶어,
//   이 브라우저가 아닌 곳에서 연 콜백은 교환하지 않는다. DEV 서버는 이 값을 보지 않는다.
export function startSocialLogin(providerKey, navigate) {
  if (USE_MOCK) {
    navigate(createMockCallbackUrl(providerKey))
    return
  }
  const nonce = createNonce()
  try {
    sessionStorage.setItem(SOCIAL_NONCE_KEY, nonce)
  } catch {
    // 저장소를 못 쓰면 교환 때 값이 없어 REAL에서는 "처음부터 다시" 안내가 나온다.
  }
  window.location.assign(`${API_BASE_URL}${SOCIAL_API.authorizationPath(providerKey)}?nonce=${encodeURIComponent(nonce)}`)
}

// N-01-6 일회용 코드 교환 — { code, state, nonce } → { result: 'LINKED', accessToken, user } | { result: 'LINK_REQUIRED', linkKey, provider, profile: { name, email, nickname } }
// FP-291 profile.nickname은 실명 대신 닉네임만 주는 제공자(카카오)의 값이고, 카카오는 email이 보통 null이다.
// FP-291 state는 REAL 모드(실제 Google·카카오·네이버)에서 제공자가 콜백에 돌려준 값, nonce는 시작한 브라우저가 둔 값이다. 없는 값은 보내지 않는다(DEV·mock).
export function exchangeSocialCode(code, state, nonce) {
  const body = { code }
  if (state) body.state = state
  if (nonce) body.nonce = nonce
  return apiPost(SOCIAL_API.EXCHANGE, body)
}

// N-01-6 기존 계정에 연결 — { linkKey, loginId, password } → { accessToken, user }
export function linkSocialAccount(payload) {
  return apiPost(SOCIAL_API.LINK, payload)
}
