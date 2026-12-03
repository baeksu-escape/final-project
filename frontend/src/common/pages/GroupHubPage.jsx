import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { CountUp } from '../components/viz.jsx'
import { NAV_GROUPS, PATHS } from '../config/navigation.js'
import { useAuth } from '../auth/useAuth.js'
import Button from '../components/Button.jsx'
import Notice from '../components/Notice.jsx'
import ScoreGauge from '../../features/credit/components/ScoreGauge.jsx'
import { fetchCreditReport } from '../../features/credit/api/creditApi.js'
import { getScorePercentile } from '../../features/comparison/api/scorePercentileApi.js'
import PeerPreview from '../../features/comparison/components/PeerPreview.jsx'
import { forecastCashFlow, getCashFlowData } from '../../features/diagnosis/api/financeApi.js'
import { getMemberFinancialHealth, getScenarioBase, recalculateMemberScenario } from '../../features/diagnosis/api/diagnosisApi.js'
import { adaptAssetDebtData } from '../../features/diagnosis/adapters/financeAdapter.js'
import { MetricGauge } from '../../features/diagnosis/components/AssetDebtRatios.jsx'
import { isBaselineComplete } from '../../features/diagnosis/components/useCashFlowForecast.js'
import { ASSET_DEBT_RISK_THRESHOLDS, calculateAssetDebt } from '../../features/diagnosis/utils/financeCalculations.js'
import { EASY_PRESETS, presetScenario, presetUnavailableReason } from '../../features/scenario/components/scenarioConfig.js'
import { DATA_INPUT_PATHS } from '../../features/dataInput/dataInputPaths.js'
import '../../features/credit/credit.css'
import '../../features/diagnosis/styles/assetDebt.css'
import './hub.css'

// N-18 시뮬레이터 미리보기 — 카드 사용률 예시와 예상 점수 변화를 보여 준다.
const SIM_STEPS = [{ util: 90, score: 701 }, { util: 60, score: 708 }, { util: 30, score: 716 }]
function SimPreview() {
  const [i, setI] = useState(0)
  useEffect(() => {
    const timer = setInterval(() => setI((n) => (n + 1) % SIM_STEPS.length), 1800)
    return () => clearInterval(timer)
  }, [])
  const step = SIM_STEPS[i]
  return (
    <div className="hub-sim">
      <div className="hub-sim__control">
        <span>카드 한도 사용률 (예시)</span>
        <b className="num">{step.util}%</b>
        <div className="hub-sim__track"><i style={{ width: `${step.util}%` }} /></div>
      </div>
      <div className="hub-sim__result">
        <span>예상 대안 점수 (예시)</span>
        <b className="num"><CountUp key={step.score} value={step.score} duration={700} /><small>점</small></b>
        <em className="num">{step.score > 701 ? `+${step.score - 701}점` : '지금 점수'}</em>
      </div>
    </div>
  )
}

// N-16 반원 게이지 3개 — 상세 화면(AssetDebtRatios METRICS)과 같은 이름·최대값
const HUB_METRICS = [
  { key: 'dsr', label: '상환 부담률', max: 80 },
  { key: 'debtToAsset', label: '자산 대비 부채', max: 120 },
  { key: 'debtToNetAsset', label: '순자산 대비 부채', max: 200 },
]
const RISK_LABELS = { safe: '안전', caution: '주의', danger: '위험', unavailable: '계산 불가' }

// 금액 표시 — 음수는 빼기 기호(−), 부호를 붙일 때는 +도 쓴다
const won = (value, signed = false) => (Number.isFinite(value)
  ? `${value < 0 ? '−' : signed && value > 0 ? '+' : ''}${Math.abs(Math.round(value)).toLocaleString('ko-KR')}원` : '—')
const toneOf = (value) => (value < 0 ? 'hub-neg' : value > 0 ? 'hub-pos' : '')

