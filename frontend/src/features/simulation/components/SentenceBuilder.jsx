import { MoneyInput } from '../../../common/components/index.js'
import { MONEY_FIELDS, SLIDER_FIELDS, formatSigned } from '../adapters/simulationAdapter.js'
import { SENTENCE_LINES, exactWonText } from './sentenceLines.js'

// N-18-2·N-18-3 문장형 조건 — "간편결제를 한 달에 [10건] 쓰고, 최근 1년 연체가 [0회]라면, 점수는 753점이 돼요."
// 값 칩을 누르면 바로 아래에 조절 칸(−/+·빠른 선택 또는 금액 칸)이 열린다. 한 번에 한 줄만 열린다.
// 입력 범위·검사·계산은 기존 adapter·useSimulation 그대로이고, 이 부품은 값을 보여 주고 바꾸는 화면만 맡는다.
const FIELD = Object.fromEntries(SLIDER_FIELDS.map((field) => [field.key, field]))
const MONEY_MAX = Object.fromEntries(MONEY_FIELDS.map((field) => [field.key, field.max]))
const MONEY_LABELS = { cardLimitAmount: '카드 한도', cardMonthlyUsage: '월 카드 사용액', loanBalance: '대출 잔액', privateLenderBalance: '대부업 대출 잔액' }

// 금액 칩 글자 — 입력한 값 그대로(반올림 없음): 1억 2000만 원, 8만 8888원, 9999억 9999만 9999원
const moneyText = (value) => (Number.isSafeInteger(value) ? exactWonText(value) : '선택하기')
// 값 뒤 말 — 조사("이고,"·"라면,")는 값에 붙여 "1회이고,", 나머지("쓰고,")는 띄어 "10건 쓰고,"
const glue = (text) => (/^(이고|라면)/.test(text) ? text : ` ${text}`)
const countText = (key, value) => (Number.isInteger(value) ? `${value}${FIELD[key].unit}` : '선택하기')

// 값 칩 — 누르면 아래 조절 칸이 열린다. 바뀐 값(내 현재 값과 다름)은 진하게
function ValueChip({ text, open, changed, empty, error, onClick, controls }) {
  return (
    <button type="button" className={`sim-chip-value${open ? ' is-open' : ''}${changed ? ' is-changed' : ''}${empty ? ' is-empty' : ''}${error ? ' is-error' : ''}`}
      aria-expanded={open} aria-controls={controls} onClick={onClick}>{text}</button>
  )
}

