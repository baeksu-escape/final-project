import '../styles/loans.css'

// 대출 상품 줄 왼쪽의 업권 아이콘(12/02) — 한 글자 약자 대신 라인 아이콘. 같은 업권은 같은 아이콘·연한 배경 톤이라 목록을 훑을 때 구분된다.
// 은행·저축은행·신협·카드·캐피탈 5가지(그 밖은 은행 아이콘). 장식이라 스크린리더에서는 숨기고, 이름은 옆의 기관명이 말해 준다.
const PATHS_BY_SECTOR = {
  // 은행 — 기둥이 선 건물
  bank: <path d="M3 10l9-6 9 6M5 10v8M9.5 10v8M14.5 10v8M19 10v8M3 20.5h18" />,
  // 저축은행 — 쌓인 동전
  savings: <><ellipse cx="12" cy="6" rx="7" ry="2.8" /><path d="M5 6v6c0 1.6 3.1 2.8 7 2.8s7-1.2 7-2.8V6M5 12v6c0 1.6 3.1 2.8 7 2.8s7-1.2 7-2.8v-6" /></>,
  // 신협 — 지붕 있는 집(조합)
  coop: <path d="M4 11l8-7 8 7v9H4zM10 20v-5h4v5" />,
  // 카드 — 신용카드
  card: <><rect x="3" y="6" width="18" height="13" rx="3" /><path d="M3 10.5h18M7 15.5h4" /></>,
  // 캐피탈 — 지폐(대출·할부 금융)
  capital: <><rect x="3" y="7" width="18" height="10" rx="2.5" /><circle cx="12" cy="12" r="2.4" /><path d="M6.5 12h.01M17.5 12h.01" /></>,
}

export default function ProviderIcon({ sector, size = 44 }) {
  const key = PATHS_BY_SECTOR[sector] ? sector : 'bank'
  return (
    <span className={`provider-icon provider-icon--${key}`} style={{ '--size': `${size}px` }} aria-hidden="true">
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">{PATHS_BY_SECTOR[key]}</svg>
    </span>
  )
}
