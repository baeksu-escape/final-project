import { Card } from '../../../common/components/index.js'
import GlossaryTip from '../../ai/components/GlossaryTip.jsx'
import { useState } from 'react'

// 음수는 다른 금액과 같은 '−'(빼기 기호)로 — toLocaleString의 '-'(하이픈)를 쓰지 않는다
const won = (value) => (Number.isFinite(value) ? `${value < 0 ? '−' : ''}${Math.abs(Math.round(value)).toLocaleString('ko-KR')}원` : '—')
const signedWon = (value) => (Number.isFinite(value)
  ? `${value > 0 ? '+' : value < 0 ? '−' : ''}${Math.abs(Math.round(value)).toLocaleString('ko-KR')}원` : '—')
const pct = (value) => (Number.isFinite(value) ? `${value.toFixed(1)}%` : '—')
const signedPctPoint = (value) => `${value > 0 ? '+' : '−'}${Math.abs(value).toFixed(1)}%p`

// N-17-5 지금과 비교 표 — 월 소득·월 지출·원리금·남는 돈(원)과 상환 부담률(%). 변화는 마이너스만 빨강.
// 원리금(대출 갚는 돈)에는 금리 변화로 바뀐 이자가 들어 있다. term은 줄 이름 옆 ? 툴팁의 사전 용어(N-30-2 FP-157).
const ROWS = [
  { key: 'monthlyIncomeAmount', label: '월 소득' },
  { key: 'monthlyExpenseAmount', label: '월 지출' },
  { key: 'monthlyPaymentAmount', label: '원리금', term: '원리금' },
  { key: 'monthlySurplusAmount', label: '남는 돈', strong: true },
  { key: 'dsrPct', label: '상환 부담률', percent: true, term: '상환 부담률' },
]

// N-17-5 결과 — 제목·기준 배지 → 이 상황의 남는 돈(큰 금액)과 지금 대비 변화 → 소득 사용 비율 막대 → 요약 문장 → 지금과 비교 표 → 안내.
// 숫자는 서버 계산 그대로이고, 문장·비율은 그 숫자로 만든다.
export default function ScenarioResult({ result, assumptions, conditions, stale, calcError }) {
  const [open, setOpen] = useState(false)
  const { current, changed } = result
  const surplus = changed.monthlySurplusAmount
  const diff = result.surplusDiffAmount
  const short = Number.isFinite(surplus) && surplus < 0
  return (
    <Card title="결과" className={stale ? 'sc-result is-stale' : 'sc-result'}>
      <span className="sc-result__basis">최근 12개월 평균 소득 기준</span>
      <p className="sc-result__label">{short ? '이 상황이면 한 달에 모자라는 돈' : '이 상황에서도 한 달에 남는 돈'}</p>
      <p className={short ? 'sc-result__big sc-neg' : 'sc-result__big'}>
        {Number.isFinite(surplus) ? <>{short && '−'}{Math.abs(Math.round(surplus)).toLocaleString('ko-KR')}<small>원</small></> : '—'}
      </p>
      <div className="sc-result__change">
        {Number.isFinite(diff) && (diff === 0 ? <span className="sc-badge">지금과 같아요</span>
          : <span className={diff < 0 ? 'sc-badge sc-badge--down' : 'sc-badge sc-badge--up'}>{diff < 0 ? '↓' : '↑'} 지금보다 {won(Math.abs(diff))} {diff < 0 ? '줄어요' : '늘어요'}</span>)}
        <span className="sc-hint">지금은 {won(current.monthlySurplusAmount)}</span>
        {/* 계산 중·실패 안내는 같은 줄 끝에 — 빈 줄로 자리를 따로 두지 않는다 */}
        <span className="sc-hint sc-result__state" aria-live="polite">{calcError ? '계산하지 못해 이전 조건 결과예요.' : stale ? '다시 계산하는 중…' : ''}</span>
      </div>

      <UsageBar income={changed.monthlyIncomeAmount} surplus={surplus} />
      <p className={short ? 'sc-comment sc-comment--warn' : 'sc-comment'}><Comment result={result} conditions={conditions} /></p>

      <section className="sc-compare" aria-labelledby="sc-compare-title">
        <h3 id="sc-compare-title">지금과 비교</h3>
        <table className="sc-table">
          <thead><tr><th scope="col">항목</th><th scope="col">지금</th><th scope="col">이 상황</th><th scope="col">변화</th></tr></thead>
          <tbody>
            {ROWS.map((row) => {
              const before = current[row.key]
              const after = changed[row.key]
              const change = Number.isFinite(before) && Number.isFinite(after) ? after - before : null
              const fmt = row.percent ? pct : won
              return (
                <tr key={row.key} className={row.strong ? 'is-strong' : undefined}>
                  <th scope="row">{row.label}{row.term && <GlossaryTip term={row.term} />}</th>
                  <td>{fmt(before)}</td>
                  <td><b>{fmt(after)}</b></td>
                  <td className={change < 0 ? 'sc-neg' : change === 0 || change === null ? 'sc-mut' : undefined}>
                    {change === null ? '—' : Math.abs(change) < (row.percent ? 0.05 : 0.5) ? '변화 없음' : row.percent ? signedPctPoint(change) : signedWon(change)}
                  </td>
                </tr>
              )
            })}
          </tbody>
        </table>
      </section>
      {/* 하단 안내와 [계산 기준 보기]를 한 줄로 — 펼치면 아래에 계산 가정 목록 */}
      {assumptions.length > 0 ? (
        <div className={open ? 'sc-assumptions is-open' : 'sc-assumptions'}>
          <button type="button" className="sc-assumptions__head" aria-expanded={open} aria-controls="sc-assumptions-list" onClick={() => setOpen((v) => !v)}>
            <span>월 소득은 최근 12개월 평균이에요. 참고용 계산이라 실제 심사 결과와는 달라요.</span><span className="sc-assumptions__toggle">계산 기준 보기</span>
          </button>
          <ul id="sc-assumptions-list" className="sc-hint sc-assumptions__list">{assumptions.map((item, index) => <li key={index}>{item}</li>)}</ul>
        </div>
      ) : <p className="sc-hint">월 소득은 최근 12개월 평균이에요. 참고용 계산이라 실제 심사 결과와는 달라요.</p>}
    </Card>
  )
}

