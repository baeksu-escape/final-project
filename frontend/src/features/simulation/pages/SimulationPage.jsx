import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { useAuth } from '../../../common/auth/useAuth.js'
import { Button, Card, Notice, Toast } from '../../../common/components/index.js'
import BannerArt from '../../../common/components/BannerArt.jsx'
import { PATHS } from '../../../common/config/navigation.js'
import { getLoanProducts, matchesLoanScore } from '../../loans/api/loanCatalog.js'
import LoanProductRow from '../../loans/components/LoanProductRow.jsx'
import { HIDDEN_INVALID_MESSAGES, getInputErrors, sameInputs, selectRecommendations } from '../adapters/simulationAdapter.js'
import { useSimulation } from '../api/useSimulation.js'
import DeductionList from '../components/DeductionList.jsx'
import SentenceBuilder from '../components/SentenceBuilder.jsx'
import SimulationResult from '../components/SimulationResult.jsx'
import { DEFAULT_LINE_IDS, SENTENCE_LINES, lineIdOf } from '../components/sentenceLines.js'
import GlossaryTip from '../../ai/components/GlossaryTip.jsx'
import '../styles/simulation.css'

// N-18-4 값을 바꾸고 이만큼 멈추면 자동으로 계산한다(금액을 칠 때마다 요청하지 않게). 계산 함수·검사는 useSimulation 그대로다.
const AUTO_CALC_DELAY_MS = 500

