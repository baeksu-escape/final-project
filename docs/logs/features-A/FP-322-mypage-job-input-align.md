# FP-322 마이페이지 직군 변경은 [점수 산출하기] 때 확정, 내정보 비밀번호 확인 제거·[표시]/[숨기기](MEM-02 본인만), 데이터 입력 잠긴 칸 오른쪽 정렬

- **날짜:** 2026-12-03
- **작성자:** 우찬 / Claude Code
- **브랜치:** `feature-A/FP-322-mypage-job-input-align` (develop a5435d19, #235 반영에서 만듦)
- **관련 N-ID:** N-04-1·N-04-2(내 정보·마스킹 해제), N-04-8(직군 변경), N-05-1(직군 선택), N-05·N-05-8(데이터 입력·점수 산출), N-12-2(점수 산출)
- **관련 결정:** decisions.md 개인정보 저장 줄(투표 D5)·직군 선택·변경 줄을 이번 구현에 맞춰 고침(12/03 검수 반영, 아래)
- **사용자 결정(12/03):** 산출 불가(NOT_SCORABLE)면 직군 변경을 확정하지 않는다. ProfileUnlockCard(내정보 비밀번호 잠금 카드)는 삭제를 유지한다.
- **사용자 결정(12/03 후속):** MEM-05는 첫 선택과 입력 저장 전 다시 고르기(데이터 입력 1단계 [이전])만 받고, 입력을 저장했거나 평가가 있으면 거절한다.

## 무엇을, 왜 바꿨나
- **직군 변경:** [직군 변경하기] → 안내 [확인] → 직군 선택(마이페이지 모드) → 새 직군 데이터 입력 → [저장하기] → [점수 산출하기]를 마쳐야 직군이 바뀐다.
  - 입력 행(`USER_INCOME_MONTH`·`USER_LOAN`·`USER_ASSET_SNAPSHOT`·`USER_EXPENSE`·카드·신용)은 직군 구분 없이 **회원 + 기준월** 키이고, 기간은 `APP_USER` 한 칸이다. 그래서 새 직군 값을 미리 INP-02로 저장하면 같은 기준월의 기존 입력을 덮어쓴다(지금 INP-02는 요청 직군 ≠ DB 직군이면 400이라 저장 자체도 안 된다).
  - 막는 방법(DB 변경 없음): 새 직군 입력은 확정 전까지 브라우저(이 탭의 임시저장)에만 둔다. [저장하기]는 서버에 보내지 않고 보관만 한다. [점수 산출하기]에서 새 API MEM-09가 한 트랜잭션으로 직군 변경 → 입력 저장(INP-02 검사·저장 그대로) → 점수 산출(RPT-01 그대로)을 하고, SCORED가 아니거나 오류면 모두 되돌린다.
  - 중간에 [취소]·[변경 취소]·메뉴 이동·새로고침하면 서버에는 아무것도 가지 않았으므로 직군·입력값·점수가 그대로다.
  - 점수는 저장한 기준월 중 가장 최근 달로 계산되므로, 새 입력 기준월이 그보다 앞이면 화면·서버 모두 막는다(옛 직군 입력으로 계산되지 않게). 변경 모드는 그 달부터 시작한다.
- **내정보 탭:** 비밀번호 확인 단계를 없앴다. 이름·휴대폰·이메일은 가린 값(MEM-01)부터 보이고, [표시]를 누를 때만 MEM-02로 원래 값을 받아 보여 준다. [숨기기]는 받은 값을 버린다. 탭을 오가면 다시 가린 값이다.
  - MEM-02는 경로·메서드(`POST /api/members/me/profile/unmask`)는 그대로 두고 비밀번호 확인을 뺐다. 요청 본문이 없고, 토큰의 본인 값만 준다(비로그인 401·관리자 403은 보안 설정).
- **잠긴 칸 정렬:** 데이터 입력 잠긴 칸의 '해당 없음'을 금액 칸처럼 오른쪽 정렬(dataInput.css 규칙 1개, 12/03 우찬 허락).

### 12/03 후속
- **MEM-05 잠금:** 예전 직군 변경 API(MEM-05)가 입력을 저장한 회원의 직군 변경도 받던 것을 막았다. 입력을 저장했거나(`USER_ASSET_SNAPSHOT` 기준월이 있음) 평가가 있으면 409 `JOB_TYPE_LOCKED` "입력을 저장한 뒤에는 마이페이지 [직군 변경하기]에서 바꿔 주세요." — FP-227 때 쓰던 코드를 다시 쓴다(새 코드 없음). 직군 변경은 MEM-09로만 된다. 첫 선택·저장 전 다시 고르기는 그대로다.
- **임시 보관본 정리:** 바꾸려던 직군의 브라우저 보관본이 남던 경우를 막았다. [변경 취소]·직군 선택(마이페이지 모드) [취소]는 지금 직군을 뺀 직군의 보관본을, 확정(SCORED)은 이 회원의 보관본을 모두 지운다(예전에 메뉴로 나가 남은 다른 직군 보관본 포함). 직접 로그아웃·탈퇴는 원래대로 `clearSessionDrafts()`가 모두 지운다.
- **직군 변경 페이지 안내 간격:** 마이페이지 모드 안내 두 줄을 `job-select-page__intro`로 묶어 줄 사이를 18px → 4px(`--sp-1`)로 줄였다. 가입 모드는 그대로(18px).
- **선택 칸 정렬:** 데이터 입력의 선택 칸(대출 종류·고정/변동 등)을 평소('선택하세요'·고른 값)에도 오른쪽 정렬한다. 공통 `finForm.css`의 왼쪽 정렬을 `dataInput.css`에서 이 화면에만 덮는다(공통 CSS는 그대로).

### 12/03 검수 반영
- **MEM-09 재전송 판별:** 이미 쓰인 requestId를 같은 회원 것이면 무조건 "재전송"으로 보고 처음 결과를 주던 것을 고쳤다. 일반 산출(RPT-01) 번호로 MEM-09를 부르면 직군·입력은 그대로인데 화면만 바뀐 것으로 갱신되기 때문이다.
  - 판별(DB 변경·새 SQL 없음, 기존 `selectByRequestId`·`selectHistory`): 그 평가가 ① 이 회원 것 ② SCORED(MEM-09는 SCORED만 커밋) ③ 평가 직군 = 요청 직군 = 지금 직군 ④ 진단 내역에서 바로 앞(더 오래된) 평가가 없거나 직군이 다름(직군을 바꾼 첫 평가) — 모두 맞을 때만 처음 결과.
  - 아니면 409 `REQUEST_ID_CONFLICT` "이미 쓰인 요청 번호입니다."(RPT-01이 다른 회원 번호에 쓰는 코드·문구, 화면은 새 requestId를 만들고 "다시 시도해 주세요.").
  - 한계: 이전 평가가 없는 회원의 첫 일반 산출 번호를 지금 직군과 같은 직군으로 보내면 처음 결과가 간다(직군이 이미 같아 화면·서버가 어긋나지 않음). 11/28~12/03 MEM-05로 바꾼 뒤 낸 첫 일반 산출도 같은 모양이다.
- **직군 변경 중 대안 데이터 읽기 전용:** 6단계에서 동의·불러오기·다시 불러오기·연결 해제·전체 선택·줄 고르기·실패 항목 다시 시도를 모두 막고(핸들러도 막음) 지금 연결 상태(동의함/동의 전·동의일·연동 완료·표·[보기])만 보인다. 안내 "직군 변경 중에는 대안 데이터를 바꿀 수 없습니다. 변경을 마친 뒤 데이터 입력에서 바꿔 주세요." — 다 불러오지 않았으면 "대안 데이터를 모두 불러와야 점수를 산출할 수 있으니, [변경 취소]한 뒤 데이터 입력에서 먼저 불러와 주세요."를 덧붙인다. 평소 모드는 그대로다.
  - 산출이 막히는 경우: 서버 `ScoreCalculationService.isComplete`·화면 `isInputComplete` 모두 대안 데이터 5종이 있어야 한다. [직군 변경하기]는 직군이 있는 회원 누구나 들어올 수 있어, 대안 데이터를 다 불러오지 않은 회원(저장한 입력이 없는 회원 포함)은 변경 모드에서 확정할 수 없다(7단계 버튼 꺼짐, 남은 항목 "5종 중 N종 불러옴").
- **[데이터 다시 입력]:** 마이페이지 계정 관리에서 누르면 저장한 값을 채운 채 1단계(기준월·월별 소득)부터 연다(`FROM_ACCOUNT_MANAGE`). 메뉴로 들어가면 지금처럼 마친 단계로 간다.
- **decisions.md:** 개인정보 저장 줄(D5, [표시]는 본인에게 비밀번호 없이)·직군 선택·변경 줄(MEM-09 확정, 산출 불가면 되돌림)을 12/03 FP-322로 고쳤다.

## 바뀐 파일
| 파일 | 변경 내용 (1줄) |
|------|-----------------|
| `backend/.../user/service/JobChangeService.java` (새) | MEM-09 직군 변경 확정 — 한 트랜잭션(TransactionTemplate)으로 직군 변경·입력 저장·산출, SCORED만 커밋, 커밋 뒤 SYSTEM_LOG |
| `backend/.../user/controller/MyPageController.java` | MEM-02 되살림(본문 없음), `POST /job-change`(MEM-09) 추가 |
| `backend/.../user/service/MyPageService.java` | `unmask(userId)`(비밀번호 확인 없음)·`formatPhone` 되살림 |
| `backend/.../user/dto/MyPageDtos.java` | `UnmaskedProfile`·`UnmaskedResponse` 되살림, `JobChange` 추가. 요청 DTO `Unmask(password)`는 쓰지 않아 되살리지 않음 |
| 시험 `JobChangeServiceTest`(새)·`SocialAndMyPageServiceTest`·`UserApiContractTest` | 확정·되돌림·검사 순서, MEM-02 본인만(401·403), MEM-09 계약 |
| `frontend/src/features/dataInput/pages/DataInputPage.jsx` | 직군 변경 모드(state.from = FROM_MY_PAGE, state.jobType) — 새 직군 섹션·빈 값, [저장하기]는 보관, [점수 산출하기]는 MEM-09, [변경 취소] |
| `frontend/src/features/dataInput/pages/JobSelectPage.jsx` | 마이페이지 모드는 저장하지 않고 [다음]으로 데이터 입력(변경 모드)에 넘긴다. 첫 선택·데이터 입력 [이전] 흐름은 develop과 같다 |
| `frontend/src/features/dataInput/api/dataInputApi.js` | `JOB_CHANGE` 경로·`requestJobChangeScore` |
| `frontend/src/features/dataInput/mocks/dataInputMockHandlers.js` | MEM-09 mock(서버와 같은 규칙), PUT·산출의 검사·저장·기록을 작은 함수로 나눔 |
| `frontend/src/features/dataInput/dataInputPaths.js` | `FROM_MY_PAGE` |
| `frontend/src/features/auth/components/JobTypeChangeForm.jsx` | 라디오·저장을 빼고 지금 직군·새 흐름 안내문·[확인]·[취소] |
| `frontend/src/features/auth/components/MyProfileCard.jsx` | 비밀번호 칸 없이 [표시](MEM-02 요청)/[숨기기] |
| `frontend/src/features/auth/components/MyProfileTab.jsx` | 비밀번호 잠금 단계 제거, 계정 정보 저장 뒤 카드를 새로 그림(key) |
| `frontend/src/features/auth/pages/MyPage.jsx` | 잠금·원래 값 상태 제거 |
| `frontend/src/features/auth/components/AccountManageCard.jsx` | 직군 안내에 `onCancel`만 넘김 |
| `frontend/src/features/auth/components/ProfileUnlockCard.jsx` | 삭제(비밀번호 잠금 카드, 쓰는 곳 없음 — 12/03 사용자 결정) |
| `frontend/src/features/auth/api/myPageApi.js`, `mocks/myPageMockHandlers.js` | `requestUnmaskProfile()` 본문 없음, mock도 비밀번호 확인 없음 |
| `frontend/src/features/dataInput/dataInput.css` | 잠긴(disabled) TextInput·Select 오른쪽 정렬 규칙 1개 |
| `docs/spec/api/api_definition.md`·`api_spec_a.md` | MEM-02 설명, MEM-09 행, MEM-05·오류 코드 표(두 문서 같은 문장) |
| `docs/ai/features.md` | N-04-1·N-04-2·N-04-8 ⚠️ 구현 현황 한 줄씩(CRLF 유지) |
| (후속) `MyPageService.java`·`MyPageController.java` | MEM-05 저장한 회원의 변경은 409 `JOB_TYPE_LOCKED`(`FinancialInputMapper` 주입, 주석) |
| (후속) 시험 `SocialAndMyPageServiceTest`·`JobTypeChangeApiTest` | 저장·평가가 있으면 409 `JOB_TYPE_LOCKED`, 저장 전 다시 고르기 200 |
| (후속) `dataInputMockHandlers.js` | MEM-05 mock도 같은 잠금 |
| (후속) `utils/inputDraft.js`·`DataInputPage.jsx`·`JobSelectPage.jsx` | `clearOtherDrafts` 추가, 취소·확정 때 보관본 정리, 마이페이지 모드 안내 묶음 |
| (후속) `dataInput.css` | `job-select-page__intro` 간격, 선택 칸 평소에도 오른쪽 정렬 |
| (후속) API 문서 두 곳·`features.md` | MEM-05 행·`JOB_TYPE_LOCKED` 다시 사용, N-04-8·N-05-1 |
| (검수) `JobChangeService.java` | 이미 쓰인 requestId는 직군 변경 재전송일 때만 처음 결과, 아니면 409 `REQUEST_ID_CONFLICT`(`isJobChangeResend`) |
| (검수) 시험 `JobChangeServiceTest` | 재전송 처음 결과 2건(앞 평가 다른 직군·평가 하나뿐), 일반 산출 번호(바꾸기 전·뒤)·NOT_SCORABLE·다른 회원 409 |
| (검수) `dataInputMockHandlers.js` | MEM-09 mock도 직군 변경으로 남은 번호·같은 직군일 때만 처음 결과 |
| (검수) `components/AltDataImport.jsx` | `lockedMessage` prop — 안내(공통 `Notice`)와 읽기 전용 |
| (검수) `pages/DataInputPage.jsx` | 직군 변경 모드에 `lockedMessage` 넘김, `FROM_ACCOUNT_MANAGE`면 1단계부터 |
| (검수) `dataInputPaths.js`·`auth/components/AccountManageCard.jsx` | `FROM_ACCOUNT_MANAGE` 추가, [데이터 다시 입력]이 넘김 |
| (검수) `docs/ai/decisions.md`(CRLF 유지)·API 문서 두 곳·`features.md` | 두 줄 갱신, MEM-09 재전송 규칙, N-04-3·N-04-8 |

## DB·API 변경
- DB: 없음(컬럼·테이블 추가 없이 브라우저 보관 + 한 트랜잭션으로 해결)
- API:
  - **추가:** MEM-09 `POST /api/members/me/job-change` `{ requestId, jobType, input }` → RPT-01과 같은 응답. 400 `INVALID_INPUT`(칸별·`baseMonth`)·`SAME_JOB_TYPE`, 409 `JOB_TYPE_ALREADY_SELECTED`·`INPUT_INCOMPLETE`·`REQUEST_ID_CONFLICT`. 같은 requestId 재전송은 처음 결과.
  - **변경:** MEM-02 `POST /api/members/me/profile/unmask` — 요청 `{ password }` 없앰, 본인 원래 값만. `INVALID_PASSWORD`는 MEM-02에서 더 나오지 않는다.
  - **변경(후속):** MEM-05 `PATCH /api/members/me/job-type` — 입력을 저장했거나 평가가 있으면 409 `JOB_TYPE_LOCKED`(다시 사용). 경로·요청·응답 모양은 그대로다.
  - **변경(검수):** MEM-09 — 이미 쓰인 requestId는 직군 변경 재전송일 때만 처음 결과, 일반 산출·다른 회원·다른 직군 번호는 409 `REQUEST_ID_CONFLICT`. 경로·요청·응답 모양은 그대로다.
  - MEM-01(가린 값)·MEM-07(탈퇴, 비밀번호 확인)·INP-02·RPT-01은 그대로다.
- 영향을 받는 기능·팀원: B팀 RPT-01(ScoreCalculationService)은 고치지 않고 MEM-09가 같은 트랜잭션 안에서 부른다. 산출 불가면 ASSESSMENT 행도 남지 않는다(직군 변경 때만).

## 확인
- 확인함:
  - **백엔드 전체:** `.\mvnw -s target\empty-settings.xml test "-Davenue.auth.email.mode=LOG"` → 855건 통과(새 시험 10건 포함).
    - `JobChangeServiceTest` 8: 직군→저장→산출 순서·커밋 뒤 로그, NOT_SCORABLE이면 rollback-only·로그 없음, 저장 오류면 rollback·산출 안 함, 같은/틀린 직군 400, 기준월이 앞이면 400(`baseMonth`), 그사이 바뀜 409, 같은 requestId는 처음 결과.
    - `SocialAndMyPageServiceTest`: MEM-02는 비밀번호 없이 본인 원래 값, MEM-01은 가린 값만, 없는 회원 401.
    - `UserApiContractTest`: MEM-02 본인(토큰 7번)만·본문의 다른 번호 무시, 비로그인 401, 관리자 403. MEM-09 본인 200, 비로그인 401.
  - **프론트:** `npm run lint` 오류 0, `npm run build` 성공. 프론트 시험 러너는 없다.
  - **헤드리스 mock(데모 계정은 브라우저 메모리에서만)**
    - 내정보: 비밀번호 칸 0개, 처음 가린 값 → [표시] 원래 값("데모 급여소득자"·"010-0000-0001"·"employee@example.com") → [숨기기] 가린 값. 탭을 오가면 가린 값·[표시]로 시작.
    - 직군 변경 확정: 급여소득자 입력 저장·대안 데이터 불러오기 → [직군 변경하기] → [확인] → 프리랜서 [다음] → "직군: 급여소득자 → 프리랜서 (변경 중)", 빈 값·12개월 소득 → [저장하기] "입력을 보관했습니다…" → [점수 산출하기] → `/report`. 마이페이지 직군 "프리랜서", 진단 내역 맨 위 "프리랜서 718 731", 데이터 입력 "직군: 프리랜서"·새 저장 시각, 한눈에에 새 점수 731점.
    - 중간 이탈: 7단계까지 간 뒤 메뉴로 나가면 마이페이지 직군·데이터 입력(직군·마지막 저장 시각·단계)이 이탈 전과 같다. 다시 들어가면 "저장하지 않은 입력을 이어서 보여 줍니다".
    - 산출 불가(mock MODEL_ERROR): "…직군은 바뀌지 않았습니다." 안내, 직군·진단 내역·데이터 입력 그대로.
    - 새로고침: 변경 모드·임시저장본으로 이어지고 직군은 그대로. [변경 취소]는 바꿀 직군 임시저장본을 지우고 마이페이지 내정보로(직군 그대로).
    - 직군 선택 페이지: 급여소득자 "· 지금 직군" 비활성, [취소]는 아무것도 바꾸지 않음, 데이터 입력 1단계 [이전]은 고른 직군을 유지한 채 돌아옴.
    - 첫 직군 선택(`newbie`): "직군 선택"·여정 표시·비활성 0개, 저장하면 `/data-input`(지금과 같음).
    - 잠긴 칸: '해당 없음' 12칸(선택 2·글자 5·금액 5) 모두 라이트·다크 오른쪽 정렬.
- 확인함(12/03 후속):
  - **백엔드 전체:** 857건 통과(실패 0). `SocialAndMyPageServiceTest` 저장한 월·평가만 있어도 409 `JOB_TYPE_LOCKED`·같은 직군은 400 먼저·저장 전 다시 고르기는 로그 남김, `JobTypeChangeApiTest` 저장한 회원 409·저장 전 200.
  - **프론트:** lint 오류 0, build 성공.
  - **헤드리스 mock:** 저장·점수 있는 회원(`employee`)의 MEM-05는 409 `JOB_TYPE_LOCKED`·직군 그대로. `newbie` 첫 선택 → 1단계 [이전] → 프리랜서로 다시 고르기 성공 → 입력 저장 뒤 MEM-05는 409.
    보관본(`avenue:draft:dataInput:*`): 메뉴로 나가면 남음 → [변경 취소] 뒤 0개, 직군 선택 [취소] 뒤 0개, 다른 직군 보관본이 남은 채 확정 뒤 0개(`/report`), 직접 로그아웃 뒤 0개.
    직군 변경 페이지 안내 두 줄 사이 4px(가입 모드 18px 그대로). 선택 칸 2개('선택하세요'·'신용대출'·잠긴 '해당 없음') 라이트·다크 모두 `text-align: right`.
- 확인함(12/03 검수 반영):
  - **백엔드 전체:** 859건 통과(실패 0, 새 시험 2건). `JobChangeServiceTest` 10건.
  - **프론트:** lint 오류 0, build 성공.
  - **헤드리스 mock:**
    - 재전송: `employee` 일반 산출 A → A로 MEM-09는 409 `REQUEST_ID_CONFLICT`. 직군 변경 확정 B(`/report`) → B 재전송은 처음 결과(SCORED, 같은 번호), B를 다른 직군으로는 409. 바꾼 뒤 일반 산출 C → C로 MEM-09는 409. 직군 프리랜서.
    - 대안 데이터: 변경 모드 6단계 안내 표시, 켜진 버튼은 [보기] 5개뿐(17개 꺼짐), 동의함 5·연동 완료 5 그대로. 대안 데이터 없는 회원(`newbie`)은 덧붙인 안내까지 보이고 7단계 [점수 산출하기] 꺼짐·남은 항목 "5종 중 0종 불러옴". 평소 모드 6단계는 안내 없이 [전체 선택]·[다시 불러오기]·[연결 해제] 등 지금처럼 켜짐.
    - [데이터 다시 입력]: 메뉴로 들어가면 7 / 7(그대로), [데이터 다시 입력]은 1 / 7·"최근 소득과 일해 온 기간을 알려 주세요"·기준월 2026-12·월급 2,000,000·재직 3년.
    - 가입 첫 선택(`newbie`) → 1단계 [이전] → 다시 고르기 그대로.
- 확인 못 함:
  - 실제 서버·Oracle DB로 화면을 보지 않았다(mock + 백엔드 단위·컨텍스트 시험). 실제 트랜잭션 되돌림은 단위 시험에서 rollback-only 표시로만 확인했다.
  - 새로고침 뒤 서버 상태는 mock이 메모리라 비교하지 못했다(변경 모드는 [점수 산출하기] 전에는 서버에 요청을 보내지 않는다).

## 다음 사람이 알아야 할 것
- ~~decisions.md 개인정보 저장 줄·직군 변경 줄 팀 갱신 필요~~ → 12/03 검수 반영에서 두 줄을 고쳤다. D-27 칸의 11/28 FP-298 기록(저장 뒤에도 변경, 입력·평가 유지)은 지난 기록이라 그대로 두었다.
- ~~직군 변경 모드의 6단계는 서버에 바로 반영된다~~ → 12/03 검수 반영에서 읽기 전용으로 막았다. 대안 데이터를 다 불러오지 않은 회원은 변경 모드에서 확정할 수 없으니 평소 데이터 입력에서 먼저 불러와야 한다(저장한 입력이 없는 회원은 데이터 입력 1단계 [이전]으로 직군을 바로 바꿀 수 있다). 진입 자체를 막을지는 팀 결정.
- ~~MEM-05는 서버가 지금도 저장한 회원의 직군 변경을 받는다~~ → 12/03 후속에서 409 `JOB_TYPE_LOCKED`로 막았다.
- 메뉴로 나가거나 새로고침하면 바꾸려던 직군의 보관본은 남는다(새로고침 뒤 이어서 쓰려고). 탭을 닫거나 직접 로그아웃하면 사라진다. 세션 만료(401)로 나간 경우는 원래 규칙대로 남긴다.
- `auth.css`의 `job-type-form__options`·`job-type-form__option` 규칙은 이제 쓰지 않는다(CSS 담당 영역이라 그대로 둠). `my-profile-card__unmask-form`·`__unmask-submit`·`__unmask-cancel`도 비밀번호 칸이 없어 쓰지 않는다.

## 검수
> 검수 담당: 문서 담당자 · 형상 관리자 · 조장 (`README.md` 참고)

| 이름 | 역할 | 날짜 | 의견 |
|------|------|------|------|
| | | | |
