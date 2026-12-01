package com.baeksuescape.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.baeksuescape.admin.mapper.AdminAccountMapper;
import com.baeksuescape.global.exception.ApiException;
import com.baeksuescape.global.util.PiiCrypto;
import com.baeksuescape.global.util.PiiHmac;
import com.baeksuescape.user.QaItAccounts;
import com.baeksuescape.user.dto.AuthRequests;
import com.baeksuescape.user.dto.UserAccount;
import com.baeksuescape.user.mapper.UserAccountMapper;

/**
 * FP-297 PR #205 검수 비밀번호 재설정 순서·잠금 종류 제약을 실제 Oracle DB에서 확인하는 통합 테스트(-Ddb.it=true일 때만 실행).
 * 토큰이 맞을 때만 423·SAME_PASSWORD가 나오고 그때 토큰 사용이 되돌아가는지, 새 CK_APU_LOCK_TYPE이 LOCKED + 종류 NULL을 거절하는지 본다.
 * 재설정 서비스가 자기 트랜잭션을 커밋·되돌리는 것을 봐야 해서 @Transactional을 붙이지 않고, 만든 시험 계정(qa1127it)과 인증 기록은 끝나면 지운다.
 * alter_app_user_lock_type.sql(PR #205 검수 판)을 다시 실행한 DB에서 돌린다. 데모·시드 계정은 건드리지 않는다.
 */
@SpringBootTest
@EnabledIfSystemProperty(named = "db.it", matches = "true")
class PasswordResetLockTypeIT {

    private static final String NAME = "큐에이";
    private static final String NEW_PASSWORD = "qanewpass1130";

    @Autowired
    private AuthService authService;
    @Autowired
    private VerificationTokenService tokenService;
    @Autowired
    private UserAccountMapper userMapper;
    @Autowired
    private AdminAccountMapper adminMapper;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PiiCrypto crypto;
    @Autowired
    private PiiHmac hmac;
    @Autowired
    private Clock clock;
    @Autowired
    private JdbcTemplate jdbc;

    private final List<Long> created = new ArrayList<>();

    @AfterEach
    void removeTestAccounts() {
        for (Long userId : created) {
            jdbc.update("DELETE FROM VERIFICATION_CODE WHERE USER_ID = ?", userId);
            jdbc.update("DELETE FROM APP_USER WHERE USER_ID = ? AND LOGIN_ID LIKE '" + QaItAccounts.LOGIN_ID_PREFIX + "%'", userId);
        }
        created.clear();
    }

    private UserAccount newAccount() {
        UserAccount account = QaItAccounts.create(userMapper, passwordEncoder, crypto, hmac);
        created.add(account.getUserId());
        return account;
    }

    private static String emailOf(UserAccount account) {
        return account.getLoginId() + "@test.local";
    }

    // 확인을 마친 재설정 인증 기록 한 건을 넣고 토큰을 만든다. 돌려주는 값: [인증 번호, 토큰].
    private Object[] verifiedResetToken(UserAccount account) {
        String target = hmac.email(emailOf(account));
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        jdbc.update("INSERT INTO VERIFICATION_CODE (PURPOSE_CODE, CHANNEL_CODE, TARGET_HMAC, USER_ID, CODE_HASH, ATTEMPT_COUNT, EXPIRES_AT, VERIFIED_AT, CREATED_AT) "
                + "VALUES ('FIND_PASSWORD', 'EMAIL', ?, ?, 'it-unused', 0, ?, ?, ?)", target, account.getUserId(),
                Timestamp.valueOf(now.plusMinutes(10)), Timestamp.valueOf(now), Timestamp.valueOf(now));
        long verificationId = jdbc.queryForObject("SELECT MAX(VERIFICATION_ID) FROM VERIFICATION_CODE WHERE USER_ID = ?", Long.class, account.getUserId());
        return new Object[] { verificationId, tokenService.issue(verificationId, EmailPurpose.RESET_PASSWORD.dbCode(), target) };
    }

