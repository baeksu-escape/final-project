import { calculateAssetDebt } from '../utils/financeCalculations.js'

const validAmount = (value) => value === null || (Number.isSafeInteger(value) && value >= 0)

// N-16·N-20·N-21 응답의 월·원 단위와 미입력 NULL을 검증해 화면 공통 데이터로 맞춘다.
export function adaptAssetDebtData(raw) {
  const amountKeys = ['totalAssetAmount','annualIncomeAmount','totalDebtAmount','annualPaymentAmount']
  if (!raw || !amountKeys.every((key) => Object.hasOwn(raw, key) && validAmount(raw[key]))) {
    throw new Error('자산·부채 응답의 금액이 올바르지 않습니다.')
  }
  if (!Array.isArray(raw.loans)) throw new Error('대출 목록 응답이 올바르지 않습니다.')
  const loans = raw.loans.map((loan) => {
    const loanKeys = ['loanTypeName','balanceAmount','annualRatePct','rateTypeCode','remainingMonths','monthlyPaymentAmount']
    if (!loan || typeof loan !== 'object' || !loanKeys.every((key) => Object.hasOwn(loan, key))) throw new Error('대출 항목 응답이 올바르지 않습니다.')
    return {
      loanId: idOrNull(loan.loanId), loanTypeName: stringOrNull(loan.loanTypeName), balanceAmount: amountOrNull(loan.balanceAmount), annualRatePct: finiteOrNull(loan.annualRatePct),
      rateTypeCode: stringOrNull(loan.rateTypeCode), remainingMonths: integerOrNull(loan.remainingMonths), monthlyPaymentAmount: amountOrNull(loan.monthlyPaymentAmount),
    }
  })
  if (!Object.hasOwn(raw, 'peer') || !Array.isArray(raw.assumptions) || raw.assumptions.some((value) => typeof value !== 'string')) throw new Error('시연 가정 응답이 올바르지 않습니다.')
  const workerPeer = adaptPeer(raw.peer)
  // N-15-2 연령대 평균의 형식 오류를 표본 부족과 구분하고, 검증한 값을 다시 변환할 때도 오류 표시를 유지한다.
  const agePeer = adaptAgePeer(raw.peer?.agePeer)
  const peer = workerPeer === null ? null : {
    ...workerPeer,
    agePeer,
    agePeerInvalid: agePeer === null && (raw.peer.agePeer != null || raw.peer.agePeerInvalid === true),
    peerFailed: raw.peer.peerFailed ?? false,
    // 연령대 이름표용 코드 — 모양이 틀려도 화면 전체를 막지 않고 이름만 비운다
    ageBandCode: typeof raw.peer.ageBandCode === 'string' ? raw.peer.ageBandCode : null,
  }
  return { totalAssetAmount: raw.totalAssetAmount ?? null, annualIncomeAmount: raw.annualIncomeAmount ?? null,
    totalDebtAmount: raw.totalDebtAmount ?? null, annualPaymentAmount: raw.annualPaymentAmount ?? null, loans,
    peer, assumptions: Array.isArray(raw.assumptions) ? raw.assumptions : [],
    derived: calculateAssetDebt(raw, {}) }
}

// N-21-3 월 지출 구성 목록(서버 baseOtherExpenseItems·baseLoanItems)을 화면 모양으로 옮긴다.
// 배열이 아니거나(필드가 아직 없는 서버 포함) 항목 금액이 0 이상 정수가 아니면 화면 오류로 만들지 않고 빈 목록으로 둔다.
const isAmount = (value) => Number.isSafeInteger(value) && value >= 0
// 문자열이 아닌 값은 null로 바꿔 넘긴다(화면이 문자열 함수를 쓰다 깨지지 않게).
const textOrNull = (value) => (typeof value === 'string' ? value : null)
function adaptOtherExpenseItems(list) {
  if (!Array.isArray(list) || !list.every((item) => item && isAmount(item.monthlyAmount))) return []
  return list.map((item) => ({ groupCode: textOrNull(item.expenseGroupCode), category: textOrNull(item.expenseCategory), description: textOrNull(item.description), monthlyAmount: item.monthlyAmount }))
}
function adaptLoanPaymentItems(list) {
  if (!Array.isArray(list) || !list.every((item) => item && isAmount(item.monthlyPaymentAmount))) return []
  return list.map((item) => ({ loanId: Number.isFinite(item.loanId) ? item.loanId : null, loanTypeName: textOrNull(item.loanTypeName), monthlyPaymentAmount: item.monthlyPaymentAmount }))
}

