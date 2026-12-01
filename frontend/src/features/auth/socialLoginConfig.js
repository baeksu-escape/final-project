import { ACCOUNT_LOCKED_BY_ADMIN_MESSAGE, ACCOUNT_LOCKED_MESSAGE, ADMIN_ACCOUNT_LOCKED_MESSAGE, AUTH_ERROR_CODES } from './authConstants.js'

// N-01-6 소셜 로그인 설정 — 제공자를 빼거나 더할 때, 백엔드 경로가 정해질 때 이 파일만 고친다.

// 로그인 화면에 버튼으로 보여 줄 제공자. key는 시작 주소에 들어간다.
export const SOCIAL_PROVIDERS = Object.freeze([
  { key: 'google', name: 'Google' },
  { key: 'kakao', name: '카카오' },
  { key: 'naver', name: '네이버' },
])

// N-01-6 프론트 화면 경로. CALLBACK은 백엔드가 인증을 마치고 돌려보낼 주소다.
// FP-291 REAL 모드에서는 제공자(Google·카카오·네이버)가 이 주소로 돌려보낸다(백엔드 avenue.auth.social.callback-url·각 콘솔에 등록한 Redirect URI와 같아야 한다).
export const SOCIAL_PATHS = Object.freeze({
  CALLBACK: '/oauth/callback',
  LINK: '/oauth/link',
})

// N-01-6 백엔드 경로(API_BASE_URL 뒤에 붙는다). 백엔드 SocialLoginController·API 명세 AUTH-04·05와 같다(FP-291 확인).
export const SOCIAL_API = Object.freeze({
  authorizationPath: (providerKey) => `/oauth2/authorization/${providerKey}`,
  EXCHANGE: '/api/auth/social/exchange',
  LINK: '/api/auth/social/link',
})

// 교환 API 성공 응답의 result 값.
export const SOCIAL_EXCHANGE_RESULTS = Object.freeze({
  LINKED: 'LINKED',
  LINK_REQUIRED: 'LINK_REQUIRED',
})

// 서버가 소셜 로그인 오류 종류를 알려 줄 때 쓰는 코드(error.data.code).
export const SOCIAL_ERROR_CODES = Object.freeze({
  ADMIN_NOT_ALLOWED: 'SOCIAL_ADMIN_NOT_ALLOWED',
  INVALID_CODE: 'INVALID_SOCIAL_CODE',
  LINK_EXPIRED: 'SOCIAL_LINK_EXPIRED',
  // FP-291 REAL 모드: state가 없음·틀림·재사용·만료(400) / 제공자(Google·카카오·네이버) 호출 실패·시간 초과(502) / 그 제공자 키 없음(400)
  INVALID_STATE: 'INVALID_SOCIAL_STATE',
  PROVIDER_FAILED: 'SOCIAL_PROVIDER_FAILED',
  PROVIDER_NOT_CONFIGURED: 'SOCIAL_PROVIDER_NOT_CONFIGURED',
  // FP-291 리뷰: 이미 연결된 간편 로그인(409) — 기존 계정 연결(AUTH-05), 가입 중 같은 소셜 계정이 먼저 연결됨(AUTH-06)
  ALREADY_LINKED: 'SOCIAL_ALREADY_LINKED',
})

// 사용자가 제공자 화면에서 취소했을 때 콜백 주소의 error 값.
export const SOCIAL_CANCEL_ERROR = 'access_denied'

// FP-291 백엔드 시작 주소가 콜백에 붙이는 error 값 — 키 없는 제공자·state가 너무 많이 쌓임·REAL 미지원(예전 값)·시작 때 브라우저 nonce 없음.
export const SOCIAL_CALLBACK_ERRORS = Object.freeze({
  PROVIDER_NOT_CONFIGURED: 'social_provider_not_configured',
  BUSY: 'social_busy',
  MODE_NOT_SUPPORTED: 'social_mode_not_supported',
  NONCE_MISSING: 'social_nonce_missing',
})

