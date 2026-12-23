import unittest

from crawler.pipeline.fragmenter import build_fragment_rows, split_location_fragments
from crawler.sources.official_reference_csv import OfficialReferenceCsvCollector
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CSV_PATH = ROOT / "data" / "reference" / "gzmetro_line2_guide_2025_01_raw.csv"


class FragmenterTests(unittest.TestCase):
    def test_split_chinese_semicolon_without_rewriting(self):
        value = "站厅A口附近；车站控制室附近；C出口市政卫生间"
        self.assertEqual(
            split_location_fragments(value),
            ["站厅A口附近", "车站控制室附近", "C出口市政卫生间"],
        )

    def test_skip_empty_segments(self):
        self.assertEqual(split_location_fragments("A口；；B口；"), ["A口", "B口"])

    def test_fragments_are_never_auto_classified(self):
        record = {
            "station_code": "GZ2-001",
            "station_name": "广州南站",
            "raw_table_text": "女卫生间和母婴室在站台尾端；车控室附近",
        }
        result = build_fragment_rows(record)
        self.assertEqual(len(result), 2)
        self.assertTrue(all(item["proposed_facility_type"] == "UNCLASSIFIED" for item in result))
        self.assertTrue(all(item["facility_type_inferred"] is False for item in result))
        self.assertTrue(all(item["coordinates"] is None for item in result))

    def test_all_reference_stations_produce_fragments(self):
        rows = OfficialReferenceCsvCollector(CSV_PATH).collect()
        output = [fragment for row in rows for fragment in build_fragment_rows(row)]
        self.assertEqual(len(rows), 24)
        self.assertEqual(len(output), 67)
        self.assertTrue(all(item["review_status"] == "PENDING_REVIEW" for item in output))


if __name__ == "__main__":
    unittest.main()
