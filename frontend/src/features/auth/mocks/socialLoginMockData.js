import { MOCK_USERS } from '../../../common/mocks/mockUsers.js'
import { SOCIAL_PROVIDERS } from '../socialLoginConfig.js'

// N-01-6 mock 설정 — scenario 값 하나를 바꾸면 소셜 로그인 결과가 달라진다.
//   'LINKED'(a 연결된 계정) | 'NEW_ACCOUNT'(b 처음 연결) | 'ADMIN'(c 관리자) | 'LOCKED'(d 잠긴 계정) | 'FAILED'(e 취소·오류)
//   | 'LOCKED_BY_ADMIN'(FP-297 관리자가 잠근 회원, 423 ACCOUNT_LOCKED_BY_ADMIN)
export const mockSocialSettings = {
  scenario: 'LINKED',
}

// a 시나리오에서 로그인되는 데모 계정의 아이디.
export const MOCK_LINKED_LOGIN_ID = 'employee'

// b 시나리오에서 제공자가 준 것처럼 쓰는 가짜 값. 실제 정보가 아니다.
export const MOCK_SOCIAL_PROFILE = Object.freeze({
  name: '소셜테스트',
  email: 'social-test@example.com',
})

// FP-291 b 시나리오 제공자별 가짜 프로필 — 실제 서버(REAL)와 같은 모양이다. 카카오는 실명·이메일 없이 닉네임만 온다(비즈 앱 아님).
export const MOCK_SOCIAL_PROFILES = Object.freeze({
  google: Object.freeze({ ...MOCK_SOCIAL_PROFILE, nickname: null }),
  kakao: Object.freeze({ name: null, email: null, nickname: '카카오테스트' }),
  naver: Object.freeze({ ...MOCK_SOCIAL_PROFILE, nickname: null }),
})

// 교환 결과로 내준 임시 연결 키. 연결이나 가입에 쓰이면 지운다(메모리에만 있다).
export const mockLinkKeys = new Set()
// FP-299 임시 연결 키 → 제공자 코드(KAKAO 등). 연결 로그에 제공자를 적으려고 둔다.
export const mockLinkKeyProviders = new Map()

// N-01-6 간편 로그인 연결 기록(DDL USER_SOCIAL_ACCOUNT 대신) — 제공자 key → 연결된 회원 userId.
// 처음에는 세 제공자 모두 a 시나리오의 데모 계정(MOCK_LINKED_LOGIN_ID)에 연결해 둔다. 기록이 없으면 '처음 연결' 흐름으로 간다.
const linkedUserId = MOCK_USERS.find((item) => item.loginId === MOCK_LINKED_LOGIN_ID)?.user.userId
export const mockSocialLinks = new Map(SOCIAL_PROVIDERS.map((provider) => [provider.key, linkedUserId]))

// N-04-7 회원 탈퇴 — 그 회원의 간편 로그인 연결 기록을 모두 지운다. 같은 소셜 계정으로 다시 연결할 수 있다.
export function deleteMockSocialLinksOfUser(userId) {
  mockSocialLinks.forEach((linkedId, providerKey) => {
    if (linkedId === userId) mockSocialLinks.delete(providerKey)
  })
}