    // 토큰이 아직 쓰이지 않았는지(consume이 EXPIRES_AT을 지금으로 당기지 않았는지).
    private boolean unused(long verificationId) {
        Timestamp expiresAt = jdbc.queryForObject("SELECT EXPIRES_AT FROM VERIFICATION_CODE WHERE VERIFICATION_ID = ?", Timestamp.class, verificationId);
        return expiresAt.toLocalDateTime().isAfter(LocalDateTime.now(clock));
    }

    private String reset(UserAccount account, String token, String newPassword) {
        try {
            authService.resetPassword(new AuthRequests.PasswordReset(account.getLoginId(), emailOf(account), token, newPassword, NAME));
            return "OK";
        } catch (ApiException e) {
            return e.getStatus().value() + " " + e.getCode();
        }
    }

    @Test
    void 같은_비밀번호면_400이고_토큰은_남아_다른_비밀번호로_다시_재설정된다() {
        UserAccount account = newAccount();
        Object[] issued = verifiedResetToken(account);
        long verificationId = (Long) issued[0];
        String token = (String) issued[1];

        assertThat(reset(account, "wrong-token", QaItAccounts.PASSWORD)).isEqualTo("400 EMAIL_VERIFICATION_REQUIRED");
        assertThat(reset(account, "wrong-token", NEW_PASSWORD)).isEqualTo("400 EMAIL_VERIFICATION_REQUIRED");
        assertThat(reset(account, token, QaItAccounts.PASSWORD)).isEqualTo("400 SAME_PASSWORD");
        assertThat(unused(verificationId)).as("SAME_PASSWORD 뒤 토큰").isTrue();

        assertThat(reset(account, token, NEW_PASSWORD)).isEqualTo("OK");
        assertThat(unused(verificationId)).as("재설정 뒤 토큰").isFalse();
        assertThat(passwordEncoder.matches(NEW_PASSWORD, userMapper.selectById(account.getUserId()).getPasswordHash())).isTrue();
        assertThat(reset(account, token, "qaother1130")).as("같은 토큰 재사용").isEqualTo("400 EMAIL_VERIFICATION_REQUIRED");
    }

    @Test
    void 관리자가_잠근_회원은_토큰이_맞을_때만_423이고_토큰과_잠금이_그대로다() {
        UserAccount account = newAccount();
        Object[] issued = verifiedResetToken(account);
        long verificationId = (Long) issued[0];
        String token = (String) issued[1];
        assertThat(adminMapper.updateLocked(account.getUserId(), "QA 시험 잠금", LocalDateTime.now(clock))).isEqualTo(1);

        assertThat(reset(account, "wrong-token", NEW_PASSWORD)).isEqualTo("400 EMAIL_VERIFICATION_REQUIRED");
        assertThat(reset(account, null, QaItAccounts.PASSWORD)).isEqualTo("400 EMAIL_VERIFICATION_REQUIRED");
        assertThat(reset(account, token, NEW_PASSWORD)).isEqualTo("423 ACCOUNT_LOCKED_BY_ADMIN");
        assertThat(unused(verificationId)).as("423 뒤 토큰").isTrue();
        UserAccount after = userMapper.selectById(account.getUserId());
        assertThat(after.isLockedByAdmin()).isTrue();
        assertThat(passwordEncoder.matches(QaItAccounts.PASSWORD, after.getPasswordHash())).isTrue();
    }

    @Test
    void 새_잠금_종류_제약은_LOCKED_이면서_종류가_NULL인_행을_거절한다() {
        UserAccount account = newAccount();
        assertThatThrownBy(() -> jdbc.update("UPDATE APP_USER SET ACCOUNT_STATUS_CODE = 'LOCKED', LOCK_REASON = 'QA 시험', LOCKED_AT = SYSTIMESTAMP, "
                + "LOCK_TYPE_CODE = NULL WHERE USER_ID = ?", account.getUserId()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("CK_APU_LOCK_TYPE");
        assertThat(userMapper.selectById(account.getUserId()).getAccountStatusCode()).isEqualTo(UserAccount.ACTIVE);
    }
}
