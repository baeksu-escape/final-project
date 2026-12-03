import { Link } from 'react-router-dom'
import { Button, Card } from '../../../common/components/index.js'
import { PATHS } from '../../../common/config/navigation.js'
import { formatSigned } from '../adapters/simulationAdapter.js'

// N-18-8 모델 계산에서 점수를 낮추는 쪽으로 계산된 요인 3개를 보여 준다. 재계산 응답(topReductionFactors)을 쓰며 원인을 뜻하지 않는다
// deductions가 null이면 아직 계산 전이다. 예시 값 점수는 시연 계산이며 실제 개선 효과를 보장하지 않는다.
export default function DeductionList({ deductions, onFill }) {
  return (
    <Card title="내 점수를 가장 많이 깎은 요인 3가지" className="sim-deductions">
      <p className="sim-hint">점수를 가장 많이 깎은 순서예요. 실제 원인과는 다를 수 있어요.{deductions?.some((item) => item.editable) && <> [예시 값 넣어 보기]를 누르면 위 문장에 바로 들어가요.</>}</p>
      {deductions === null ? <p className="sim-hint">재계산하면 감점 요인을 보여 드립니다. 위 문장에서 값을 바꿔 보세요.</p> : deductions.length === 0 ? <p className="sim-hint">감점 요인이 없습니다.</p> : (
        <ol className="sim-deduction-grid">
          {deductions.map((item, index) => (
            <li key={item.featureCode} className="sim-deduction">
              <div className="sim-row"><strong>{index + 1}. {item.label}</strong><strong className="sim-neg">{item.shapScore}점</strong></div>
              {item.editable ? (
                <>
                  <span className="sim-hint">바꿀 조건: {item.condition}</span>
                  <span>예시: {item.exampleText}{Number.isInteger(item.exampleScoreChange) && <> → 시연 예시 기준 <strong>{formatSigned(item.exampleScoreChange)}점</strong></>}</span>
                  <div><Button size="sm" variant="primary" onClick={() => onFill(item.example)}>예시 값 넣어 보기</Button></div>
                </>
              ) : item.linkKey ? (
                <span className="sim-hint"><Link to={PATHS[item.linkKey]}>{item.linkText}</Link></span>
              ) : (
                <span className="sim-hint">{item.hint}</span>
              )}
              {Number.isFinite(item.recoverScore) && (
                <span className="sim-hint">가장 좋은 값이면 최대 {formatSigned(item.recoverScore)}점 회복돼요 (참고용)</span>
              )}
            </li>
          ))}
        </ol>
      )}
      <Link to={PATHS.REPORT} className="sim-more">영역별 영향도 보러가기 ›</Link>
    </Card>
  )
}
