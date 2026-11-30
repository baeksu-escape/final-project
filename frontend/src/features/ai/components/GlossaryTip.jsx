import { useEffect, useId, useState } from 'react'
import { getGlossary } from '../api/glossaryApi.js'
import '../styles/glossaryTip.css'

// 사전(HELP-01)은 탭에서 한 번만 불러와 모든 툴팁이 함께 쓴다. 실패하면 비워서 다음 화면에서 다시 부른다.
let glossaryPromise = null

function loadGlossary() {
  if (!glossaryPromise) {
    glossaryPromise = getGlossary()
      .then((data) => new Map((data?.terms ?? []).map((item) => [item.term, item])))
      .catch((error) => {
        glossaryPromise = null
        throw error
      })
  }
  return glossaryPromise
}

// N-30-2 용어 하나의 사전 풀이를 돌려준다. 불러오는 중·실패·사전에 없는 용어는 null이다.
function useGlossaryTerm(term) {
  const [entry, setEntry] = useState(null)
  useEffect(() => {
    let active = true
    loadGlossary()
      .then((map) => {
        if (active) setEntry(map.get(term) ?? null)
      })
      .catch(() => {
        if (active) setEntry(null)
      })
    return () => { active = false }
  }, [term])
  return entry
}

// N-30-2 쉬운 금융사전 툴팁 — 라벨 뒤에 작은 ? 표시를 두고, 마우스를 올리거나 Tab으로 가면 사전 풀이를 보여 준다.
// 사용 예: <dt>소득 중 빚 갚는 비율 <GlossaryTip term="DSR" /></dt>
// 사전에 없는 용어이거나 사전을 못 불러오면 아무것도 그리지 않는다(원래 라벨만 남는다). Esc를 누르면 말풍선을 닫는다.
export default function GlossaryTip({ term }) {
  const entry = useGlossaryTerm(term)
  const bubbleId = useId()
  const [dismissed, setDismissed] = useState(false)
  if (!entry) return null

  const handleKeyDown = (event) => {
    if (event.key === 'Escape') setDismissed(true)
  }
  return (
    <span
      className={dismissed ? 'gloss-tip is-dismissed' : 'gloss-tip'}
      onKeyDown={handleKeyDown}
      onMouseLeave={() => setDismissed(false)}
      onBlur={() => setDismissed(false)}
    >
      <button type="button" className="gloss-tip__btn" aria-label={`${term} 뜻 보기`} aria-describedby={bubbleId}>?</button>
      <span id={bubbleId} role="tooltip" className="gloss-tip__bubble">
        <span className="gloss-tip__term">{term}</span>
        <strong className="gloss-tip__easy">{entry.easyText}</strong>
        {entry.explanation && <span className="gloss-tip__more">{entry.explanation}</span>}
      </span>
    </span>
  )
}
