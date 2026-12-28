"""实地调查表校验测试。不连接数据库。"""
import unittest

from crawler.field_survey import SurveyRow, load_and_validate, summarise, validate_row


def make_row(**overrides):
    data = {
        "survey_code": "S-001",
        "station_code": "GZ2-009",
        "facility_name": "站厅层A端厕所",
        "facility_type": "TOILET",
        "location_desc": "站厅层往广州南站方向尽头",
        "verifier": "张三",
        "verified_date": "2026-12-24",
    }
    data.update({key: ("" if value is None else str(value)) for key, value in overrides.items()})
    return SurveyRow(line_no=2, data=data)


class FieldSurveyTests(unittest.TestCase):
    def test_complete_row_passes_without_coordinates(self):
        row = validate_row(make_row())
        self.assertEqual([], row.errors, row.errors)

    def test_blank_optional_fields_stay_unverified(self):
        row = validate_row(make_row(has_mother_baby=""))
        self.assertTrue(row.ok)
        self.assertEqual("", row.data["has_mother_baby"], "留空表示未核实，不能当成没有")

    def test_chinese_answers_normalised_to_tri_state(self):
        row = validate_row(make_row(in_station="站内", has_mother_baby="有", paid_area_status="付费区内"))
        self.assertTrue(row.ok, row.errors)
        self.assertEqual("YES", row.data["in_station"])
        self.assertEqual("YES", row.data["has_mother_baby"])
        self.assertEqual("IN", row.data["paid_area_status"])

    def test_unknown_station_code_rejected(self):
        row = validate_row(make_row(station_code="GZ2-099"))
        self.assertFalse(row.ok)
        self.assertIn("station_code", row.errors[0])

    def test_aed_is_not_a_toilet_facility(self):
        row = validate_row(make_row(facility_type="AED"))
        self.assertFalse(row.ok)

    def test_coordinates_require_system_and_source(self):
        row = validate_row(make_row(longitude="113.2770", latitude="23.0980"))
        self.assertFalse(row.ok)
        joined = "；".join(row.errors)
        self.assertIn("coordinate_system", joined)
        self.assertIn("coord_source", joined)

    def test_swapped_longitude_latitude_is_flagged(self):
        row = validate_row(make_row(longitude="23.098", latitude="113.277",
                                    coordinate_system="GCJ02", coord_source="现场GPS"))
        self.assertFalse(row.ok, "超出广州范围的坐标必须报错")

    def test_wgs84_coordinates_warn_before_use(self):
        row = validate_row(make_row(longitude="113.277", latitude="23.098",
                                    coordinate_system="WGS84", coord_source="现场GPS"))
        self.assertTrue(row.ok, row.errors)
        self.assertTrue(any("GCJ02" in note for note in row.warnings), row.warnings)

    def test_future_verified_date_rejected(self):
        row = validate_row(make_row(verified_date="2030-01-01"))
        self.assertFalse(row.ok)

    def test_route_steps_must_be_json_array_of_two(self):
        row = validate_row(make_row(route_steps="{}"))
        self.assertFalse(row.ok)
        good = validate_row(make_row(route_steps='[{"instruction":"直行"},{"instruction":"右转"}]'))
        self.assertTrue(good.ok, good.errors)

    def test_duplicate_survey_code_detected(self):
        import tempfile
        from pathlib import Path
        NL = chr(10)

        header = "survey_code,station_code,facility_name,facility_type,location_desc,verifier,verified_date" + NL
        line = "S-DUP,GZ2-009,站厅厕所,TOILET,站厅层A端,张三,2026-12-24" + NL
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "dup.csv"
            path.write_text(header + line + line, encoding="utf-8")
            rows, errors, _ = load_and_validate(path)
        self.assertEqual(2, len(rows))
        self.assertTrue(any("重复" in error for row in rows for error in row.errors))

    def test_summary_counts_do_not_present_candidates_as_verified(self):
        rows = [validate_row(make_row(survey_code="S-1")),
                validate_row(make_row(survey_code="S-2", station_code="XXX"))]
        summary = summarise(rows)
        self.assertEqual(2, summary["total"])
        self.assertEqual(1, summary["valid"])
        self.assertEqual(1, summary["rejected"])

    def test_template_file_is_parseable(self):
        from pathlib import Path
        path = Path("data/import_template/field_survey_template.csv")
        if not path.exists():
            self.skipTest("需要在项目根目录运行测试")
        rows, errors, _ = load_and_validate(path)
        self.assertGreaterEqual(len(rows), 1)
        self.assertEqual(0, errors, "模板示例行本身应能通过校验")


if __name__ == "__main__":
    unittest.main()
