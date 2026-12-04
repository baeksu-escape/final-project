package com.baeksuescape.user.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import com.baeksuescape.admin.mapper.AdminAccountMapper;
import com.baeksuescape.global.util.PiiCrypto;
import com.baeksuescape.global.util.PiiHmac;
import com.baeksuescape.user.QaItAccounts;
import com.baeksuescape.user.dto.UserAccount;

/**
 * FP-297 관리자 계정은 SQL에서도 잠기지 않는지 실제 Oracle DB에서 확인한다(-Ddb.it=true일 때만).
 * 관리자 잠금 SQL(updateLocked)은 ROLE_ADMIN 행에 0행, 실패 SQL(updateLoginFailure)은 lock=true여도 잠그지 않고 실패 횟수·시각만 남긴다.
 * 시험 계정(qa1127it 접두어 관리자·회원)은 이 트랜잭션 안에서 만들고 끝나면 되돌린다(@Transactional). LOCK_TYPE_CODE 열(alter_app_user_lock_type.sql)이 있는 DB에서 돌린다.
 */
@SpringBootTest
@Transactional
@EnabledIfSystemProperty(named = "db.it", matches = "true")
class AdminNeverLockedSqlIT {

    private static final LocalDateTime NOW = LocalDateTime.of(2099, 1, 1, 9, 0);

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

    // 시험용 관리자 한 명(ACTIVE, qa1127it 접두어)을 이 트랜잭션 안에서 만든다.
    private long newTestAdmin() {
        String suffix = String.valueOf(ThreadLocalRandom.current().nextInt(1000, 10000));
        String email = QaItAccounts.LOGIN_ID_PREFIX + "adm" + suffix + "@test.local";
        UserAccount admin = new UserAccount();
        admin.setLoginId(QaItAccounts.LOGIN_ID_PREFIX + "adm" + suffix);
        admin.setPasswordHash(passwordEncoder.encode(QaItAccounts.PASSWORD));
        admin.setNickname("qad" + suffix);
        admin.setNameEnc(crypto.encrypt("큐에이관리"));
        admin.setEmailEnc(crypto.encrypt(email));
        admin.setEmailHmac(hmac.email(email));
        admin.setCreatedAt(NOW);
        adminMapper.insertAdmin(admin);
        return admin.getUserId();
    }

    @Test
    void 관리자_행에는_관리자_잠금_SQL이_0행이다() {
        long adminId = newTestAdmin();
        assertThat(adminMapper.updateLocked(adminId, "시험 잠금", NOW)).isZero();

        UserAccount after = userMapper.selectById(adminId);
        assertThat(after.getAccountStatusCode()).isEqualTo(UserAccount.ACTIVE);
        assertThat(after.getLockTypeCode()).isNull();
    }

    @Test
    void 관리자_행은_lock으로_실패를_저장해도_잠기지_않고_실패_횟수와_시각만_남는다() {
        long adminId = newTestAdmin();
        assertThat(userMapper.updateLoginFailure(adminId, 10, true, NOW)).isEqualTo(1);

        UserAccount after = userMapper.selectById(adminId);
        assertThat(after.getAccountStatusCode()).isEqualTo(UserAccount.ACTIVE);
        assertThat(after.getLockTypeCode()).isNull();
        assertThat(after.getLoginFailCount()).isEqualTo(10);
        assertThat(after.getLastLoginFailAt()).isEqualTo(NOW);
    }

    // 회원 행은 그대로 잠긴다(AUTO_FAIL) — 위 조건이 회원 잠금까지 막지 않는지 본다.
    @Test
    void 회원_행은_지금처럼_10회째에_AUTO_FAIL로_잠긴다() {
        UserAccount member = QaItAccounts.create(userMapper, passwordEncoder, crypto, hmac);
        userMapper.updateLoginFailure(member.getUserId(), 10, true, NOW);

        UserAccount after = userMapper.selectById(member.getUserId());
        assertThat(after.getAccountStatusCode()).isEqualTo(UserAccount.LOCKED);
        assertThat(after.getLockTypeCode()).isEqualTo(UserAccount.LOCK_AUTO_FAIL);
        assertThat(adminMapper.updateLocked(member.getUserId(), "시험 잠금", NOW)).isEqualTo(1);
    }
}
