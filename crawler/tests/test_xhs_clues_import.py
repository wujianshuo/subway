"""小红书人工摘录线索导入测试。不联网，不连数据库。"""
import unittest
from pathlib import Path

from crawler.import_xhs_clues import (
    Clue, MAX_PER_RUN, MAX_SNIPPET, STATION_CODES, read_clues, validate_row, validate_rows,
)


def clue(**over):
    data = {
        "clue_id": "XHS-20261224-01",
        "found_date": "2026-12-24",
        "station_guess": "昌岗",
        "station_code": "GZ2-009",
        "claim_type": "CLAIM_LOCATION_WRONG",
        "summary": "有用户说昌岗站厕所位置描述与实际不符",
        "original_snippet": "跟着指引走到B出口找不到",
        "author_handle": "某用户",
        "note_url": "https://www.xiaohongshu.com/explore/abc123",
        "published_date": "2026-12-20",
        "collector": "张三",
        "verify_priority": "HIGH",
        "notes": "",
    }
    data.update({k: ("" if v is None else str(v)) for k, v in over.items()})
    return Clue(2, data)


class XhsClueImportTests(unittest.TestCase):
    def test_complete_row_passes(self):
        row = validate_row(clue())
        self.assertEqual([], row.errors, row.errors)

    def test_non_xhs_url_rejected(self):
        row = validate_row(clue(note_url="https://weibo.com/x"))
        self.assertTrue(any("note_url" in e for e in row.errors))

    def test_bad_station_code_rejected(self):
        row = validate_row(clue(station_code="GZ2-099"))
        self.assertTrue(any("station_code" in e for e in row.errors))

    def test_blank_station_code_allowed_when_guess_is_uncertain(self):
        row = validate_row(clue(station_code="", station_guess="不确定"))
        self.assertEqual([], row.errors, row.errors)

    def test_unknown_claim_type_rejected(self):
        row = validate_row(clue(claim_type="SOMETHING"))
        self.assertTrue(any("claim_type" in e for e in row.errors))

    def test_aed_like_content_not_a_claim_type(self):
        row = validate_row(clue(claim_type="AED_INFO"))
        self.assertTrue(any("claim_type" in e for e in row.errors))

    def test_overlong_snippet_rejected(self):
        row = validate_row(clue(original_snippet="长" * (MAX_SNIPPET + 1)))
        self.assertTrue(any("original_snippet" in e for e in row.errors),
                        "snippet 超长应被拒绝，避免整段转载")

    def test_too_short_summary_rejected(self):
        row = validate_row(clue(summary="厕所"))
        self.assertTrue(any("summary" in e for e in row.errors))

    def test_missing_author_rejected(self):
        row = validate_row(clue(author_handle=""))
        self.assertTrue(any("author_handle" in e for e in row.errors))

    def test_bad_priority_rejected(self):
        row = validate_row(clue(verify_priority="URGENT"))
        self.assertTrue(any("verify_priority" in e for e in row.errors))

    def test_duplicate_clue_id_detected(self):
        rows, errors, _ = validate_rows([clue(), clue(clue_id="XHS-20261224-01")])
        self.assertEqual(2, len(rows))
        self.assertTrue(any("重复" in e for r in rows for e in r.errors))

    def test_24_station_codes_covered(self):
        self.assertEqual(24, len(STATION_CODES))
        self.assertIn("GZ2-001", STATION_CODES)
        self.assertIn("GZ2-024", STATION_CODES)

    def test_max_per_run_guard(self):
        self.assertEqual(50, MAX_PER_RUN, "单次导入上限应为 50，防止过量人工操作")

    def test_template_csv_is_parseable_and_valid(self):
        path = Path("data/manual_clues/xiaohongshu_clues.csv")
        if not path.exists():
            self.skipTest("需要在项目根目录运行")
        rows, errors, _ = validate_rows(read_clues(path))
        self.assertGreaterEqual(len(rows), 2)
        self.assertEqual(0, errors, "模板示例行应全部通过校验")


if __name__ == "__main__":
    unittest.main()
