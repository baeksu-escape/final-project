import { Card, Chip } from '../../../common/components/index.js'

// N-16-4 보유 대출은 저장된 시연 목록 그대로 보여 준다. 위 금액을 바꿔도 개별 대출 행을 수정하지 않는다.
// 왼쪽 좁은 열에 들어가므로 표 대신 대출마다 한 덩어리(종류·잔액 → 금리·방식·남은 기간·월 상환)로 보여 준다.
export default function AssetDebtLoans({ loans }) {
  const rows = Array.isArray(loans) ? loans : []
  const hasVariable = rows.some((loan) => loan.rateTypeCode === 'VARIABLE')
  return <Card title="보유 대출" className="ad-loans">
    {rows.length ? <ul className="ad-loan-list" aria-label="저장된 시연 대출 목록">
      {rows.map((loan, index) => <li key={loan.loanId ?? index} className="ad-loan">
        <div className="ad-loan__head">
          <span className="ad-loan__type">{loan.loanTypeName ?? '미입력'}</span>
          <strong className="ad-loan__balance num">{formatAmount(loan.balanceAmount)}</strong>
        </div>
        <dl className="ad-loan__meta">
          <div><dt>금리</dt><dd className="num">{Number.isFinite(loan.annualRatePct) ? `${loan.annualRatePct.toFixed(1)}%` : '—'}</dd></div>
          <div><dt>방식</dt><dd>{loan.rateTypeCode === 'VARIABLE' ? <Chip>변동</Chip> : loan.rateTypeCode === 'FIXED' ? '고정' : '미확인'}</dd></div>
          <div><dt>남은 기간</dt><dd className="num">{loan.remainingMonths == null ? '—' : `${loan.remainingMonths}개월`}</dd></div>
          <div><dt>월 상환</dt><dd className="num">{formatAmount(loan.monthlyPaymentAmount)}</dd></div>
        </dl>
      </li>)}
    </ul> : <p className="ad-hint">등록한 대출이 없습니다.</p>}
    {/* 시나리오 테스트로 가는 길은 아래 상태 배너의 [시나리오 보기] 하나로 둔다 */}
    {hasVariable && <p className="ad-hint">변동금리 대출은 금리 변화에 따라 상환 부담이 달라질 수 있습니다.</p>}
  </Card>
}

// N-16-4 미확인 금액을 0원과 구분한다.
function formatAmount(value) {
  return Number.isSafeInteger(value) && value >= 0 ? `${value.toLocaleString('ko-KR')}원` : '—'
}