// 한 달 소득이 어디에 쓰이는지 — 쓰는 돈(지출 + 대출 갚는 돈 = 소득 − 남는 돈)과 남는 돈의 비율 막대.
// 소득이 0원이거나 쓰는 돈이 소득보다 많으면 비율 대신 모자라는 금액을 말로 보여 준다.
function UsageBar({ income, surplus }) {
  if (!Number.isFinite(income) || !Number.isFinite(surplus)) return null
  const spend = income - surplus
  if (income <= 0 || surplus < 0) {
    return (
      <div className="sc-usage">
        <p className="sc-usage__title">한 달 쓰는 돈 <b className="sc-num-text">{won(spend)}</b>이 소득 <b className="sc-num-text">{won(income)}</b>보다 많아요</p>
        <div className="sc-usage__bar" aria-hidden="true"><i className="sc-usage__spend sc-usage__spend--over" style={{ '--w': '100%' }} /></div>
      </div>
    )
  }
  const spendPct = (spend / income) * 100
  return (
    <div className="sc-usage">
      <p className="sc-usage__title">한 달 소득 <span className="sc-num-text">{won(income)}</span>은 이렇게 쓰여요</p>
      <div className="sc-usage__bar" role="img" aria-label={`쓰는 돈 ${pct(spendPct)}, 남는 돈 ${pct(100 - spendPct)}`}>
        <i className="sc-usage__spend" style={{ '--w': `${spendPct}%` }} />
        <i className="sc-usage__left" style={{ '--w': `${100 - spendPct}%` }} />
      </div>
      <p className="sc-usage__legend">
        <span><i className="sc-dot sc-dot--spend" />쓰는 돈 {won(spend)} · {pct(spendPct)}</span>
        <span><i className="sc-dot sc-dot--left" />남는 돈 {won(surplus)} · {pct(100 - spendPct)}</span>
      </p>
    </div>
  )
}

// 요약 문장 — 무엇이 바뀌어서(소득·지출·금리) 남는 돈이 얼마나 달라지는지. 모자라면 버틸 수 있는 개월 수(N-17-4)를 함께 말한다.
function Comment({ result, conditions }) {
  const { current, changed } = result
  const causes = []
  const incomeDiff = changed.monthlyIncomeAmount - current.monthlyIncomeAmount
  const expenseDiff = changed.monthlyExpenseAmount - current.monthlyExpenseAmount
  if (Number.isFinite(incomeDiff) && incomeDiff !== 0) {
    causes.push(changed.monthlyIncomeAmount === 0 ? ['소득이', ['끊기고', '끊겨서']]
      : [`소득이 ${Math.abs(Math.round(conditions.incomePct))}%`, incomeDiff < 0 ? ['줄고', '줄어서'] : ['늘고', '늘어서']])
  }
  if (Number.isFinite(expenseDiff) && expenseDiff !== 0) causes.push([`지출이 ${won(Math.abs(expenseDiff))}`, expenseDiff > 0 ? ['늘고', '늘어서'] : ['줄고', '줄어서']])
  if (result.monthlyInterestChangeAmount !== 0) causes.push([`금리가 ${Math.abs(conditions.ratePctPoint).toFixed(2).replace(/0$/, '')}%p`, conditions.ratePctPoint > 0 ? ['오르고', '올라서'] : ['내리고', '내려서']])
  // 하나만 바뀌었으면 "지출은 그대로인데"처럼 그대로인 쪽을 앞에 붙인다(소득만 → 지출, 지출·금리만 → 소득)
  const lead = causes.length === 1 ? (causes[0][0].startsWith('소득') ? '지출은 그대로인데 ' : '소득은 그대로인데 ') : ''
  const why = causes.map(([what, [mid, end]], i) => `${what} ${i === causes.length - 1 ? end : mid}`).join(' ')

  if (result.verdict === 'SHORTFALL') {
    return <>{causes.length > 0 && `${lead}${why}, `}매달 <strong>{won(-changed.monthlySurplusAmount)}</strong>이 모자라요.{' '}
      {Number.isInteger(result.survivableMonths) ? <>모아 둔 돈으로 약 <strong>{result.survivableMonths}개월</strong> 버틸 수 있어요.</> : '총자산 정보가 없어 버틸 수 있는 기간은 계산하지 않아요.'}</>
  }
  if (!causes.length) return <>지금 조건 그대로예요. 위에서 상황을 고르거나 값을 바꿔 보세요.</>
  const diff = result.surplusDiffAmount
  const base = current.monthlySurplusAmount
  if (diff === 0) return <>{lead}{why}, 남는 돈은 그대로예요.</>
  const rate = base > 0 ? Math.round((Math.abs(diff) / base) * 100) : null
  return <>{lead}{why}, 남는 돈이 {rate === null ? <strong>{won(Math.abs(diff))}</strong> : <>약 <strong>{rate}%</strong></>} {diff < 0 ? '줄어요' : '늘어요'}.</>
}