export const SOCIAL_ADMIN_BLOCKED_MESSAGE = '관리자 계정은 소셜 로그인을 쓸 수 없습니다.'
export const SOCIAL_CANCELLED_MESSAGE = '소셜 로그인을 취소했습니다.'
export const SOCIAL_FAILED_MESSAGE = '소셜 로그인을 완료하지 못했습니다. 다시 시도해 주세요.'
// FP-291 REAL 모드 안내
export const SOCIAL_PROVIDER_FAILED_MESSAGE = '간편 로그인에 실패했습니다. 다시 시도해 주세요.'
export const SOCIAL_STATE_EXPIRED_MESSAGE = '간편 로그인 요청이 만료되었습니다. 처음부터 다시 시도해 주세요.'
export const SOCIAL_NOT_CONFIGURED_MESSAGE = '지금은 이 간편 로그인을 쓸 수 없습니다. 다른 방법으로 로그인해 주세요.'
// FP-291 리뷰: 연결 409(서버 AuthErrors.SOCIAL_ALREADY_LINKED_MESSAGE와 같은 문장)와 연결 키(30분) 만료 안내.
export const SOCIAL_ALREADY_LINKED_MESSAGE = '이미 다른 계정과 연결된 간편 로그인이거나, 이 계정에 같은 간편 로그인이 연결돼 있습니다.'
export const SOCIAL_LINK_EXPIRED_MESSAGE = '간편 로그인 연결 시간이 지났습니다. 처음부터 다시 시도해 주세요.'
// FP-291 리뷰: 연결·가입 화면에서 로그인 화면으로 돌아가는 길을 함께 보여 줄 오류(처음부터 다시 해야 하거나 이미 연결된 경우).
export const SOCIAL_RESTART_ERROR_CODES = Object.freeze([SOCIAL_ERROR_CODES.LINK_EXPIRED, SOCIAL_ERROR_CODES.ALREADY_LINKED])

// FP-291 제공자가 이메일을 주지 않았을 때(카카오는 비즈 앱이 아니면 이메일을 주지 않는다) 가입 화면 이메일 칸 위 안내.
export function socialEmailMissingMessage(providerKey) {
  const name = SOCIAL_PROVIDERS.find((provider) => provider.key === providerKey)?.name ?? '소셜'
  return `${name} 계정에서는 이메일을 받지 못했어요. 이메일을 직접 입력하고 인증해 주세요.`
}

// FP-291 콜백 주소에 code 없이 error만 왔을 때의 문구 — 취소, 서버 설정 문제, 그 밖(제공자 오류 등).
export function toSocialCallbackErrorMessage(errorValue) {
  if (errorValue === SOCIAL_CANCEL_ERROR) return SOCIAL_CANCELLED_MESSAGE
  if (errorValue === SOCIAL_CALLBACK_ERRORS.PROVIDER_NOT_CONFIGURED || errorValue === SOCIAL_CALLBACK_ERRORS.MODE_NOT_SUPPORTED) {
    return SOCIAL_NOT_CONFIGURED_MESSAGE
  }
  if (errorValue === SOCIAL_CALLBACK_ERRORS.BUSY) return SOCIAL_PROVIDER_FAILED_MESSAGE
  if (errorValue === SOCIAL_CALLBACK_ERRORS.NONCE_MISSING) return SOCIAL_STATE_EXPIRED_MESSAGE
  return SOCIAL_FAILED_MESSAGE
}

// N-01-6 소셜 로그인 실패 응답을 화면 문구로 바꾼다. 알 수 없는 오류는 fallback 문구를 쓴다.
export function toSocialErrorMessage(error, fallback) {
  const code = error?.data?.code
  if (code === SOCIAL_ERROR_CODES.ADMIN_NOT_ALLOWED) return SOCIAL_ADMIN_BLOCKED_MESSAGE
  if (code === AUTH_ERROR_CODES.ACCOUNT_LOCKED) return ACCOUNT_LOCKED_MESSAGE
  if (code === AUTH_ERROR_CODES.ADMIN_ACCOUNT_LOCKED) return ADMIN_ACCOUNT_LOCKED_MESSAGE
  // FP-297 관리자가 잠근 회원(423 ACCOUNT_LOCKED_BY_ADMIN) — 콜백·계정 연결 화면 모두 관리자 문의 안내(PR #205 검수).
  if (code === AUTH_ERROR_CODES.ACCOUNT_LOCKED_BY_ADMIN) return ACCOUNT_LOCKED_BY_ADMIN_MESSAGE
  // FP-258 계정 연결도 로그인처럼 5회째 실패부터 5분 제한(429) — 남은 분이 담긴 서버 문구를 그대로 보여 준다.
  if (error?.status === 429) return error.message
  // FP-291 리뷰: 연결 키 만료는 일반 실패 문구 대신 "연결 시간이 지났다"고 알린다. 이미 연결된 간편 로그인(409)도 따로 알린다.
  if (code === SOCIAL_ERROR_CODES.LINK_EXPIRED) return SOCIAL_LINK_EXPIRED_MESSAGE
  if (code === SOCIAL_ERROR_CODES.ALREADY_LINKED) return SOCIAL_ALREADY_LINKED_MESSAGE
  if (code === SOCIAL_ERROR_CODES.PROVIDER_FAILED) return SOCIAL_PROVIDER_FAILED_MESSAGE
  if (code === SOCIAL_ERROR_CODES.INVALID_STATE) return SOCIAL_STATE_EXPIRED_MESSAGE
  if (code === SOCIAL_ERROR_CODES.PROVIDER_NOT_CONFIGURED) return SOCIAL_NOT_CONFIGURED_MESSAGE
  if (error?.status === 0) return error.message
  return fallback
}
