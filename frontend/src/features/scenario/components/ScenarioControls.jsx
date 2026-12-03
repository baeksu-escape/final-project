import { useState } from 'react'
import { Button, Card, MoneyInput } from '../../../common/components/index.js'
import { EXPENSE_CHIPS, INCOME_CHIPS, RATE_CHIPS, SCENARIO_FIELDS, amountFromPct, amountRange, baseAmountOf, inRange, pctFromAmount } from './scenarioConfig.js'

const won = (value) => `${Math.round(value).toLocaleString('ko-KR')}원`
// 칩 글자 — 부호를 붙이고 0은 "그대로". 금리는 소수 첫째 자리, 지출은 만 원 단위
const signed = (value, text) => (value === 0 ? '그대로' : `${value > 0 ? '+' : '−'}${text(Math.abs(value))}`)
const rateText = (v) => v.toFixed(1)
// 금리 칸 표시 — 0.25 단위라 필요할 때만 둘째 자리까지("0.0", "0.5", "0.25")
const rateValue = (v) => (Number.isFinite(v) ? (Math.round(v * 100) % 10 === 0 ? v.toFixed(1) : v.toFixed(2)) : '')
// 소득·지출 칩이 지금 값과 같은지 — 금액 칸에서 바꾼 퍼센트는 소수라 금액(원)으로 비교한다
const sameAmount = (base, pct, chipAmount) => Number.isFinite(pct) && amountFromPct(base, pct) === chipAmount

// 지금 대비 차이 문구 — "지금 1,943,413원보다 388,683원 적어요" / "지금과 같아요"
function diffText(base, amount) {
  if (!Number.isFinite(amount)) return '금액을 입력해 주세요.'
  const diff = amount - base
  if (diff === 0) return '지금과 같아요'
  return `지금 ${won(base)}보다 ${won(Math.abs(diff))} ${diff < 0 ? '적어요' : '많아요'}`
}

// 빠른 선택 칩 한 줄. allowed(item)가 false면(입력 범위를 넘는 값) 막고 이유를 마우스를 올렸을 때 보여 준다(PR #211 리뷰).
function Chips({ label, items, isOn, text, onPick, allowed = () => true }) {
  return (
    <div className="sc-chips" role="group" aria-label={label}>
      {items.map((item) => (
        <button key={item} type="button" className="sc-chip" aria-pressed={isOn(item)} disabled={!allowed(item)}
          title={allowed(item) ? undefined : '지금 금액으로는 바꿀 수 있는 범위를 넘어요'} onClick={() => onPick(item)}>{signed(item, text)}</button>
      ))}
    </div>
  )
}

