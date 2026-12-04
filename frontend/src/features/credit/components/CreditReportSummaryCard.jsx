import { Link } from 'react-router-dom'
import { useAuth } from '../../../common/auth/useAuth.js'
import Card from '../../../common/components/Card.jsx'
import { PATHS } from '../../../common/config/navigation.js'
import { useImprovementActions } from '../../simulation/api/useImprovementActions.js'

// 줄 앞 아이콘(라인, 24 격자) — 계산된 항목은 위 화살표, 고정 예시는 전구. 장식이라 스크린리더에서 숨긴다
const ICONS = {
  SCORE: <path d="M12 19V5M6 11l6-6 6 6" />,
  EXAMPLE: <><path d="M9 18h6M10 21h4" /><path d="M12 3a6 6 0 0 0-3.5 10.9c.6.4 1 1.1 1 1.9V16h5v-.2c0-.8.4-1.5 1-1.9A6 6 0 0 0 12 3z" /></>,
}

// N-12-8·N-18-8 시뮬레이터로 연결 — 왼쪽 질문 | 오른쪽 [내 점수 올려보기], 아래 "이런 것부터 바꿔볼 수 있어요" 3줄(12/01).
// 계산된 줄(+n점)은 목표 값을 넣어 시뮬레이터로 실제 계산한 예상 변화이고, 오르는 큰 순서다. 모자라면 고정 예시로 채우고 '예시' 뱃지를 단다.
export default function CreditReportSummaryCard() {
  const { user } = useAuth()
  const actions = useImprovementActions(user?.userId)

  return (
    <Card className="credit-next-card">
      <div className="credit-next-card__top">
        <h2 className="credit-next-card__title">조건을 바꾸면 점수가<br />어떻게 달라질까요?</h2>
        <Link className="button button--primary credit-next-card__action" to={PATHS.SIMULATOR}>내 점수 올려보기</Link>
      </div>
      <div className="credit-actions">
        <div className="credit-actions__head">
          <h3>이런 것부터 바꿔볼 수 있어요</h3>
          <span>예상 변화</span>
        </div>
        {actions.status === 'loading' ? <p className="hint" role="status">바꿨을 때 점수를 계산하고 있어요…</p>
          : actions.status === 'error' ? <p className="hint">지금은 예상 변화를 계산하지 못했어요. 시뮬레이터에서 직접 바꿔 보세요.</p>
            : actions.items.length === 0 ? <p className="hint">지금 값에서 바로 올릴 수 있는 예시가 없어요. 시뮬레이터에서 다른 값을 넣어 보세요.</p>
              : (
                <ul className="credit-actions__list">
                  {actions.items.map((item) => (
                    <li key={item.id} className="credit-action">
                      <span className={`credit-action__icon credit-action__icon--${item.kind.toLowerCase()}`} aria-hidden="true">
                        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">{ICONS[item.kind]}</svg>
                      </span>
                      <span className="credit-action__text">
                        <b>{item.title}{item.kind === 'EXAMPLE' && <em className="credit-action__badge">예시</em>}</b>
                        <small className="num">{item.detail}</small>
                      </span>
                      <b className="credit-action__gain num" aria-label={item.kind === 'EXAMPLE' ? `예시 ${item.gain}점 상승` : `예상 ${item.gain}점 상승`}>+{item.gain}점</b>
                    </li>
                  ))}
                </ul>
              )}
        <p className="hint">
          숫자는 값을 바꿔 시뮬레이터로 계산한 참고 값이에요.{actions.items.some((item) => item.kind === 'EXAMPLE') && <> <b className="credit-action__badge">예시</b> 표시는 계산이 아닌 일반 예시예요.</>} 저장되지 않고, 실제 점수 변화를 보장하지 않아요.
        </p>
      </div>
    </Card>
  )
}
