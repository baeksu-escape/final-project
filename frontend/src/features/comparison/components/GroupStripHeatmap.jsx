import { STRIP_COLUMNS } from '../groupComparisonCodes.js'

// N-26-7 직군별·연령대별 한눈에 보기 — 집단마다 한 줄(행 카드): 이름·뱃지 | 기존 → 대안(큰 숫자) | 변화(▲ mint / ▼ bad) | 인원.
// 상승폭 보기는 기존·대안이 없어 상승폭 한 값만 보여 준다. 행을 누르면 그 집단을 고른다(onSelect(groupCode)) → 상세 팝업.
// 최고·최저는 마지막 열(대안, 상승폭 보기는 상승폭) 값끼리 견준다. 숨긴 값(5명 미만)은 '—'이고 견주기에서 빠진다.
// 12/01(FP-318) 가로로 길게 늘어진 2열 칸 대신 행 카드로 바꿨다(이름은 그대로 둬 쓰는 곳을 바꾸지 않는다).
const isHidden = (value) => value === null || value === undefined

export default function GroupStripHeatmap({ groups, groupName, metric, myCode, selectedCode, onSelect }) {
  const columns = STRIP_COLUMNS[metric.value] ?? STRIP_COLUMNS.ALT_SCORE
  const last = columns[columns.length - 1]
  const first = columns.length > 1 ? columns[0] : null
  const shown = groups.map((group) => group[last.field]).filter((value) => !isHidden(value))
  const max = Math.max(...shown)
  const min = Math.min(...shown)
  const rankOf = (value) => (shown.length < 2 || max === min || isHidden(value) ? null : value === max ? 'best' : value === min ? 'worst' : null)
  // '변화' 칸 단위 — 점수 차이는 '점', 비율 차이는 '%p'
  const unit = metric.value === 'STANDARD_OR_ABOVE' ? '%p' : '점'

  return (
    <div className="cms" role="group" aria-label="집단별 비교">
      <div className="cms__head" aria-hidden="true">
        <span />
        {first ? <><span>{first.label}</span><span /><span>{last.label}</span><span>변화</span></> : <span className="cms__span">{last.label}</span>}
        <span>인원</span>
      </div>
      {groups.map((group) => {
        const value = group[last.field]
        const before = first ? group[first.field] : null
        const change = first && !isHidden(value) && !isHidden(before) ? Math.round((value - before) * 10) / 10 : first ? null : value
        const dir = isHidden(change) || change === 0 ? '' : change > 0 ? ' is-up' : ' is-down'
        const rank = rankOf(value)
        const mine = group.groupCode === myCode
        const name = groupName(group.groupCode)
        return (
          <button key={group.groupCode} type="button"
            className={`cms__row${rank ? ` is-${rank}` : ''}${mine ? ' is-mine' : ''}`} aria-pressed={group.groupCode === selectedCode}
            aria-label={`${name} ${isHidden(value) ? '인원이 적어 숨김' : metric.formatValue(value)}${mine ? ', 내 집단' : ''}${rank === 'best' ? ', 최고' : rank === 'worst' ? ', 최저' : ''}`}
            onClick={() => onSelect(group.groupCode)}>
            <span className="cms__name">
              <b>{name}</b>
              {mine && <em className="cmx__me cms__badge">나</em>}
              {rank && <em className={`cms__rank cms__rank--${rank}`}>{rank === 'best' ? '최고' : '최저'}</em>}
            </span>
            {first ? (
              <>
                <span className="cms__before num">{isHidden(before) ? '—' : metric.formatValue(before)}</span>
                <span className="cms__arrow" aria-hidden="true">→</span>
                <span className="cms__value num">{isHidden(value) ? '—' : metric.formatValue(value)}</span>
                <span className={`cms__change num${dir}`}>
                  {isHidden(change) ? '—' : change === 0 ? '같음' : `${change > 0 ? '▲' : '▼'} ${Math.abs(change).toFixed(1)}${unit}`}
                </span>
              </>
            ) : (
              <span className={`cms__value cms__span num${dir}`}>{isHidden(value) ? '—' : `${value > 0 ? '▲ ' : value < 0 ? '▼ ' : ''}${metric.formatValue(value)}`}</span>
            )}
            <span className="cms__count num">{(group.memberCount ?? 0).toLocaleString('ko-KR')}명</span>
          </button>
        )
      })}
    </div>
  )
}
