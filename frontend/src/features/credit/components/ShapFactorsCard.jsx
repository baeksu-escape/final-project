import { Fragment, useState } from 'react'
import Button from '../../../common/components/Button.jsx'
import Card from '../../../common/components/Card.jsx'
import { formatWithComma } from '../../../common/utils/number.js'
import GlossaryTip from '../../ai/components/GlossaryTip.jsx'
import '../credit.css'

// N-12 SHAP 값 표시 — 단위에 맞춰 보여 준다. 0/1은 없음·있음, 비율은 ×100 %, 원은 콤마, 그 밖은 값 뒤에 단위를 붙인다.
function formatShapValue(value, unitName) {
  if (unitName === '코드') return ''
  const number = Number(value)
  if (unitName === '0/1' && (number === 0 || number === 1)) return number === 1 ? '있음' : '없음'
  if (unitName === '비율' && value !== '' && Number.isFinite(number)) return `${(number * 100).toFixed(1)}%`
  if (unitName === '원') return `${formatWithComma(value) || value}원`
  return `${value}${unitName ?? ''}`
}

const GROUP_VALUE_NOTE = '직군·나이는 좋고 나쁨이 아닌 구분 값이에요. 모델이 다른 항목과 함께 계산한 결과라 이 값 때문에 감점됐다는 뜻은 아니에요.'
const COVERAGE_VALUE_NOTE = '가입 상태·유형은 좋고 나쁨이 아닌 분류 값이에요. 모델이 다른 항목과 함께 계산한 결과라 이 값 때문에 감점됐다는 뜻은 아니에요.'
const SHAP_NOTES = {
  segment: GROUP_VALUE_NOTE,
  age: GROUP_VALUE_NOTE,
  np_coverage_status: COVERAGE_VALUE_NOTE,
  np_payer_type: COVERAGE_VALUE_NOTE,
  hi_coverage_status: COVERAGE_VALUE_NOTE,
  hi_payer_type: COVERAGE_VALUE_NOTE,
}

// N-14-4 값으로 확인되는 경우와 구분 값에만 감점 안내를 붙인다.
function getShapNote(factor) {
  if (!(factor.shapScore < 0)) return null
  if (factor.featureCode === 'debt_balance_krw' && Number(factor.featureValue) === 0 && factor.featureValue != null) {
    return '대출 이력이 적어 모델이 판단할 근거가 부족한 경우예요. 대출이 없다는 것 자체로 감점된다는 뜻은 아니에요.'
  }
  if (factor.featureCode === 'dp_active_months' || factor.featureCode === 'dp_payment_amount_12m_krw') {
    return "간편결제를 꾸준히 쓴 기간이나 금액이 적으면 감점으로 나타날 수 있어요. 합성 데이터에 '꾸준히 쓰는지'를 반영해 만든 방향이에요."
  }
  return SHAP_NOTES[factor.featureCode] ?? null
}

// 처음에 쪽(올린·내린)마다 보여 줄 항목 수 — 바꾸면 목록·숫자 줄·문장이 함께 따라간다
const TOP_COUNT = 5
const signed = (value) => `${value > 0 ? '+' : value < 0 ? '−' : ''}${Math.abs(value)}`
const toneOf = (value) => (value > 0 ? 'shap-positive' : value < 0 ? 'shap-negative' : 'shap-neutral')
// 받침이 있으면 '이에요', 없으면 '예요' — 예) 소득 합계예요, 부담률이에요. 한글이 아니면 '이에요'
function withIeyo(word) {
  const code = word.charCodeAt(word.length - 1) - 0xac00
  return `${word}${code >= 0 && code <= 11171 && code % 28 === 0 ? '예요' : '이에요'}`
}

