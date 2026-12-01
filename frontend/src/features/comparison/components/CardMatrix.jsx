// FP-164 N-26-5~7 카드형 셀 매트릭스 — 비교 분석 '같은 집단과 나란히 보기' 전용(12/01 FP-318).
// 공통 HeatmapGrid와 같은 props를 받아 바꿔 끼울 수 있다. 색 진하기 대신 흰 카드 칸 + 최고(ok-bg)·최저(warn-bg) 뱃지로 높낮이를 보여 준다.
// 공통 HeatmapGrid는 다른 화면이 쓸 수 있어 고치지 않았다.
//   rows·columns: 행·열 이름, data[행][열] = { value, count }(숨긴 값은 null → '—'), myCell·selectedCell: [행, 열] 또는 null
//   onSelectCell(행, 열), rowSummary(직군 평균 열)·colSummary(연령 평균 줄)·totalSummary(전체 평균), formatValue(숫자 → '715.5점')
//   rankColumn: 최고·최저를 고를 열(없으면 모든 칸). 직군별·연령대별은 '대안' 열만 견준다.
const isHidden = (value) => value === null || value === undefined || Number.isNaN(Number(value))

// '715.5점' → ['715.5', '점'] — 숫자는 크게, 단위는 작게
const splitUnit = (text) => {
  const match = /^(.*?)(점|%)$/.exec(text)
  return match ? [match[1], match[2]] : [text, '']
}

function Value({ value, format, className }) {
  if (isHidden(value)) return <span className={className}>—</span>
  const [num, unit] = splitUnit(format(value))
  return (
    <span className={className}>
      {num}
      {unit && <small>{unit}</small>}
    </span>
  )
}

export default function CardMatrix({
  rows,
  columns,
  data,
  myCell = null,
  selectedCell = null,
  onSelectCell,
  rowSummary = [],
  colSummary = [],
  totalSummary = null,
  formatValue = (value) => `${value}점`,
  rankColumn = null,
}) {
  const hasRowSummary = rowSummary.length > 0
  const hasColSummary = colSummary.length > 0

  // 최고·최저 칸 — 숨긴 값은 빼고, 값이 하나뿐이거나 모두 같으면 붙이지 않는다
  const ranked = data.flatMap((row, r) => row.map((cell, c) => ({ r, c, value: cell?.value })))
    .filter((item) => (rankColumn === null || item.c === rankColumn) && !isHidden(item.value))
  const values = ranked.map((item) => item.value)
  const max = Math.max(...values)
  const min = Math.min(...values)
  const rankOf = (r, c) => {
    if (values.length < 2 || max === min) return null
    const item = ranked.find((entry) => entry.r === r && entry.c === c)
    if (!item) return null
    return item.value === max ? 'best' : item.value === min ? 'worst' : null
  }
  const same = (cell, r, c) => cell !== null && cell[0] === r && cell[1] === c

  return (
    <div className="cmx-scroll">
      <div className="cmx" style={{ '--cmx-cols': columns.length }} data-summary={hasRowSummary || undefined}>
        <span />
        {columns.map((column) => (
          <span key={column} className="cmx__head">{column}</span>
        ))}
        {hasRowSummary && <span className="cmx__head">직군 평균</span>}

        {rows.map((row, r) => (
          <div key={row} className="cmx__row" role="group" aria-label={row}>
            <span className="cmx__label">{row}</span>
            {columns.map((column, c) => {
              const cell = data[r]?.[c] ?? {}
              const rank = rankOf(r, c)
              const mine = same(myCell, r, c)
              const selected = same(selectedCell, r, c)
              const name = `${row} ${column}`
              return (
                <button
                  key={column}
                  type="button"
                  className={`cmx__cell${rank ? ` is-${rank}` : ''}${mine ? ' is-mine' : ''}`}
                  aria-pressed={selected}
                  aria-label={`${name} ${isHidden(cell.value) ? '인원이 적어 숨김' : formatValue(cell.value)}${mine ? ', 내 집단' : ''}${rank === 'best' ? ', 최고' : rank === 'worst' ? ', 최저' : ''}`}
                  onClick={() => onSelectCell?.(r, c, cell)}
                >
                  {rank && <em className="cmx__rank">{rank === 'best' ? '최고' : '최저'}</em>}
                  {mine && <em className="cmx__me">나</em>}
                  <Value value={cell.value} format={formatValue} className="cmx__value" />
                  {cell.count !== null && cell.count !== undefined && <span className="cmx__count">{cell.count.toLocaleString('ko-KR')}명</span>}
                </button>
              )
            })}
            {hasRowSummary && <Value value={rowSummary[r]} format={formatValue} className="cmx__sum cmx__sum--row" />}
          </div>
        ))}

        {hasColSummary && (
          <div className="cmx__row cmx__row--sum">
            <span className="cmx__label cmx__label--sum">연령 평균</span>
            {colSummary.map((value, c) => (
              <Value key={columns[c]} value={value} format={formatValue} className="cmx__sum" />
            ))}
            {hasRowSummary && (
              <span className="cmx__sum cmx__sum--row cmx__total">
                <Value value={totalSummary} format={formatValue} className="cmx__total-value" />
                <span className="cmx__count">전체 평균</span>
              </span>
            )}
          </div>
        )}
      </div>
    </div>
  )
}
