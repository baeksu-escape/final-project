import { GRADE_LABELS } from '../../../common/config/grades.js'

// '쉬운 말로 보기' 카드의 핵심 진단 칩 3개(12/02) — AI 문장이 아니라 리포트 숫자에서 만든다(점수 차이·가장 크게 내린 항목·등급).
// tone: up(올라감 mint) | down(주의 bad) | key(강조 파랑) | neutral(회색). 계산할 수 없는 칩은 뺀다.
export function summaryChips(report) {
  const chips = []
  const diff = report?.comparison?.scoreDiff
  if (Number.isFinite(diff)) {
    chips.push(diff === 0 ? { text: '기존과 점수가 같아요', tone: 'neutral' }
      : { text: `기존 대비 ${diff > 0 ? '+' : '−'}${Math.abs(diff)}점 ${diff > 0 ? '상승' : '하락'}`, tone: diff > 0 ? 'up' : 'down' })
  }
  const worst = [...(report?.shap?.factors ?? [])].filter((factor) => factor.shapScore < 0).sort((a, b) => a.shapScore - b.shapScore)[0]
  if (worst) chips.push({ text: `${worst.featureName} 점검 필요`, tone: 'down' })
  const trad = report?.traditional?.gradeBandCode
  const alt = report?.alternative?.gradeBandCode
  if (alt && GRADE_LABELS[alt]) {
    chips.push(trad && trad !== alt && GRADE_LABELS[trad]
      ? { text: `등급 ${GRADE_LABELS[trad]} → ${GRADE_LABELS[alt]}`, tone: 'key' }
      : { text: `등급은 ${GRADE_LABELS[alt]} 구간 유지`, tone: 'neutral' })
  }
  return chips
}