//   lines: 보여 줄 줄(SENTENCE_LINES 중), openId: 조절 칸이 열린 줄, focusIds: 예시 값을 넣어 강조할 줄
//   outcome: { score, delta, pending } — 마지막 줄 점수(계산 전·바꾼 값 없음이면 지금 점수)
export default function SentenceBuilder({ lines, values, baseline, inputErrors, openId, focusIds, onToggle, onChange, onAdd, onReset, onResetLine, onRemove, addedIds = [], canReset, outcome }) {
  const changedKey = (key) => values[key] !== baseline?.[key]
  return (
    <div className="sim-sentence">
      {lines.map((line, index) => {
        const last = index === lines.length - 1
        const open = openId === line.id
        const panelId = `sim-edit-${line.id}`
        const error = line.keys.map((key) => inputErrors[key]).find(Boolean)
        // 값을 바꾸거나 붙인 줄에는 도구가 늘 보이고, 손대지 않은 처음 줄은 마우스를 올릴 때만 보인다
        const lineChanged = line.keys.some(changedKey)
        const quiet = !lineChanged && !addedIds.includes(line.id)
        // 내가 값을 입력해 바꾼 줄만 흐리게(처음 값 그대로인 줄은 선명) — 올리거나 조절 칸을 열면 다시 선명
        const lineDone = lineChanged && !line.keys.some((key) => (line.money ? !Number.isSafeInteger(values[key]) : !Number.isInteger(values[key])))
        const chipFor = (key) => (
          <ValueChip key={key} text={line.money ? moneyText(values[key]) : countText(key, values[key])} open={open} controls={panelId}
            changed={changedKey(key)} empty={line.money ? !Number.isSafeInteger(values[key]) : !Number.isInteger(values[key])} error={Boolean(inputErrors[key])} onClick={() => onToggle(line.id)} />
        )
        return (
          <div key={line.id} id={`sim-field-${line.keys[0]}`} className={`sim-line${focusIds.includes(line.id) ? ' is-focus' : ''}${lineDone ? ' sim-line--done' : ''}${open ? ' is-open' : ''}`}>
            <div className="sim-line__main">
            <p className="sim-line__text">
              {line.id === 'card'
                ? <>카드 한도 {chipFor('cardLimitAmount')} 중 한 달에 {chipFor('cardMonthlyUsage')}를 {line.after[last ? 1 : 0]}</>
                : <>{line.before} {chipFor(line.keys[0])}{glue(line.after[last ? 1 : 0])}</>}
            </p>
            {/* 문장 바로 옆 — [↺ 기본값으로]는 값을 바꾼 줄에만, [×]는 이 조건을 문장에서 빼고 값도 내 현재 값으로 돌린다 */}
            <div className={`sim-line__tools${quiet ? ' is-quiet' : ''}`}>
              <button type="button" className="sim-line__tool sim-line__tool--icon" onClick={() => onRemove(line)} aria-label={`${line.chip} 조건 삭제`} title="이 조건 빼기">
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg>
              </button>
            </div>
            </div>
            {open && (
              <div id={panelId} className={`sim-edit${line.money && line.keys.length > 1 ? ' sim-edit--pair' : ''}`} role="group" aria-label={`${line.chip} 조절`}>
                {line.money ? line.keys.map((key) => (
                  <div key={key} className="sim-edit__money">
                    <MoneyInput label={MONEY_LABELS[key]} value={values[key]} onChange={(v) => onChange(key, v)} error={inputErrors[key]} placeholder="미입력" max={MONEY_MAX[key]}
                      onBlur={() => { if (MONEY_MAX[key] !== undefined && values[key] > MONEY_MAX[key] && values[key] !== baseline?.[key]) onChange(key, MONEY_MAX[key]) }} />
                    <span className="sim-hint">내 현재 값 {Number.isSafeInteger(baseline?.[key]) ? `${baseline[key].toLocaleString('ko-KR')}원` : '없음'}{MONEY_MAX[key] !== undefined && ` · 최대 ${MONEY_MAX[key].toLocaleString('ko-KR')}원`}</span>
                  </div>
                )) : <Stepper field={FIELD[line.keys[0]]} value={values[line.keys[0]]} base={baseline?.[line.keys[0]]} presets={line.presets}
                  error={inputErrors[line.keys[0]]} onChange={(v) => onChange(line.keys[0], v)} />}
                {line.id === 'card' && Number.isInteger(values.cardLimitAmount) && values.cardLimitAmount > 0 && Number.isInteger(values.cardMonthlyUsage)
                  && <span className="sim-hint">카드 한도 사용률 <b className="num">{Math.round((values.cardMonthlyUsage / values.cardLimitAmount) * 100)}%</b></span>}
                {/* 값을 바꾼 줄에만 — 이 줄만 내 현재 값으로 되돌린다(12/02 문장 옆에서 이쪽으로 옮김) */}
                <div className="sim-edit__actions">
                  {/* 값을 바꾼 줄에만 — 이 줄만 내 현재 값으로 되돌린다 */}
                  {lineChanged && (
                  <button type="button" className="sim-edit__reset" onClick={() => onResetLine(line)} aria-label={`${line.chip} 기본값으로 되돌리기`}>
                    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M3 12a9 9 0 1 0 3-6.7M3 4v5h5" /></svg>
                    기본값으로
                  </button>
                )}
                  {/* 확인 — 조절 칸을 닫는다(값은 이미 문장에 반영돼 있다) */}
                  <button type="button" className="sim-edit__ok" onClick={() => onToggle(line.id)}>확인</button>
                </div>
              </div>
            )}
            {!open && error && <p className="sim-line__error">{error}</p>}
          </div>
        )
      })}
      {/* 마지막 줄 — 바꾼 조건으로 계산한 점수. 계산 중·실패·그대로를 같은 자리에서 알린다 */}
      <div className="sim-line__result-row">
      <p className="sim-line__text sim-line__result" aria-live="polite">
        점수는 <b className={`sim-score${outcome.pending ? ' is-pending' : ''}`}>{outcome.score ?? '—'}</b>점이 돼요.
        {Number.isFinite(outcome.delta) && outcome.delta !== 0 && (
          <span className={outcome.delta > 0 ? 'sim-delta is-up' : 'sim-delta is-down'}>{outcome.delta > 0 ? '↑' : '↓'} {formatSigned(Math.abs(outcome.delta)).replace('+', '')}점</span>
        )}
        {outcome.pending && <span className="sim-hint sim-line__state">계산하는 중…</span>}
      </p>
      </div>

      <div className="sim-add">
        <span className="sim-add__label">조건 더하기</span>
        <div className="sim-add__chips">
          {SENTENCE_LINES.filter((line) => !lines.includes(line)).map((line) => (
            <button key={line.id} type="button" className="sim-add__chip" onClick={() => onAdd(line.id)}>+ {line.chip}</button>
          ))}
        </div>
        {/* 전체 초기화 — 하단 컨트롤 줄 오른쪽(결과 문장에서 떨어뜨림). 처음 상태면 옅은 회색(누를 수 없음), 바꾼 조건이 있으면 진한 면 + 흰 글씨 */}
        <button type="button" className={`sim-reset${canReset ? ' is-active' : ''}`} disabled={!canReset} onClick={onReset}>
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M3 12a9 9 0 1 0 3-6.7M3 4v5h5" /></svg>
          전체 초기화
        </button>
      </div>
    </div>
  )
}

