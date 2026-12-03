-- ====================================================================
-- N-30-1 쉬운 금융사전 기준 데이터 — 화면에 나오는 금융 용어 21개와 쉬운 말·뜻 풀이 (FP-180, FP-157에서 1개 추가)
-- GLOSSARY_TERM 21행. 툴팁(N-30-2, FP-157)과 챗봇 용어 설명(N-32)이 HELP-01 GET /api/glossary로 읽는다.
--
-- 주의
--  - 교육용 프로토타입의 합성 문구다. 실제 금융기관·법령의 공식 정의를 옮긴 것이 아니다.
--  - SHAP은 "점수에 어떻게 반영됐는지"만 설명하고 원인·결과(인과관계)처럼 쓰지 않는다(AGENTS.md 5장).
--  - 용어·문구는 PR에서 팀이 검토한다.
--
-- 새 DB(빈 계정)는 setup_empty_db.sql 하나로 함께 적재된다. 이미 만든 기존 DB에 따로 넣을 때만 avenue_ddl.sql 적용 뒤 이 파일을 쓴다.
-- 공용 DB는 PR 작성자가 병합 후 실행하고 DB 변경 채널에 남긴다(sql README 「공용 DB 적용 규칙」). 로컬 DB는 각자 실행한다.
--
-- 다시 실행해도 된다: 같은 용어(TERM, UNIQUE UK_GLT_TERM)가 있으면 쉬운 말·뜻 풀이만 이 파일 값으로 덮어쓴다.
-- 11/30(FP-157) 용어 '성수기·비수기'를 화면 표현(11/26)에 맞춰 '소득이 가장 많은 달·적은 달'로 바꿨다. MERGE는 TERM으로 찾으므로
--   먼저 옛 이름 행의 TERM을 바꾼다(새 이름 행이 이미 있으면 옛 행만 지운다). 처음 넣는 DB에서는 바꿀 행이 없어 그냥 넘어간다.
-- 새 DB는 setup_empty_db.sql 한 번으로 이 데이터까지 들어가므로 99_check의 기대·실제가 같게 나온다. 이 파일은 이미 만든 기존 DB에 따로 넣을 때만 쓴다.
-- SQL*Plus/SQLcl/SQL Developer(F5 스크립트 실행)에서 대상 스키마 소유자로 실행한다.
-- ====================================================================
WHENEVER SQLERROR EXIT SQL.SQLCODE ROLLBACK
WHENEVER OSERROR EXIT FAILURE ROLLBACK

-- 11/30(FP-157) 옛 용어 이름 정리: '성수기·비수기' → '소득이 가장 많은 달·적은 달'(TERM_ID 유지)
UPDATE GLOSSARY_TERM
   SET TERM = '소득이 가장 많은 달·적은 달'
 WHERE TERM = '성수기·비수기'
   AND NOT EXISTS (SELECT 1 FROM GLOSSARY_TERM WHERE TERM = '소득이 가장 많은 달·적은 달');
DELETE FROM GLOSSARY_TERM WHERE TERM = '성수기·비수기';

