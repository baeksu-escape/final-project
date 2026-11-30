# FP-94·95 자산·부채 건전성·현금흐름 화면

N-16 자산·부채와 N-21 현금흐름 화면은 서버 API를 사용한다. 실제 서버·DB 연결은 별도 검증이 필요하다.

UI 원본은 `5unyCwrGcxS3WrWFUk9qid`의 `1794641606-4f83` 버전으로 앞선 FP90·91과 같다. 원본 HTML을 저장소에 복제하지 않았다.

## 파일과 역할

- Codex1: `pages/AssetDebtPage.jsx`, 건전성 components, `styles/assetDebt.css`, `api/financeApi.js`, `mocks/financeMockData.js`, `mocks/financeMockCalculations.js`, 라우트 두 화면 연결 및 문서.
- Claude: `pages/CashFlowPage.jsx`, 현금흐름 components·상태 훅, `styles/cashFlow.css`.
- Codex2: `utils/financeCalculations.js`, `adapters/financeAdapter.js`.
- root: 계획·조율·통합 검토. 각 코드의 읽기 교차 검수는 사용자 최종검수가 아니다.

## 공통 계약

- `getAssetDebtData(userId, workerTypeCode)`: `totalAssetAmount`, `annualIncomeAmount`, `totalDebtAmount`, `annualPaymentAmount`, `loans`, `peer`, `assumptions`.
- 자산·부채 기준값은 DIAG-03-1, 평균은 `peer-benchmark`(`/api/members/me/peer-benchmark`)의 직군 평균(`sameWorkerType`)과 연령대 평균(`sameAgeBand`)을 병렬 조회한다. 한 카드에서 항목마다 세 줄(나·같은 직군 평균·같은 연령대 평균)로 비교한다. mock 모드에서는 각 API의 mock 응답을 사용한다.
- 대출 행은 `loanId`, `loanTypeName`, `balanceAmount`, `annualRatePct`, `rateTypeCode`, `remainingMonths`, `monthlyPaymentAmount`. 표는 원본 UI 열(종류·잔액·금리·방식·남은 기간·월 상환)만 사용한다.
- `getCashFlowData(userId)`: DIAG-08-1 응답에서 정확히 12개 연속 월의 `months[{baseMonth,incomeAmount}]`와 기준값 `baseFixedExpenseAmount`·`baseOtherExpenseAmount`·`baseMonthlyLoanPayment`를 읽어 화면 이름 `fixedExpenseAmount`·`otherExpenseAmount`·`monthlyPaymentAmount`로 옮긴다. `baseOtherExpenseItems`·`baseLoanItems`는 화면 이름 `otherExpenseItems`·`loanPaymentItems`로 옮기며, 배열이 아니거나 항목의 금액 형식이 잘못되면 빈 목록으로 둔다. 저장값이 없으면 null을 유지하고 예측은 불가로 표시한다. 현재 점수는 쓰지 않는다(11/25 팀 결정으로 현금흐름 화면에서 예상 점수 제거). 🆕 11/26
- `forecastCashFlow({userId,baseline,conditions})`: 조건은 `incomeVariationPct`, `fixedExpenseAmount`, `months`(납부 상태 `paymentStatus`는 보내지 않는다). 결과는 `forecastMonths`, `monthlyExpenseAmount`, `cumulativeSurplusAmount`, `tightestMonth`, `source`. DIAG-09 예상 점수(`getExpectedScore`)는 11/25 팀 결정으로 화면에서 부르지 않으며 `scorePath`·`currentScore`·`endScore`도 결과에 없다. 🆕 11/26
- 금액은 정수 원 단위, 비율은 %, 점수는 0~1000이다. 미입력은 NULL을 유지한다. UI와 mock 요청 입구에서 형식·범위 검사를 하며 실제 서버 검증을 의미하지 않는다.
- `VITE_USE_MOCK=false`에서는 서버 API를 호출하며 mock으로 자동 대체하지 않는다.

## N-16 건전성

