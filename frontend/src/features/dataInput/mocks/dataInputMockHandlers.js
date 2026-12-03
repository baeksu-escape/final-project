import { ApiError } from '../../../common/api/ApiError.js'
import { getGradeByScore } from '../../../common/config/grades.js'
import { JOB_TYPES } from '../../../common/config/jobTypes.js'
import { GRADE_STATUS } from '../../../common/config/scoreStatus.js'
import { ROLES } from '../../../common/config/roles.js'
import { registerMockHandlers } from '../../../common/mocks/mockHandlers.js'
import { patchMockAccountUser } from '../../auth/mocks/authMockHandlers.js'
import { ALT_DATA_CONSENT_TYPE, ALT_DATA_SOURCES } from '../config/altDataSources.js'
import { isInputComplete } from '../config/completionItems.js'
import { BASE_MONTH_FIELD, getSectionsForJob } from '../config/inputSections.js'
import { VALIDATION_LIMITS } from '../config/validationLimits.js'
import { getSectionStatus, isEmptyValue, toValues } from '../utils/inputValues.js'
import { addMonths } from '../validation/inputRules.js'
import { validateFinancialInput } from '../validation/inputValidation.js'
import { INPUT_ERROR_CODE, SCORE_ERROR_CODES, toServerFieldErrors } from '../validation/serverErrors.js'
import { createAltDataRows } from './altDataMock.js'
import { listMockAssessments, recordMockAssessment } from './assessmentMockStore.js'
import { mockScoreSettings } from './scoreMockData.js'
import {
  createConsent,
  findActiveConsent,
  findConsentById,
  getImportedAltData,
  isActiveConsent,
  listConsents,
  saveImportedAltData,
  withdrawConsentOf,
} from './altDataMockStore.js'

// 사용자별 저장값 — 메모리에만 있어 새로고침하면 사라진다. 동의·불러온 대안 데이터는 altDataMockStore.js에 있다.
const savedByMonth = new Map() // userId → { 기준월: 요청 본문(+savedAt) } (D-16 기준월별 저장)
// FP-298 소득은 서버 USER_INCOME_MONTH처럼 기준월 본문과 따로 달마다 둔다 — userId → { 'YYYY-MM': 금액 }.
const savedIncomes = new Map()

// N-05-9 유효한 동의 없이 불러오려 할 때 쓰는 오류 코드(DDL v0.3.2 W3: 불러온 행은 동의 ID가 꼭 있어야 한다).
const CONSENT_REQUIRED_CODE = 'CONSENT_REQUIRED'

// N-05-8 점수 산출 결과 — requestId → { userId, response, jobType, jobChange }. 같은 회원이 같은 requestId를 다시 보내면 처음 결과를 그대로 돌려준다.
// FP-322 jobChange: 직군 변경 확정(MEM-09)으로 남은 결과인지 — job-change 재전송은 이것만 처음 결과를 준다(서버는 평가 직군·진단 내역 순서로 판별).
const scoreResults = new Map()
// requestId는 소문자 UUID다(B팀 명세서 v0.2 3-1).
const REQUEST_ID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/
// 'NETWORK_ERROR_ONCE' 시나리오에서 연결 실패를 이미 한 번 냈는지.
let networkErrorShown = false

// FP-298 MEM-05 지금 직군과 같은 직군으로 바꾸려 할 때의 오류 코드·문구(서버 MyPageService와 같음).
const SAME_JOB_TYPE_CODE = 'SAME_JOB_TYPE'
const SAME_JOB_TYPE_MESSAGE = '지금 직군과 같습니다. 다른 직군을 골라 주세요.'
// FP-322 MEM-05 입력을 저장한 뒤(또는 평가가 있을 때) 다른 직군으로 바꾸려 할 때의 오류 코드·문구(서버 MyPageService와 같음).
const JOB_TYPE_LOCKED_CODE = 'JOB_TYPE_LOCKED'
const JOB_TYPE_LOCKED_MESSAGE = '입력을 저장한 뒤에는 마이페이지 [직군 변경하기]에서 바꿔 주세요.'

