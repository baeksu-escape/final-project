package com.baeksuescape.user.service;

import static com.baeksuescape.user.service.UserFixtures.CLOCK;
import static com.baeksuescape.user.service.UserFixtures.CRYPTO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionOperations;

import com.baeksuescape.global.log.SystemLogMapper;
import com.baeksuescape.global.log.SystemLogService;
import com.baeksuescape.user.dto.UserAccount;
import com.baeksuescape.user.service.email.EmailCodeSender;

// FP-295 10회 실패 잠금 알림 메일 — 일반 회원만, 복호화한 본인 주소로 한 번, 실패해도 예외 없이 WARN(주소 없음), 트랜잭션 안이면 커밋 뒤.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AccountLockNotifierTest {

    @Mock
    private EmailCodeSender sender;
    @Mock
    private SystemLogMapper systemLogMapper;

    private AccountLockNotifier notifier;

    @BeforeEach
    void setUp() {
        notifier = new AccountLockNotifier(sender, CRYPTO, new SystemLogService(systemLogMapper, TransactionOperations.withoutTransaction(), CLOCK));
    }

    @Test
    void 일반_회원이_막_잠기면_복호화한_본인_주소로_알림을_보낸다() {
        // 넘겨받는 계정은 잠그기 전에 읽은 값이라 ACTIVE다.
        notifier.notifyAutoLocked(UserFixtures.user(7L, "employee"));
        verify(sender).sendAccountLocked("employee@example.com");
        assertThat(SystemLogAssertions.lines(systemLogMapper)).isEmpty();
    }

    @Test
    void 관리자_계정과_관리자가_잠근_회원과_이메일_없는_계정에는_보내지_않는다() {
        notifier.notifyAutoLocked(UserFixtures.account(1L, "admin01", UserAccount.ROLE_ADMIN, UserAccount.ACTIVE));
        UserAccount adminLocked = UserFixtures.account(8L, "locked01", UserAccount.ROLE_USER, UserAccount.LOCKED);
        adminLocked.setLockTypeCode(UserAccount.LOCK_ADMIN);
        notifier.notifyAutoLocked(adminLocked);
        UserAccount noEmail = UserFixtures.user(9L, "noemail1");
        noEmail.setEmailEnc(null);
        notifier.notifyAutoLocked(noEmail);
        notifier.notifyAutoLocked(null);
        AccountLockNotifier.NONE.notifyAutoLocked(UserFixtures.user(7L, "employee"));

        verify(sender, never()).sendAccountLocked(anyString());
        assertThat(SystemLogAssertions.lines(systemLogMapper)).isEmpty();
    }

    @Test
    void 발송이_실패해도_예외를_내지_않고_주소_없는_WARN만_남긴다() {
        willThrow(AuthErrors.emailSendFailed()).given(sender).sendAccountLocked(anyString());
        assertThatCode(() -> notifier.notifyAutoLocked(UserFixtures.user(7L, "employee"))).doesNotThrowAnyException();
        assertThat(SystemLogAssertions.lines(systemLogMapper)).containsExactly("WARN|잠금 알림 메일 발송 실패 (em***)|7");
        SystemLogAssertions.assertNoPersonalData(systemLogMapper, "employee@example.com", "@", "홍길동");
    }

    @Test
    void 트랜잭션_안에서_불리면_커밋된_뒤에_보내고_되돌아가면_보내지_않는다() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            notifier.notifyAutoLocked(UserFixtures.user(7L, "employee"));
            verify(sender, never()).sendAccountLocked(anyString());
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
            verify(sender).sendAccountLocked("employee@example.com");
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        TransactionSynchronizationManager.initSynchronization();
        try {
            notifier.notifyAutoLocked(UserFixtures.user(8L, "member02"));
            // 되돌아가면 afterCommit이 불리지 않는다.
            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
            verify(sender, never()).sendAccountLocked("member02@example.com");
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
