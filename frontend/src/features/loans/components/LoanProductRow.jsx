import { useState } from 'react'
import { createPortal } from 'react-dom'
import { Link, useLocation } from 'react-router-dom'
import { useAuth } from '../../../common/auth/useAuth.js'
import { Button, Modal } from '../../../common/components/index.js'
import { PATHS } from '../../../common/config/navigation.js'
import { matchesLoanScore, useLoanFavorites } from '../api/loanCatalog.js'
import { formatWon } from '../interestCalc.js'
import ProviderIcon from './ProviderIcon.jsx'
import '../styles/loans.css'

// N-37-1 목록 한 줄(비교 화면 시안, 12/02) — 순위 · 금융사 · 상품명·특징 칩 · 금리 · 한도 · 점수 조건 충족 · [신청하기][상세][☆].
// 카드(LoanProductCard)는 시뮬레이터 추천이 그대로 쓴다. 승인 가능성은 판단하지 않아 '점수 조건 충족'만 보여 주고, [신청하기]는 N-37-2처럼 시연용 안내만 연다.
// compact: 한눈에 카드 안의 한 줄 모양(순위·점수 조건 칩을 숨기고 아이콘·이름·금리·한도·버튼만, CSS가 정한다).
export default function LoanProductRow({ product, rank, score, compact = false }) {
  const { user } = useAuth()
  const location = useLocation()
  const { favorites, toggleFavorite, available } = useLoanFavorites(user?.userId)
  const [busy, setBusy] = useState(false)
  const [applying, setApplying] = useState(false)
  const hasScore = typeof score === 'number' && Number.isFinite(score)
  const eligible = matchesLoanScore(product, score)
  const saved = favorites.includes(product.productCode)
  const tags = (product.features ?? []).slice(0, 2)

  const handleFavorite = async () => {
    setBusy(true)
    await toggleFavorite(product.productCode)
    setBusy(false)
  }

  return (
    <article className={`loan-row${compact ? ' loan-row--compact' : ''}`} aria-label={product.name}>
      <span className="loan-row__rank num">{rank}</span>
      <ProviderIcon sector={product.providerSector} size={compact ? 36 : 44} />
      <div className="loan-row__main">
        <small>{product.providerName}</small>
        <b>{product.name}</b>
        {tags.length > 0 && <ul className="loan-row__tags">{tags.map((tag) => <li key={tag}>{tag}</li>)}</ul>}
      </div>
      <div className="loan-row__num loan-row__num--rate">
        <span>금리 (최저 ~ 최고)</span>
        <strong className="loan-row__rate num">연 {product.rateMinPct.toFixed(1)} ~ {product.rateMaxPct.toFixed(1)}%</strong>
      </div>
      <div className="loan-row__num loan-row__num--limit">
        <span>한도</span>
        <strong className="num">최대 {formatWon(product.limitAmount)}</strong>
      </div>
      <span className={`loan-row__status${eligible ? ' is-ok' : ''}`}>
        {!hasScore ? '점수 조건 확인 불가' : eligible ? '✓ 점수 조건 충족' : `${product.minScore - score}점 부족`}
      </span>
      <div className="loan-row__actions">
        <Button variant="primary" size="sm" onClick={() => setApplying(true)}>신청하기</Button>
        <Link className="button button--weak button--sm" to={`${PATHS.LOANS}/${encodeURIComponent(product.productCode)}`} state={{ from: location.pathname + location.search }}>상세</Link>
        <button type="button" className={`button button--sm loan-fav${saved ? ' is-on' : ''}`} aria-pressed={saved} aria-label={saved ? `${product.name} 즐겨찾기 해제` : `${product.name} 즐겨찾기`}
          disabled={!available || busy} onClick={handleFavorite}>{saved ? '★' : '☆'}</button>
      </div>
      {/* body로 빼서 띄운다 — 페이지 등장 효과의 transform에 갇히면 화면 가운데에 뜨지 않는다 */}
      {applying && createPortal(
        <Modal open onClose={() => setApplying(false)} title="시연용 신청 안내">
          <p>이 상품은 더미 상품입니다. 실제 대출 신청이나 개인정보 전송은 이루어지지 않습니다.</p>
          <Button onClick={() => setApplying(false)}>확인</Button>
        </Modal>,
        document.body,
      )}
    </article>
  )
}