- 총자산·연소득·총부채 3개를 바꾸면 `calculateAssetDebtPreview`가 즉시 결과를 반환한다. 되돌리기는 기준값으로 복원하며 개별 대출 행은 바꾸지 않는다.
- 순수 비율 계산은 `calculateAssetDebt`와 공용 `calculateDsr`를 사용한다. 기준 상수는 DSR 30/40, 자산 대비 40/60, 순자산 대비 70/100 한 벌이다.
- 총자산 NULL은 0원과 다르다. 분모 0·순자산 0 이하의 비율은 NULL과 사유로 표시한다. 유효한 위험·주의는 미산출 지표 때문에 숨기지 않는다.
- 금액 입력은 공통 MoneyInput(3자리 콤마, 숫자만, 15자리까지)을 쓴다. NULL은 형식 오류 대신 미입력 안내로 구분한다.
- 같은 직군·연령대 평균은 회원 평균 API를 사용한다. NULL을 0으로 바꾸지 않고, 평균 줄마다 이유를 보여 준다(표본 부족 "같은 직군에서 이 금액을 입력한 회원이 5명 미만이라 평균을 보여 드릴 수 없어요"(5는 서버 최소 인원 기준, 금액별 입력 인원. 항목 이름을 넣지 않아 을/를 조사가 틀리지 않는다), 연령대 평균 형식 오류 "같은 연령대 평균(총자산·연소득·총부채)을 불러오지 못했어요", 조회 실패 "직군·연령대 평균을 불러오지 못했어요."·줄마다 "불러오기 실패"), 출생연도가 없으면 "출생연도가 없어 연령대를 정할 수 없어요"(조회 실패를 먼저 본다 — 실패 때도 ageBandCode가 비기 때문). 🆕 11/30
- 평균 비교 줄 이름은 실제 직군·연령대다("자영업자 평균"·"30대 평균"). 연령대는 평균 API의 `ageBandCode`(20S·30S·40S·50_PLUS)를 `utils/peerLabels.js`에서 이름으로 바꾼다. 위쪽 안내는 "그 금액을 입력한 회원의 평균, 5명 이상일 때만"이고 인원 수는 쓰지 않는다(`memberCount`는 그룹 전체 인원이라 금액별 입력 인원과 달라 "12명"과 "5명 미만"이 함께 보이는 모순이 생긴다). 🆕 11/30
- 계산 결과가 없을 때는 이유를 나눈다 — 금액 형식 오류 / 계산 실패 / 첫 계산 중(`AssetDebtPage`의 `bannerKey`). 상태 배너·종합 상태 줄·종합 배지·게이지 3장이 같은 값을 따른다(게이지 배지 "계산 중"·"계산 실패"·"확인 필요"). 결과가 있을 때만 종합 단계 문구다. 🆕 11/30
- 건전성 화면 색은 공통 토큰만 쓴다. 초록·주황·빨강(`--mint`·`--warn`·`--bad`)은 안전·주의·위험 배지·게이지·상태 배너에 쓴다. 평균 비교 막대는 줄마다 `--row-accent` 하나로 이름·막대·금액 색을 맞춘다(나 `--pri`, 직군 평균 `--pri`와 `--mut`를 섞은 슬레이트 블루, 연령대 평균 `--mut`) — 상태 색과 겹치지 않게. 공통 `CompareBar`는 고치지 않고 그 부품이 읽는 변수만 이 화면 CSS에서 바꾼다. 재무 요약 카드는 옅은 면(`--panel2`)·진한 금액 그대로이고, 오른쪽 위 평균 대비 % 배지에만 색(총자산 파랑·연소득 초록·총부채 빨강). 테마 정의는 변경하지 않는다. 🆕 11/30
- 배치: 왼쪽(내 재무 상태 → 보유 대출) | 오른쪽(종합 상태 줄 → 지표 게이지 3장 → 평균 비교 → 재무 요약), 두 열 아래 끝을 맞추고 그 아래 전체 폭으로 상태 배너 → 화면 안내(파란 배너). 🆕 11/30
- 게이지는 신용 리포트 `ScoreGauge`와 같은 모양(끝이 각진 굵은 띠를 안전·주의·위험 구간의 옅은 색으로 나누고 경계에 흰 눈금, 내 값까지 상태 색이 차오름, 0%~그래프 최대)이다. 호 주변 구간 이름·기준 숫자 글자는 두지 않고, 기준(주의 N% · 위험 N%)은 카드 아래 한 줄과 aria-label로 알린다. 범위를 넘으면 끝까지 채우고 "범위(N%) 초과"를 붙인다. 계산 불가는 숫자 대신 옅은 면의 안내다. 🆕 11/30
- 재무 요약은 내 금액과 **내 연령대 평균** 대비 %(=(내 금액 − 평균) ÷ 평균 × 100, 화면 계산)이고, 아래에 "30대 평균" 다음 줄 평균 금액을 쓴다. 평균이 없으면 이유를 쓰고 직군 평균으로 대신 채우지 않는다. 🆕 11/30
- 상태 배너 문구·색은 `overallRisk`(안전·주의·위험·계산 불가)를 말로 옮긴 것뿐이고 [시나리오 보기]로 이동한다. 보유 대출 카드의 시나리오 링크는 이 배너 하나로 합쳤다. 파란 배너는 화면 안내 고정 문구다. 순자산·연 상환액은 입력 아래 두 칸 요약이다. 🆕 11/30
- 평균 DSR 비교는 평균 API에 연 상환액(또는 평균 DSR)이 없어 만들지 않았다 — 하려면 `PeerBenchmarkService`에 값을 추가해야 한다(백엔드). 🆕 11/30
- 시연 상환액은 총부채 변경 비율로 저장 연 상환액을 조정한다. 저장 부채가 0원인 경우 새 부채의 월 4.8% ×12를 사용한다. 이 추정은 mocks에만 있으며 실제 금융 계산 규칙이 아니다.

