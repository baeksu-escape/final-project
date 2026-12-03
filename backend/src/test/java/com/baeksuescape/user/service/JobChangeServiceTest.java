package com.baeksuescape.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.baeksuescape.assessment.dto.AssessmentRows.AssessmentRow;
import com.baeksuescape.assessment.dto.ScoreDtos;
import com.baeksuescape.assessment.mapper.AssessmentMapper;
import com.baeksuescape.assessment.service.ScoreCalculationService;
import com.baeksuescape.global.exception.ApiException;
import com.baeksuescape.global.log.SystemLogService;
import com.baeksuescape.user.dto.DataInputDtos;
import com.baeksuescape.user.dto.MyPageDtos;
import com.baeksuescape.user.dto.UserAccount;
import com.baeksuescape.user.mapper.FinancialInputMapper;
import com.baeksuescape.user.mapper.UserAccountMapper;

// FP-322 MEM-09 N-04-8 직군 변경 확정 — 직군 변경·입력 저장·점수 산출을 한 트랜잭션으로 하고, SCORED일 때만 커밋한다.
// DB·점수 서버는 mock이고, 트랜잭션은 mock 트랜잭션 관리자가 받은 상태(rollback-only 여부)로 확인한다.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class JobChangeServiceTest {

    private static final String REQUEST_ID = "11111111-1111-4111-8111-111111111111";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 3, 10, 0);

    @Mock
    private DataInputUsers users;
    @Mock
    private UserAccountMapper userMapper;
    @Mock
    private FinancialInputMapper inputMapper;
    @Mock
    private FinancialInputService financialInput;
    @Mock
    private ScoreCalculationService scoreCalculation;
    @Mock
    private AssessmentMapper assessmentMapper;
    @Mock
    private SystemLogService systemLog;
    @Mock
    private PlatformTransactionManager transactionManager;

    private final SimpleTransactionStatus txStatus = new SimpleTransactionStatus();
    private JobChangeService service;

    @BeforeEach
    void setUp() {
        given(transactionManager.getTransaction(any())).willReturn(txStatus);
        UserAccount employee = UserFixtures.user(7L, "employee");
        employee.setWorkerTypeCode("EMPLOYEE");
        given(users.requireUserWithJob(7L)).willReturn(employee);
        given(users.now()).willReturn(NOW);
        given(inputMapper.selectSavedBaseMonths(7L)).willReturn(List.of("2026-09", "2026-10"));
        given(userMapper.updateWorkerTypeFrom(eq(7L), anyString(), anyString(), any())).willReturn(1);
        service = new JobChangeService(users, userMapper, inputMapper, financialInput, scoreCalculation, assessmentMapper, systemLog,
                transactionManager);
    }

    private static MyPageDtos.JobChange request(String jobType, String baseMonth) {
        DataInputDtos.FinancialInput input = new DataInputDtos.FinancialInput(jobType, baseMonth, null, null, null, null, null, null, null);
        return new MyPageDtos.JobChange(REQUEST_ID, jobType, input);
    }

    private static ScoreDtos.ScoreResponse response(String status, String reason) {
        return new ScoreDtos.ScoreResponse(null, REQUEST_ID, status, reason, null, new ScoreDtos.TraditionalResult("N", null, null));
    }

    private static String codeOf(Runnable action) {
        try {
            action.run();
            return "no error";
        } catch (ApiException e) {
            return e.getStatus().value() + " " + e.getCode();
        }
    }

    @Test
    void SCORED면_직군_변경_입력_저장_산출_순서로_하고_커밋한_뒤_로그를_남긴다() {
        MyPageDtos.JobChange request = request("FREELANCER", "2026-11");
        given(scoreCalculation.calculate(7L, REQUEST_ID)).willReturn(response("SCORED", null));

        assertThat(service.change(7L, request).gradeStatusCode()).isEqualTo("SCORED");

        InOrder order = inOrder(users, userMapper, financialInput, scoreCalculation, transactionManager, systemLog);
        order.verify(users).lock(7L);
        order.verify(userMapper).updateWorkerTypeFrom(7L, "EMPLOYEE", "FREELANCER", NOW);
        order.verify(financialInput).save(7L, request.input());
        order.verify(scoreCalculation).calculate(7L, REQUEST_ID);
        order.verify(transactionManager).commit(txStatus);
        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        order.verify(systemLog).record(eq(SystemLogService.Type.INFO), eq("member-service"), message.capture(), eq(7L));
        assertThat(message.getValue()).isEqualTo("직군 변경 EMPLOYEE → FREELANCER (em***)");
        assertThat(txStatus.isRollbackOnly()).isFalse();
    }

    @Test
    void 산출_불가면_모두_되돌리고_응답은_그대로_로그는_없다() {
        given(scoreCalculation.calculate(7L, REQUEST_ID)).willReturn(response("NOT_SCORABLE", "ALT_DATA_EMPTY"));

        ScoreDtos.ScoreResponse result = service.change(7L, request("FREELANCER", "2026-11"));

        assertThat(result.gradeStatusCode()).isEqualTo("NOT_SCORABLE");
        assertThat(result.notScorableReasonCode()).isEqualTo("ALT_DATA_EMPTY");
        assertThat(txStatus.isRollbackOnly()).isTrue();
        verify(systemLog, never()).record(any(), anyString(), anyString(), anyLong());
    }

    @Test
    void 입력_검사_오류면_예외로_되돌리고_점수는_내지_않는다() {
        willThrow(new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "입력값을 확인해 주세요.")).given(financialInput).save(eq(7L), any());

        assertThat(codeOf(() -> service.change(7L, request("FREELANCER", "2026-11")))).isEqualTo("400 INVALID_INPUT");
        verify(transactionManager).rollback(txStatus);
        verify(transactionManager, never()).commit(any(TransactionStatus.class));
        verify(scoreCalculation, never()).calculate(anyLong(), anyString());
        verify(systemLog, never()).record(any(), anyString(), anyString(), anyLong());
    }

    @Test
    void 같은_직군이나_틀린_직군은_400이고_아무것도_바꾸지_않는다() {
        assertThat(codeOf(() -> service.change(7L, request("EMPLOYEE", "2026-11")))).isEqualTo("400 SAME_JOB_TYPE");
        assertThat(codeOf(() -> service.change(7L, request("STUDENT", "2026-11")))).isEqualTo("400 INVALID_INPUT");
        verify(userMapper, never()).updateWorkerTypeFrom(anyLong(), anyString(), anyString(), any());
        verify(financialInput, never()).save(anyLong(), any());
    }

    @Test
    void 기준월이_저장된_가장_최근_기준월보다_앞이면_400() {
        ApiException error = org.junit.jupiter.api.Assertions.assertThrows(ApiException.class,
                () -> service.change(7L, request("FREELANCER", "2026-09")));
        assertThat(error.getCode()).isEqualTo("INVALID_INPUT");
        assertThat(error.getFieldErrors().get(0).field()).isEqualTo("baseMonth");
        assertThat(error.getMessage()).isEqualTo("직군을 바꿀 때는 기준월을 2026-10 이후로 입력해 주세요.");
        verify(userMapper, never()).updateWorkerTypeFrom(anyLong(), anyString(), anyString(), any());
    }

    @Test
    void 그사이_다른_요청이_직군을_바꿨으면_409() {
        given(userMapper.updateWorkerTypeFrom(eq(7L), anyString(), anyString(), any())).willReturn(0);
        assertThat(codeOf(() -> service.change(7L, request("FREELANCER", "2026-11")))).isEqualTo("409 JOB_TYPE_ALREADY_SELECTED");
        verify(financialInput, never()).save(anyLong(), any());
    }

    // 평가 행 하나(이 시험에서 쓰는 값만).
    private static AssessmentRow assessment(long assessmentId, long userId, String workerType, String status) {
        AssessmentRow row = new AssessmentRow();
        row.setAssessmentId(assessmentId);
        row.setUserId(userId);
        row.setWorkerTypeCode(workerType);
        row.setGradeStatusCode(status);
        return row;
    }

    // 처음 요청으로 직군이 이미 바뀐 상태(지금 직군 FREELANCER).
    private void givenChangedTo(String workerType) {
        UserAccount changed = UserFixtures.user(7L, "employee");
        changed.setWorkerTypeCode(workerType);
        given(users.requireUserWithJob(7L)).willReturn(changed);
    }

    @Test
    void 같은_직군_변경_요청을_다시_보내면_처음_결과를_주고_직군은_다시_바꾸지_않는다() {
        givenChangedTo("FREELANCER");
        AssessmentRow changeRow = assessment(20L, 7L, "FREELANCER", "SCORED");
        given(assessmentMapper.selectByRequestId(REQUEST_ID)).willReturn(changeRow);
        given(assessmentMapper.selectHistory(7L)).willReturn(List.of(changeRow, assessment(10L, 7L, "EMPLOYEE", "SCORED")));
        given(scoreCalculation.calculate(7L, REQUEST_ID)).willReturn(response("SCORED", null));

        assertThat(service.change(7L, request("FREELANCER", "2026-11")).gradeStatusCode()).isEqualTo("SCORED");
        verify(userMapper, never()).updateWorkerTypeFrom(anyLong(), anyString(), anyString(), any());
        verify(financialInput, never()).save(anyLong(), any());
        verify(systemLog, never()).record(any(), anyString(), anyString(), anyLong());
    }

    @Test
    void 평가가_하나뿐인_직군_변경도_재전송이면_처음_결과() {
        givenChangedTo("FREELANCER");
        AssessmentRow changeRow = assessment(20L, 7L, "FREELANCER", "SCORED");
        given(assessmentMapper.selectByRequestId(REQUEST_ID)).willReturn(changeRow);
        given(assessmentMapper.selectHistory(7L)).willReturn(List.of(changeRow));
        given(scoreCalculation.calculate(7L, REQUEST_ID)).willReturn(response("SCORED", null));

        assertThat(service.change(7L, request("FREELANCER", "2026-11")).gradeStatusCode()).isEqualTo("SCORED");
    }

    @Test
    void 일반_점수_산출의_요청_번호면_409_REQUEST_ID_CONFLICT이고_아무것도_바꾸지_않는다() {
        // (a) 직군을 바꾸기 전에 낸 일반 산출 — 평가 직군(EMPLOYEE)이 요청 직군(FREELANCER)과 다르다.
        AssessmentRow before = assessment(10L, 7L, "EMPLOYEE", "SCORED");
        given(assessmentMapper.selectByRequestId(REQUEST_ID)).willReturn(before);
        given(assessmentMapper.selectHistory(7L)).willReturn(List.of(before));
        assertThat(codeOf(() -> service.change(7L, request("FREELANCER", "2026-11")))).isEqualTo("409 REQUEST_ID_CONFLICT");

        // (b) 직군을 바꾼 뒤 낸 일반 산출 — 바로 앞 평가(직군 변경 확정)와 직군이 같다.
        givenChangedTo("FREELANCER");
        AssessmentRow after = assessment(30L, 7L, "FREELANCER", "SCORED");
        given(assessmentMapper.selectByRequestId(REQUEST_ID)).willReturn(after);
        given(assessmentMapper.selectHistory(7L))
                .willReturn(List.of(after, assessment(20L, 7L, "FREELANCER", "SCORED"), assessment(10L, 7L, "EMPLOYEE", "SCORED")));
        assertThat(codeOf(() -> service.change(7L, request("FREELANCER", "2026-11")))).isEqualTo("409 REQUEST_ID_CONFLICT");

        // (c) 산출 불가 평가 — 직군 변경은 SCORED만 남기므로 일반 산출의 것이다.
        AssessmentRow notScorable = assessment(40L, 7L, "FREELANCER", "NOT_SCORABLE");
        given(assessmentMapper.selectByRequestId(REQUEST_ID)).willReturn(notScorable);
        given(assessmentMapper.selectHistory(7L)).willReturn(List.of(notScorable, assessment(10L, 7L, "EMPLOYEE", "SCORED")));
        assertThat(codeOf(() -> service.change(7L, request("FREELANCER", "2026-11")))).isEqualTo("409 REQUEST_ID_CONFLICT");

        // (d) 다른 회원의 평가
        given(assessmentMapper.selectByRequestId(REQUEST_ID)).willReturn(assessment(50L, 8L, "FREELANCER", "SCORED"));
        assertThat(codeOf(() -> service.change(7L, request("FREELANCER", "2026-11")))).isEqualTo("409 REQUEST_ID_CONFLICT");

        verify(scoreCalculation, never()).calculate(anyLong(), anyString());
        verify(userMapper, never()).updateWorkerTypeFrom(anyLong(), anyString(), anyString(), any());
        verify(financialInput, never()).save(anyLong(), any());
        verify(systemLog, never()).record(any(), anyString(), anyString(), anyLong());
    }

    @Test
    void 저장된_입력이_없으면_기준월_제한이_없다() {
        given(inputMapper.selectSavedBaseMonths(7L)).willReturn(List.of());
        given(scoreCalculation.calculate(7L, REQUEST_ID)).willReturn(response("SCORED", null));
        assertThat(service.change(7L, request("SELF_EMPLOYED", "2026-01")).gradeStatusCode()).isEqualTo("SCORED");
        assertThat(codeOf(() -> service.change(7L, request("FREELANCER", null)))).isEqualTo("no error");
    }
}