// N-14-2·N-14-3·N-14-4 항목별 점수 기여도를 정렬해 표시한다.
// 12/01 화면 개편: 제목 문장(가장 크게 내린 항목) → 한 줄 풀이 → 숫자 줄(기준점·올린 합·내린 합·그 외 합 → 내 점수) → 올린 항목 | 내린 항목 두 열.
// 처음엔 쪽마다 큰 순서 TOP_COUNT개, [항목 전체 자세히 보기]를 누르면 쪽마다 전부.
// 숫자 줄·풀이 문장의 '올린/내린 항목 n개 합'은 지금 목록에 보이는 항목의 합이고, '그 외 항목 합계'는 보이지 않는 항목의 몫이다.
// 그래서 개수를 바꾸거나 전체를 펼쳐도 기준점 + 올린 합 + 내린 합 + 그 외 = 내 점수가 늘 맞는다.
// FP-318 검수: 영향이 0점인 항목은 펼쳤을 때 두 열 아래 '영향이 0점인 항목 n개' 묶음으로 따로 보여 준다(합에는 영향 없음).
//   올린·내린 항목이 하나도 없으면(모두 0점) 제목을 안내 문장으로 바꾸고 0점 묶음을 처음부터 보여 준다.
export default function ShapFactorsCard({ shap, alternativeScore }) {
  const [showAll, setShowAll] = useState(false)
  const byScore = (a, b) => Math.abs(b.shapScore) - Math.abs(a.shapScore) || a.rank - b.rank
  const all = shap?.factors ?? []
  const positives = all.filter((factor) => factor.shapScore > 0).sort(byScore)
  const negatives = all.filter((factor) => factor.shapScore < 0).sort(byScore)
  const zeros = all.filter((factor) => factor.shapScore === 0).sort((a, b) => a.rank - b.rank)
  const allZero = positives.length === 0 && negatives.length === 0
  const shownPositive = showAll ? positives : positives.slice(0, TOP_COUNT)
  const shownNegative = showAll ? negatives : negatives.slice(0, TOP_COUNT)
  const showZeros = zeros.length > 0 && (showAll || allZero)

  const sum = (list) => list.reduce((total, factor) => total + factor.shapScore, 0)
  const positiveSum = sum(shownPositive)
  const negativeSum = sum(shownNegative)
  const scoreDifference = shap?.baseScore == null || alternativeScore == null ? null : alternativeScore - shap.baseScore
  // 그 외 합계 — 점수 차이에서 보이는 합을 뺀다(서버 반올림 차이도 여기로 모여 네 칸 합이 내 점수와 맞는다). 점수가 없으면 보이지 않는 항목을 더한다
  const restSum = scoreDifference == null ? sum(all) - positiveSum - negativeSum : scoreDifference - positiveSum - negativeSum
  // 막대 폭 기준 — 전체 항목 중 가장 큰 영향(최소 30점)이라 목록을 펼쳐도 같은 항목의 막대 길이가 바뀌지 않는다
  const maxScore = Math.max(30, ...all.map((factor) => Math.abs(factor.shapScore)))
  // 0점 항목이 있으면(모두 0점일 때는 이미 보이므로 빼고) 쪽마다 TOP_COUNT 이하여도 펼칠 것이 있다
  const hasMore = positives.length > TOP_COUNT || negatives.length > TOP_COUNT || (zeros.length > 0 && !allZero)
  const lead = negatives[0] ?? positives[0]

  return (
    <Card className="shap-card">
      {all.length === 0 ? <p>표시할 항목이 없습니다.</p> : (
        <>
          <div className="shap-head">
            <p className="shap-eyebrow">영역별 영향도 (SHAP)<GlossaryTip term="SHAP 영향도" /></p>
            <h2 className="shap-headline">
              {lead ? <>점수를 가장 크게 {negatives[0] ? '내린' : '올린'} 항목은<br />{withIeyo(lead.featureName)}</> : '모든 항목의 영향이 0점이에요'}
            </h2>
            {scoreDifference != null && (
              <p className="hint num">
                기준점 {shap.baseScore}점에서 {scoreDifference === 0 ? '그대로' : `${Math.abs(scoreDifference)}점 ${scoreDifference > 0 ? '올라' : '내려와'}`} {alternativeScore}점이 됐어요.
                {shownPositive.length > 0 && ` 크게 올린 항목 ${shownPositive.length}개는 합쳐 ${signed(positiveSum)}점`}
                {shownPositive.length > 0 && shownNegative.length > 0 && ','}
                {shownNegative.length > 0 && ` 크게 내린 항목 ${shownNegative.length}개는 합쳐 ${signed(negativeSum)}점`}
                {(shownPositive.length > 0 || shownNegative.length > 0) && '이에요.'}
              </p>
            )}
          </div>

          {/* 숫자 줄 — 기준점에서 세 묶음을 더하면 내 점수 */}
          <div className="shap-totals num">
            <dl className="shap-totals__grid">
              <div><dt>기준점 (학습 데이터 평균)</dt><dd>{shap.baseScore ?? '—'}<small>점</small></dd></div>
              <div><dt>크게 올린 항목 {shownPositive.length}개</dt><dd className="shap-positive">{signed(positiveSum)}<small>점</small></dd></div>
              <div><dt>크게 내린 항목 {shownNegative.length}개</dt><dd className="shap-negative">{signed(negativeSum)}<small>점</small></dd></div>
              <div><dt>그 외 항목 합계</dt><dd className={toneOf(restSum)}>{signed(restSum)}<small>점</small></dd></div>
            </dl>
            <div className="shap-totals__mine"><span>내 점수</span><b>{alternativeScore ?? '—'}<small>점</small></b></div>
          </div>

          <div className="shap-columns">
            <ShapList title="점수를 올린 항목" total={positiveSum} factors={shownPositive} maxScore={maxScore} />
            <ShapList title="점수를 내린 항목" total={negativeSum} factors={shownNegative} maxScore={maxScore} />
          </div>
          {showZeros && (
            <ShapList title={`영향이 0점인 항목 ${zeros.length}개`} total={0} factors={zeros} maxScore={maxScore} showTotal={false} showBar={false} />
          )}

          <div className="shap-foot">
            <p className="hint">
              모델이 점수를 계산할 때 각 항목이 쓰인 정도예요. 그 항목 때문에 점수가 바뀌었다는 뜻(원인·결과)은 아니에요. <b className="shap-tag">대안</b> 대안 데이터 항목
            </p>
            {hasMore && (
              <Button size="sm" onClick={() => setShowAll((current) => !current)}>
                {showAll ? '간단히 보기' : '항목 전체 자세히 보기'}
              </Button>
            )}
          </div>
        </>
      )}
    </Card>
  )
}

