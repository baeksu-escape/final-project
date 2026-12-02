import { useEffect, useState } from 'react'
import { createPortal } from 'react-dom'
import { Modal, Notice, SegmentedControl } from '../../../common/components/index.js'
import AdminStatsTable from '../../admin/components/AdminStatsTable.jsx'
import { groupLabel } from '../../admin/adminStatsCodes.js'
import { getGroupComparison } from '../api/groupComparisonApi.js'
import GlossaryTip from '../../ai/components/GlossaryTip.jsx'
import {
  AGE_BAND_ORDER,
  CELL_METRICS,
  DEFAULT_CELL_METRIC,
  DEFAULT_VIEW,
  VIEW_OPTIONS,
  WORKER_TYPE_ORDER,
  ageName,
  cellName,
  jobName,
} from '../groupComparisonCodes.js'
import AgeBandCards from './AgeBandCards.jsx'
import CardMatrix from './CardMatrix.jsx'
import GroupStripHeatmap from './GroupStripHeatmap.jsx'
import SelectedGroupPanel from './SelectedGroupPanel.jsx'

const VIEW_TITLES = Object.freeze({ GRID: '직군 × 연령별 한눈에 비교', WORKER_TYPE: '직군별 한눈에 비교', AGE_BAND: '연령대별 한눈에 비교' })