// N-21-5 예측 응답의 지출 구성은 기준값 조회와 같은 규칙으로 검증한다. 응답에 값이 빠진 경우 처음 조회한 기준값을 보완값으로 사용한다.
function adaptCashFlowSummary(raw = {}, fallback = {}) {
  const amount = (key, fallbackKey) => {
    const value = Object.hasOwn(raw, key) ? raw[key] : fallback[fallbackKey]
    return validAmount(value) ? value : null
  }
  const pastDeficitMonthsCount = Object.hasOwn(raw, 'pastDeficitMonthsCount')
    ? Number.isSafeInteger(raw.pastDeficitMonthsCount) && raw.pastDeficitMonthsCount >= 0 ? raw.pastDeficitMonthsCount : null
    : fallback.pastDeficitMonthsCount ?? null
  return {
    fixedExpenseAmount: amount('baseFixedExpenseAmount', 'fixedExpenseAmount'),
    otherExpenseAmount: amount('baseOtherExpenseAmount', 'otherExpenseAmount'),
    monthlyPaymentAmount: amount('baseMonthlyLoanPayment', 'monthlyPaymentAmount'),
    pastDeficitMonthsCount,
    otherExpenseItems: Object.hasOwn(raw, 'baseOtherExpenseItems') ? adaptOtherExpenseItems(raw.baseOtherExpenseItems) : fallback.otherExpenseItems ?? [],
    loanPaymentItems: Object.hasOwn(raw, 'baseLoanItems') ? adaptLoanPaymentItems(raw.baseLoanItems) : fallback.loanPaymentItems ?? [],
  }
}

// N-21 현금흐름 월별 기준 자료는 정확히 12개월 연속이어야 하며 NULL 소득은 그대로 둔다.
export function adaptCashFlowData(raw) {
  // 소득은 12개월 입력으로 확정(decisions.md 1-4)이라 정상 경로에서는 12개월이 온다. 그보다 짧으면 안전장치로 예측을 막고 0으로 채우지 않는다.
  if (raw && Array.isArray(raw.months) && raw.months.length < 12) throw new Error('저장된 소득이 12개월보다 적어 현금흐름을 예측할 수 없습니다.')
  if (!raw || !Array.isArray(raw.months) || raw.months.length !== 12
    || !['fixedExpenseAmount','otherExpenseAmount','monthlyPaymentAmount'].every((key) => Object.hasOwn(raw, key))) throw new Error('현금흐름 기준 자료는 12개월이 필요합니다.')
  const months = raw.months.map((month) => {
    if (!month || !Object.hasOwn(month, 'incomeAmount') || !/^\d{4}-(0[1-9]|1[0-2])$/.test(month.baseMonth) || !validAmount(month.incomeAmount)) throw new Error('월별 현금흐름 값이 올바르지 않습니다.')
    return { baseMonth: month.baseMonth, incomeAmount: month.incomeAmount ?? null }
  })
  for (let i=1;i<months.length;i++) if (nextMonth(months[i-1].baseMonth) !== months[i].baseMonth) throw new Error('현금흐름 기준 월이 연속되지 않습니다.')
  for (const key of ['fixedExpenseAmount','otherExpenseAmount','monthlyPaymentAmount']) if (!validAmount(raw[key])) throw new Error(`${key} 금액이 올바르지 않습니다.`)
  if (raw.currentScore != null && (!Number.isInteger(raw.currentScore) || raw.currentScore < 0 || raw.currentScore > 1000)) throw new Error('currentScore가 올바르지 않습니다.')
  // N-21-6 최근 12개월 중 적자 달 수(서버 pastDeficitMonthsCount). 없거나 올바르지 않으면 null이라 화면이 "—"로 보여 준다.
  const pastDeficitMonthsCount = Number.isSafeInteger(raw.pastDeficitMonthsCount) && raw.pastDeficitMonthsCount >= 0 ? raw.pastDeficitMonthsCount : null
  const summary = adaptCashFlowSummary({
    baseFixedExpenseAmount: raw.fixedExpenseAmount,
    baseOtherExpenseAmount: raw.otherExpenseAmount,
    baseMonthlyLoanPayment: raw.monthlyPaymentAmount,
    pastDeficitMonthsCount: raw.pastDeficitMonthsCount,
    baseOtherExpenseItems: raw.baseOtherExpenseItems,
    baseLoanItems: raw.baseLoanItems,
  })
  return { months, pastDeficitMonthsCount, ...summary,
    currentScore: raw.currentScore ?? null,
    assumptions: Array.isArray(raw.assumptions) && raw.assumptions.every((value) => typeof value === 'string') ? raw.assumptions : [] }
}

