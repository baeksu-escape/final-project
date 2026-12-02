package com.baeksuescape.user.mapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

// FP-297 PR #205 검수 잠금 종류 제약(CK_APU_LOCK_TYPE, DDL C21)과 기존 DB alter를 H2(Oracle 모드)로 본다.
//   DDL·alter 파일의 조건과 UPDATE 문을 그대로 읽어 메모리 표에 적용한다(프로젝트 DB와는 상관없다). 실제 Oracle은 db.it 통합 시험(PasswordResetLockTypeIT)으로 본다.
class LockTypeConstraintSqlTest {

    private static final String URL = "jdbc:h2:mem:lock-type;MODE=Oracle;DB_CLOSE_DELAY=-1";
    private static final Path DDL = Path.of("../docs/spec/sql/avenue_ddl.sql");
    private static final Path ALTER = Path.of("../docs/spec/sql/alter_app_user_lock_type.sql");
    // 이전 조건(PR #205 검수 전). LOCKED + 종류 NULL이 UNKNOWN이라 통과되던 구멍을 시험으로 남긴다.
    private static final String OLD_CONDITION = "(ACCOUNT_STATUS_CODE = 'LOCKED' AND LOCK_TYPE_CODE IN ('AUTO_FAIL', 'ADMIN'))"
            + " OR (ACCOUNT_STATUS_CODE <> 'LOCKED' AND LOCK_TYPE_CODE IS NULL)";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(URL);
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS APP_USER");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        connection.close();
    }

    private static String read(Path path) throws IOException {
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    private static String squash(String sql) {
        return sql.replaceAll("\\s+", " ").trim();
    }

    // avenue_ddl.sql의 CONSTRAINT CK_APU_LOCK_TYPE CHECK ( … ) 안쪽 조건.
    private static String ddlCondition() throws IOException {
        Matcher m = Pattern.compile("CONSTRAINT CK_APU_LOCK_TYPE CHECK \\((.*?)\\),\\s*\\R", Pattern.DOTALL).matcher(read(DDL));
        assertThat(m.find()).as("avenue_ddl.sql의 CK_APU_LOCK_TYPE").isTrue();
        return squash(m.group(1));
    }

    // alter의 q'[ … ]' 동적 SQL 문을 순서대로 꺼낸다.
    private static List<String> alterStatements() throws IOException {
        Matcher m = Pattern.compile("q'\\[(.*?)\\]'", Pattern.DOTALL).matcher(read(ALTER));
        List<String> statements = new ArrayList<>();
        while (m.find()) statements.add(m.group(1).trim());
        return statements;
    }

    private void createTable(String condition) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE APP_USER (USER_ID NUMBER(19) PRIMARY KEY, ROLE_CODE VARCHAR2(20) NOT NULL,"
                    + " ACCOUNT_STATUS_CODE VARCHAR2(20) NOT NULL, LOCK_TYPE_CODE VARCHAR2(20), LOCK_REASON VARCHAR2(300),"
                    + " LOGIN_FAIL_COUNT NUMBER(2) DEFAULT 0 NOT NULL, LAST_LOGIN_FAIL_AT TIMESTAMP, LOCKED_AT TIMESTAMP, UPDATED_AT TIMESTAMP"
                    + (condition == null ? "" : ", CONSTRAINT CK_APU_LOCK_TYPE CHECK (" + condition + ")") + ")");
        }
    }

    private void insert(long id, String role, String status, String lockType, String reason) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO APP_USER (USER_ID, ROLE_CODE, ACCOUNT_STATUS_CODE, LOCK_TYPE_CODE, LOCK_REASON, LOGIN_FAIL_COUNT) VALUES (?, ?, ?, ?, ?, 10)")) {
            statement.setLong(1, id);
            statement.setString(2, role);
            statement.setString(3, status);
            statement.setString(4, lockType);
            statement.setString(5, reason);
            statement.executeUpdate();
        }
    }

    private String row(long id) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT ACCOUNT_STATUS_CODE, LOCK_TYPE_CODE FROM APP_USER WHERE USER_ID = " + id)) {
            assertThat(rs.next()).isTrue();
            return rs.getString(1) + "/" + rs.getString(2);
        }
    }

    @Test
    void 새_조건은_LOCKED_이면서_종류가_NULL인_행을_거절한다() throws Exception {
        String condition = ddlCondition();
        assertThat(condition).contains("ACCOUNT_STATUS_CODE = 'LOCKED' AND LOCK_TYPE_CODE IS NOT NULL");
        createTable(condition);

        insert(1, "ROLE_USER", "LOCKED", "AUTO_FAIL", null);
        insert(2, "ROLE_USER", "LOCKED", "ADMIN", null);
        insert(3, "ROLE_USER", "ACTIVE", null, null);
        insert(4, "ROLE_USER", "WITHDRAWN", null, null);
        assertThatThrownBy(() -> insert(5, "ROLE_USER", "LOCKED", null, null)).as("LOCKED + NULL").isInstanceOf(SQLException.class);
        assertThatThrownBy(() -> insert(6, "ROLE_USER", "LOCKED", "OTHER", null)).as("LOCKED + 모르는 종류").isInstanceOf(SQLException.class);
        assertThatThrownBy(() -> insert(7, "ROLE_USER", "ACTIVE", "ADMIN", null)).as("ACTIVE + 종류").isInstanceOf(SQLException.class);
        // 이전 코드처럼 종류 없이 잠그는 UPDATE도 거절된다.
        try (Statement statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.executeUpdate("UPDATE APP_USER SET ACCOUNT_STATUS_CODE = 'LOCKED' WHERE USER_ID = 3"))
                    .isInstanceOf(SQLException.class);
        }
    }

    @Test
    void 이전_조건은_LOCKED_이면서_종류가_NULL인_행을_통과시켰다() throws Exception {
        createTable(OLD_CONDITION);
        insert(1, "ROLE_USER", "LOCKED", null, null);
        assertThat(row(1)).isEqualTo("LOCKED/null");
    }

    @Test
    void alter는_DDL과_같은_조건으로_제약을_지우고_다시_만든다() throws Exception {
        String alter = read(ALTER);
        List<String> statements = alterStatements();
        String addConstraint = statements.stream().filter(s -> s.contains("ADD CONSTRAINT CK_APU_LOCK_TYPE")).findFirst().orElseThrow();
        Matcher m = Pattern.compile("CHECK \\((.*)\\)\\s*$", Pattern.DOTALL).matcher(addConstraint);
        assertThat(m.find()).isTrue();
        assertThat(squash(m.group(1))).isEqualTo(ddlCondition());
        // 이미 있으면 지우고(IF v_count > 0 → DROP), 없을 때만 만들던 이전 판(IF v_count = 0 … ADD)은 남지 않는다.
        assertThat(squash(alter)).contains("IF v_count > 0 THEN EXECUTE IMMEDIATE 'ALTER TABLE APP_USER DROP CONSTRAINT CK_APU_LOCK_TYPE'; END IF;")
                .doesNotContain("IF v_count = 0 THEN EXECUTE IMMEDIATE q'[ ALTER TABLE APP_USER ADD CONSTRAINT");

        // 이전 조건 제약이 있는 표에 같은 DROP·ADD를 두 번 적용해도(다시 실행) 새 조건이 된다.
        createTable(OLD_CONDITION);
        for (int run = 0; run < 2; run++) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("ALTER TABLE APP_USER DROP CONSTRAINT CK_APU_LOCK_TYPE");
                statement.execute(addConstraint);
            }
        }
        assertThatThrownBy(() -> insert(1, "ROLE_USER", "LOCKED", null, null)).isInstanceOf(SQLException.class);
    }

    @Test
    void alter는_예전_사유까지_AUTO_FAIL로_채우고_10회_실패로_잠긴_관리자를_풀며_다시_실행해도_같다() throws Exception {
        List<String> updates = alterStatements().stream().filter(s -> s.startsWith("UPDATE APP_USER")).toList();
        assertThat(updates).hasSize(2);
        createTable(null);
        insert(1, "ROLE_USER", "LOCKED", null, "비밀번호 10회 실패");
        insert(2, "ROLE_USER", "LOCKED", null, "비밀번호 5회 연속 실패");
        insert(3, "ROLE_USER", "LOCKED", null, "스팸 신고");
        insert(4, "ROLE_ADMIN", "LOCKED", null, "비밀번호 5회 연속 실패");
        insert(5, "ROLE_ADMIN", "LOCKED", null, "비밀번호 10회 실패");
        // 이전 판 alter를 이미 실행한 DB: '5회 연속 실패' 행이 ADMIN으로 채워져 있다.
        insert(6, "ROLE_USER", "LOCKED", "ADMIN", "비밀번호 5회 연속 실패");
        insert(7, "ROLE_USER", "LOCKED", "ADMIN", "관리자 판단");
        insert(8, "ROLE_USER", "ACTIVE", null, null);

        for (int run = 0; run < 2; run++) {
            try (Statement statement = connection.createStatement()) {
                for (String update : updates) statement.executeUpdate(update);
            }
            assertThat(row(1)).isEqualTo("LOCKED/AUTO_FAIL");
            assertThat(row(2)).isEqualTo("LOCKED/AUTO_FAIL");
            assertThat(row(3)).isEqualTo("LOCKED/ADMIN");
            assertThat(row(4)).as("예전 사유로 잠긴 관리자").isEqualTo("ACTIVE/null");
            assertThat(row(5)).isEqualTo("ACTIVE/null");
            assertThat(row(6)).as("이전 판이 ADMIN으로 채운 예전 사유").isEqualTo("LOCKED/AUTO_FAIL");
            assertThat(row(7)).isEqualTo("LOCKED/ADMIN");
            assertThat(row(8)).isEqualTo("ACTIVE/null");
        }
        // 채운 뒤에는 새 조건 제약을 만들 수 있다.
        try (Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE APP_USER ADD CONSTRAINT CK_APU_LOCK_TYPE CHECK (" + ddlCondition() + ")");
        }
    }
}
