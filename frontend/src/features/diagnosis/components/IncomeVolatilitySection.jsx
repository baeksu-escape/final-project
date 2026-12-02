import { useEffect, useState } from 'react'
import { useAuth } from '../../../common/auth/useAuth.js'
import { Button, Chip, SegmentedControl } from '../../../common/components/index.js'
import { getIncomeVolatility } from '../api/incomeVolatilityApi.js'
import GlossaryTip from '../../ai/components/GlossaryTip.jsx'
import ChartBubble from './ChartBubble.jsx'
import { BAR_MAX_WIDTH, BAR_RADIUS, topRoundedBar } from './topRoundedBar.js'
import '../styles/incomeVolatility.css'

const VOLATILITY_WARNING_PCT = 12
const VIEW_OPTIONS = [{ value: 'bar', label: '막대' }, { value: 'line', label: '선' }]
const PERIOD_OPTIONS = [{ value: '3', label: '3개월' }, { value: '6', label: '6개월' }, { value: '12', label: '12개월' }]

// N-22 원 단위 금액을 읽기 쉬운 화면 문자열로 만든다.
function formatWon(value) {
  return Number.isFinite(value) ? `${Math.round(value).toLocaleString('ko-KR')}원` : '—'
}

// N-22 변동계수 값을 퍼센트 한 자리로 보여 준다.
function formatPercent(value) {
  return Number.isFinite(value) ? `${value.toFixed(1)}%` : '—'
}

// N-22 연월 키를 안내 문구에 쓰는 한국어 월로 바꾼다.
function formatMonth(value) {
  if (!value) return '—'
  const [year, month] = value.split('-')
  return `${year}년 ${Number(month)}월`
}

// N-22 NULL 또는 형식 오류를 0원 소득으로 오해하지 않게 안내 문구를 고른다(응답의 사유 코드 기준).
function getIncomeUnavailableMessage(reason) {
  if (reason === 'INCOME_MISSING') return '월 소득이 미입력된 달이 있어 소득 지표를 계산할 수 없습니다.'
  return '월 소득 자료를 확인할 수 없어 지표를 계산할 수 없습니다.'
}

// 요약 카드 아이콘 — 장식이라 스크린리더에서 숨긴다.
const ICONS = {
  wallet: <><rect x="3" y="6" width="18" height="13" rx="3" /><path d="M3 9h13a2 2 0 0 1 2 2v1M16 13.5h2" /></>,
  trend: <path d="M3 17l6-6 4 4 8-8M15 7h6v6" />,
  calendar: <><rect x="3" y="5" width="18" height="16" rx="3" /><path d="M3 10h18M8 3v4M16 3v4" /></>,
  star: <path d="M12 3l2.8 5.7 6.2.9-4.5 4.4 1 6.2L12 17.3 6.5 20.2l1-6.2L3 9.6l6.2-.9z" />,
}
function KpiIcon({ name }) {
  return (
    <span className={`iv-kpi__icon iv-kpi__icon--${name}`} aria-hidden="true">
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">{ICONS[name]}</svg>
    </span>
  )
}

