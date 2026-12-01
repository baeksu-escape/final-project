import { Button, Card, Notice } from '../../../common/components/index.js'
import { useAuth } from '../../../common/auth/useAuth.js'
import CashFlowConditions from '../../diagnosis/components/CashFlowConditions.jsx'
import { useCashFlowForecast } from '../../diagnosis/components/useCashFlowForecast.js'
import ScenarioControls from '../components/ScenarioControls.jsx'
import ScenarioResult from '../components/ScenarioResult.jsx'
import { EASY_PRESETS, presetUnavailableReason } from '../components/scenarioConfig.js'
import { useScenario } from '../components/useScenario.js'
import '../../diagnosis/styles/cashFlow.css'
import '../styles/scenario.css'

// 상황 카드 아이콘(라인, 24 격자) — 장식이라 스크린리더에서 숨긴다
const ICONS = {
  wallet: <><rect x="3" y="6" width="18" height="13" rx="3" /><path d="M3 9h13a2 2 0 0 1 2 2v1M16 13.5h2" /></>,
  percent: <path d="M19 5L5 19M7.5 9a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3zM16.5 18a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3z" />,
  receipt: <><path d="M6 3h12v18l-3-2-3 2-3-2-3 2z" /><path d="M9 8h6M9 12h6" /></>,
  briefcase: <><rect x="3" y="7" width="18" height="13" rx="2.5" /><path d="M9 7V5.5A1.5 1.5 0 0 1 10.5 4h3A1.5 1.5 0 0 1 15 5.5V7M3 12.5h18" /></>,
}

const signed = (v) => `${v > 0 ? '+' : v < 0 ? '−' : ''}${Math.abs(Math.round(v)).toLocaleString('ko-KR')}`
const tone = (v) => (v < 0 ? ' sc-neg' : v > 0 ? ' sc-pos' : '')
// 요약 문장의 소득 변동 폭 이름 — CashFlowConditions의 선택지 이름과 같게 둔다(그 파일은 컴포넌트 파일이라 상수를 내보내지 않는다)
const VARIATION_LABELS = Object.freeze({ 0: '일정하게', 100: '지난 1년만큼', 200: '2배로 출렁' })

// N-21 예측 결과 요약 — 시나리오 화면에는 월별 그래프가 없어서 예측 조건 카드 안(조건과 버튼 사이)에 핵심 수치 두 칸을 크게 보여 준다.
// 조건만 바꾸고 아직 다시 예측하지 않았으면 흐리게 둔다(이전 조건 결과).
// 맨 위 한 문장은 결과를 낸 조건(applied)으로 쓴다 — 지금 입력이 아니라 그 결과의 조건이라 숫자와 어긋나지 않는다(12/01).
function ForecastSummary({ result, conditions, stale }) {
  if (!result || !conditions) return null
  const tight = result.tightestMonth
  const months = conditions.months
  const fixed = conditions.fixedExpenseAmount
  const surplus = result.cumulativeSurplusAmount
  return (
    <div className={stale ? 'sc-forecast is-stale' : 'sc-forecast'} aria-label="예측 결과 요약">
      <p className="sc-forecast__sentence">
        소득 변동 <b>{VARIATION_LABELS[conditions.incomeVariationPct] ?? `${conditions.incomeVariationPct}%`}</b>·월 고정 지출{' '}
        <b>{fixed === null || fixed === undefined ? '—' : `${Math.round(fixed).toLocaleString('ko-KR')}원`}</b>으로 <b>{months}개월</b> 보면
        누적 여유 자금은 <b className={`sc-forecast__em${tone(surplus)}`}>{signed(surplus)}원</b>
        {tight ? (
          <>이고, 가장 빠듯한 달은 <b>{Number(String(tight.baseMonth).slice(5, 7))}월</b>(<b className={`sc-forecast__em${tone(tight.netAmount)}`}>{signed(tight.netAmount)}원</b>)이에요.</>
        ) : '이에요.'}
      </p>
      <div className="sc-forecast__item">
        <span>앞으로 {months}개월 누적 여유 자금</span>
        <strong className={`sc-forecast__value${tone(result.cumulativeSurplusAmount)}`}>{signed(result.cumulativeSurplusAmount)}<small>원</small></strong>
      </div>
      <div className="sc-forecast__item">
        <span>가장 빠듯한 달{tight && <b className="sc-forecast__month">{Number(String(tight.baseMonth).slice(5, 7))}월</b>}</span>
        <strong className={`sc-forecast__value${tight ? tone(tight.netAmount) : ''}`}>{tight ? <>{signed(tight.netAmount)}<small>원</small></> : '—'}</strong>
      </div>
    </div>
  )
}

