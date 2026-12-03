import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { Card, Notice } from '../../../common/components/index.js'
import { DATA_INPUT_PATHS } from '../../dataInput/dataInputPaths.js'
import { getGroupComparison } from '../api/groupComparisonApi.js'
import { getScorePercentile } from '../api/scorePercentileApi.js'
import { diffText, formatNumber, groupName } from '../comparisonCodes.js'
import { diffOf } from '../groupComparisonCodes.js'

// N-13-4 비교 분석 '또래 비교' — 한 카드에 왼쪽 내 집단(직군 + 연령대) 평균·인원·내 위치, 오른쪽 전체·직군·연령대 평균과 차이·그 안의 내 위치.
// 집단 평균·인원·상위 n%는 RPT-05(FP-251), 전체 평균만 ADM-04에서 가져온다. 12/01(FP-318) 내 위치 카드 3개를 이 카드로 합쳤다(위치 막대는 뺌, 범영 결정).
export default function MyPositionSection() {
  const [state, setState] = useState({ position: null, error: null })
  const [overallAvg, setOverallAvg] = useState(null)

  // 화면에 들어올 때 한 번 읽는다. 전체 평균(ADM-04)은 실패해도 나머지는 보여 준다('—').
  // shortcut: ADM-04를 아래 '같은 집단과 나란히 보기'와 따로 한 번 더 부른다(응답이 작아 그대로 둠). 느려지면 화면에서 한 번만 불러 나눠 준다.
  useEffect(() => {
    let alive = true
    getScorePercentile()
      .then((position) => alive && setState({ position, error: null }))
      .catch((error) => alive && setState({ position: null, error }))
    getGroupComparison()
      .then((data) => alive && setOverallAvg(data.overall?.avgAltScore ?? null))
      .catch(() => {})
    return () => {
      alive = false
    }
  }, [])

  const { position, error } = state
  if (error) return <PositionError error={error} />
  if (!position) {
    return (
      <p className="hint" role="status">
        내 위치를 불러오는 중입니다…
      </p>
    )
  }

  const { workerTypeCode, ageBandCode } = position
  const byType = Object.fromEntries(position.groups.map((group) => [group.groupType, group]))
  const cell = byType.WORKER_TYPE_AGE
  const avg = cell?.avgScore ?? null
  const name = groupName('WORKER_TYPE_AGE', workerTypeCode, ageBandCode)
  const overallDiff = diffOf(avg, overallAvg)
  const rows = [
    { label: '전체 평균', base: overallAvg },
    { label: `${groupName('WORKER_TYPE', workerTypeCode, ageBandCode)} 평균`, base: byType.WORKER_TYPE?.avgScore ?? null, group: byType.WORKER_TYPE },
    { label: `${groupName('AGE_BAND', workerTypeCode, ageBandCode)} 평균`, base: byType.AGE_BAND?.avgScore ?? null, group: byType.AGE_BAND },
  ]

  return (
    <Card className="peer">
      <div className="peer__head">
        <p className="peer__eyebrow">또래 비교</p>
        <h2 className="peer__headline">
          {overallDiff === null
            ? `${name} 평균과 내 위치예요`
            : overallDiff === 0
              ? `${name}는 전체 평균과 같아요`
              : `${name}는 전체 평균보다 ${Math.abs(overallDiff).toFixed(1)}점 ${overallDiff > 0 ? '높아요' : '낮아요'}`}
        </h2>
        <p className="hint num">나와 같은 집단 {(cell?.memberCount ?? 0).toLocaleString('ko-KR')}명의 평균 대안 점수예요.</p>
      </div>
      <div className="peer__body">
        <div className="peer__me">
          {/* 기준 집단을 한눈에 알 수 있게 배지로, 아래는 내 점수와 내 집단 평균을 같은 크기로 나란히(내 점수가 주인이라 파랑) */}
          <p className="peer__group">내 집단 · {name}</p>
          <div className="peer__duo">
            <div className="peer__duo-cell peer__duo-cell--me">
              <p className="peer__duo-label">내 점수</p>
              <p className="peer__score num"><b>{position.myScore}</b><small>점</small></p>
              {cell && <p className="peer__duo-sub num"><MyPlace group={cell} minGroupSize={position.minGroupSize} /></p>}
            </div>
            <div className="peer__duo-cell">
              <p className="peer__duo-label">내 집단 평균</p>
              <p className="peer__score peer__score--avg num"><b>{avg === null ? '—' : avg.toFixed(1)}</b>{avg !== null && <small>점</small>}</p>
              <p className="peer__duo-sub num">{(cell?.memberCount ?? 0).toLocaleString('ko-KR')}명 기준</p>
            </div>
          </div>
        </div>
        <ul className="peer__list">
          {/* FP-318 검수: 오른쪽 차이는 내 집단 평균 − 각 평균(내 집단 평균 기준)이다. 줄마다 왼쪽의 '평균보다 n점'(내 점수 기준)과 헷갈리지 않게 머리 줄로 알린다. */}
          <li className="peer__row hint">
            <span>비교 대상 평균</span>
            <span>차이 (내 집단 평균 기준)</span>
          </li>
          {rows.map(({ label, base, group }) => {
            const diff = diffOf(avg, base)
            return (
              <li key={label} className="peer__row">
                <span>
                  <span className="peer__name">
                    <b>{label}</b>
                    <small className="num">{base === null ? '—' : `${base.toFixed(1)}점`}</small>
                  </span>
                  {group && (
                    <small className="peer__place num">
                      {group.memberCount.toLocaleString('ko-KR')}명 중 <MyPlace group={group} minGroupSize={position.minGroupSize} />
                    </small>
                  )}
                </span>
                <b className={`num peer__diff${diff > 0 ? ' cmp-dir--up' : diff < 0 ? ' cmp-dir--down' : ''}`} title={`내 집단 평균 − ${label}`}>
                  {diff === null ? '—' : diff === 0 ? '같음' : `${diff > 0 ? '+' : '−'}${Math.abs(diff).toFixed(1)}점`}
                </b>
              </li>
            )
          })}
        </ul>
      </div>
      <p className="peer__note">합성 데이터로 만든 참고 값이에요. ({position.modelVersion} 모델 기준)</p>
    </Card>
  )
}

