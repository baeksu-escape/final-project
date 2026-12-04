// 진단 그래프 공통 금액 말풍선 — 월별 소득과 지출(N-21-9)·최근 12개월 소득 추이(N-22-6)가 같이 쓴다.
// x·y는 그래프(viewBox) 안 위치를 %로 준 꼬리 끝이다. 본체는 글자 폭에 맞춰 translateX(-50%)로 가운데를 맞추고,
// 그래프 양 끝에서는 본체만 안쪽으로 묶고(clamp) 꼬리는 막대·점 중앙에 그대로 둔다.
// min·max는 막대가 그려지는 영역(왼쪽 눈금 글자 오른쪽 ~ 오른쪽 끝)의 % — 본체가 눈금 글자 위로 넘어가지 않게 이 안에서만 움직인다.
import '../styles/chartBubble.css'

// tone: 말풍선 색 — 기본(파랑)·'bad'(빨강, 부족한 달)·'gray'(진한 회색, 지출). 소득 추이 그래프는 기본만 쓴다.
export default function ChartBubble({ x, y, text, min = 0, max = 100, tone }) {
  return (
    <div className={`diag-bubble${tone ? ` diag-bubble--${tone}` : ''}`} aria-hidden="true" style={{ '--x': `${x}%`, '--y': `${y}%`, '--min': `${min}%`, '--max': `${max}%` }}>
      <span className="diag-bubble__body">{text}</span>
      <span className="diag-bubble__tail" />
    </div>
  )
}
