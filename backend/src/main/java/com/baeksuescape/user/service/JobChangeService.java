package com.baeksuescape.user.service;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.baeksuescape.assessment.dto.ScoreDtos;
import com.baeksuescape.assessment.mapper.AssessmentMapper;
import com.baeksuescape.assessment.service.ScoreCalculationService;
import com.baeksuescape.global.exception.ApiException;
import com.baeksuescape.global.exception.ErrorResponse.FieldErrorItem;
import com.baeksuescape.global.log.SystemLogService;
import com.baeksuescape.user.dto.MyPageDtos;
import com.baeksuescape.user.dto.UserAccount;
import com.baeksuescape.user.mapper.FinancialInputMapper;
import com.baeksuescape.user.mapper.UserAccountMapper;

// MEM-09 N-04-8 직군 변경 확정(FP-322) — 마이페이지에서 고른 새 직군은 [점수 산출하기]를 마쳐야 바뀐다.
// 입력 행은 회원+기준월로만 나뉘어(직군 구분 없음) 새 직군 값을 미리 저장하면 기존 입력을 덮어쓴다. 그래서 화면은 새 값을 브라우저에만 두고,
// 여기서 한 트랜잭션으로 직군 변경 → 입력 저장(INP-02) → 점수 산출(RPT-01)을 한다. SCORED가 아니거나 오류가 나면 모두 되돌린다.
@Service
public class JobChangeService {

    private static final String SCORED = "SCORED";

    private final DataInputUsers users;
    private final UserAccountMapper userMapper;
    private final FinancialInputMapper inputMapper;
    private final FinancialInputService financialInput;
    private final ScoreCalculationService scoreCalculation;
    private final AssessmentMapper assessmentMapper;
    private final SystemLogService systemLog;
    private final TransactionTemplate transaction;

    public JobChangeService(DataInputUsers users, UserAccountMapper userMapper, FinancialInputMapper inputMapper, FinancialInputService financialInput,
            ScoreCalculationService scoreCalculation, AssessmentMapper assessmentMapper, SystemLogService systemLog,
            PlatformTransactionManager transactionManager) {
        this.users = users;
        this.userMapper = userMapper;
        this.inputMapper = inputMapper;
        this.financialInput = financialInput;
        this.scoreCalculation = scoreCalculation;
        this.assessmentMapper = assessmentMapper;
        this.systemLog = systemLog;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    // 확정 결과 — 응답과, 이번 요청으로 실제로 바뀐 경우의 이전 직군·아이디(로그용, 재전송·산출 불가면 null).
    private record Outcome(ScoreDtos.ScoreResponse response, String fromJobType, String loginId) {
    }

    // 바꾼 경우에만 커밋한 뒤 SYSTEM_LOG INFO에 가린 아이디·직군 코드를 남긴다(되돌린 변경이 로그에 남지 않게 트랜잭션 밖에서).
    public ScoreDtos.ScoreResponse change(long userId, MyPageDtos.JobChange request) {
        Outcome outcome = transaction.execute(status -> {
            Outcome result = changeInTransaction(userId, request);
            if (!SCORED.equals(result.response().gradeStatusCode())) {
                status.setRollbackOnly();
                return new Outcome(result.response(), null, null);
            }
            return result;
        });
        if (outcome.fromJobType() != null) {
            systemLog.record(SystemLogService.Type.INFO, "member-service",
                    "직군 변경 " + outcome.fromJobType() + " → " + request.jobType() + " (" + SystemLogService.maskLoginId(outcome.loginId()) + ")",
                    userId);
        }
        return outcome.response();
    }

    private Outcome changeInTransaction(long userId, MyPageDtos.JobChange request) {
        users.lock(userId);
        String requestId = request == null ? null : request.requestId();
        // 네트워크 오류로 같은 요청 번호를 다시 보낸 경우 — 처음 결과(또는 다른 회원이면 409)를 그대로 준다. 직군은 처음 요청 때 이미 바뀌었다.
        if (requestId != null && assessmentMapper.selectByRequestId(requestId) != null) {
            return new Outcome(scoreCalculation.calculate(userId, requestId), null, null);
        }
        UserAccount user = users.requireUserWithJob(userId);
        String current = user.getWorkerTypeCode();
        String next = request == null ? null : request.jobType();
        if (next == null || !MyPageService.JOB_TYPES.contains(next)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "직군을 선택해 주세요.",
                    List.of(new FieldErrorItem("jobType", "직군을 선택해 주세요.")));
        }
        if (next.equals(current)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SAME_JOB_TYPE", MyPageService.SAME_JOB_TYPE_MESSAGE,
                    List.of(new FieldErrorItem("jobType", MyPageService.SAME_JOB_TYPE_MESSAGE)));
        }
        checkBaseMonth(userId, request);
        if (userMapper.updateWorkerTypeFrom(userId, current, next, users.now()) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "JOB_TYPE_ALREADY_SELECTED", "이미 직군이 바뀌었습니다. 새로고침해 주세요.");
        }
        financialInput.save(userId, request.input());
        // 요청 번호 형식 오류(400)·입력 미완료(409)는 여기서 예외로 나와 위 변경·저장까지 모두 되돌린다.
        return new Outcome(scoreCalculation.calculate(userId, requestId), current, user.getLoginId());
    }

    // 점수는 저장한 기준월 중 가장 최근 달로 계산한다(RPT-01). 새 입력이 그보다 앞 달이면 옛 직군 입력으로 계산되므로 막는다.
    private void checkBaseMonth(long userId, MyPageDtos.JobChange request) {
        String baseMonth = request.input() == null ? null : request.input().baseMonth();
        if (baseMonth == null || !DataInputRules.isValidMonth(baseMonth)) {
            return;   // 빈 값·형식 오류는 INP-02 검사(FinancialInputService.save)가 칸 오류로 알린다.
        }
        List<String> saved = inputMapper.selectSavedBaseMonths(userId);
        String latest = saved.isEmpty() ? null : saved.get(saved.size() - 1);
        if (latest != null && baseMonth.compareTo(latest) < 0) {
            String message = "직군을 바꿀 때는 기준월을 " + latest + " 이후로 입력해 주세요.";
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", message, List.of(new FieldErrorItem("baseMonth", message)));
        }
    }
}