// N-22-6 월별 소득 추이 그래프 — 막대(mode='bar')와 선(mode='line')을 같은 축으로 그린다.
// 막대는 연한 파랑, 부족 달은 붉은 막대다. 처음에는 아무 달도 강조하지 않고, 마우스를 올리거나 누르거나 키보드로 고른 달만
// 메인 블루 + 금액 말풍선(ChartBubble, 아래 월별 소득과 지출 그래프와 공통)을 띄운다.
// 선 보기는 첫 달·마지막 달을 차트 양 끝에 붙여 X 간격을 균등하게 나눈다.
const TW = 960, TH = 240, TX0 = 56, TX1 = 940, TY0 = 48, TY1 = 204, LINE_INSET = 14, ZERO_MARK = 3, TREND_MAX_SLOT = 230
function IncomeTrendChart({ rows, deficitMonths, mode }) {
  // 고른 달(칸 번호). null이면 강조·말풍선 없음
  const [hi, setHi] = useState(null)
  const n = Math.max(rows.length, 1)
  // 막대 칸 — 기간이 짧으면(3·6개월) 칸이 너무 넓어져 막대가 뚝뚝 떨어지므로 칸 폭을 TREND_MAX_SLOT까지로 묶고 막대 묶음을 가운데에 둔다.
  // 12개월은 전체 폭을 고르게 채운다. 막대는 칸의 62%(12개월 ≈ 46, 3·6개월은 BAR_MAX_WIDTH 48 — 1440px 화면에서 약 62~66px)
  const step = Math.min((TX1 - TX0) / n, TREND_MAX_SLOT)
  const barStart = (TX0 + TX1) / 2 - (step * n) / 2
  const bw = Math.min(step * 0.62, BAR_MAX_WIDTH)
  const top = Math.max(...rows.map((row) => row.incomeAmount ?? 0), 1_000_000)
  const ymax = Math.ceil((top * 1.2) / 1_000_000) * 1_000_000
  const y = (v) => TY1 - (v / ymax) * (TY1 - TY0)
  const lineStep = n > 1 ? (TX1 - TX0 - LINE_INSET * 2) / (n - 1) : 0
  const x = (i) => (mode === 'line' ? (n > 1 ? TX0 + LINE_INSET + i * lineStep : (TX0 + TX1) / 2) : barStart + i * step + step / 2)
  const ticks = [0, 1, 2, 3].map((k) => (ymax * k) / 3)
  // 고르기 영역 폭 — 막대는 한 칸, 선은 점 사이 간격(점이 하나면 전체)
  const hitW = mode === 'line' ? (n > 1 ? lineStep : TX1 - TX0) : step
  const hiRow = hi == null ? null : rows[hi]
  const points = rows.map((row, i) => (Number.isFinite(row.incomeAmount) ? [x(i), y(row.incomeAmount), i] : null)).filter(Boolean)
  const label = `최근 ${rows.length}개월 월별 소득 ${mode === 'line' ? '선' : '막대'} 그래프: ${rows.map((row) => `${formatMonth(row.baseMonth)} ${formatWon(row.incomeAmount)}`).join(', ')}`
  return (
    <div className="diag-chart-box">
    {/* 안에 고를 수 있는 달 영역이 있어 role="img"(자식을 숨김) 대신 group */}
    <svg className="iv-trend__chart" viewBox={`0 0 ${TW} ${TH}`} role="group" aria-label={label}>
      {ticks.map((t) => (
        <g key={t}>
          <line x1={TX0} x2={TX1} y1={y(t)} y2={y(t)} className="iv-trend__grid" />
          <text x={TX0 - 10} y={y(t) + 4} textAnchor="end" className="iv-trend__axis">{t === 0 ? '0' : `${Math.round(t / 10000).toLocaleString('ko-KR')}만`}</text>
        </g>
      ))}
      {mode === 'line' ? (
        <>
          {/* 빈 달은 선을 끊지 않고 건너뛴다(점만 빠진다). */}
          {/* 처음 그릴 때 선이 왼쪽부터 그려지고(pathLength=1) 점이 차례로 나타난다(chartBubble.css) */}
          <polyline points={points.map(([px, py]) => `${px},${py}`).join(' ')} pathLength="1" className="iv-line diag-line-draw" />
          {points.map(([px, py, i]) => (
            <circle key={rows[i].baseMonth} cx={px} cy={py} r={i === hi ? 5 : 3} style={{ '--i': i }} className={i === hi ? 'iv-dot iv-dot--on diag-dot-in' : 'iv-dot diag-dot-in'} />
          ))}
        </>
      ) : rows.map((row, i) => {
        if (!Number.isFinite(row.incomeAmount)) return null
        const cls = `iv-bar${deficitMonths?.includes(row.baseMonth) ? ' iv-bar--short' : ''}${i === hi ? ' iv-bar--on' : ''}`
        // 소득 0원인 달은 막대 높이가 0이라 사라지므로 바닥선 위에 얇은 막대(높이 ZERO_MARK)로 자리를 표시한다
        // --i: 막대가 왼쪽부터 차례로 올라오는 순번(chartBubble.css diag-bars)
        if (row.incomeAmount === 0) return <g key={row.baseMonth} className="diag-bars" style={{ '--i': i }}><rect x={x(i) - bw / 2} y={TY1 - ZERO_MARK} width={bw} height={ZERO_MARK} rx="1.5" className={`${cls} iv-bar--zero`}><title>{`${formatMonth(row.baseMonth)} 소득 0원`}</title></rect></g>
        const yTop = y(row.incomeAmount)
        return <g key={row.baseMonth} className="diag-bars" style={{ '--i': i }}><path d={topRoundedBar(x(i) - bw / 2, yTop, bw, TY1 - yTop, BAR_RADIUS)} className={cls} /></g>
      })}
      {rows.map((row, i) => (
        <text key={`m-${row.baseMonth}`} x={x(i)} y={TY1 + 22} textAnchor="middle" className={i === hi ? 'iv-trend__axis iv-trend__axis--on' : 'iv-trend__axis'}>{Number(row.baseMonth.slice(5, 7))}월</text>
      ))}
      {rows.map((row, i) => (
        <rect key={`h-${row.baseMonth}`} x={x(i) - hitW / 2} y={TY0} width={hitW} height={TY1 - TY0} className="diag-chart-hit"
          tabIndex={0} aria-label={`${formatMonth(row.baseMonth)} 소득 ${formatWon(row.incomeAmount)}`}
          onMouseEnter={() => setHi(i)} onMouseLeave={() => setHi(null)} onClick={() => setHi(i)} onFocus={() => setHi(i)} onBlur={() => setHi(null)} />
      ))}
    </svg>
      {/* 꼬리 끝 = 막대 윗변 가운데(선은 점 위) */}
      {Number.isFinite(hiRow?.incomeAmount) && (
        <ChartBubble min={(TX0 / TW) * 100} max={(TX1 / TW) * 100} x={(x(hi) / TW) * 100} y={((y(hiRow.incomeAmount) - (mode === 'line' ? 10 : 8)) / TH) * 100} text={formatWon(hiRow.incomeAmount)} />
      )}
    </div>
  )
}

