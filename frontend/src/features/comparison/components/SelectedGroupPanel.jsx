import { Card } from '../../../common/components/index.js'
import GradeDistributionBars from '../../admin/components/GradeDistributionBars.jsx'
import { formatPct, formatScore, formatTradToAlt, formatUplift } from '../../admin/adminStatsCodes.js'
import { diffOf, formatDiff } from '../groupComparisonCodes.js'

// N-26-6·N-26-7 선택한 집단 — 격자 칸이나 직군·연령대 한 줄을 골랐을 때 오른쪽에 보여 준다(세 보기 공용).
// stats: ADM-04 집단 하나, title: 집단 이름, comparisons: [[이름, 비교할 대안 평균]] (격자는 전체·직군·연령대, 직군별·연령대별은 전체).
// 평균 대비 차이는 대안 평균끼리 빼며, 어느 한쪽이 5명 미만으로 숨겨졌으면 '—'다. 비교 줄은 왼쪽 이름·오른쪽 값(기존 data-table 클래스).
const dirOf = (diff) => (diff > 0 ? 'up' : diff < 0 ? 'down' : null)
const dirClass = (dir) => (dir ? `cmp-dir cmp-dir--${dir}` : undefined)

// inModal: 팝업(공통 Modal) 안에 넣을 때 — 팝업 제목이 집단 이름을 맡으므로 카드 틀과 제목 줄을 빼고 내용만 낸다(12/01 FP-318).
export default function SelectedGroupPanel({ data, stats, title, comparisons, inModal = false }) {
  if (!stats) return null
  const avg = stats.avgAltScore
  const me = data.me
  const total = data.overall.memberCount
  const share = total > 0 ? `${((stats.memberCount / total) * 100).toFixed(1)}%` : '—'
  const myDiff = me && avg !== null ? diffOf(me.altScore, avg) : null

  // 줄마다 [이름, 값, 방향] — 방향(올라감 mint ▲ / 내려감 bad ▼)으로 값 색을 정한다. 같음·숨김은 색 없음
  const rows = comparisons.map(([label, base]) => {
    const diff = diffOf(avg, base)
    return [label, formatDiff(diff), dirOf(diff)]
  })
  if (me) {
    const versus = myDiff === null ? '' : myDiff === 0 ? ' · 같음' : ` · ${Math.abs(myDiff).toFixed(1)}점 ${myDiff > 0 ? '높음' : '낮음'}`
    rows.push(['내 점수와 비교', `나 ${me.altScore}점${versus}`, dirOf(myDiff)])
  }
  const standardDiff = diffOf(stats.standardOrAboveRatePct, stats.tradStandardOrAboveRatePct)
  const standardArrow = standardDiff > 0 ? '▲ ' : standardDiff < 0 ? '▼ ' : ''
  rows.push(['보통 이상', standardArrow + formatTradToAlt(stats.tradStandardOrAboveRatePct, stats.standardOrAboveRatePct, formatPct), dirOf(standardDiff)])

  const Wrap = inModal ? 'div' : Card
  return (
    <Wrap className={inModal ? 'cmp-modal-body' : undefined}>
      <div>
        {!inModal && <p className="hint">선택한 집단</p>}
        {!inModal && <h2 className="card__title">{title}</h2>}
        <p className="hint num">
          {stats.memberCount.toLocaleString('ko-KR')}명 · 전체의 {share}
        </p>
      </div>
      <div className="panel-sunk">
        <p className="hint">평균 점수 기존 → 대안</p>
        <p className="num">
          <b>{formatTradToAlt(stats.avgTradScore, avg, formatScore)}</b>
        </p>
        <p className="hint num">대안 점수로 보면 <span className={dirClass(dirOf(stats.avgScoreUplift))}>{formatUplift(stats.avgScoreUplift)}</span></p>
      </div>
      {avg === null && <p className="hint">인원이 {data.minGroupSize}명보다 적어 점수를 보여 드리지 않아요.</p>}
      <table className="data-table">
        <tbody>
          {rows.map(([label, value, dir]) => (
            <tr key={label}>
              <th scope="row">{label}</th>
              <td className="is-num num">
                <b className={dirClass(dir)}>{value}</b>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className="hint">등급 분포</p>
      <GradeDistributionBars
        alt={stats.gradeDistribution}
        trad={stats.tradGradeDistribution}
        minGroupSize={data.minGroupSize}
        tradScoredMemberCount={stats.tradScoredMemberCount}
      />
    </Wrap>
  )
}
