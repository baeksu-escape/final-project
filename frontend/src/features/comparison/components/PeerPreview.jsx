import { useEffect, useState } from 'react'
import { getGroupComparison } from '../api/groupComparisonApi.js'
import { diffText, formatNumber } from '../comparisonCodes.js'
import { peerSummary } from '../peerData.js'

// 소개 화면(내 신용) 03 비교 분석 미리보기 — 링 차트 대신 비교 분석 화면의 2단 구조를 줄인 모양(12/02).
// 왼쪽: 내 집단 평균 큰 점수 + '내 점수 · 상위 n% · 평균보다 n점 낮음' 한 줄, 오른쪽: 전체·직군·연령대 평균 3줄과 차이 알약.
// 인원 수 설명줄과 모델 안내는 상세에만 둔다. position은 소개 화면이 이미 읽은 RPT-05 응답이고, 전체 평균(ADM-04)만 여기서 읽는다(실패하면 '—').
const score = (value) => (value === null || value === undefined ? '—' : `${value.toFixed(1)}점`)

export default function PeerPreview({ position }) {
  const [overallAvg, setOverallAvg] = useState(null)
  useEffect(() => {
    let alive = true
    getGroupComparison().then((data) => alive && setOverallAvg(data.overall?.avgAltScore ?? null)).catch(() => {})
    return () => { alive = false }
  }, [])

  const { name, cell, hidden, avg, gap, myScore, rows } = peerSummary(position, overallAvg)
  return (
    <div className="peer-prev">
      <div className="peer-prev__me">
        <p className="hint">내 집단 · {name}</p>
        <p className="peer-prev__score num">{score(avg)}</p>
        <p className="hint num">{(cell?.memberCount ?? 0).toLocaleString('ko-KR')}명 기준</p>
        <p className="peer-prev__mine num">
          내 점수 <b>{myScore}점</b>
          {!hidden && <> · 상위 <b className="peer-prev__top">{formatNumber(cell.topPct)}%</b> · <span className={gap > 0 ? 'peer-prev__up' : gap < 0 ? 'peer-prev__down' : undefined}>{diffText(gap)}</span></>}
        </p>
      </div>
      <ul className="peer-prev__list">
        {rows.map(({ label, base, diff }) => (
          <li key={label}>
            <span className="peer-prev__name"><b>{label}</b><small className="num">{score(base)}</small></span>
            <b className={`peer-prev__diff num${diff > 0 ? ' is-up' : diff < 0 ? ' is-down' : ''}`} title={`내 집단 평균 − ${label}`}>
              {diff === null ? '—' : diff === 0 ? '같음' : `${diff > 0 ? '+' : '−'}${Math.abs(diff).toFixed(1)}점`}
            </b>
          </li>
        ))}
      </ul>
    </div>
  )
}
