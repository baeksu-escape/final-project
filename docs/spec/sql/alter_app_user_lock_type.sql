-- v0.3.2 (C21) N-01-3·N-03-3·N-27-3 잠금 종류(FP-297): 기존 DB의 APP_USER에 LOCK_TYPE_CODE 열과 CK_APU_LOCK_TYPE 제약을 추가한다.
--   AUTO_FAIL=회원 비밀번호 10회 실패(비밀번호 재설정으로 풀림), ADMIN=관리자 잠금(관리자만 해제). LOCKED일 때만 값이 있고 그 밖에는 NULL.
-- 누가·언제·어디에: PR 작성자가 병합 직후 공용 DB에 실행하고 DB 변경 채널에 남긴다(sql README 「공용 DB 적용 규칙」). 로컬 DB는 각자 실행한다.
--   스키마 소유자로 실행한다. 새로 DDL(avenue_ddl.sql)을 실행하는 DB는 필요 없다.
-- 하는 일(순서대로):
--   1) 열이 없으면 추가한다.
--   2) 이미 잠긴 행 가운데 종류가 비어 있는 행을 채운다: LOCK_REASON이 자동 잠금 사유('비밀번호 10회 실패', 11/26 이전 코드의 '비밀번호 5회 연속 실패')면
--      AUTO_FAIL, 아니면 ADMIN. 이 alter의 이전 판을 이미 실행한 DB는 '비밀번호 5회 연속 실패' 행이 ADMIN으로 채워져 있으므로 AUTO_FAIL로 바로잡는다(PR #205 검수).
--   3) 10회 실패로 잠긴 관리자(ROLE_ADMIN·AUTO_FAIL, 두 사유 모두)는 풀어 둔다(새 규칙: 관리자는 10회 실패에도 잠그지 않고 30분 제한). 몇 행인지 출력한다.
--   4) 제약이 이미 있으면 지우고 새 조건으로 다시 만든다(PR #205 검수: 이전 조건은 LOCKED + 종류 NULL이 UNKNOWN이라 통과됐다). 5) 열 주석을 쓴다. 6) 확인 SELECT.
-- 이 열이 없는 DB에서는 새 코드의 로그인·회원 조회가 ORA-00904 오류를 낸다. 새 코드를 띄우기 전에 실행한다.
--   실행한 뒤에는 이전 코드(종류를 넣지 않음)의 잠금 UPDATE(회원 10회째 실패 잠금·관리자 잠금)가 LOCKED + 종류 NULL이 되어 ORA-02290(CK_APU_LOCK_TYPE)으로 거절된다.
--   이전 코드는 그 요청이 오류로 끝나므로, 실행한 뒤에는 바로 새 코드로 바꾼다. 그사이 이전 코드가 남긴 LOCKED + 종류 NULL 행이 있으면 다시 실행해 채운다.
-- 회원 행은 지우지 않는다. 2)는 종류가 비었거나 '비밀번호 5회 연속 실패'인 ADMIN 행만, 3)은 관리자 AUTO_FAIL 행만 바꾸고, 4)는 같은 조건으로 다시 만들 뿐이라 다시 실행해도 된다.
--   2)의 바로잡기는 관리자가 잠금 사유를 '비밀번호 5회 연속 실패'와 똑같이 쓴 행도 AUTO_FAIL로 바꾼다(자동 잠금이 쓰던 글이라 직접 쓴 경우는 없다고 본다).
-- Oracle DDL은 실행 전후에 자동 커밋되므로, 커밋하지 않은 작업이 없는 세션에서 실행한다.
-- SQL Developer는 "스크립트 실행"(F5)으로 실행하고, 3)의 행 수를 보려면 먼저 [보기] → [DBMS 출력]을 켠다.
SET DEFINE OFF
SET SERVEROUTPUT ON
WHENEVER SQLERROR EXIT FAILURE
WHENEVER OSERROR EXIT FAILURE

-- 1) 열 추가
DECLARE
    v_count NUMBER;
BEGIN
    SELECT COUNT(*) INTO v_count FROM USER_TAB_COLUMNS
     WHERE TABLE_NAME = 'APP_USER' AND COLUMN_NAME = 'LOCK_TYPE_CODE';

    IF v_count = 0 THEN
        EXECUTE IMMEDIATE 'ALTER TABLE APP_USER ADD (LOCK_TYPE_CODE VARCHAR2(20 CHAR))';
    END IF;
END;
/

-- 2) 잠긴 행 종류 채우기, 3) 10회 실패로 잠긴 관리자 풀기
--   열을 같은 블록에서 추가했을 수 있어 동적 SQL로 실행한다.
DECLARE
    v_filled   NUMBER;
    v_unlocked NUMBER;
