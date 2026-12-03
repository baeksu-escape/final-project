import { useNavigate } from 'react-router-dom'
import { useAuth } from '../../../common/auth/useAuth.js'
import { JOB_TYPE_LABELS } from '../../../common/config/jobTypes.js'
import { PATHS } from '../../../common/config/navigation.js'
import { FROM_MY_PAGE } from '../../dataInput/dataInputPaths.js'

// N-04-8 직군 변경 안내문 — FP-322 직군은 새 직군으로 데이터를 모두 입력하고 [점수 산출하기]를 마쳐야 바뀐다(MEM-09).
// 그 전에 그만두면 서버에는 아무것도 저장되지 않는다. 지난 진단 기록(평가)은 직군을 바꿔도 남는다.
const JOB_TYPE_NOTICE_LINES = Object.freeze([
  '[확인]을 누르면 바꿀 직군을 고르고, 새 직군에 맞게 데이터를 모두 입력해 [점수 산출하기]까지 마쳐야 직군이 바뀝니다.',
  '그 전에 그만두면 지금 직군·입력값·점수가 그대로입니다. 지난 진단 기록은 남습니다.',
])

// FP-298 N-04-8 직군 변경 안내 — 계정 관리 카드의 [직군 변경하기]를 누르면 펼쳐진다(탈퇴 폼과 같은 "한 번에 하나").
// FP-322 카드 안에서 직군을 고르던 방식을 없앴다. 지금 직군과 안내 문구를 보여 주고, [확인]은 직군 선택 페이지(마이페이지 모드)로 보낸다.
//   확정(MEM-09)은 데이터 입력의 [점수 산출하기]가 맡는다. [취소]는 onCancel로 접고 아무것도 바꾸지 않는다.
export default function JobTypeChangeForm({ onCancel }) {
  const { user } = useAuth()
  const navigate = useNavigate()
  const currentJobType = user.jobType

  return (
    <div className="account-form job-type-form">
      <p className="job-type-form__current">
        지금 직군: <b>{JOB_TYPE_LABELS[currentJobType] ?? '직군 미선택'}</b>
      </p>
      <p className="job-type-form__notice">
        {JOB_TYPE_NOTICE_LINES[0]}
        <br />
        {JOB_TYPE_NOTICE_LINES[1]}
      </p>
      {/* [확인]·[취소]는 탈퇴 폼과 같은 2칸 격자로 나란히 둔다. */}
      <div className="job-type-form__actions">
        <button
          type="button"
          className="account-form__submit"
          onClick={() => navigate(PATHS.SELECT_JOB, { state: { from: FROM_MY_PAGE } })}
        >
          확인
        </button>
        <button type="button" className="account-form__cancel" onClick={onCancel}>
          취소
        </button>
      </div>
    </div>
  )
}
