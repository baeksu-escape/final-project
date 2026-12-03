import { Card } from '../../../common/components/index.js'
import { JOB_TYPE_LABELS } from '../../../common/config/jobTypes.js'

// 값이 없는 항목(새 가입자의 닉네임·가입일 등)에 보일 문자.
const EMPTY_VALUE = '-'
// 휴대폰을 등록하지 않은 계정(휴대폰 null)에 보일 문구.
const NO_PHONE = '등록 안 함'
// 직군을 아직 고르지 않은 계정(jobType null)에 보일 문구.
const NO_JOB_TYPE = '직군 미선택'

// N-04-1 내 정보 카드 — 7개 항목을 보여 준다. 이름·휴대폰·이메일은 서버가 가려서 보낸 값(MEM-01)을 그대로 쓴다.
// FP-322 비밀번호를 확인하고 원래 값을 보여 주던 [가림 해제]·[숨기기]/[표시](N-04-2, MEM-02)를 없앴다. 늘 가린 값만 보인다.
export default function MyProfileCard({ profile }) {
  const items = [
    ['아이디', profile.loginId],
    ['닉네임', profile.nickname],
    ['이름', profile.name],
    ['휴대폰', profile.phone ?? NO_PHONE],
    ['이메일', profile.email],
    ['가입일', profile.joinedAt],
    ['직군', JOB_TYPE_LABELS[profile.jobType] ?? NO_JOB_TYPE],
  ]

  // FP-259 제목 줄 — 공통 Card title은 글자만 받아 card__title로 직접 그린다(제목 줄 마크업은 그대로 둔다).
  const head = (
    <div className="my-profile-card__head">
      <h2 className="card__title">내 정보</h2>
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
