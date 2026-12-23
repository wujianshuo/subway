import unittest
from crawler.fetch_official_facility_pdf import SOURCE_URL, SOURCE_CODE


class OfficialPdfCrawlerTests(unittest.TestCase):
    def test_official_source_is_configured(self):
        self.assertTrue(SOURCE_URL.startswith("https://www.gz.gov.cn/"))
        self.assertEqual(SOURCE_CODE, "GZMTR_FACILITY_GUIDE_2025_01")


if __name__ == "__main__":
    unittest.main()
