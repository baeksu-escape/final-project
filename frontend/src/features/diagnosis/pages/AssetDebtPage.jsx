import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { useAuth } from '../../../common/auth/useAuth.js'
import { Button, Card, MoneyInput, Notice } from '../../../common/components/index.js'
import BannerArt from '../../../common/components/BannerArt.jsx'
import { JOB_TYPE_LABELS } from '../../../common/config/jobTypes.js'
import { PATHS } from '../../../common/config/navigation.js'
import { calculateAssetDebtPreview, getAssetDebtData } from '../api/financeApi.js'
import AssetDebtLoans from '../components/AssetDebtLoans.jsx'
import AssetDebtPeerComparison from '../components/AssetDebtPeerComparison.jsx'
import AssetDebtRatios from '../components/AssetDebtRatios.jsx'
import { MIN_PEER_COUNT, ageBandLabel } from '../utils/peerLabels.js'
import '../styles/assetDebt.css'

const FIELDS = [
  { key: 'totalAssetAmount', label: '총자산' },
  { key: 'annualIncomeAmount', label: '연소득' },
  { key: 'totalDebtAmount', label: '총부채' },
]
const PREVIEW_DELAY_MS = 300

// N-15-3 재무 요약 — 내 금액이 평균보다 몇 % 많고 적은지((내 금액 − 평균) ÷ 평균 × 100). 금액이 없거나 평균이 0 이하면 null(배지 안 보임).
function calcDiffPct(mine, average) {
  if (!Number.isSafeInteger(mine) || mine < 0) return null
  if (typeof average !== 'number' || !Number.isFinite(average) || average <= 0) return null
  return ((mine - average) / average) * 100
}

// 평균 대비 % 배지 글자 — 부호를 붙이고 소수 1자리. 0.05% 미만 차이는 0.0%.
function formatPctSmall(diffPct) {
  if (diffPct == null) return '—'
  if (Math.abs(diffPct) < 0.05) return '0.0%'
  return `${diffPct > 0 ? '+' : '−'}${Math.abs(diffPct).toFixed(1)}%`
}

// 재무 상태 안내 배너 — 계산 결과의 종합 단계(overallRisk)를 말로 옮긴다. 판단은 하지 않는다.
const BANNER_COPY = {
  safe: { title: '현재 재무 상태는 안정적인 편이에요', desc: '세 지표가 모두 안전 범위예요.' },
  caution: { title: '주의가 필요한 지표가 있어요', desc: '주의 지표를 확인하고 시나리오로 비교해 보세요.' },
  danger: { title: '부채 부담을 먼저 점검해 보세요', desc: '위험 지표가 있어요. 시나리오로 상환액·부채를 바꿔 비교해 보세요.' },
  unavailable: { title: '아직 판단할 수 있는 지표가 부족해요', desc: '총자산·연소득·총부채를 입력하면 건전성 단계를 바로 보여 드려요.' },
  // 계산 결과(result)가 없을 때 — "입력해 주세요"와 구분한다
  invalid: { title: '금액 형식을 확인해 주세요', desc: '잘못된 금액으로는 건전성을 계산하지 않아요. 내 재무 상태의 입력 칸을 확인해 주세요.' },
  failed: { title: '건전성을 계산하지 못했어요', desc: '잠시 뒤 다시 시도하거나 금액을 바꿔 다시 계산해 보세요.' },
  pending: { title: '건전성을 계산하는 중이에요', desc: '입력한 금액으로 상환 부담률과 부채 비율을 계산하고 있어요.' },
}

