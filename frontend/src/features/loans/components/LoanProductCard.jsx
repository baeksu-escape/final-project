import { useState } from 'react'
import { createPortal } from 'react-dom'
import { Link, useLocation } from 'react-router-dom'
import { useAuth } from '../../../common/auth/useAuth.js'
import { Toast } from '../../../common/components/index.js'
import { PATHS } from '../../../common/config/navigation.js'
import { matchesLoanScore, useLoanFavorites } from '../api/loanCatalog.js'
import '../styles/loans.css'

// N-37-1·N-37-3 목록과 추천에서 함께 쓰는 카드다. 점수 조건과 회원별 즐겨찾기만 표시한다.
export default function LoanProductCard({ product, score, workerTypeCode }) {
  const { user } = useAuth()
  // N-37-1 상세로 갈 때 현재 주소(필터 쿼리 포함)를 함께 보내 상세의 "목록으로"가 필터를 유지하게 한다.
  const location = useLocation()
  const { favorites, toggleFavorite, available } = useLoanFavorites(user?.userId)
  const hasScore = typeof score === 'number' && Number.isFinite(score)
  const eligible = matchesLoanScore(product, score)
  const saved = favorites.includes(product.productCode)
  // N-37-3 즐겨찾기 — 저장하는 동안 다시 누르지 못하게 막고, 끝나면 별이 한 번 튀고(pop) 하단에 짧은 안내를 띄운다.
  const [busy, setBusy] = useState(false)
  const [pop, setPop] = useState(0)
  const [toast, setToast] = useState('')
  const handleFavorite = async () => {
    setBusy(true)
    const result = await toggleFavorite(product.productCode)
    setBusy(false)
    if (result) setPop((n) => n + 1)
    // 상품 이름에 따라 조사가 달라 이름은 문장 뒤에 따로 붙인다
    setToast(result === 'added' ? `즐겨찾기에 담았어요 · ${product.name}` : result === 'removed' ? `즐겨찾기에서 뺐어요 · ${product.name}` : '즐겨찾기를 저장하지 못했어요. 잠시 뒤 다시 눌러 주세요.')
  }
  return <article className="loan-card" aria-label={product.name}>
    <div className={`loan-banner loan-banner--${product.providerTheme}`}>
      <span>{product.providerName}</span><span className="loan-ribbon">예시 상품</span><h2>{product.name}</h2>
    </div>
    <div className="loan-card__body">
      <p>{product.description}</p>
      <div className="loan-card__numbers"><span>금리 <strong>연 {product.rateMinPct.toFixed(1)}~{product.rateMaxPct.toFixed(1)}%</strong></span><span>한도 <strong>최대 {product.limitAmount.toLocaleString('ko-KR')}원</strong></span></div>
      <p className="loan-hint">대상 {product.eligibility} · {product.minScore ? `대안 ${product.minScore}점 이상` : '점수 조건 없음'}</p>
      <p className={eligible ? 'loan-score loan-score--met' : 'loan-score'}>{!hasScore ? '점수 조건 확인 불가' : eligible ? '점수 조건 충족' : `${product.minScore - score}점 부족`}{workerTypeCode && !product.workerTypeCodes.includes(workerTypeCode) ? ' · 내 직군 대상 아님' : ''}</p>
      <div className="loan-actions"><Link className="button button--weak button--sm" to={`${PATHS.LOANS}/${encodeURIComponent(product.productCode)}`} state={{ from: location.pathname + location.search }}>상세 보기 ›</Link>
        {/* 공통 Button은 클래스·aria-pressed를 받지 않아 같은 모양(button button--sm)의 button을 쓴다. 누른 상태는 파랑으로 */}
        <button type="button" className={`button button--sm loan-fav${saved ? ' is-on' : ''}`} aria-pressed={saved} disabled={!available || busy} onClick={handleFavorite}>
          <span key={pop} className={pop ? 'loan-fav__star is-pop' : 'loan-fav__star'} aria-hidden="true">{saved ? '★' : '☆'}</span>
          {saved ? '즐겨찾기 해제' : '즐겨찾기'}
        </button></div>
    </div>
    {/* 안내는 body에 그린다 — 카드·페이지 등장 효과의 transform이 fixed 기준을 카드로 바꿔, 카드 안에 두면 화면 아래가 아니라 카드 근처(또는 화면 밖)에 뜬다 */}
    {toast && createPortal(<Toast message={toast} onClose={() => setToast('')} duration={2200} />, document.body)}
  </article>
}
