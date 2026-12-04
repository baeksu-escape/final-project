import { useState } from 'react'
import { Card, MoneyInput, SegmentedControl } from '../../../common/components/index.js'
import { REPAYMENT, REPAYMENT_OPTIONS, calcRepayment, formatWon, parseTermMonths } from '../interestCalc.js'
import '../styles/loans.css'

// N-37-4 이자 미리 계산해 보기 — 상품 상세에서 금액·금리·기간·상환 방식을 고르면 세 상환 방식의 월 상환액과 총 이자를 막대로 비교한다.
// 화면 안에서 끝나는 예시 계산이다(서버·DB 없음). 더미 상품 기준이며 승인·실제 금액을 뜻하지 않는다.
const DEFAULT_AMOUNT = 30_000_000
const DEFAULT_MONTHS = 12
const FALLBACK_TERM = Object.freeze({ min: 12, max: 60 })

// 기간 선택지 — 상품 기간 범위 안의 12개월 단위 값에 양 끝을 더해 최대 5개
function monthOptions({ min, max }) {
  const values = [...new Set([min, 12, 24, 36, 48, 60, max].filter((value) => value >= min && value <= max))].sort((a, b) => a - b)
  const picked = values.length <= 5 ? values : [0, 1, 2, 3, 4].map((index) => values[Math.round((index * (values.length - 1)) / 4)])
  return picked.map((value) => ({ value, label: `${value}개월` }))
}

export default function LoanInterestCalculator({ product }) {
  const term = parseTermMonths(product.termText) ?? FALLBACK_TERM
  const monthChoices = monthOptions(term)
  const [amount, setAmount] = useState(Math.min(product.limitAmount, DEFAULT_AMOUNT))
  const [rateKey, setRateKey] = useState('max')
  const [months, setMonths] = useState((monthChoices.find((item) => item.value >= DEFAULT_MONTHS) ?? monthChoices[0]).value)
  const [method, setMethod] = useState(Object.values(REPAYMENT).includes(product.repaymentMethod) ? product.repaymentMethod : REPAYMENT.EQUAL_PAYMENT)

  const rate = rateKey === 'min' ? product.rateMinPct : product.rateMaxPct
  // 입력이 비었거나 한도를 넘으면 결과를 숨기고 이유만 보여 준다(이전 계산 결과가 남지 않게)
  const amountError = !amount ? '대출 금액을 입력해 주세요.' : amount > product.limitAmount ? `이 상품은 최대 ${formatWon(product.limitAmount)}까지예요.` : ''
  const results = amountError ? null : REPAYMENT_OPTIONS.map(({ value }) => ({ method: value, ...calcRepayment(value, amount, rate, months) }))
  const maxInterest = results ? Math.max(...results.map((item) => item.totalInterest)) : 0

  return (
    <Card title="이자 미리 계산해 보기" className="loan-calc">
      <div className="loan-calc__layout">
        <div className="loan-calc__controls">
          {!amountError && <p className="loan-hint">{formatWon(amount)} · 연 {rate.toFixed(1)}% · {months}개월 기준 예시예요.</p>}
          <MoneyInput label="대출 금액" value={amount} onChange={setAmount} error={amountError} />
          <div className="loan-calc__field">
            <span>금리</span>
            <SegmentedControl label="금리" value={rateKey} onChange={setRateKey}
              options={[{ value: 'min', label: `최저 연 ${product.rateMinPct.toFixed(1)}%` }, { value: 'max', label: `최고 연 ${product.rateMaxPct.toFixed(1)}%` }]} />
          </div>
          <div className="loan-calc__field">
            <span>기간</span>
            <SegmentedControl label="대출 기간" value={months} onChange={setMonths} options={monthChoices} />
          </div>
          <div className="loan-calc__field">
            <span>상환 방식</span>
            <SegmentedControl label="상환 방식" value={method} onChange={setMethod} options={REPAYMENT_OPTIONS} />
          </div>
        </div>

        {results ? (
          <ul className="loan-calc__results" aria-label="상환 방식별 이자 비교">
            {results.map((item) => {
              const on = item.method === method
              return (
                <li key={item.method} className={on ? 'is-on' : undefined}>
                  <div className="loan-calc__row">
                    <b>{item.method}</b>
                    <span className="loan-calc__total num">총 이자 약 {formatWon(item.totalInterest)}</span>
                  </div>
                  <p className="loan-hint num">{describe(item, amount)}</p>
                  <span className="loan-calc__bar" aria-hidden="true"><span style={{ '--w': `${maxInterest > 0 ? (item.totalInterest / maxInterest) * 100 : 0}%` }} /></span>
                </li>
              )
            })}
          </ul>
        ) : <p className="loan-hint loan-calc__empty" role="status">금액을 맞게 입력하면 상환 방식별 이자를 비교해 드려요.</p>}
      </div>
      <p className="loan-hint">예시 계산이에요. 수수료·중도상환 비용은 넣지 않았고, 실제 이자와 한도는 심사로 정해져요.{product.repaymentMethod && <> 이 상품의 상환 방식은 {product.repaymentMethod}이에요.</>}</p>
    </Card>
  )
}

// 상환 방식별 한 줄 설명
function describe(item, principal) {
  if (item.method === REPAYMENT.BULLET) return `매달 이자 ${formatWon(item.firstPayment)}, 원금 ${formatWon(principal)}은 만기에`
  if (item.firstPayment === item.lastPayment) return `매달 약 ${formatWon(item.firstPayment)}씩 갚아요`
  return `첫 달 약 ${formatWon(item.firstPayment)}, 갈수록 줄어요`
}
