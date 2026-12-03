import { useEffect, useState } from 'react'
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import { useAuth } from '../../../common/auth/useAuth.js'
import { SegmentedControl } from '../../../common/components/index.js'
import { JOB_TYPE_LABELS } from '../../../common/config/jobTypes.js'
import DiagnosisHistoryPanel from '../components/DiagnosisHistoryPanel.jsx'
import MyCreditSummary from '../components/MyCreditSummary.jsx'
import MyProfileTab from '../components/MyProfileTab.jsx'
import { savedMessage } from '../jobTypeChange.js'
import '../auth.css'

// FP-222 v2 마이 페이지 탭 — 지금 탭은 주소 ?tab= 값으로 남겨 새로고침·뒤로 가기에서도 같은 탭을 연다. 첫 탭(진단내역)은 ?tab 없이 연다.
// FP-259 없는 탭 값(예전 ?tab=board 등)이면 진단내역을 연다.
const TABS = Object.freeze({ HISTORY: 'history', PROFILE: 'profile' })
const TAB_OPTIONS = Object.freeze([
  { value: TABS.HISTORY, label: '진단내역' },
  { value: TABS.PROFILE, label: '내정보' },
])

// N-04 마이페이지 — [진단내역 | 내정보] 탭(FP-222 v2, FP-259). 탭 전환은 한 화면 안의 보기 바꾸기라 공통 SegmentedControl을 쓴다
// (공통 TabMenu는 주소 경로로 현재 탭을 고르는 페이지 이동용이라 ?tab 값에는 맞지 않는다).
// 진단내역 = 신용 기록 요약 + 점수 변화 그래프 + 표(N-04-6), 내정보 = 내 정보(가린 값)·계정 관리(회원 탈퇴 포함).
// FP-259 탭 위 인사말은 로그인 정보(이름·직군)로 만든다.
// FP-322 내정보 탭의 비밀번호 확인·원래 값 보기(MEM-02)를 없앴다. 탭을 열면 바로 가린 값만 보인다.
export default function MyPage() {
  const { user } = useAuth()
  const location = useLocation()
  const navigate = useNavigate()
  const [searchParams, setSearchParams] = useSearchParams()
  // FP-322 직군 선택 페이지에서 직군을 바꾸고 돌아오면(state.jobTypeChanged = { from, to }) 계정 관리 카드에 결과 안내를 한 번 보여 준다.
  const [jobTypeResult] = useState(() => {
    const changed = location.state?.jobTypeChanged
    return changed ? savedMessage(changed.from, changed.to) : ''
  })
  const requested = searchParams.get('tab')
  const tab = Object.values(TABS).includes(requested) ? requested : TABS.HISTORY

  // 안내를 꺼낸 뒤 주소의 이동 상태를 비워, 새로고침·뒤로 가기로 같은 안내가 다시 뜨지 않게 한다.
  useEffect(() => {
    if (location.state?.jobTypeChanged) navigate(`${location.pathname}${location.search}`, { replace: true, state: null })
  }, [location.state, location.pathname, location.search, navigate])

  // 탭을 바꾸면 주소에 남긴다(뒤로 가기로 앞 탭에 돌아갈 수 있게 기록을 쌓는다).
  const changeTab = (next) => setSearchParams(next === TABS.HISTORY ? {} : { tab: next })

  return (
    <section className="my-page">
      <header className="my-summary__hello">
        <p className="my-summary__eyebrow">마이 페이지 · {JOB_TYPE_LABELS[user?.jobType] ?? '직군 미선택'}</p>
        <h1 className="my-summary__title">{user?.name ? `${user.name}님의` : '나의'}<br />신용 기록</h1>
      </header>
      <SegmentedControl label="마이 페이지 메뉴" options={TAB_OPTIONS} value={tab} onChange={changeTab} />
      {/* UI 리뉴얼(FP-252) 신용 기록 요약(점수 링·숫자 타일) — 진단 내역 표 위(FP-259) */}
      {tab === TABS.HISTORY && <MyCreditSummary />}
      {tab === TABS.HISTORY && <DiagnosisHistoryPanel />}
      {tab === TABS.PROFILE && <MyProfileTab initialResult={jobTypeResult} />}
    </section>
  )
}
