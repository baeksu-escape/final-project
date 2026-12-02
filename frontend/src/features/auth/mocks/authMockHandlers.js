import { ApiError } from '../../../common/api/ApiError.js'
import { registerMockHandlers } from '../../../common/mocks/mockHandlers.js'
import { MOCK_USERS, toMockToken } from '../../../common/mocks/mockUsers.js'
import { ROLES } from '../../../common/config/roles.js'
import {
  ACCOUNT_LOCKED_BY_ADMIN_MESSAGE,
  ACCOUNT_LOCKED_MESSAGE,
  ADMIN_ACCOUNT_LOCKED_MESSAGE,
  AUTH_ERROR_CODES,
  EMAIL_PURPOSES,
  EMAIL_RESEND_WAIT_SECONDS,
  EMAIL_SEND_FAILED_MESSAGE,
  FIND_ID_METHODS,
  LOCK_TYPES,
  LOGIN_ADMIN_BLOCK_MINUTES,
  LOGIN_FAILED_MESSAGE,
  LOGIN_MAX_FAILURES,
  LOGIN_TEMP_BLOCK_FAILURES,
  LOGIN_TEMP_BLOCK_MINUTES,
  PHONE_PURPOSES,
  SAME_PASSWORD_MESSAGE,
  loginTemporarilyBlockedMessage,
} from '../authConstants.js'
import {
  SIGNUP_PENDING_MESSAGES,
  isBasicEmail,
  isValidEmail,
  isValidPassword,
  isValidPhone,
  normalizeEmail,
  normalizeLoginId,
  normalizePhone,
  validateBirthYear,
  validateFindName,
  validateLoginId,
  validateName,
  validateNickname,
} from '../validation.js'
import {
  DEMO_ACCOUNT_CONTACTS,
  LOCKED_DEMO_ACCOUNT,
  MOCK_EMAIL_CODE,
  MOCK_EMAIL_CODE_TTL_SECONDS,
  MOCK_PHONE_CODE,
  MOCK_PHONE_CODE_TTL_SECONDS,
} from './authMockData.js'
import { countMockDailySend, countMockFailures, hitMockRate } from './authMockRateLimits.js'
import { mockLinkKeyProviders, mockLinkKeys, mockSocialSettings } from './socialLoginMockData.js'
import { SOCIAL_ALREADY_LINKED_MESSAGE, SOCIAL_ERROR_CODES } from '../socialLoginConfig.js'
import { maskLogLoginId } from '../../admin/mocks/adminMockMasking.js'
import { startAdminLoginChallenge } from '../../admin/mocks/adminLoginChallenges.js'

// N-01~N-03 mock 계정 목록 — 메모리에만 있어 새로고침하면 가입자는 사라진다. password가 null이면 비밀번호를 비교하지 않는다(데모 계정).
const accounts = [
  ...MOCK_USERS.map(({ loginId, user }) => ({ loginId, password: null, locked: false, lockType: null, ...DEMO_ACCOUNT_CONTACTS[loginId], user: { ...user } })),
  { ...LOCKED_DEMO_ACCOUNT, password: null, user: { ...LOCKED_DEMO_ACCOUNT.user } },
]
const sentCodes = new Map() // '목적:이메일' → 만료 시각
const lastEmailSends = new Map() // FP-295 이메일 → 마지막으로 보낸 시각(목적 무관, 재요청 대기용)
const verifications = new Map() // 인증 토큰 → { purpose, email, loginId }
const sentPhoneCodes = new Map() // '목적:휴대폰(숫자만)' → 만료 시각
const phoneVerifications = new Map() // 휴대폰 인증 토큰 → { purpose, phone }
let sequence = 0

// FP-299 N-28-1 인증·회원 mock 시스템 로그 — 서버(AuthEventLog)와 같은 구분·글을 낸다. 관리자 mock(adminMockShared)이 받아 시스템 로그 탭에 쌓는다.
// 관리자 mock이 이 파일을 이미 가져오므로, 거꾸로 가져오지 않고 받는 쪽이 onMockAuthLog로 등록한다(가져오기 순환을 피함).
const authLogListeners = []
export function onMockAuthLog(listener) {
  authLogListeners.push(listener)
}
export function addMockAuthLog(type, source, message) {
  authLogListeners.forEach((listener) => listener(type, source, message))
}
export { maskLogLoginId }
// 로그에 쓰는 인증 목적 이름(서버 EmailVerificationService.purposeLabel과 같음).
const PURPOSE_LOG_LABELS = Object.freeze({
  [EMAIL_PURPOSES.SIGNUP]: '가입',
  [EMAIL_PURPOSES.FIND_ID]: '아이디 찾기',
  [EMAIL_PURPOSES.RESET_PASSWORD]: '비밀번호 찾기',
  [EMAIL_PURPOSES.CHANGE_EMAIL]: '이메일 변경',
})

// 칸 하나의 400 오류(서버와 같은 모양: data.fieldErrors [{ field, message }]).
function fieldError(field, message) {
  return new ApiError(400, message, { fieldErrors: [{ field, message }] })
}