// 문자열로 정해지는 min~max 정수 — 같은 요청이면 같은 mock 점수가 나온다. 실제 점수 계산이 아니다.
function mockScore(seedText, min, max) {
  let hash = 0
  for (const char of seedText) hash = (hash * 31 + char.charCodeAt(0)) % 100003
  return min + (hash % (max - min + 1))
}

// N-05-8 점수 산출 mock 응답을 만든다. 점수는 0~1000 정수, 등급은 공통 경계(getGradeByScore)로 정한다. 실제로는 점수 서버가 정해 보낸다.
// 산출 불가 시나리오면 NOT_SCORABLE과 사유 코드를 보내고 점수·등급은 비운다.
function buildScoreResponse(user, requestId) {
  const base = { calculatedAt: new Date().toISOString(), requestId }
  if (mockScoreSettings.scenario !== 'SCORED' && mockScoreSettings.scenario !== 'NETWORK_ERROR_ONCE') {
    return {
      ...base,
      gradeStatusCode: GRADE_STATUS.NOT_SCORABLE,
      notScorableReasonCode: mockScoreSettings.scenario,
      alternative: { score: null, gradeBandCode: null },
      traditional: { scorableYn: 'N', score: null, gradeBandCode: null },
    }
  }
  const alternativeScore = mockScore(`alt:${user.userId}:${requestId}`, 600, 880)
  const traditionalScore = mockScore(`trad:${user.userId}:${requestId}`, 560, 820)
  return {
    ...base,
    gradeStatusCode: GRADE_STATUS.SCORED,
    notScorableReasonCode: null,
    alternative: { score: alternativeScore, gradeBandCode: getGradeByScore(alternativeScore) },
    traditional: { scorableYn: 'Y', score: traditionalScore, gradeBandCode: getGradeByScore(traditionalScore) },
  }
}

// 대안 데이터 5종 모두 유효한 동의가 있는지 본다(11/12 팀 합의 — 하나라도 없으면 점수를 산출하지 않는다).
function hasAllAltDataConsents(user) {
  return ALT_DATA_SOURCES.every((source) => findActiveConsent(user.userId, source.consent))
}

// 기준월로 끝나는 최근 12개월(오래된 달부터) — 서버 FinancialInputService.incomeWindow와 같다.
function incomeWindow(baseMonth) {
  const count = VALIDATION_LIMITS.INCOME_MONTHS_MAX
  return Array.from({ length: count }, (_, index) => addMonths(baseMonth, index - (count - 1)))
}

// FP-298 소득 저장(서버 saveIncome과 같음) — 급여소득자는 기준월 한 달만 바꾸고 다른 달은 그대로 둔다.
// 자영업자·프리랜서는 기준월의 12개월 구간을 이번 입력으로 바꾸고(빈 달은 지움), 구간 밖의 달은 그대로 둔다.
function saveIncomes(userId, jobType, body) {
  const incomes = { ...savedIncomes.get(userId) }
  const { baseMonth, income } = body
  if (jobType === JOB_TYPES.EMPLOYEE) {
    if (!isEmptyValue(income?.monthlySalary)) incomes[baseMonth] = income.monthlySalary
  } else {
    const amounts = new Map((income?.items ?? []).map((item) => [item.month, item.amount]))
    for (const month of incomeWindow(baseMonth)) {
      if (isEmptyValue(amounts.get(month))) delete incomes[month]
      else incomes[month] = amounts.get(month)
    }
  }
  savedIncomes.set(userId, incomes)
}

// FP-298 저장본을 지금 직군의 모양으로 돌려준다(서버 FinancialInputService.loadSaved·toInput과 같음). 소득은 달별 보관(savedIncomes)에서 읽어,
// 급여소득자면 기준월 달의 소득을 월급 칸으로, 그 밖은 기준월의 12개월 구간에 있는 달을 달별 소득 줄로 보여 준다.
function inputForJob(input, jobType, incomes = {}) {
  if (!input) return null
  const { baseMonth } = input
  const nextIncome =
    jobType === JOB_TYPES.EMPLOYEE
      ? { baseMonth, incomeType: 'MONTHLY_SALARY', monthlySalary: incomes[baseMonth] ?? null }
      : {
          baseMonth,
          incomeType: 'MONTHLY_INCOME',
          items: incomeWindow(baseMonth)
            .filter((month) => incomes[month] !== undefined)
            .map((month) => ({ month, amount: incomes[month] })),
        }
  return { ...input, jobType, income: nextIncome }
}

