import { useEffect, useState } from 'react'
import { fetchMyProfile } from '../api/myPageApi.js'
import AccountManageCard from './AccountManageCard.jsx'
import MyProfileCard from './MyProfileCard.jsx'

// FP-222 v2 마이 페이지 [내정보] 탭 — 내 정보(N-04-1, 서버가 가린 값)와 계정 관리(N-04-3, 직군 변경 N-04-8·회원 탈퇴 N-04-7 포함)를 보여 준다.
// FP-322 비밀번호 확인 단계를 없앴다. 탭을 열면 바로 MEM-01(가린 값)을 불러오고, 원래 값은 내 정보 카드의 [표시]로만 받는다.
export default function MyProfileTab() {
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

  // 계정 정보(이메일·닉네임 등)를 저장하면 내 정보를 다시 불러온다. 내 정보 카드도 key로 새로 그려 [표시]로 받아 둔 옛 원래 값을 버린다.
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
        <MyProfileCard key={reloadKey} profile={profile} />
        {/* N-04-7 회원 탈퇴는 계정 관리 카드 안에 있다(FP-259). */}
        <AccountManageCard currentNickname={profile.nickname} onSaved={handleSaved} />
      </div>
    </>
  )
}
