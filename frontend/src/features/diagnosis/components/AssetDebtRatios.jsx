import { Card, Chip } from '../../../common/components/index.js'
import { ASSET_DEBT_RISK_THRESHOLDS } from '../utils/financeCalculations.js'
import GlossaryTip from '../../ai/components/GlossaryTip.jsx'

const LABELS = { safe: '안전', caution: '주의', danger: '위험', unavailable: '계산 불가' }
// term: 게이지 제목 옆 ? 툴팁에 보여 줄 사전 용어(N-30-2 FP-157). max는 소개 화면(GroupHubPage HUB_METRICS)과 같게 둔다.
const METRICS = [
  { key: 'dsr', label: '상환 부담률 (DSR)', term: '상환 부담률', max: 80, description: '연소득 중 1년간 빚을 갚는 데 쓰는 금액의 비율입니다.' },
  { key: 'debtToAsset', label: '자산 대비 부채', term: '자산 대비 부채 비율', max: 120, description: '가진 자산에 비해 부채가 얼마나 되는지 봅니다.' },
  { key: 'debtToNetAsset', label: '순자산 대비 부채', term: '순자산 대비 부채 비율', max: 200, description: '자산에서 부채를 뺀 순자산과 부채를 비교합니다.' },
]
const REASONS = {
  income_zero: '연소득이 0원이어서 비율을 계산할 수 없습니다.',
  income_missing: '연소득 또는 상환액을 확인해 주세요.',
  asset_missing: '총자산이 미입력입니다. 0원으로 대체하지 않습니다.',
  asset_zero: '총자산이 0원이어서 자산 대비 비율을 계산할 수 없습니다.',
  asset_or_debt_missing: '총자산 또는 총부채를 입력해 주세요.',
  debt_missing: '총부채가 미입력입니다.',
  net_asset_not_positive: '순자산이 0원 이하이므로 비율을 계산할 수 없습니다.',
}
// 종합 상태 줄의 한 줄 설명 — 숫자 판단은 하지 않고 계산 결과(overallRisk)를 말로 옮기기만 한다.
// safe는 세 지표가 모두 safe일 때만 나온다(financeApi.js adaptFinancialHealth·financeCalculations.js calculateAssetDebt).
// 하나라도 계산 불가면 unavailable이라 "모두 안전"과 "일부 계산 불가" 안내가 함께 보이지 않는다.
const OVERALL_MESSAGES = {
  safe: '세 지표 모두 안전 범위예요.',
  caution: '주의 단계인 지표가 있어요. 아래 지표를 확인해 보세요.',
  danger: '위험 단계인 지표가 있어요. 부채 부담을 먼저 살펴보세요.',
  unavailable: '판단할 수 있는 지표가 부족해요. 입력값을 확인해 주세요.',

  // 계산 결과가 없을 때(상태 배너와 같은 이유 구분)
  invalid: '금액 형식을 확인해 주세요. 잘못된 금액으로는 계산하지 않아요.',
  failed: '건전성을 계산하지 못했어요. 잠시 뒤 다시 시도해 주세요.',
  pending: '입력한 금액으로 계산하는 중이에요.',
}
// 계산 결과가 없을 때 배지·게이지 카드 문구(statusKey별). 결과가 있으면 쓰지 않는다.
const NO_RESULT = {
  pending: { chip: '계산 중', gauge: '계산하는 중이에요.' },
  failed: { chip: '계산 실패', gauge: '계산하지 못했어요. 잠시 뒤 다시 시도해 주세요.' },
  invalid: { chip: '확인 필요', gauge: '금액 형식을 확인해 주세요.' },
}

// 반원 게이지 크기 — 신용 리포트 ScoreGauge와 같은 모양(각진 굵은 띠, 구간별 옅은 색, 경계마다 흰 눈금과 숫자)
const R = 84
const CX = 120
const CY = 116

// 그래프 최대값(max) 기준 비율 값을 반원 위 좌표로 바꾼다. 왼쪽 끝 0%, 오른쪽 끝 max%.
function point(value, max, radius) {
  const angle = Math.PI * (1 - Math.max(0, Math.min(max, value)) / max)
  return [CX + radius * Math.cos(angle), CY - radius * Math.sin(angle)]
}

function arc(from, to, max, radius) {
  const [x1, y1] = point(from, max, radius)
  const [x2, y2] = point(to, max, radius)
  return `M ${x1} ${y1} A ${radius} ${radius} 0 0 1 ${x2} ${y2}`
}

