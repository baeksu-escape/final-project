import { useState } from 'react'
import { FieldError, TextInput } from '../../../common/components/index.js'
import { USE_MOCK } from '../../../common/config/env.js'
import { requestEmailCode, verifyEmailCode } from '../api/authFeatureApi.js'
import { MOCK_EMAIL_CODE } from '../mocks/authMockData.js'
import useResendCooldown from '../useResendCooldown.js'
import { isValidEmail } from '../validation.js'

// N-02·N-03 이메일 인증코드 발송·확인 — 회원가입, 비밀번호 찾기, 마이페이지(FP-93) 이메일 변경에서 함께 쓴다.
// 이메일 입력 칸은 부모 화면이 갖고, 이 컴포넌트는 [인증코드 받기] → 코드 입력 → [확인]만 맡는다.
// FP-259 12차 field(선택): 부모의 이메일 칸 — 넘기면 [인증코드 받기]와 한 줄(account-form__row)에 그린다. 인증을 마친 뒤에도 칸은 그대로 보인다.
// 사용 예:
//   const [verification, setVerification] = useState(null)   // { email, verificationToken }
//   <EmailVerification
//     email={email}
//     purpose={EMAIL_PURPOSES.SIGNUP}                         // SIGNUP | RESET_PASSWORD | CHANGE_EMAIL
//     verified={verification?.email === email}               // 인증받은 이메일과 지금 이메일이 같을 때만 완료
//     onVerified={setVerification}
//   />
//   extraBody: 요청에 함께 보낼 값(예: 비밀번호 찾기의 { loginId }). disabled: 발송을 막을 때.
//   이메일이 바뀌면 발송 전 상태로 돌아가므로 부모가 따로 초기화하지 않아도 된다.
export default function EmailVerification({ email, purpose, extraBody, disabled = false, verified = false, onVerified, field }) {
  const [sentTo, setSentTo] = useState(null)
  const [code, setCode] = useState('')
  const [notice, setNotice] = useState('')
  const [error, setError] = useState('')
  // FP-259 14차 인증코드 칸 형식 오류(6자리 아님) — 칸에 넘겨 빨간 테두리를 붙인다. 서버 오류는 아래 error 문구에 그대로 둔다.
  const [codeError, setCodeError] = useState('')
  const [pending, setPending] = useState(false)
  // FP-295 같은 이메일 재요청 대기(기본 60초). 보낸 뒤나 서버 429를 받으면 남은 초 동안 [받기]를 막는다.
  const { secondsLeft, startCooldown, cooldownFromError } = useResendCooldown(email)

  if (verified) {
    return (
      <div className="email-verification email-verification--verified">
        {field}
        <p className="email-verification__done" role="status">
          이메일 인증이 완료되었습니다.
        </p>
      </div>
    )
  }

  // 코드를 보낸 이메일과 지금 입력된 이메일이 같을 때만 코드 입력 칸을 보여 준다.
  const sent = sentTo !== null && sentTo === email
  const canSend = !disabled && !pending && secondsLeft === 0 && isValidEmail(email)

  const handleSend = async () => {
    setPending(true)
    setError('')
    setNotice('')
    try {
      const { expiresInSeconds } = await requestEmailCode({ ...extraBody, email, purpose })
      setSentTo(email)
      setCode('')
      setCodeError('')
      setNotice(`인증코드를 보냈습니다. ${Math.ceil(expiresInSeconds / 60)}분 안에 입력해 주세요.`)
      startCooldown(email)
    } catch (sendError) {
      cooldownFromError(email, sendError)
      setError(sendError.message)
    } finally {
      setPending(false)
    }
  }

  const handleVerify = async () => {
    if (!/^\d{6}$/.test(code)) {
      setError('')
      setCodeError('6자리 인증코드를 입력해 주세요.')
      return
    }
    setPending(true)
    setError('')
    try {
      const { verificationToken } = await verifyEmailCode({ ...extraBody, email, code, purpose })
      onVerified({ email, verificationToken })
    } catch (verifyError) {
      setError(verifyError.message)
    } finally {
      setPending(false)
    }
  }

  const sendButton = (
    <button type="button" className="email-verification__send" onClick={handleSend} disabled={!canSend}>
      {sent ? '인증코드 다시 받기' : '인증코드 받기'}
      {secondsLeft > 0 && ` (${secondsLeft}초)`}
    </button>
  )

  return (
    <div className="email-verification">
      {field ? (
        <div className="account-form__row">
          {field}
          {sendButton}
        </div>
      ) : (
        sendButton
      )}
      {sent && (
        <>
          {notice && (
            <p className="email-verification__notice" role="status">
              {notice}
            </p>
          )}
          {USE_MOCK && <p className="email-verification__mock-hint">개발용 mock 인증코드: {MOCK_EMAIL_CODE}</p>}
          {/* 격자 줄이라 [인증코드 확인]은 칸 아래 오류가 생겨도 입력 칸 옆에 있다. */}
          <div className="account-form__row account-form__row--grid">
            <TextInput
              label="인증코드"
              value={code}
              onChange={(value) => {
                setCode(value.replace(/\D/g, ''))
                setCodeError('')
              }}
              inputMode="numeric"
              autoComplete="one-time-code"
              maxLength={6}
              error={codeError}
            />
            <button type="button" className="email-verification__verify" onClick={handleVerify} disabled={pending}>
              인증코드 확인
            </button>
          </div>
        </>
      )}
      <FieldError message={error} />
    </div>
  )
}