## N-21 현금흐름

- 첫 로드에 UI 기본 조건(변동 폭 100%, 12개월, 저장 고정 지출)으로 한 번 예측한다. 이후 조건을 바꾸고 [예측 다시 하기]를 누르면 예측하며 마지막 적용 조건과 같으면 요청하지 않는다.
- 조건과 적용값을 분리하고 회원·직군·재조회·조건 변경·새 예측·화면 이탈 시 늦은 응답을 무효화한다. 빈 고정 지출·음수·소수·미완성 12개월 소득과 미입력/잘못된 기타 지출·월 상환액은 화면에서 요청하지 않는다. 실패 때만 다시 시도 버튼을 표시한다.
- 상태 안내는 조건 카드의 고정 5em 공간 한 곳에서 바뀌고 긴 문구는 스크롤로 읽는다. 다시 시도 버튼은 오른쪽 열에 유지한다. 다시 계산할 때도 이전 차트·요약을 유지하며 이전 조건 차트는 흐리게 표시한다. 처음 결과 로딩만 최소 높이 자리표시를 사용한다. 🆕 11/26
- 예측 조건의 "내 현재 값으로 되돌리기"는 바뀐 조건이 없으면 비활성이다. 작은 primary 버튼으로 표시한다. 🆕 11/26
- 12개월 실적 다음에 3·6·12개월 전망과 월 지출선을 표시한다. 요약은 누적 여유 자금과 가장 빠듯한 달을 보여 준다. 월 지출 구성은 월 고정 지출(마지막 적용 조건 값), 월 원리금, 할부·정기결제·기타를 표시한다. 원리금·기타 항목은 눌러 펼치며 분류명은 저장된 한글 이름을 쓰고 비어 있으면 그룹 이름을 쓴다. 최근 12개월 적자 개월 수는 대출 상환 제외 기준으로 보여 준다. 예상 점수선·카드는 11/25 팀 결정으로 뺐다. 현금흐름 화면 위쪽에 소득 변동성 섹션(DIAG-07-1)을 함께 표시한다. 🆕 11/26
- 카드값·대출 납부(제때·밀림) 입력과 "연체 1회 추가 가정" 안내도 예상 점수와 함께 뺐다(11/25 팀 결정, 🆕 11/26).
- 소득·지출·상환 기준값이 미입력이면 예측을 거부하며 0으로 채우지 않는다.
## 확인

이전 후속 요청과 기준값 guard 보완 완료 코드로 Codex1이 `npm.cmd run lint`·`npm.cmd run build`를 각 1회 실행해 통과했다(Vite 183 modules). 추적 파일과 미추적 신규 파일 전체의 공백 검사도 통과했다. Claude는 건전성·공유 데이터를, Codex1·Codex2는 현금흐름을 읽기 교차 검토했다. 급여소득자의 고정 월급 등 시연 자료값은 바꾸지 않았다.

브라우저 동작·반응형·실제 서버 연결과 사용자 최종검수는 미실시다. 화면 동작은 `npm.cmd run dev`로 직접 확인해야 한다. 프론트 테스트 파일은 추가하지 않았다.

## N-22 소득 변동성

- DIAG-07-1 `GET /api/members/me/income-volatility`에 연결했다(`api/incomeVolatilityApi.js`가 응답을 화면 모양으로 옮긴다). 프론트는 계산하지 않고 서버 값을 표시한다. mock 모드에서는 `diagnosisMockHandlers.js`가 같은 모양으로 응답한다.
- `IncomeVolatilitySection`은 현금흐름 화면(`CashFlowPage`)에 표시한다. 회원·직군 변경과 화면 이탈 시 늦은 응답을 버리고, 로딩·오류(다시 시도)를 표시하며 NULL 소득은 0으로 바꾸지 않는다. 변동계수 12% 초과 강조는 화면 표시 기준이다. 🆕 11/26
- "가장 많이 번 달과 적게 번 달의 차이"는 서버의 성수기·비수기 소득 격차를 표시한다. 최근 12개월 소득 표는 기본 접힘이며 최고·최저·부족 배지를 붙인다. 🆕 11/26
- 소득 부족 달 미리 보기는 가장 가까운 달과 미리 모아 둘 금액을 한 줄로 안내하고, 부족 달별 카드는 최대 4칸으로 표시한다. 부족한 달이 없으면 안내 문구를 표시한다. 🆕 11/26
- 가장 가까운 부족 달: 서버의 `nearestDeficitMonth`는 지난 12개월 중 부족했던 달(과거)이므로, 마지막 입력월 + `monthsUntilNearest`로 앞으로 올 연·월을 계산해 보여 준다. 마지막 입력월(`baseline.months`)을 받지 못하면 "N개월 뒤"만 표시한다.