// N-21-5 DIAG-08-1 응답을 화면 결과 모양으로 바꾼다. 예상 점수 필드는 11/25 팀 결정으로 붙이지 않는다.
export function adaptCashFlowForecast(raw, baseline) {
  const rows = raw?.monthlyForecasts
  if (!Array.isArray(rows) || rows.length === 0 || typeof raw.worstForecastMonth !== 'string'
    || !Number.isSafeInteger(raw.worstNetCashFlow) || !Number.isSafeInteger(raw.totalAccumulatedSurplus)) throw new Error('현금흐름 전망 응답 형식이 올바르지 않습니다.')
  const forecastMonths = rows.map((row) => {
    if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(row.forecastYearMonth) || !Number.isSafeInteger(row.forecastIncome) || !Number.isSafeInteger(row.netCashFlow)) throw new Error('월별 전망 값이 올바르지 않습니다.')
    return { baseMonth: row.forecastYearMonth, incomeAmount: row.forecastIncome, netAmount: row.netCashFlow }
  })
  const first = rows[0]
  return { forecastMonths, monthlyExpenseAmount: first.forecastExpense + first.forecastLoanPayment,
    cumulativeSurplusAmount: raw.totalAccumulatedSurplus,
    tightestMonth: { baseMonth: raw.worstForecastMonth, netAmount: raw.worstNetCashFlow }, source: 'diag-08-1',
    expenseBaseline: adaptCashFlowSummary(raw, baseline) }
}

// 11/25 팀 결정으로 화면 미사용(함수는 남겨 둠). N-21-8 DIAG-09 응답을 화면 값으로 바꾼다. scorePath는 서버가 준 예상 점수 1개만 담으며, 차트가 예측 기간 마지막 달에 현재 점수(마지막 실적 달)와 직선으로 잇는다. 달마다 점수를 만들지 않는다.
// 납부 밀림 가정과 모델 변경을 안내한다. 점수 차이를 원인처럼 쓰지 않는다.
export function adaptExpectedScore(raw) {
  const isScore = (value) => Number.isInteger(value) && value >= 0 && value <= 1000
  if (!raw || !isScore(raw.currentScore) || raw.expectedScore != null && !isScore(raw.expectedScore) || typeof raw.paymentStatusApplied !== 'boolean') throw new Error('예상 점수 응답 형식이 올바르지 않습니다.')
  const notices = []
  if (raw.paymentStatusApplied) notices.push('최근 1년 30일 이상 연체 1회 추가로 가정')
  if (raw.modelVersion !== raw.baseModelVersion) notices.push('모델이 바뀌어 점수 차이가 클 수 있습니다.')
  if (raw.expectedScore == null) return { currentScore: raw.currentScore, endScore: null, paymentStatusApplied: raw.paymentStatusApplied, assumedDelinquencyCount: raw.assumedDelinquencyCount ?? null, scorePath: [], scoreNotices: notices, scoreError: '예상 점수를 계산할 수 없습니다(대안 결과 없음).' }
  return { currentScore: raw.currentScore, endScore: raw.expectedScore, paymentStatusApplied: raw.paymentStatusApplied, assumedDelinquencyCount: raw.assumedDelinquencyCount ?? null, scorePath: [{ score: raw.expectedScore }], scoreNotices: notices, scoreError: '' }
}

