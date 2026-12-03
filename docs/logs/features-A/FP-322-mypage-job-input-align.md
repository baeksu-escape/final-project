# FP-322 마이페이지 직군 변경을 직군 선택 페이지로, 내정보 가림 해제(MEM-02) 삭제, 데이터 입력 잠긴 칸 오른쪽 정렬

- **날짜:** 2026-12-03
- **작성자:** 우찬 / Claude Code
- **브랜치:** `feature-A/FP-322-mypage-job-input-align` (develop a5435d19, #235 반영에서 만듦)
- **관련 N-ID:** N-04-1·N-04-2(내 정보·마스킹 해제), N-04-8(직군 변경), N-05-1(직군 선택), N-05(데이터 입력 잠긴 칸)
- **관련 결정:** decisions.md 개인정보 저장 줄(투표 D5 "비밀번호를 다시 확인하면 가림을 해제한다")과 달라짐 — 팀 갱신 필요(아래)

## 무엇을, 왜 바꿨나
- **직군 변경:** 마이페이지 [직군 변경하기]는 카드 안에서 직군을 바로 고르던 방식을 없앴다.
  - 지금 직군과 안내문만 펼치고, [확인]을 누르면 직군 선택 페이지(마이페이지 모드)로 간다.
  - 저장은 기존 MEM-05이고, 저장하면 마이페이지 [내정보]로 돌아와 결과 안내를 보여 준다.
- **잠긴 칸 정렬:** 데이터 입력 잠긴 칸의 '해당 없음'이 왼쪽에 붙던 것을 금액 칸처럼 오른쪽 정렬로 맞췄다. 대상은 대출 "없음"과 카드·신용 "신용 이력이 없어요"로 잠기는 숫자·글자·기간·종류 칸이다.
- **내정보 탭:** 비밀번호 확인 단계와 원래 값 보기([가림 해제]·[숨기기]/[표시])를 없앴다. 이름·휴대폰·이메일은 늘 가린 값만 보인다.
  - 원래 값을 주던 서버 경로 MEM-02도 지웠다(12/03 우찬 결정, 다른 화면은 쓰지 않음).
  - 닉네임·이메일·비밀번호 변경, 직군 변경, 회원 탈퇴(비밀번호 확인 유지)는 그대로다.

## 바뀐 파일
| 파일 | 변경 내용 (1줄) |
|------|-----------------|
| `frontend/src/features/auth/components/JobTypeChangeForm.jsx` | 라디오·저장을 빼고 지금 직군·안내문·[확인](직군 선택 페이지로)·[취소]만 둔다 |
| `frontend/src/features/auth/jobTypeChange.js` (새) | `isMonthlyIncomeJob`·`savedMessage`를 폼에서 옮김. 안내 카드와 마이페이지 결과 안내가 함께 쓴다 |
| `frontend/src/features/dataInput/dataInputPaths.js` | `FROM_MY_PAGE` 표시를 추가했다 |
| `frontend/src/features/dataInput/pages/JobSelectPage.jsx` | 마이페이지 모드를 추가했다(아래). 첫 선택·데이터 입력 [이전] 흐름은 그대로다 |
| `frontend/src/features/auth/pages/MyPage.jsx` | 가림 해제 상태를 뺐다. 직군을 바꾸고 돌아오면 결과 안내를 한 번 만든 뒤 주소 state를 비운다 |
| `frontend/src/features/auth/components/MyProfileTab.jsx` | 비밀번호 잠금 단계를 빼고 바로 MEM-01(가린 값)을 불러온다. 결과 안내를 계정 관리 카드에 넘긴다 |
| `frontend/src/features/auth/components/MyProfileCard.jsx` | [가림 해제]·비밀번호 칸·[숨기기]/[표시]를 뺐다. 가린 값만 보인다 |
| `frontend/src/features/auth/components/AccountManageCard.jsx` | `initialResult`(처음 결과 안내)를 받는다. 직군 안내에는 `onCancel`만 넘긴다 |
| `frontend/src/features/auth/components/ProfileUnlockCard.jsx` | 삭제(쓰는 곳 없음) |
| `frontend/src/features/auth/api/myPageApi.js`, `mocks/myPageMockHandlers.js` | MEM-02 경로·함수·mock 처리를 지웠다 |
| `frontend/src/features/dataInput/dataInput.css` | 데이터 입력 화면의 잠긴(disabled) TextInput·Select를 오른쪽 정렬하는 규칙 1개(12/03 우찬 허락) |
| `backend/.../user/controller/MyPageController.java` | `POST /api/members/me/profile/unmask`를 지웠다 |
| `backend/.../user/service/MyPageService.java` | `unmask()`와 그것만 쓰던 `formatPhone()`을 지웠다 |
| `backend/.../user/dto/MyPageDtos.java` | `UnmaskedProfile`·`UnmaskedResponse`·`Unmask`를 지웠다 |
| 시험 `SocialAndMyPageServiceTest`·`UserApiContractTest` | 가림 해제 시험을 "원래 값 없음·경로 없음" 시험으로 바꿨다 |
| `docs/spec/api/api_definition.md`·`api_spec_a.md` | MEM-02 행에 삭제 표시, `INVALID_PASSWORD` 설명, 「최근 변경」 한 줄(두 문서 같은 문장) |
| `docs/ai/features.md` | N-04-1·N-04-2·N-04-8에 ⚠️ 구현 현황 한 줄씩 |

직군 선택 페이지의 마이페이지 모드(`state.from === FROM_MY_PAGE`):
- 지금 직군 칸은 고를 수 없고(비활성, "· 지금 직군"), 처음 선택은 비어 있다.
- 여정 단계 표시를 빼고 제목 "직군 변경", 안내 "지금 직군은 고를 수 없어요. 바꿀 직군을 골라 주세요.", 버튼 [변경하기]·[취소]를 둔다.
- 저장하면 이전 직군 임시저장본을 지우고 로그인 상태 직군을 바꾼 뒤 `/mypage?tab=profile`로 간다. 결과 안내는 기존 문구 그대로다.
- [취소]는 아무것도 바꾸지 않고 같은 곳으로 간다.

## DB·API 변경
- DB: 없음
- API:
  - **삭제:** MEM-02 `POST /api/members/me/profile/unmask`(요청 `{ password }`, 응답 원래 이름·휴대폰·이메일). 이제 원래 값을 응답으로 주는 마이페이지 경로는 없다.
  - MEM-01 `GET /api/members/me/profile`은 그대로다(가린 값만).
  - MEM-05(직군 저장)·MEM-07(탈퇴, 비밀번호 확인)도 그대로다.
- 영향을 받는 기능·팀원: 프론트에서 MEM-02를 쓰던 곳은 마이페이지 내정보뿐이었다(저장소 검색으로 확인). 다른 팀 화면 영향 없음.

## 확인
- 확인함:
  - **백엔드 전체:** `.\mvnw -s target\empty-settings.xml test "-Davenue.auth.email.mode=LOG"` → 845건 통과.
  - **백엔드 관련 시험:** `SocialAndMyPageServiceTest` 19, `WithdrawalServiceTest` 12, `SecurityConfigTest` 15, `UserApiContractTest` 19 통과.
    - 새 시험: MEM-01 응답에 원래 이름·휴대폰·이메일이 없다. 서비스에 `unmask`가 없다. `POST /profile/unmask`는 404/405이고 profile을 싣지 않는다.
  - **프론트:** `npm run lint` 오류 0, `npm run build` 성공. 프론트 시험 러너는 없다(package.json에 test 없음).
  - **헤드리스 mock 화면(데모 계정은 브라우저 메모리에서만)**
    - 내정보: 비밀번호 칸 0개, [가림 해제]·[표시]·[숨기기] 없음. 이름 "데******자"·휴대폰 "010-****-0001"·이메일 "em******@example.com"이 보인다. 탭을 오가도 묻지 않는다.
    - 직군 변경:
      - 카드에는 라디오 0개, 안내문과 [확인]·[취소]가 있다.
      - 카드 [취소]는 접히기만 한다.
      - [확인]을 누르면 `/select-job`("직군 변경", 여정 표시 없음, 급여소득자 "· 지금 직군" 비활성)으로 간다.
      - 프리랜서로 [변경하기]하면 `/mypage?tab=profile`로 돌아온다. 직군 "프리랜서", 결과 안내 "직군을 프리랜서(으)로 바꿨습니다. 데이터 입력에서 최근 12개월 소득을 입력해 주세요."가 나오고, 주소 state는 비워졌다.
      - 페이지 [취소]는 직군이 그대로이고 안내도 없다.
    - 첫 직군 선택(`newbie`): 로그인하면 `/select-job`이고 "직군 선택"·여정 표시·비활성 칸 0개다. 저장하면 `/data-input`으로 간다(지금과 같음).
    - 잠긴 칸: 대출 "보유한 대출이 없습니다."·"신용 이력이 없어요"를 켜면 '해당 없음' 12칸 모두 계산된 text-align이 right다.
      - Select 2칸은 text-align-last도 right다.
      - TextInput 5칸과 MoneyInput 5칸도 right다.
      - 라이트·다크 모두 같고, 글자색은 테마 색(라이트 rgb(25,31,40), 다크 rgb(242,244,246))이다.
- 확인 못 함:
  - 실제 서버·Oracle DB로 화면을 보지 않았다(mock + 백엔드 단위·컨텍스트 시험).
  - 할부·정기결제 섹션의 "없음" 잠금은 이번 mock 흐름(급여소득자)에서 체크 칸이 보이지 않아 따로 보지 않았다. 같은 `LockedRows`·같은 CSS 규칙이다.

## 다음 사람이 알아야 할 것
- **팀 결정 필요:** decisions.md 개인정보 저장 줄은 아직 "비밀번호를 다시 확인하면 가림을 해제한다(투표 D5)"이다. 이번에 가림 해제를 없앴으므로 팀이 그 줄을 갱신해야 한다(AI는 decisions.md를 고치지 않음).
- `auth.css`의 `my-profile-card__unmask*`·`job-type-form__options`·`job-type-form__option` 규칙은 이제 쓰지 않는다. CSS는 프론트 담당 영역이라 지우지 않았다.
- 직군 변경 결과 안내 문구는 `features/auth/jobTypeChange.js` 한 곳에 있다.

## 검수
> 검수 담당: 문서 담당자 · 형상 관리자 · 조장 (`README.md` 참고)

| 이름 | 역할 | 날짜 | 의견 |
|------|------|------|------|
| | | | |