// N-21·N-22 월별 소득 막대 미리보기 — 상세 화면 소득 추이 기본값(최근 12개월 막대)과 같은 색 규칙:
// 연한 파랑, 마지막 달만 진한 파랑, 월 고정지출보다 적은 달은 빨강. 높이는 계산값이라 CSS 변수(--h)로만 넘긴다.
function IncomeBarsPreview({ months, fixedExpenseAmount }) {
  const top = Math.max(...months.map((month) => month.incomeAmount), 1)
  const average = months.reduce((sum, month) => sum + month.incomeAmount, 0) / months.length
  const short = Number.isFinite(fixedExpenseAmount) ? months.filter((month) => month.incomeAmount < fixedExpenseAmount).length : null
  return (
    <div className="hub-bars">
      <div className="hub-bars__plot" role="img" aria-label={`최근 ${months.length}개월 월 소득: ${months.map((month) => `${month.label} ${won(month.incomeAmount)}`).join(', ')}`}>
        {months.map((month, index) => {
          const isShort = Number.isFinite(fixedExpenseAmount) && month.incomeAmount < fixedExpenseAmount
          const isLast = index === months.length - 1
          return (
            <span key={month.label + index} className="hub-bars__col">
              <i className={`hub-bars__bar${isShort ? ' is-short' : isLast ? ' is-last' : ''}`} style={{ '--h': `${Math.max(2, (month.incomeAmount / top) * 100)}%`, '--i': index }} />
              <span className={isLast ? 'hub-bars__label is-last' : 'hub-bars__label'}>{month.label}</span>
            </span>
          )
        })}
      </div>
      <dl className="hub-facts">
        <div><dt>월평균 소득</dt><dd className="num">{won(average)}</dd></div>
        <div><dt>고정지출보다 적게 번 달</dt><dd className={short ? 'num hub-neg' : 'num'}>{short == null ? '—' : `${short}개월`}</dd></div>
      </dl>
    </div>
  )
}

// N-17·N-21 시나리오 미리보기 — 지금 한 달 소득 사용 비율 → 자주 해보는 상황 4개의 한 달 남는 돈 → 앞으로 12개월 예측 요약.
// 상황 결과·예측은 서버 계산값 그대로이고, 못 받은 줄은 "—"로 둔다.
function ScenarioPreview({ current, presets, forecast }) {
  const income = current.monthlyIncomeAmount
  const surplus = current.monthlySurplusAmount
  const spendPct = income > 0 && surplus >= 0 ? ((income - surplus) / income) * 100 : 100
  return (
    <div className="hub-scn">
      <div className="hub-scn__now">
        <p className="hub-scn__label">지금 한 달 소득 <b className="num">{won(income)}</b> 중</p>
        <div className="hub-scn__bar" aria-hidden="true">
          <i className={surplus < 0 ? 'is-over' : ''} style={{ '--w': `${spendPct}%` }} />
          {surplus > 0 && <i className="is-left" style={{ '--w': `${100 - spendPct}%` }} />}
        </div>
        <p className="hub-scn__legend num">
          <span>쓰는 돈 {won(income - surplus)}</span>
          <span className={toneOf(surplus)}>{surplus < 0 ? '모자라는 돈' : '남는 돈'} {won(Math.abs(surplus))}</span>
        </p>
      </div>
      <ul className="hub-scn__list" aria-label="상황별 한 달 남는 돈">
        {presets.map(({ preset, available, surplus: after, diff }) => (
          <li key={preset.id}>
            <span className="hub-scn__case"><b>{preset.title}</b><small>{preset.desc}</small></span>
            <span className="hub-scn__value num">
              <b className={after < 0 ? 'hub-neg' : ''}>{won(after)}</b>
              {!available ? <small>지금 값으로는 볼 수 없어요</small>
                : Number.isFinite(diff) && diff !== 0 && <small className={toneOf(diff)}>{won(diff, true)}</small>}
            </span>
          </li>
        ))}
      </ul>
      {forecast && (
        <dl className="hub-facts">
          <div><dt>앞으로 12개월 누적 여유 자금</dt><dd className={`num ${toneOf(forecast.cumulativeSurplusAmount)}`}>{won(forecast.cumulativeSurplusAmount, true)}</dd></div>
          <div>
            <dt>가장 빠듯한 달{forecast.tightestMonth && ` · ${Number(String(forecast.tightestMonth.baseMonth).slice(5, 7))}월`}</dt>
            <dd className={`num ${forecast.tightestMonth ? toneOf(forecast.tightestMonth.netAmount) : ''}`}>{forecast.tightestMonth ? won(forecast.tightestMonth.netAmount, true) : '—'}</dd>
          </div>
        </dl>
      )}
    </div>
  )
}

