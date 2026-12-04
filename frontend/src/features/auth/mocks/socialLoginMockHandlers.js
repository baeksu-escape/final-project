import { ApiError } from '../../../common/api/ApiError.js'
import { ROLES } from '../../../common/config/roles.js'
import { registerMockHandlers } from '../../../common/mocks/mockHandlers.js'
import { toMockToken } from '../../../common/mocks/mockUsers.js'
import { ACCOUNT_LOCKED_BY_ADMIN_MESSAGE, ACCOUNT_LOCKED_MESSAGE, AUTH_ERROR_CODES } from '../authConstants.js'
import {
  SOCIAL_ADMIN_BLOCKED_MESSAGE,
  SOCIAL_ALREADY_LINKED_MESSAGE,
  SOCIAL_CANCEL_ERROR,
  SOCIAL_ERROR_CODES,
  SOCIAL_EXCHANGE_RESULTS,
  SOCIAL_PATHS,
} from '../socialLoginConfig.js'
import { addMockAuthLog, authenticateMockAccount, findMockAccountByUserId, lockedAccountError, maskLogLoginId } from './authMockHandlers.js'
import { countMockFailures } from './authMockRateLimits.js'
import { MOCK_SOCIAL_PROFILE, MOCK_SOCIAL_PROFILES, mockLinkKeyProviders, mockLinkKeys, mockSocialLinks, mockSocialSettings } from './socialLoginMockData.js'

// 내준 일회용 코드 → 제공자 key. 교환하면 지운다.
const issuedCodes = new Map()
let sequence = 0

// N-01-6 관리자 차단·잠금 오류를 만든다. 교환과 연결이 같은 응답을 쓴다.
const adminBlockedError = () => new ApiError(403, SOCIAL_ADMIN_BLOCKED_MESSAGE, { code: SOCIAL_ERROR_CODES.ADMIN_NOT_ALLOWED })
const lockedError = () => new ApiError(423, ACCOUNT_LOCKED_MESSAGE, { code: AUTH_ERROR_CODES.ACCOUNT_LOCKED })
// FP-297 관리자가 잠근 회원(서버 AuthErrors.accountLockedByAdmin과 같은 응답).
const lockedByAdminError = () => new ApiError(423, ACCOUNT_LOCKED_BY_ADMIN_MESSAGE, { code: AUTH_ERROR_CODES.ACCOUNT_LOCKED_BY_ADMIN })

// 계정으로 로그인 응답을 만든다.
function toLoginResponse(account) {
  return { accessToken: toMockToken(account.user.userId), user: structuredClone(account.user) }
}

// N-01-6 b '처음 연결' 응답 — 임시 연결 키를 내주고 기존 계정 연결 또는 새 가입으로 보낸다.
function linkRequiredResponse(provider) {
  sequence += 1
  const linkKey = `mock-link-${sequence}`
  mockLinkKeys.add(linkKey)
  mockLinkKeyProviders.set(linkKey, String(provider).toUpperCase())
  // FP-291 제공자별 프로필(카카오는 이메일 없이 닉네임만). 모르는 제공자는 예전 공통 프로필.
  const profile = { ...(MOCK_SOCIAL_PROFILES[provider] ?? MOCK_SOCIAL_PROFILE) }
  // FP-291 리뷰: 카카오 닉네임을 바꿔 규칙 밖 사례(이모지·8자 초과 등)를 확인한다.
  if (provider === 'kakao' && mockSocialSettings.kakaoNickname !== undefined) profile.nickname = mockSocialSettings.kakaoNickname
  return { result: SOCIAL_EXCHANGE_RESULTS.LINK_REQUIRED, linkKey, provider, profile }
}

// FP-291 리뷰: 서버 AuthErrors.socialAlreadyLinked와 같은 409.
export const alreadyLinkedError = () => new ApiError(409, SOCIAL_ALREADY_LINKED_MESSAGE, { code: SOCIAL_ERROR_CODES.ALREADY_LINKED })

// N-01-6 백엔드 대신 콜백 주소를 만든다 — 취소·오류 시나리오는 error를, 나머지는 일회용 코드를 싣는다.
export function createMockCallbackUrl(providerKey) {
  if (mockSocialSettings.scenario === 'FAILED') return `${SOCIAL_PATHS.CALLBACK}?error=${SOCIAL_CANCEL_ERROR}`
  sequence += 1
  const code = `mock-code-${sequence}`
  issuedCodes.set(code, providerKey)
  return `${SOCIAL_PATHS.CALLBACK}?code=${code}`
}

registerMockHandlers({
  // N-01-6 일회용 코드 교환 — 코드는 한 번만 쓸 수 있고, 결과는 mockSocialSettings.scenario로 정한다.
  'POST /api/auth/social/exchange': ({ body }) => {
    const provider = issuedCodes.get(body?.code)
    if (!provider) throw new ApiError(400, '소셜 로그인 코드를 확인할 수 없습니다.', { code: SOCIAL_ERROR_CODES.INVALID_CODE })
    issuedCodes.delete(body.code)

    switch (mockSocialSettings.scenario) {
      case 'NEW_ACCOUNT':
        return linkRequiredResponse(provider)
      case 'ADMIN':
        throw adminBlockedError()
      case 'LOCKED':
        throw lockedError()
      case 'LOCKED_BY_ADMIN':
        throw lockedByAdminError()
      default: {
        // a 연결된 계정 — 이 제공자의 연결 기록으로 계정을 찾는다. 탈퇴로 기록이 지워졌거나 계정이 없으면 '처음 연결' 흐름으로 보낸다(N-04-7).
        const account = findMockAccountByUserId(mockSocialLinks.get(provider))
        if (!account) return linkRequiredResponse(provider)
        // FP-297 잠긴 계정은 잠금 종류별 안내(서버 SocialLoginService와 같은 AuthErrors.lockedFor 규칙)
        if (account.locked) throw lockedAccountError(account)
        return { result: SOCIAL_EXCHANGE_RESULTS.LINKED, ...toLoginResponse(account) }
      }
    }
  },

  // N-01-6 기존 계정에 연결 — 아이디·비밀번호는 일반 로그인과 같은 규칙(authenticateMockAccount: 실패 횟수·5분 제한·10회 잠금)으로 본다(FP-258).
  'POST /api/auth/social/link': ({ body }) => {
    if (!mockLinkKeys.has(body?.linkKey)) {
      throw new ApiError(400, '소셜 로그인을 처음부터 다시 진행해 주세요.', { code: SOCIAL_ERROR_CODES.LINK_EXPIRED })
    }
    // FP-258 로그인과 같은 접속지별 실패 제한을 함께 센다.
    const account = countMockFailures(() => authenticateMockAccount(body.loginId, body.password))
    if (account.user.role === ROLES.ADMIN) throw adminBlockedError()
    // FP-291 리뷰: 서버처럼 아이디·비밀번호 확인 뒤 연결을 저장할 때 409(mockSocialSettings.alreadyLinked).
    if (mockSocialSettings.alreadyLinked) throw alreadyLinkedError()
    account.loginFailCount = 0
    account.lastLoginFailureAt = null
    // FP-299 N-28-1 서버 SocialLoginService.link와 같은 연결 로그(제공자·가린 아이디)
    addMockAuthLog('AUTH', 'auth-service', `간편 로그인 연결 (${mockLinkKeyProviders.get(body.linkKey)}, ${maskLogLoginId(account.loginId)})`)
    mockLinkKeys.delete(body.linkKey)
    mockLinkKeyProviders.delete(body.linkKey)
    return toLoginResponse(account)
  },
})