// FP-260 한 기준월의 저장본을 지금 직군 모양으로 돌려준다. 기준월을 주지 않으면 서버처럼 저장한 기준월 중 가장 최근 달(저장한 순서가 아니라 기준월 순)을 쓴다.
function savedInputOf(user, baseMonth = savedBaseMonthsOf(user).at(-1)) {
  const stored = baseMonth ? savedByMonth.get(user.userId)?.[baseMonth] : null
  return inputForJob(stored ?? null, user.jobType, savedIncomes.get(user.userId))
}

// 사용자의 입력 완료 현황 — { sections: { 섹션 key: 입력 여부 }, altData: { 대안 데이터 key: 불러옴 여부 } }
// 서버처럼 조회·점수 산출은 가장 최근 기준월, 저장 응답은 방금 저장한 기준월(baseMonth)로 본다.
function statusOf(user, baseMonth) {
  const input = savedInputOf(user, baseMonth)
  const altData = getImportedAltData(user.userId)
  return {
    sections: getSectionStatus(input, getSectionsForJob(user.jobType)),
    altData: Object.fromEntries(ALT_DATA_SOURCES.map((source) => [source.key, Boolean(altData[source.key])])),
  }
}

// D-16 이 사용자가 저장한 적 있는 기준월 목록(오래된 달부터).
function savedBaseMonthsOf(user) {
  return Object.keys(savedByMonth.get(user.userId) ?? {}).sort()
}

// FP-86 입력값 오류 응답(400)을 만든다. 칸별 오류는 data.fieldErrors에 담는다(형식은 validation/serverErrors.js 참고).
function invalidInputError(fieldErrors) {
  const message = '입력값을 확인해 주세요.'
  return new ApiError(400, message, { code: INPUT_ERROR_CODE, message, fieldErrors })
}

// INP-02 요청 본문을 그 직군의 화면 규칙으로 검사한다(서버 DataInputRules와 같은 칸별 오류). 오류가 있으면 400을 던진다.
function validateInputBody(body, jobType) {
  if (!body?.baseMonth) {
    throw invalidInputError([{ field: BASE_MONTH_FIELD.key, message: '기준월을 입력해 주세요.' }])
  }
  if (body.jobType !== jobType) throw new ApiError(400, '직군 정보가 맞지 않습니다.')
  const sections = getSectionsForJob(jobType)
  const values = toValues(body, sections)
  const errors = validateFinancialInput(values, sections)
  if (Object.keys(errors).length > 0) throw invalidInputError(toServerFieldErrors(errors, values))
}

// 검사한 본문을 기준월별로 저장하고(같은 기준월이면 덮어씀, D-16) 소득은 달별로 둔다. 저장 시각을 돌려준다.
function storeInput(userId, jobType, body) {
  const savedAt = new Date().toISOString()
  const saved = { ...structuredClone(body), savedAt }
  savedByMonth.set(userId, { ...savedByMonth.get(userId), [body.baseMonth]: saved })
  saveIncomes(userId, jobType, body)
  return savedAt
}

// 산출 결과를 남긴다 — 같은 요청 번호 재전송용 결과, 진단 내역 mock 기록(산출 당시 직군), SCORED면 '점수 있음'.
function recordScore(token, userId, jobType, requestId, response, jobChange = false) {
  scoreResults.set(requestId, { userId, response, jobType, jobChange })
  // FP-298 진단 내역 mock이 쓰도록 산출 당시 직군과 함께 남긴다(서버 ASSESSMENT.WORKER_TYPE_CODE, 직군을 바꿔도 그대로).
  recordMockAssessment(userId, {
    diagnosisId: requestId,
    calculatedAt: response.calculatedAt,
    existingScore: response.traditional.score,
    alternativeScore: response.alternative.score,
    modelVersion: 'DEV-DUMMY',
    gradeStatusCode: response.gradeStatusCode,
    notScorableReasonCode: response.notScorableReasonCode,
    jobType,
  })
  if (response.gradeStatusCode === GRADE_STATUS.SCORED) patchMockAccountUser(token, { hasScore: true })
}

