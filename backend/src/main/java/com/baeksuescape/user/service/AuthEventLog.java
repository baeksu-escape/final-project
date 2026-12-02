package com.baeksuescape.user.service;

import java.util.function.Function;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

import com.baeksuescape.global.exception.ApiException;
import com.baeksuescape.global.log.SystemLogService;

// FP-299 N-28-1 인증·회원 시스템 로그 — 업무를 이 안의 트랜잭션에서 끝내고(커밋·롤백 뒤 커넥션을 돌려준 다음) 그 결과의 로그 한 줄을 남긴다.
// 트랜잭션 안에서 로그(REQUIRES_NEW)를 남기면 요청 하나가 커넥션 두 개를 쥐어, 몰린 요청이 풀을 바닥낸다(PR #173). 그래서 부르는 쪽은 트랜잭션 밖에서 부른다.
// 업무는 남길 로그를 Draft에 적어 두고(성공이면 끝에, 거절이면 예외를 던지기 직전에), 트랜잭션이 끝난 뒤 그 한 줄을 저장한다.
// 로그 저장이 실패해도 SystemLogService가 예외를 삼키므로 응답(성공·오류)은 바뀌지 않는다. 글에는 가린 아이디(maskLoginId)만 넣는다.
// 사용 예: return authLog.run(draft -> { ...; draft.set(SystemLogService.Type.AUTH, "auth-service", "…(ab***)", userId); return result; });
@Component
public class AuthEventLog {

    // 로그 출처(SYSTEM_LOG.SOURCE) — 기존 인증 로그(AuthService.LOG_SOURCE)·회원 로그(MyPageService·WithdrawalService)와 같은 값.
    public static final String AUTH_SOURCE = "auth-service";
    public static final String MEMBER_SOURCE = "member-service";

    private final SystemLogService systemLog;
    private final TransactionOperations transaction;

    @Autowired
    public AuthEventLog(SystemLogService systemLog, PlatformTransactionManager transactionManager) {
        this(systemLog, new TransactionTemplate(transactionManager));
    }

    // 테스트에서 트랜잭션 없이 쓸 때(TransactionOperations.withoutTransaction()).
    public AuthEventLog(SystemLogService systemLog, TransactionOperations transaction) {
        this.systemLog = systemLog;
        this.transaction = transaction;
    }

    // 남길 로그 한 줄. 여러 번 적으면 마지막 것만 남긴다. 적지 않으면 아무것도 남기지 않는다.
    public static final class Draft {
        private SystemLogService.Type type;
        private String source;
        private String message;
        private Long userId;

        public void set(SystemLogService.Type type, String source, String message, Long userId) {
            this.type = type;
            this.source = source;
            this.message = message;
            this.userId = userId;
        }
    }

    // 업무를 한 트랜잭션으로 실행한다(예외면 되돌림, 예전 @Transactional과 같음). 끝난 뒤 Draft의 로그를 남기고 결과·예외를 그대로 넘긴다.
    public <T> T run(Function<Draft, T> work) {
        Draft draft = new Draft();
        try {
            return transaction.execute(status -> work.apply(draft));
        } finally {
            write(draft);
        }
    }

    // run과 같되 ApiException이면 되돌리지 않고 커밋한 뒤 던진다(예전 @Transactional(noRollbackFor = ApiException.class)과 같음 — 틀린 코드의 시도 횟수 저장 등).
    public <T> T runCommittingApiErrors(Function<Draft, T> work) {
        Draft draft = new Draft();
        try {
            Outcome<T> outcome = transaction.execute(status -> {
                try {
                    return new Outcome<>(work.apply(draft), null);
                } catch (ApiException e) {
                    return new Outcome<>(null, e);
                }
            });
            if (outcome.error() != null) throw outcome.error();
            return outcome.value();
        } finally {
            write(draft);
        }
    }

    // 트랜잭션이 없는 곳(이미 끝났거나 한 문장 저장)에서 바로 한 줄을 남긴다.
    public void record(SystemLogService.Type type, String source, String message, Long userId) {
        systemLog.record(type, source, message, userId);
    }

    private void write(Draft draft) {
        if (draft.message != null) systemLog.record(draft.type, draft.source, draft.message, draft.userId);
    }

    private record Outcome<T>(T value, ApiException error) {
    }
}
