import { useEffect, useState } from 'react'
import { fetchMyProfile } from '../api/myPageApi.js'
import AccountManageCard from './AccountManageCard.jsx'
import MyProfileCard from './MyProfileCard.jsx'

// FP-222 v2 마이 페이지 [내정보] 탭 — 내 정보(N-04-1, 서버가 가린 값)와 계정 관리(N-04-3, 직군 변경 N-04-8·회원 탈퇴 N-04-7 포함)를 보여 준다.
// FP-322 비밀번호 확인 단계와 원래 값 보기(MEM-02 가림 해제)를 없앴다. 탭을 열면 바로 MEM-01(가린 값)을 불러온다.
// initialResult: 직군 선택 페이지에서 직군을 바꾸고 돌아왔을 때 계정 관리 카드에 처음 보여 줄 결과 안내(없으면 '').
export default function MyProfileTab({ initialResult = '' }) {
  const [profile, setProfile] = useState(null)
  const [loadError, setLoadError] = useState('')
  const [reloadKey, setReloadKey] = useState(0)

  // 처음 들어올 때와 계정 정보를 저장한 뒤(reloadKey 증가) 내 정보를 불러온다.
  useEffect(() => {
    let cancelled = false
    fetchMyProfile()
      .then(({ profile: next }) => {
        if (cancelled) return
        setProfile(next)
        setLoadError('')
      })
      .catch((error) => {
        if (!cancelled) setLoadError(error.message)
      })
    return () => {
      cancelled = true
    }
  }, [reloadKey])

  // 계정 정보(이메일·닉네임 등)를 저장하면 내 정보를 다시 불러온다.
  const handleSaved = () => setReloadKey((key) => key + 1)

  if (!profile) {
    return loadError ? (
      <p className="my-page__error" role="alert">
        {loadError}
      </p>
    ) : (
      <p className="my-page__loading">내 정보를 불러오는 중입니다.</p>
    )
  }

  return (
    <>
      {loadError && (
        <p className="my-page__error" role="alert">
          {loadError}
        </p>
      )}
      <div className="my-profile-tab">
        <MyProfileCard profile={profile} />
        {/* N-04-7 회원 탈퇴는 계정 관리 카드 안에 있다(FP-259). */}
        <AccountManageCard currentNickname={profile.nickname} onSaved={handleSaved} initialResult={initialResult} />
      </div>
    </>
  )
}
