// N-15 같은 직군·연령대 평균 화면에서 함께 쓰는 이름·기준.

// 서버 PeerBenchmarkService.MIN_GROUP_SIZE와 같은 최소 인원 기준이다(응답에 기준 값이 없어 여기 한 곳에 둔다).
export const MIN_PEER_COUNT = 5

// 서버 ageBandCode(ScoreCalculationService.ageBandCode) → 화면 이름. 관리자 통계(admin/adminStatsCodes.js)와 같은 값이다.
export const AGE_BAND_LABELS = Object.freeze({
  '20S': '20대',
  '30S': '30대',
  '40S': '40대',
  '50_PLUS': '50대 이상',
})

// 코드가 없거나(출생연도 없음) 모르는 코드면 null — 화면은 "같은 연령대"로 쓴다.
export function ageBandLabel(code) {
  return AGE_BAND_LABELS[code] ?? null
}
