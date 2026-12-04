// N-21-9 실적·전망 차트 — 달마다 소득 막대와 월 지출 막대를 나란히 그리고, 최근 12개월 실적 뒤에 예측 구간(연한 색·점선)을 잇는다. 예상 점수선은 11/25 팀 결정으로 뺐다.
// 공통 차트로는 두 막대·구간 라벨을 한 그림에 겹칠 수 없어 이 화면 전용 SVG로 그린다.
// 모양은 위 "최근 12개월 소득 추이" 그래프(IncomeVolatilitySection)와 같다 — 같은 크기·눈금 4줄·연한 파랑 막대·부족 달 빨강.
// 처음에는 아무 달도 강조하지 않고, 마우스를 올리거나 누르거나 키보드로 고른 달만 진한 파랑 + 금액 말풍선을 띄운다.
import { useState } from 'react'
import ChartBubble from './ChartBubble.jsx'
import { BAR_MAX_WIDTH, BAR_RADIUS, topRoundedBar } from './topRoundedBar.js'

// 소득 추이 그래프와 같은 틀(TW·TH·TX0·TX1·TY0·TY1). X0·X1·W는 cashFlow.css의 하단 요약 들여쓰기에도 쓰여 있으니 바꾸면 같이 고친다.
const W = 960, H = 240, X0 = 56, X1 = 940, Y0 = 48, Y1 = 204
const ZERO_MARK = 3, MAX_SLOT = 230

const monthLabel = (baseMonth) => `${Number(String(baseMonth).slice(5, 7))}월`
const won = (v) => Math.round(Number(v) || 0).toLocaleString('ko-KR')

// 구간 이름 알약 — 가운데 x에 둥근 상자와 글자를 그린다.
function Pill({ cx, text }) {
  const w = text.length * 13 + 24
  return (
    <g className="cf-chart__pill">
      <rect x={cx - w / 2} y={Y0 - 44} width={w} height="24" rx="12" />
      <text x={cx} y={Y0 - 27} textAnchor="middle">{text}</text>
    </g>
  )
}

