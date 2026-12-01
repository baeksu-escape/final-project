import { Card } from '../../../common/components/index.js'
import { GRADE_BOUNDARIES, GRADE_LABELS } from '../../../common/config/grades.js'
import GlossaryTip from '../../ai/components/GlossaryTip.jsx'
import { formatSigned } from '../adapters/simulationAdapter.js'
import { eokManText } from './sentenceLines.js'

const gradeText = (code) => GRADE_LABELS[code] ?? '—'
const rateText = (value) => (value == null ? '—' : `연 ${value.toFixed(1)}%`)
// 한도 — "1억 3,100만 원"처럼 억·만 단위로
const limitText = (value) => (value == null ? '—' : eokManText(value))
// 영향 점수 색 — 올리면 초록, 내리면 빨강, 0·없음은 기본
const impactTone = (value) => (value > 0 ? 'sim-pos' : value < 0 ? 'sim-neg' : undefined)
// 부도 확률은 0~1 값으로 받고 화면에서만 %로 바꾼다.
const probText = (value) => (value == null ? '—' : `${(value * 100).toFixed(value * 100 < 1 ? 2 : 1)}%`)
const pct = (score) => `${Math.min(100, Math.max(0, (score / 1000) * 100))}%`

// 지금 대비 변화 한 줄 — better(좋아지는 방향)가 true면 초록, 나빠지면 빨강, 같으면 "변화 없음"
function Change({ diff, text, better }) {
  if (diff == null) return null
  if (diff === 0) return <span className="sim-hint">변화 없음</span>
  return <span className={better ? 'sim-pos' : 'sim-neg'}>{text}</span>
}

