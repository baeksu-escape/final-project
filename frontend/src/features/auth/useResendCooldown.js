import { useEffect, useState } from 'react'
import { AUTH_ERROR_CODES, EMAIL_RESEND_WAIT_SECONDS } from './authConstants.js'

// FP-295 N-02-3 인증코드 재요청 대기 — 같은 이메일로 다시 받기까지 남은 초를 센다(서버 429 CODE_SEND_COOLDOWN과 같은 규칙).
// 보낸 이메일(target)과 지금 이메일이 같을 때만 남은 초를 준다. 다른 이메일로 바꾸면 바로 보낼 수 있다(서버도 이메일별로 센다).
// 사용 예:
//   const { secondsLeft, startCooldown, cooldownFromError } = useResendCooldown(email)
//   보낸 뒤 startCooldown(email) / 실패하면 cooldownFromError(email, error) / 버튼 disabled={secondsLeft > 0}
export default function useResendCooldown(email) {
  const [cooldown, setCooldown] = useState(null) // { target, until } — until은 밀리초 시각
  const [now, setNow] = useState(() => Date.now())

  // 대기 중에는 1초마다 다시 그리고, 끝나면 멈춘다.
  useEffect(() => {
    if (!cooldown) return undefined
    const timer = setInterval(() => {
      const current = Date.now()
      setNow(current)
      if (current >= cooldown.until) setCooldown(null)
    }, 1000)
    return () => clearInterval(timer)
  }, [cooldown])

  const secondsLeft = cooldown && cooldown.target === email ? Math.max(0, Math.ceil((cooldown.until - now) / 1000)) : 0

  const startCooldown = (target, seconds = EMAIL_RESEND_WAIT_SECONDS) => {
    const current = Date.now()
    setNow(current)
    setCooldown({ target, until: current + seconds * 1000 })
  }

  // 서버가 429 CODE_SEND_COOLDOWN을 주면 문구 끝 "N초 뒤"의 N으로 대기를 시작하고 true를 돌려준다. 다른 오류면 false.
  const cooldownFromError = (target, error) => {
    if (error?.data?.code !== AUTH_ERROR_CODES.CODE_SEND_COOLDOWN) return false
    const match = /(\d+)초 뒤/.exec(error.message ?? '')
    startCooldown(target, match ? Number(match[1]) : EMAIL_RESEND_WAIT_SECONDS)
    return true
  }

  return { secondsLeft, startCooldown, cooldownFromError }
}
