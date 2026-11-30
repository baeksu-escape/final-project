import { useId, useState } from 'react'
import { Button, MoneyInput, SegmentedControl } from '../../../common/components/index.js'

// N-21-2 소득 변동 폭 — 서버는 0~200% 정수를 받는다. 지난 1년의 같은 달이 평균에서 벗어난 만큼에 이 배율을 곱한다(0 = 매달 평균, 100 = 지난 1년만큼, 200 = 2배).
const VARIATION_OPTIONS = [{ value: 0, label: '일정하게' }, { value: 100, label: '지난 1년만큼' }, { value: 200, label: '2배로 출렁' }]
const VARIATION_HINTS = {
  0: '계절에 따른 오르내림 없이 매달 평균 소득이 들어온다고 봐요.',
  100: '지난 1년과 같은 폭으로 달마다 소득이 오르내린다고 봐요.',
  200: '지난 1년보다 2배 크게 출렁인다고 봐요. 빠듯한 경우를 미리 볼 때 써요.',
}
// N-21-4 예측 기간 — 서버(IncomeVolatilityService.ALLOWED_FORECAST_MONTHS)와 화면 검사가 3·6·12개월만 받는다.
const MONTH_OPTIONS = [{ value: 3, label: '3개월' }, { value: 6, label: '6개월' }, { value: 12, label: '12개월' }]

const won = (v) => `${Math.round(v).toLocaleString('ko-KR')}원`

// 예측 상태 문구를 고정된 자리에 표시한다.
function statusText(status, error, stale) {
  if (status === 'loading') return '예측하는 중입니다. 지금 보이는 결과는 이전 조건 기준입니다.'
  if (status === 'invalid') return error
  if (status === 'error') return `예측하지 못했습니다. ${error}`
  return stale ? '조건이 바뀌었습니다. [예측 다시 하기]를 눌러 주세요.' : '현재 조건으로 예측한 결과입니다.'
}

// 월 고정 지출 안내 — 저장된 값과 비교해 얼마나 바꿨는지(금액·%)를 보여 준다. 값이 없으면 계산하지 않는다.
function fixedExpenseHint(value, base) {
  if (value == null) return '금액을 입력해 주세요.'
  if (!Number.isFinite(base)) return '저장된 월 고정 지출이 없어 비교할 수 없어요.'
  const diff = value - base
  if (diff === 0) return `저장된 값(${won(base)})과 같아요.`
  const pct = base > 0 ? ` (${diff > 0 ? '+' : '−'}${Math.abs((diff / base) * 100).toFixed(1)}%)` : ''
  return `저장된 값보다 ${won(Math.abs(diff))} ${diff > 0 ? '많게' : '적게'}${pct}`
}

// YYYY-MM에 개월 수를 더한다. 형식이 틀리면 null.
function addMonths(baseMonth, count) {
  const match = /^(\d{4})-(\d{2})$/.exec(baseMonth ?? '')
  if (!match) return null
  const index = Number(match[1]) * 12 + Number(match[2]) - 1 + count
  return { year: Math.floor(index / 12), month: (index % 12) + 1 }
}

// 예측 기간 안내 — 마지막 실적 달 다음 달부터 몇 월까지인지. 마지막 달을 모르면 개월 수만.
function periodHint(months, lastBaseMonth) {
  const from = addMonths(lastBaseMonth, 1)
  const to = addMonths(lastBaseMonth, months)
  if (!from || !to) return `앞으로 ${months}개월을 예측해요.`
  const label = (d) => `${d.year}년 ${d.month}월`
  return `${label(from)} ~ ${label(to)}, ${months}개월을 예측해요.`
}

