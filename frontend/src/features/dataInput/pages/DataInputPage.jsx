import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../../../common/auth/useAuth.js'
import { JOB_TYPE_LABELS } from '../../../common/config/jobTypes.js'
import { PATHS } from '../../../common/config/navigation.js'
import { Button, JourneySteps, Notice } from '../../../common/components/index.js'
import { GRADE_STATUS, getNotScorableMessage } from '../../../common/config/scoreStatus.js'
import { fetchFinancialInput, requestJobChangeScore, requestScoreCalculation, saveFinancialInput } from '../api/dataInputApi.js'
import AltDataImport from '../components/AltDataImport.jsx'
import FieldControl from '../components/FieldControl.jsx'
import InputStatus from '../components/InputStatus.jsx'
import SectionFields from '../components/SectionFields.jsx'
import SectionList from '../components/SectionList.jsx'
import { areInputSectionsComplete, getAltDataItem, getMissingItems, isInputComplete } from '../config/completionItems.js'
import { BASE_MONTH_FIELD, getSectionsForJob } from '../config/inputSections.js'
import {
  ALT_DATA_STEP,
  INPUT_STEPS,
  LAST_INPUT_STEP,
  SCORE_STEP,
  SCORE_STEP_TITLE,
  canJumpToStep,
  getStepDoneList,
  getStepIndexOfErrorKey,
  getStepTitle,
} from '../config/inputSteps.js'
import { FROM_ACCOUNT_MANAGE, FROM_DATA_INPUT, FROM_MY_PAGE } from '../dataInputPaths.js'
import { clearDraft, clearOtherDrafts, loadDraft, saveDraft } from '../utils/inputDraft.js'
import { buildPayload, createEmptyValues, getSectionStatus, toValues, withFixedMonthRows, withMinimumRows } from '../utils/inputValues.js'
import { createRequestId } from '../utils/requestId.js'
import { monthRule } from '../validation/inputRules.js'
import { errorKeyOf, getInputNotices, validateFinancialInput } from '../validation/inputValidation.js'
import { SCORE_ERROR_CODES, fromServerFieldErrors } from '../validation/serverErrors.js'
import '../dataInput.css'

// N-05-8 같은 requestId로 다시 보내도 되는 실패인지 본다 — 서버에 연결하지 못함(0)·시간 초과(408·504)·서버 오류(5xx).
// 이때는 서버가 요청을 처리했는지 모르므로 같은 값을 다시 보내 서버가 한 번만 계산하게 한다.
function isRetryableFailure(error) {
  return error?.status === 0 || error?.status === 408 || error?.status >= 500
}

// 입력값을 비교용 문자열로 바꾼다 — 줄마다 화면에서 붙인 id는 뺀다.
function toComparable(values) {
  return JSON.stringify(values, (key, value) => (key === 'id' ? undefined : value))
}

// FP-322 처음 입력값 — 직군 변경 모드에서는 저장한 가장 최근 기준월(latestMonth)보다 앞 달로 바꿀 수 없으므로,
// 그 달이 기본 기준월보다 늦으면 그 달부터 시작한다. latestMonth가 없으면 기존 빈 값과 같다.
function createStartValues(sections, latestMonth) {
  const empty = createEmptyValues(sections)
  return latestMonth && latestMonth > empty.baseMonth ? createEmptyValues(sections, latestMonth) : empty
}

// FP-322 직군 변경 모드에서 [변경 취소]·확정 뒤 돌아갈 마이페이지 내정보 주소.
const MY_PAGE_PROFILE = `${PATHS.MY_PAGE}?tab=profile`

// 기준월 'YYYY-MM'을 '2026년 11월'처럼 보여 준다.
function formatBaseMonth(baseMonth) {
  const [year, month] = String(baseMonth).split('-')
  return `${year}년 ${Number(month)}월`
}

