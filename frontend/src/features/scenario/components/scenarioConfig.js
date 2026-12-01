// N-17-2 시나리오 입력 설정 — 상황 카드·빠른 선택 칩·직접 입력 범위는 화면 시안 값이다(시연 설정, 계산 규칙 아님).
export const BASE_PRESET = { id: 'base', ratePctPoint: 0, incomePct: 0, expensePct: 0 }

// N-17-2 직접 입력 범위(input*)는 서버 검사 범위와 같다. 금리는 [−]/[+]로 step(0.25%p)씩 바꾼다.
export const SCENARIO_FIELDS = [
  { key: 'ratePctPoint', label: '대출 금리', unit: '%p', step: 0.25, inputMin: -5, inputMax: 10 },
  // N-17-2 기준 금액이 있는 소득·지출은 현재 금액을 원 단위로 입력받고 퍼센트로 변환한다.
  { key: 'incomePct', label: '월 소득', baseKey: 'monthlyIncomeAmount', unit: '%', inputMin: -100, inputMax: 100 },
  { key: 'expensePct', label: '월 지출', baseKey: 'monthlyExpenseAmount', unit: '%', inputMin: -50, inputMax: 100 },
]

const KEYS = SCENARIO_FIELDS.map((field) => field.key)

// N-17-2 빠른 선택 칩 — 금리는 %p, 소득은 %, 지출은 원(지금 지출에서 더하고 빼서 %로 바꾼다). 0은 "그대로".
export const RATE_CHIPS = [-1, -0.5, 0, 0.5, 1, 2]
export const INCOME_CHIPS = [-30, -20, -10, 0, 10]
export const EXPENSE_CHIPS = [-100_000, 0, 100_000, 300_000, 500_000]

// N-17-2 자주 해보는 상황 4개 — 한 가지만 바꾸고 나머지는 지금 그대로 둔다.
// 지출 +30만 원은 지금 월 지출 대비 %로 바꿔 보내므로 지출 기준값이 없으면 고를 수 없다(needs).
export const EASY_PRESETS = [
  { id: 'income-down', icon: 'wallet', title: '월급이 줄면?', desc: '월 소득 −20%', needs: 'monthlyIncomeAmount', values: () => ({ incomePct: -20 }) },
  { id: 'rate-up', icon: 'percent', title: '금리가 오르면?', desc: '대출 금리 +1.0%p', values: () => ({ ratePctPoint: 1 }) },
  { id: 'expense-up', icon: 'receipt', title: '지출이 늘면?', desc: '월 지출 +30만 원', needs: 'monthlyExpenseAmount',
    values: (baseline) => ({ expensePct: pctFromAmount(baseline.monthlyExpenseAmount, baseline.monthlyExpenseAmount + 300_000) }) },
  { id: 'job-loss', icon: 'briefcase', title: '일이 끊기면?', desc: '월 소득 0원', needs: 'monthlyIncomeAmount', values: () => ({ incomePct: -100 }) },
]
// 퍼센트가 그 항목의 입력 범위(서버 검사 범위) 안인지.
export const inRange = (field, pct) => Number.isFinite(pct) && pct >= field.inputMin && pct <= field.inputMax

// 상황 카드를 고를 수 없는 이유(고를 수 있으면 빈 문자열) — 퍼센트로 바꿀 기준 금액이 있어야 하고, 바꾼 값이 입력 범위 안이어야 한다.
// 예: 월 지출이 20만 원이면 +30만 원은 +150%라 범위(−50~+100%)를 넘어, 카드를 막고 이유를 보여 준다(PR #211 리뷰).
export function presetUnavailableReason(preset, baseline) {
  if (preset.needs && !(Number.isFinite(baseline?.[preset.needs]) && baseline[preset.needs] > 0)) return '저장된 금액이 없어 고를 수 없어요'
  const values = preset.values(baseline)
  const over = SCENARIO_FIELDS.find((field) => field.key in values && !inRange(field, values[field.key]))
  return over ? `지금 ${over.label}로는 바꿀 수 있는 범위(−${Math.abs(over.inputMin)}~+${over.inputMax}%)를 넘어요` : ''
}
export const presetScenario = (preset, baseline) => ({ ...presetValues(BASE_PRESET), ...preset.values(baseline) })

// N-17-2 기준 금액이 있는 항목은 현재 원 금액을 계산하고, 없으면 null을 돌려준다.
export const baseAmountOf = (field, baseline) => {
  const amount = field.baseKey ? baseline?.[field.baseKey] : null
  return Number.isFinite(amount) && amount > 0 ? amount : null
}
// 퍼센트 ↔ 금액 변환. 금액은 원 단위 반올림. 퍼센트는 반올림하지 않는다 — 반올림하면 입력 중인 작은 금액(예: '1')이
// −100%로 바뀌어 칸에 0이 보이므로, 입력한 금액이 그대로 돌아오게 그대로 둔다(서버는 소수 퍼센트를 받는다).
export const amountFromPct = (base, pct) => Math.round(base * (1 + pct / 100))
export const pctFromAmount = (base, amount) => (amount / base - 1) * 100
// 허용 금액 범위 — 퍼센트 입력 범위(inputMin~inputMax)를 지금 금액에 적용한 값이다.
export const amountRange = (field, base) => [amountFromPct(base, field.inputMin), amountFromPct(base, field.inputMax)]

// N-17-2 화면에서 막는 입력 검사(최종 검사는 서버가 한다). 문제가 없으면 빈 문자열.
// N-17-2 기준 금액이 있으면 직접 입력이 가능한 원 단위 범위를 계산한다.
export function scenarioInputError(scenario, baseline = null) {
  for (const field of SCENARIO_FIELDS) {
    const value = scenario[field.key]
    if (value === null || value === undefined) return `${field.label}을(를) 입력해 주세요.`
    if (!Number.isFinite(value) || value < field.inputMin || value > field.inputMax) {
      const base = baseAmountOf(field, baseline)
      if (base) {
        const [min, max] = amountRange(field, base)
        return `${field.label}은(는) ${min.toLocaleString('ko-KR')}~${max.toLocaleString('ko-KR')}원 사이로 입력해 주세요.`
      }
      return `${field.label}은(는) ${field.inputMin}~${field.inputMax}${field.unit} 사이로 입력해 주세요.`
    }
  }
  return ''
}

export const presetValues = (preset) => Object.fromEntries(KEYS.map((key) => [key, preset[key]]))
