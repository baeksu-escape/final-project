import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { PATHS } from '../../../common/config/navigation.js'
import { getLoanProducts, pickDiverseRecommendations } from '../../loans/api/loanCatalog.js'
import LoanProductRow from '../../loans/components/LoanProductRow.jsx'
import { getGroupComparison } from '../api/groupComparisonApi.js'
import { getScorePercentile } from '../api/scorePercentileApi.js'
import { diffText, formatNumber } from '../comparisonCodes.js'
import { peerSummary } from '../peerData.js'

// 한눈에(홈) 우측 상단 '또래·직군 비교' 축소형 — 상세(비교 분석 화면의 또래 비교 카드)에서 핵심만 남겼다(12/02).
// 위: 한 줄 요약 · 내 집단 평균과 내 위치 · 전체/직군/연령대 평균 3줄(인원·차이 중복·모델 각주는 상세에만). 아래: '내 점수 맞춤 대출상품'.
// 데이터는 상세와 같다: 내 집단 평균·상위 n%·직군·연령대 평균은 RPT-05, 전체 평균은 ADM-04(실패해도 나머지는 보여 주고 '—').
const score = (value) => (value === null || value === undefined ? '—' : `${value.toFixed(1)}점`)

export default function PeerCompareMini() {
  const [state, setState] = useState({ position: null, error: null })
  const [overallAvg, setOverallAvg] = useState(null)
  // [다시 시도]를 누르면 1씩 올려 다시 불러온다
  const [reloadKey, setReloadKey] = useState(0)

  useEffect(() => {
    let alive = true
    getScorePercentile()
      .then((position) => alive && setState({ position, error: null }))
      .catch((error) => alive && setState({ position: null, error }))
    getGroupComparison()
      .then((data) => alive && setOverallAvg(data.overall?.avgAltScore ?? null))
      .catch(() => {})
    return () => { alive = false }
  }, [reloadKey])

  const { position, error } = state
  const noScore = error?.status === 404 && error.data?.code === 'ASSESSMENT_NOT_FOUND'

  return (
    <article className="dash-card peer-mini" aria-label="또래·직군 비교">
      <div className="dash-card__head"><h2>또래·직군 비교</h2><Link to={PATHS.COMPARISON} className="dash-more">비교 분석 →</Link></div>
      {error ? (
        noScore ? <p className="hint">점수를 산출하면 또래와 비교해 볼 수 있어요.</p> : (
          <div className="dash-error" role="alert">
            <p>비교 정보를 불러오지 못했어요. 잠시 뒤 다시 시도해 주세요.</p>
            <button type="button" className="button button--weak button--sm" onClick={() => { setState({ position: null, error: null }); setReloadKey((key) => key + 1) }}>다시 시도</button>
          </div>
        )
      ) : !position ? <p className="hint" role="status">비교 정보를 불러오는 중이에요</p> : <PeerBody position={position} overallAvg={overallAvg} />}
    </article>
  )
}

