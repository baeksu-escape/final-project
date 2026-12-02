import age20 from '../../../assets/age-20s.webp'
import age30 from '../../../assets/age-30s.webp'
import age40 from '../../../assets/age-40s.webp'
import age50 from '../../../assets/age-50s.webp'
import { AGE_BAND_ORDER, WORKER_TYPE_ORDER, ageName, diffOf, formatDiff, jobName } from '../groupComparisonCodes.js'

// 연령대 카드 사진 — AI로 만든 인물 사진(실존 인물 아님, 12/01 범영 제공). 화면 폭에 맞춰 960px webp로 줄였다.
const PHOTOS = Object.freeze({ '20S': age20, '30S': age30, '40S': age40, '50_PLUS': age50 })
const score = (value) => (value === null || value === undefined ? '—' : value.toFixed(1))
// 전체 평균 대비 — "▲ 14.8점 (+2.1%)". 증감률은 전체 평균에 대한 비율. 숨김·같음이면 formatDiff 그대로
const diffWithRate = (diff, base) => {
  if (diff === null || diff === 0 || !base) return formatDiff(diff)
  return `${formatDiff(diff)} (${diff > 0 ? '+' : '−'}${Math.abs((diff / base) * 100).toFixed(1)}%)`
}

// N-26-5~7 연령대 카드 2×2 — 카드마다 사진 + 연령 배지, 평균 대안 점수·전체 평균 대비·인원, 아래 직종 칩 3개(이름만).
// 직종 칩을 누르면 그 조합("20대 자영업자"), 카드 윗부분을 누르면 그 연령대의 기본 직종(내 직종, 없으면 급여소득자)을 고른다.
// 어느 쪽이든 오른쪽 상세 패널에 "[연령대] [직종]"의 비교 항목·등급 분포가 바로 나온다(연령대 전체는 아래 한눈에 비교의 "연령대별" 보기).
//   data: ADM-04 응답(byAgeBand·grid·overall·me), selection: { kind: 'AGE_BAND' | 'GRID' | 'WORKER_TYPE', ageBandCode?, workerTypeCode? }
export default function AgeBandCards({ data, selection, onSelect }) {
  const me = data.me
  const defaultJob = me?.workerTypeCode ?? WORKER_TYPE_ORDER[0]
  return (
    <div className="cmp-age-grid" role="list" aria-label="연령대별 카드">
      {AGE_BAND_ORDER.map((code) => {
        const group = data.byAgeBand.find((item) => item.groupCode === code)
        const avg = group?.avgAltScore ?? null
        const inCard = selection.ageBandCode === code && selection.kind !== 'WORKER_TYPE'
        const diff = diffOf(avg, data.overall.avgAltScore)
        return (
          <article key={code} role="listitem" className={`cmp-age${inCard ? ' is-on' : ''}`}>
            <button type="button" className="cmp-age__main" aria-pressed={inCard} aria-label={`${ageName(code)} ${jobName(defaultJob)} 보기`}
              onClick={() => onSelect({ kind: 'GRID', ageBandCode: code, workerTypeCode: defaultJob })}>
              <span className="cmp-age__photo"><img src={PHOTOS[code]} alt="" loading="lazy" /></span>
              <span className="cmp-age__badge">{ageName(code)}{me?.ageBandCode === code && <em>· 나</em>}</span>
              <span className="cmp-age__body">
                <span className="cmp-age__label">평균 대안 점수</span>
                <span className="cmp-age__score num"><b>{score(avg)}</b>{avg !== null && <small>점</small>}</span>
                <span className="cmp-age__meta num">
                  <span>전체 평균 대비 <b className={diff > 0 ? 'cmp-dir cmp-dir--up' : diff < 0 ? 'cmp-dir cmp-dir--down' : undefined}>{diffWithRate(diff, data.overall.avgAltScore)}</b></span>
                  <span>{(group?.memberCount ?? 0).toLocaleString('ko-KR')}명</span>
                </span>
              </span>
            </button>
            {/* 직종 칩 — 이름만. 누르면 "[연령대] [직종]" 상세 팝업. 고른 칩은 파랑 면·흰 글자 */}
            <div className="cmp-age__chips" role="group" aria-label={`${ageName(code)} 직종 고르기`}>
              {WORKER_TYPE_ORDER.map((job) => {
                const on = selection.kind === 'GRID' && selection.ageBandCode === code && selection.workerTypeCode === job
                const mine = me?.ageBandCode === code && me?.workerTypeCode === job
                return (
                  <button key={job} type="button" className="cmp-chip" aria-pressed={on}
                    aria-label={`${ageName(code)} ${jobName(job)}${mine ? ' (내 집단)' : ''}`}
                    onClick={() => onSelect({ kind: 'GRID', ageBandCode: code, workerTypeCode: job })}>
                    {jobName(job)}
                  </button>
                )
              })}
            </div>
          </article>
        )
      })}
    </div>
  )
}