// 11/25 팀 결정으로 화면 미사용(함수는 남겨 둠). N-21-8 DIAG-09 실패 코드를 점수 영역에만 보여 줄 안내 문구로 바꾼다(전망 결과는 그대로 둔다).
export function describeExpectedScoreError(error) {
  const code = error?.data?.code
  if (error?.status === 404 && code === 'ASSESSMENT_NOT_FOUND') return '저장된 대안 점수가 없어 예상 점수를 계산할 수 없습니다.'
  if (error?.status === 409 && code === 'INPUT_INCOMPLETE') return error.data?.message ?? '저장된 입력이 부족해 예상 점수를 계산할 수 없습니다.'
  if (error?.status === 503) return '점수 계산 서버가 준비 중입니다. 잠시 후 다시 시도해 주세요.'
  return error?.message ?? '예상 점수를 계산하지 못했습니다.'
}

export function validateForecastConditions(conditions) {
  if (![3,6,12].includes(conditions?.months)) return '예측 기간은 3·6·12개월 중에서 선택해 주세요.'
  if (!Number.isSafeInteger(conditions?.incomeVariationPct) || conditions.incomeVariationPct < 0 || conditions.incomeVariationPct > 200) return '소득 변동 폭은 0~200% 정수여야 합니다.'
  if (!Number.isSafeInteger(conditions?.fixedExpenseAmount) || conditions.fixedExpenseAmount < 0) return '월 고정 지출은 0 이상의 원 단위 정수여야 합니다.'
  return ''
}

// N-15-2 연령대 평균만 형식이 틀리면 그 평균을 비우고 나머지 화면은 유지한다.
function adaptAgePeer(peer) {
  try { return adaptPeer(peer ?? null) } catch { return null }
}

function adaptPeer(peer) {
  if (peer === null) return null
  if (!peer || typeof peer !== 'object' || !['memberCount','annualIncomeAmount','totalAssetAmount','totalDebtAmount'].every((key) => Object.hasOwn(peer, key))) throw new Error('직군 평균 응답이 올바르지 않습니다.')
  return { memberCount: amountOrNull(peer.memberCount), annualIncomeAmount: amountOrNull(peer.annualIncomeAmount), totalAssetAmount: amountOrNull(peer.totalAssetAmount), totalDebtAmount: amountOrNull(peer.totalDebtAmount) }
}
function amountOrNull(value) { if (!validAmount(value)) throw new Error('원 단위 금액 응답이 올바르지 않습니다.'); return value ?? null }
function finiteOrNull(value) { if (value == null) return null; if (!Number.isFinite(value) || value < 0) throw new Error('금리 응답이 올바르지 않습니다.'); return value }
function integerOrNull(value) { if (value == null) return null; if (!Number.isSafeInteger(value) || value < 0) throw new Error('남은 기간 응답이 올바르지 않습니다.'); return value }
function stringOrNull(value) { if (value == null) return null; if (typeof value !== 'string') throw new Error('대출 종류 응답이 올바르지 않습니다.'); return value }
function idOrNull(value) { if (value == null || typeof value === 'string' || Number.isSafeInteger(value)) return value ?? null; throw new Error('대출 식별자 응답이 올바르지 않습니다.') }
function nextMonth(month) { const [year,number]=month.split('-').map(Number); return number===12 ? `${year+1}-01` : `${year}-${String(number+1).padStart(2,'0')}` }