// 큰 분류 화면의 기능별 제목·설명과 연결된 실제 자료 미리보기 정의.
const ASSET_DEBT_UNAVAILABLE_COPY = {
  income_missing: { sub: '미입력', notice: 'missing' },
  income_zero: { sub: '계산 불가 · 소득 0', notice: 'zero' },
  asset_missing: { sub: '미입력', notice: 'missing' },
  debt_missing: { sub: '미입력', notice: 'missing' },
  asset_zero: { sub: '계산 불가 · 자산 0', notice: 'zero' },
  asset_or_debt_missing: { sub: '미입력', notice: 'missing' },
  net_asset_not_positive: { sub: '계산 불가 · 순자산 0 이하', notice: 'netAsset', tone: 'var(--bad)' },
  unknown: { sub: '미입력', notice: 'missing' },
}
const COPY = {
  report: {
    headline: '두 모델이 본 내 점수를\n한 화면에서 비교해요',
    body: '금융 이력만 보는 기존 모델과, 통신비·연금 같은 납부 기록까지 보는 대안 모델. 두 점수와, 모델이 점수를 계산할 때 크게 작용한 항목을 함께 보여 줍니다.',
    preview: ({ traditionalScore, alternativeScore, bands }) => (
      <div className="hub-preview__pair">
        <div><p>기존 모델</p>{traditionalScore != null ? <ScoreGauge score={traditionalScore} bands={bands} label="기존 모델" /> : <p className="credit-unavailable">산정 불가</p>}</div>
        <div><p>대안 모델</p>{alternativeScore != null ? <ScoreGauge score={alternativeScore} bands={bands} label="대안 모델" alternative /> : <p className="credit-unavailable">산정 불가</p>}</div>
      </div>
    ),
  },
  simulator: {
    headline: '무엇을 바꾸면\n점수가 오를까요',
    body: '카드 사용률, 연체 횟수, 납부 기간을 움직여 보면 예상 점수와 받을 수 있는 대출이 바로 달라집니다. 실제 점수는 바뀌지 않으니 마음껏 시험해 보세요.',
    preview: () => <SimPreview />,
  },
  comparison: {
    headline: '나와 비슷한 사람들은\n어느 정도일까요',
    body: '같은 직군·연령대 회원의 평균과 내 점수를 나란히 비교해, 내 위치와 차이를 한눈에 확인할 수 있어요.',
    // 12/02 링 차트 대신 비교 분석 화면의 2단 구조(내 집단 평균 박스 | 평균 3줄과 차이)를 줄여 보여 준다
    preview: ({ position }) => <PeerPreview position={position} />,
  },
  'asset-debt': {
    headline: '가진 것과 갚을 것,\n건강한 균형인가요',
    body: '총자산·연소득·총부채로 세 가지 비율을 계산해 안전·주의·위험으로 알려 줘요.',
    preview: ({ ratios, unavailableReasons }) => {
      const reasons = Object.values(unavailableReasons ?? {}).filter((code) => code != null).map((code) => ASSET_DEBT_UNAVAILABLE_COPY[code] ?? ASSET_DEBT_UNAVAILABLE_COPY.unknown)
      const hasMissing = reasons.some((reason) => reason.notice === 'missing')
      const hasZero = reasons.some((reason) => reason.notice === 'zero')
      const hasNetAssetRisk = reasons.some((reason) => reason.notice === 'netAsset')
      return (
        <>
          {/* 상세 화면과 같은 반원 게이지(MetricGauge) 3개 — 색은 감싼 요소의 ad-gauge ad-risk--* 가 정한다 */}
          <div className="hub-gauges">
            {HUB_METRICS.map((metric) => {
              const value = Number.isFinite(ratios[metric.key]) ? ratios[metric.key] : null
              const risk = value == null ? 'unavailable' : riskKey(value, metric.key)
              const reason = ASSET_DEBT_UNAVAILABLE_COPY[unavailableReasons?.[metric.key]] ?? ASSET_DEBT_UNAVAILABLE_COPY.unknown
              return (
                <div key={metric.key} className={`hub-gauge ad-gauge ad-risk--${risk}`}>
                  <p className="hub-gauge__head"><span>{metric.label}</span><b className="chip">{RISK_LABELS[risk]}</b></p>
                  <MetricGauge metric={metric} value={value} risk={risk} exceedsMax={value != null && value > metric.max} />
                  {value == null && <p className="hint hub-gauge__sub">{reason.sub}</p>}
                </div>
              )
            })}
          </div>
          {hasNetAssetRisk && <Notice type="warn">순자산이 0원 이하라 순자산 대비 비율을 계산할 수 없어요. 위험 단계로 보세요.</Notice>}
          {hasMissing && <p className="hint">입력하지 않은 항목이 있어요. <Link to={PATHS.ASSET_DEBT}>자산·부채 화면으로 이동</Link></p>}
          {hasZero && <p className="hint">값이 0이라 계산할 수 없는 비율이 있어요. <Link to={PATHS.ASSET_DEBT}>자산·부채 화면에서 확인해 보세요.</Link></p>}
        </>
      )
    },
  },
  'cash-flow': {
    headline: '들어오고 나가는 돈,\n흔들림까지 봅니다',
    body: '월별 소득이 얼마나 들쭉날쭉한지, 고정지출보다 적게 번 달이 있는지 한눈에 봐요.',
    preview: ({ months, fixedExpenseAmount }) => <IncomeBarsPreview months={months} fixedExpenseAmount={fixedExpenseAmount} />,
  },
  scenario: {
    headline: '금리가 오르거나\n소득이 줄면 버틸 수 있을까요',
    body: '월급이 줄거나 금리가 오를 때 한 달에 얼마가 남는지, 앞으로 12개월은 어떨지 계산해요.',
    preview: ({ current, presets, forecast }) => <ScenarioPreview current={current} presets={presets} forecast={forecast} />,
  },
  market: {
    headline: '창업 전, 동네 상권부터\n살펴보세요',
    body: '서울 행정동별로 업종의 폐업률·개업률·매출 변화·유동인구를 지도에서 비교합니다. 자영업자의 위험을 미리 가늠할 수 있어요.',
    preview: () => (
      <div className="hub-preview__heat" aria-hidden="true">
        {Array.from({ length: 48 }, (_, i) => <i key={i} style={{ '--v': ((i * 37) % 100) / 100, '--i': i }} />)}
      </div>
    ),
  },
}

