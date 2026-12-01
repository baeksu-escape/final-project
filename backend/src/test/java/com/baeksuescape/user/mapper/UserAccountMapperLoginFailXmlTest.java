package com.baeksuescape.user.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

// FP-258 N-01-3 마지막 로그인 실패 시각 SQL 확인 — DB 없이 매퍼 XML 글자로 본다. 실제 DB 확인은 UserAccountLoginFailIT(-Ddb.it=true).
class UserAccountMapperLoginFailXmlTest {

    private static final Pattern UPDATE = Pattern.compile("<update id=\"(\\w+)\">(.*?)</update>", Pattern.DOTALL);

    // 매퍼 XML의 update 문을 id → SQL(공백 한 칸으로 줄임)로 읽는다.
    private static Map<String, String> updates(String resource) throws IOException {
        try (InputStream in = UserAccountMapperLoginFailXmlTest.class.getResourceAsStream(resource)) {
            assertThat(in).as(resource).isNotNull();
            Matcher matcher = UPDATE.matcher(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            Map<String, String> result = new LinkedHashMap<>();
            while (matcher.find()) result.put(matcher.group(1), matcher.group(2).replaceAll("\\s+", " "));
            return result;
        }
    }

    @Test
    void 실패_횟수를_0으로_돌리는_SQL은_마지막_실패_시각도_비운다() throws IOException {
        Map<String, String> all = new LinkedHashMap<>(updates("/mapper/user/UserAccountMapper.xml"));
        all.putAll(updates("/mapper/admin/AdminAccountMapper.xml"));
        List<String> resets = all.entrySet().stream()
                .filter(entry -> entry.getValue().contains("LOGIN_FAIL_COUNT = 0"))
                .map(Map.Entry::getKey)
                .toList();

        // 로그인 성공·비밀번호 재설정·관리자 잠금 해제·관리자 임시 비밀번호 재발급
        assertThat(resets).contains("updateLoginSuccess", "updatePasswordAndUnlock", "updateUnlocked", "updateTemporaryPassword");
        resets.forEach(id -> assertThat(all.get(id)).as(id).contains("LAST_LOGIN_FAIL_AT = NULL"));
    }

    @Test
    void 로그인_실패는_실패_횟수와_함께_마지막_실패_시각을_지금으로_남긴다() throws IOException {
        assertThat(updates("/mapper/user/UserAccountMapper.xml").get("updateLoginFailure"))
                .contains("LOGIN_FAIL_COUNT = #{failCount}")
                .contains("LAST_LOGIN_FAIL_AT = #{now}");
    }

    // FP-297 잠금 종류(DDL C21 CK_APU_LOCK_TYPE): 10회 실패 잠금은 AUTO_FAIL, 관리자 잠금은 ADMIN, 잠금을 푸는 SQL과 탈퇴는 종류를 비운다.
    @Test
    void 잠그는_SQL은_잠금_종류를_남기고_푸는_SQL과_탈퇴는_비운다() throws IOException {
        Map<String, String> user = updates("/mapper/user/UserAccountMapper.xml");
        Map<String, String> admin = updates("/mapper/admin/AdminAccountMapper.xml");
        assertThat(user.get("updateLoginFailure")).contains("ELSE 'AUTO_FAIL' END");
        assertThat(admin.get("updateLocked")).contains("LOCK_TYPE_CODE = 'ADMIN'");
        for (String id : List.of("updatePasswordAndUnlock", "updateWithdrawn")) {
            assertThat(user.get(id)).as(id).contains("LOCK_TYPE_CODE = NULL");
        }
        for (String id : List.of("updateUnlocked", "updateTemporaryPassword")) {
            assertThat(admin.get(id)).as(id).contains("LOCK_TYPE_CODE = NULL");
        }
    }

    // FP-297 관리자 계정은 어떤 SQL로도 잠기지 않는다 — 관리자 잠금 SQL은 ROLE_ADMIN 행을 바꾸지 않고(0행),
    // 실패 SQL은 lock이어도 ROLE_ADMIN 행의 잠금 칸을 그대로 두며 실패 횟수·마지막 실패 시각은 늘 남긴다. 실제 DB 확인은 AdminNeverLockedSqlIT.
    @Test
    void 관리자_행은_잠그는_SQL에서도_잠기지_않는다() throws IOException {
        assertThat(updates("/mapper/admin/AdminAccountMapper.xml").get("updateLocked")).contains("AND ROLE_CODE &lt;&gt; 'ROLE_ADMIN'");
        String failure = updates("/mapper/user/UserAccountMapper.xml").get("updateLoginFailure");
        assertThat(failure)
                .contains("SET LOGIN_FAIL_COUNT = #{failCount}, LAST_LOGIN_FAIL_AT = #{now}")
                .contains("ACCOUNT_STATUS_CODE = CASE WHEN ROLE_CODE = 'ROLE_ADMIN' THEN ACCOUNT_STATUS_CODE ELSE 'LOCKED' END")
                .contains("LOCKED_AT = CASE WHEN ROLE_CODE = 'ROLE_ADMIN' THEN LOCKED_AT ELSE #{now} END")
                .contains("LOCK_REASON = CASE WHEN ROLE_CODE = 'ROLE_ADMIN' THEN LOCK_REASON ELSE '비밀번호 10회 실패' END")
                .contains("LOCK_TYPE_CODE = CASE WHEN ROLE_CODE = 'ROLE_ADMIN' THEN LOCK_TYPE_CODE ELSE 'AUTO_FAIL' END")
                .doesNotContain("ACCOUNT_STATUS_CODE = 'LOCKED'");
    }

    // FP-297 비밀번호 재설정 SQL은 관리자가 잠근 행을 바꾸지 않는다(10회 실패 잠금만 푼다).
    @Test
    void 재설정_SQL은_10회_실패_잠금만_푼다() throws IOException {
        assertThat(updates("/mapper/user/UserAccountMapper.xml").get("updatePasswordAndUnlock"))
                .contains("AND (ACCOUNT_STATUS_CODE &lt;&gt; 'LOCKED' OR LOCK_TYPE_CODE = 'AUTO_FAIL')");
    }
}
