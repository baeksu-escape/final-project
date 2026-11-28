import { useState } from 'react'
import { Button, Select, TextInput } from '../../../common/components/index.js'
import { AUDIT_REASONS, CUSTOM_REASON, REASON_MAX_LENGTH } from '../adminConstants.js'

// 열람 사유 선택 상자 보기 — 확정 UI의 5개 + 직접 입력.
const REASON_OPTIONS = [...AUDIT_REASONS.map((reason) => ({ value: reason, label: reason })), { value: CUSTOM_REASON, label: '직접 입력' }]

// N-35-1 열람 사유 입력 — 사유를 고르거나 직접 넣고 [사유 남기고 열기]를 누르면 onSubmit(사유)를 부른다. 사유 없이는 열 수 없다.
// 사용 예: <AccessReasonForm viewerLoginId="admin" pending={opening} error={openError} onSubmit={open} onCancel={close} />
export default function AccessReasonForm({ viewerLoginId, pending, error, onSubmit, onCancel }) {
  const [choice, setChoice] = useState(AUDIT_REASONS[0])
  const [customReason, setCustomReason] = useState('')
  const [reasonError, setReasonError] = useState('')

  const handleSubmit = (event) => {
    event.preventDefault()
    const reason = choice === CUSTOM_REASON ? customReason.trim() : choice
    if (!reason) {
      setReasonError('열람 사유를 넣어 주세요.')
      return
    }
    setReasonError('')
    onSubmit(reason)
  }

  // FP-273 5차 보완 1줄: 「열람 사유」와 바로 오른쪽 안내. 2줄: 사유 Select(직접 입력이면 사유 칸)는 왼쪽, [사유 남기고 열기]·[취소]는 오른쪽 끝.
  // 칸의 실제 이름표(label)는 화면 낭독기용으로 남기고 눈에서만 감춘다(1줄의 「열람 사유」는 보이는 글자만, admin.css admin-reason).
  // 좁은 화면에서는 두 버튼이 Select 아래 줄 오른쪽으로 내려간다.
  return (
    <form className="admin-reason" onSubmit={handleSubmit} noValidate>
      <div className="admin-reason__head">
        <span className="form-field__label" aria-hidden="true">
          열람 사유
        </span>
        <span className="hint">이 열람은 {viewerLoginId ? `${viewerLoginId} 이름으로 ` : ''}감사 로그에 남습니다.</span>
      </div>
      <div className="admin-reason__row">
        <Select label="열람 사유" options={REASON_OPTIONS} value={choice} onChange={(value) => setChoice(value ?? AUDIT_REASONS[0])} />
        {choice === CUSTOM_REASON && (
          <TextInput
            label="사유 직접 입력"
            placeholder="사유 직접 입력"
            value={customReason}
            onChange={setCustomReason}
            error={reasonError}
            maxLength={REASON_MAX_LENGTH}
          />
        )}
        {/* 위 줄 [상세 보기]와 같은 버튼 모양(sm) — 높이만 Select와 같은 48px, [사유 남기고 열기]는 진한 파랑 주 버튼(admin.css). */}
        <div className="admin-reason__actions">
          <Button type="submit" variant="primary" size="sm" disabled={pending}>
            사유 남기고 열기
          </Button>
          <Button size="sm" onClick={onCancel}>
            취소
          </Button>
        </div>
      </div>
      {error && <p role="alert">{error}</p>}
    </form>
  )
}
