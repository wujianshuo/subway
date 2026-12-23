import unittest

from crawler.sources.osm_line2_route import (
    OsmLine2RouteCollector,
    STATIONS,
    haversine_m,
)


class OsmLine2RouteTests(unittest.TestCase):
    def test_station_query_uses_line2_relation_and_known_station_names(self):
        query = OsmLine2RouteCollector().build_station_query()
        self.assertIn("relation(3244073)", query)
        self.assertIn("白云公园", query)
        self.assertIn("嘉禾望岗", query)

    def test_toilet_query_is_per_station_not_citywide(self):
        collector = OsmLine2RouteCollector(radius_m=450)
        query = collector.build_toilet_query([
            {"station_code": "GZ2-019", "lat": 23.13, "lon": 113.26},
            {"station_code": "GZ2-020", "lat": 23.14, "lon": 113.27},
        ])
        self.assertIn('nwr(around:450,23.13,113.26 )', query)
        self.assertIn('nwr(around:450,23.14,113.27 )', query)
        self.assertIn('["amenity"="toilets"]', query)

    def test_station_match_is_exact_against_aliases(self):
        collector = OsmLine2RouteCollector()
        self.assertEqual(collector.match_station({"name": "白云公园"}), "GZ2-019")
        self.assertIsNone(collector.match_station({"name": "白云公园附近商场"}))

    def test_haversine_distance(self):
        self.assertAlmostEqual(haversine_m(0, 0, 0, 0), 0.0)
        self.assertGreater(haversine_m(23.0, 113.0, 23.001, 113.0), 100.0)

    def test_station_seed_has_24_stops(self):
        self.assertEqual(len(STATIONS), 24)


if __name__ == "__main__":
    unittest.main()
