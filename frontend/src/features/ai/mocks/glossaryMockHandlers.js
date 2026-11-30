// N-30-1 용어 사전 mock 핸들러 — 응답 모양은 실제 HELP-01(GET /api/glossary)과 같고, 용어는 시드 SQL(add_glossary_term.sql)에서 몇 개만 옮겼다.
import { registerMockHandlers, requireMockUser } from '../../../common/mocks/mockHandlers.js'

// 시드와 같은 문구 일부 (용어 이름 순서)
const SAMPLE_GLOSSARY_TERMS = Object.freeze([
  {
    term: 'DSR',
    easyText: '1년 소득 중 빚 갚는 데 쓰는 돈의 비율',
    explanation:
      '1년 동안 갚는 대출 원금과 이자를 1년 소득으로 나눈 값입니다. 높을수록 빚 갚는 부담이 큽니다.',
  },
  {
    term: 'SHAP 영향도',
    easyText: '각 항목이 점수를 얼마나 올리거나 내렸는지 나눠 본 값',
    explanation:
      '항목마다 점수를 기준점보다 얼마나 올리거나 내렸는지 나눈 값입니다. 그 항목이 원인이라는 뜻은 아닙니다.',
  },
  {
    term: '기존 신용 점수',
    easyText: '대출·카드 같은 금융 거래 기록을 중심으로 본 점수',
    explanation:
      '대출·카드·연체 이력을 중심으로 소득·지출 같은 기본 정보를 함께 본 점수입니다.',
  },
  {
    term: '대안 신용 점수',
    easyText: '통신비·공과금 납부처럼 금융 거래 밖의 기록까지 함께 본 점수',
    explanation:
      '금융 기록에 통신비·공과금 납부 같은 생활 기록을 더해 계산한 점수입니다. 합성 데이터로 만든 교육용 예시입니다.',
  },
  {
    term: '변동계수',
    easyText: '달마다 소득이 얼마나 들쭉날쭉한지 나타낸 값',
    explanation: '월 소득의 표준편차를 평균 소득으로 나눈 값입니다. 클수록 달마다 버는 돈의 차이가 크다는 뜻입니다.',
  },
  {
    term: '원리금',
    easyText: '갚아야 하는 원금과 이자를 합친 돈',
    explanation: '빌린 돈(원금)과 그 돈을 빌린 대가(이자)를 합친 금액입니다. 보통 매달 정해진 원리금을 갚습니다.',
  },
  {
    term: '신용 등급',
    easyText: '점수를 좋음·보통·주의 세 단계로 나눈 것',
    explanation: '점수 구간에 따라 좋음·보통·주의 세 등급으로 나눕니다. 실제 금융회사 등급과는 다릅니다.',
  },
  {
    term: '부도 확률',
    easyText: '빚을 제때 못 갚게 될 가능성을 모델이 추정한 값',
    explanation: '비슷한 기록의 합성 고객을 보고 추정한 참고 숫자입니다. 실제로 그렇게 된다는 예측은 아닙니다.',
  },
  {
    term: '상환 부담률',
    easyText: '소득 중 대출 원금과 이자를 갚는 데 드는 몫',
    explanation: '1년 원리금 상환액을 1년 소득으로 나눈 비율로, DSR과 같은 방법으로 계산합니다.',
  },
  {
    term: '자산 대비 부채 비율',
    easyText: '가진 재산에 비해 빚이 얼마나 되는지',
    explanation: '전체 빚을 전체 자산으로 나눈 비율입니다. 100%를 넘으면 가진 재산보다 빚이 더 많다는 뜻입니다.',
  },
  {
    term: '순자산',
    easyText: '가진 재산에서 빚을 뺀 나머지',
    explanation: '전체 자산에서 전체 부채를 뺀 금액입니다. 0보다 작으면 빚이 재산보다 많은 상태입니다.',
  },
  {
    term: '순자산 대비 부채 비율',
    easyText: '빚을 다 갚고 남는 재산에 비해 빚이 얼마나 되는지',
    explanation: '전체 빚을 순자산(자산에서 빚을 뺀 금액)으로 나눈 비율입니다. 100%를 넘으면 빚이 순자산보다 많다는 뜻입니다.',
  },
  {
    term: '소득이 가장 많은 달·적은 달',
    easyText: '1년 중 소득이 가장 많은 달과 가장 적은 달',
    explanation: '최근 12개월 중 소득이 가장 많은 달과 가장 적은 달입니다. 두 달의 차이가 클수록 달마다 버는 돈이 고르지 않다는 뜻입니다.',
  },
  {
    term: '고정지출',
    easyText: '매달 거의 같은 금액이 꼭 나가는 돈',
    explanation: '월세, 관리비, 통신비, 보험료처럼 쓰는 양과 상관없이 매달 비슷하게 나가는 지출입니다.',
  },
])

// N-30-1 HELP-01 mock — 실제 API처럼 로그인하지 않았으면 401이다.
function handleGlossary({ token }) {
  requireMockUser(token)
  return { terms: SAMPLE_GLOSSARY_TERMS.map((item) => ({ ...item })) }
}

registerMockHandlers({
  'GET /api/glossary': handleGlossary,
})
