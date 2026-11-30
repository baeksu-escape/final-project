# N-05·N-12-2 기존 DB용 시드 값 변경 SQL 검사 — 바꾸는 새 값이 저장소 더미 시드와 같은지, 사전 확인 뒤에만 바꾸는지 본다(DB 접속 불필요).
# 실행: fastapi_server 폴더에서 `python -m unittest discover tests -v`
import re
import unittest
from collections import Counter
from pathlib import Path

SQL_DIR = Path(__file__).resolve().parents[2] / "docs/spec/sql"
SQL = (SQL_DIR / "update_seed_user_input_v37.sql").read_text(encoding="utf-8").replace("\r\n", "\n")
TOKEN = re.compile(r"DATE '[^']*'|'(?:[^']|'')*'|[^,\s][^,]*")

# 표 → (시드 파일, 바꾸는 열(SQL 인자 순서), 대상 행 수)
TABLES = {
    "USER_INCOME_MONTH": ("12_seed_user_income_month.sql", ["INCOME_AMT"], 49),
    "USER_ASSET_SNAPSHOT": ("14_seed_user_asset_snapshot.sql", ["TOTAL_ASSET_AMT"], 242),
    "USER_EXPENSE_ITEM": ("15_seed_user_expense_item.sql", ["MONTHLY_AMT"], 400),
    "USER_EASYPAY_USAGE": ("18_seed_user_easypay_usage.sql", ["PAYMENT_COUNT", "PAYMENT_AMT", "ACTIVE_DAYS"], 2182),
    "USER_SOCIAL_INSURANCE_PAYMENT": ("19_seed_user_social_insurance_payment.sql",
                                      ["COVERAGE_STATUS_CODE", "PAYER_TYPE_CODE", "BILLED_AMT", "INDIVIDUAL_AMT", "PAID_AMT",
                                       "DUE_DATE", "PAID_DATE", "PAYMENT_STATUS_CODE"], 195),
}


# 시드 INSERT를 행 ID → {열: SQL 값 문자열}로 읽는다.
def seed_rows(name: str) -> dict:
    rows = {}
    for line in (SQL_DIR / "dummy_db" / name).read_text(encoding="utf-8").splitlines():
        found = re.match(r"INSERT INTO \w+ \(([^)]*)\) VALUES \((.*)\);", line)
        if found:
            columns = [c.strip() for c in found.group(1).split(",")]
            row = dict(zip(columns, [v.strip() for v in TOKEN.findall(found.group(2))]))
            rows[row[columns[0]]] = row
    return rows


# 표 하나의 PL/SQL 블록들에서 u(...) 호출 인자를 모은다.
def calls(table: str) -> list:
    blocks = re.findall(rf"^-- {table} \d+/\d+\n(.*?)^/$", SQL, re.S | re.M)
    return [[v.strip() for v in TOKEN.findall(args)] for block in blocks for args in re.findall(r"^    u\((.*)\);$", block, re.M)]


class SeedInputUpdateSqlTests(unittest.TestCase):
    def test_new_values_equal_the_dummy_seed(self):
        for table, (name, columns, count) in TABLES.items():
            with self.subTest(table=table):
                seed, found = seed_rows(name), calls(table)
                self.assertEqual(len(found), count)
                self.assertEqual(max(Counter(args[0] for args in found).values()), 1)
                for args in found:
                    self.assertEqual(len(args), 3 + 2 * len(columns))
                    row = seed[args[0]]
                    old, new = args[3:3 + len(columns)], args[3 + len(columns):]
                    self.assertEqual([row["USER_ID"], row["BASE_MONTH"]], args[1:3])
                    self.assertEqual([row[c] for c in columns], new, args[0])
                    self.assertNotEqual(old, new, args[0])

    def test_header_counts_match(self):
        self.assertIn("-- 대상 행: 소득 49 · 총자산 242 · 지출 400 · 간편결제 2182 · 사회보험 195", SQL)

    def test_updates_only_after_the_member_check_and_keeps_other_data(self):
        self.assertLess(SQL.index("RAISE_APPLICATION_ERROR(-20001"), SQL.index("UPDATE USER_"))
        self.assertIn("WHENEVER SQLERROR EXIT SQL.SQLCODE ROLLBACK", SQL)
        self.assertNotIn("DELETE ", SQL)
        self.assertNotIn("INSERT ", SQL)
        self.assertEqual(set(re.findall(r"^\s*UPDATE (\w+) SET", SQL, re.M)), set(TABLES))
        self.assertLess(max(len(line.encode("utf-8")) for line in SQL.split("\n")), 2499)

    # 이전 시드 값이 그대로인 행만 바꿔야 화면에서 고친 값이 남는다.
    def test_every_update_requires_the_old_values(self):
        for table, (_, columns, _) in TABLES.items():
            block = re.search(rf"UPDATE {table} SET .*?;", SQL, re.S).group(0)
            for number, column in enumerate(columns, 1):
                self.assertIn(f"DECODE({column}, o{number}, 1, 0) = 1", block, table)


if __name__ == "__main__":
    unittest.main()
