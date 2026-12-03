// 기능 화면 맨 위 배너(page-head) 오른쪽 일러스트 — 기능마다 메인 오브젝트 1개만(12/02).
// 색은 토큰 변수만 써서 화이트·블랙 테마를 같이 따른다. 장식이라 스크린리더에는 숨긴다.
const STROKE = { fill: 'none', strokeLinecap: 'round', strokeLinejoin: 'round' }

const ART = {
  // 신용 리포트 — 오르는 지표가 담긴 리포트 문서와 확인 표시
  report: (
    <>
      <rect x="48" y="12" width="100" height="128" rx="14" fill="var(--panel)" stroke="var(--line)" strokeWidth="2" />
      <rect x="64" y="30" width="38" height="8" rx="4" fill="var(--pri)" opacity=".28" />
      <rect x="64" y="46" width="68" height="6" rx="3" fill="var(--line)" />
      <polyline points="64,116 84,98 102,106 122,80 134,68" {...STROKE} stroke="var(--pri)" strokeWidth="6" />
      <circle cx="134" cy="68" r="7" fill="var(--pri)" />
      <circle cx="150" cy="30" r="17" fill="var(--mint)" />
      <path d="M142 30l6 6 11-12" {...STROKE} stroke="#fff" strokeWidth="5" />
    </>
  ),
  // 신용케어 시뮬레이터 — 점수를 조절하는 슬라이더 두 줄과 오르는 화살표
  simulator: (
    <>
      <rect x="28" y="52" width="144" height="12" rx="6" fill="var(--line)" />
      <rect x="28" y="52" width="92" height="12" rx="6" fill="var(--pri)" />
      <circle cx="120" cy="58" r="15" fill="var(--panel)" stroke="var(--pri)" strokeWidth="6" />
      <rect x="28" y="100" width="144" height="12" rx="6" fill="var(--line)" />
      <rect x="28" y="100" width="54" height="12" rx="6" fill="var(--mint)" />
      <circle cx="82" cy="106" r="15" fill="var(--panel)" stroke="var(--mint)" strokeWidth="6" />
      <circle cx="158" cy="22" r="16" fill="var(--pri)" opacity=".16" />
      <path d="M158 29V16m-7 7l7-8 7 8" {...STROKE} stroke="var(--pri)" strokeWidth="4.5" />
    </>
  ),
  // 자산·부채 건전성 — 균형을 맞춘 저울(자산과 부채)
  assetDebt: (
    <>
      <rect x="70" y="120" width="60" height="12" rx="6" fill="var(--line)" />
      <rect x="96" y="46" width="8" height="76" rx="4" fill="var(--pri)" opacity=".3" />
      <path d="M36 58L164 34" {...STROKE} stroke="var(--pri)" strokeWidth="6" />
      <circle cx="100" cy="46" r="9" fill="var(--pri)" />
      <path d="M50 57L28 98M50 57L72 98" {...STROKE} stroke="var(--pri)" strokeWidth="3" opacity=".5" />
      <path d="M28 98H72A22 22 0 0 1 28 98Z" fill="var(--pri)" />
      <path d="M150 36L128 76M150 36L172 76" {...STROKE} stroke="var(--mint)" strokeWidth="3" opacity=".6" />
      <path d="M128 76H172A22 22 0 0 1 128 76Z" fill="var(--mint)" />
    </>
  ),
  // 현금흐름·소득 변동성 — 오르내리는 흐름 곡선과 동전
  cashFlow: (
    <>
      <line x1="20" y1="124" x2="180" y2="124" stroke="var(--line)" strokeWidth="4" strokeLinecap="round" />
      <path d="M24 98C52 40 78 40 100 80S150 118 178 44V124H24Z" fill="var(--pri)" opacity=".12" />
      <path d="M24 98C52 40 78 40 100 80S150 118 178 44" {...STROKE} stroke="var(--pri)" strokeWidth="6" />
      <circle cx="62" cy="52" r="8" fill="var(--panel)" stroke="var(--pri)" strokeWidth="5" />
      <circle cx="178" cy="44" r="15" fill="var(--mint)" />
      <path d="M178 37v14m-5-9h10" {...STROKE} stroke="#fff" strokeWidth="3.5" />
    </>
  ),
  // 시나리오 테스트 — 한 지점에서 갈라지는 선택지 세 갈래
  scenario: (
    <>
      <path d="M46 75C88 75 90 30 132 30M46 75H132M46 75C88 75 90 120 132 120" {...STROKE} stroke="var(--pri)" strokeWidth="5" opacity=".4" />
      <circle cx="36" cy="75" r="12" fill="var(--pri)" />
      <circle cx="146" cy="30" r="13" fill="var(--panel)" stroke="var(--pri)" strokeWidth="5" />
      <circle cx="146" cy="75" r="15" fill="var(--mint)" />
      <path d="M139 75l5 5 9-11" {...STROKE} stroke="#fff" strokeWidth="4" />
      <circle cx="146" cy="120" r="13" fill="var(--panel)" stroke="var(--pri)" strokeWidth="5" />
    </>
  ),
  // 비교 분석 — 같은 집단(옅은 막대)과 나란히 놓인 내 위치(진한 막대·표시)
  compare: (
    <>
      <line x1="20" y1="124" x2="180" y2="124" stroke="var(--line)" strokeWidth="4" strokeLinecap="round" />
      <rect x="32" y="74" width="34" height="50" rx="8" fill="var(--line)" />
      <rect x="83" y="34" width="34" height="90" rx="8" fill="var(--pri)" />
      <rect x="134" y="62" width="34" height="62" rx="8" fill="var(--line)" />
      <circle cx="100" cy="20" r="13" fill="var(--mint)" />
      <path d="M94 20l5 5 8-10" {...STROKE} stroke="#fff" strokeWidth="4" />
    </>
  ),
}

export default function BannerArt({ kind }) {
  return (
    <svg className="page-head__art" viewBox="0 0 200 150" aria-hidden="true" focusable="false">
      {ART[kind]}
    </svg>
  )
}
