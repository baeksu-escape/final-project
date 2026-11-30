import { useEffect, useId, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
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

const BUBBLE_WIDTH = 280
const EDGE_GAP = 8
// ? 위쪽 공간이 이보다 좁으면(위쪽 고정 바 근처) 말풍선을 아래로 띄운다.
const MIN_SPACE_ABOVE = 200

// 마우스가 ?에서 말풍선으로 건너가는 틈(10px) 동안 닫히지 않게 기다리는 시간(ms)
const CLOSE_DELAY_MS = 150

// 말풍선 위치(화면 기준 좌표) — ? 가운데에 맞추되 화면 양 끝을 넘지 않게 밀고, 꼬리는 ? 쪽을 가리키게 둔다.
// 오른쪽 끝은 세로 스크롤바를 뺀 너비(clientWidth)로 잡아 말풍선이 스크롤바에 가리지 않게 한다.
function bubblePosition(button) {
  const rect = button.getBoundingClientRect()
  const center = rect.left + rect.width / 2
  const viewWidth = document.documentElement.clientWidth
  const left = Math.min(Math.max(center - BUBBLE_WIDTH / 2, EDGE_GAP), viewWidth - BUBBLE_WIDTH - EDGE_GAP)
  const below = rect.top < MIN_SPACE_ABOVE
  return {
    placement: below ? 'below' : 'above',
    style: { '--tip-left': `${left}px`, '--tip-top': `${below ? rect.bottom : rect.top}px`, '--tip-tail': `${center - left}px` },
  }
}

// N-30-2 쉬운 금융사전 툴팁 — 라벨 뒤에 작은 ? 표시를 두고, 마우스를 올리거나 Tab으로 가면 사전 풀이를 보여 준다.
// 사용 예: <dt>소득 중 빚 갚는 비율 <GlossaryTip term="DSR" /></dt>
// 사전에 없는 용어이거나 사전을 못 불러오면 아무것도 그리지 않는다(원래 라벨만 남는다).
// 마우스를 말풍선 위로 옮겨도 닫히지 않고, 열려 있는 동안 어디서든 Esc를 누르면 닫힌다(WCAG 1.4.13).
// 말풍선은 document.body에 그린다(createPortal) — 표가 든 카드는 넘치는 내용을 자르고(overflow), 페이지 등장 애니메이션은
// transform을 남겨 fixed 기준을 바꾸므로, 화면 안 어디에 붙어도 잘리거나 엉뚱한 곳에 뜨지 않게 하려는 것이다.
export default function GlossaryTip({ term }) {
  const entry = useGlossaryTerm(term)
  const bubbleId = useId()
  const buttonRef = useRef(null)
  // position이 있으면 열린 상태다(null이면 닫힘)
  const [position, setPosition] = useState(null)
  const isOpen = position != null
  const closeTimer = useRef(null)
  const cancelClose = () => window.clearTimeout(closeTimer.current)
  const open = () => {
    cancelClose()
    setPosition(bubblePosition(buttonRef.current))
  }
  const close = () => {
    cancelClose()
    setPosition(null)
  }
  // 말풍선은 React 트리상 이 span 안이라, 마우스가 말풍선 위로 들어오면 onMouseEnter(open)가 다시 불려 닫기가 취소된다.
  const closeSoon = () => {
    cancelClose()
    closeTimer.current = window.setTimeout(() => setPosition(null), CLOSE_DELAY_MS)
  }

  // 화면을 떠날 때 남은 닫기 타이머를 지운다.
  useEffect(() => () => window.clearTimeout(closeTimer.current), [])

  // 열려 있는 동안 키보드 초점이 어디 있든 Esc로 닫는다.
  useEffect(() => {
    if (!isOpen) return undefined
    const closeOnEscape = (event) => {
      if (event.key === 'Escape') {
        window.clearTimeout(closeTimer.current)
        setPosition(null)
      }
    }
    document.addEventListener('keydown', closeOnEscape)
    return () => document.removeEventListener('keydown', closeOnEscape)
  }, [isOpen])

  // 말풍선이 떠 있는 동안 스크롤·창 크기가 바뀌면 ? 표시를 따라 위치를 다시 잡는다.
  // 스크롤로 마우스가 벗어나 이미 닫힌 뒤에 늦게 온 스크롤 이벤트가 다시 열지 않게, 열려 있을 때만 고친다.
  useEffect(() => {
    if (!isOpen) return undefined
    const follow = () => setPosition((current) => (current && buttonRef.current ? bubblePosition(buttonRef.current) : current))
    window.addEventListener('scroll', follow, true)
    window.addEventListener('resize', follow)
    return () => {
      window.removeEventListener('scroll', follow, true)
      window.removeEventListener('resize', follow)
    }
  }, [isOpen])

  if (!entry) return null

  return (
    <span className="gloss-tip" onMouseEnter={open} onMouseLeave={closeSoon} onFocus={open} onBlur={close}>
      <button ref={buttonRef} type="button" className="gloss-tip__btn" aria-label={`${term} 뜻 보기`}
        aria-describedby={isOpen ? bubbleId : undefined}>?</button>
      {isOpen && createPortal(
        <span id={bubbleId} role="tooltip" className="gloss-tip__bubble" data-placement={position.placement} style={position.style}>
          <span className="gloss-tip__term">{term}</span>
          <strong className="gloss-tip__easy">{entry.easyText}</strong>
          {entry.explanation && <span className="gloss-tip__more">{entry.explanation}</span>}
        </span>,
        document.body,
      )}
    </span>
  )
}
