import { JOB_TYPES, JOB_TYPE_LABELS } from '../../common/config/jobTypes.js'

// N-04-8 직군 변경 안내 도우미(FP-322 JobTypeChangeForm.jsx에서 옮김) — 안내 카드와 마이페이지 결과 안내가 함께 쓴다.

// 지금 프리랜서·자영업자인지 — 급여소득자로 바꿀 때 최근 달 급여 재저장을 안내해야 하는 경우다.
export function isMonthlyIncomeJob(jobType) {
  return jobType === JOB_TYPES.FREELANCER || jobType === JOB_TYPES.SELF_EMPLOYED
}

// 바꾼 뒤 안내 — 급여소득자에서 다른 직군으로 바꾸면 12개월 소득 입력을, 프리랜서·자영업자에서 급여소득자로 바꾸면 최근 달 급여 재저장을 안내한다.
// FP-322 직군 선택 페이지에서 저장하고 마이페이지로 돌아오면 MyPage가 이 문구를 계정 관리 카드의 결과 안내로 보여 준다.
export function savedMessage(fromJobType, toJobType) {
  const head = `직군을 ${JOB_TYPE_LABELS[toJobType]}(으)로 바꿨습니다.`
  if (fromJobType === JOB_TYPES.EMPLOYEE && toJobType !== JOB_TYPES.EMPLOYEE) {
    return `${head} 데이터 입력에서 최근 12개월 소득을 입력해 주세요.`
  }
  if (isMonthlyIncomeJob(fromJobType) && toJobType === JOB_TYPES.EMPLOYEE) {
    return `${head} 데이터 입력에서 가장 최근 달의 급여를 다시 저장해 주세요. 저장해야 점수와 재무 진단이 같은 직군으로 계산됩니다.`
  }
  return `${head} 입력한 값은 그대로이니 데이터 입력에서 소득을 확인한 뒤 점수를 내 주세요.`
}