// N-05 데이터 입력 화면 —내 직군의 소득 섹션과 공통 섹션(부채·자산·월 고정 지출·할부·정기결제)을 설정대로 그리고,
// 기준월과 함께 저장한 뒤 입력 완료 현황을 보여 준다. 대안 데이터는 모의 연동으로 따로 불러온다.
// FP-227 카드를 7단계(config/inputSteps.js)로 나눠 [이전]/[다음]으로 넘기고, 입력값은 브라우저에 임시저장한다(utils/inputDraft.js).
// 5단계의 [저장하기]에서 서버에 저장하고, 6단계에서 대안 데이터를 불러오고, 7단계에서 점수를 산출한다.
// FP-260 10차 7단계 [이 단계로]로 들어온 입력 단계는 [저장하고 7단계로]로, 7단계는 "저장하지 않은 변경" 안내의 [저장하기]로 그 자리에서 저장한다.
// 입력 완료 현황은 develop 화면처럼 모든 단계에서 오른쪽 열 같은 자리에 둔다(왼쪽 열 내용만 단계마다 바뀐다).
// FP-86: 잘못된 값은 입력 즉시, 빈 필수 칸은 그 단계에서 [다음]을 시도한 뒤부터 칸 옆에 오류를 보여 주고, 오류가 있으면 [다음] 버튼을 막는다.
// FP-322 N-04-8 직군 변경 모드 — 마이페이지 → 직군 선택에서 다른 직군을 고르고 왔을 때(state.from === FROM_MY_PAGE, state.jobType).
// 새 직군의 섹션으로 빈 값부터 입력받는다. 입력값은 브라우저 임시저장에만 두고 [저장하기]도 서버에 저장하지 않는다(입력 행은 직군 구분 없이 회원+기준월이라
// 미리 저장하면 기존 입력을 덮어쓴다). [점수 산출하기]에서 MEM-09가 직군 변경·입력 저장·산출을 한 번에 하고, SCORED일 때만 바뀐다.
// 그 전에 나가거나 새로고침·[변경 취소]하면 서버의 직군·입력·점수는 그대로다.
// FP-322 직군 변경 모드의 6단계 대안 데이터는 읽기 전용이다(동의·불러오기·연결 해제는 서버에 바로 반영되므로 확정 전에는 막는다).
// FP-322 마이페이지 [데이터 다시 입력](state.from === FROM_ACCOUNT_MANAGE)으로 오면 저장한 값을 채운 채 1단계부터 연다.
export default function DataInputPage() {
  const { user, updateUser } = useAuth()
  const location = useLocation()
  const navigate = useNavigate()
  const changeTarget = location.state?.from === FROM_MY_PAGE ? location.state.jobType : null
  const jobChange = changeTarget && changeTarget !== user.jobType && JOB_TYPE_LABELS[changeTarget] ? changeTarget : null
  // 화면이 입력받는 직군 — 직군 변경 모드면 바꿀 직군, 아니면 지금 직군.
  const jobType = jobChange ?? user.jobType
  const startAtFirstStep = !jobChange && location.state?.from === FROM_ACCOUNT_MANAGE
  const sections = useMemo(() => getSectionsForJob(jobType), [jobType])

  const [values, setRawValues] = useState(() => withMinimumRows(createEmptyValues(sections), sections))
  // FP-227 화면 값은 늘 이 함수로 바꾼다 — 처음 값·서버 저장본·임시저장본·[삭제]·체크 해제가 모두 withMinimumRows를 지나,
  // "보유한 대출이 없습니다."를 체크하지 않았으면 대출 줄이 최소 1개 남는다. 값 또는 (이전 값 => 새 값) 함수를 받는다.
  const setValues = useCallback(
    (next) => setRawValues((prev) => withMinimumRows(typeof next === 'function' ? next(prev) : next, sections)),
    [sections],
  )
  const [loading, setLoading] = useState(true)
  // 6단계 정보 제공 동의 창이 열려 있으면 [다음]을 막는다.
  const [altConsentOpen, setAltConsentOpen] = useState(false)
  const [loadError, setLoadError] = useState('')
  const [status, setStatus] = useState(null)
  const [savedAt, setSavedAt] = useState(null)
  // 서버에 저장된 입력(없으면 null) — [처음 값으로]에서 되돌릴 값이다.
  const [serverInput, setServerInput] = useState(null)
  // 임시저장본으로 화면을 채웠고 그 값이 서버 값(없으면 빈 값)과 다를 때 true — 입력 카드 위에 이어서 보여 준다는 안내를 띄운다.
  const [draftRestored, setDraftRestored] = useState(false)
  const [altData, setAltData] = useState({})
  const [step, setStep] = useState(0)
  // 단계 전환 방향 — 앞으로(next)면 오른쪽에서, 뒤로(prev)면 왼쪽에서 들어온다
  const [stepDir, setStepDir] = useState('next')
  // 빈 필수 칸 오류를 보여 줄 단계 번호들 — [다음]을 시도한 단계만 넣는다.
  const [attemptedSteps, setAttemptedSteps] = useState([])
  // FP-227 [다음] 검사를 통과한 단계 번호들(1~4단계) — 입력 완료 현황의 초록 동그라미에 쓰고, 임시저장본에 함께 남긴다.
  const [passedSteps, setPassedSteps] = useState([])
  const [pending, setPending] = useState(false)
  const [formError, setFormError] = useState('')
  const [justSaved, setJustSaved] = useState(false)
  const [serverErrors, setServerErrors] = useState({})
  const [savedBaseMonths, setSavedBaseMonths] = useState([])
  const [calculating, setCalculating] = useState(false)
  const [calculateError, setCalculateError] = useState('')
  // N-05-8 점수 산출 요청 번호 — 다시 보낼 때 같은 값을 쓰려고 화면이 들고 있는다. 처리 결과를 받으면 비운다.
  const requestIdRef = useRef(null)
  // 요청 중에 버튼을 빠르게 두 번 눌러도 한 번만 보내도록 막는 표시.
  const calculatingRef = useRef(false)
  // FP-260 10차 마지막으로 서버에 저장한(또는 불러온) 입력값의 비교용 문자열 — 지금 값과 다르면 7단계에 "저장하지 않은 변경"을 알린다. 저장한 적이 없으면 null.
  const [savedComparable, setSavedComparable] = useState(null)
  // FP-260 10차 7단계 [이 단계로]로 입력 단계에 들어왔는지 — 그동안 주 버튼이 [저장하고 7단계로]가 된다. 7단계에 다시 오거나 저장하면 끈다.
  const [returnToScore, setReturnToScore] = useState(false)
  // 단계를 사용자가 바꿨을 때만 새 단계 제목으로 포커스를 옮기려는 표시(처음 불러올 때는 옮기지 않는다).
  const focusStepRef = useRef(false)

  // 들어오면 저장된 입력과 완료 현황, 불러온 대안 데이터를 받아 화면을 채운다.
  // 브라우저 임시저장본이 있으면 서버 저장본보다 나중에 고친 값이므로 입력값과 단계를 그걸로 채운다.
  // FP-227: 임시저장본은 이 회원 것만 보고, 임시저장할 때의 서버 저장 시각이 지금과 다르면(다른 탭에서 저장 등) 버리고 서버 값을 쓴다.
  useEffect(() => {
    let cancelled = false
    fetchFinancialInput()
      .then((result) => {
        if (cancelled) return
        // FP-322 직군 변경 모드는 서버 입력(지금 직군 값)을 쓰지 않고 빈 값에서 시작한다. 대안 데이터·저장한 기준월 목록만 쓴다.
        const input = jobChange ? null : result.input
        const startValues = createStartValues(sections, jobChange ? result.savedBaseMonths?.at(-1) : null)
        const serverValues = withMinimumRows(input ? toValues(input, sections) : startValues, sections)
        const storedDraft = loadDraft(user.userId, jobType, sections, input?.savedAt ?? null)
        // 서버 값(없으면 빈 값)과 같은 임시저장본은 이어서 보여 줄 것이 없으므로 지우고 없는 것으로 본다(들어오기만 해도 자동 임시저장되기 때문).
        // 줄 id는 화면에서 새로 만들어 붙이므로 비교에서 빼고, 임시저장본도 같은 최소 줄 규칙을 지난 값으로 비교한다(FP-227 빈 대출 줄).
        const draft =
          storedDraft && toComparable(withMinimumRows(storedDraft.values, sections)) !== toComparable(serverValues) ? storedDraft : null
        if (storedDraft && !draft) clearDraft(user.userId, jobType)
        setServerInput(input ?? null)
        setSavedComparable(input ? toComparable(serverValues) : null)
        if (draft) {
          setValues(draft.values)
          setStep(startAtFirstStep ? 0 : draft.step)
          setPassedSteps(draft.passedSteps)
          setDraftRestored(true)
        } else {
          if (input || jobChange) setValues(serverValues)
          // FP-227(사람 결정 B, 7단계) 대안 데이터까지 모두 마친 회원은 점수 산출 단계, 입력 섹션 5개만 마친 회원은 대안 데이터 단계부터 시작한다.
          // [데이터 다시 입력]으로 왔으면 건너뛰지 않고 1단계에 머문다.
          if (!jobChange && !startAtFirstStep && isInputComplete(result.status, jobType)) setStep(SCORE_STEP)
          else if (!jobChange && !startAtFirstStep && areInputSectionsComplete(result.status)) setStep(ALT_DATA_STEP)
        }
        if (input) setSavedAt(input.savedAt)
        setSavedBaseMonths(result.savedBaseMonths ?? [])
        // 직군 변경 모드의 입력 섹션 완료 여부는 [저장하기]로 보관할 때 화면이 정한다(대안 데이터는 직군과 상관없어 서버 값).
        setStatus(jobChange ? { sections: {}, altData: result.status?.altData ?? {} } : result.status)
        setAltData(result.altData ?? {})
      })
      .catch((error) => {
        if (!cancelled) setLoadError(error.message)
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [sections, setValues, jobType, jobChange, startAtFirstStep, user.userId])

  // 입력값과 단계를 바뀔 때마다 브라우저에 임시저장한다. 불러오기 전에는 저장본을 덮어쓰지 않고, 입력 카드가 없는 6·7단계에서는 저장하지 않는다.
  // 그 시점의 서버 저장 시각(savedAt)을 함께 넣어, 나중에 서버 저장본이 바뀌었는지 알아볼 수 있게 한다.
  useEffect(() => {
    if (!loading && step <= LAST_INPUT_STEP) saveDraft(user.userId, jobType, values, step, savedAt, passedSteps)
  }, [loading, values, step, savedAt, passedSteps, jobType, user.userId])

  // 단계가 바뀌면 키보드·화면 낭독기 포커스를 왼쪽 열의 첫 제목(카드 제목 또는 대안 데이터 제목)으로 옮긴다. 화면은 goToStep이 이미 맨 위로 올렸다.
  // 오른쪽 입력 완료 현황의 제목으로 가지 않도록 왼쪽 열(.data-input-form) 안에서만 찾는다.
  useEffect(() => {
    if (!focusStepRef.current) return
    focusStepRef.current = false
    const heading = document.querySelector(
      '.data-input-page > .data-input-form .card__title, .data-input-page > .data-input-form .alt-data__title',
    )
    if (!heading) return
    heading.setAttribute('tabindex', '-1')
    heading.focus({ preventScroll: true })
  }, [step])

  // 입력할 때마다 다시 검사한다. 빈 필수 칸 오류는 [다음]을 시도한 단계의 칸에만 넣고, 서버가 돌려준 칸 오류도 함께 보여 준다.
  // FP-322 직군 변경 모드 — 점수는 저장한 기준월 중 가장 최근 달로 내므로 그보다 앞 달은 막는다(서버 MEM-09와 같은 문구).
  const latestSavedMonth = savedBaseMonths.at(-1) ?? null
  const changeMonthError =
    jobChange && latestSavedMonth && values.baseMonth && !monthRule(values.baseMonth) && values.baseMonth < latestSavedMonth
      ? { [BASE_MONTH_FIELD.key]: `직군을 바꿀 때는 기준월을 ${latestSavedMonth} 이후로 입력해 주세요.` }
      : {}
  const fullErrors = { ...validateFinancialInput(values, sections), ...changeMonthError }
  const errors = {
    ...validateFinancialInput(values, sections, { checkRequired: false }),
    ...changeMonthError,
    ...Object.fromEntries(Object.entries(fullErrors).filter(([key]) => attemptedSteps.includes(getStepIndexOfErrorKey(key)))),
    ...serverErrors,
  }
  // 지금 단계의 카드(기준월은 0단계)에 있는 오류만 센다.
  const errorCount = Object.keys(errors).filter((key) => getStepIndexOfErrorKey(key) === step).length
  const stepIncomplete = Object.keys({ ...fullErrors, ...serverErrors }).some((key) => {
    const index = getStepIndexOfErrorKey(key)
    return step < LAST_INPUT_STEP ? index === step : index <= LAST_INPUT_STEP
  })
  const stepSectionKeys = INPUT_STEPS[step].sectionKeys
  // N-05-7 오류가 아닌 안내(월별 소득의 남은 달 수). 지금 입력 중인 값으로 세고, 저장은 막지 않는다.
  const notices = getInputNotices(values, sections)
  // 이미 저장한 기준월로 다시 저장하려 하면 덮어쓴다고 알려 준다. 입력은 기준월별로 저장된다(D-16).
  const willOverwrite = savedBaseMonths.includes(values.baseMonth) && !justSaved

  // FP-227 입력 완료 현황(단계 리모컨)의 줄 7개 — 완료 여부는 통과한 단계·서버 저장 여부·지금 값의 오류·서버 status로 정한다.
  // FP-322 직군 변경 모드는 서버에 저장하지 않으므로 [저장하기]로 보관(savedComparable)했는지를 저장으로 본다.
  const saved = jobChange ? savedComparable !== null : savedAt !== null
  const errorSteps = [...new Set(Object.keys({ ...fullErrors, ...serverErrors }).map(getStepIndexOfErrorKey))]
  const altDataItem = getAltDataItem(status)
  // 단계 이동 제한(canJumpToStep)은 지금까지의 기준(통과·저장·오류)을 그대로 쓴다.
  const jumpDone = getStepDoneList({ passedSteps, saved, errorSteps, altDataDone: altDataItem.done })
  // FP-260 9차 완료 표시는 [점수 산출하기]와 같은 기준 — 저장한 뒤에는 1·2·4·5단계를 서버 status로 본다(3단계 카드·신용은 산출 조건이 아니라 그대로).
  const savedSections = status?.sections ?? {}
  const serverDone = {
    0: Boolean(savedSections.income && savedSections.workPeriod),
    1: Boolean(savedSections.loans),
    3: Boolean(savedSections.assets),
    4: Boolean(savedSections.fixedExpense),
  }
  const stepDone = getStepDoneList({ passedSteps, saved, errorSteps, altDataDone: altDataItem.done, serverDone })
  // FP-260 9차 점수를 내려면 남은 항목 — 저장한 뒤에는 그 항목이 있는 단계 줄을 노란색(주의)으로 표시한다.
  const missingItems = getMissingItems(status, jobType)
  const blockingSteps = saved ? new Set(missingItems.map((item) => item.step)) : new Set()
  const statusSteps = INPUT_STEPS.map((inputStep, index) => {
    // 줄 옆 안내 — 소득 단계는 월별 소득의 남은 달 수(N-05-7), 대안 데이터 단계는 미완료일 때 불러온 종류 수.
    const baseHint = inputStep.sectionKeys.includes('income')
      ? notices.income
      : index === ALT_DATA_STEP && !altDataItem.done
        ? altDataItem.hint
        : ''
    // FP-260 10차 산출을 막는 단계는 노란 표시(색·테두리)만 하고 글자는 붙이지 않는다(개수 안내 등 baseHint는 그대로).
    const warn = blockingSteps.has(index)
    let hint = baseHint
    // 7단계 줄은 완료로 세지 않고, 산출 준비 상태를 보여 준다.
    if (index === SCORE_STEP) hint = missingItems.length === 0 ? '점수 산출 가능' : `남은 항목 ${missingItems.length}개`
    return {
      key: inputStep.key,
      title: getStepTitle(inputStep, sections),
      done: stepDone[index],
      canJump: canJumpToStep(index, step, jumpDone, saved),
      warn,
      hint,
    }
  })
  // 입력 단계(1~6단계)만 세어 "입력 6단계 중 N단계 완료"로 보여 준다.
  const progressSummary = `입력 ${SCORE_STEP}단계 중 ${stepDone.slice(0, SCORE_STEP).filter(Boolean).length}단계 완료`
  // 서버 저장 전에 [다음]으로 통과한 단계가 있으면 그 단계까지 임시저장되었다고 알린다(값은 바뀔 때마다 임시저장된다).
  const draftNotice =
    !saved && passedSteps.length > 0
      ? `임시 저장됨: ${Math.max(...passedSteps) + 1}단계까지 (${LAST_INPUT_STEP + 1}단계 [저장하기] 전)`
      : ''
  // FP-260 10차 서버에 저장한 뒤 화면에서 값을 고쳤는지 — 고친 값은 저장해야 완료 현황·점수 산출에 반영된다.
  const hasUnsavedChanges = savedComparable !== null && toComparable(values) !== savedComparable
  // FP-260 16차 점수 산출 기준월 — 서버(RPT-01)는 저장한 기준월 중 가장 최근 달로 계산한다. 화면의 기준월이 그 달과 다르면 따로 알린다.
  // 직군 변경 모드는 보관한 입력의 기준월로 계산된다(가장 최근 기준월보다 앞 달은 위에서 막는다).
  const scoreBaseMonth = jobChange ? values.baseMonth || null : (savedBaseMonths.at(-1) ?? null)
  // 저장 안내 — 직군 변경 모드는 서버가 아니라 이 탭에 보관한다.
  const savedNotice = jobChange ? '입력을 보관했습니다. [점수 산출하기]를 마치면 직군 변경과 함께 저장됩니다.' : '저장되었습니다.'
  // FP-322 직군 변경 모드의 대안 데이터 안내 — 바꿀 수 없다는 것과, 다 불러오지 않았으면 점수를 낼 수 없으니 먼저 불러오라는 것.
  const altDataLockedMessage = jobChange
    ? `직군 변경 중에는 대안 데이터를 바꿀 수 없습니다. 변경을 마친 뒤 데이터 입력에서 바꿔 주세요.${
        altDataItem.done ? '' : ' 대안 데이터를 모두 불러와야 점수를 산출할 수 있으니, [변경 취소]한 뒤 데이터 입력에서 먼저 불러와 주세요.'
      }`
    : ''
  const otherMonthNotice =
    scoreBaseMonth && values.baseMonth && values.baseMonth !== scoreBaseMonth
      ? `${justSaved ? '방금 저장한' : '지금 화면의'} ${formatBaseMonth(values.baseMonth)}이 아니라 ${formatBaseMonth(scoreBaseMonth)} 기준으로 계산됩니다.`
      : ''

  // 고친 칸의 서버 오류만 지운다 — key가 errorKey와 같거나 'errorKey.'로 시작하는 오류(줄 섹션이면 그 섹션 전체)를 뺀다.
  const clearServerErrors = (errorKey) =>
    setServerErrors((prev) =>
      Object.fromEntries(Object.entries(prev).filter(([key]) => key !== errorKey && !key.startsWith(`${errorKey}.`))),
    )

  // 값 하나가 바뀌면 화면 상태를 갱신하고 '저장됨' 안내와 그 칸의 서버 오류를 내린다.
  const change = (updater, errorKey) => {
    setValues(updater)
    setJustSaved(false)
    clearServerErrors(errorKey)
  }
  // 기준월·칸 섹션·줄 섹션의 값이 바뀔 때 부르는 함수들 — 바뀐 부분만 새 값으로 바꾼다.
  // N-05-2 기준월이 바뀌면(형식이 맞고 미래가 아닐 때) 월별 소득 12줄을 새 기준월에 맞춘다. 줄이 바뀌므로 서버 칸 오류는 모두 지운다.
  const handleBaseMonthChange = (baseMonth) => {
    change((prev) => {
      const next = { ...prev, baseMonth }
      return monthRule(baseMonth) ? next : withFixedMonthRows(next, sections)
    }, BASE_MONTH_FIELD.key)
    setServerErrors({})
  }
  // 칸 섹션은 칸 하나만, 줄 섹션은 목록 전체를 새 값으로 바꾼다.
  const handleFieldChange = (sectionKey) => (fieldKey, fieldValue) =>
    change(
      (prev) => ({ ...prev, [sectionKey]: { ...prev[sectionKey], [fieldKey]: fieldValue } }),
      errorKeyOf(sectionKey, fieldKey),
    )
  const handleListChange = (sectionKey) => (items) => change((prev) => ({ ...prev, [sectionKey]: items }), sectionKey)
  // N-05-8 "대출 없음" 체크 — FP-227부터 입력해 둔 줄은 지우지 않고 보관한다. 체크하면 줄이 잠기고, 풀면 그 값이 다시 보인다.
  // 잠긴 줄은 검사하지 않고 요청 본문에도 넣지 않는다(validateFinancialInput·buildPayload).
  const handleNoItemsChange = (sectionKey) => (checked) =>
    change((prev) => ({ ...prev, noItems: { ...prev.noItems, [sectionKey]: checked } }), sectionKey)

  // 단계를 바꾸고 화면 맨 위로 올린다. 포커스는 위 effect가 새 단계 제목으로 옮긴다.
  const goToStep = (nextStep) => {
    if (nextStep === SCORE_STEP) setReturnToScore(false)
    focusStepRef.current = true
    setStepDir(nextStep >= step ? 'next' : 'prev')
    setStep(nextStep)
    window.scrollTo(0, 0)
  }

  // FP-227 [처음 값으로] — 임시저장본을 지우고 서버 저장본(없으면 빈 값)으로 되돌린 뒤 첫 단계로 간다.
  const handleResetDraft = () => {
    clearDraft(user.userId, jobType)
    setValues(serverInput ? toValues(serverInput, sections) : createStartValues(sections, jobChange ? latestSavedMonth : null))
    setDraftRestored(false)
    setAttemptedSteps([])
    setPassedSteps([])
    setServerErrors({})
    setFormError('')
    setJustSaved(false)
    goToStep(0)
  }

  // FP-227 입력 완료 현황의 줄을 눌러 단계를 옮긴다. 누를 수 있는지는 canJumpToStep이 정한다(뒤 단계는 앞 단계가 모두 완료일 때만, 6·7단계는 저장 후).
  // 옮길 때는 검사하지 않는다. 지금 단계에 쓰던 값은 임시저장되어 남는다.
  const handleStepJump = (index) => {
    setFormError('')
    goToStep(index)
  }

  // [이전] — 검사 없이 앞 단계로 돌아간다. 입력값은 임시저장되어 있다.
  const handlePrev = () => {
    setFormError('')
    goToStep(step - 1)
  }

  // FP-227 1단계 [이전] — 서버에 저장한 입력이 없을 때만 보이고, 직군 선택 화면으로 가서 직군을 다시 고르게 한다(MEM-05 저장 전 변경).
  // FP-322 직군 변경 모드는 직군 선택(마이페이지 모드)으로 돌아가 고른 직군을 다시 고르게 한다(아무것도 저장하지 않음).
  const handleBackToJobSelect = () =>
    navigate(PATHS.SELECT_JOB, { state: jobChange ? { from: FROM_MY_PAGE, jobType: jobChange } : { from: FROM_DATA_INPUT } })

  // FP-322 [변경 취소] — 바꿀 직군(과 예전에 남은 다른 직군)의 임시저장본을 지우고 마이페이지 내정보로 돌아간다. 서버에는 아무것도 저장하지 않았다.
  // 지금 직군의 임시저장본은 지금 직군 입력을 고치던 것이라 남긴다.
  const handleCancelJobChange = () => {
    clearOtherDrafts(user.userId, user.jobType)
    navigate(MY_PAGE_PROFILE, { replace: true })
  }

  // FP-322 직군 변경 모드의 저장 — 서버에 저장하지 않고 입력값을 보관한 것으로 표시한다. 완료 현황은 서버와 같은 규칙(getSectionStatus)으로
  // 보낼 본문(buildPayload)에서 만든다. 임시저장본은 새로고침에 대비해 남겨 둔다.
  const keepJobChangeInput = (nextStep) => {
    const payload = buildPayload(values, sections, jobType)
    setStatus((prev) => ({ sections: getSectionStatus(payload, sections), altData: prev?.altData ?? {} }))
    setSavedComparable(toComparable(values))
    setServerErrors({})
    setJustSaved(true)
    setDraftRestored(false)
    setReturnToScore(false)
    goToStep(nextStep)
  }

  // FP-260 10차 저장한 뒤 서버 완료 현황을 다시 받는다 — [점수 산출하기](RPT-01)와 같은 기준(가장 최근 기준월)으로 보여 주려고 GET을 한 번 더 부른다.
  // 실패하면 저장 응답의 status를 그대로 둔다.
  const refreshStatus = async () => {
    try {
      const latest = await fetchFinancialInput()
      setStatus(latest.status)
      setSavedBaseMonths(latest.savedBaseMonths ?? [])
      setServerInput(latest.input ?? null)
    } catch {
      // 저장 응답의 status로 계속 보여 준다.
    }
  }

  // 1~5단계를 모두 검사하고 서버에 저장한 뒤 nextStep으로 간다 — 5단계 [다음](→ 6단계), [저장하고 7단계로]·7단계 [저장하기](→ 7단계)가 함께 쓴다.
  // 오류가 있으면 오류가 있는 가장 앞 단계로 돌아간다. 서버가 400과 칸별 오류(fieldErrors)를 주면 해당 칸이 있는 단계로 돌아가 칸 옆에 보여 주고,
  // 칸을 찾지 못한 오류는 폼 아래 문구에 붙인다. { code, message, fieldErrors }는 팀 공통 오류 형식이다(D-20 확정, FP-87).
  const saveInput = async (nextStep) => {
    setFormError('')
    const checkedSteps = Array.from({ length: LAST_INPUT_STEP + 1 }, (_, index) => index)
    setAttemptedSteps((prev) => [...new Set([...prev, ...checkedSteps])])
    const invalidSteps = Object.keys({ ...fullErrors, ...serverErrors })
      .map(getStepIndexOfErrorKey)
      .filter((index) => checkedSteps.includes(index))
    // 7단계로 돌아가려던 저장이 막히면, 고칠 단계에서도 [저장하고 7단계로]를 그대로 보여 준다.
    const keepReturn = nextStep === SCORE_STEP
    if (invalidSteps.length > 0) {
      goToStep(Math.min(...invalidSteps))
      setReturnToScore(keepReturn)
      return
    }
    if (jobChange) {
      keepJobChangeInput(nextStep)
      return
    }
    setPending(true)
    try {
      const result = await saveFinancialInput(buildPayload(values, sections, jobType))
      setStatus(result.status)
      setSavedAt(result.savedAt)
      setSavedBaseMonths(result.savedBaseMonths ?? [])
      setSavedComparable(toComparable(values))
      setServerErrors({})
      setJustSaved(true)
      clearDraft(user.userId, jobType)
      setDraftRestored(false)
      setReturnToScore(false)
      goToStep(nextStep)
      await refreshStatus()
    } catch (error) {
      const { errors: fieldErrors, unmatched } = fromServerFieldErrors(error.data?.fieldErrors, values)
      setServerErrors(fieldErrors)
      setFormError([error.message, ...unmatched].join(' '))
      const errorKeys = Object.keys(fieldErrors)
      if (errorKeys.length > 0) {
        goToStep(Math.min(...errorKeys.map(getStepIndexOfErrorKey)))
        setReturnToScore(keepReturn)
      }
    } finally {
      setPending(false)
    }
  }

  // 1~4단계 [다음]·5단계 [저장하기] — 지금 단계의 오류가 없으면 다음 단계로 넘긴다. 임시저장은 값이 바뀔 때마다 이미 되어 있다.
  // 5단계에서는 saveInput으로 1~5단계를 모두 검사·저장한 뒤 6단계(대안 데이터)로 간다.
  const handleNext = async (event) => {
    event.preventDefault()
    if (step === LAST_INPUT_STEP) {
      await saveInput(ALT_DATA_STEP)
      return
    }
    setFormError('')
    setAttemptedSteps((prev) => (prev.includes(step) ? prev : [...prev, step]))
    const hasStepError = Object.keys({ ...fullErrors, ...serverErrors }).some((key) => getStepIndexOfErrorKey(key) === step)
    if (hasStepError) {
      goToStep(step)
      return
    }
    setPassedSteps((prev) => (prev.includes(step) ? prev : [...prev, step]))
    goToStep(step + 1)
  }

  // FP-260 10차 [저장하고 7단계로]·7단계 [저장하기] — 그 자리에서 저장하고 7단계로 간다(5단계 [저장하기]와 같은 검사·저장·임시저장 정리).
  const handleSaveAndReturn = () => saveInput(SCORE_STEP)

  // FP-260 10차 7단계 [이 단계로] — 그 단계로 가고, 입력 단계(1~5단계)면 주 버튼을 [저장하고 7단계로]로 바꾼다.
  const handleGoToMissing = (targetStep) => {
    goToStep(targetStep)
    setReturnToScore(targetStep <= LAST_INPUT_STEP)
  }

  // 6단계 [다음] — 대안 데이터를 다 불러오지 않아도 7단계로 간다. [점수 산출하기]는 입력 완료 현황이 모두 완료일 때만 켜진다.
  const handleAltDataNext = () => goToStep(SCORE_STEP)

  // 대안 데이터를 불러오면 표 데이터와 완료 현황을 함께 바꾼다.
  const handleAltImported = (sourceKey, result) => {
    setAltData((prev) => ({ ...prev, [sourceKey]: result }))
    setStatus((prev) => (prev ? { ...prev, altData: { ...prev.altData, [sourceKey]: true } } : prev))
  }

  // N-05-9 [연결 해제]하면 서버가 그 동의로 불러온 데이터를 지우므로, 화면에서도 표 데이터를 지우고 완료 현황을 미완료로 바꾼다.
  const handleAltDisconnected = (sourceKey) => {
    setAltData((prev) => Object.fromEntries(Object.entries(prev).filter(([key]) => key !== sourceKey)))
    setStatus((prev) => (prev ? { ...prev, altData: { ...prev.altData, [sourceKey]: false } } : prev))
  }

  // N-05-8 [점수 산출하기] — 저장한 기준월 중 가장 최근 달의 입력으로 서버가 산출한다(RPT-01). 점수·등급은 화면에서 계산하지 않는다.
  // - requestId: 처음 누를 때 소문자 UUID를 만들고, 네트워크 오류·시간 초과로 다시 누르면 같은 값을 보낸다. 처리 결과를 받으면 비운다.
  // - SCORED면 신용 리포트로, NOT_SCORABLE이면 입력 화면에 머물며 사유별 안내를 보여 준다.
  // - 409 JOB_TYPE_REQUIRED는 직군 선택으로 보내고, REQUEST_ID_CONFLICT는 새 requestId를 만든다. 그 밖의 409(입력 미완료)는 서버 문구를 보여 준다.
  const handleCalculateScore = async () => {
    if (calculatingRef.current) return
    calculatingRef.current = true
    setCalculating(true)
    setCalculateError('')
    try {
      if (!requestIdRef.current) requestIdRef.current = createRequestId()
      // FP-322 직군 변경 모드는 보관한 새 직군 입력과 함께 MEM-09로 보낸다(직군 변경·입력 저장·산출을 서버가 한 번에 한다).
      const result = jobChange
        ? await requestJobChangeScore(requestIdRef.current, jobChange, buildPayload(values, sections, jobType))
        : await requestScoreCalculation(requestIdRef.current)
      requestIdRef.current = null
      if (result.gradeStatusCode === GRADE_STATUS.SCORED) {
        if (jobChange) {
          // 직군이 바뀌었으므로 이 회원의 임시저장본을 모두 지우고 로그인 상태의 직군도 바꾼다.
          clearOtherDrafts(user.userId)
          updateUser({ jobType: jobChange, hasScore: true })
        } else {
          updateUser({ hasScore: true })
        }
        navigate(PATHS.REPORT)
        return
      }
      // 직군 변경 모드는 SCORED가 아니면 서버가 모두 되돌린다.
      setCalculateError(`${getNotScorableMessage(result.notScorableReasonCode)}${jobChange ? ' 직군은 바뀌지 않았습니다.' : ''}`)
    } catch (error) {
      if (isRetryableFailure(error)) {
        setCalculateError(error.message)
        return
      }
      requestIdRef.current = null
      const code = error.data?.code
      if (code === SCORE_ERROR_CODES.JOB_TYPE_REQUIRED) {
        // 직군 선택 화면은 직군이 있는 사용자를 첫 화면으로 돌려보내므로, 화면의 직군 정보도 비운 뒤 이동한다.
        updateUser({ jobType: null })
        navigate(PATHS.SELECT_JOB)
        return
      }
      if (code === SCORE_ERROR_CODES.REQUEST_ID_CONFLICT) {
        requestIdRef.current = createRequestId()
        setCalculateError('다시 시도해 주세요.')
        return
      }
      // FP-322 직군 변경 모드의 400 칸별 오류(서버 입력 검사)는 저장 오류처럼 그 칸이 있는 단계로 보낸다. 고친 뒤 [저장하고 7단계로]로 돌아온다.
      const { errors: fieldErrors } = fromServerFieldErrors(error.data?.fieldErrors, values)
      const errorKeys = Object.keys(fieldErrors)
      if (jobChange && errorKeys.length > 0) {
        setServerErrors(fieldErrors)
        setFormError(error.message)
        goToStep(Math.min(...errorKeys.map(getStepIndexOfErrorKey)))
        setReturnToScore(true)
        return
      }
      setCalculateError(error.message)
    } finally {
      calculatingRef.current = false
      setCalculating(false)
    }
  }

  if (loading) return <p className="data-input-page__loading">저장된 입력을 불러오는 중입니다.</p>

  // 단계 머리 — 오른쪽 n / 7, 아래 질문형 한 줄 제목. [이전]은 아래 버튼 줄 왼쪽에 둔다.
  const canGoBack = step > 0 || !saved
  // 카드 위 테두리 진행 막대(1/7 → 약 14%)
  const progressStyle = { '--progress': `${((step + 1) / INPUT_STEPS.length) * 100}%` }
  const backButton = canGoBack && (
    <button type="button" className="fin-back" onClick={() => (step > 0 ? handlePrev() : handleBackToJobSelect())}>
      이전
    </button>
  )
  const stepHead = (
    <header className="step-head">
      <div className="step-head__nav">
        <span />
        <span className="step-head__count" aria-label={`${INPUT_STEPS.length}단계 중 ${step + 1}단계`}>
          {step + 1} / {INPUT_STEPS.length}
        </span>
      </div>
      <h2 className="step-head__title">{INPUT_STEPS[step].question}</h2>
    </header>
  )

  return (
    <section className="data-input-page fin-form">
      {/* 처음 저장하기 전에는 가입 여정의 마지막 단계로 보여 준다 */}
      {savedAt === null && !jobChange && <JourneySteps current={2} />}
      <h1 className="data-input-page__title">데이터 입력</h1>
      <p className="data-input-page__job">
        직군: {jobChange ? `${JOB_TYPE_LABELS[user.jobType]} → ${JOB_TYPE_LABELS[jobChange]} (변경 중)` : JOB_TYPE_LABELS[jobType]}
      </p>
      {/* FP-322 직군 변경 모드 안내와 [변경 취소] */}
      {jobChange && (
        <Notice>
          직군 변경 중입니다. 새 직군으로 모두 입력하고 [점수 산출하기]를 마쳐야 바뀌고, 그 전에 나가면 아무것도 바뀌지 않습니다.{' '}
          <Button size="sm" onClick={handleCancelJobChange}>
            변경 취소
          </Button>
        </Notice>
      )}
      {loadError && (
        <p className="data-input-page__error" role="alert">
          저장된 입력을 불러오지 못했습니다. ({loadError})
        </p>
      )}

      {/* 왼쪽 열 — 단계마다 내용만 바뀐다. 1~5단계는 입력 폼, 6·7단계는 같은 왼쪽 열 클래스(data-input-form)를 쓴 묶음이다. */}
      {step <= LAST_INPUT_STEP && (
        <form className="data-input-form" style={progressStyle} onSubmit={handleNext} noValidate>
          <div key={step} className={`step-slide step-slide--${stepDir}`}>
            {stepHead}
          {/* FP-227 임시저장본으로 채운 경우 안내와 [처음 값으로] */}
          {draftRestored && (
            <Notice>
              저장하지 않은 입력을 이어서 보여 줍니다. <Button size="sm" onClick={handleResetDraft}>처음 값으로</Button>
            </Notice>
          )}
          {/* FP-227 처음 쓰는 사람 안내 — 저장된 입력도 임시저장본도 없을 때 첫 단계에서만 */}
          {!serverInput && !draftRestored && !jobChange && step === 0 && (
            <Notice>
              {INPUT_STEPS.length}단계로 나눠 입력합니다. 입력값은 이 탭에 임시로 보관되고, {LAST_INPUT_STEP + 1}단계에서 [다음]을 누르면
              저장됩니다.
            </Notice>
          )}
          {sections
            .filter((section) => stepSectionKeys.includes(section.key))
            .map((section) => {
              // N-05-2 기준월은 소득 카드 안에서 입력한다.
              const headerSlot =
                section.key === 'income' ? (
                  <FieldControl
                    field={BASE_MONTH_FIELD}
                    value={values.baseMonth}
                    onChange={handleBaseMonthChange}
                    error={errors[BASE_MONTH_FIELD.key]}
                  />
                ) : null
              return section.kind === 'list' ? (
                <SectionList
                  key={section.key}
                  section={section}
                  items={values[section.key]}
                  onChange={handleListChange(section.key)}
                  noItems={values.noItems[section.key]}
                  onNoItemsChange={handleNoItemsChange(section.key)}
                  errors={errors}
                  headerSlot={headerSlot}
                />
              ) : (
                <SectionFields
                  key={section.key}
                  section={section}
                  value={values[section.key]}
                  onFieldChange={handleFieldChange(section.key)}
                  errors={errors}
                  headerSlot={headerSlot}
                />
              )
            })}
          {errorCount > 0 && (
            <p className="data-input-form__error-summary" role="alert">
              고쳐야 할 항목이 {errorCount}개 있습니다. 모두 고치면 다음 단계로 넘어갈 수 있습니다.
            </p>
          )}
          {formError && (
            <p className="data-input-form__error" role="alert">
              {formError}
            </p>
          )}
          {step === LAST_INPUT_STEP && willOverwrite && (
            <p className="data-input-form__overwrite-notice" role="status">
              {jobChange
                ? `기준월 ${values.baseMonth}에 저장한 입력이 있습니다. [점수 산출하기]를 마치면 기존 입력을 새 직군 입력으로 덮어씁니다.`
                : `기준월 ${values.baseMonth}에 저장한 입력이 있습니다. 지금 저장하면 기존 입력을 덮어씁니다.`}
            </p>
          )}
          </div>
          {/* 버튼 줄 — 왼쪽 [이전], 오른쪽 주 버튼. 지금 단계를 다 채우기 전에는 주 버튼이 꺼져 있다 */}
          <div className="fin-actions">
            {backButton}
            {/* FP-260 10차 [이 단계로]로 들어왔으면 주 버튼은 [저장하고 7단계로](다른 단계는 오른쪽 단계 줄로 옮긴다) */}
            {returnToScore ? (
              <button
                type="button"
                className="fin-submit data-input-page__save-return"
                onClick={handleSaveAndReturn}
                disabled={pending || stepIncomplete}
              >
                {pending ? '저장 중…' : '저장하고 7단계로'}
              </button>
            ) : (
              <button type="submit" className="fin-submit" disabled={pending || stepIncomplete}>
                {step === LAST_INPUT_STEP && pending ? '저장 중…' : '다음'}
              </button>
            )}
          </div>
        </form>
      )}

      {/* 6단계 — 대안 데이터 불러오기. 저장 직후면 위쪽에 "저장되었습니다."를 보여 준다. */}
      {step === ALT_DATA_STEP && (
        <div className="data-input-form" style={progressStyle}>
          <div key={step} className={`step-slide step-slide--${stepDir}`}>
            {stepHead}
          {justSaved && (
            <p className="data-input-form__saved" role="status">
              {savedNotice}
            </p>
          )}
          <AltDataImport
            baseMonth={values.baseMonth}
            imported={altData}
            onImported={handleAltImported}
            onDisconnected={handleAltDisconnected}
            onConsentOpenChange={setAltConsentOpen}
            lockedMessage={altDataLockedMessage}
          />
          </div>
          <div className="fin-actions">
            {backButton}
            <button type="button" className="fin-submit" onClick={handleAltDataNext} disabled={altConsentOpen}>
              다음
            </button>
          </div>
        </div>
      )}

      {/* 7단계 — 점수 산출. [점수 산출하기]는 입력 완료 현황 6개가 모두 완료일 때만 켜진다. */}
      {step === SCORE_STEP && (
        <div className="data-input-form" style={progressStyle}>
          <div key={step} className={`step-slide step-slide--${stepDir}`}>
            {stepHead}
          {/* FP-260 10차 저장한 뒤 값을 고쳤으면 먼저 알리고 그 자리에서 저장하게 한다(완료 현황·점수는 저장한 입력 기준). */}
          {hasUnsavedChanges ? (
            <div className="score-unsaved" role="status">
              <p className="score-unsaved__text">저장하지 않은 변경이 있습니다. 저장해야 완료 현황과 점수 산출에 반영됩니다.</p>
              <Button size="sm" onClick={handleSaveAndReturn} disabled={pending}>
                {pending ? '저장 중…' : '저장하기'}
              </Button>
            </div>
          ) : (
            justSaved && (
              <p className="data-input-form__saved" role="status">
                {savedNotice}
              </p>
            )
          )}
          {formError && (
            <p className="data-input-form__error" role="alert">
              {formError}
            </p>
          )}
          {/* FP-260 9차 산출이 막혀 있으면 안내 한 줄 대신 남은 항목(이름·이유·[이 단계로])을 보여 준다. 모두 완료면 안내 한 줄만. */}
          {missingItems.length === 0 ? (
            <p className="hint data-input-page__score-hint">
              {scoreBaseMonth && jobChange
                ? `${formatBaseMonth(scoreBaseMonth)} 기준 새 직군 입력으로 점수를 계산합니다.`
                : scoreBaseMonth
                ? `${formatBaseMonth(scoreBaseMonth)} 기준 입력으로 점수를 계산합니다(가장 최근에 저장한 기준월).`
                : '저장한 입력으로 점수를 계산합니다.'}
            </p>
          ) : (
            <div className="score-missing" role="status">
              <p className="score-missing__title">점수를 내려면 남은 항목 {missingItems.length}개</p>
              <ul className="score-missing__list">
                {missingItems.map((item) => (
                  <li key={item.key} className="score-missing__item">
                    <div className="score-missing__text">
                      <b>{item.label}</b>
                      <span>{item.reason}</span>
                    </div>
                    {/* 보조 이동 버튼 — 7단계 주 버튼은 [점수 산출하기] 하나라 흰 바탕 기본 버튼(finForm 규칙)으로 둔다 */}
                    <Button size="sm" onClick={() => handleGoToMissing(item.step)}>
                      이 단계로
                    </Button>
                  </li>
                ))}
              </ul>
            </div>
          )}
          {/* FP-260 16차 화면의 기준월이 산출 기준월과 다르면 어느 달로 계산되는지 한 줄 더 알린다. */}
          {otherMonthNotice && (
            <p className="hint data-input-page__score-hint" role="status">
              {otherMonthNotice}
            </p>
          )}
          {/* 오류 문구 자리는 늘 남겨 둔다 — 산출을 다시 누를 때 문구가 사라졌다 생기며 페이지 높이가 바뀌어 화면이 튀지 않게 */}
          <p className="data-input-page__calculate-error" aria-live="assertive">
            {calculateError || ' '}
          </p>
          {/* 7단계 — 주 버튼 [점수 산출하기] 하나, 아래에 [처음으로 되돌아가기] 글자 링크(입력한 값은 그대로 남는다) */}
          </div>
          <div className="fin-actions fin-actions--center">
            <button
              type="button"
              className="fin-submit data-input-page__calculate"
              onClick={handleCalculateScore}
              disabled={calculating || !isInputComplete(status, jobType) || Boolean(jobChange && hasUnsavedChanges)}
            >
              {calculating ? '산출 중…' : SCORE_STEP_TITLE}
            </button>
          </div>
          <button type="button" className="step-head__back fin-sublink" onClick={() => goToStep(0)}>
            처음으로 되돌아가기
          </button>
        </div>
      )}

      {/* 오른쪽 열 — 입력 완료 현황 = 단계 리모컨(develop과 같은 자리). 왼쪽 열 다음에 두어야 같은 줄 오른쪽에 놓인다. */}
      <InputStatus
        steps={statusSteps}
        currentStep={step}
        onSelect={handleStepJump}
        savedAt={savedAt}
        draftNotice={draftNotice}
        summary={progressSummary}
      />
    </section>
  )
}
