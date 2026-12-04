import { useState } from 'react'
import { Card } from '../../../common/components/index.js'
import { JOB_TYPE_LABELS } from '../../../common/config/jobTypes.js'
import { requestUnmaskProfile } from '../api/myPageApi.js'

// 값이 없는 항목(새 가입자의 닉네임·가입일 등)에 보일 문자.
const EMPTY_VALUE = '-'
// 휴대폰을 등록하지 않은 계정(휴대폰 null)에 보일 문구.
const NO_PHONE = '등록 안 함'
// 직군을 아직 고르지 않은 계정(jobType null)에 보일 문구.
const NO_JOB_TYPE = '직군 미선택'
// 가린 상태에서 안내 자리를 비워 두는 글자(줄바꿈 없는 공백) — [표시] 전후로 카드 높이가 같게 한다.
const BLANK = String.fromCharCode(160)

// N-04-1 내 정보 카드 — 7개 항목을 보여 준다. 이름·휴대폰·이메일은 처음에 서버가 가려서 보낸 값(MEM-01)을 쓴다.
// N-04-2 FP-322 [표시]를 누를 때만 MEM-02(비밀번호 확인 없음, 본인만)로 원래 값을 받아 보여 주고, [숨기기]를 누르면 그 값을 버리고 가린 값으로 돌아간다.
// 원래 값은 이 카드 상태에만 있어 탭·화면을 옮기면(카드가 사라지면) 함께 사라지고, 다시 열면 가린 값부터 보인다.
export default function MyProfileCard({ profile }) {
  const [unmasked, setUnmasked] = useState(null)
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')

  const shown = unmasked ?? profile
  const items = [
    ['아이디', profile.loginId],
    ['닉네임', profile.nickname],
    ['이름', shown.name],
    ['휴대폰', shown.phone ?? NO_PHONE],
    ['이메일', shown.email],
    ['가입일', profile.joinedAt],
    ['직군', JOB_TYPE_LABELS[profile.jobType] ?? NO_JOB_TYPE],
  ]

  // [표시]는 원래 값을 받아 보여 주고, [숨기기]는 받은 값을 버린다(다음 [표시]는 다시 요청한다).
  const toggle = async () => {
    setError('')
    if (unmasked) {
      setUnmasked(null)
      return
    }
    setPending(true)
    try {
      const { profile: original } = await requestUnmaskProfile()
      setUnmasked(original)
    } catch (unmaskError) {
      setError(unmaskError.message)
    } finally {
      setPending(false)
    }
  }

  // FP-259 제목 줄 — 버튼·안내를 제목 옆에 둬 값을 펼치거나 가려도 카드 높이가 그대로다. 공통 Card title은 글자만 받아 card__title로 직접 그린다.
  const head = (
    <div className="my-profile-card__head">
      <h2 className="card__title">내 정보</h2>
      <p className="my-profile-card__unmasked" role={error ? 'alert' : 'status'}>
        {error || (unmasked ? '원래 값 표시 중 · 탭·화면을 옮기면 다시 가려집니다' : BLANK)}
      </p>
      <button type="button" className="my-profile-card__unmask" onClick={toggle} disabled={pending}>
        {unmasked ? '숨기기' : '표시'}
      </button>
    </div>
  )

  return (
    <Card className="my-profile-card">
      {head}
      <dl className="my-profile-card__list">
        {items.map(([label, value]) => (
          <div key={label} className="my-profile-card__item">
            <dt className="my-profile-card__label">{label}</dt>
            <dd className="my-profile-card__value">{value ?? EMPTY_VALUE}</dd>
          </div>
        ))}
      </dl>
    </Card>
  )
}
