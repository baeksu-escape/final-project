import { useNavigate } from 'react-router-dom'
import { useAuth } from '../../../common/auth/useAuth.js'
import { JOB_TYPE_LABELS } from '../../../common/config/jobTypes.js'
import { PATHS } from '../../../common/config/navigation.js'
import { FROM_MY_PAGE } from '../../dataInput/dataInputPaths.js'
import { isMonthlyIncomeJob } from '../jobTypeChange.js'

// N-04-8 직군 변경 안내문(11/28 조장 확인) — 기존 입력은 그대로 두고 직군만 바꾼다.
// 기간은 직군과 상관없이 하나이고, 소득은 급여소득자만 기준월 한 달이라 급여소득자에서 바꿀 때만 12개월 소득이 더 필요하다.
// FP-308 첫 줄은 지금 직군에 따라 나눈다 — 재무 진단은 가장 늦은 달 소득 행의 종류로 직군을 보므로 프리랜서·자영업자는 최근 달 급여를 다시 저장해야 한다.
const JOB_TYPE_NOTICE_LINES = Object.freeze({
  fromEmployee: '다른 직군으로 바꾸면 최근 12개월 소득을 입력해야 점수를 낼 수 있습니다.',
  toEmployee: '급여소득자로 바꾸면 데이터 입력에서 가장 최근 달의 급여를 다시 저장해야 점수와 재무 진단이 같은 직군으로 계산됩니다.',
  kept: '지금까지 입력한 값과 진단 기록은 그대로 남습니다.',
})

// FP-298 N-04-8 직군 변경 안내 — 계정 관리 카드의 [직군 변경하기]를 누르면 펼쳐진다(탈퇴 폼과 같은 "한 번에 하나").
// FP-322 카드 안에서 직군을 고르던 방식을 없앴다. 지금 직군과 안내 문구를 보여 주고, [확인]은 직군 선택 페이지(마이페이지 모드)로 보낸다.
//   저장(MEM-05)·임시저장본 정리·결과 안내는 직군 선택 페이지와 마이페이지가 맡는다. [취소]는 onCancel로 접고 아무것도 바꾸지 않는다.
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
        {isMonthlyIncomeJob(currentJobType) ? JOB_TYPE_NOTICE_LINES.toEmployee : JOB_TYPE_NOTICE_LINES.fromEmployee}
        <br />
        {JOB_TYPE_NOTICE_LINES.kept}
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