// N-16-1·N-16-2 종합 상태 줄과 지표 게이지 카드 3장. 그래프 범위를 넘거나 계산할 수 없는 경우를 안내한다.
//   statusKey: 페이지가 정한 상태(결과가 있으면 overallRisk, 없으면 invalid·failed·pending) — 상태 배너와 같은 값
export default function AssetDebtRatios({ result, statusKey, blankLabels = [] }) {
  const incomplete = result != null && METRICS.some(({ key }) => result.ratios?.[key]?.value == null)
  const overall = result?.overallRisk ?? 'unavailable'
  const messageKey = statusKey ?? overall
  // 결과가 없을 때(계산 중·실패·형식 오류)는 종합 배지·게이지 3장도 "계산 불가" 대신 그 상태를 보여 준다
  const waiting = result == null ? NO_RESULT[statusKey] : null
  return <>
    <section className={`ad-overall ad-risk--${overall}`} aria-label="건전성 진단 종합">
      <div className="ad-overall__text">
        <h2>건전성 진단</h2>
        {/* N-16-3 비어 있는 입력 항목만 종합 진단 안내에 표시한다. */}
        <p>{messageKey === 'unavailable' && blankLabels.length > 0 ? `판단할 수 있는 지표가 부족해요. ${blankLabels.join('·')} 입력값을 확인해 주세요.` : OVERALL_MESSAGES[messageKey] ?? OVERALL_MESSAGES.unavailable}</p>
        {incomplete && <p className="ad-hint">계산할 수 없는 지표는 빼고 보여 드려요.</p>}
      </div>
      <Chip>종합 {waiting?.chip ?? LABELS[overall] ?? '계산 불가'}</Chip>
    </section>
    <div className="ad-gauges">{METRICS.map((metric) => {
      const ratio = result?.ratios?.[metric.key]
      const value = ratio?.value
      const available = typeof value === 'number' && Number.isFinite(value)
      // N-16-2 게이지 범위를 넘으면 끝까지 채우고 글로 초과를 알린다.
      const exceedsMax = available && value > metric.max
      const risk = available ? ratio.risk : 'unavailable'
      return <Card key={metric.key} className={`ad-gauge ad-risk--${risk}`}>
        <div className="ad-gauge__head"><h3>{metric.label}<GlossaryTip term={metric.term} /></h3><Chip>{waiting?.chip ?? LABELS[risk] ?? '계산 불가'}</Chip></div>
        <MetricGauge metric={metric} value={available ? value : null} risk={risk} exceedsMax={exceedsMax} />
        {available
          ? <p className="ad-hint ad-gauge__criteria num">주의 {ASSET_DEBT_RISK_THRESHOLDS[metric.key].caution}% · 위험 {ASSET_DEBT_RISK_THRESHOLDS[metric.key].danger}%{exceedsMax && <strong className="ad-gauge__over"> · 범위({metric.max}%) 초과</strong>}</p>
          : <p className="ad-unavailable">{waiting?.gauge ?? REASONS[ratio?.unavailableReason] ?? '입력값을 확인해 주세요. 계산할 수 없는 비율은 0%로 표시하지 않습니다.'}</p>}
        <p className="ad-hint ad-gauge__desc">{metric.description}</p>
      </Card>
    })}</div>
  </>
}

// 구간(안전·주의·위험)을 옅은 색 띠로 나누고, 내 값까지 상태 색이 차오른다. 경계에는 흰 눈금과 기준 숫자를 둔다.
// 재무 진단 소개 화면(GroupHubPage) 미리보기도 같은 게이지를 쓴다 — metric은 { key, label, max }, 색은 감싼 요소의 ad-gauge ad-risk--* 가 정한다.
export function MetricGauge({ metric, value, risk, exceedsMax }) {
  const { caution, danger } = ASSET_DEBT_RISK_THRESHOLDS[metric.key]
  const max = metric.max
  const segments = [
    { tone: 'safe', from: 0, to: Math.min(caution, max) },
    { tone: 'caution', from: Math.min(caution, max), to: Math.min(danger, max) },
    { tone: 'danger', from: Math.min(danger, max), to: max },
  ].filter((segment) => segment.to > segment.from)
  const ticks = [caution, danger].filter((tick) => tick > 0 && tick < max)
  const fullLen = Math.PI * R
  const filled = value == null ? 0 : Math.max(0, Math.min(1, value / max))
  return <svg className="ad-gauge__svg" viewBox="24 22 192 104" role="img" aria-label={value == null
    ? `${metric.label} 계산 불가`
    : `${metric.label} ${value.toFixed(1)}%, ${LABELS[risk]}, 주의 기준 ${caution}%, 위험 기준 ${danger}%${exceedsMax ? ', 그래프 범위 초과' : ''}`}>
    {/* 구간 이름·기준 숫자 글자는 두지 않는다 — 구간은 띠의 옅은 색과 흰 눈금으로만, 기준 %는 카드 아래 문구·화면 낭독기(aria-label)로 알린다 */}
    {segments.map((segment) => <path key={segment.tone} className={`ad-gauge__seg ad-gauge__seg--${segment.tone}`} d={arc(segment.from, segment.to, max, R)} />)}
    {value != null && <path className="ad-gauge__value" d={arc(0, max, max, R)} strokeDasharray={`${fullLen * filled} ${fullLen}`} />}
    {ticks.map((tick) => {
      const [ox, oy] = point(tick, max, R + 10)
      const [ix, iy] = point(tick, max, R - 10)
      return <line key={tick} className="ad-gauge__tick" x1={ox} y1={oy} x2={ix} y2={iy} />
    })}
    <text className="ad-gauge__value-text num" x={CX} y={CY - 6} textAnchor="middle">{value == null ? '—' : value.toFixed(1)}{value != null && <tspan className="ad-gauge__unit" dx="2">%</tspan>}</text>
  </svg>
}
