// N-18-2·N-18-3 문장형 조건 줄 정의 — 줄마다 입력 하나(카드 한도·사용액은 둘)를 맡는다. 입력 범위·검사는 simulationAdapter 그대로다.
//   after[0]: 다음 조건 줄이 이어질 때, after[1]: 마지막 조건 줄일 때(다음 줄이 "점수는 …점이 돼요.").
//   chip: [조건 더하기]에 보이는 이름, presets: 빠른 선택 값(횟수·개월)
export const SENTENCE_LINES = [
  { id: 'easyPayMonthlyCount', keys: ['easyPayMonthlyCount'], chip: '간편결제 이용', before: '간편결제를 한 달에', after: ['쓰고,', '쓴다면,'], presets: [5, 10, 20, 30] },
  { id: 'delinquencyCount', keys: ['delinquencyCount'], chip: '연체', before: '최근 1년 연체가', after: ['이고,', '라면,'], presets: [0, 1, 2, 3] },
  { id: 'telecomOnTimeMonths', keys: ['telecomOnTimeMonths'], chip: '통신비 정시 납부', before: '통신비를 최근 1년 중', after: ['제때 냈고,', '제때 냈다면,'], presets: [0, 6, 12] },
  { id: 'utilityUnpaidMonths', keys: ['utilityUnpaidMonths'], chip: '공과금 미납', before: '공과금을 최근 1년 중', after: ['밀렸고,', '밀렸다면,'], presets: [0, 1, 3, 6] },
  { id: 'cashAdvanceMonths', keys: ['cashAdvanceMonths'], chip: '현금서비스 이용', before: '현금서비스를 최근 1년 중', after: ['썼고,', '썼다면,'], presets: [0, 1, 3, 6] },
  { id: 'newLoanCount', keys: ['newLoanCount'], chip: '신규 대출', before: '최근 3개월 신규 대출이', after: ['이고,', '라면,'], presets: [0, 1, 2] },
  { id: 'card', keys: ['cardLimitAmount', 'cardMonthlyUsage'], chip: '카드 한도·사용액', money: true, after: ['쓰고,', '쓴다면,'] },
  { id: 'loanBalance', keys: ['loanBalance'], chip: '대출 잔액', money: true, before: '대출 잔액이', after: ['이고,', '라면,'] },
  { id: 'privateLenderBalance', keys: ['privateLenderBalance'], chip: '대부업 대출', money: true, before: '대부업 대출 잔액이', after: ['이고,', '라면,'] },
]

// 처음 문장에 보이는 줄(사진 시안 기준) — 그 밖의 줄은 [조건 더하기]로 붙이거나, 값이 내 현재 값과 다르면 저절로 보인다
export const DEFAULT_LINE_IDS = ['easyPayMonthlyCount', 'delinquencyCount']

// 금액을 "1억 3,100만 원"처럼 억·만 단위로(문장 칩·예상 한도 공통). 만 원 단위로 반올림한 뒤 나눠야
// 199,999,999원이 "1억 10,000만 원"이 아니라 "2억 원"이 된다(PR #FP-317 리뷰). 1만 원 미만은 원 그대로.
export function eokManText(value) {
  if (!Number.isFinite(value)) return '—'
  if (Math.abs(value) < 10_000) return `${Math.round(value).toLocaleString('ko-KR')}원`
  const totalMan = Math.round(value / 10_000)
  // 1조 = 1억만(100,000,000만). 조·억·만 순으로 0이 아닌 단위만 이어 붙인다(12/02 조 단위 추가 — "10000억"이 아니라 "1조")
  const jo = Math.floor(totalMan / 100_000_000)
  const rest = totalMan % 100_000_000
  const eok = Math.floor(rest / 10_000)
  const man = rest % 10_000
  const parts = [jo && `${jo.toLocaleString('ko-KR')}조`, eok && `${eok.toLocaleString('ko-KR')}억`, man && `${man.toLocaleString('ko-KR')}만`].filter(Boolean)
  return `${parts.join(' ')} 원`
}

// 입력한 금액을 반올림 없이 그대로 — 조·억·만·원 중 0이 아닌 단위만("9,999억 9,999만 9,999원", "8만 8,888원").
// 문장 속 칩처럼 사용자가 친 값이 그대로 보여야 하는 곳에 쓴다(eokManText는 만 원 단위로 반올림하는 요약용).
export function exactWonText(value) {
  if (!Number.isFinite(value)) return '—'
  const n = Math.max(0, Math.trunc(value))
  const jo = Math.floor(n / 1_000_000_000_000)
  const eok = Math.floor((n % 1_000_000_000_000) / 100_000_000)
  const man = Math.floor((n % 100_000_000) / 10_000)
  const won = n % 10_000
  const parts = [jo && `${jo.toLocaleString('ko-KR')}조`, eok && `${eok.toLocaleString('ko-KR')}억`, man && `${man.toLocaleString('ko-KR')}만`, won && `${won.toLocaleString('ko-KR')}`].filter(Boolean)
  if (!parts.length) return '0원'
  // 끝 단위가 원 숫자면 "원"만 붙이고, 아니면 " 원"(예: "1억 원")
  return won ? `${parts.join(' ')}원` : `${parts.join(' ')} 원`
}

// 입력 키 → 그 키를 맡은 줄 번호
export const lineIdOf = (key) => SENTENCE_LINES.find((line) => line.keys.includes(key))?.id
