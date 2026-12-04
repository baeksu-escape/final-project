// N-37-4 이자 미리 계산 — 상환 방식 세 가지의 월 상환액·총 이자를 구하는 순수 함수(12/02). 서버·DB를 쓰지 않는다.
// 금액은 원, 금리는 연 %, 기간은 개월. 계산은 월 단위 이자(연 금리 ÷ 12)이고 수수료·인지세·중도상환 비용은 넣지 않는다.
// 결과는 원 단위로 반올림한 예시 값이며 실제 심사·약정 금액과 다를 수 있다.
export const REPAYMENT = Object.freeze({ EQUAL_PAYMENT: '원리금균등', EQUAL_PRINCIPAL: '원금균등', BULLET: '만기일시' })
export const REPAYMENT_OPTIONS = Object.freeze(Object.values(REPAYMENT).map((value) => ({ value, label: value })))

// 입력이 계산할 수 있는 값인지 — 금액·기간은 양의 정수, 금리는 0 이상 유한수
export function isCalculable(principal, annualRatePct, months) {
  return Number.isInteger(principal) && principal > 0 && Number.isInteger(months) && months > 0
    && Number.isFinite(annualRatePct) && annualRatePct >= 0
}

// 상환 방식 하나의 결과 — { firstPayment: 첫 달 낼 돈, lastPayment: 마지막 달 낼 돈, totalInterest: 총 이자 }
// 원리금균등은 매달 같은 금액(첫 달 = 마지막 달), 원금균등은 첫 달이 가장 크고 갈수록 줄며, 만기일시는 매달 이자만 내고 원금은 마지막 달에 갚는다.
export function calcRepayment(method, principal, annualRatePct, months) {
  if (!isCalculable(principal, annualRatePct, months)) return null
  const rate = annualRatePct / 100 / 12
  if (method === REPAYMENT.EQUAL_PAYMENT) {
    // 금리 0%이면 공식의 분모가 0이라 원금만 n등분한다
    const payment = rate === 0 ? principal / months : (principal * rate * (1 + rate) ** months) / ((1 + rate) ** months - 1)
    return { firstPayment: Math.round(payment), lastPayment: Math.round(payment), totalInterest: Math.round(payment * months - principal) }
  }
  if (method === REPAYMENT.EQUAL_PRINCIPAL) {
    const monthlyPrincipal = principal / months
    return {
      firstPayment: Math.round(monthlyPrincipal + principal * rate),
      lastPayment: Math.round(monthlyPrincipal + (principal / months) * rate),
      // 남은 원금이 principal, principal(1-1/n), … 순으로 줄어 이자 합이 rate × principal × (n + 1) / 2
      totalInterest: Math.round((rate * principal * (months + 1)) / 2),
    }
  }
  if (method === REPAYMENT.BULLET) {
    const interest = principal * rate
    return { firstPayment: Math.round(interest), lastPayment: Math.round(interest + principal), totalInterest: Math.round(interest * months) }
  }
  return null
}

// 상품 기간 글자("12~60개월(시연)")에서 개월 범위를 읽는다. 못 읽으면 null — 호출하는 쪽이 기본 범위를 쓴다.
// shortcut: 서버가 기간을 숫자로 주지 않아 글자에서 읽는다. 상품 응답에 termMinMonths·termMaxMonths가 생기면 그 값으로 바꾼다.
export function parseTermMonths(termText) {
  const range = /(\d+)\s*~\s*(\d+)\s*개월/.exec(termText ?? '')
  if (range) return { min: Number(range[1]), max: Number(range[2]) }
  const single = /(\d+)\s*개월/.exec(termText ?? '')
  return single ? { min: Number(single[1]), max: Number(single[1]) } : null
}

// 만원 단위로 짧게 — 98만 원, 97.5만 원, 1억 2,000만 원. 만 원 미만은 원 단위로 보인다.
export function formatWon(amount) {
  if (!Number.isFinite(amount)) return '—'
  const rounded = Math.round(amount)
  if (Math.abs(rounded) < 10_000) return `${rounded.toLocaleString('ko-KR')}원`
  const man = Math.round(rounded / 1_000) / 10
  const eok = Math.floor(man / 10_000)
  const rest = Math.round((man - eok * 10_000) * 10) / 10
  const manText = rest.toLocaleString('ko-KR')
  return eok > 0 ? `${eok.toLocaleString('ko-KR')}억${rest > 0 ? ` ${manText}만` : ''} 원` : `${manText}만 원`
}