// FP-258 이름 형식(가입과 같은 validateName)이 틀리면 400 name 칸(서버 AuthErrors.requireValidName과 같음).
function assertName(name) {
  const nameError = validateName(name)
  if (nameError) throw fieldError('name', nameError)
}

// FP-297 찾기·재설정 이름 — 가입 형식은 보지 않고 빈 값·최대 길이만 400 name 칸(서버 AuthErrors.requireFindName과 같음).
function assertFindName(name) {
  const nameError = validateFindName(name)
  if (nameError) throw fieldError('name', nameError)
}

// FP-297 관리자가 잠근 회원(423 ACCOUNT_LOCKED_BY_ADMIN, 서버 AuthErrors.accountLockedByAdmin과 같음). 재설정으로 풀 수 없다.
function lockedByAdminError() {
  return new ApiError(423, ACCOUNT_LOCKED_BY_ADMIN_MESSAGE, { code: AUTH_ERROR_CODES.ACCOUNT_LOCKED_BY_ADMIN })
}

function isLockedByAdmin(account) {
  return account.locked && account.lockType === LOCK_TYPES.ADMIN
}

// 이메일 인증 토큰이 없거나 맞지 않을 때(400, 서버 EmailVerificationService.verificationRequired와 같은 code).
function emailVerificationRequired() {
  return new ApiError(400, '이메일 인증을 다시 진행해 주세요.', { code: AUTH_ERROR_CODES.EMAIL_VERIFICATION_REQUIRED })
}

function duplicateEmailError() {
  return new ApiError(409, '이미 가입된 이메일입니다.', { code: AUTH_ERROR_CODES.DUPLICATE_EMAIL })
}

// 휴대폰 인증 토큰이 목적·번호와 맞는지 확인한다. 틀리면 휴대폰 칸 오류. 맞으면 부르는 쪽이 가입을 마친 뒤 지운다(한 번만 사용).
function assertPhoneVerification(token, { purpose, phone }) {
  const saved = phoneVerifications.get(token)
  if (!saved || saved.purpose !== purpose || saved.phone !== phone) throw fieldError('phone', SIGNUP_PENDING_MESSAGES.phone)
}

// 아이디·비밀번호 찾기에서 계정이 없을 때 쓰는 문구. 어느 항목이 틀렸는지는 알려 주지 않는다.
const NO_MATCH_MESSAGE = '입력한 정보와 일치하는 계정이 없습니다.'

// N-04-7 탈퇴 계정 상태 값(DDL v0.3.2 APP_USER.ACCOUNT_STATUS_CODE)과, 탈퇴 계정 토큰으로 부를 때의 401 코드.
const WITHDRAWN_STATUS = 'WITHDRAWN'
const UNAUTHORIZED_CODE = 'UNAUTHORIZED'

// 탈퇴한 계정인지 본다. 탈퇴해도 계정 행은 남으므로(W1) 로그인·토큰 확인·소셜 연결에서 따로 걸러 낸다.
function isWithdrawn(account) {
  return account.accountStatus === WITHDRAWN_STATUS
}

// 토큰으로 계정을 찾는다. 없거나 탈퇴한 계정이면 401 { code: 'UNAUTHORIZED' }(client.js가 받아서 로그아웃시킨다).
// N-04 마이페이지·N-05 데이터 입력 등 /api/members/me/** mock도 이 함수를 거친다.
export function requireAccountByToken(token) {
  const account = accounts.find((item) => !isWithdrawn(item) && toMockToken(item.user.userId) === token)
  if (!account) throw new ApiError(401, '로그인이 필요합니다.', { code: UNAUTHORIZED_CODE })
  return account
}

// N-01-6 소셜 로그인 mock이 아이디로 계정을 찾을 때 쓴다. 없거나 탈퇴한 계정이면 undefined.
export function findMockAccount(loginId) {
  return accounts.find((item) => !isWithdrawn(item) && item.loginId === loginId)
}

// N-01-6 소셜 연결 기록(제공자 → userId)으로 계정을 찾을 때 쓴다. 없거나 탈퇴한 계정이면 undefined.
export function findMockAccountByUserId(userId) {
  return accounts.find((item) => !isWithdrawn(item) && item.user.userId === userId)
}

// FP-80 관리자 계정 관리 mock(ADM-05~08)이 전체 계정(탈퇴 포함)을 볼 때 쓴다. 잠금처럼 값을 바꾸면 로그인 mock에도 그대로 반영된다.
export function listMockAccounts() {
  return accounts
}

// FP-80 관리자 계정 추가(ADM-07)·관리자 mock 시연 계정이 새 계정을 넣을 때 쓴다. userId는 여기서 정하고, 넣은 계정을 돌려준다.
export function addMockAccount({ user, ...rest }) {
  const account = { locked: false, ...rest, user: { ...user, userId: createMockUserId(rest.loginId) } }
  accounts.push(account)
  return account
}

