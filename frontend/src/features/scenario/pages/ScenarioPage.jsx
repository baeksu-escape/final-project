import { Button, Card, Notice } from '../../../common/components/index.js'
import BannerArt from '../../../common/components/BannerArt.jsx'
import { useAuth } from '../../../common/auth/useAuth.js'
import ScenarioControls from '../components/ScenarioControls.jsx'
import ScenarioResult from '../components/ScenarioResult.jsx'
import { EASY_PRESETS, presetUnavailableReason } from '../components/scenarioConfig.js'
import { useScenario } from '../components/useScenario.js'
import '../styles/scenario.css'

// 상황 카드 아이콘(라인, 24 격자) — 장식이라 스크린리더에서 숨긴다
const ICONS = {
  wallet: <><rect x="3" y="6" width="18" height="13" rx="3" /><path d="M3 9h13a2 2 0 0 1 2 2v1M16 13.5h2" /></>,
  percent: <path d="M19 5L5 19M7.5 9a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3zM16.5 18a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3z" />,
  receipt: <><path d="M6 3h12v18l-3-2-3 2-3-2-3 2z" /><path d="M9 8h6M9 12h6" /></>,
  briefcase: <><rect x="3" y="7" width="18" height="13" rx="2.5" /><path d="M9 7V5.5A1.5 1.5 0 0 1 10.5 4h3A1.5 1.5 0 0 1 15 5.5V7M3 12.5h18" /></>,
}

// N-17 시나리오 테스트 — 자주 해보는 상황 4개 → 직접 조절하기 | 결과. (12/02 '예측 조건' 카드는 현금흐름 화면과 겹쳐 뺐다)
// 금리·소득·지출을 바꾸면 결과가 자동으로 다시 계산된다. 점수는 예측하지 않는다.
export default function ScenarioPage() {
  const { user } = useAuth()
  const sc = useScenario(user?.userId, user?.jobType)

  if (sc.loading) return <p role="status">시나리오 자료를 불러오는 중입니다.</p>
  if (sc.loadError) return <Notice type="warn">{sc.loadError} <Button size="sm" onClick={sc.reload}>다시 시도</Button></Notice>

  return (
    <div className="sc-page">
      <header className="sc-heading">
        <h1>시나리오 테스트</h1>
        <p>금리가 오르거나 소득이 줄면 한 달에 얼마가 남을까요? 상황을 고르면 결과가 바로 바뀌어요.</p>
        <BannerArt kind="scenario" />
      </header>

      <section className="sc-presets" aria-labelledby="sc-presets-title">
        <h2 id="sc-presets-title">자주 해보는 상황</h2>
        <div className="sc-presets__list">
          {EASY_PRESETS.map((preset) => {
            // 기준 금액이 없거나 바꾼 값이 입력 범위를 넘으면 막고, 이유를 마우스를 올렸을 때·스크린리더로 알린다
            const reason = presetUnavailableReason(preset, sc.baseline)
            return (
              <button key={preset.id} type="button" className={`sc-preset sc-preset--${preset.id}`} aria-pressed={sc.presetId === preset.id} disabled={Boolean(reason)}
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

    </div>
  )
}
