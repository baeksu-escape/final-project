-- 서비스 DB 처음 준비: 빈 Oracle 계정 전용. SQL Developer에서 이 파일 하나를 열어 F5로 실행한다.
-- 기존 표나 데이터가 있는 계정에서는 쓰지 않는다. 표가 이미 있으면 DDL에서, 시드 대상에 행이 있으면 run_seed_only.sql에서 멈춘다.
SET DEFINE OFF
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
WHENEVER OSERROR EXIT FAILURE ROLLBACK
-- 1. 표 50개와 기준 데이터
@@avenue_ddl.sql
-- 2. 더미 회원·상품·피처 시드와 99_check 점검 (dummy_db 폴더의 상대 경로로 실행된다)
@@dummy_db/run_seed_only.sql