// N-04-3 이메일 변경 mock이 다른 계정이 이미 쓰는 이메일인지 볼 때 쓴다.
export function isMockEmailInUse(email) {
  return accounts.some((item) => item.email === email)
}

// FP-85 등 다른 기능의 mock이 토큰 주인의 사용자 정보를 바꿀 때 쓴다(예: 직군 저장). patch를 비우면 조회만 한다.
// 바뀐 사용자 정보의 복사본을 돌려주고, 잘못된 토큰이면 401을 던진다.
export function patchMockAccountUser(token, patch = {}) {
  const account = requireAccountByToken(token)
  Object.assign(account.user, patch)
  return structuredClone(account.user)
}

// N-04-7 회원 탈퇴 — 계정 행은 지우지 않고 상태를 WITHDRAWN으로 바꾼 뒤 개인정보 칸을 표시값으로 덮어쓴다(DDL v0.3.2 W1, CK_APU_PII_BY_STATUS).
// 원래 아이디·이메일은 비게 되므로 바로 다시 가입할 수 있다. 그 이메일로 보낸 인증코드·인증 토큰도 지운다(N-04-7 인증 기록 삭제).
// 동의로 불러온 대안 데이터·간편 로그인 연결은 부르는 쪽(myPageMockHandlers.js)이 따로 지운다.
export function withdrawMockAccount(account) {
  const { userId } = account.user
  const { email } = account
  sentCodes.forEach((_, key) => {
    if (key.endsWith(`:${email}`)) sentCodes.delete(key)
  })
  verifications.forEach((saved, key) => {
    if (saved.email === email) verifications.delete(key)
  })
  // 휴대폰으로 보낸 인증번호·인증 토큰도 지운다(서버 deleteForWithdrawal이 휴대폰 HMAC으로도 지우는 것과 같다).
  const { phone } = account
  sentPhoneCodes.forEach((_, key) => {
    if (phone && key.endsWith(`:${phone}`)) sentPhoneCodes.delete(key)
  })
  phoneVerifications.forEach((saved, key) => {
    if (phone && saved.phone === phone) phoneVerifications.delete(key)
  })
  Object.assign(account, {
    accountStatus: WITHDRAWN_STATUS,
    withdrawnAt: new Date().toISOString(),
    loginId: `wd_${userId}`,
    nickname: `탈퇴${userId}`,
    email: 'WITHDRAWN',
    phone: null,
    password: null,
  })
  account.user.name = 'WITHDRAWN'
}

// 새 가입자의 mock userId — 'u-아이디'. 탈퇴한 계정이 그 값을 이미 쓰고 있으면 뒤에 번호를 붙인다.
// 탈퇴해도 계정 행과 userId는 남으므로, 같은 아이디로 다시 가입한 계정이 옛 토큰·mock 데이터와 섞이지 않게 한다.
function createMockUserId(loginId) {
  const base = `u-${loginId}`
  let userId = base
  for (let number = 2; accounts.some((item) => item.user.userId === userId); number += 1) userId = `${base}-${number}`
  return userId
}

// 아이디 앞부분만 남기고 나머지를 *로 가린다. 예) jwc1226 → jwc****
function maskLoginId(loginId) {
  const visible = Math.min(3, Math.max(1, loginId.length - 2))
  return loginId.slice(0, visible) + '*'.repeat(loginId.length - visible)
}

// FP-258 제한의 남은 분(올림). 실패가 정확히 5회면 5분, FP-297 관리자이고 10회 이상이면 30분을 마지막 실패부터 잰다(서버 remainingBlockMinutes와 같음).
function remainingBlockMinutes(account) {
  if (!account.lastLoginFailureAt) return 0
  let minutes
  if (account.user.role === ROLES.ADMIN && account.loginFailCount >= LOGIN_MAX_FAILURES) minutes = LOGIN_ADMIN_BLOCK_MINUTES
  else if (account.loginFailCount === LOGIN_TEMP_BLOCK_FAILURES) minutes = LOGIN_TEMP_BLOCK_MINUTES
  else return 0
  const leftMs = account.lastLoginFailureAt + minutes * 60 * 1000 - Date.now()
  return leftMs > 0 ? Math.ceil(leftMs / 60000) : 0
}

// FP-258 5분 제한 오류(429 LOGIN_TEMPORARILY_BLOCKED).
function loginBlockedError(minutes) {
  return new ApiError(429, loginTemporarilyBlockedMessage(minutes), { code: AUTH_ERROR_CODES.LOGIN_TEMPORARILY_BLOCKED })
}

