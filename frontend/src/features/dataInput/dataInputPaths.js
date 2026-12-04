import { PATHS } from '../../common/config/navigation.js'

// N-05 데이터 입력 화면 경로. 값은 공통 PATHS에 두고 여기서는 가리키기만 한다(직군 선택 경로는 PATHS.SELECT_JOB).
export const DATA_INPUT_PATHS = Object.freeze({
  DATA_INPUT: PATHS.DATA_INPUT,
})

// FP-227 데이터 입력 1단계 [이전]으로 직군 선택에 갈 때 넘기는 표시(location.state.from). 직군 선택 화면은 이때만 직군이 있는 사용자를 머물게 한다.
export const FROM_DATA_INPUT = 'data-input'
// FP-322 N-04-8 마이페이지 [직군 변경하기] → 안내 [확인]으로 직군 선택에 갈 때 넘기는 표시. 지금 직군은 고를 수 없고, 저장·취소하면 마이페이지 내정보로 돌아간다.
export const FROM_MY_PAGE = 'my-page'
// FP-322 마이페이지 계정 관리 [데이터 다시 입력]으로 데이터 입력에 갈 때 넘기는 표시. 저장한 값을 채운 채 1단계부터 연다(점수 산출 단계로 건너뛰지 않는다).
export const FROM_ACCOUNT_MANAGE = 'account-manage'