export default function CashFlowChart({ actualMonths, forecastMonths, monthlyExpenseAmount }) {
  // 고른 막대 { i: 칸 번호, kind: 'income' | 'expense' }. null이면 강조·말풍선 없음
  const [hi, setHi] = useState(null)
  const bars = [...actualMonths.map((row) => ({ ...row, forecast: false })), ...forecastMonths.map((row) => ({ ...row, forecast: true }))]
  const n = Math.max(bars.length, 1)
  // 칸 폭은 소득 추이 그래프처럼 MAX_SLOT까지로 묶고 막대 묶음을 가운데에 둔다(실제로는 15~24칸이라 전체 폭을 고르게 채운다)
  const step = Math.min((X1 - X0) / n, MAX_SLOT)
  const barStart = (X0 + X1) / 2 - (step * n) / 2
  // 소득·지출 한 쌍이 칸의 약 80%를 채운다
  const incomeW = Math.min(step * 0.52, BAR_MAX_WIDTH)
  const expenseW = Math.min(step * 0.26, BAR_MAX_WIDTH / 2)
  const hasExpense = Number.isFinite(monthlyExpenseAmount)
  const top = Math.max(...bars.map((row) => row.incomeAmount ?? 0), monthlyExpenseAmount ?? 0, 1_000_000)
  const ymax = Math.ceil((top * 1.2) / 1_000_000) * 1_000_000
  const y = (v) => Y1 - (Math.min(v, ymax) / ymax) * (Y1 - Y0)
  const xMid = (i) => barStart + i * step + step / 2
  const ticks = [0, 1, 2, 3].map((k) => (ymax * k) / 3)
  const hiRow = hi == null ? null : bars[hi.i]
  // 소득 막대의 가로 중앙(left + incomeW / 2) — 말풍선·꼬리 기준점
  const incomeCenter = (i) => xMid(i) - (hasExpense ? (expenseW + 2) / 2 : 0)
  // 지출 막대의 가로 중앙 — 소득 막대 오른쪽에 붙어 있다
  const expenseCenter = (i) => incomeCenter(i) + incomeW / 2 + 2 + expenseW / 2
  const isDeficit = (row) => hasExpense && row.incomeAmount != null && row.incomeAmount < monthlyExpenseAmount

  const splitX = barStart + actualMonths.length * step
  const label = `최근 ${actualMonths.length}개월 소득과 앞으로 ${forecastMonths.length}개월 예측 소득, 월 지출 ${won(monthlyExpenseAmount)}원`

  return (
    <div className="diag-chart-box">
    {/* 안에 고를 수 있는 달 영역이 있어 role="img"(자식을 숨김) 대신 group */}
    <svg className="cf-chart" viewBox={`0 0 ${W} ${H}`} role="group" aria-label={label}>
      {/* 예측 구간 바탕 — 점선 경계 오른쪽을 옅은 면으로 깔아 실제 구간과 구분한다(막대는 테두리 없이 옅게). 눈금선이 위에 보이게 맨 먼저 그린다 */}
      {forecastMonths.length > 0 && <rect x={splitX} y={Y0 - 16} width={barStart + n * step - splitX} height={Y1 - Y0 + 16} rx="8" className="cf-chart__forecast-zone" />}
      {ticks.map((t) => (
        <g key={t}>
          <line x1={X0} x2={X1} y1={y(t)} y2={y(t)} className="cf-chart__grid" />
          <text x={X0 - 10} y={y(t) + 4} className="cf-chart__axis" textAnchor="end">{t === 0 ? '0' : `${won(t / 10000)}만`}</text>
        </g>
      ))}
      {bars.map((row, i) => {
        const left = xMid(i) - (incomeW + (hasExpense ? expenseW + 2 : 0)) / 2
        const deficit = hasExpense && row.incomeAmount != null && row.incomeAmount < monthlyExpenseAmount
        const tone = row.forecast ? ' cf-chart__bar--forecast' : ''
        const incomeClass = `cf-chart__bar${hi?.i === i && hi.kind === 'income' ? ' cf-chart__bar--on' : ''}${deficit ? ' cf-chart__bar--deficit' : ''}${tone}`
        return (
          // --i: 막대가 왼쪽부터 차례로 올라오는 순번(애니메이션 지연, chartBubble.css)
          <g key={row.baseMonth} className="diag-bars" style={{ '--i': i }}>
            {/* 소득 0원인 달은 높이가 0이라 막대가 사라지므로, 실제·예측 구간 모두 바닥선 위에 얇은 표시(높이 ZERO_MARK)를 그린다(위 소득 추이 차트와 같은 방식) */}
            {row.incomeAmount === 0 ? (
              <rect x={left} y={Y1 - ZERO_MARK} width={incomeW} height={ZERO_MARK} rx="1.5" className={`${incomeClass} cf-chart__bar--zero`}>
                <title>{`${monthLabel(row.baseMonth)} 소득 0원${row.forecast ? '(예측)' : ''}`}</title>
              </rect>
            ) : row.incomeAmount != null && (
              <path d={topRoundedBar(left, y(row.incomeAmount), incomeW, Y1 - y(row.incomeAmount), BAR_RADIUS)} className={incomeClass} />
            )}
            {hasExpense && (
              <path d={topRoundedBar(left + incomeW + 2, y(monthlyExpenseAmount), expenseW, Y1 - y(monthlyExpenseAmount), BAR_RADIUS)}
                className={`cf-chart__expense${hi?.i === i && hi.kind === 'expense' ? ' cf-chart__expense--on' : ''}${tone}`} />
            )}
          </g>
        )
      })}
      {forecastMonths.length > 0 && <line x1={splitX} x2={splitX} y1={Y0 - 16} y2={Y1} className="cf-chart__split" />}
      <Pill cx={(X0 + splitX) / 2} text="실제 데이터" />
      {forecastMonths.length > 0 && <Pill cx={(splitX + X1) / 2} text="예측 구간" />}
      {/* 실제·예측 모든 달의 라벨을 빠짐없이 그린다. 달이 많으면(18개 초과, 예: 12+12개월) 글자를 줄여 옆 라벨과 닿지 않게 한다 */}
      {bars.map((row, i) => (
        <text key={`l-${row.baseMonth}`} x={xMid(i)} y={Y1 + 22} textAnchor="middle"
          className={`cf-chart__axis${n > 18 ? ' cf-chart__axis--dense' : ''}${hi?.i === i ? ' cf-chart__axis--on' : ''}`}>{monthLabel(row.baseMonth)}</text>
      ))}
      {/* 막대마다 따로 고른다 — 칸을 소득 쪽·지출 쪽으로 나눠 투명 영역을 덮고, 올리기·누르기·키보드 포커스로 그 막대를 고른다 */}
      {bars.map((row, i) => {
        const slot = barStart + i * step
        const cut = hasExpense ? incomeCenter(i) + incomeW / 2 + 1 : slot + step
        const pick = (kind) => ({ onMouseEnter: () => setHi({ i, kind }), onMouseLeave: () => setHi(null), onClick: () => setHi({ i, kind }), onFocus: () => setHi({ i, kind }), onBlur: () => setHi(null) })
        return (
          <g key={`h-${row.baseMonth}`}>
            <rect x={slot} y={Y0} width={cut - slot} height={Y1 - Y0} className="diag-chart-hit" tabIndex={0}
              aria-label={`${monthLabel(row.baseMonth)} 소득 ${row.incomeAmount == null ? '없음' : `${won(row.incomeAmount)}원`}${isDeficit(row) ? ' (부족한 달)' : ''}${row.forecast ? '(예측)' : ''}`} {...pick('income')} />
            {hasExpense && (
              <rect x={cut} y={Y0} width={slot + step - cut} height={Y1 - Y0} className="diag-chart-hit" tabIndex={0}
                aria-label={`${monthLabel(row.baseMonth)} 지출 ${won(monthlyExpenseAmount)}원${row.forecast ? '(예측)' : ''}`} {...pick('expense')} />
            )}
          </g>
        )
      })}
    </svg>
      {/* 말풍선은 고른 막대 위에 — 소득은 파랑, 부족한 달은 빨강, 지출은 진한 회색 */}
      {hi && hi.kind === 'income' && Number.isFinite(hiRow?.incomeAmount) && (
        <ChartBubble min={(X0 / W) * 100} max={(X1 / W) * 100} x={(incomeCenter(hi.i) / W) * 100} y={((y(hiRow.incomeAmount) - 8) / H) * 100}
          text={`${won(hiRow.incomeAmount)}원`} tone={isDeficit(hiRow) ? 'bad' : undefined} />
      )}
      {hi && hi.kind === 'expense' && hasExpense && (
        <ChartBubble min={(X0 / W) * 100} max={(X1 / W) * 100} x={(expenseCenter(hi.i) / W) * 100} y={((y(monthlyExpenseAmount) - 8) / H) * 100}
          text={`${won(monthlyExpenseAmount)}원`} tone="gray" />
      )}
    </div>
  )
}