// FP-258 잠긴 계정 오류(423) — 관리자는 다른 관리자에게 풀어 달라는 안내(ADMIN_ACCOUNT_LOCKED), 회원은 비밀번호 찾기 안내(ACCOUNT_LOCKED).
// FP-297 관리자가 잠근 회원은 관리자 문의 안내(ACCOUNT_LOCKED_BY_ADMIN, 서버 AuthErrors.lockedFor와 같음).
export function lockedAccountError(account) {
  if (account.user.role === ROLES.ADMIN) {
    return new ApiError(423, ADMIN_ACCOUNT_LOCKED_MESSAGE, { code: AUTH_ERROR_CODES.ADMIN_ACCOUNT_LOCKED })
  }
  if (isLockedByAdmin(account)) return lockedByAdminError()
  return new ApiError(423, ACCOUNT_LOCKED_MESSAGE, { code: AUTH_ERROR_CODES.ACCOUNT_LOCKED })
}

// N-01 아이디·비밀번호 확인 — 로그인과 소셜 계정 연결(AUTH-05)이 같은 규칙을 쓴다(서버 AuthService.authenticate와 같은 순서). 맞으면 계정을 돌려준다.
//   FP-297 잠긴 계정은 비밀번호와 상관없이 423(잠금 종류별 안내, 횟수 안 셈), 5회째 실패부터 5분 동안 429(횟수는 그대로),
//   회원은 누적 10회째면 잠그고(AUTO_FAIL) 423, 관리자는 잠그지 않고 10회째와 그 뒤 실패마다 30분 동안 429.
export function authenticateMockAccount(loginId, password) {
  const account = findMockAccount(normalizeLoginId(loginId))
  if (!account) throw new ApiError(401, LOGIN_FAILED_MESSAGE)
  const passwordMatches = account.password === null || account.password === password
  if (account.locked) throw lockedAccountError(account)
  const blockedMinutes = remainingBlockMinutes(account)
  if (blockedMinutes > 0) throw loginBlockedError(blockedMinutes)
  if (!passwordMatches) {
    account.loginFailCount = Math.min((account.loginFailCount ?? 0) + 1, 99)
    account.lastLoginFailureAt = Date.now()
    // FP-297 관리자는 10회째부터 잠그지 않고 30분 제한(서버 ADMIN_BLOCKED와 같음).
    if (account.user.role === ROLES.ADMIN && account.loginFailCount >= LOGIN_MAX_FAILURES) throw loginBlockedError(LOGIN_ADMIN_BLOCK_MINUTES)
    if (account.loginFailCount >= LOGIN_MAX_FAILURES) {
      account.locked = true
      account.lockType = LOCK_TYPES.AUTO_FAIL
      throw lockedAccountError(account)
    }
    if (account.loginFailCount === LOGIN_TEMP_BLOCK_FAILURES) throw loginBlockedError(LOGIN_TEMP_BLOCK_MINUTES)
    throw new ApiError(401, LOGIN_FAILED_MESSAGE)
  }
  return account
}

// FP-258 아이디·비밀번호 찾기 본인 확인 — 입력한 이름(앞뒤 공백 제거)이 가입 이름과 같은지 본다(서버 AccountRules.nameMatches와 같음).
function nameMatches(account, name) {
  return typeof name === 'string' && name.trim() !== '' && account.user.name === name.trim()
}

// 이메일 인증 토큰이 목적·이메일(재설정이면 아이디까지)과 맞는지 확인하고 맞으면 꺼내서 지운다(한 번만 사용).
// N-04-3 이메일 변경 mock도 이 함수로 인증 토큰을 확인한다.
export function consumeVerification(token, { purpose, email, loginId }) {
  assertVerification(token, { purpose, email, loginId })
  verifications.delete(token)
}

// FP-297 토큰이 맞는지만 보고 지우지 않는다. 재설정은 이걸로 먼저 확인하고, 뒤 검사(423·SAME_PASSWORD)를 모두 통과한 뒤에 지운다(서버의 트랜잭션 되돌림과 같은 결과).
function assertVerification(token, { purpose, email, loginId }) {
  const saved = verifications.get(token)
  const matches = saved && saved.purpose === purpose && saved.email === email && (loginId === undefined || saved.loginId === loginId)
  // FP-258 재설정 화면이 이 code로 인증 단계로 돌아간다.
  if (!matches) throw emailVerificationRequired()
}