// N-18-9 이 점수가 되면 달라지는 것 — 0~1000 점수 막대(지금·예상 위치, 등급 경계 눈금)와 예상 금리·한도·부도 확률,
// N-18-5 금융 이력 영향·대안 데이터 영향(둘로 나눠 보여 준다). 숫자는 서버 응답 그대로다.
// 계산 전·바꾼 값 없음이면 지금 값만, 바꾼 조건이 아직 계산되지 않았으면(stale) 지금 값과 "계산 전" 안내를 보여 준다.
export default function SimulationResult({ currentScore, currentGradeCode, initialMetrics, result, stale }) {
  const now = result?.current ?? { score: currentScore, gradeCode: currentGradeCode, ...(initialMetrics ?? {}) }
  const next = result && !stale ? result.changed : null
  const shown = next ?? now
  const gradeMove = !next ? '계산 전' : next.gradeCode === now.gradeCode ? '변화 없음' : `${gradeText(now.gradeCode)} → ${gradeText(next.gradeCode)}`
  const rateDiff = next && now.interestRatePct != null && next.interestRatePct != null ? next.interestRatePct - now.interestRatePct : null
  const limitDiff = next && now.limitAmount != null && next.limitAmount != null ? next.limitAmount - now.limitAmount : null
  const probDiff = next && now.defaultProbability != null && next.defaultProbability != null ? next.defaultProbability - now.defaultProbability : null
  const moved = next && Number.isInteger(next.score) && Number.isInteger(now.score) && next.score !== now.score

  return (
    <Card title="이 점수가 되면 달라지는 것" className="sim-outlook">
      <p className="sim-outlook__grade">등급<GlossaryTip term="신용 등급" /> <b>{gradeText(shown.gradeCode)}</b> · {gradeMove}</p>
      {/* 점수 막대 — 지금 위치(회색 점)와 예상 위치(파랑 점), 등급 경계(645·712) 눈금. 위치는 계산값이라 CSS 변수로만 넘긴다 */}
      {Number.isInteger(now.score) && (
        <div className="sim-scale" role="img" aria-label={`0~1000점 중 지금 ${now.score}점${moved ? `, 예상 ${next.score}점` : ''}`}
          style={{ '--now': pct(now.score), '--next': pct(moved ? next.score : now.score), '--b1': pct(GRADE_BOUNDARIES.STANDARD), '--b2': pct(GRADE_BOUNDARIES.GOOD) }}>
          <div className="sim-scale__track">
            <i className={`sim-scale__fill${moved && next.score < now.score ? ' is-down' : ''}`} />
            <i className="sim-scale__tick sim-scale__tick--b1" />
            <i className="sim-scale__tick sim-scale__tick--b2" />
            <span className="sim-scale__dot sim-scale__dot--now" />
            {moved && <span className="sim-scale__dot sim-scale__dot--next" />}
          </div>
          {/* 이름표 하나 — 그대로면 "지금 588", 바뀌면 예상 위치에 "588 → 593"(두 점이 가까워도 글자가 겹치지 않게) */}
          {moved
            ? <span className={`sim-scale__tag sim-scale__tag--next${next.score < now.score ? ' is-down' : ''}`}><span className="sim-scale__from num">{now.score} →</span> 예상 <b className="num">{next.score}</b></span>
            : <span className="sim-scale__tag sim-scale__tag--now">지금 <b className="num">{now.score}</b></span>}
          <div className="sim-scale__axis num"><span>0</span><span>500</span><span>1,000</span></div>
        </div>
      )}
      <dl className="sim-metrics">
        <div>
          <dt>예상 금리</dt>
          <dd className="num">{rateText(shown.interestRatePct)}</dd>
          <span className="sim-metrics__sub num">지금 {rateText(now.interestRatePct)} <Change diff={rateDiff} better={rateDiff < 0}
            text={rateDiff == null ? '' : `${rateDiff > 0 ? '+' : '−'}${Math.abs(rateDiff).toFixed(1)}%p`} /></span>
        </div>
        <div>
          <dt>예상 한도</dt>
          <dd className="num">{limitText(shown.limitAmount)}</dd>
          <span className="sim-metrics__sub num">지금 {limitText(now.limitAmount)} <Change diff={limitDiff} better={limitDiff > 0}
            text={limitDiff == null ? '' : `${limitDiff > 0 ? '+' : '−'}${limitText(Math.abs(limitDiff))}`} /></span>
        </div>
        <div>
          <dt>예상 부도 확률<GlossaryTip term="부도 확률" /></dt>
          <dd className="num">{probText(shown.defaultProbability)}</dd>
          <span className="sim-metrics__sub num">지금 {probText(now.defaultProbability)} <Change diff={probDiff} better={probDiff < 0}
            text={probDiff == null ? '' : `${probDiff > 0 ? '+' : '−'}${(Math.abs(probDiff) * 100).toFixed(1)}%p`} /></span>
        </div>
      </dl>
      {/* 안내 줄 자리는 항상 차지하고, 이전 조건 기준일 때만 보이게 한다(카드가 흔들리지 않게). */}
      {/* N-18-5 금융 이력 영향 · 대안 데이터 영향 — 계산 결과가 지금 조건 기준일 때만 숫자, 그 밖에는 "계산 전" */}
      <dl className="sim-impacts">
        <div><dt>금융 이력 영향</dt><dd className={impactTone(next && result.financialImpact)}>{next && result.financialImpact != null ? `${formatSigned(result.financialImpact)}점` : '계산 전'}</dd></div>
        <div><dt>대안 데이터 영향</dt><dd className={impactTone(next && result.alternativeImpact)}>{next && result.alternativeImpact != null ? `${formatSigned(result.alternativeImpact)}점` : '계산 전'}</dd></div>
      </dl>
      {/* 안내 줄 자리는 항상 차지한다. 바꾼 조건이 아직 계산되지 않았을 때(계산 중·실패·입력 확인)만 보인다 */}
      <p className={stale ? 'sim-warn' : 'sim-warn sim-reserve'}>바꾼 조건은 아직 계산되지 않았어요. 위 숫자는 지금 기준이에요.</p>
    </Card>
  )
}