// 횟수·개월 조절 — 이름·현재 값 → [−] 값 [+] → 빠른 선택. 저장된 현재 값이 화면 범위보다 크면 그 값까지 올릴 수 있다(기존 규칙)
function Stepper({ field, value, base, presets, error, onChange }) {
  const max = Math.max(field.max, Number.isInteger(base) ? base : field.max)
  const now = Number.isInteger(value) ? value : null
  const step = (d) => onChange(Math.min(max, Math.max(field.min, (now ?? field.min) + d)))
  return (
    <div className="sim-edit__count">
      <div className="sim-edit__head">
        <span className="sim-edit__label">{field.label}</span>
        <span className="sim-hint">내 현재 값 {Number.isInteger(base) ? `${base}${field.unit}` : '없음'} · {field.min}~{field.max}{field.unit}</span>
      </div>
      <div className="sim-edit__row">
        <div className="sim-stepper">
          <button type="button" aria-label={`${field.label} 줄이기`} disabled={now !== null && now <= field.min} onClick={() => step(-1)}>−</button>
          <b className="num">{now === null ? '—' : now}<small>{field.unit}</small></b>
          <button type="button" aria-label={`${field.label} 늘리기`} disabled={now !== null && now >= max} onClick={() => step(1)}>+</button>
        </div>
        <div className="sim-presets" role="group" aria-label={`${field.label} 빠른 선택`}>
          {presets.map((preset) => (
            <button key={preset} type="button" aria-pressed={now === preset} onClick={() => onChange(preset)}>{preset}{field.unit}</button>
          ))}
        </div>
      </div>
      {error && <p className="field-error">{error}</p>}
    </div>
  )
}