// N-22-6 월별 소득 표 — 최고는 표에서 계산하며 최저·부족 표시는 변동성 응답이 있을 때 붙인다.
// 급여소득자는 월급 1건이 같은 금액 12개월로 내려오므로, 금액이 모두 같으면 최고·최저 배지를 숨긴다.
function MonthlyIncomeTable({ rows, lowestBaseMonth, deficitMonths }) {
  const incomes = rows.filter((row) => Number.isFinite(row.incomeAmount))
  const varies = incomes.some((row) => row.incomeAmount !== incomes[0].incomeAmount)
  const highest = varies ? incomes.reduce((topRow, row) => (row.incomeAmount > topRow.incomeAmount ? row : topRow)) : null
  const lowest = varies ? rows.find((row) => row.baseMonth === lowestBaseMonth) ?? null : null
  const hasDeficit = Boolean(deficitMonths) && rows.some((row) => deficitMonths.includes(row.baseMonth))
  return (
    <>
      <div className="data-table-wrap">
        <table className="data-table">
          <thead><tr><th scope="col">월</th><th scope="col">소득</th></tr></thead>
          <tbody>
            {rows.map((row) => (
              <tr key={row.baseMonth}>
                <td>
                  {formatMonth(row.baseMonth)}
                  {highest?.baseMonth === row.baseMonth && <> <Chip accent>최고</Chip></>}
                  {/* N-22-1 최저·부족은 공통 Chip이 className을 받지 않아 같은 chip 모양에 색 수식 클래스를 단 span을 쓴다. */}
                  {lowest?.baseMonth === row.baseMonth && <> <span className="chip iv-badge--low">최저</span></>}
                  {deficitMonths?.includes(row.baseMonth) && <> <span className="chip iv-badge--short">부족</span></>}
                </td>
                <td className="num">{formatWon(row.incomeAmount)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {hasDeficit && <p className="iv-note">부족: 소득이 월 고정지출보다 적은 달</p>}
    </>
  )
}

// N-22-6 최근 12개월 소득 추이 카드 — 머리(제목·최근 달 금액·전월 대비·기간 선택), 막대, 평균·최고·최저 3칸, 펼치는 세부 지표·표.
// 평균·최고·최저는 고른 기간의 막대를 그대로 모은 표시용 값이다(12개월 공식 지표는 위 요약 카드와 세부 지표가 서버 값을 쓴다).
function IncomeTrendCard({ months, stats, deficitMonths, fixedExpenseRatio }) {
  const [period, setPeriod] = useState('12')
  const [view, setView] = useState('bar')
  const all = Array.isArray(months) ? months : []
  const rows = all.slice(-Number(period))
  const incomes = rows.filter((row) => Number.isFinite(row.incomeAmount))
  const latest = incomes.at(-1) ?? null
  const prev = latest ? all[all.indexOf(latest) - 1] : null
  const changePct = latest && Number.isFinite(prev?.incomeAmount) && prev.incomeAmount > 0
    ? ((latest.incomeAmount - prev.incomeAmount) / prev.incomeAmount) * 100 : null
  // 전월 대비 증감액(원) — 비율(%)만 보이면 금액으로 읽혀 헷갈려서 같이 보여 준다(12/02)
  const changeAmount = changePct === null ? null : latest.incomeAmount - prev.incomeAmount
  const amounts = incomes.map((row) => row.incomeAmount)
  const average = amounts.length ? amounts.reduce((sum, v) => sum + v, 0) / amounts.length : null
  const recentDirection = stats?.recentThreeVsAnnualAverageAmount
  const changeDir = changePct > 0 ? 'iv-delta--up' : changePct < 0 ? 'iv-delta--down' : ''
  const monthOnly = (value) => formatMonth(value).replace(/^\d+년 /, '')

  return (
    <section className="card iv-trend" aria-labelledby="iv-trend-title">
      <div className="iv-trend__head">
        <div className="iv-trend__headline">
          <h3 id="iv-trend-title">내 최근 {period}개월 소득 추이</h3>
          {/* 가장 최근 달 소득 → 바로 아래에 지난달보다 얼마(원)·몇 %가 달라졌는지를 크게. 비율(%)만 보이면 금액으로 읽혀 헷갈린다(12/02) */}
          {changePct != null && (
            <p className={`iv-delta ${changeDir}`}>
              <b>{changeAmount > 0 ? '▲ ' : changeAmount < 0 ? '▼ ' : ''}{formatWon(Math.abs(changeAmount))}</b>
              <span>({changePct > 0 ? '+' : ''}{changePct.toFixed(1)}%)</span>
              <small>지난달({monthOnly(prev.baseMonth)}) {formatWon(prev.incomeAmount)}보다 {changeAmount > 0 ? '늘었어요' : changeAmount < 0 ? '줄었어요' : '같아요'}</small>
            </p>
          )}
          {changePct == null && latest && <p className="iv-delta"><b>{formatWon(latest.incomeAmount)}</b><small>{monthOnly(latest.baseMonth)} 소득 · 비교할 지난달 소득이 없어요</small></p>}
        </div>
        <div className="iv-trend__filters">
          <SegmentedControl label="그래프 모양" options={VIEW_OPTIONS} value={view} onChange={setView} />
          <SegmentedControl label="기간" options={PERIOD_OPTIONS} value={period} onChange={setPeriod} />
        </div>
      </div>

      {rows.length === 0 ? <p className="iv-unavailable">소득 기록이 없어요.</p> : (
        <div className="iv-trend__chart-wrap">
          <IncomeTrendChart rows={rows} deficitMonths={deficitMonths} mode={view} />
        </div>
      )}

      <dl className="iv-trend__stats">
        <div><dt>평균 소득</dt><dd>{formatWon(average)}</dd></div>
        <div><dt>최고 소득</dt><dd>{formatWon(amounts.length ? Math.max(...amounts) : null)}</dd></div>
        <div><dt>최저 소득</dt><dd>{formatWon(amounts.length ? Math.min(...amounts) : null)}</dd></div>
      </dl>

      {(stats || rows.length > 0) && (
        <details className="iv-more">
          <summary>세부 지표와 월별 표 보기</summary>
          {stats && (
            <dl className="iv-details__grid">
              <div><dt>소득 중앙값</dt><dd>{formatWon(stats.medianAmount)}</dd></div>
              <div><dt>소득 표준편차</dt><dd>{formatWon(stats.standardDeviation)}</dd></div>
              <div><dt>소득 0원인 달</dt><dd>{stats.zeroIncomeMonthCount}개월</dd></div>
              <div>
                <dt>최근 3개월 월평균</dt>
                <dd>{formatWon(stats.recentThreeAverageAmount)}</dd>
                <span>12개월 평균보다 {recentDirection > 0 ? '높습니다' : recentDirection < 0 ? '낮습니다' : '같습니다'} ({formatWon(Math.abs(recentDirection))})</span>
              </div>
              <div>
                <dt>가장 적게 번 달과 월 고정지출</dt>
                <dd>{Number.isFinite(fixedExpenseRatio) ? `최저 소득 대비 ${formatPercent(fixedExpenseRatio)}` : '비율을 확인할 수 없습니다.'}</dd>
                <span>{formatMonth(stats.lowestMonth?.baseMonth)} {formatWon(stats.lowestMonth?.incomeAmount)}</span>
              </div>
              <div><dt>가장 많이 번 달과 적게 번 달의 차이<GlossaryTip term="소득이 가장 많은 달·적은 달" /></dt><dd>{formatWon(stats.gapAmount)}</dd></div>
            </dl>
          )}
          {all.length > 0 && <MonthlyIncomeTable rows={all} lowestBaseMonth={stats?.lowestMonth?.baseMonth} deficitMonths={deficitMonths} />}
        </details>
      )}
    </section>
  )
}

// N-22-5 소득 안정성 배너 — 부족 달·변동계수로 상태를 고르고, 오른쪽 상자에 월 고정지출 기준 부족 달 수를 보여 준다.
// 변동계수를 계산할 수 없으면(평균 소득 0원) 부족 달이 없어도 "안정적"이라고 하지 않는다.
function StabilityBanner({ deficits, nearestDeficit, highVolatility, cvUnknown }) {
  const ok = deficits.length === 0 && !highVolatility && !cvUnknown
  const title = ok ? '안정적인 소득 흐름이에요!' : deficits.length ? '소득이 부족한 달이 있어요'
    : cvUnknown ? '소득 안정성을 판단할 수 없어요' : '소득 변동이 큰 편이에요'
  let desc = '최근 12개월 동안 월 고정지출보다 소득이 적은 달이 없습니다.'
  if (nearestDeficit) {
    const when = nearestDeficit.dueMonth ? `${formatMonth(nearestDeficit.dueMonth)}(${nearestDeficit.monthsUntil}개월 뒤)` : `${nearestDeficit.monthsUntil}개월 뒤`
    desc = `가장 가까운 부족 달은 ${when}, 미리 모아 둘 금액은 ${formatWon(nearestDeficit.reserveAmount)}입니다.`
  } else if (highVolatility) desc = `소득 변동계수가 ${VOLATILITY_WARNING_PCT}%를 넘어 달마다 들어오는 돈의 차이가 큽니다.`
  else if (cvUnknown) desc = '평균 소득이 0원이라 소득 변동계수를 계산할 수 없습니다. 데이터 입력에서 소득을 확인해 주세요.'
  return (
    <div className={ok ? 'iv-stability' : 'iv-stability iv-stability--warn'}>
      <span className="iv-stability__icon" aria-hidden="true">
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round">
          {ok ? <path d="M6 12.5l4 4 8-9" /> : <path d="M12 7v6M12 17h.01" />}
        </svg>
      </span>
      <div className="iv-stability__text">
        <span>소득 안정성</span>
        <strong>{title}</strong>
        <p>{desc}</p>
      </div>
      <div className="iv-stability__box">
        <KpiIcon name="calendar" />
        <div>
          {/* 아래 "월별 소득과 지출"의 빨간 막대(원리금 포함 월 지출 기준)와 기준이 달라 기준을 함께 쓴다 */}
          <span>소득 부족 월 · 월 고정지출 기준</span>
          <strong>{deficits.length}개월</strong>
        </div>
      </div>
    </div>
  )
}

// N-22-1 지표 조회 상태 — 회원·직군·기준 자료가 바뀌거나 화면을 떠나면 늦은 응답을 버리고, 실패하면 다시 시도할 수 있다.
function useIncomeVolatility(userId, workerTypeCode, baseline) {
  const [revision, setRevision] = useState(0)
  const [state, setState] = useState({ scope: null, result: null, error: '' })
  const sameScope = (other) => other && other.userId === userId && other.workerTypeCode === workerTypeCode
    && other.baseline === baseline && other.revision === revision

  useEffect(() => {
    let active = true
    const current = { userId, workerTypeCode, baseline, revision }
    getIncomeVolatility({ userId, baseline }).then(
      (result) => { if (active) setState({ scope: current, result, error: '' }) },
      (error) => { if (active) setState({ scope: current, result: null, error: error.message }) },
    )
    return () => { active = false }
  }, [userId, workerTypeCode, baseline, revision])

  const ready = sameScope(state.scope)
  return { loading: !ready, result: ready ? state.result : null, error: ready ? state.error : '', retry: () => setRevision((value) => value + 1) }
}

// N-22-3·4·5·6 변동성 요약 — 서버(DIAG-07-1) 결과로 요약 카드 4장 → 12개월 추이 → 안정성 배너 순서로 그린다.
// data는 현금흐름 화면이 이미 받은 기준 자료(getCashFlowData 응답)이며, 지표 자체는 직접 계산하지 않는다.
export default function IncomeVolatilitySection({ data }) {
  const { user } = useAuth()
  const query = useIncomeVolatility(user?.userId, user?.jobType, data)
  const response = query.result
  const stats = response?.stats ?? null
  const deficits = response?.deficits ?? null
  const deficitMonths = deficits?.map((item) => item.baseMonth)
  const months = Array.isArray(data?.months) ? data.months : []
  // 12% 초과 강조는 화면 표시 기준(시연 설정 상수)이다.
  const highVolatility = stats?.coefficientOfVariationPct != null
    && stats.coefficientOfVariationPct > VOLATILITY_WARNING_PCT
  let volatilityLabel = '소득 자료를 확인해 주세요.'
  if (stats) {
    if (stats.coefficientOfVariationPct == null) volatilityLabel = '평균 소득이 0원이라 계산할 수 없습니다.'
    else volatilityLabel = highVolatility ? '변동이 큼 (12% 초과)' : '안정적 (12% 이하)'
  }

  return (
    <section className="iv-section" aria-labelledby="iv-title">
      <h2 className="iv-title" id="iv-title">소득 변동성 요약</h2>
      {query.loading && <p className="iv-unavailable" role="status">소득 변동성 지표를 불러오는 중입니다.</p>}
      {query.error && <p className="iv-unavailable" role="status">{query.error} <Button size="sm" onClick={query.retry}>다시 시도</Button></p>}
      {response && !stats && <p className="iv-unavailable" role="status">{getIncomeUnavailableMessage(response.unavailableReason)}</p>}

      <div className="iv-kpis">
        <article className="iv-kpi">
          <KpiIcon name="wallet" />
          <h3>월평균 소득</h3>
          <p className="iv-kpi__value">{formatWon(stats?.averageAmount)}</p>
          <span>최근 12개월</span>
        </article>
        <article className={`iv-kpi${highVolatility ? ' iv-kpi--high' : ''}`}>
          <KpiIcon name="trend" />
          <h3>소득 변동계수<GlossaryTip term="변동계수" /></h3>
          <p className="iv-kpi__value">{formatPercent(stats?.coefficientOfVariationPct)}</p>
          <span>{volatilityLabel}</span>
        </article>
        <article className="iv-kpi">
          <KpiIcon name="calendar" />
          <h3>고정지출 미달 월<GlossaryTip term="고정지출" /></h3>
          <p className="iv-kpi__value">{deficits == null ? '—' : `${deficits.length}개월`}</p>
          <span>소득이 월 고정지출보다 적은 달</span>
        </article>
        {/* 최근 달 소득은 아래 추이 카드 제목에 크게 나오므로, 여기는 서버가 낸 가장 적게 번 달을 보여 준다 */}
        <article className="iv-kpi">
          <KpiIcon name="star" />
          <h3>가장 적게 번 달</h3>
          <p className="iv-kpi__value">{formatWon(stats?.lowestMonth?.incomeAmount)}</p>
          <span>{formatMonth(stats?.lowestMonth?.baseMonth)}</span>
        </article>
      </div>

      {months.length > 0 && (
        <IncomeTrendCard months={months} stats={stats} deficitMonths={deficitMonths} fixedExpenseRatio={response?.fixedExpenseRatio} />
      )}

      {deficits != null && <StabilityBanner deficits={deficits} nearestDeficit={response.nearestDeficit} highVolatility={highVolatility}
        cvUnknown={stats?.coefficientOfVariationPct == null} />}
      {/* N-22-6 부족한 달 카드 — 다시 올 때가 가까운 순서(최근 12개월 안에서는 오래된 달부터)로 그린다.
          하나뿐이면 가로 한 줄 카드로 전체 폭을 쓰고, 둘 이상일 때만 여러 칸으로 나눈다.
          달 표기는 요약 카드와 같은 "2026년 6월", 위 배너의 "다시 올 달"과 헷갈리지 않게 지난 달임과 다시 올 때를 함께 쓴다. */}
      {deficits?.length > 0 && (
        <div className="iv-deficits">
          <p className="iv-deficits__caption">지난 12개월 중 소득이 월 고정지출보다 적었던 달</p>
          <ul className={deficits.length === 1 ? 'iv-deficits__list iv-deficits__list--single' : 'iv-deficits__list'} aria-label="소득 부족 달">
            {[...deficits].sort((a, b) => a.monthsUntilNextOccurrence - b.monthsUntilNextOccurrence).map((item) => (
              <li key={item.baseMonth} className="panel-sunk">
                <strong>{formatMonth(item.baseMonth)}</strong>
                <span>소득 <b className="num">{formatWon(item.incomeAmount)}</b></span>
                <span>부족액 <b className="num">{formatWon(item.shortageAmount)}</b></span>
                {Number.isSafeInteger(item.monthsUntilNextOccurrence) && <span className="iv-deficits__next">{item.monthsUntilNextOccurrence}개월 뒤 같은 달이 다시 와요</span>}
              </li>
            ))}
          </ul>
        </div>
      )}
    </section>
  )
}