// N-17 시나리오 테스트 — 자주 해보는 상황 4개 → 직접 조절하기 | 결과 → 예측 조건(N-21 현금흐름 예측, 현금흐름 화면과 같은 카드).
// 금리·소득·지출을 바꾸면 결과가 자동으로 다시 계산된다. 점수는 예측하지 않는다.
export default function ScenarioPage() {
  const { user } = useAuth()
  const sc = useScenario(user?.userId, user?.jobType)
  const cf = useCashFlowForecast(user?.userId, user?.jobType)

  if (sc.loading) return <p role="status">시나리오 자료를 불러오는 중입니다.</p>
  if (sc.loadError) return <Notice type="warn">{sc.loadError} <Button size="sm" onClick={sc.reload}>다시 시도</Button></Notice>

  return (
    <div className="sc-page">
      <header className="sc-heading">
        <h1>시나리오 테스트</h1>
        <p>금리가 오르거나 소득이 줄면 한 달에 얼마가 남을까요? 상황을 고르면 결과가 바로 바뀌어요.</p>
      </header>

      <section className="sc-presets" aria-labelledby="sc-presets-title">
        <h2 id="sc-presets-title">자주 해보는 상황</h2>
        <div className="sc-presets__list">
          {EASY_PRESETS.map((preset) => {
            // 기준 금액이 없거나 바꾼 값이 입력 범위를 넘으면 막고, 이유를 마우스를 올렸을 때·스크린리더로 알린다
            const reason = presetUnavailableReason(preset, sc.baseline)
            return (
              <button key={preset.id} type="button" className="sc-preset" aria-pressed={sc.presetId === preset.id} disabled={Boolean(reason)}
                title={reason || undefined} aria-description={reason || undefined} onClick={() => sc.selectPreset(preset)}>
                <span className="sc-preset__icon" aria-hidden="true">
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">{ICONS[preset.icon]}</svg>
                </span>
                <span className="sc-preset__text"><b>{preset.title}</b><small>{preset.desc}</small></span>
              </button>
            )
          })}
        </div>
      </section>

      <div className="sc-layout">
        <ScenarioControls values={sc.values} inputError={sc.inputError} calcError={sc.inputError ? '' : sc.calcError}
          variableLoanBalanceAmount={sc.baseline?.variableLoanBalanceAmount ?? null} baseline={sc.baseline}
          onChange={sc.setValue} onReset={sc.reset} onRetry={sc.retry} />
        {sc.result ? <ScenarioResult result={sc.result} conditions={sc.applied ?? sc.values} assumptions={sc.result.assumptions ?? sc.baseline?.assumptions ?? []} stale={sc.stale || sc.calculating} calcError={sc.calcError} />
          : <Card title="결과" className="sc-result"><Notice type="warn">{sc.calcError || '시나리오를 계산하고 있습니다.'}</Notice></Card>}
      </div>

      {cf.loading ? <p className="sc-hint" role="status">예측 조건을 불러오는 중입니다.</p>
        : cf.loadError ? <Notice type="warn">{cf.loadError} <Button size="sm" onClick={cf.reload}>다시 시도</Button></Notice>
          : <CashFlowConditions defaultOpen description="앞으로의 소득 변화가 궁금하다면 조건을 바꿔 보세요."
            values={cf.values} status={cf.status} error={cf.error} stale={cf.stale || (cf.status === 'idle' && cf.canForecast)}
            baseFixedExpenseAmount={cf.baseline?.fixedExpenseAmount} lastBaseMonth={cf.baseline?.months?.at(-1)?.baseMonth}
            baselineComplete={cf.baselineComplete} canForecast={cf.canForecast} canReset={cf.canReset}
            onChange={cf.setCondition} onForecast={cf.forecast} onRetry={cf.retry} onReset={cf.reset}>
            <ForecastSummary result={cf.result} conditions={cf.applied} stale={cf.stale || cf.status === 'loading'} />
          </CashFlowConditions>}
    </div>
  )
}
