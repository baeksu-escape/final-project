import { Card, CompareBar } from '../../../common/components/index.js'
import { MIN_PEER_COUNT, ageBandLabel } from '../utils/peerLabels.js'

// 항목 제목 옆 라인 아이콘(24 격자) — 총자산 지갑 · 연소득 오름 추세 · 총부채 카드. 장식이라 스크린리더에서 숨긴다
const FIELDS = [
  { key: 'totalAssetAmount', label: '총자산', icon: <><rect x="3" y="6" width="18" height="13" rx="3" /><path d="M3 9h13a2 2 0 0 1 2 2v1M16 13.5h2" /></> },
  { key: 'annualIncomeAmount', label: '연소득', icon: <path d="M3 17l6-6 4 4 8-8M15 7h6v6" /> },
  { key: 'totalDebtAmount', label: '총부채', icon: <><rect x="3" y="5" width="18" height="14" rx="3" /><path d="M3 10h18M7 15h4" /></> },
]

function FieldTitle({ field }) {
  return (
    <span className="ad-peer__label">
      <span className={`ad-peer__icon ad-peer__icon--${field.key}`} aria-hidden="true">
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">{field.icon}</svg>
      </span>
      {field.label}
    </span>
  )
}

// 인원은 따로 보여 주지 않는다 — 서버 memberCount는 그룹 전체 인원이고 평균은 금액마다 입력한 회원(assetMemberCount 등)으로 내서,
// 둘을 같이 쓰면 "12명"과 "5명 미만"이 함께 보이는 모순이 생긴다. 금액별 부족은 줄마다 안내한다.

// N-15-2·N-15-3 내 금액과 같은 직군·연령대 평균을 막대로 비교한다. 금액이 없거나 사용할 수 없는 이유를 행마다 안내한다.
// 색은 assetDebt.css가 줄마다 --row-accent로 정한다(나 파랑 · 직군 평균 슬레이트 블루 · 연령대 평균 회색).
export default function AssetDebtPeerComparison({ values, peer, workerLabel }) {
  const ageLabel = ageBandLabel(peer?.ageBandCode)
  const ageName = ageLabel ?? '같은 연령대'
  const hasAverage = FIELDS.some(({ key }) => peer?.[key] != null || peer?.agePeer?.[key] != null)
  const averageSummary = hasAverage
    ? `그 금액을 입력한 회원의 평균입니다. 입력한 회원이 ${MIN_PEER_COUNT}명 이상일 때만 보여 드려요.`
    : !peer?.agePeerInvalid && '평균을 계산할 회원이 부족합니다.'
  return <Card title="같은 직군·연령대 평균과 비교" className="ad-peer">
    <div className="ad-peer__head-bar">
      <p className="ad-hint">{peer?.peerFailed ? '직군·연령대 평균을 불러오지 못했어요.' : averageSummary}</p>
      <span className="ad-peer__scope">{workerLabel} · {ageName}</span>
    </div>
    <div className="ad-peer__items">{FIELDS.map((field) => {
      const { key, label } = field
      const myValue = values?.[key]
      const valid = Number.isSafeInteger(myValue) && myValue >= 0
      // N-15-3 표본 부족·형식 오류 안내를 평균 종류별로 구체적으로 쓴다. 조회 실패는 기존 문구 그대로다.
      // 인원 부족은 금액별 입력 인원 기준이라 "이 금액을 입력한 회원"으로 쓴다(항목 이름을 넣지 않아 을/를 조사 처리가 필요 없다)
      const lack = (group) => peer?.peerFailed ? '불러오기 실패' : `같은 ${group}에서 이 금액을 입력한 회원이 ${MIN_PEER_COUNT}명 미만이라 평균을 보여 드릴 수 없어요`
      const averages = [
        { label: `${workerLabel} 평균`, value: peer?.[key] ?? null, unavailableText: lack('직군') },
        // 조회 실패면 ageBandCode도 없으므로 "출생연도 없음"보다 실패를 먼저 본다(실패는 lack이 "불러오기 실패"로)
        { label: `${ageName} 평균`, value: peer?.agePeer?.[key] ?? null,
          unavailableText: peer?.agePeerInvalid ? `같은 연령대 평균(${label})을 불러오지 못했어요`
            : !peer?.peerFailed && !peer?.ageBandCode ? '출생연도가 없어 연령대를 정할 수 없어요' : lack('연령대') },
      ]
      return <CompareBar
        key={key}
        label={<FieldTitle field={field} />}
        myValue={valid ? myValue : null}
        myUnavailableText={myValue == null ? '내 값이 미입력입니다.' : '값을 확인해 주세요.'}
        averages={averages}
        unit="원"
        formatValue={(value) => value.toLocaleString('ko-KR')}
      />
    })}</div>
  </Card>
}
