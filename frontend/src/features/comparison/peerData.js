import { groupName } from './comparisonCodes.js'
import { diffOf } from './groupComparisonCodes.js'

// 또래 비교 카드들(한눈에 축소형·소개 화면 미리보기)이 같이 쓰는 값 계산 — RPT-05(내 위치)와 ADM-04 전체 평균으로 만든다.
// position: RPT-05 응답(myScore·workerTypeCode·ageBandCode·minGroupSize·groups[]), overallAvg: 전체 평균 대안 점수(없으면 null).
// 반환: { name: '20대 자영업자', cell: 내 집단(직군+연령대) 한 줄, hidden: 표본이 적어 숨김, avg: 내 집단 평균, gap: 내 점수 − 내 집단 평균,
//        rows: [{ label, base, diff }] — diff는 내 집단 평균 − 그 평균(내 집단 평균 기준 차이) }
export function peerSummary(position, overallAvg) {
  const { workerTypeCode, ageBandCode, myScore, minGroupSize } = position
  const byType = Object.fromEntries(position.groups.map((group) => [group.groupType, group]))
  const cell = byType.WORKER_TYPE_AGE
  const hidden = !cell || cell.topPct === null
  const avg = cell?.avgScore ?? null
  const rows = [
    ['전체 평균', overallAvg],
    [`${groupName('WORKER_TYPE', workerTypeCode, ageBandCode)} 평균`, byType.WORKER_TYPE?.avgScore ?? null],
    [`${groupName('AGE_BAND', workerTypeCode, ageBandCode)} 평균`, byType.AGE_BAND?.avgScore ?? null],
  ].map(([label, base]) => ({ label, base, diff: diffOf(avg, base) }))
  return { name: groupName('WORKER_TYPE_AGE', workerTypeCode, ageBandCode), cell, hidden, avg, gap: hidden ? null : cell.diffFromAvg, myScore, minGroupSize, rows }
}
