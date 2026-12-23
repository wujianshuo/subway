import unittest
from pathlib import Path

from crawler.sources.official_reference_csv import OfficialReferenceCsvCollector
from crawler.pipeline.validation import validate_osm_element
from crawler.sources.osm_overpass import OsmOverpassCollector

ROOT = Path(__file__).resolve().parents[2]


class ReferenceImportTests(unittest.TestCase):
    def test_official_pdf_reference_has_24_candidate_stations(self):
        csv_path = ROOT / "data" / "reference" / "gzmetro_line2_guide_2025_01_raw.csv"
        records = OfficialReferenceCsvCollector(csv_path).collect()
        self.assertEqual(len(records), 24)
        self.assertEqual(len({r["station_code"] for r in records}), 24)
        self.assertTrue(all(r["coordinates"] is None for r in records))
        self.assertTrue(all(r["facility_type"] is None for r in records))
        self.assertTrue(all(r["is_user_displayable"] is False for r in records))

    def test_osm_node_validation(self):
        valid = {"type": "node", "id": 12, "lat": 23.1, "lon": 113.2,
                 "tags": {"amenity": "toilets"}}
        self.assertEqual(validate_osm_element(valid), [])

    def test_osm_query_builder(self):
        collector = OsmOverpassCollector((23.0, 113.0, 23.2, 113.4))
        query = collector.build_query()
        self.assertIn('node["amenity"="toilets"]', query)
        self.assertIn('way["amenity"="toilets"]', query)
        self.assertIn('relation["amenity"="toilets"]', query)

    def test_osm_invalid_bbox_rejected(self):
        with self.assertRaises(ValueError):
            OsmOverpassCollector((23.2, 113.4, 23.0, 113.0))


if __name__ == "__main__":
    unittest.main()
