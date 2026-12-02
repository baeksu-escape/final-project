import { useEffect, useRef, useState } from 'react'
import Button from '../../../common/components/Button.jsx'
import Card from '../../../common/components/Card.jsx'
import Notice from '../../../common/components/Notice.jsx'
import { requestAiSummary } from '../api/aiSummaryApi.js'
import '../styles/aiSummary.css'

// AI 요약 문장 속 핵심 수치·상태를 색으로 구분한다(12/01) — +n점 상승 mint, -n점 하락·주의 bad, 그 밖의 n점 점수는 파랑 굵게, 좋음 mint.
// 문장은 그대로 두고 맞는 조각만 <b>로 감싼다(글자를 바꾸지 않는다). 숫자는 tabular-nums.
const SUMMARY_TOKEN = /([+＋][\d,]+(?:\.\d+)?점|[-−][\d,]+(?:\.\d+)?점|[\d,]+(?:\.\d+)?점|주의|좋음)/g
function toneOf(token) {
  if (/^[+＋]/.test(token) || token === '좋음') return 'is-up'
  if (/^[-−]/.test(token) || token === '주의') return 'is-down'
  return 'is-key'
}
function highlightSummary(text) {
  return text.split(SUMMARY_TOKEN).map((part, index) => (index % 2 === 1
    ? <b key={index} className={`ai-summary-card__mark ${toneOf(part)}`}>{part}</b>
    : part))
}

// RPT-04 오류 코드별 안내 문구. AI_UNAVAILABLE은 다시 눌러도 같으므로 버튼을 숨긴다.
function errorMessage(error) {
  const code = error?.data?.code
  if (code === 'AI_UNAVAILABLE') return '지금은 AI 요약을 쓸 수 없어요.'
  if (code === 'AI_FAILED') return 'AI 요약을 만들지 못했어요. 잠시 뒤 다시 눌러 주세요.'
  return 'AI 요약을 불러오지 못했어요.'
}

// N-31-2 AI 요약 카드 — RPT-04로 평가 한 건을 3문장으로 요약해 보여 준다.
// 12/01 범영 결정: 리포트를 열면 바로 요약을 불러온다(버튼을 누르지 않아도). 이미 저장된 요약이 있으면 서버가 AI를 다시 부르지 않고 바로 돌려주고,
// 처음 한 번만 AI가 만든다. 실패하면 [다시 시도] 버튼을 보여 준다(AI_UNAVAILABLE은 다시 눌러도 같아 버튼을 숨긴다).
// chips: [{ text, tone }] — 요약 상자 아래 핵심 진단 칩(없으면 안 그린다). 만드는 곳은 credit/components/summaryChips.js
export default function AiSummaryCard({ requestId, chips = [] }) {
  const [summary, setSummary] = useState('')
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const activeRef = useRef(true)
  useEffect(() => {
    activeRef.current = true
    return () => { activeRef.current = false }
  }, [])

  // 처음 열 때 한 번 — loading은 true로 시작해 effect 안에서 바로 state를 바꾸지 않는다
  useEffect(() => {
    let alive = true
    requestAiSummary(requestId)
      .then((data) => alive && setSummary(data?.aiSummary ?? ''))
      .catch((err) => alive && setError(err))
      .finally(() => alive && setLoading(false))
    return () => { alive = false }
  }, [requestId])

  const handleClick = () => {
    setLoading(true)
    setError(null)
    requestAiSummary(requestId)
      .then((data) => {
        if (activeRef.current) setSummary(data?.aiSummary ?? '')
      })
      .catch((err) => {
        if (activeRef.current) setError(err)
      })
      .finally(() => {
        if (activeRef.current) setLoading(false)
      })
  }

  const unavailable = error?.data?.code === 'AI_UNAVAILABLE'
  return (
    <Card title="쉬운 말로 보기" className="ai-summary-card">
      {summary ? (
        <>
          <div className="ai-summary-card__main">
            <div className="panel-sunk">
              <p className="ai-summary-card__text">{highlightSummary(summary)}</p>
            </div>
            {chips.length > 0 && (
              <ul className="ai-summary-card__chips" aria-label="핵심 진단 요약">
                {chips.map((chip) => <li key={chip.text} className={`ai-chip ai-chip--${chip.tone}`}>{chip.text}</li>)}
              </ul>
            )}
          </div>
          <p className="hint">AI가 만든 요약이라 틀릴 수 있어요 · 점수에 작용한 정도이지 원인은 아니에요</p>
        </>
      ) : (
        <>
          {loading ? (
            <p className="hint" role="status">점수 차이와 크게 작용한 항목을 AI가 3문장으로 정리하고 있어요…</p>
          ) : (
            <>
              {error ? <Notice type="warn">{errorMessage(error)}</Notice> : <p className="hint">요약할 내용이 없어요.</p>}
              {error && !unavailable && (
                <div className="ai-summary-card__action">
                  <Button variant="primary" size="sm" onClick={handleClick}>다시 시도</Button>
                </div>
              )}
            </>
          )}
        </>
      )}
    </Card>
  )
}