// N-16 위험 단계 기준(상세 화면과 같은 ASSET_DEBT_RISK_THRESHOLDS)으로 안전·주의·위험을 정한다.
function riskKey(value, key) {
  const thresholds = ASSET_DEBT_RISK_THRESHOLDS[key]
  return value >= thresholds.danger ? 'danger' : value >= thresholds.caution ? 'caution' : 'safe'
}

// N-12·N-13·N-16·N-17·N-18·N-21 조회 실패는 이 목록에만 적용한다.
function isMissingData(error) {
  return error?.status === 404 || ['ASSESSMENT_NOT_FOUND', 'INPUT_INCOMPLETE'].includes(error?.data?.code)
}

// N-08 묶음이나 회원이 바뀌면 이전 응답 대신 로딩 상태를 보여 준다.
function stateForScope(state, scope) {
  return state?.scope === scope ? state : { status: 'loading', data: null }
}

// 화면에 들어오면 data-hub-reveal에 is-in을 붙인다.
function useHubReveal() {
  useEffect(() => {
    const targets = document.querySelectorAll('[data-hub-reveal]')
    const observer = new IntersectionObserver((entries) => {
      entries.forEach((entry) => {
        if (entry.isIntersecting) {
          entry.target.classList.add('is-in')
          observer.unobserve(entry.target)
        }
      })
    }, { threshold: 0.15 })
    targets.forEach((el) => observer.observe(el))
    return () => observer.disconnect()
  }, [])
}