// 요청 번호를 확인하고, 같은 회원이 다시 보낸 번호면 처음 결과를 돌려준다(없으면 null). 다른 회원 번호면 409.
function previousScoreOf(user, requestId) {
  if (!REQUEST_ID_PATTERN.test(requestId ?? '')) throw new ApiError(400, '요청 번호(requestId)가 올바르지 않습니다.')
  const previous = scoreResults.get(requestId)
  if (!previous) return null
  if (previous.userId !== user.userId) {
    throw new ApiError(409, '이미 쓰인 요청 번호입니다.', { code: SCORE_ERROR_CODES.REQUEST_ID_CONFLICT })
  }
  return structuredClone(previous.response)
}

// 'NETWORK_ERROR_ONCE' 시나리오면 처음 한 번만 연결 실패를 낸다.
function failNetworkOnce() {
  if (mockScoreSettings.scenario === 'NETWORK_ERROR_ONCE' && !networkErrorShown) {
    networkErrorShown = true
    throw new ApiError(0, '서버에 연결할 수 없습니다.')
  }
}

// 직군을 고른 일반 사용자인지 확인한다.
function requireUserWithJob(token) {
  const user = patchMockAccountUser(token)
  if (user.role !== ROLES.USER) throw new ApiError(403, '일반 사용자만 입력할 수 있습니다.')
  if (!user.jobType) throw new ApiError(409, '직군을 먼저 선택해 주세요.', { code: SCORE_ERROR_CODES.JOB_TYPE_REQUIRED })
  return user
}

// 대안 데이터 불러오기 처리 함수를 종류별로 만든다.
// N-05-9: 요청의 consentId가 그 회원의, 같은 제공 기관·항목의 유효한 동의여야 불러온다. 아니면 409 CONSENT_REQUIRED로 막는다.
const altDataHandlers = Object.fromEntries(
  ALT_DATA_SOURCES.map((source) => [
    `POST /api/members/me/alt-data/${source.apiSegment}/import`,
    ({ body, token }) => {
      const user = requireUserWithJob(token)
      if (!body?.baseMonth) throw new ApiError(400, '기준월을 먼저 입력해 주세요.')
      const consent = findConsentById(user.userId, body.consentId)
      const consentMatches =
        consent &&
        isActiveConsent(consent) &&
        consent.providerCode === source.consent.providerCode &&
        consent.itemCode === source.consent.itemCode
      if (!consentMatches) {
        throw new ApiError(409, '정보 제공 동의를 먼저 해 주세요.', { code: CONSENT_REQUIRED_CODE })
      }
      const result = {
        importedAt: new Date().toISOString(),
        rows: createAltDataRows(source.key, user.userId, body.baseMonth, user.jobType),
        consentId: consent.consentId,
      }
      saveImportedAltData(user.userId, source.key, result)
      return { source: source.key, ...structuredClone(result) }
    },
  ]),
)

// N-05-9 [연결 해제] 처리 함수를 동의 번호마다 등록한다.
// mock 라우터(common/mocks/mockHandlers.js)는 'METHOD 경로'가 정확히 같을 때만 찾고 경로 변수({consentId})를 지원하지 않는다.
// 공통 파일을 고치지 않으려고, 동의를 만들 때 그 번호의 DELETE 경로를 하나씩 등록한다.
function registerConsentDeleteHandler(consentId) {
  registerMockHandlers({
    [`DELETE /api/members/me/consents/${consentId}`]: ({ token }) => {
      const user = requireUserWithJob(token)
      const consent = findConsentById(user.userId, consentId)
      if (!consent) throw new ApiError(404, '동의 내역을 찾을 수 없습니다.')
      if (consent.withdrawnAt === null) withdrawConsentOf(user.userId, consent)
      return { consentId, withdrawnAt: consent.withdrawnAt }
    },
  })
}

