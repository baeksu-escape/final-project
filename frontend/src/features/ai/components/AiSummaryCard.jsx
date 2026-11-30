import { useEffect, useRef, useState } from 'react'
import Button from '../../../common/components/Button.jsx'
import Card from '../../../common/components/Card.jsx'
import Notice from '../../../common/components/Notice.jsx'
import { requestAiSummary } from '../api/aiSummaryApi.js'
import '../styles/aiSummary.css'

// RPT-04 오류 코드별 안내 문구. AI_UNAVAILABLE은 다시 눌러도 같으므로 버튼을 숨긴다.
function errorMessage(error) {
  const code = error?.data?.code
  if (code === 'AI_UNAVAILABLE') return '지금은 AI 요약을 쓸 수 없어요.'
  if (code === 'AI_FAILED') return 'AI 요약을 만들지 못했어요. 잠시 뒤 다시 눌러 주세요.'
  return 'AI 요약을 불러오지 못했어요.'
}

// N-31-2 AI 요약 카드 — 버튼을 누르면 RPT-04로 평가 한 건을 3문장으로 요약해 보여 준다.
// 리포트를 열 때마다 버튼부터 보인다. 이미 저장된 요약이 있으면 버튼을 눌렀을 때 서버가 AI를 다시 부르지 않고 바로 돌려준다.
export default function AiSummaryCard({ requestId }) {
  const [summary, setSummary] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState(null)
  const activeRef = useRef(true)
  useEffect(() => {
    activeRef.current = true
    return () => { activeRef.current = false }
  }, [])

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
          <div className="panel-sunk">
            <p className="ai-summary-card__text">{summary}</p>
          </div>
          <p className="hint">AI가 만든 요약이라 틀릴 수 있어요 · 점수에 작용한 정도이지 원인은 아니에요</p>
        </>
      ) : (
        <>
          <p className="hint">점수 차이와 크게 작용한 항목을 AI가 3문장으로 이어서 설명해 줘요.</p>
          {error && <Notice type="warn">{errorMessage(error)}</Notice>}
          {!unavailable && (
            <div className="ai-summary-card__action">
              <Button variant="primary" size="sm" disabled={loading} onClick={handleClick}>
                {loading ? 'AI 요약을 만드는 중…' : 'AI 요약 보기'}
              </Button>
            </div>
          )}
        </>
      )}
    </Card>
  )
}
