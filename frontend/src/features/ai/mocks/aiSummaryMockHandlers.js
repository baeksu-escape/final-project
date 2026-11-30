// N-31-2 AI 요약 mock 핸들러 — 응답 모양은 실제 RPT-04(POST /api/report/{requestId}/ai-summary)와 같다.
// mock 리포트(credit/mocks/creditMockData.js scoredReport) 한 건에만 등록한다. 문장은 AI가 아니라 고정 예시다.
import { registerMockHandlers, requireMockUser } from '../../../common/mocks/mockHandlers.js'
import { scoredReport } from '../../credit/mocks/creditMockData.js'

// 처음 요청은 새로 만든 것처럼(generated true), 그다음부터는 저장된 요약처럼(false) 답한다. 새로고침하면 처음으로 돌아간다.
let mockSaved = false

function handleAiSummary({ token }) {
  requireMockUser(token)
  const generated = !mockSaved
  mockSaved = true
  return {
    requestId: scoredReport.requestId,
    aiSummary:
      '(예시 요약) 대안 점수는 기존 점수보다 높게 계산됐어요. 대안 모델에서는 통신비 정시 납부 기간과 공과금 미납 개월이 점수를 올리는 쪽으로, 간편결제 이용 금액이 내리는 쪽으로 가장 크게 작용했어요. 모델 계산에 쓰인 정도를 보여 주는 시연용 결과라 실제 대출 심사와는 달라요.',
    generated,
  }
}

registerMockHandlers({
  [`POST /api/report/${scoredReport.requestId}/ai-summary`]: handleAiSummary,
})