// FP-164 N-26-5~7 비교 분석 '같은 집단과 나란히 보기' 구역 — 동주 님 화면 틀(ComparisonPage, FP-253)의 내 위치 카드 아래에 둔다.
// ADM-04를 한 번 불러 보기 전환(직군 × 연령 / 직군별 / 연령대별)마다 다시 부르지 않는다. 집계 기준은 관리자 통계·내 위치와 같다.
// 세 보기 모두 카드형 셀 매트릭스(CardMatrix — 12/01 FP-318에 공통 HeatmapGrid 색 칸에서 바꿈, 칸에 표시할 값: 대안 점수·상승폭·보통 이상)이고,
// 칸을 누르면 선택한 집단 상세가 팝업으로 뜬다.
// 직군별·연령대별은 아래에 요약표(전체 행 포함, 명세 N-26-7)를 둔다.
// 12/01(FP-318) 위에 연령대 카드 2×2(사진·평균·직군 칩)를 더했다. 카드·직군 칩·색 칸 어디서 골라도 하나의 선택(selection)으로 묶여
// 오른쪽 상세 패널 하나에 나온다. 데이터는 같은 ADM-04 응답이라 호출이 늘지 않는다.
export default function GroupCompareSection() {
  const [state, setState] = useState({ data: null, error: null })
  const [view, setView] = useState(DEFAULT_VIEW)
  const [metricKey, setMetricKey] = useState(DEFAULT_CELL_METRIC)
  // 고른 집단 — { kind: 'GRID'(직군 × 연령) | 'AGE_BAND' | 'WORKER_TYPE', ageBandCode?, workerTypeCode? }. 아직 고르지 않았으면 내 칸(없으면 첫 칸).
  const [picked, setPicked] = useState(null)

  // 화면에 들어올 때 한 번 읽는다.
  useEffect(() => {
    let alive = true
    getGroupComparison()
      .then((data) => alive && setState({ data, error: null }))
      .catch((error) => alive && setState({ data: null, error }))
    return () => {
      alive = false
    }
  }, [])

  // 팝업이 열리거나 고른 집단이 바뀌면 팝업 스크롤을 맨 위로 — 이전 집단을 보던 아래쪽에서 열리지 않게
  useEffect(() => {
    if (picked) document.querySelector('.cmp-modal-root .modal__backdrop')?.scrollTo(0, 0)
  }, [picked])

  const { data, error } = state
  if (error) return <Notice type="warn">비교 정보를 불러오지 못했어요. 잠시 뒤 다시 시도해 주세요.</Notice>
  if (!data) {
    return (
      <p className="hint" role="status">
        비교 정보를 불러오는 중이에요…
      </p>
    )
  }
  if (!data.modelVersion) return <Notice>지금은 비교할 수 있는 점수가 없어요.</Notice>

  const me = data.me
  const metric = CELL_METRICS.find((item) => item.value === metricKey) ?? CELL_METRICS[0]
  const pick = (stats) => stats?.[metric.field] ?? null
  const findGroup = (groups, code) => groups.find((group) => group.groupCode === code)
  // 아직 고르지 않았으면 빈 선택 — 상세 패널을 숨기고 연령대 카드가 폭을 다 쓴다
  const selection = picked ?? {}
  const overallComparison = ['전체 평균 대비', data.overall.avgAltScore]

  // 오른쪽 패널에 넘길 집단·이름·비교 대상 — 무엇을 골랐는지(selection.kind)로 정한다(보기 전환과 상관없다). 고르기 전에는 null
  let panel = null
  if (selection.kind === 'GRID') {
    panel = {
      stats: data.grid.find((item) => item.workerTypeCode === selection.workerTypeCode && item.ageBandCode === selection.ageBandCode)?.stats,
      title: cellName(selection.workerTypeCode, selection.ageBandCode),
      comparisons: [
        overallComparison,
        [`${jobName(selection.workerTypeCode)} 평균 대비`, findGroup(data.byWorkerType, selection.workerTypeCode)?.avgAltScore],
        [`${ageName(selection.ageBandCode)} 평균 대비`, findGroup(data.byAgeBand, selection.ageBandCode)?.avgAltScore],
      ],
    }
  } else if (selection.kind === 'WORKER_TYPE') {
    panel = { stats: findGroup(data.byWorkerType, selection.workerTypeCode), title: jobName(selection.workerTypeCode), comparisons: [overallComparison] }
  } else if (selection.kind === 'AGE_BAND') {
    panel = { stats: findGroup(data.byAgeBand, selection.ageBandCode), title: ageName(selection.ageBandCode), comparisons: [overallComparison] }
  }

  const indexOf = (code) => [WORKER_TYPE_ORDER.indexOf(code.workerTypeCode), AGE_BAND_ORDER.indexOf(code.ageBandCode)]
  const groups = view === 'AGE_BAND' ? data.byAgeBand : data.byWorkerType

  return (
    // 제목·안내·연령대 카드·매트릭스·요약표를 흰 카드 하나에 담는다(12/01 FP-318). 틀은 공통 Card와 같은 클래스(card·card__title·card__body)라
    // 다른 카드와 패딩·여백이 같다. 제목에 id를 달아야 해서 Card 컴포넌트 대신 같은 마크업을 직접 쓴다.
    <section className="card cmp-section" aria-labelledby="group-compare-title">
      <h2 id="group-compare-title" className="card__title">같은 집단과 나란히 보기</h2>
      <div className="card__body">
      <p className="hint">
        {data.minGroupSize}명보다 적은 집단은 개인 점수가 드러나지 않게 숨겨요(—). 전체 평균 대안 점수<GlossaryTip term="대안 신용 점수" />는{' '}
        {data.overall.avgAltScore === null ? '—' : `${data.overall.avgAltScore.toFixed(1)}점`}이에요.
        {!me && " 내 점수가 없어 '나' 표시 없이 보여 드려요."}
      </p>

      {/* 위: 연령대 카드 2×2(폭 전체). 직종·칸을 고르면 그 집단 상세를 팝업으로 띄우고, 닫으면 선택을 지운다 */}
      <div className="cmp-block">
        <h3 className="cmp-block__title">연령대별로 보기</h3>
        <p className="hint">아래 직종을 누르면 그 연령대·직종 집단을 자세히 보여 드려요.</p>
        <AgeBandCards data={data} selection={selection} onSelect={setPicked} />
      </div>
      {/* body로 빼서 띄운다 — 화면 틀(움직임 효과의 transform)에 갇히면 딤이 본문 폭에서 잘려 경계선이 생긴다 */}
      {panel && createPortal(
        <div className="cmp-modal-root">
          <Modal open title={panel.title} onClose={() => setPicked(null)}>
            {panel.stats ? (
              <SelectedGroupPanel data={data} stats={panel.stats} title={panel.title} comparisons={panel.comparisons} inModal />
            ) : (
              <p className="hint">이 집단은 아직 보여 드릴 정보가 없어요.</p>
            )}
          </Modal>
        </div>,
        document.body,
      )}

      {/* 아래: 직군 × 연령별 한눈에 비교(위와 구분선). 칸을 누르면 그 집단 상세 팝업 */}
        <div className="cmp-block cmp-block--divided cmp-matrix">
          <h3 className="cmp-block__title">{VIEW_TITLES[view]}</h3>
          <div className="l-row cmp-controls">
            <SegmentedControl label="비교 보기" options={VIEW_OPTIONS} value={view} onChange={setView} />
            <span className="cmp-controls__metric">
              <span className="hint">칸에 표시할 값</span>
              <SegmentedControl label="칸에 표시할 값" options={CELL_METRICS} value={metric.value} onChange={setMetricKey} />
            </span>
          </div>
          <p className="hint">칸을 누르면 그 집단의 상세를 보여 드려요.</p>
          {view === 'GRID' ? (
            <CardMatrix
              rows={WORKER_TYPE_ORDER.map(jobName)}
              columns={AGE_BAND_ORDER.map(ageName)}
              data={WORKER_TYPE_ORDER.map((rowCode) =>
                AGE_BAND_ORDER.map((colCode) => {
                  const stats = data.grid.find((item) => item.workerTypeCode === rowCode && item.ageBandCode === colCode)?.stats
                  return { value: pick(stats), count: stats?.memberCount ?? 0 }
                }),
              )}
              myCell={me ? indexOf(me) : null}
              selectedCell={selection.kind === 'GRID' ? indexOf(selection) : null}
              onSelectCell={(row, col) => setPicked({ kind: 'GRID', workerTypeCode: WORKER_TYPE_ORDER[row], ageBandCode: AGE_BAND_ORDER[col] })}
              rowSummary={WORKER_TYPE_ORDER.map((code) => pick(findGroup(data.byWorkerType, code)))}
              colSummary={AGE_BAND_ORDER.map((code) => pick(findGroup(data.byAgeBand, code)))}
              totalSummary={pick(data.overall)}
              formatValue={metric.formatValue}
            />
          ) : (
            <GroupStripHeatmap
              groups={groups}
              groupName={(code) => groupLabel(view, code)}
              metric={metric}
              myCode={me ? (view === 'AGE_BAND' ? me.ageBandCode : me.workerTypeCode) : null}
              selectedCode={selection.kind === view ? (view === 'AGE_BAND' ? selection.ageBandCode : selection.workerTypeCode) : null}
              onSelect={(code) => setPicked(view === 'AGE_BAND' ? { kind: 'AGE_BAND', ageBandCode: code } : { kind: 'WORKER_TYPE', workerTypeCode: code })}
            />
          )}
          <p className="hint">
            <b className="cmx__me cmx__me--legend">나</b> 내가 속한 집단 · 최고·최저는 {view === 'GRID' ? '칸' : '대안 값'} 중 가장 높고 낮은 값 · — 인원이 적어 숨긴 값
          </p>
        </div>

      {view !== 'GRID' && (
        <div className="cmp-block cmp-block--divided">
          <h3 className="cmp-block__title">{view === 'AGE_BAND' ? '연령대별' : '직군별'} 요약표</h3>
          <AdminStatsTable groupBy={view} groups={[...groups, data.overall]} />
          <p className="hint">괄호 안 인원은 기존 점수도 있는 회원 수예요.</p>
        </div>
      )}
      </div>
    </section>
  )
}
