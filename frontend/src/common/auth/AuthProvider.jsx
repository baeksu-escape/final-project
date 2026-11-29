import { useCallback, useEffect, useMemo, useState } from 'react'
import { requestLogin, requestLogout, requestMe } from '../api/authApi.js'
import { UNAUTHORIZED_EVENT } from '../api/client.js'
import { clearSessionDrafts } from './sessionDrafts.js'
import { AuthContext } from './AuthContext.js'
import { tokenStorage } from './tokenStorage.js'

// 로그인하지 않은 상태의 기본값.
const ANONYMOUS = { status: 'anonymous', user: null }

// N-01 로그인 상태 제공자 — 토큰 보관·삭제와 현재 사용자 정보를 관리한다. 새로고침하면 저장된 토큰으로 사용자를 다시 불러온다.
export default function AuthProvider({ children }) {
  const [auth, setAuth] = useState(() => (tokenStorage.get() ? { status: 'loading', user: null } : ANONYMOUS))
  // N-04-7 다음 로그인 화면에 한 번 띄울 알림(예: 회원 탈퇴 뒤 '탈퇴를 마쳤습니다.'). 로그인 화면이 꺼내 쓰고 clearNotice로 비운다.
  // 화면 이동 state로 넘기면, 로그아웃 직후 라우트 가드가 로그인 화면으로 다시 보내면서 그 state를 덮어쓸 수 있어 여기에 맡긴다.
  const [notice, setNotice] = useState('')

  // 새로고침 시 저장된 토큰이 있으면 내 정보를 다시 불러와 로그인 상태를 복원한다. 실패하면 로그아웃 상태로 둔다.
  useEffect(() => {
    if (!tokenStorage.get()) return undefined
    let cancelled = false
    requestMe()
      .then(({ user }) => {
        if (!cancelled) setAuth({ status: 'authenticated', user })
      })
      .catch(() => {
        if (!cancelled) setAuth(ANONYMOUS)
      })
    return () => {
      cancelled = true
    }
  }, [])

  // API 모듈이 401을 받으면 로그아웃 상태로 바꾼다. 화면 이동은 라우트 가드가 한다.
  // FP-227 세션 만료는 같은 사람이 다시 로그인해 이어 쓸 수 있게 임시저장본을 남긴다(키에 회원 번호가 있어 다른 계정에는 보이지 않는다).
  useEffect(() => {
    const handleUnauthorized = () => setAuth(ANONYMOUS)
    window.addEventListener(UNAUTHORIZED_EVENT, handleUnauthorized)
    return () => window.removeEventListener(UNAUTHORIZED_EVENT, handleUnauthorized)
  }, [])

  // 로그인 API를 호출하고, 성공하면 토큰을 저장한 뒤 사용자 정보를 돌려준다. 실패하면 ApiError를 그대로 던진다.
  const login = useCallback(async (loginId, password) => {
    const { accessToken, user } = await requestLogin(loginId, password)
    tokenStorage.set(accessToken)
    setAuth({ status: 'authenticated', user })
    return user
  }, [])

  // N-01-6 소셜 로그인처럼 이미 받은 토큰과 사용자 정보로 로그인 상태를 만든다.
  const loginWithToken = useCallback((accessToken, user) => {
    tokenStorage.set(accessToken)
    setAuth({ status: 'authenticated', user })
  }, [])

  // 서버에 로그아웃을 알린 뒤 토큰을 지우고 로그아웃 상태로 바꾼다.
  // notice를 주면 로그아웃 상태와 같은 렌더에 알림을 맡겨 둔다. 그래서 가드가 로그인 화면으로 보낼 때 알림이 이미 있다(사용 예: logout({ notice: '탈퇴를 마쳤습니다.' })).
  // FP-308 redirectTo를 주면 로그인 상태를 바꾸지 않고 그 주소로 페이지를 새로 연다. 상태가 그대로라 가드가 로그인 화면을 잠깐 그리지 않는다.
  const logout = useCallback(async ({ notice: nextNotice, redirectTo } = {}) => {
    try {
      await requestLogout()
    } catch {
      // 서버 로그아웃이 실패해도 화면에서는 토큰을 지운다.
    }
    tokenStorage.clear()
    // FP-227 직접 로그아웃·탈퇴는 여러 사람이 쓰는 PC를 생각해 임시저장본(sessionDrafts.js 접두어 키)을 지운다. 회원 탈퇴도 이 logout을 거친다.
    clearSessionDrafts()
    if (redirectTo) {
      window.location.replace(redirectTo)
      return
    }
    setAuth(ANONYMOUS)
    setNotice(nextNotice ?? '')
  }, [])

  // 맡아 둔 알림을 비운다. 로그인 화면이 알림을 꺼낸 뒤 불러, 다음 로그아웃 때 다시 뜨지 않게 한다.
  const clearNotice = useCallback(() => setNotice(''), [])

  // 화면에 들고 있는 사용자 정보의 일부만 바꾼다(예: 직군 선택 저장 후 { jobType }). 서버 저장은 호출하는 쪽에서 한다.
  const updateUser = useCallback((patch) => {
    setAuth((prev) => (prev.user ? { ...prev, user: { ...prev.user, ...patch } } : prev))
  }, [])

  const value = useMemo(
    () => ({ ...auth, notice, login, loginWithToken, logout, updateUser, clearNotice }),
    [auth, notice, login, loginWithToken, logout, updateUser, clearNotice],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
