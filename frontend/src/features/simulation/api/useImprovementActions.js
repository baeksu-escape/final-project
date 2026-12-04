import { useEffect, useState } from 'react'
import { DEDUCTION_ACTIONS, MONEY_FIELDS, SLIDER_FIELDS, addDeductionExamples, toSimulationChanges } from '../adapters/simulationAdapter.js'
import { getSimulationInputs, recalculateCreditCare } from './simulationApi.js'

// N-18-8·9 "이런 것부터 바꿔볼 수 있어요"(신용 리포트) — 실제로 점수가 가장 많이 오르는 예시 3개를 시뮬레이터 계산으로 고른다(12/01).
// 1) SIM-01로 내 현재 값을 읽고, 2) 예시 값이 정해진 항목(DEDUCTION_ACTIONS의 key·value — 시뮬레이터 감점 카드와 같은 규칙) 중
//    지금보다 나아지는 것만 SIM-02로 하나씩 다시 계산해 '예상 변화'(바꾼 뒤 점수 − 지금 점수)를 구한다. 저장하지 않는 시연 계산이다.
//    시뮬레이터 감점 카드에 예시가 없는 직접 입력 항목 2개(간편결제 건수·대출 잔액)도 아래 목표 값으로 함께 계산한다(12/01 범영 결정).
// 3) 오르는 것만 큰 순서로 3개. 모자라면 EXAMPLE_ACTIONS(계산이 아닌 고정 예시, 화면에 '예시' 뱃지)로 채운다(12/01 범영 결정).
// shortcut: 리포트를 열 때마다 후보 수(최대 9개)만큼 SIM-02를 부른다. 느려지면 서버에서 한 번에 계산하는 API로 바꾼다.
const FIELDS = Object.fromEntries([...SLIDER_FIELDS, ...MONEY_FIELDS].map((field) => [field.key, field]))
const MAX = 3

// 같은 회원·같은 기준 평가와 저장값·출발 점수면 이전 계산 결과를 다시 쓴다(리포트를 열 때마다 SIM-02를 최대 9번 부르지 않게 한다).
// SIM-01의 기준 평가·입력·점수가 달라지면 다시 계산한다. 실패는 저장하지 않는다. 새로고침하면 사라지는 메모리 캐시다.
const resultCache = new Map()

// 직접 입력 항목의 목표 값 — 지금보다 나아질 때만 후보가 된다(null이면 후보 아님). 대출 잔액은 절반을 만원 단위로 내린다
const EXTRA_TARGETS = Object.freeze({
  easyPayMonthlyCount: (now) => (now < 20 ? 20 : null),
  loanBalance: (now) => (now > 0 ? Math.floor(now / 2 / 10000) * 10000 : null),
})

// 빈칸 채우기용 고정 예시 — 시뮬레이터로 계산할 수 없는 소득·지출·납부 기록 항목. 점수는 계산값이 아닌 예시이며 화면에 '예시' 뱃지를 단다.
// 계산된 줄이 3개를 채우면 나오지 않는다.
export const EXAMPLE_ACTIONS = Object.freeze([
  { id: 'example-expense-ratio', title: '소득 대비 지출 비율 낮추기', detail: '지출을 소득의 절반 아래로', gain: 9 },
  { id: 'example-month-end', title: '월말 잔액 지키기', detail: '매달 100만 원 이상 남기면', gain: 6 },
  { id: 'example-payment-record', title: '납부 내역 제출하기', detail: '건강보험·통신비 최근 6개월치', gain: 5 },
])

const formatInput = (key, value) => {
  if (value === null || value === undefined) return '—'
  const unit = FIELDS[key]?.unit
  return unit ? `${value}${unit}` : `${Number(value).toLocaleString('ko-KR')}원`
}

export async function loadImprovementActions(userId) {
  // SIM-01은 가벼워 매번 읽고, 값이 그대로면 무거운 SIM-02 계산은 건너뛴다. 진행 중인 계산도 같이 쓴다.
  const base = await getSimulationInputs(userId)
  const key = JSON.stringify([base.baseRequestId, base.currentScore, base.inputs])
  const cached = resultCache.get(userId)
  if (cached?.key === key) return cached.promise
  let partialFailure = false
  const promise = computeImprovementActions(base.inputs, () => { partialFailure = true }).then((items) => {
    if (partialFailure && resultCache.get(userId)?.promise === promise) resultCache.delete(userId)
    return items
  })
  resultCache.set(userId, { key, promise })
  // 실패한 결과는 남기지 않아 다음에 다시 시도한다
  promise.catch(() => { if (resultCache.get(userId)?.promise === promise) resultCache.delete(userId) })
  return promise
}

// N-18-8·N-18-9 바꿀 수 있는 후보별 점수 변화를 계산하고 표시할 항목을 고른다.
// 일부 후보가 실패하면 성공한 결과는 보여 주고 캐시에서 제외하도록 알린다.
async function computeImprovementActions(baseline, onPartialFailure) {
  // 예시가 있는 항목 전부를 후보로 — 감점 상위 3개에 없더라도 바꾸면 오를 수 있다. 저장값보다 나아지는 예시만 남는다(addDeductionExamples 규칙).
  const candidates = [
    ...(addDeductionExamples(Object.keys(DEDUCTION_ACTIONS).map((featureCode) => ({ featureCode, label: featureCode, shapScore: 0 })), baseline, baseline) ?? [])
      .filter((item) => item.editable)
      .map((item) => ({ id: item.featureCode, key: Object.keys(item.example)[0], target: Object.values(item.example)[0] })),
    ...Object.entries(EXTRA_TARGETS)
      .filter(([key]) => Number.isFinite(baseline?.[key]))
      .map(([key, toTarget]) => ({ id: key, key, target: toTarget(baseline[key]) }))
      .filter((item) => item.target !== null),
  ]
  const settled = await Promise.allSettled(candidates.map(async ({ id, key, target }) => {
    const response = await recalculateCreditCare({ changes: toSimulationChanges({ ...baseline, [key]: target }, baseline) })
    return { id, kind: 'SCORE', title: FIELDS[key]?.label ?? key, detail: `지금 ${formatInput(key, baseline[key])} → ${formatInput(key, target)}`,
      gain: response.after.score - response.before.score }
  }))
  if (settled.some((result) => result.status === 'rejected')) onPartialFailure()
  // 계산에 실패한 후보는 조용히 뺀다(다른 후보는 그대로 보여 준다). 전부 실패하면 '예시 없음'이 아니라 실패로 알린다
  if (candidates.length > 0 && settled.every((result) => result.status === 'rejected')) throw settled[0].reason
  const scored = settled.filter((result) => result.status === 'fulfilled' && result.value.gain > 0).map((result) => result.value)
    .sort((a, b) => b.gain - a.gain).slice(0, MAX)

  const examples = EXAMPLE_ACTIONS.map((item) => ({ ...item, kind: 'EXAMPLE' }))
  return [...scored, ...examples].slice(0, MAX)
}

// 화면용 상태 — { status: 'loading' | 'done' | 'error', items }
export function useImprovementActions(userId) {
  const [state, setState] = useState({ key: null, status: 'loading', items: [] })
  useEffect(() => {
    if (userId == null) return undefined
    let alive = true
    loadImprovementActions(userId).then(
      (items) => alive && setState({ key: userId, status: 'done', items }),
      () => alive && setState({ key: userId, status: 'error', items: [] }),
    )
    return () => { alive = false }
  }, [userId])
  return state.key === userId ? state : { status: 'loading', items: [] }
}