// N-18 신용케어 시뮬레이터 — 문장 속 조건 값을 바꾸면 예상 점수와 금리·한도·부도 확률, 참고 상품이 바로 다시 계산된다.
export default function SimulationPage() {
  const { user } = useAuth()
  const sim = useSimulation(user?.userId)
  const products = useLoanProducts()
  // 처음 문장 줄 + [조건 더하기]로 붙인 줄, 지금 조절 칸이 열린 줄, 예시 값으로 강조할 줄
  const [addedIds, setAddedIds] = useState([])
  // [×]로 문장에서 뺀 줄 — 처음 줄도 뺄 수 있다. [조건 더하기]나 예시 값으로 다시 붙이면 돌아온다
  const [hiddenIds, setHiddenIds] = useState([])
  const [openId, setOpenId] = useState(null)
  const [focusIds, setFocusIds] = useState([])
  const [toast, setToast] = useState('')
  const focusTimer = useRef(null)
  // 최신 calculate를 타이머가 부르도록 렌더가 끝난 뒤 넣어 둔다(렌더 중에는 ref를 바꾸지 않는다)
  const calculateRef = useRef(sim.calculate)
  useEffect(() => { calculateRef.current = sim.calculate })

  useEffect(() => () => clearTimeout(focusTimer.current), [])

  // N-18-4 자동 계산 — 계산할 수 있는 새 조건(검사 통과·마지막 계산과 다름)이고 대기(idle) 상태일 때만 잠시 뒤 기존 calculate를 부른다.
  // 실패(error)하면 applied가 그대로라 canCalculate가 다시 true가 되므로, status로 막지 않으면 같은 실패 요청이 끝없이 반복된다(PR 리뷰).
  // 실패 뒤에는 [다시 계산]을 누르거나 값을 바꾸면(change가 status를 idle로) 다시 계산한다.
  const valuesKey = JSON.stringify(sim.values ?? null)
  useEffect(() => {
    if (!sim.canCalculate || sim.status !== 'idle') return undefined
    const timer = setTimeout(() => calculateRef.current(), AUTO_CALC_DELAY_MS)
    return () => clearTimeout(timer)
  }, [valuesKey, sim.canCalculate, sim.status])

  if (sim.loading) return <p role="status">시뮬레이터 값을 불러오는 중입니다.</p>
  if (sim.error) return <Notice type="warn">{sim.error} <Button onClick={sim.reload}>다시 시도</Button></Notice>

  const values = sim.values ?? {}
  // 결과가 지금 입력과 다른 조건으로 계산된 것인지(대기·계산 중·요청 안 함·실패 포함).
  const stale = Boolean(sim.result) && !sameInputs(values, sim.applied)
  // N-18-7 추천과 카드의 충족 표시는 같은 점수(계산 전에는 현재 점수, 계산 후에는 예상 점수)를 쓴다.
  const shownScore = sim.result?.changed.score ?? sim.currentScore
  const recommendations = selectRecommendations(products.items, shownScore, user?.jobType, matchesLoanScore)
  // N-18 문제가 있는 항목만 해당 줄 아래에 오류를 보여 준다.
  const inputErrors = getInputErrors(values, sim.baseline)
  const unchanged = sameInputs(values, sim.baseline)
  // 지금 입력이 계산된 결과가 있는지(바꾼 값이 없으면 지금 점수 그대로라 계산된 것으로 본다)
  const computed = Boolean(sim.result) && sameInputs(values, sim.applied)
  const pending = !unchanged && !computed && (sim.status === 'calculating' || (sim.canCalculate && sim.status === 'idle'))
  // 문장 끝 점수 — 바꾼 값이 없으면 지금 점수, 계산됐으면 예상 점수, 계산 중이면 이전 숫자를 흐리게,
  // 계산되지 않은 조건(실패·입력 확인·빈 값)은 이전 점수를 결과처럼 보이지 않게 "—"(PR 리뷰)
  const outcome = {
    score: unchanged ? sim.currentScore : computed ? sim.result.changed.score : pending ? (sim.result?.changed.score ?? sim.currentScore) : null,
    delta: computed && !unchanged ? sim.result.delta : null,
    pending,
  }

  // 보여 줄 줄 — 처음 줄 + 붙인 줄 + 내 현재 값과 다른 값이 있는 줄(되돌리기 전까지 사라지지 않게), 정의 순서대로
  const changedIds = SENTENCE_LINES.filter((line) => line.keys.some((key) => values[key] !== sim.baseline?.[key])).map((line) => line.id)
  const shownIds = new Set([...DEFAULT_LINE_IDS, ...addedIds, ...changedIds].filter((id) => changedIds.includes(id) || !hiddenIds.includes(id)))
  const lines = SENTENCE_LINES.filter((line) => shownIds.has(line.id))
  // 맨 위 "지금 내 점수" 아래 안내 — 지금 조건 기준(아직 계산 전)일 때만 보인다. 계산 뒤 감점 요인은 바꿔 본 조건 기준이라
  // "지금 내 점수"와 맞지 않는다(PR 리뷰). 시뮬레이터에서 바꿀 수 없는 요인이면 "바꿔 보세요"라고 하지 않는다.
  const top = sim.result ? null : sim.deductions?.[0]

  // N-18-9 예시 값을 넣고 그 줄을 문장에 붙여 강조한다. 계산은 자동으로 이어진다.
  const handleFill = (example) => {
    sim.fillValues(example)
    const ids = [...new Set(Object.keys(example).map(lineIdOf).filter(Boolean))]
    setAddedIds((current) => [...new Set([...current, ...ids])])
    setHiddenIds((current) => current.filter((id) => !ids.includes(id)))
    setFocusIds(ids)
    setOpenId(ids[0] ?? null)
    setToast(sameInputs({ ...values, ...example }, sim.applied ?? sim.baseline)
      ? '이미 계산한 조건입니다. 결과를 확인해 보세요.'
      : '예시 값을 넣었습니다. 위 문장의 점수가 다시 계산돼요.')
    clearTimeout(focusTimer.current)
    focusTimer.current = setTimeout(() => {
      document.querySelector(`#sim-field-${Object.keys(example)[0]}`)?.scrollIntoView({ block: 'center', behavior: 'smooth' })
    }, 30)
  }
  const handleReset = () => { setFocusIds([]); setAddedIds([]); setHiddenIds([]); setOpenId(null); sim.reset() }
  const handleAdd = (id) => { setAddedIds((current) => [...current, id]); setHiddenIds((current) => current.filter((hidden) => hidden !== id)); setOpenId(id) }
  // 줄 하나만 내 현재 값으로 되돌린다(줄은 그대로). 카드 줄처럼 키가 둘이어도 한 번에 넣는다. 현재 값이 없으면 null — 칩이 "선택하기"로 돌아간다
  const handleResetLine = (line) => sim.fillValues(Object.fromEntries(line.keys.map((key) => [key, sim.baseline?.[key] ?? null])))
  // 줄을 문장에서 뺀다 — 값도 내 현재 값으로 되돌려 계산에 남지 않게 한다
  const handleRemove = (line) => {
    handleResetLine(line)
    setAddedIds((current) => current.filter((id) => id !== line.id))
    setHiddenIds((current) => [...new Set([...current, line.id])])
    setFocusIds((current) => current.filter((id) => id !== line.id))
    setOpenId((current) => (current === line.id ? null : current))
  }
  // 전체 초기화는 바꾼 값이나 붙이고 뺀 줄이 있을 때만 누를 수 있다
  const canReset = !unchanged || addedIds.length > 0 || hiddenIds.length > 0
  return (
    <div className="sim-page">
      <header className="sim-heading">
        <h1 id="sim-title">신용케어 시뮬레이터</h1>
        <p>점수·금리·한도는 더미 데이터예요. 여기서 계산한 점수는 저장되지 않고 내 실제 점수에도 영향을 주지 않아요.</p>
        <BannerArt kind="simulator" />
      </header>

      <section className="sim-hero" aria-labelledby="sim-title">
        {sim.currentScore === null ? <Notice type="warn">저장된 대안 점수가 없어 예상 점수를 계산할 수 없습니다.</Notice> : (
          <div className="sim-hero__now">
            {/* N-30-2 '대안 신용 점수' 툴팁 — 결과 카드 제목에 있던 ?를 이 줄로 옮겼다 */}
            <p>지금 내 점수<GlossaryTip term="대안 신용 점수" />는 <b className="num">{sim.currentScore}</b>점이에요.</p>
            {top && <p className="sim-hint">{top.editable ? '먼저 점수를 가장 많이 깎은 요인부터 바꿔 보세요' : '점수를 가장 많이 깎은 요인'} · {top.label} <span className="sim-neg num">{top.shapScore}점</span></p>}
          </div>
        )}
        <SentenceBuilder lines={lines} values={values} baseline={sim.baseline} inputErrors={inputErrors} openId={openId} focusIds={focusIds}
          onToggle={(id) => setOpenId((current) => (current === id ? null : id))} onChange={sim.setValue} onAdd={handleAdd} onReset={handleReset} onResetLine={handleResetLine} onRemove={handleRemove} addedIds={addedIds} canReset={canReset} outcome={outcome} />
        {sim.calcError && !(sim.status === 'invalid' && HIDDEN_INVALID_MESSAGES.includes(sim.calcError)) && (
          <Notice type="warn">{sim.calcError}{sim.status === 'error' && <> <Button size="sm" onClick={sim.retry}>다시 계산</Button></>}</Notice>
        )}
      </section>

      {/* N-18-9 바꾼 값이 없으면 이전 계산 결과를 넘기지 않는다 — 처음 값으로 직접 되돌렸을 때 이전 조건의 결과가 카드에 남지 않게 */}
      <SimulationResult currentScore={sim.currentScore} currentGradeCode={sim.currentGradeCode} initialMetrics={sim.initialMetrics} result={unchanged ? null : sim.result} stale={!unchanged && !computed} />

      <DeductionList deductions={sim.deductions} onFill={handleFill} />

      <Card title="이 점수로 알아볼 수 있는 대출 상품" className="sim-products">
        <div className="sim-row"><span className="sim-hint">예시 상품이에요. 대출 승인을 뜻하지 않아요.</span><Link to={PATHS.LOANS}>상품 페이지 가기 ›</Link></div>
        <p className={stale ? 'sim-warn' : 'sim-warn sim-reserve'}>위 상품은 이전 조건으로 계산한 점수 기준입니다. 지금 입력으로 다시 계산되면 바뀝니다.</p>
        {products.error ? <Notice type="warn">{products.error}</Notice>
          : recommendations.length ? <div className="loan-list">{recommendations.map((product, index) => <LoanProductRow key={product.productCode ?? product.productId} product={product} rank={index + 1} score={shownScore} />)}</div>
            : <p className="sim-hint">{shownScore === null ? '점수가 없어 상품을 고를 수 없습니다.' : '이 점수와 직군에 맞는 상품이 없습니다.'}</p>}
      </Card>
      <Toast message={toast} onClose={() => setToast('')} />
    </div>
  )
}

// N-18-7 대출 상품 화면과 같은 카탈로그(getLoanProducts)를 읽는다. 상품을 따로 정의하지 않는다.
function useLoanProducts() {
  const [state, setState] = useState({ items: [], error: '' })
  useEffect(() => {
    let active = true
    getLoanProducts().then(
      (items) => { if (active) setState({ items, error: '' }) },
      (error) => { if (active) setState({ items: [], error: error.message }) },
    )
    return () => { active = false }
  }, [])
  return state
}