registerMockHandlers({
  // N-01 로그인 — 확인은 authenticateMockAccount(틀리면 같은 문구로 401, 탈퇴한 계정은 없는 계정과 같게 401). 성공하면 실패 횟수를 비운다.
  // FP-80 관리자는 토큰 대신 2단계 인증 시작 응답 { twoFactorRequired, challengeToken, maskedEmail }을 받는다(1분 안에 다시 부르면 429).
  'POST /api/auth/login': ({ body }) => {
    if (!body?.loginId || !body?.password) throw new ApiError(400, '아이디와 비밀번호를 입력해 주세요.')
    // FP-258 같은 접속지(mock은 이 탭)의 로그인 실패가 많으면 계정과 상관없이 429(서버 ClientRateLimiter LOGIN_FAILURE).
    const account = countMockFailures(() => authenticateMockAccount(body.loginId, body.password))
    account.loginFailCount = 0
    account.lastLoginFailureAt = null
    if (account.user.role === ROLES.ADMIN) return startAdminLoginChallenge(account)
    return { accessToken: toMockToken(account.user.userId), user: structuredClone(account.user) }
  },

  // 저장된 토큰으로 내 정보 조회(새로 가입한 계정 포함).
  'GET /api/auth/me': ({ token }) => ({ user: structuredClone(requireAccountByToken(token).user) }),

  // N-02·N-03 인증코드 발송 — 가입·이메일 변경(N-04-3) 목적이면 이미 가입된 이메일을 막는다. 재설정 목적은 계정이 있는지 알려 주지 않는다.
  // FP-258 이메일은 서버처럼 앞뒤 공백을 빼고 소문자로 바꾼 뒤 판정·저장한다(발송·확인·가입·찾기·재설정 모두 같다).
  'POST /api/auth/email/send': ({ body }) => {
    // FP-258 접속지별 1시간 요청 제한(CODE_SEND), 같은 이메일 하루 10회 상한(형식·중복 검사 뒤, 보내기 전)
    hitMockRate('CODE_SEND')
    const email = normalizeEmail(body?.email)
    // FP-258 새 이메일 규칙은 가입·이메일 변경만. 아이디·비밀번호 찾기는 기존 이메일(+ 등)도 찾도록 기본 형식만 본다(서버 EmailPurpose.usesNewEmailRule).
    const blocksUsedEmail = body?.purpose === EMAIL_PURPOSES.SIGNUP || body?.purpose === EMAIL_PURPOSES.CHANGE_EMAIL
    if (!(blocksUsedEmail ? isValidEmail(email) : isBasicEmail(email))) throw new ApiError(400, '이메일 형식이 올바르지 않습니다.')
    if (blocksUsedEmail && accounts.some((item) => item.email === email)) throw duplicateEmailError()
    // FP-295 같은 이메일은 60초에 한 번(목적 무관) — 서버처럼 하루 횟수·기록을 쓰지 않고 429 CODE_SEND_COOLDOWN(문구 끝 "N초 뒤"가 남은 초).
    //   mock은 LOG 모드처럼 서비스 전체 하루 상한(503 EMAIL_DAILY_LIMIT)은 흉내 내지 않는다.
    const remainingMs = (lastEmailSends.get(email) ?? 0) + EMAIL_RESEND_WAIT_SECONDS * 1000 - Date.now()
    if (remainingMs > 0) {
      throw new ApiError(
        429,
        `인증코드는 ${EMAIL_RESEND_WAIT_SECONDS / 60}분에 한 번 받을 수 있습니다. ${Math.ceil(remainingMs / 1000)}초 뒤 다시 시도해 주세요.`,
        { code: AUTH_ERROR_CODES.CODE_SEND_COOLDOWN },
      )
    }
    // FP-295 발송 실패 흉내 — 앞부분이 mailfail로 시작하는 이메일(예: mailfail@example.com)이면 메일 서버 오류처럼 503 EMAIL_SEND_FAILED.
    //   서버처럼 하루 발송 횟수·인증 기록·발송 로그를 남기지 않는다(그래서 하루 상한 확인보다 먼저 본다).
    if (email.startsWith('mailfail')) {
      throw new ApiError(503, EMAIL_SEND_FAILED_MESSAGE, { code: AUTH_ERROR_CODES.EMAIL_SEND_FAILED })
    }
    countMockDailySend('EMAIL', email, '이메일')
    lastEmailSends.set(email, Date.now())
    sentCodes.set(`${body.purpose}:${email}`, Date.now() + MOCK_EMAIL_CODE_TTL_SECONDS * 1000)
    addMockAuthLog('INFO', 'auth-service', `인증코드 발송 (이메일·${PURPOSE_LOG_LABELS[body.purpose]})`)
    return { expiresInSeconds: MOCK_EMAIL_CODE_TTL_SECONDS }
  },

  // N-02·N-03 인증코드 확인 — 맞으면 이후 요청에 붙일 인증 토큰을 준다. 재설정 목적이면 아이디·이메일·이름(FP-258)이 같은 계정인지도 본다.
  // FP-258 FIND_ID 목적은 계정을 보지 않고(찾기 요청이 확인), 재설정 목적은 이름(FP-297 빈 값·길이만)을 먼저 본다(틀리면 400 name 칸).
  // FP-297 재설정 목적에서 찾은 회원이 관리자가 잠근 계정이면 423 ACCOUNT_LOCKED_BY_ADMIN(코드는 그대로 남음).
  'POST /api/auth/email/verify': ({ body }) => {
    if (body?.purpose === EMAIL_PURPOSES.RESET_PASSWORD) assertFindName(body.name)
    const email = normalizeEmail(body?.email)
    const loginId = body?.loginId === undefined ? undefined : normalizeLoginId(body.loginId)
    const key = `${body?.purpose}:${email}`
    const expiresAt = sentCodes.get(key)
    if (!expiresAt || expiresAt < Date.now() || body.code !== MOCK_EMAIL_CODE) {
      throw new ApiError(400, '인증코드가 올바르지 않거나 만료되었습니다.')
    }
    if (body.purpose === EMAIL_PURPOSES.RESET_PASSWORD) {
      const found = accounts.find((item) => item.loginId === loginId && item.email === email && nameMatches(item, body.name))
      if (!found) {
        addMockAuthLog('WARN', 'auth-service', `비밀번호 찾기 정보 불일치 (${maskLogLoginId(loginId)})`)
        throw new ApiError(404, NO_MATCH_MESSAGE)
      }
      if (isLockedByAdmin(found)) {
        addMockAuthLog('WARN', 'auth-service', `비밀번호 찾기 거절 — 관리자 잠금 계정 (${maskLogLoginId(found.loginId)})`)
        throw lockedByAdminError()
      }
    }
    sentCodes.delete(key)
    sequence += 1
    const verificationToken = `mock-email-verified-${sequence}`
    verifications.set(verificationToken, { purpose: body.purpose, email, loginId })
    return { verificationToken }
  },

  // N-02-1 닉네임 중복 확인 — 형식이 틀리면 400(칸별 오류), 아니면 계정 목록(탈퇴 표시값 포함)의 닉네임과 비교한다.
  'POST /api/auth/nickname/check': ({ body }) => {
    // FP-258 접속지별 1분 확인 제한(AVAILABILITY_CHECK, 아이디 확인과 함께 센다)
    hitMockRate('AVAILABILITY_CHECK')
    const nicknameError = validateNickname(body?.nickname)
    if (nicknameError) throw fieldError('nickname', nicknameError)
    const nickname = body.nickname.trim()
    return { available: !accounts.some((item) => item.nickname === nickname) }
  },

  // AUTH-16 N-02-1 아이디 중복 확인(FP-258) — 형식이 틀리면 400(loginId 칸), 아니면 가입 mock과 같은 기준(계정 목록의 아이디 그대로)으로 비교한다.
  'POST /api/auth/login-id/check': ({ body }) => {
    hitMockRate('AVAILABILITY_CHECK')
    const loginIdError = validateLoginId(body?.loginId)
    if (loginIdError) throw fieldError('loginId', loginIdError)
    return { available: !accounts.some((item) => item.loginId === body.loginId) }
  },

  // N-02 휴대폰 인증번호 발송 — 이메일 발송 mock과 같은 구조. 실제 문자는 보내지 않고 고정 코드(MOCK_PHONE_CODE)를 쓴다.
  'POST /api/auth/phone/send': ({ body }) => {
    hitMockRate('CODE_SEND')
    const phone = normalizePhone(body?.phone)
    if (!isValidPhone(phone)) throw fieldError('phone', '휴대폰 번호 형식이 올바르지 않습니다. 예) 010-1234-5678')
    if (!Object.values(PHONE_PURPOSES).includes(body.purpose)) throw fieldError('purpose', '인증 목적이 올바르지 않습니다.')
    countMockDailySend('PHONE', phone, '번호')
    sentPhoneCodes.set(`${body.purpose}:${phone}`, Date.now() + MOCK_PHONE_CODE_TTL_SECONDS * 1000)
    addMockAuthLog('INFO', 'auth-service', `인증코드 발송 (휴대폰·${body.purpose === PHONE_PURPOSES.FIND_ID ? '아이디 찾기' : '가입'})`)
    return { expiresInSeconds: MOCK_PHONE_CODE_TTL_SECONDS }
  },

  // N-02 휴대폰 인증번호 확인 — 맞으면 가입 요청에 붙일 휴대폰 인증 토큰을 준다.
  'POST /api/auth/phone/verify': ({ body }) => {
    const phone = normalizePhone(body?.phone)
    const key = `${body?.purpose}:${phone}`
    const expiresAt = sentPhoneCodes.get(key)
    if (!expiresAt || expiresAt < Date.now() || body.code !== MOCK_PHONE_CODE) {
      throw new ApiError(400, '인증번호가 올바르지 않거나 만료되었습니다.')
    }
    sentPhoneCodes.delete(key)
    sequence += 1
    const verificationToken = `mock-phone-verified-${sequence}`
    phoneVerifications.set(verificationToken, { purpose: body.purpose, phone })
    return { verificationToken }
  },

  // N-02 회원가입 — 직군은 받지 않으므로 jobType은 null로 만든다(로그인 후 직군 선택 화면으로 간다).
  'POST /api/auth/signup': ({ body }) => {
    // FP-258 N-02-2 필수 동의 2개(agreeTerms·agreePrivacy)는 각각 true여야 한다. 예전 agreeCreditInfo는 보지 않는다(서버와 같음).
    if (body?.agreeTerms !== true || body?.agreePrivacy !== true) throw new ApiError(400, '필수 동의 항목에 동의해 주세요.')
    if (!isValidPassword(body.password)) throw new ApiError(400, '비밀번호 규칙을 지켜 주세요.')
    // 이름은 완성형 한글 2~20자 — 화면과 같은 규칙(validateName)이다.
    assertName(body.name)
    // 휴대폰은 필수이고, 형식이 맞아야 한다(인증 토큰은 중복 검사 뒤에 쓴다).
    const phone = normalizePhone(body.phone)
    if (!isValidPhone(phone)) throw fieldError('phone', '휴대폰 번호 형식이 올바르지 않습니다. 예) 010-1234-5678')
    if (!body.phoneVerificationToken) throw fieldError('phone', SIGNUP_PENDING_MESSAGES.phone)
    // N-02-1 출생연도 — 화면과 같은 규칙(validateBirthYear)으로 다시 검사하고, 어기면 칸별 오류로 돌려준다.
    const birthYearError = validateBirthYear(body.birthYear)
    if (birthYearError) throw fieldError('birthYear', birthYearError)
    // N-02-1 닉네임 — 화면과 같은 규칙(validateNickname)으로 다시 검사하고, 어기면 칸별 오류로 돌려준다.
    const nicknameError = validateNickname(body.nickname)
    if (nicknameError) throw fieldError('nickname', nicknameError)
    const nickname = body.nickname.trim()
    const email = normalizeEmail(body.email)
    if (accounts.some((item) => item.loginId === body.loginId)) {
      throw new ApiError(409, '이미 사용 중인 아이디입니다.', { code: AUTH_ERROR_CODES.DUPLICATE_LOGIN_ID })
    }
    if (accounts.some((item) => item.email === email)) throw duplicateEmailError()
    // N-02-1 닉네임 중복 불가(DDL UK_APU_NICKNAME) — 탈퇴 회원의 표시값('탈퇴'+userId)도 계정 행에 남아 있으므로 함께 비교한다.
    if (accounts.some((item) => item.nickname === nickname)) {
      throw new ApiError(409, '이미 사용 중인 닉네임입니다.', { code: AUTH_ERROR_CODES.DUPLICATE_NICKNAME })
    }
    // N-01-6 소셜 계정으로 가입하면 임시 연결 키가 함께 온다. 이메일 인증을 통과한 뒤에 키를 지운다.
    // FP-291 리뷰: 서버와 같은 code를 붙인다(400 SOCIAL_LINK_EXPIRED). 연결 키를 지우면(mockLinkKeys.clear()) 가입 중 만료를 흉내 낼 수 있다.
    if (body.socialLinkKey !== undefined && !mockLinkKeys.has(body.socialLinkKey)) {
      throw new ApiError(400, '소셜 로그인을 처음부터 다시 진행해 주세요.', { code: SOCIAL_ERROR_CODES.LINK_EXPIRED })
    }
    // FP-291 리뷰: 그사이 같은 소셜 계정이 다른 계정에 연결됨(서버는 연결 저장에서 409, 가입 전체를 되돌림) — 인증 토큰을 쓰기 전에 409.
    if (body.socialLinkKey !== undefined && mockSocialSettings.alreadyLinked) {
      throw new ApiError(409, SOCIAL_ALREADY_LINKED_MESSAGE, { code: SOCIAL_ERROR_CODES.ALREADY_LINKED })
    }
    // 휴대폰 토큰을 먼저 본다. 여기서 막히면 이메일 인증 토큰은 쓰지 않은 채로 남아 다시 가입할 수 있다.
    assertPhoneVerification(body.phoneVerificationToken, { purpose: PHONE_PURPOSES.SIGNUP, phone })
    consumeVerification(body.emailVerificationToken, { purpose: EMAIL_PURPOSES.SIGNUP, email })
    phoneVerifications.delete(body.phoneVerificationToken)
    mockLinkKeys.delete(body.socialLinkKey)
    const linkedProvider = body.socialLinkKey === undefined ? null : mockLinkKeyProviders.get(body.socialLinkKey)
    mockLinkKeyProviders.delete(body.socialLinkKey)
    const userId = createMockUserId(body.loginId)
    accounts.push({
      loginId: body.loginId,
      password: body.password,
      locked: false,
      createdAt: new Date().toISOString(), // N-04-1 마이페이지 가입일로 쓴다.
      email,
      phone,
      ageGroup: body.ageGroup,
      birthYear: Number(body.birthYear),
      nickname,
      user: { userId, name: body.name, role: ROLES.USER, jobType: null, hasScore: false },
    })
    // FP-299 간편 로그인을 연결하며 가입했으면 서버와 같은 연결 로그
    if (linkedProvider) addMockAuthLog('AUTH', 'auth-service', `간편 로그인 연결 — 가입 (${linkedProvider}, ${maskLogLoginId(body.loginId)})`)
    return { userId }
  },

  // N-03-1 아이디 찾기(FP-258) — { method: PHONE | EMAIL, name, phone 또는 email, verificationToken(FIND_ID) }. 서버와 같은 순서로 본다:
  //   이름(FP-297 빈 값·길이만, 400 name) → 방법(400 method) → 토큰(휴대폰 400 phone 칸, 이메일 400) → 이름이 같은 일반 회원(없으면 404, 토큰은 남음) → 토큰 사용.
  'POST /api/auth/find-id': ({ body }) => {
    assertFindName(body?.name)
    if (body?.method !== FIND_ID_METHODS.PHONE && body?.method !== FIND_ID_METHODS.EMAIL) {
      throw fieldError('method', '아이디를 찾을 방법을 골라 주세요.')
    }
    const token = body.verificationToken
    // 이름이 같은 일반 회원(탈퇴 제외) 중 휴대폰 또는 이메일이 맞는 계정
    const findUser = (matches) => accounts.find((item) => !isWithdrawn(item) && item.user.role === ROLES.USER && matches(item) && nameMatches(item, body.name))
    let account
    if (body.method === FIND_ID_METHODS.PHONE) {
      const phone = normalizePhone(body.phone)
      assertPhoneVerification(token, { purpose: PHONE_PURPOSES.FIND_ID, phone })
      account = findUser((item) => item.phone === phone)
    } else {
      const email = normalizeEmail(body.email)
      const saved = verifications.get(token)
      if (!saved || saved.purpose !== EMAIL_PURPOSES.FIND_ID || saved.email !== email) throw emailVerificationRequired()
      account = findUser((item) => item.email === email)
    }
    const channel = body.method === FIND_ID_METHODS.PHONE ? '휴대폰' : '이메일'
    if (!account) {
      addMockAuthLog('WARN', 'auth-service', `아이디 찾기 정보 불일치 (${channel})`)
      throw new ApiError(404, NO_MATCH_MESSAGE)
    }
    phoneVerifications.delete(token)
    verifications.delete(token)
    addMockAuthLog('AUTH', 'auth-service', `아이디 찾기 (${channel}, ${maskLogLoginId(account.loginId)})`)
    return { maskedLoginId: maskLoginId(account.loginId), loginId: account.loginId }
  },

  // N-03 비밀번호 재설정 — 이름(FP-297 빈 값·길이만, 400 name 칸) → 아이디·이메일·이름(FP-258)이 같은 계정(없으면 404, 토큰은 남음)
  //   → 이메일 인증 토큰 확인(없거나 틀리면 400 EMAIL_VERIFICATION_REQUIRED) → FP-297 관리자가 잠근 회원이면 423
  //   → 지금 비밀번호와 같으면 400 SAME_PASSWORD(newPassword 칸, 잠금 그대로) 순서로 보고 새 비밀번호로 바꾼다(PR #205 검수: 토큰이 맞을 때만 423·SAME_PASSWORD).
  //   423·SAME_PASSWORD면 서버 트랜잭션이 되돌아가듯 토큰을 지우지 않는다. 서버처럼 10회 실패 잠금과 실패 횟수도 푼다.
  //   비밀번호가 없는 데모 계정(password null)은 같은지 비교하지 않는다.
  'POST /api/auth/password/reset': ({ body }) => {
    assertFindName(body?.name)
    if (!isValidPassword(body?.newPassword)) throw new ApiError(400, '비밀번호 규칙을 지켜 주세요.')
    const loginId = normalizeLoginId(body.loginId)
    const email = normalizeEmail(body.email)
    const account = accounts.find((item) => item.loginId === loginId && item.email === email && nameMatches(item, body.name))
    if (!account) throw new ApiError(404, NO_MATCH_MESSAGE)
    assertVerification(body.emailVerificationToken, {
      purpose: EMAIL_PURPOSES.RESET_PASSWORD,
      email,
      loginId,
    })
    // FP-299 관리자 잠금 거절은 토큰이 맞을 때만 나오므로 거절 로그도 토큰 확인 뒤에 남긴다(서버와 같음).
    if (isLockedByAdmin(account)) {
      addMockAuthLog('WARN', 'auth-service', `비밀번호 재설정 거절 — 관리자 잠금 계정 (${maskLogLoginId(account.loginId)})`)
      throw lockedByAdminError()
    }
    if (account.password !== null && account.password === body.newPassword) {
      throw new ApiError(400, SAME_PASSWORD_MESSAGE, {
        code: AUTH_ERROR_CODES.SAME_PASSWORD,
        fieldErrors: [{ field: 'newPassword', message: SAME_PASSWORD_MESSAGE }],
      })
    }
    verifications.delete(body.emailVerificationToken)
    // FP-299 성공 로그 — 관리자 잠금은 위에서 막았으므로 잠겨 있던 계정은 10회 실패 잠금이고 이번에 풀린다.
    const unlocked = account.locked ? ', 10회 실패 잠금 해제' : ''
    account.password = body.newPassword
    account.locked = false
    account.lockType = null
    account.loginFailCount = 0
    account.lastLoginFailureAt = null
    addMockAuthLog('AUTH', 'auth-service', `비밀번호 재설정${unlocked} (${maskLogLoginId(account.loginId)})`)
    return {}
  },
})