// UI 리뉴얼 — 큰 분류(내 신용·재무 진단) 첫 화면. 기능마다 화면 폭을 크게 쓰는 구간: 왼쪽 이름표, 오른쪽 큰 제목·설명·미리보기·바로가기.
export default function GroupHubPage({ groupKey }) {
  const group = NAV_GROUPS.find((item) => item.key === groupKey)
  const { user } = useAuth()
  const scope = `${groupKey}:${user?.userId ?? ''}`
  const [reportState, setReportState] = useState(null)
  const [percentileState, setPercentileState] = useState(null)
  const [assetState, setAssetState] = useState(null)
  const [cashFlowState, setCashFlowState] = useState(null)
  const [scenarioState, setScenarioState] = useState(null)
  const [retries, setRetries] = useState({ report: 0, percentile: 0, asset: 0, cashFlow: 0, scenario: 0 })
  useHubReveal()
  // N-12-6 리포트 점수와 등급 구간은 점수 산출에 성공했을 때만 표시한다.
  useEffect(() => {
    if (groupKey !== 'credit') return undefined
    let active = true
    fetchCreditReport().then((report) => {
      const traditionalScore = report.traditional?.scorableYn === 'Y' ? report.traditional.score : null
      const alternativeScore = report.alternative?.scorableYn === 'Y' ? report.alternative.score : null
      const bands = report.gradeBands?.bands
      if (!active) return
      if (report.gradeStatusCode !== 'SCORED' || !Array.isArray(bands) || bands.length === 0) {
        setReportState({ scope, status: 'empty' })
        return
      }
      setReportState({ scope, status: 'ready', data: { traditionalScore, alternativeScore, bands } })
    }).catch((error) => {
      if (active) setReportState({ scope, status: isMissingData(error) ? 'empty' : 'error' })
    })
    return () => { active = false }
  }, [groupKey, scope, retries.report])
  // N-13-1 RPT-05 직군 비교는 회원 수가 기준 미만이면 순위값 대신 안내한다.
  useEffect(() => {
    if (groupKey !== 'credit') return undefined
    let active = true
    getScorePercentile().then((response) => {
      if (!active) return
      const workerGroup = response.groups?.find((item) => item.groupType === 'WORKER_TYPE')
      const minGroupSize = response.minGroupSize ?? 5
      if (!workerGroup) {
        setPercentileState({ scope, status: 'error' })
      } else if (workerGroup.topPct == null || workerGroup.avgScore == null || workerGroup.memberCount < minGroupSize) {
        setPercentileState({ scope, status: 'smallGroup', data: { myScore: Number.isInteger(response.myScore) ? response.myScore : null, minGroupSize } })
      } else if (!Number.isInteger(response.myScore) || !Number.isFinite(workerGroup.topPct) || !Number.isFinite(workerGroup.avgScore)) {
        setPercentileState({ scope, status: 'error' })
      } else {
        setPercentileState({ scope, status: 'ready', data: { myScore: response.myScore, topPct: workerGroup.topPct, avgScore: workerGroup.avgScore, position: response } })
      }
    }).catch((error) => {
      if (active) setPercentileState({ scope, status: isMissingData(error) ? 'empty' : 'error' })
    })
    return () => { active = false }
  }, [groupKey, scope, retries.percentile])
  // N-16-1·2 저장된 자산·부채를 공유 계산 함수로 계산해 세 비율을 표시한다.
  useEffect(() => {
    if (groupKey !== 'finance') return undefined
    let active = true
    Promise.resolve().then(() => {
      if (!(typeof user?.userId === 'string' && user.userId.trim() || Number.isSafeInteger(user?.userId) && user.userId > 0)) throw new Error('로그인 회원을 확인해 주세요.')
      return getMemberFinancialHealth()
    }).then((health) => {
      const baseline = adaptAssetDebtData({ ...health, peer: null, assumptions: [] })
      return calculateAssetDebt(baseline)
    }).then((result) => {
      if (!active) return
      const ratios = result?.ratios
      const hasUnavailableReason = Object.values(ratios ?? {}).some((ratio) => ratio?.unavailableReason != null)
      if (!['dsr', 'debtToAsset', 'debtToNetAsset'].some((key) => Number.isFinite(ratios?.[key]?.value)) && !hasUnavailableReason) {
        setAssetState({ scope, status: 'empty' })
      } else {
        setAssetState({ scope, status: 'ready', data: { ratios: {
          dsr: ratios.dsr?.value ?? null, debtToAsset: ratios.debtToAsset?.value ?? null, debtToNetAsset: ratios.debtToNetAsset?.value ?? null,
        }, unavailableReasons: {
          dsr: ratios.dsr?.unavailableReason, debtToAsset: ratios.debtToAsset?.unavailableReason, debtToNetAsset: ratios.debtToNetAsset?.unavailableReason,
        } } })
      }
    }).catch((error) => {
      if (active) setAssetState({ scope, status: isMissingData(error) ? 'empty' : 'error' })
    })
    return () => { active = false }
  }, [groupKey, scope, user?.userId, retries.asset])
  // N-21·N-22 DIAG-08-1 최근 12개월 소득을 막대로, 저장된 월 고정지출보다 적은 달을 빨강으로 표시한다(상세 화면 기본값과 같은 12개월).
  useEffect(() => {
    if (groupKey !== 'finance') return undefined
    let active = true
    getCashFlowData(user?.userId).then((data) => {
      if (!active) return
      const months = (data?.months ?? []).slice(-12)
      if (months.length === 0 || months.some((month) => !Number.isFinite(month.incomeAmount))) {
        setCashFlowState({ scope, status: 'empty' })
        return
      }
      setCashFlowState({ scope, status: 'ready', data: {
        months: months.map((month) => ({ label: `${Number(month.baseMonth.slice(5, 7))}월`, incomeAmount: month.incomeAmount })),
        fixedExpenseAmount: data.fixedExpenseAmount,
      } })
    }).catch((error) => {
      if (active) setCashFlowState({ scope, status: isMissingData(error) ? 'empty' : 'error' })
    })
    return () => { active = false }
  }, [groupKey, scope, user?.userId, retries.cashFlow])
  // N-17 DIAG-04 자주 해보는 상황 4개(시나리오 화면과 같은 EASY_PRESETS)의 한 달 남는 돈 + N-21 앞으로 12개월 예측 요약.
  // 지금 값은 처음 성공한 응답의 current를 쓴다. 고를 수 없는 상황(기준 금액 없음·범위 넘음)과 실패한 상황은 "—", 예측을 못 하면 요약만 뺀다.
  useEffect(() => {
    if (groupKey !== 'finance') return undefined
    let active = true
    getScenarioBase().then(async (baseline) => {
      if (!active) return
      if (!Number.isSafeInteger(baseline?.monthlyIncomeAmount) || baseline.monthlyIncomeAmount <= 0
        || !Number.isSafeInteger(baseline?.monthlyPaymentAmount) || baseline.monthlyPaymentAmount < 0) {
        setScenarioState({ scope, status: 'empty' })
        return
      }
      const runnable = EASY_PRESETS.map((preset) => ({ preset, ok: !presetUnavailableReason(preset, baseline) }))
      const [results, forecast] = await Promise.all([
        Promise.allSettled(runnable.map(({ preset, ok }) => (ok ? recalculateMemberScenario(presetScenario(preset, baseline)) : Promise.reject(new Error('unavailable'))))),
        getCashFlowData(user?.userId).then((cashFlow) => (isBaselineComplete(cashFlow)
          ? forecastCashFlow({ userId: user?.userId, baseline: cashFlow, conditions: { incomeVariationPct: 100, fixedExpenseAmount: cashFlow.fixedExpenseAmount, months: 12 } })
          : null)).catch(() => null),
      ])
      if (!active) return
      const responses = results.map((result) => (result.status === 'fulfilled' ? result.value : null))
      const current = responses.find((response) => Number.isFinite(response?.current?.monthlySurplusAmount))?.current
      if (!current) {
        setScenarioState({ scope, status: 'error' })
        return
      }
      const presets = runnable.map(({ preset, ok }, index) => ({
        preset,
        available: ok,
        surplus: responses[index]?.changed?.monthlySurplusAmount ?? null,
        diff: responses[index]?.surplusDiffAmount ?? null,
      }))
      setScenarioState({ scope, status: 'ready', data: { current, presets, forecast } })
    }).catch((error) => {
      if (active) setScenarioState({ scope, status: isMissingData(error) ? 'empty' : 'error' })
    })
    return () => { active = false }
  }, [groupKey, scope, user?.userId, retries.scenario])
  const states = {
    report: stateForScope(reportState, scope),
    comparison: stateForScope(percentileState, scope),
    'asset-debt': stateForScope(assetState, scope),
    'cash-flow': stateForScope(cashFlowState, scope),
    scenario: stateForScope(scenarioState, scope),
  }
  const stateSetters = {
    report: setReportState, comparison: setPercentileState,
    'asset-debt': setAssetState, 'cash-flow': setCashFlowState, scenario: setScenarioState,
  }
  // N-12·N-13·N-16·N-17·N-18·N-21 각 소개 미리보기는 해당 요청만 다시 불러온다.
  const retryPreview = (key) => {
    stateSetters[key]({ scope, status: 'loading' })
    const retryKey = ({ comparison: 'percentile', 'asset-debt': 'asset', 'cash-flow': 'cashFlow' })[key] ?? key
    setRetries((current) => ({ ...current, [retryKey]: current[retryKey] + 1 }))
  }
  if (!group) return null
  // 함께 보면 좋아요 — 지금 보는 분류가 아닌, 하위 기능이 있는 다른 큰 분류(내 신용 ↔ 재무 진단)
  const otherGroup = NAV_GROUPS.find((item) => item.key !== groupKey && item.items.length > 0 && ['credit', 'finance'].includes(item.key))
  return (
    <div className="hub">
      <header className="hub-hero">
        <p className="hub-hero__eyebrow">{group.label}</p>
        <h1 className="hub-hero__title">{group.description}</h1>
        <nav className="hub-hero__index" aria-label={`${group.label} 기능 목록`}>
          {group.items.map((tab, index) => (
            <a key={tab.key} href={`#hub-${tab.key}`}><span className="num">0{index + 1}</span>{tab.label}</a>
          ))}
        </nav>
      </header>

      {group.items.map((tab, index) => {
        const copy = COPY[tab.key]
        const view = states[tab.key]
        const inputPath = ({
          report: DATA_INPUT_PATHS.DATA_INPUT, comparison: DATA_INPUT_PATHS.DATA_INPUT, simulator: DATA_INPUT_PATHS.DATA_INPUT,
          'asset-debt': PATHS.ASSET_DEBT, 'cash-flow': PATHS.CASH_FLOW, scenario: PATHS.SCENARIO,
        })[tab.key]
        return (
          <section key={tab.key} id={`hub-${tab.key}`} className="hub-section" aria-labelledby={`hub-title-${tab.key}`}>
            <p className="hub-section__tag"><span className="num">0{index + 1}</span>{tab.label}</p>
            <div className="hub-section__body">
              {/* 제목 줄(\n)마다 따로 블록으로 그려 모든 줄이 같은 왼쪽 선에서 시작한다(pre-line 줄바꿈은 브라우저에 따라 둘째 줄이 밀려 보였다) */}
              <h2 id={`hub-title-${tab.key}`} className="hub-section__title" data-hub-reveal>
                {(copy?.headline ?? tab.label).split('\n').map((line, index) => <span key={index} className="hub-section__line">{line}</span>)}
              </h2>
              <p className="hub-section__text" data-hub-reveal>{copy?.body ?? tab.description}</p>
              <Link to={tab.path} className="hub-section__cta" data-hub-reveal>{tab.label} 바로가기 <span aria-hidden="true">›</span></Link>
              {copy && (
                <div className="hub-preview" data-hub-reveal>
                  <span className="hub-preview__badge">미리보기</span>
                  {!view ? copy.preview({}) : view.status === 'ready' ? (
                    <>
                      {copy.preview(view.data)}
                      {/* 고를 수 있는 상황인데 계산을 못 받았을 때만 다시 시도(기준 금액이 없거나 범위를 넘는 상황은 원래 "—") */}
                      {tab.key === 'scenario' && view.data.presets.some(({ available, surplus }) => available && surplus == null) && <Button size="sm" onClick={() => retryPreview('scenario')}>다시 시도</Button>}
                    </>
                  ) : view.status === 'loading' ? (
                    <p className="hint" role="status">불러오는 중…</p>
                  ) : view.status === 'smallGroup' ? (
                    <Notice type="info">같은 직군 회원이 {view.data?.minGroupSize}명 이상 모이면 평균과 내 위치를 보여 드려요.</Notice>
                  ) : view.status === 'empty' ? (
                    <p className="hint" role="status">
                      {['report', 'comparison', 'simulator'].includes(tab.key) ? '아직 점수가 없어요. ' : '입력하지 않은 항목이 있어요. '}
                      <Link to={inputPath}>{['report', 'comparison', 'simulator'].includes(tab.key) ? '데이터 입력하기' : '해당 기능 화면으로 이동'}</Link>
                    </p>
                  ) : (
                    <p className="hint" role="status">불러오지 못했어요. <Button size="sm" onClick={() => retryPreview(tab.key)}>다시 시도</Button></p>
                  )}
                </div>
              )}
            </div>
          </section>
        )
      })}

      {/* 12/02 맨 아래 — 함께 보면 좋아요(다른 분류 · 이용 가이드) + 슬로건. 푸터는 공통 레이아웃이 그린다. */}
      <section className="hub-more" aria-labelledby="hub-more-title">
        <h2 id="hub-more-title" className="hub-more__title">함께 보면 좋아요</h2>
        <div className="hub-more__cards">
          {otherGroup && (
            <Link to={otherGroup.path} className="hub-more__card">
              <b>{otherGroup.label}</b>
              <span>{otherGroup.description}</span>
              <i aria-hidden="true">›</i>
            </Link>
          )}
          <Link to={PATHS.DASHBOARD} className="hub-more__card">
            <b>이용 가이드</b>
            <span>처음이라면 세 단계로 내 점수를 받아 보세요</span>
            <i aria-hidden="true">›</i>
          </Link>
        </div>
        <p className="hub-more__slogan">금융 이력이 적어도,<br /><span className="hub-more__accent">나에게 맞는 길</span>이 있어요</p>
      </section>
    </div>
  )
}
