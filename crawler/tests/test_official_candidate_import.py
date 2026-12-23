import unittest
from pathlib import Path

from crawler.import_facility_candidates import DEFAULT_CSV, read_candidates


class OfficialCandidateImportTests(unittest.TestCase):
    def test_candidate_csv_has_unique_codes_and_expected_stations(self):
        rows = read_candidates(DEFAULT_CSV)
        self.assertGreaterEqual(len(rows), 25)
        self.assertEqual(len(rows), len({row["candidate_code"] for row in rows}))
        self.assertEqual(len({row["station_code"] for row in rows}), 24)

    def test_baiyun_park_candidate_is_exit_c_and_not_navigation(self):
        rows = read_candidates(DEFAULT_CSV)
        baiyun = [row for row in rows if row["station_code"] == "GZ2-019"]
        self.assertEqual(len(baiyun), 1)
        self.assertEqual(baiyun[0]["candidate_type"], "STATION_TOILET")
        self.assertEqual(baiyun[0]["location_desc"], "C出口通道")


if __name__ == "__main__":
    unittest.main()
