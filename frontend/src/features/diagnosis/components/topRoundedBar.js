// 위쪽 두 모서리만 둥근 막대 경로 — SVG rect의 rx는 바닥까지 둥글게 깎아 막대가 뭉툭해 보인다. 낮은 막대는 반지름을 높이에 맞춰 줄인다.
export function topRoundedBar(x, y, w, h, r) {
  const rr = Math.max(0, Math.min(r, w / 2, h))
  return `M${x},${y + h}V${y + rr}Q${x},${y} ${x + rr},${y}H${x + w - rr}Q${x + w},${y} ${x + w},${y + rr}V${y + h}Z`
}

// 현금흐름 화면 두 그래프(최근 12개월 소득 추이·월별 소득과 지출)의 막대 모양을 맞추는 값 — 소득 막대 최대 폭·모서리 반지름.
// 실제 폭은 칸 폭 비율로 정해지고(소득 추이 12칸 ≈ 46, 월별 소득과 지출 24칸 ≈ 18) 이 값은 3·6개월처럼 칸이 넓을 때 막대가 뭉툭해지지 않게 막는다.
export const BAR_MAX_WIDTH = 48
export const BAR_RADIUS = 4
