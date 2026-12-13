import unittest
from target import choose,release
class TargetTests(unittest.TestCase):
    def test_release_only(self):
        index={"latest":{"release":"26.4","snapshot":"26.4.1-rc-1"},
               "versions":[{"type":"snapshot","id":"26.4.1-rc-1"},{"type":"release","id":"26.4"}]}
        self.assertEqual("26.4",release(index,"")["id"])
        for bad in ["26.4.1-rc-1","26.5","../26.4","26x4","26.4\n"]:
            with self.assertRaises(ValueError):
                release(index,bad)
    def test_exact_api_patch(self):
        loaders=[{"loader":{"stable":s,"version":v}} for s,v in [(True,"0.20.1"),(False,"0.20.2")]]
        apis=["0.8.1+26.4","0.10.0+26.4","0.12.0+26.4.1"]
        self.assertEqual(("0.20.1","0.10.0+26.4"),choose("26.4",loaders,apis))
        self.assertEqual(("0.20.1","0.12.0+26.4.1"),choose("26.4.1",loaders,apis))
        with self.assertRaises(ValueError):
            choose("26.5",loaders,apis)