BEGIN
    EXECUTE IMMEDIATE q'[
        UPDATE APP_USER
           SET LOCK_TYPE_CODE = CASE WHEN LOCK_REASON IN ('비밀번호 10회 실패', '비밀번호 5회 연속 실패') THEN 'AUTO_FAIL' ELSE 'ADMIN' END
         WHERE ACCOUNT_STATUS_CODE = 'LOCKED'
           AND (LOCK_TYPE_CODE IS NULL
                OR (LOCK_TYPE_CODE = 'ADMIN' AND LOCK_REASON = '비밀번호 5회 연속 실패'))]';
    v_filled := SQL%ROWCOUNT;

    EXECUTE IMMEDIATE q'[
        UPDATE APP_USER
           SET ACCOUNT_STATUS_CODE = 'ACTIVE', LOGIN_FAIL_COUNT = 0, LAST_LOGIN_FAIL_AT = NULL,
               LOCK_REASON = NULL, LOCKED_AT = NULL, LOCK_TYPE_CODE = NULL, UPDATED_AT = SYSTIMESTAMP
         WHERE ROLE_CODE = 'ROLE_ADMIN'
           AND ACCOUNT_STATUS_CODE = 'LOCKED'
           AND LOCK_TYPE_CODE = 'AUTO_FAIL']';
    v_unlocked := SQL%ROWCOUNT;

    COMMIT;
    DBMS_OUTPUT.PUT_LINE('잠금 종류를 채운 행: ' || v_filled);
    DBMS_OUTPUT.PUT_LINE('10회 실패 잠금을 푼 관리자 행: ' || v_unlocked);
END;
/

-- 4) 제약을 새 조건으로 다시 만든다(avenue_ddl.sql과 같은 조건). 이전 판 alter로 이미 만든 제약도 고쳐지도록, 있으면 지우고 만든다.
--   종류를 채운 뒤라 기존 행이 모두 맞는다. 맞지 않는 행이 남아 있으면 ORA-02293으로 멈추고(제약 없이 남는다), 6)의 확인 3으로 행을 찾아 고친 뒤 다시 실행한다.
DECLARE
    v_count NUMBER;
BEGIN
    SELECT COUNT(*) INTO v_count FROM USER_CONSTRAINTS
     WHERE TABLE_NAME = 'APP_USER' AND CONSTRAINT_NAME = 'CK_APU_LOCK_TYPE';

    IF v_count > 0 THEN
        EXECUTE IMMEDIATE 'ALTER TABLE APP_USER DROP CONSTRAINT CK_APU_LOCK_TYPE';
    END IF;

    EXECUTE IMMEDIATE q'[
        ALTER TABLE APP_USER ADD CONSTRAINT CK_APU_LOCK_TYPE CHECK (
               (ACCOUNT_STATUS_CODE = 'LOCKED' AND LOCK_TYPE_CODE IS NOT NULL AND LOCK_TYPE_CODE IN ('AUTO_FAIL', 'ADMIN'))
            OR (ACCOUNT_STATUS_CODE <> 'LOCKED' AND LOCK_TYPE_CODE IS NULL))]';
END;
/

-- 5) 열 주석(avenue_ddl.sql과 같은 값)
COMMENT ON COLUMN APP_USER.LOCK_TYPE_CODE IS 'v0.3.2 (C21) 잠금 종류 (LOCKED일 때만 값, 그 밖에는 NULL. AUTO_FAIL=회원 비밀번호 10회 실패(비밀번호 재설정으로 풀림), ADMIN=관리자 잠금(관리자만 해제). 관리자 계정은 10회 실패에도 잠그지 않는다, N-01-3·N-27-3)';
COMMENT ON COLUMN APP_USER.ACCOUNT_STATUS_CODE IS 'v0.3.2 (W1·C18·C21) 계정 상태 (ACTIVE, LOCKED=잠김(종류는 LOCK_TYPE_CODE: 회원 비밀번호 10회 실패 또는 관리자 잠금), WITHDRAWN=탈퇴. 탈퇴해도 행은 지우지 않고 개인정보 칸을 표시값으로 덮어쓴다(CK_APU_PII_BY_STATUS), N-04-7)';

-- 6) 확인 1: LOCK_TYPE_CODE, VARCHAR2, 20, Y가 나오면 된다.
SELECT COLUMN_NAME, DATA_TYPE, CHAR_LENGTH, NULLABLE
  FROM USER_TAB_COLUMNS
 WHERE TABLE_NAME = 'APP_USER' AND COLUMN_NAME = 'LOCK_TYPE_CODE';

-- 확인 2: CK_APU_LOCK_TYPE, ENABLED가 나오고, 조건(SEARCH_CONDITION)에 LOCK_TYPE_CODE IS NOT NULL이 들어 있으면 된다.
SELECT CONSTRAINT_NAME, STATUS, SEARCH_CONDITION FROM USER_CONSTRAINTS WHERE TABLE_NAME = 'APP_USER' AND CONSTRAINT_NAME = 'CK_APU_LOCK_TYPE';

-- 확인 3: 역할·상태·잠금 종류별 행 수. LOCKED는 종류가 모두 있고, ROLE_ADMIN·AUTO_FAIL 행은 없어야 한다.
SELECT ROLE_CODE, ACCOUNT_STATUS_CODE, LOCK_TYPE_CODE, COUNT(*) AS USER_COUNT
  FROM APP_USER
 GROUP BY ROLE_CODE, ACCOUNT_STATUS_CODE, LOCK_TYPE_CODE
 ORDER BY ROLE_CODE, ACCOUNT_STATUS_CODE, LOCK_TYPE_CODE;

COMMIT;
