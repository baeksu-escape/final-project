import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useAuth } from '../../../common/auth/useAuth.js'
import { Button, MoneyInput, Notice, SegmentedControl } from '../../../common/components/index.js'
import { JOB_TYPE_LABELS } from '../../../common/config/jobTypes.js'
import { matchesLoanScore, useLoanFavorites } from '../api/loanCatalog.js'
import { useLoanCatalog } from '../api/useLoanCatalog.js'
import LoanProductRow from '../components/LoanProductRow.jsx'
import { formatWon, parseTermMonths } from '../interestCalc.js'
import '../styles/loans.css'

const MONTH_CHOICES = [{ value: 0, label: '상관없음' }, ...[12, 24, 36, 48, 60].map((value) => ({ value, label: `${value}개월` }))]
const SORTS = [{ value: 'fit', label: '나에게 유리한 순' }, { value: 'rate', label: '금리순' }, { value: 'limit', label: '한도순' }]
const NO_CONDITION = Object.freeze({ amount: null, months: 0 })

// N-37-1 대출 상품 비교 화면(12/02 시안 반영) — 위에서 필요한 금액·기간으로 조회하고, 탭 4개(전체·점수 조건 충족·내 직군·즐겨찾기)로 거르고,
// 순위가 붙은 목록을 정렬해 본다. UI 전용 더미 상품이며 실제 승인 가능성은 판단하지 않는다.
export default function LoanProductsPage() {
  const { user } = useAuth()
  const { products, score, loading, error, scoreNotice, scoreError, reload } = useLoanCatalog(user?.userId)
  const { favorites } = useLoanFavorites(user?.userId)
  // N-37-1 탭은 주소 쿼리(?filter=)에 담아 새로고침·뒤로 가기에도 유지한다. 'all'이거나 모르는 값이면 전체이고 쿼리를 두지 않는다.
  const [searchParams, setSearchParams] = useSearchParams()
  const queryFilter = searchParams.get('filter')
  const filter = ['score', 'job', 'favorites'].includes(queryFilter) ? queryFilter : 'all'
  const setFilter = (value) => setSearchParams(value === 'all' ? {} : { filter: value }, { replace: true })
  // 조회 조건 — 입력 중인 값(draft)은 [내 한도 조회하기]를 눌러야 적용(applied)된다
  const [draft, setDraft] = useState(NO_CONDITION)
  const [applied, setApplied] = useState(NO_CONDITION)
  const [sort, setSort] = useState('fit')

  // 조건에 맞는 상품 — 필요한 금액이 상품 최대 한도 이내이고, 고른 기간이 상품 기간 범위 안이다(기간 글자를 못 읽으면 막지 않는다)
  const fitsCondition = (product) => {
    if (applied.amount && product.limitAmount < applied.amount) return false
    const term = applied.months ? parseTermMonths(product.termText) : null
    return !term || (applied.months >= term.min && applied.months <= term.max)
  }
  const filtered = products.filter(fitsCondition).filter((product) => filter === 'score' ? matchesLoanScore(product, score)
    : filter === 'job' ? product.workerTypeCodes.includes(user?.jobType)
      : filter === 'favorites' ? favorites.includes(product.productCode) : true)
  // 정렬은 복사본만 한다. '유리한 순' = 즐겨찾기 먼저 → 점수 조건 충족 먼저 → 금리 낮은 순. 금리순·한도순은 그 기준만(동률은 카탈로그 순서 유지)
  const fit = (left, right) => Number(favorites.includes(right.productCode)) - Number(favorites.includes(left.productCode))
    || Number(matchesLoanScore(right, score)) - Number(matchesLoanScore(left, score)) || left.rateMinPct - right.rateMinPct
  const shown = [...filtered].sort(sort === 'rate' ? (left, right) => left.rateMinPct - right.rateMinPct
    : sort === 'limit' ? (left, right) => right.limitAmount - left.limitAmount : fit)
  const hasCondition = Boolean(applied.amount || applied.months)
  const reset = () => { setDraft(NO_CONDITION); setApplied(NO_CONDITION) }

  return <div className="loans-page">
    <header className="loan-hero">
      <h1>내 한도·금리, 한 번에 비교해요</h1>
      <p>여러 금융사의 조건을 한꺼번에 놓고, 나에게 맞는 순서로 보여 드려요.</p>
      <ul className="loan-hero__chips">
        <li className="is-blue">{score == null ? '점수를 산출하면 점수 조건도 비교해 드려요' : `내 대안 점수 ${score}점 기준`}</li>
        <li>더미 상품 {products.length || ''}개 비교</li>
      </ul>
      <form className="loan-form" onSubmit={(event) => { event.preventDefault(); setApplied(draft) }}>
        <MoneyInput label="필요한 금액" value={draft.amount} onChange={(amount) => setDraft((current) => ({ ...current, amount }))} placeholder="상관없음" />
        <div className="loan-form__field">
          <span>대출 기간</span>
          <SegmentedControl label="대출 기간" value={draft.months} onChange={(months) => setDraft((current) => ({ ...current, months }))} options={MONTH_CHOICES} />
        </div>
        <Button type="submit" variant="primary">내 한도 조회하기</Button>
      </form>
    </header>
    <Notice>더미 상품 · 실제 상품 아님. UI 시연용 임시 자료이며 금리·한도는 같은 점수대의 참고 정보입니다. 점수 조건 충족은 대출 승인을 뜻하지 않습니다.</Notice>

    <SegmentedControl label="상품 거르기" value={filter} onChange={setFilter} options={[
      { value: 'all', label: `전체 ${products.length}` }, { value: 'score', label: '점수 조건 충족' },
      { value: 'job', label: `${JOB_TYPE_LABELS[user?.jobType] ?? '내 직군'} 대상` },
      { value: 'favorites', label: `즐겨찾기 ${favorites.length}` },
    ]} />
    {loading ? <p role="status">상품을 불러오는 중입니다.</p> : error ? <Notice type="warn">{error} <Button onClick={reload}>다시 시도</Button></Notice> : <>
      {scoreError && <Notice type="warn">{scoreError} <Button onClick={reload}>점수 다시 불러오기</Button></Notice>}
      {scoreNotice && <Notice>{scoreNotice}</Notice>}
      <div className="loan-results__head">
        <h2>조회 결과 <span className="num">{shown.length}</span>개{hasCondition && <small className="num"> · {applied.amount ? `${formatWon(applied.amount)} 이상 ` : ''}{applied.months ? `${applied.months}개월` : ''}</small>}</h2>
        <SegmentedControl label="정렬" value={sort} onChange={setSort} options={SORTS} />
      </div>
      {shown.length ? <div className="loan-list">{shown.map((product, index) => <LoanProductRow key={product.productCode} product={product} rank={index + 1} score={score} />)}</div>
        : <div className="loan-empty-box">
          <p className="loan-empty">{filter === 'favorites' ? '즐겨찾기한 상품이 없습니다. 상품의 ☆을 눌러 모아 보세요.' : hasCondition ? '이 조건에 맞는 상품이 없어요. 금액을 줄이거나 기간을 바꿔 보세요.' : '조건에 맞는 상품이 없습니다.'}</p>
          {hasCondition && <Button size="sm" onClick={reset}>조회 조건 지우기</Button>}
        </div>}
    </>}

    <section className="loan-notes" aria-label="유의 안내">
      <h2>받기 전에 꼭 확인해요</h2>
      <ul>
        <li>금리는 최저와 최고를 함께 보여 줘요. 실제 금리는 개인별 심사로 정해져요.</li>
        <li>중도상환수수료와 인지세 같은 부대비용은 상품 상세에서 확인해요.</li>
        <li>점수 조건 충족은 대출 승인이 아니에요. 같은 점수대의 참고 정보예요.</li>
        <li>많이 빌리면 점수가 내려갈 수 있어요. 상환 능력에 맞게 빌려야 해요.</li>
      </ul>
    </section>
  </div>
}