MERGE INTO GLOSSARY_TERM t
USING (
    -- 점수·등급 (신용 리포트, 시뮬레이터)
    SELECT '대안 신용 점수' AS TERM,
           '통신비·공과금 납부처럼 금융 거래 밖의 기록까지 함께 본 점수' AS EASY_TEXT,
           '금융 기록에 통신비·공과금 납부 같은 생활 기록을 더해 계산한 점수입니다. 합성 데이터로 만든 교육용 예시입니다.' AS EXPLANATION FROM DUAL
    UNION ALL SELECT '기존 신용 점수',
           '대출·카드 같은 금융 거래 기록을 중심으로 본 점수',
           '대출·카드·연체 이력을 중심으로 소득·지출 같은 기본 정보를 함께 본 점수입니다.' FROM DUAL
    UNION ALL SELECT '신용 등급',
           '점수를 좋음·보통·주의 세 단계로 나눈 것',
           '점수 구간에 따라 좋음·보통·주의 세 등급으로 나눕니다. 실제 금융회사 등급과는 다릅니다.' FROM DUAL
    UNION ALL SELECT '부도 확률',
           '빚을 제때 못 갚게 될 가능성을 모델이 추정한 값',
           '비슷한 기록의 합성 고객을 보고 추정한 참고 숫자입니다. 실제로 그렇게 된다는 예측은 아닙니다.' FROM DUAL
    UNION ALL SELECT 'SHAP 영향도',
           '각 항목이 점수를 얼마나 올리거나 내렸는지 나눠 본 값',
           '항목마다 점수를 기준점보다 얼마나 올리거나 내렸는지 나눈 값입니다. 그 항목이 원인이라는 뜻은 아닙니다.' FROM DUAL
    -- 부채·상환 (자산·부채 건전성, DSR 계산기)
    UNION ALL SELECT 'DSR',
           '1년 소득 중 빚 갚는 데 쓰는 돈의 비율',
           '1년 동안 갚는 대출 원금과 이자를 1년 소득으로 나눈 값입니다. 높을수록 빚 갚는 부담이 큽니다.' FROM DUAL
    UNION ALL SELECT '상환 부담률',
           '소득 중 대출 원금과 이자를 갚는 데 드는 몫',
           '1년 원리금 상환액을 1년 소득으로 나눈 비율로, DSR과 같은 방법으로 계산합니다.' FROM DUAL
    UNION ALL SELECT '원리금',
           '갚아야 하는 원금과 이자를 합친 돈',
           '빌린 돈(원금)과 그 돈을 빌린 대가(이자)를 합친 금액입니다. 보통 매달 정해진 원리금을 갚습니다.' FROM DUAL
    UNION ALL SELECT '자산 대비 부채 비율',
           '가진 재산에 비해 빚이 얼마나 되는지',
           '전체 빚을 전체 자산으로 나눈 비율입니다. 100%를 넘으면 가진 재산보다 빚이 더 많다는 뜻입니다.' FROM DUAL
    UNION ALL SELECT '순자산',
           '가진 재산에서 빚을 뺀 나머지',
           '전체 자산에서 전체 부채를 뺀 금액입니다. 0보다 작으면 빚이 재산보다 많은 상태입니다.' FROM DUAL
    UNION ALL SELECT '순자산 대비 부채 비율',
           '빚을 다 갚고 남는 재산에 비해 빚이 얼마나 되는지',
           '전체 빚을 순자산(자산에서 빚을 뺀 금액)으로 나눈 비율입니다. 100%를 넘으면 빚이 순자산보다 많다는 뜻입니다.' FROM DUAL
    -- 소득·현금흐름 (현금흐름·소득 변동성)
    UNION ALL SELECT '변동계수',
           '달마다 소득이 얼마나 들쭉날쭉한지 나타낸 값',
           '월 소득의 표준편차를 평균 소득으로 나눈 값입니다. 클수록 달마다 버는 돈의 차이가 크다는 뜻입니다.' FROM DUAL
    UNION ALL SELECT '소득이 가장 많은 달·적은 달',
           '1년 중 소득이 가장 많은 달과 가장 적은 달',
           '최근 12개월 중 소득이 가장 많은 달과 가장 적은 달입니다. 두 달의 차이가 클수록 달마다 버는 돈이 고르지 않다는 뜻입니다.' FROM DUAL
    UNION ALL SELECT '고정지출',
           '매달 거의 같은 금액이 꼭 나가는 돈',
           '월세, 관리비, 통신비, 보험료처럼 쓰는 양과 상관없이 매달 비슷하게 나가는 지출입니다.' FROM DUAL
    UNION ALL SELECT '현금흐름',
           '한 달 동안 들어온 돈과 나간 돈의 차이',
           '소득에서 지출과 대출 원리금을 뺀 금액입니다. 0보다 작으면 그달은 적자입니다.' FROM DUAL
    UNION ALL SELECT '적자 개월',
           '쓴 돈이 번 돈보다 많았던 달의 수',
           '최근 12개월 중 지출이 소득보다 많았던 달이 몇 번인지 센 값입니다.' FROM DUAL
    -- 신용 거래 (시뮬레이터)
    UNION ALL SELECT '카드 한도 사용률',
           '카드 한도 중 실제로 쓴 비율',
           '월 카드 사용액을 카드 한도로 나눈 비율입니다. 한도에 가깝게 쓸수록 높아집니다.' FROM DUAL
    UNION ALL SELECT '현금서비스',
           '신용카드로 현금을 바로 빌리는 것',
           '카드 한도 안에서 현금을 짧게 빌리는 서비스입니다. 일반 대출보다 이자가 높은 편입니다.' FROM DUAL
    UNION ALL SELECT '대부업 대출',
           '은행이 아닌 대부업체에서 빌린 돈',
           '대부업으로 등록한 회사에서 받은 대출입니다. 은행 대출보다 금리가 높은 경우가 많습니다.' FROM DUAL
    UNION ALL SELECT '연체',
           '갚기로 한 날짜까지 돈을 못 갚은 것',
           '대출 원리금, 카드 대금, 요금 등을 약속한 날짜까지 내지 못한 상태입니다.' FROM DUAL
    -- 시나리오
    UNION ALL SELECT '정책금리',
           '나라의 중앙은행이 정하는 기준이 되는 금리',
           '한국은행이 정하는 기준금리입니다. 오르내리면 대출 금리도 따라 움직이는 경우가 많습니다.' FROM DUAL
) s
ON (t.TERM = s.TERM)
WHEN MATCHED THEN UPDATE SET t.EASY_TEXT = s.EASY_TEXT, t.EXPLANATION = s.EXPLANATION
WHEN NOT MATCHED THEN INSERT (TERM, EASY_TEXT, EXPLANATION) VALUES (s.TERM, s.EASY_TEXT, s.EXPLANATION);

COMMIT;

-- 확인: 21행 이상이어야 한다(다른 용어를 더 넣었다면 그만큼 많다). 옛 이름 '성수기·비수기'는 0이어야 한다.
SELECT COUNT(*) AS GLOSSARY_TERM_COUNT FROM GLOSSARY_TERM;
SELECT COUNT(*) AS OLD_TERM_ZERO FROM GLOSSARY_TERM WHERE TERM = '성수기·비수기';