// 한쪽 열 — 제목 + 합계 칩, 항목마다 이름(값)·점수 한 줄과 아래 막대(폭 = 영향 크기 / 가장 큰 영향)
// FP-318 검수: 0점 묶음은 합계 칩(showTotal)과 막대(showBar)를 빼고 같은 줄 모양을 쓴다.
function ShapList({ title, total, factors, maxScore, showTotal = true, showBar = true }) {
  const tone = toneOf(total)
  return (
    <section className="shap-list" aria-label={title}>
      <div className="shap-list__head">
        <h3>{title}</h3>
        {showTotal && <span className={`shap-chip ${tone} num`}>합계 {signed(total)}</span>}
      </div>
      {factors.length === 0 ? <p className="hint">해당하는 항목이 없어요.</p> : factors.map((factor) => {
        const note = getShapNote(factor)
        const value = factor.featureValue != null && factor.unitName !== '코드' ? formatShapValue(factor.featureValue, factor.unitName) : ''
        return (
          <Fragment key={factor.featureCode}>
            <div className="shap-item">
              {/* 뱃지(고정 폭) | 이름(길면 말줄임, 전체는 title) | 값(줄바꿈 없음) — 뱃지·값이 붙어도 점수·막대 정렬선이 흔들리지 않는다 */}
              <span className="shap-item__name" title={value ? `${factor.featureName} ${value}` : factor.featureName}>
                {factor.alternativeYn === 'Y' && <b className="shap-tag">대안</b>}
                <span className="shap-item__label">{factor.featureName}</span>
                {value && <small className="num">{value}</small>}
              </span>
              <b className={`shap-score num ${toneOf(factor.shapScore)}`}>{signed(factor.shapScore)}</b>
              {showBar && (
                <span className="shap-item__bar" aria-hidden="true">
                  <span className={`shap-fill ${toneOf(factor.shapScore)}`} style={{ '--w': `${(Math.abs(factor.shapScore) / maxScore) * 100}%` }} />
                </span>
              )}
            </div>
            {note && <p className="hint shap-note">{note}</p>}
          </Fragment>
        )
      })}
    </section>
  )
}
