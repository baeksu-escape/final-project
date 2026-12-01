package com.baeksuescape.user.service;

import java.time.Clock;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.baeksuescape.global.config.AvenueProperties;
import com.baeksuescape.global.log.SystemLogService;
import com.baeksuescape.global.util.PiiCrypto;
import com.baeksuescape.user.dto.UserAccount;
import com.baeksuescape.user.mapper.VerificationCodeMapper;
import com.baeksuescape.user.service.email.EmailCodeSender;

// FP-295 N-01-3 비밀번호 10회 실패로 잠긴 일반 회원에게 본인 이메일로 알림 메일을 보낸다(FP-290에서 옮겨 옴). 인증코드와 같은 발송 기능(EmailCodeSender)을 쓴다.
//   - 관리자 계정(10회에도 잠기지 않음)과 관리자가 잠근 회원(ADMIN)에는 보내지 않는다.
//   - 잠금이 커밋된 뒤에 보낸다. 트랜잭션 안에서 불리면 커밋 뒤로 미루고, 되돌아가면 보내지 않는다.
//   - 발송이 실패해도 예외를 밖으로 내지 않는다(로그인 응답 423·잠금은 그대로). 시스템 로그에 WARN만 남기고, 주소 원문은 남기지 않는다.
//   - LOG·FIXED 모드는 발송기가 서버 기록만 남긴다.
//   - SMTP 모드에서 서비스 전체 하루 인증 메일 상한에 걸리면 보내지 않고 WARN만 남긴다. 알림 메일은 인증 기록을 만들지 않아 상한 수에는 들어가지 않는다.
@Component
public class AccountLockNotifier {

    // 알림을 보내지 않는 것(기존 생성자로 만든 AuthService·시험용).
    static final AccountLockNotifier NONE = new AccountLockNotifier(null, null, null);

    private final EmailCodeSender sender;
    private final PiiCrypto crypto;
    private final SystemLogService systemLog;
    // FP-295 SMTP 하루 전체 상한 판정용. null이면 상한을 보지 않는다(기존 3인자 생성자·시험).
    private final VerificationCodeMapper codeMapper;
    private final AvenueProperties properties;
    private final Clock clock;

    public AccountLockNotifier(EmailCodeSender sender, PiiCrypto crypto, SystemLogService systemLog) {
        this(sender, crypto, systemLog, null, null, null);
    }

    // FP-295 서비스 전체 하루 인증 메일 상한(EmailVerificationService.dailyGlobalLimitReached)에 걸리면 알림을 보내지 않는다.
    @Autowired
    public AccountLockNotifier(EmailCodeSender sender, PiiCrypto crypto, SystemLogService systemLog, VerificationCodeMapper codeMapper,
            AvenueProperties properties, Clock clock) {
        this.sender = sender;
        this.crypto = crypto;
        this.systemLog = systemLog;
        this.codeMapper = codeMapper;
        this.properties = properties;
        this.clock = clock;
    }

    // 이번 로그인 실패로 막 잠긴(AUTO_LOCKED) 계정에 알림을 보낸다. 잠금 종류가 10회 실패(AUTO_FAIL)인 일반 회원만.
    public void notifyAutoLocked(UserAccount account) {
        if (sender == null || account == null || account.isAdmin()) return;
        // 넘겨받은 계정은 잠그기 전에 읽은 값이라 상태가 아직 ACTIVE일 수 있다. 관리자 잠금만 아니면 이번 10회 실패 잠금이다.
        if (account.isLockedByAdmin()) return;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send(account);
                }
            });
            return;
        }
        send(account);
    }

    private void send(UserAccount account) {
        String masked = SystemLogService.maskLoginId(account.getLoginId());
        try {
            // FP-295 SMTP 모드에서 오늘 인증 메일이 상한이면 보내지 않고 WARN만(로그인 응답 423·잠금은 그대로).
            if (codeMapper != null && EmailVerificationService.dailyGlobalLimitReached(codeMapper, properties, clock)) {
                systemLog.record(SystemLogService.Type.WARN, AuthService.LOG_SOURCE,
                        EmailVerificationService.dailyLimitLogMessage(properties, "잠금 알림 메일 보내지 않음 (" + masked + ")"), account.getUserId());
                return;
            }
            String email = account.getEmailEnc() == null ? null : crypto.decrypt(account.getEmailEnc());
            if (email == null || email.isBlank()) return;
            sender.sendAccountLocked(email);
        } catch (RuntimeException e) {
            systemLog.record(SystemLogService.Type.WARN, AuthService.LOG_SOURCE, "잠금 알림 메일 발송 실패 (" + masked + ")", account.getUserId());
        }
    }
}