// 그 집단 안의 내 위치 — "상위 95.4% · 평균보다 86.1점 낮음"(높음 mint, 낮음 bad). 표본이 적으면 숨긴다고 알린다(N-13-4).
function MyPlace({ group, minGroupSize }) {
  if (group.topPct === null) return <span className="hint">표본이 적어 내 위치는 숨겨요({minGroupSize}명부터)</span>
  const dir = group.diffFromAvg > 0 ? ' cmp-dir--up' : group.diffFromAvg < 0 ? ' cmp-dir--down' : ''
  return (
    <>
      <b className="peer__top">상위 {formatNumber(group.topPct)}%</b> · <span className={`peer__gap${dir}`}>{diffText(group.diffFromAvg)}</span>
    </>
  )
}

// 지금 모델로 낸 점수가 없으면(옛 모델 점수만 있어도) 점수 산출을 안내하고, 그 밖의 실패는 오류로 알린다.
function PositionError({ error }) {
  if (error.status === 404 && error.data?.code === 'ASSESSMENT_NOT_FOUND') {
    return (
      <Notice>
        지금 쓰는 모델로 낸 점수가 없어 내 위치를 보여 드릴 수 없습니다.{' '}
        <Link to={DATA_INPUT_PATHS.DATA_INPUT}>입력 후 점수를 산출해 주세요.</Link>
      </Notice>
    )
  }
  return <Notice type="warn">내 위치를 불러오지 못했습니다. 잠시 뒤 다시 시도해 주세요.</Notice>
}
