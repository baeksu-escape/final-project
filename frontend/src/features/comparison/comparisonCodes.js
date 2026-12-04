import { JOB_TYPE_LABELS } from '../../common/config/jobTypes.js'
import { AGE_BAND_LABELS } from '../admin/adminStatsCodes.js'

// FP-253 N-13-4 비교 분석 '내 위치' 화면 코드값과 표시 함수. groupType 문자열은 서버(RPT-05)와 같다.

const GROUP_TAGS = Object.freeze({
  WORKER_TYPE: '직군 안에서',
  AGE_BAND: '연령대 안에서',
  WORKER_TYPE_AGE: '직군 + 연령대 안에서',
})

export const groupTag = (groupType) => GROUP_TAGS[groupType] ?? groupType

// 집단 이름 — 예) 자영업자, 30대, 30대 자영업자. 모르는 코드는 그대로 보여 준다.
export function groupName(groupType, workerTypeCode, ageBandCode) {
  const job = JOB_TYPE_LABELS[workerTypeCode] ?? workerTypeCode
  const age = AGE_BAND_LABELS[ageBandCode] ?? ageBandCode
  if (groupType === 'WORKER_TYPE') return job
  if (groupType === 'AGE_BAND') return age
  return `${age} ${job}`
}

// 소수 첫째 자리까지 보여 주되 .0은 뗀다. 예) 37.5 → 37.5, 690.0 → 690
export const formatNumber = (value) => String(Math.round(value * 10) / 10)

// 평균과의 차이를 글로 — 평균보다 낮아도 그대로 알린다.
export function diffText(diff) {
  if (diff === 0) return '평균과 같음'
  return `평균보다 ${formatNumber(Math.abs(diff))}점 ${diff > 0 ? '높음' : '낮음'}`
}