registerMockHandlers({
  // N-05-1 직군 선택(MEM-05, 서버 규칙과 같음) — 비어 있으면 저장하고, 저장한 입력도 평가도 없으면 다른 직군으로 다시 고를 수 있다.
  // FP-322 입력을 저장했거나 평가가 있으면 409 JOB_TYPE_LOCKED — 그 뒤의 직군 변경은 MEM-09(아래 job-change)로만 한다.
  // mock에서 '평가 있음'은 화면에서 산출한 기록이 있거나 처음부터 점수가 있는 데모 계정(hasScore)일 때다. 같은 직군·틀린 값은 400이다.
  'PATCH /api/members/me/job-type': ({ body, token }) => {
    const user = patchMockAccountUser(token)
    if (user.role !== ROLES.USER) throw new ApiError(403, '일반 사용자만 직군을 선택할 수 있습니다.')
    if (!Object.values(JOB_TYPES).includes(body?.jobType)) {
      throw new ApiError(400, '직군을 선택해 주세요.', { code: 'INVALID_INPUT', fieldErrors: [{ field: 'jobType', message: '직군을 선택해 주세요.' }] })
    }
    if (user.jobType === body.jobType) {
      throw new ApiError(400, SAME_JOB_TYPE_MESSAGE, {
        code: SAME_JOB_TYPE_CODE,
        fieldErrors: [{ field: 'jobType', message: SAME_JOB_TYPE_MESSAGE }],
      })
    }
    const hasAssessment = user.hasScore === true || listMockAssessments(user.userId).length > 0
    if (user.jobType && (savedBaseMonthsOf(user).length > 0 || hasAssessment)) {
      throw new ApiError(409, JOB_TYPE_LOCKED_MESSAGE, { code: JOB_TYPE_LOCKED_CODE })
    }
    return { user: patchMockAccountUser(token, { jobType: body.jobType }) }
  },

  // N-05 저장된 입력·완료 현황·불러온 대안 데이터 조회.
  'GET /api/members/me/financial-input': ({ token }) => {
    const user = requireUserWithJob(token)
    return {
      input: structuredClone(savedInputOf(user)),
      status: statusOf(user),
      altData: structuredClone(getImportedAltData(user.userId)),
      savedBaseMonths: savedBaseMonthsOf(user),
    }
  },

  // N-05-9 내 정보 제공 동의 목록 — 철회한 동의도 이력으로 함께 보낸다(화면이 유효한 동의만 골라 쓴다).
  'GET /api/members/me/consents': ({ token }) => {
    const user = requireUserWithJob(token)
    return { items: structuredClone(listConsents(user.userId)) }
  },

  // N-05-9 항목 하나에 동의 — 대안 데이터 5종의 제공 기관·항목만 받는다. 같은 항목에 이미 유효한 동의가 있으면 그 동의를 돌려준다.
  'POST /api/members/me/consents': ({ body, token }) => {
    const user = requireUserWithJob(token)
    if (body?.consentTypeCode !== ALT_DATA_CONSENT_TYPE) throw new ApiError(400, '동의 종류를 확인해 주세요.')
    const source = ALT_DATA_SOURCES.find(
      (item) => item.consent.providerCode === body.providerCode && item.consent.itemCode === body.itemCode,
    )
    if (!source) throw new ApiError(400, '제공 기관과 항목을 확인해 주세요.')
    const consent = findActiveConsent(user.userId, source.consent) ?? createConsent(user.userId, source.consent)
    registerConsentDeleteHandler(consent.consentId)
    return { consentId: consent.consentId, agreedAt: consent.agreedAt }
  },

  // N-05 입력 저장 — 기준월과 직군을 확인하고 기준월별로 저장한다. 같은 기준월이면 덮어쓴다(D-16).
  // FP-86: 서버처럼 화면과 같은 규칙으로 다시 검사하고, 오류가 있으면 400과 칸별 오류(fieldErrors)를 돌려준다.
  'PUT /api/members/me/financial-input': ({ body, token }) => {
    const user = requireUserWithJob(token)
    validateInputBody(body, user.jobType)
    const savedAt = storeInput(user.userId, user.jobType, body)
    return { savedAt, status: statusOf(user, body.baseMonth), savedBaseMonths: savedBaseMonthsOf(user) }
  },

  // N-05-8 점수 산출(B팀 명세서 v0.2 3-1 RPT-01) — 실제 계산 없이 mock 점수를 돌려준다. SCORED면 '점수 있음'으로 바꾼다(N-01-2).
  // - requestId가 없거나 소문자 UUID가 아니면 400
  // - 같은 회원의 같은 requestId면 처음 결과를 그대로, 다른 회원이 쓴 requestId면 409 REQUEST_ID_CONFLICT
  // - 완료 현황 6개가 덜 찼거나 대안 데이터 5종 중 유효한 동의가 빠졌으면 409 INPUT_INCOMPLETE(팀 결정: 입력이 덜 차면 서버가 409로 막는다)
  'POST /api/members/me/score-calculation': ({ body, token }) => {
    const user = requireUserWithJob(token)
    const requestId = body?.requestId
    const previous = previousScoreOf(user, requestId)
    if (previous) return previous
    failNetworkOnce()
    if (!isInputComplete(statusOf(user)) || !hasAllAltDataConsents(user)) {
      throw new ApiError(409, '입력 완료 현황 6개 항목을 모두 채워 주세요.', { code: SCORE_ERROR_CODES.INPUT_INCOMPLETE })
    }
    const response = buildScoreResponse(user, requestId)
    recordScore(token, user.userId, user.jobType, requestId, response)
    return structuredClone(response)
  },

  // FP-322 MEM-09 N-04-8 직군 변경 확정(서버 JobChangeService와 같은 규칙) — 새 직군·새 입력으로 점수를 내고, SCORED일 때만
  // 직군·입력·산출 기록을 바꾼다. 산출 불가(NOT_SCORABLE)·오류면 아무것도 남기지 않는다(서버는 한 트랜잭션을 되돌린다).
  'POST /api/members/me/job-change': ({ body, token }) => {
    const user = requireUserWithJob(token)
    const requestId = body?.requestId
    const previous = previousScoreOf(user, requestId)
    const nextJobType = body?.jobType
    if (previous) {
      // FP-322 같은 직군 변경 요청의 재전송만 처음 결과 — 일반 산출·다른 직군의 번호면 409(직군이 안 바뀌었는데 화면만 바뀌지 않게).
      const first = scoreResults.get(requestId)
      if (!first.jobChange || first.jobType !== nextJobType || user.jobType !== nextJobType) {
        throw new ApiError(409, '이미 쓰인 요청 번호입니다.', { code: SCORE_ERROR_CODES.REQUEST_ID_CONFLICT })
      }
      return previous
    }
    if (!Object.values(JOB_TYPES).includes(nextJobType)) {
      throw new ApiError(400, '직군을 선택해 주세요.', { code: 'INVALID_INPUT', fieldErrors: [{ field: 'jobType', message: '직군을 선택해 주세요.' }] })
    }
    if (nextJobType === user.jobType) {
      throw new ApiError(400, SAME_JOB_TYPE_MESSAGE, {
        code: SAME_JOB_TYPE_CODE,
        fieldErrors: [{ field: 'jobType', message: SAME_JOB_TYPE_MESSAGE }],
      })
    }
    // 점수는 저장한 기준월 중 가장 최근 달로 내므로, 그보다 앞 달로는 바꿀 수 없다(옛 직군 입력으로 계산되지 않게).
    const latest = savedBaseMonthsOf(user).at(-1)
    const input = body?.input
    if (latest && input?.baseMonth && input.baseMonth < latest) {
      throw invalidInputError([{ field: BASE_MONTH_FIELD.key, message: `직군을 바꿀 때는 기준월을 ${latest} 이후로 입력해 주세요.` }])
    }
    validateInputBody(input, nextJobType)
    failNetworkOnce()
    const status = {
      sections: getSectionStatus(input, getSectionsForJob(nextJobType)),
      altData: statusOf(user).altData,
    }
    if (!isInputComplete(status) || !hasAllAltDataConsents(user)) {
      throw new ApiError(409, '입력 완료 현황 6개 항목을 모두 채워 주세요.', { code: SCORE_ERROR_CODES.INPUT_INCOMPLETE })
    }
    const response = buildScoreResponse(user, requestId)
    if (response.gradeStatusCode !== GRADE_STATUS.SCORED) return structuredClone(response)
    patchMockAccountUser(token, { jobType: nextJobType })
    storeInput(user.userId, nextJobType, input)
    recordScore(token, user.userId, nextJobType, requestId, response, true)
    return structuredClone(response)
  },

  ...altDataHandlers,
})
