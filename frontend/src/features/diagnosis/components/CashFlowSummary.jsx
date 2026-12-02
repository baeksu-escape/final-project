// N-21-9 예측 결과 요약 — 예측 기간 누적 여유 자금, 가장 빠듯한 달, 월 지출 구성(CASH-04). 예상 점수 카드는 11/25 팀 결정으로 뺐다.
const signed = (v) => `${v > 0 ? '+' : v < 0 ? '−' : '±'}${Math.abs(Math.round(v)).toLocaleString('ko-KR')}`
const monthLabel = (baseMonth) => `${Number(String(baseMonth).slice(5, 7))}월`

const won = (v) => (Number.isFinite(v) ? `${Math.round(v).toLocaleString('ko-KR')}원` : '—')

// N-21-5 월 지출 구성의 항목 한 줄 — 목록이 있으면 접힌 줄(합계 줄 문구 그대로)을 펼쳐 항목을 보여 주고, 없으면 금액만 보여 준다.
function BreakdownRow({ label, amount, items }) {
  const summary = <>{label} <b className="num">{won(amount)}</b></>
  if (!items?.length) return <span className="cf-hint">{summary}</span>
  return <details className="cf-hint"><summary>{summary}</summary><ul>{items.map((item, index) => <li key={index}>{item.text}</li>)}</ul></details>
}

// N-21-3 할부·정기결제·기타 항목 이름 — 서버 expenseCategory는 저장된 한글 이름(예: "의료비")이라 그대로 쓰고(할부·정기결제는 NULL), 비어 있으면 그룹 이름 → "기타"다. 설명이 비어 있으면 괄호를 붙이지 않는다.
// 서버가 정한 순서(금액 큰 순)를 그대로 쓰며 화면에서 다시 정렬하지 않는다.
const GROUP_LABELS = { INSTALLMENT: '할부', SUBSCRIPTION: '정기결제', OTHER: '기타' }
const otherItemText = (item) => {
  const category = item.category?.trim()
  const name = category || GROUP_LABELS[item.groupCode] || '기타'
  const description = item.description?.trim()
  return `${name}${description ? `(${description})` : ''} ${won(item.monthlyAmount)}`
}

// N-21-3 대출 항목 이름 — 이름이 없으면 "대출"이고, 같은 이름이 둘 이상이면 받은 순서대로 번호를 붙인다("신용대출 1 320,000원"). 순서는 서버(LOAN_ID 순) 그대로다.
const loanItemTexts = (items) => {
  const names = items.map((item) => item.loanTypeName?.trim() || '대출')
  const seen = {}
  return items.map((item, index) => {
    const name = names[index]
    seen[name] = (seen[name] ?? 0) + 1
    const numbered = names.filter((other) => other === name).length > 1 ? `${name} ${seen[name]}` : name
    return { text: `${numbered} ${won(item.monthlyPaymentAmount)}` }
  })
}

// N-21-5 월 지출 구성 카드 — 월 고정 지출·월 원리금(대출 상환)·할부·정기결제·기타와 합계를 보여 주고, 원리금·기타는 항목(N-21-3)을 펼쳐 볼 수 있다. 간편결제는 합계에 넣지 않는다.
// 월 고정 지출은 마지막으로 예측에 적용된 조건 값, 나머지는 마지막으로 성공한 예측 응답의 기준값(서버가 항목 목록 합으로 계산)이다. 값이 하나라도 없으면 합계는 "—", 조건만 바뀐 상태면 그래프처럼 흐리게 보인다.
function ExpenseBreakdown({ baseline, fixedExpenseAmount, stale }) {
  const parts = [fixedExpenseAmount, baseline?.monthlyPaymentAmount, baseline?.otherExpenseAmount]
  const total = parts.every(Number.isFinite) ? parts.reduce((sum, v) => sum + v, 0) : null
  return (
    <div className={stale ? 'cf-summary__item cf-summary__item--wide cf-chart-wrap--stale' : 'cf-summary__item cf-summary__item--wide'}>
      {/* 위 두 칸과 같은 모양 — 제목 위, 큰 총액 아래. 얇은 선 밑에 세부 3항목을 가로 한 줄로 */}
      <div className="cf-summary__total">
        <span className="cf-hint">월 지출 구성</span>
        <strong className="cf-big">{won(total)}</strong>
      </div>
      <div className="cf-breakdown">
        <span className="cf-hint">월 고정 지출 <b className="num">{won(fixedExpenseAmount)}</b></span>
        <BreakdownRow label="월 원리금(대출 상환)" amount={baseline?.monthlyPaymentAmount}
          items={baseline?.loanPaymentItems ? loanItemTexts(baseline.loanPaymentItems) : []} />
        <BreakdownRow label="할부·정기결제·기타" amount={baseline?.otherExpenseAmount}
          items={baseline?.otherExpenseItems?.map((item) => ({ text: otherItemText(item) }))} />
      </div>
    </div>
  )
}

export default function CashFlowSummary({ result, baseline, fixedExpenseAmount, stale }) {
  const { cumulativeSurplusAmount, tightestMonth } = result
  const expenseBaseline = result.expenseBaseline ?? baseline
  const deficit = expenseBaseline?.pastDeficitMonthsCount
  return (
    <div className="cf-summary">
      {/* 위 두 칸은 같은 폭·높이 — 이름 위, 금액 아래. 마이너스(부족) 금액은 빨강, 누적 여유 자금이 플러스면 초록, 나머지는 기본 글자색 */}
      <div className="cf-summary__item cf-summary__stat">
        <span className="cf-hint">예측 기간 누적 여유 자금</span>
        <strong className={cumulativeSurplusAmount < 0 ? 'cf-big cf-neg' : cumulativeSurplusAmount > 0 ? 'cf-big cf-pos' : 'cf-big'}>{signed(cumulativeSurplusAmount)}원</strong>
      </div>
      <div className="cf-summary__item cf-summary__stat">
        <span className="cf-hint">{tightestMonth ? `가장 빠듯한 달은 ${monthLabel(tightestMonth.baseMonth)}` : '가장 빠듯한 달'}</span>
        <strong className={tightestMonth?.netAmount < 0 ? 'cf-big cf-neg' : 'cf-big'}>{tightestMonth ? `${signed(tightestMonth.netAmount)}원` : '—'}</strong>
      </div>
      <ExpenseBreakdown baseline={expenseBaseline} fixedExpenseAmount={fixedExpenseAmount} stale={stale} />
      {/* N-21-6 서버가 대출 원리금을 뺀 월 지출로 센 값이라 위 지출 구성 합계와 기준이 다르다. 줄은 값이 없어도 자리를 유지한다. */}
      <p className="cf-summary__note">최근 12개월 중 소득이 월 지출(대출 상환 제외)보다 적었던 달 {Number.isFinite(deficit) ? `${deficit}개월` : '—'}</p>
    </div>
  )
}