// N-21-2 예측 조건 3개(소득 변동 폭·월 고정 지출·예측 기간)를 바꾸고 버튼으로 다시 예측한다. 납부 상태 입력은 11/25 팀 결정으로 뺐다.
// 머리(제목·한 줄 설명·접기/펼치기) → 조건 3열 → 아래 상태 줄 + 오른쪽 [현재 값으로 되돌리기]·[예측 다시 하기].
// 접혀 있어도 경고·오류는 머리의 한 줄 설명 자리에 보인다. 상태 안내는 펼친 안쪽 같은 자리·같은 높이에 둔다.
//   baseFixedExpenseAmount: 저장된 월 고정 지출(안내 문구 비교용), lastBaseMonth: 마지막 실적 달 YYYY-MM(예측 기간 안내용)
//   현금흐름 화면과 시나리오 화면(N-17)이 같이 쓴다 — defaultOpen(처음 펼침), description(머리 설명),
//   children(조건과 버튼 사이의 예측 결과 요약 — 그래프가 없는 시나리오 화면에서만 넘긴다)
export default function CashFlowConditions({ values, status, error, stale, baselineComplete, canForecast, canReset,
  baseFixedExpenseAmount, lastBaseMonth, onChange, onForecast, onRetry, onReset,
  defaultOpen = false, description = '소득 변동 폭·월 고정 지출·예측 기간을 바꿔 앞으로의 현금흐름을 미리 봐요.', children }) {
  const [open, setOpen] = useState(defaultOpen)
  const bodyId = useId()
  const variationLabelId = useId()
  const monthsLabelId = useId()
  const warn = status === 'invalid' || status === 'error' || (status === 'idle' && stale) || !baselineComplete
  const text = baselineComplete ? statusText(status, error, stale) : '저장된 소득(최근 12개월)·기타 지출·월 상환액이 모두 있어야 예측할 수 있습니다. 데이터 입력 화면에서 빈 값을 채워 주세요.'
  return (
    <section className={open ? 'cf-conditions is-open' : 'cf-conditions'} aria-labelledby={`${bodyId}-title`}>
      <div className="cf-conditions__bar">
        <div className="cf-conditions__heading">
          <h2 id={`${bodyId}-title`}>예측 조건</h2>
          {/* 경고·오류는 접혀 있을 때만 여기에 — 펼치면 아래 상태 줄 한 곳에만 보여 두 번 나오지 않게 한다 */}
          <p className={warn && !open ? 'cf-conditions__desc cf-status--warn' : 'cf-conditions__desc'}>
            {warn && !open ? text : description}
          </p>
        </div>
        <button type="button" className="cf-conditions__toggle" aria-expanded={open} aria-controls={bodyId} onClick={() => setOpen((v) => !v)}>
          {open ? '접기' : '조건 열기'}
          <svg className="cf-conditions__chevron" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M6 9l6 6 6-6" /></svg>
        </button>
      </div>
      <div className="cf-conditions__body" id={bodyId} hidden={!open}>
        <div className="cf-conditions__fields">
          <div className="cf-field">
            <span className="cf-field__label" id={variationLabelId}>앞으로의 소득 변동 폭</span>
            <SegmentedControl label="앞으로의 소득 변동 폭" options={VARIATION_OPTIONS} value={values.incomeVariationPct}
              onChange={(v) => onChange('incomeVariationPct', v)} />
            <p className="cf-field__hint">{VARIATION_HINTS[values.incomeVariationPct] ?? `지난 1년 변동 폭의 ${values.incomeVariationPct}%로 봐요.`}</p>
          </div>
          <div className="cf-field cf-field--money">
            {/* 오류 문구는 아래 상태 줄 한 곳에만 보여 준다. */}
            <MoneyInput label="월 고정 지출" value={values.fixedExpenseAmount} onChange={(v) => onChange('fixedExpenseAmount', v)} />
            <p className="cf-field__hint num">{fixedExpenseHint(values.fixedExpenseAmount, baseFixedExpenseAmount)}</p>
          </div>
          <div className="cf-field">
            <span className="cf-field__label" id={monthsLabelId}>예측 기간</span>
            <SegmentedControl label="예측 기간" options={MONTH_OPTIONS} value={values.months} onChange={(v) => onChange('months', v)} />
            <p className="cf-field__hint num">{periodHint(values.months, lastBaseMonth)}</p>
          </div>
        </div>
        {children}
        <div className="cf-conditions__foot">
          <div className={warn ? 'cf-status cf-status--warn' : 'cf-status'} role="status" aria-live="polite">
            <span className="cf-status__text">{text}</span>
            {status === 'error' && baselineComplete && <Button size="sm" onClick={onRetry}>다시 시도</Button>}
          </div>
          <div className="cf-conditions__actions">
            {/* C-17 조건을 처음 값(저장된 기준값)으로 되돌린다. 바뀐 조건이 없으면 비활성이라 자리는 늘 유지된다. */}
            <Button onClick={onReset} disabled={!canReset}>내 현재 값으로 되돌리기</Button>
            <Button variant="primary" onClick={onForecast} disabled={!canForecast}>예측 다시 하기</Button>
          </div>
        </div>
      </div>
    </section>
  )
}