// N-16-1·N-16-2·N-16-3 회원의 저장 기준값으로 건전성을 비교한다. 입력 변경은 저장하지 않는다.
export default function AssetDebtPage() {
  const { user } = useAuth()
  const [revision, setRevision] = useState(0)
  const [load, setLoad] = useState({ key: null, data: null, error: '' })
  const [draft, setDraft] = useState({ key: null, values: null })
  const [preview, setPreview] = useState({ key: null, signature: '', result: null, error: '' })
  const key = JSON.stringify([user?.userId, user?.jobType, revision])

  // N-16-1 회원·직군·재조회마다 범위를 구분해 이전 회원의 값과 늦은 응답을 표시하지 않는다.
  useEffect(() => {
    let active = true
    getAssetDebtData(user?.userId, user?.jobType).then(
      (data) => { if (active) setLoad({ key, data, error: '' }) },
      (error) => { if (active) setLoad({ key, data: null, error: error.message }) },
    )
    return () => { active = false }
  }, [key, user?.userId, user?.jobType])

  const baseline = load.key === key && !load.error ? load.data : null
  const values = !baseline ? null : draft.key === key ? draft.values : Object.fromEntries(FIELDS.map(({ key: field }) => [field, baseline[field]]))
  const blankLabels = values ? FIELDS.filter(({ key: field }) => values[field] == null).map(({ label }) => label) : []
  const invalid = Boolean(values) && FIELDS.some(({ key: field }) => values[field] != null && (!Number.isSafeInteger(values[field]) || values[field] < 0))
  const valuesSignature = JSON.stringify(values)

  // N-16-3 입력이 바뀌면 약 300ms 뒤 건전성 계산 API를 부르고, 그사이 값이 또 바뀌면 늦게 온 이전 응답은 버린다.
  useEffect(() => {
    if (!baseline || invalid) return undefined
    let active = true
    const timer = setTimeout(() => {
      calculateAssetDebtPreview(baseline, JSON.parse(valuesSignature)).then(
        (result) => { if (active) setPreview({ key, signature: valuesSignature, result, error: '' }) },
        (error) => { if (active) setPreview({ key, signature: valuesSignature, result: null, error: error.message }) },
      )
    }, PREVIEW_DELAY_MS)
    return () => { active = false; clearTimeout(timer) }
  }, [baseline, invalid, key, valuesSignature])

  if (load.key !== key) return <p role="status">자산·부채 자료를 불러오는 중입니다.</p>
  if (load.error) return <Notice type="warn">{load.error} <Button onClick={() => setRevision((value) => value + 1)}>다시 시도</Button></Notice>
  const errors = Object.fromEntries(FIELDS.map(({ key: field }) => [field,
    values[field] == null ? ''
      : !Number.isSafeInteger(values[field]) || values[field] < 0 ? '0원 이상의 안전한 원 단위 정수로 입력해 주세요.' : '',
  ]))
  // 다시 계산하는 동안에는 직전 결과를 그대로 두고, 현재 입력과 맞는 응답이 오면 안내 문구를 지운다.
  const previewInScope = !invalid && preview.key === key
  const result = previewInScope ? preview.result : null
  const calculationError = previewInScope ? preview.error : ''
  const calculating = !invalid && !(previewInScope && preview.signature === valuesSignature)
  const workerLabel = JOB_TYPE_LABELS[user?.jobType] ?? '내 직군'
  const overall = result?.overallRisk ?? 'unavailable'
  // 결과가 없으면 이유를 나눈다: 형식 오류 / 계산 실패 / 첫 계산 중. 결과가 있을 때만 종합 단계 문구를 쓴다.
  const bannerKey = result ? overall : invalid ? 'invalid' : calculationError ? 'failed' : calculating ? 'pending' : overall
  const banner = BANNER_COPY[bannerKey] ?? BANNER_COPY.unavailable

  // 재무 요약 — 내 금액과 내 연령대 평균 대비 %. 연령대 이름은 서버 ageBandCode에서(30대·50대 이상 등).
  // 평균이 없으면(조회 실패·형식 오류·출생연도 없음·인원 부족) 이유를 쓰고 직군 평균으로 대신 채우지 않는다.
  const peer = baseline?.peer
  const ageLabel = ageBandLabel(peer?.ageBandCode)
  const summaryItems = FIELDS.map(({ key: field, label }) => {
    const amount = values?.[field]
    const avg = peer?.peerFailed || peer?.agePeerInvalid ? null : peer?.agePeer?.[field] ?? null
    const pct = calcDiffPct(amount, avg)
    return {
      key: field,
      label,
      amount,
      pctText: pct == null ? null : formatPctSmall(pct),
      // 아래 줄: "30대 평균" 다음 줄에 금액. 평균이 없으면 금액 자리에 이유를 쓴다
      avgLabel: ageLabel ? `${ageLabel} 평균` : '같은 연령대 평균',
      avgValue: avg == null ? null : formatAmount(avg),
      avgReason: peer?.peerFailed || peer?.agePeerInvalid ? '평균을 불러오지 못했어요'
        : !ageLabel ? '출생연도가 없어 연령대 평균이 없어요'
          : `회원이 ${MIN_PEER_COUNT}명 미만이라 평균이 없어요`,
    }
  })

  return <div className="ad-page">
    <header className="ad-heading"><h1>자산·부채 건전성</h1><p>{workerLabel} 기준으로 부채 부담을 살펴봅니다. 숫자를 바꾸면 바로 다시 계산하며 저장된 값에는 반영되지 않습니다.</p><BannerArt kind="assetDebt" /></header>
    <div className="ad-top-grid">
      {/* 왼쪽: 내 재무 상태 → 보유 대출 */}
      <div className="ad-side">
        <Card title="내 재무 상태" className="ad-inputs">
          <div className="ad-fields">{FIELDS.map(({ key: field, label }) => <MoneyInput key={field} label={label} value={values[field]} error={errors[field]}
            onChange={(value) => setDraft({ key, values: { ...values, [field]: value } })} />)}</div>
          {FIELDS.some(({ key: field }) => values[field] == null) && <p className="ad-hint" role="status">미입력: {FIELDS.filter(({ key: field }) => values[field] == null).map(({ label }) => label).join(' · ')}. 관련 값은 0원으로 대체하지 않고 계산 불가로 표시합니다.</p>}
          {/* 순자산·연 상환액은 입력 아래 옅은 면에 두 칸으로 보여 준다. 계산 중 표시는 같은 자리에서 바뀌어 화면이 흔들리지 않는다. */}
          <div className="ad-summary-values">
            <dl>
              <div><dt>순자산</dt><dd className="num">{formatAmount(result?.totalNetAssetAmount)}</dd></div>
              <div><dt>연 상환액</dt><dd className="num">{formatAmount(result?.annualPaymentAmount)}</dd></div>
            </dl>
            <p className="ad-calc-status" role="status">{calculating ? '계산하는 중' : ''}</p>
          </div>
          {invalid && <Notice type="warn">금액 형식을 확인해 주세요. 잘못된 입력으로 계산하지 않습니다.</Notice>}{calculationError && <Notice type="warn">{calculationError}</Notice>}
          <Button onClick={() => setDraft({ key: null, values: null })}>내 현재 값으로 되돌리기</Button>
          <Notice>상환액 변화는 시연 가정입니다. 실제 신용평가·대출 심사 결과가 아닙니다.</Notice>
          {Array.isArray(result?.assumptions) && result.assumptions.length > 0 && (
            <ul className="ad-hint ad-assumptions">
              {result.assumptions.map((assumption, index) => <li key={index}>{assumption}</li>)}
            </ul>
          )}
        </Card>
        <AssetDebtLoans loans={baseline.loans} />
      </div>
      {/* 오른쪽: 종합 상태 → 게이지 3장 → 평균 비교 → 재무 요약 정보 */}
      <div className="ad-main">
        <AssetDebtRatios result={result} statusKey={bannerKey} blankLabels={blankLabels} />
        <AssetDebtPeerComparison values={values} peer={baseline.peer} workerLabel={workerLabel} />
        <Card title="재무 요약 정보" className="ad-summary-section">
          <div className="ad-summary-grid">
            {/* 평균 대비 % 배지 색만 항목마다 다르다 — 총자산 파랑, 연소득 초록, 총부채 빨강(data-field로 CSS가 고른다) */}
            {summaryItems.map(({ key: itemKey, label, amount, pctText, avgLabel, avgValue, avgReason }) => (
              <div key={itemKey} className="ad-summary-card" data-field={itemKey}>
                <div className="ad-summary-card__top">
                  <span className="ad-summary-card__label">{label}</span>
                  {pctText && <span className="ad-summary-card__pct num" title={`${avgLabel} 대비`}>{pctText}</span>}
                </div>
                <strong className="ad-summary-card__value num">{formatAmount(amount)}</strong>
                <div className="ad-summary-card__avg">
                  <span className="ad-summary-card__avg-label">{avgLabel}</span>
                  {avgValue
                    ? <span className="ad-summary-card__avg-value num">{avgValue}</span>
                    : <span className="ad-summary-card__avg-reason">{avgReason}</span>}
                </div>
              </div>
            ))}
          </div>
        </Card>
      </div>
    </div>
    {/* 맨 아래 전체 폭: 상태 배너 → 화면 안내. 배너 배경·배지 색은 종합 단계(ad-risk--*)를 따른다 — 안전 초록, 주의 주황, 위험 빨강, 계산 불가 회색 */}
    <section className={`ad-green-banner ad-risk--${overall}`} aria-label="재무 상태 안내">
      {/* 원형 배지 — 안전만 체크, 주의·위험은 느낌표, 계산 불가는 i. "안정적"이 아닐 때 체크를 보이면 잘못 읽히므로 단계를 따른다 */}
      <span className="ad-mark ad-mark--lg" aria-hidden="true">
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="3.4" strokeLinecap="round" strokeLinejoin="round">
          {overall === 'safe' ? <path d="M6 12.5l4 4 8-9" /> : overall === 'unavailable' ? <path d="M12 7.5h.01M12 11v6" /> : <path d="M12 7v6M12 17h.01" />}
        </svg>
      </span>
      <div className="ad-green-banner__content">
        <span className="ad-green-banner__badge">재무 상태 가이드</span>
        <h2 className="ad-green-banner__title">{banner.title}</h2>
        <p className="ad-green-banner__desc">{banner.desc}</p>
      </div>
      <Link className="ad-green-banner__action" to={PATHS.SCENARIO}>
        시나리오 보기 &gt;
      </Link>
    </section>
    {/* 화면 안내(고정 문구) — 이 화면에서 할 수 있는 것을 정리한다. 사용자 데이터와 상관없다. */}
    <section className="ad-blue-banner" aria-labelledby="ad-blue-banner-title">
      <h2 id="ad-blue-banner-title" className="ad-blue-banner__title">
        <span className="ad-mark" aria-hidden="true">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="3.4" strokeLinecap="round" strokeLinejoin="round"><path d="M6 12.5l4 4 8-9" /></svg>
        </span>
        자산·부채 건전성에서 이런 점이 개선됐어요!
      </h2>
      <ul className="ad-blue-banner__list">
        <li>총자산·연소득·총부채를 바꾸면 DSR과 자산 대비 부채 비율이 바로 다시 계산돼요.</li>
        <li>같은 직군·연령대 회원 평균과 비교해 내 위치를 한눈에 확인할 수 있어요.</li>
        <li>재무 상태를 요약해 지금 어떤 지표를 먼저 살펴봐야 하는지 알려 드려요.</li>
      </ul>
    </section>
  </div>
}

// N-16-1 순자산의 음수는 그대로 표시하고 미산출을 0원으로 바꾸지 않는다.
function formatAmount(value) {
  return typeof value === 'number' && Number.isFinite(value) ? `${value.toLocaleString('ko-KR')}원` : '—'
}
