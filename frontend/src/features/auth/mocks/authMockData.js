import { JOB_TYPES } from '../../../common/config/jobTypes.js'
import { ROLES } from '../../../common/config/roles.js'

// 개발용 고정 인증코드. 실제 메일은 보내지 않는다.
export const MOCK_EMAIL_CODE = '123456'

// 인증코드 유효 시간(초).
export const MOCK_EMAIL_CODE_TTL_SECONDS = 300

// 개발용 고정 휴대폰 인증번호. 실제 문자는 보내지 않는다. 유효 시간은 이메일과 같다.
export const MOCK_PHONE_CODE = '123456'
export const MOCK_PHONE_CODE_TTL_SECONDS = 300

// 공통 데모 계정(common/mocks/mockUsers.js)에 붙일 합성 연락처. 아이디·비밀번호 찾기 확인용이며 실제 정보가 아니다.
// N-02-1 닉네임은 마이페이지 데모 값(myPageMockData.js MY_PAGE_DEMO_PROFILES)과 같다. 가입할 때 닉네임 중복 확인에도 쓴다.
export const DEMO_ACCOUNT_CONTACTS = Object.freeze({
  employee: { email: 'employee@example.com', phone: '01000000001', nickname: '데모직장인' },
  self: { email: 'self@example.com', phone: '01000000002', nickname: '데모사장님' },
  freelancer: { email: 'freelancer@example.com', phone: '01000000003', nickname: '데모프리랜서' },
  newbie: { email: 'newbie@example.com', phone: '01000000004', nickname: '데모새내기' },
  admin: { email: 'admin@example.com', phone: '01000000005' },
})

// N-01 잠긴 계정 안내 확인용 데모 계정(아이디 locked, 비밀번호는 아무 값). FP-297 10회 실패 잠금(AUTO_FAIL)이라 비밀번호 찾기 안내가 나온다.
export const LOCKED_DEMO_ACCOUNT = Object.freeze({
  loginId: 'locked',
  email: 'locked@example.com',
  phone: '01000000009',
  locked: true,
  lockType: 'AUTO_FAIL',
  user: { userId: 'u-locked', name: '데모 잠긴 계정', role: ROLES.USER, jobType: JOB_TYPES.EMPLOYEE },
})