function PeerBody({ position, overallAvg }) {
  const { name, cell, hidden, avg, gap, myScore, minGroupSize, rows } = peerSummary(position, overallAvg)

  return (
    <>
      <div className="peer-mini__head">
        <p className="peer-mini__headline">
          {hidden ? `${name} 표본이 적어 비교 값을 숨겨요`
            : gap === 0 ? `${name} 평균과 같아요`
              : <>{name} 평균보다 <b className={`num ${gap > 0 ? 'peer-mini__up' : 'peer-mini__down'}`}>{formatNumber(Math.abs(gap))}점</b> {gap > 0 ? '높아요' : '낮아요'}</>}
        </p>
        <p className="hint num">내 점수 {myScore}점 기준{hidden && ` · ${minGroupSize}명부터 표시`}</p>
      </div>
      {/* 비교 분석 화면의 또래 비교 카드와 같은 모양을 줄인 것(12/02): 옅은 파랑 박스 | 머리 줄 + 평균 3줄과 차이 알약(내 집단 평균 기준) */}
      <div className="peer-mini__body">
        <div className="peer-mini__me">
          <p className="hint">내 집단 · {name}</p>
          <p className="peer-mini__score num">{score(avg)}</p>
          <div className="peer-mini__mine num">
            <span>내 점수 <b>{myScore}점</b></span>
            {!hidden && <span><b className="peer-mini__top">상위 {formatNumber(cell.topPct)}%</b> · {diffText(cell.diffFromAvg)}</span>}
          </div>
        </div>
        <div className="peer-mini__cmp">
          <p className="peer-mini__cmp-head"><span>비교 대상 평균</span><span>차이 (내 집단 평균 기준)</span></p>
          <ul className="peer-mini__list">
            {rows.map(({ label, base, diff }) => (
              <li key={label}>
                <span className="peer-mini__name"><b>{label}</b><small className="num">{score(base)}</small></span>
                <b className={`peer-mini__diff num${diff > 0 ? ' is-up' : diff < 0 ? ' is-down' : ''}`} title={`내 집단 평균 − ${label}`}>
                  {diff === null ? '—' : diff === 0 ? '같음' : `${diff > 0 ? '+' : '−'}${Math.abs(diff).toFixed(1)}점`}
                </b>
              </li>
            ))}
          </ul>
        </div>
      </div>
      <p className="hint peer-mini__foot">합성 데이터로 만든 참고 값이에요. 자세한 비교는 비교 분석에서 볼 수 있어요.</p>
      <LoanPicks score={myScore} workerTypeCode={position.workerTypeCode} />
    </>
  )
}

// 내 점수 맞춤 대출상품 — 점수 조건과 내 직군이 맞는 상품을 업권이 섞이게 최대 3개(대출 상품 화면의 행과 같은 모양, 한 줄 컴팩트).
// 맞는 상품이 없으면 가장 가까운 상품까지 남은 점수와 [내 점수 올려보기]를 보여 준다. 점수 조건 충족은 대출 승인이 아니다.
function LoanPicks({ score: myScore, workerTypeCode }) {
  const [state, setState] = useState({ products: null, error: false })
  useEffect(() => {
    let alive = true
    getLoanProducts()
      .then((products) => alive && setState({ products, error: false }))
      .catch(() => alive && setState({ products: null, error: true }))
    return () => { alive = false }
  }, [])

  const { products, error } = state
  // 카드가 빽빽하지 않게 2개만(업권이 다른 것부터) — 더 보려면 [전체 보기]
  const picks = products ? pickDiverseRecommendations(products, myScore, workerTypeCode, 2) : []
  // 지금 점수로는 못 받지만 직군이 맞는 상품 중 조건 점수가 가장 낮은 것 — 몇 점 더 올리면 되는지 안내용
  const next = products && picks.length === 0
    ? products.filter((product) => product.workerTypeCodes?.includes(workerTypeCode) && product.minScore > myScore).sort((a, b) => a.minScore - b.minScore)[0]
    : null

  return (
    <section className="peer-mini__loans" aria-label="내 점수 맞춤 대출상품">
      <div className="peer-mini__loans-head"><h3>내 점수 맞춤 대출상품</h3><Link to={PATHS.LOANS} className="dash-more">전체 보기 →</Link></div>
      {error ? <p className="hint">대출 상품을 불러오지 못했어요. 대출 상품 화면에서 확인해 주세요.</p>
        : !products ? <p className="hint" role="status">대출 상품을 불러오는 중이에요</p>
          : picks.length > 0 ? (
            <div className="peer-mini__loan-list">
              {picks.map((product, index) => <LoanProductRow key={product.productCode} product={product} rank={index + 1} score={myScore} compact />)}
            </div>
          ) : (
            <div className="peer-mini__loan-empty">
              <p>{next ? <>지금 점수로 맞는 상품은 아직 없어요. <b className="num">{next.name}</b> 조건까지 <b className="num">{next.minScore - myScore}점</b> 남았어요.</> : '지금 점수와 직군에 맞는 상품이 아직 없어요.'}</p>
              <div className="peer-mini__loan-actions">
                <Link to={PATHS.SIMULATOR} className="button button--primary button--sm">내 점수 올려보기</Link>
                <Link to={PATHS.LOANS} className="button button--weak button--sm">전체 상품 보기</Link>
              </div>
            </div>
          )}
    </section>
  )
}
