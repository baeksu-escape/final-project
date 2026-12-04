import { Button, Card, Notice } from '../../../common/components/index.js'
import BannerArt from '../../../common/components/BannerArt.jsx'
import { useAuth } from '../../../common/auth/useAuth.js'
import CashFlowChart from '../components/CashFlowChart.jsx'
import CashFlowConditions from '../components/CashFlowConditions.jsx'
import CashFlowSummary from '../components/CashFlowSummary.jsx'
import IncomeVolatilitySection from '../components/IncomeVolatilitySection.jsx'
import { useCashFlowForecast } from '../components/useCashFlowForecast.js'
import '../styles/cashFlow.css'

const won = (v) => `${Math.round(v).toLocaleString('ko-KR')}원`

// N-21·N-22 현금흐름 전망과 소득 변동성 진단 — 히어로 → 변동성 요약·추이·안정성 → 예측 조건(접힘) → 월별 소득과 지출 순서다.
export default function CashFlowPage() {
  const { user } = useAuth()
  const cf = useCashFlowForecast(user?.userId, user?.jobType)

  const result = cf.result
  return (
    <div className="cf-page">
      <header className="cf-heading">
        <h1>현금흐름·소득 변동성</h1>
        <p>달마다 들어오는 돈과 나가는 돈을 한눈에 확인하고, 앞으로 몇 달을 미리 살펴보세요.</p>
        <p className="cf-heading__note">예측은 시연용 계산이며 실제 평가에 반영되지 않습니다.</p>
        <BannerArt kind="cashFlow" />
      </header>
      {!cf.loading && <IncomeVolatilitySection data={cf.baseline} />}
      {cf.loading ? <p role="status">현금흐름 자료를 불러오는 중입니다.</p> : cf.loadError ? <Notice type="warn">{cf.loadError} <Button size="sm" onClick={cf.reload}>다시 시도</Button></Notice> : <>
        <CashFlowConditions values={cf.values} status={cf.status} error={cf.error} stale={cf.stale || (cf.status === 'idle' && cf.canForecast)}
          baseFixedExpenseAmount={cf.baseline?.fixedExpenseAmount} lastBaseMonth={cf.baseline?.months?.at(-1)?.baseMonth}
          baselineComplete={cf.baselineComplete} canForecast={cf.canForecast} canReset={cf.canReset} onChange={cf.setCondition} onForecast={cf.forecast} onRetry={cf.retry} onReset={cf.reset} />
        <Card title="월별 소득과 지출" className="cf-result">
          {/* 범례는 짧게 — 자세한 기준(월 지출은 원리금 포함)은 마우스를 올리면 보인다 */}
          <p className="cf-legend">
            <span><i className="cf-swatch cf-swatch--act" /> 소득</span>
            <span title="월 지출(원리금 포함)보다 소득이 적은 달"><i className="cf-swatch cf-swatch--deficit" /> 부족한 달</span>
            <span><i className="cf-swatch cf-swatch--forecast" /> 예측</span>
            <span title="월 지출(원리금 포함)"><i className="cf-swatch cf-swatch--expense" /> 지출{Number.isFinite(result?.monthlyExpenseAmount) ? <b className="num"> {won(result.monthlyExpenseAmount)}</b> : ''}</span>
          </p>
          {/* 다시 예측하는 동안에도 이전 결과를 그대로 두어 차트가 사라졌다 나타나지 않게 한다. 상태 안내는 예측 조건 바 한 곳에만 있다. */}
          {result ? (
            <>
              <div className={cf.stale ? 'cf-chart-wrap cf-chart-wrap--stale' : 'cf-chart-wrap'}>
                <CashFlowChart actualMonths={cf.baseline.months} forecastMonths={result.forecastMonths}
                  monthlyExpenseAmount={result.monthlyExpenseAmount} />
              </div>
              <CashFlowSummary result={result} baseline={cf.baseline} fixedExpenseAmount={cf.applied?.fixedExpenseAmount} stale={cf.stale} />
            </>
          ) : (
            <p className="cf-hint cf-placeholder">{cf.status === 'loading' ? '예측하는 중입니다.' : cf.baselineComplete ? '예측 조건을 확인해 주세요.' : '예측할 수 있는 자료가 아직 없습니다.'}</p>
          )}
        </Card>
      </>}
    </div>
  )
}
