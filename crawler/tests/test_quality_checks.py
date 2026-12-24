"""数据质量检查测试。不连接数据库。"""
import unittest
from datetime import date

from crawler.quality.checks import check_records, haversine_meters


def facility(**overrides):
    record = {
        "facility_code": "F-1",
        "facility_name": "站厅厕所",
        "station_id": 9,
        "source_id": 3,
        "verification_status": "VERIFIED",
        "last_verified_at": "2026-12-20",
        "paid_area_status": "IN",
        "operating_status": "OPEN",
        "in_station": 1,
    }
    record.update(overrides)
    return record


class QualityCheckTests(unittest.TestCase):
    def test_clean_records_produce_no_errors(self):
        report = check_records([facility()], today=date(2026, 12, 24))
        self.assertEqual(0, len(report.errors), [issue.as_dict() for issue in report.errors])

    def test_missing_source_is_error(self):
        report = check_records([facility(source_id=None)])
        self.assertTrue(any(issue.check == "来源可追溯" for issue in report.errors))

    def test_out_of_range_coordinates_are_error(self):
        report = check_records([facility(longitude=11.9, latitude=2.0, coordinate_system="GCJ02")])
        self.assertTrue(any(issue.check == "坐标范围" for issue in report.errors))

    def test_swapped_coordinates_are_error(self):
        report = check_records([facility(longitude=23.09, latitude=113.27, coordinate_system="GCJ02")])
        self.assertTrue(any("填反" in issue.message for issue in report.errors))

    def test_coordinates_without_crs_are_error(self):
        report = check_records([facility(longitude=113.27, latitude=23.09)])
        self.assertTrue(any(issue.check == "坐标系" for issue in report.errors))

    def test_non_gcj02_crs_is_warning_not_error(self):
        report = check_records([facility(longitude=113.27, latitude=23.09, coordinate_system="WGS84")])
        self.assertEqual(0, len(report.errors))
        self.assertTrue(any(issue.check == "坐标系" for issue in report.warnings))

    def test_stale_verification_is_flagged(self):
        report = check_records([facility(last_verified_at="2024-01-01")], today=date(2026, 12, 24))
        self.assertTrue(any(issue.check == "数据新鲜度" for issue in report.warnings))

    def test_verified_without_verification_time_is_error(self):
        report = check_records([facility(last_verified_at=None)])
        self.assertTrue(any(issue.check == "核实完整性" for issue in report.errors))

    def test_draft_record_must_not_store_no_for_unverified_facility(self):
        report = check_records([facility(verification_status="PENDING", has_mother_baby=0)])
        self.assertTrue(any(issue.check == "未知当作没有" for issue in report.errors),
                        [issue.as_dict() for issue in report.errors])

    def test_same_name_and_floor_in_one_station_is_duplicate_warning(self):
        report = check_records([
            facility(facility_code="F-1", facility_name="站厅厕所", floor_desc="站厅层"),
            facility(facility_code="F-2", facility_name="站厅厕所", floor_desc="站厅层"),
        ])
        self.assertTrue(any(issue.check == "重复记录" for issue in report.issues))

    def test_two_coordinates_within_thirty_meters_are_possible_duplicates(self):
        report = check_records([
            facility(facility_code="F-1", facility_name="甲", longitude=113.27000, latitude=23.09000,
                     coordinate_system="GCJ02"),
            facility(facility_code="F-2", facility_name="乙", longitude=113.27010, latitude=23.09000,
                     coordinate_system="GCJ02"),
        ])
        self.assertTrue(any("相距仅" in issue.message for issue in report.issues))

    def test_conflicting_values_across_records_are_reported(self):
        report = check_records([
            facility(facility_code="F-1", facility_name="站厅厕所", paid_area_status="IN"),
            facility(facility_code="F-2", facility_name="站厅厕所", paid_area_status="OUT"),
        ])
        self.assertTrue(any(issue.check == "来源冲突" for issue in report.errors))

    def test_haversine_matches_expected_scale(self):
        distance = haversine_meters(113.27, 23.09, 113.28, 23.09)
        self.assertGreater(distance, 900)
        self.assertLess(distance, 1100)

    def test_report_can_be_serialised(self):
        report = check_records([facility(source_id=None)])
        payload = report.as_dict()
        self.assertEqual(len(report.issues), len(payload["issues"]))
        self.assertIn("checked", payload)


if __name__ == "__main__":
    unittest.main()
