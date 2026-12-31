"""List-only overview projection; the full-detail mapping remains independent."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

MAPPER = (Path(__file__).resolve().parents[2] /
          "ruoyi-system/src/main/resources/mapper/system/AppGoodsMapper.xml")


class TravelCatalogMetadataContractTest(unittest.TestCase):
    def test_only_list_mapping_projects_one_optional_hotel_overview(self):
        root = ET.parse(MAPPER).getroot()
        self.assertEqual(root.find("select[@id='selectAppGoodsList']").attrib["resultMap"],
                         "AppGoodsListResult")
        self.assertEqual(root.find("select[@id='selectAppGoodsByGoodsId']").attrib["resultMap"],
                         "AppGoodsResult")
        collection = root.find("resultMap[@id='AppGoodsListResult']/collection")
        self.assertEqual(collection.attrib["property"], "features")
        self.assertEqual(collection.attrib["columnPrefix"], "catalog_")
        self.assertEqual(collection.attrib["notNullColumn"], "id")
        self.assertNotIn("select", collection.attrib)
        sql = " ".join("".join(root.find("sql[@id='selectAppGoodsListVo']").itertext()).split())
        self.assertIn("on g.goods_type = 'hotel'", sql)
        self.assertIn("overview.goods_id = g.goods_id", sql)
        self.assertIn("order by overview.sort_order asc, overview.id asc limit 1", sql)
        self.assertIn("overview.section_name like '%基地概况%'", sql)
        self.assertNotIn("${", sql)
