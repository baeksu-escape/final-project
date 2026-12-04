import { STRIP_COLUMNS } from '../groupComparisonCodes.js'

// N-26-7 직군별·연령대별 한눈에 보기 — 집단마다 한 줄(행 카드): 이름·뱃지 | 기존 → 대안(큰 숫자) | 변화(▲ mint / ▼ bad) | 인원.
// 행을 누르면 그 집단을 고른다(onSelect(groupCode)) → 상세 팝업. 숨긴 값(5명 미만)은 '—'이다.
// 12/03 최고·최저 뱃지와 상승폭·보통 이상 보기는 뺐다(값 선택이 대안 점수 하나뿐).
// 12/01(FP-318) 가로로 길게 늘어진 2열 칸 대신 행 카드로 바꿨다(이름은 그대로 둬 쓰는 곳을 바꾸지 않는다).
const isHidden = (value) => value === null || value === undefined

export default function GroupStripHeatmap({ groups, groupName, metric, myCode, selectedCode, onSelect }) {
  const [first, last] = STRIP_COLUMNS[metric.value] ?? STRIP_COLUMNS.ALT_SCORE

  return (
    <div className="cms" role="group" aria-label="집단별 비교">
      <div className="cms__head" aria-hidden="true">
        <span />
        <span>{first.label}</span><span /><span>{last.label}</span><span>변화</span>
        <span>인원</span>
      </div>
      {groups.map((group) => {
        const value = group[last.field]
        const before = group[first.field]
        const change = !isHidden(value) && !isHidden(before) ? Math.round((value - before) * 10) / 10 : null
        const dir = isHidden(change) || change === 0 ? '' : change > 0 ? ' is-up' : ' is-down'
        const mine = group.groupCode === myCode
        const name = groupName(group.groupCode)
        return (
          <button key={group.groupCode} type="button"
            className={`cms__row${mine ? ' is-mine' : ''}`} aria-pressed={group.groupCode === selectedCode}
            aria-label={`${name} ${isHidden(value) ? '인원이 적어 숨김' : metric.formatValue(value)}${mine ? ', 내 집단' : ''}`}
            onClick={() => onSelect(group.groupCode)}>
            <span className="cms__name">
              <b>{name}</b>
              {mine && <em className="cmx__me cms__badge">나</em>}
            </span>
            <span className="cms__before num">{isHidden(before) ? '—' : metric.formatValue(before)}</span>
            <span className="cms__arrow" aria-hidden="true">→</span>
            <span className="cms__value num">{isHidden(value) ? '—' : metric.formatValue(value)}</span>
            <span className={`cms__change num${dir}`}>
              {isHidden(change) ? '—' : change === 0 ? '같음' : `${change > 0 ? '▲' : '▼'} ${Math.abs(change).toFixed(1)}점`}
            </span>
            <span className="cms__count num">{(group.memberCount ?? 0).toLocaleString('ko-KR')}명</span>
          </button>
        )
      })}
    </div>
  )
}