// N-17-2 직접 조절하기 — 대출 금리(스텝퍼·칩), 월 소득(금액 칸·칩), 월 지출(금액 칸·칩). 값이 바뀌면 결과는 자동으로 다시 계산된다.
// 월 소득·월 지출은 금액(원)을 받아 지금 금액 대비 퍼센트로 바꿔 서버에 보낸다(서버는 퍼센트를 받는다).
export default function ScenarioControls({ values, inputError, calcError, variableLoanBalanceAmount, baseline, onChange, onReset, onRetry }) {
  const [rateField, incomeField, expenseField] = SCENARIO_FIELDS
  const rate = values.ratePctPoint
  const setRate = (v) => onChange('ratePctPoint', Math.min(rateField.inputMax, Math.max(rateField.inputMin, Math.round(v * 100) / 100)))
  const interest = Number.isFinite(rate) && Number.isFinite(variableLoanBalanceAmount) ? Math.round(variableLoanBalanceAmount * rate / 100 / 12) : null
  const rateHelp = !Number.isFinite(variableLoanBalanceAmount) ? '변동금리 대출 정보가 없어 원리금은 계산하지 않아요.'
    : variableLoanBalanceAmount === 0 ? '지금은 변동금리 대출이 없어서, 금리를 바꿔도 결과는 그대로예요.'
      : interest ? <>변동금리 대출 {won(variableLoanBalanceAmount)}에만 적용돼요. 이자가 한 달에 약 <strong className="sc-num">{won(Math.abs(interest))}</strong> {interest > 0 ? '늘어요' : '줄어요'}.</>
        : `변동금리 대출 ${won(variableLoanBalanceAmount)}에만 적용돼요.`

  return (
    <Card title="직접 조절하기" className="sc-controls">
      <button type="button" className={`sc-reset${SCENARIO_FIELDS.some((field) => values[field.key] !== 0) ? ' is-dirty' : ''}`} onClick={onReset}>
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M3 12a9 9 0 1 0 3-6.7M3 4v5h5" /></svg>
        초기화
      </button>

      {/* 대출 금리 — [−] 값 %p [+] 스텝퍼. 칸에 직접 입력도 된다(범위를 넘으면 경계값으로) */}
      <section className="sc-field" aria-label="대출 금리">
        <div className="sc-field__head"><span className="sc-field__label">대출 금리</span><span className="sc-field__side">{rateField.step}%p씩 바뀌어요</span></div>
        <div className="sc-stepper">
          <button type="button" className="sc-stepper__btn" aria-label={`대출 금리 ${rateField.step}%p 내리기`} disabled={rate <= rateField.inputMin} onClick={() => setRate((Number.isFinite(rate) ? rate : 0) - rateField.step)}>−</button>
          <label className="sc-stepper__value">
            <input type="number" inputMode="decimal" step={rateField.step} min={rateField.inputMin} max={rateField.inputMax} aria-label={`대출 금리 변화 (${rateField.inputMin}~${rateField.inputMax}%p)`}
              value={rateValue(rate)} onChange={(e) => (e.target.value === '' ? onChange('ratePctPoint', null) : Number.isFinite(e.target.valueAsNumber) && setRate(e.target.valueAsNumber))} />
            <span>%p</span>
          </label>
          <button type="button" className="sc-stepper__btn" aria-label={`대출 금리 ${rateField.step}%p 올리기`} disabled={rate >= rateField.inputMax} onClick={() => setRate((Number.isFinite(rate) ? rate : 0) + rateField.step)}>+</button>
        </div>
        <Chips label="대출 금리 빠른 선택" items={RATE_CHIPS} text={rateText} isOn={(v) => rate === v} onPick={setRate} />
        <p className="sc-hint">{rateHelp}</p>
      </section>

      <AmountField field={incomeField} baseline={baseline} value={values.incomePct} onChange={onChange}
        side={(pct) => Number.isFinite(pct) && Math.round(pct) !== 0 && <span className={pct < 0 ? 'sc-badge sc-badge--down' : 'sc-badge sc-badge--up'}>{pct > 0 ? '+' : '−'}{Math.abs(Math.round(pct))}%</span>}
        chips={(base, pct, pick) => <Chips label="월 소득 빠른 선택" items={INCOME_CHIPS} text={(v) => `${v}%`} isOn={(v) => sameAmount(base, pct, amountFromPct(base, v))}
          allowed={(v) => inRange(incomeField, v)} onPick={(v) => pick(v)} />} />

      <AmountField field={expenseField} baseline={baseline} value={values.expensePct} onChange={onChange}
        side={() => <span className="sc-field__side">할부·정기결제 포함</span>}
        chips={(base, pct, pick) => <Chips label="월 지출 빠른 선택" items={EXPENSE_CHIPS} text={(v) => `${v / 10_000}만`} isOn={(v) => sameAmount(base, pct, base + v)}
          allowed={(v) => inRange(expenseField, pctFromAmount(base, base + v))} onPick={(v) => pick(pctFromAmount(base, base + v))} />} />

      {/* 입력 오류·계산 실패만 이 자리에 보인다 */}
      {(inputError || calcError) && (
        <p className="sc-status sc-status--warn" role="status" aria-live="polite">
          {inputError || calcError} {calcError && !inputError && <Button size="sm" onClick={onRetry}>다시 시도</Button>}
        </p>
      )}
    </Card>
  )
}

// 월 소득·월 지출 — 이름 줄(오른쪽 배지·안내) → 금액 칸(원) → 지금 대비 문구 → 빠른 선택 칩.
// 지금 금액을 모르면 금액으로 바꿀 수 없어 칸을 막고 이유를 보여 준다.
function AmountField({ field, baseline, value, onChange, side, chips }) {
  // 칸을 벗어날 때 범위를 넘은 값을 경계값으로 맞췄으면 그 사실을 한 줄로 알린다
  const [clamped, setClamped] = useState('')
  const base = baseAmountOf(field, baseline)
  const valid = Number.isFinite(value)
  const amount = base && valid ? amountFromPct(base, value) : null
  const [min, max] = base ? amountRange(field, base) : [0, 0]
  const outOfRange = valid && (value < field.inputMin || value > field.inputMax)
  return (
    <section className="sc-field" aria-label={field.label}>
      <div className="sc-field__head"><span className="sc-field__label">{field.label}</span>{side(value)}</div>
      {base ? <>
        <div className="sc-money">
          <MoneyInput label={`${field.label} 금액`} value={amount} max={max} error={outOfRange ? `${won(min)}~${won(max)} 사이로 입력해 주세요.` : undefined}
            onChange={(v) => { setClamped(''); onChange(field.key, v === null ? null : pctFromAmount(base, v)) }}
            onBlur={() => {
              if (!outOfRange) return
              const below = value < field.inputMin
              onChange(field.key, below ? field.inputMin : field.inputMax)
              setClamped(`입력 범위를 넘어 ${won(below ? min : max)}으로 맞췄어요.`)
            }} />
        </div>
        <p className="sc-hint sc-num-text">{clamped || diffText(base, amount)}</p>
        {/* 입력 범위 안내 — 서버가 받는 퍼센트 범위(−100~+1000%)를 금액으로 바꾼 값. 최대는 지금 금액의 (1 + 1000%)배 */}
        <p className="sc-hint sc-num-text">입력 범위 {won(min)} ~ {won(max)} (지금 금액의 최대 {1 + field.inputMax / 100}배)</p>
        {chips(base, value, (pct) => onChange(field.key, pct))}
      </> : <p className="sc-hint">저장된 {field.label}이 없어 바꿔 볼 수 없어요. 데이터 입력에서 먼저 입력해 주세요.</p>}
    </section>
  )
}
