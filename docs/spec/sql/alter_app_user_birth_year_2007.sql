-- v0.3.2 (C23) N-02-1 가입 나이 19세 이상(FP-325): 기존 DB의 APP_USER 출생연도 제약 CK_APU_BIRTH_YEAR 상한을 2006 → 2007로 바꾼다.
--   가입 나이는 올해 기준 19세 이상(연 나이 = 올해 − 출생연도)이다. 2026년 기준 2007년생까지 가입할 수 있다(Spring AccountRules·화면 validation.js와 같은 기준).
-- 누가·언제·어디에: PR 작성자가 병합 직후 공용 DB에 실행하고 DB 변경 채널에 남긴다(sql README 「공용 DB 적용 규칙」). 로컬 DB는 각자 실행한다.
--   스키마 소유자로 실행한다. 새로 DDL(avenue_ddl.sql)을 실행하는 DB는 필요 없다.
-- 하는 일(순서대로):
--   1) 제약이 있으면 지우고 같은 이름으로 새 조건(BETWEEN 1930 AND 2007)을 다시 만든다.
--      범위가 넓어지기만 하므로 기존 행은 모두 통과한다. 2) 열 주석 두 개를 쓴다. 3) 확인 SELECT.
-- 이 SQL을 실행하지 않은 DB에서는 새 코드로 2007년생이 가입하면 ORA-02290(CK_APU_BIRTH_YEAR)으로 거절된다. 이전 코드는 2007년생을 화면·서버에서 먼저 막으므로 실행 순서는 상관없다.
-- 회원 행은 바꾸지 않는다. 제약을 같은 조건으로 다시 만들 뿐이라 다시 실행해도 된다.
-- Oracle DDL은 실행 전후에 자동 커밋되므로, 커밋하지 않은 작업이 없는 세션에서 실행한다.
-- SQL Developer는 "스크립트 실행"(F5)으로 실행한다.
SET DEFINE OFF
WHENEVER SQLERROR EXIT FAILURE
WHENEVER OSERROR EXIT FAILURE

-- 1) 제약을 새 조건으로 다시 만든다(avenue_ddl.sql과 같은 조건). 있으면 지우고 만든다.
DECLARE
    v_count NUMBER;
BEGIN
    SELECT COUNT(*) INTO v_count FROM USER_CONSTRAINTS
     WHERE TABLE_NAME = 'APP_USER' AND CONSTRAINT_NAME = 'CK_APU_BIRTH_YEAR';

    IF v_count > 0 THEN
        EXECUTE IMMEDIATE 'ALTER TABLE APP_USER DROP CONSTRAINT CK_APU_BIRTH_YEAR';
    END IF;

    EXECUTE IMMEDIATE 'ALTER TABLE APP_USER ADD CONSTRAINT CK_APU_BIRTH_YEAR CHECK (BIRTH_YEAR BETWEEN 1930 AND 2007)';
END;
/

-- 2) 열 주석(avenue_ddl.sql과 같은 값)
COMMENT ON COLUMN APP_USER.BIRTH_YEAR IS '출생연도 (1930~2007, 2026년 기준 19세 이상(연 나이 = 올해 − 출생연도)만 가입, C23). 연령대는 이 값으로 계산. 관리자는 NULL 가능. TODO 상한 연도는 해마다 바뀌므로 최종 검사는 Spring에서';
COMMENT ON COLUMN ASSESSMENT.AGE_BAND_CODE IS '평가 시점 연령대 (20S, 30S, 40S, 50_PLUS). 가입이 19세 이상이라 19세는 20S로 넣고, 4구간으로 모두 나뉜다(C23)';

-- 3) 확인 1: CK_APU_BIRTH_YEAR, ENABLED가 나오고, 조건(SEARCH_CONDITION)이 BIRTH_YEAR BETWEEN 1930 AND 2007이면 된다.
SELECT CONSTRAINT_NAME, STATUS, SEARCH_CONDITION FROM USER_CONSTRAINTS WHERE TABLE_NAME = 'APP_USER' AND CONSTRAINT_NAME = 'CK_APU_BIRTH_YEAR';

-- 확인 2: 출생연도 범위. 가장 늦은 출생연도가 2007 이하이면 된다(관리자 NULL 행은 세지 않는다).
SELECT MIN(BIRTH_YEAR) AS MIN_BIRTH_YEAR, MAX(BIRTH_YEAR) AS MAX_BIRTH_YEAR, COUNT(BIRTH_YEAR) AS USER_COUNT FROM APP_USER;

COMMIT;
