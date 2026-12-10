import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from version_check import APP_VERSION, is_newer_version, parse_semver


class VersionCheckTest(unittest.TestCase):
    def test_parse_semver_handles_prefix_and_prerelease(self):
        self.assertEqual(parse_semver("v2.0.0"), (2, 0, 0))
        self.assertEqual(parse_semver("V2.1.3-beta.1"), (2, 1, 3))
        self.assertEqual(parse_semver("2.4"), (2, 4, 0))

    def test_is_newer_version_compares_semantically(self):
        self.assertFalse(is_newer_version(APP_VERSION, "v2.0.0"))
        self.assertFalse(is_newer_version("2.0.0", "1.9.9"))
        self.assertTrue(is_newer_version("2.0.0", "v2.0.1"))
        self.assertTrue(is_newer_version("2.0.0", "v2.1.0"))
        self.assertTrue(is_newer_version("2.0.0", "3.0.0"))


if __name__ == "__main__":
    unittest.main()
