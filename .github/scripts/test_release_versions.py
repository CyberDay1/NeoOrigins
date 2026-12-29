import unittest

from validate_release_versions import ROOT, check_ranges, versions


class ReleaseVersionsTest(unittest.TestCase):
    def test_master_listing_and_regression(self):
        workflow = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf8")
        self.assertEqual(["26.1.2"], versions(workflow)["26.1"])
        for extra in ("26.1", "26.1.1"):
            with self.assertRaises(ValueError):
                versions(workflow.replace("            26.1.2\n", f"            {extra}\n            26.1.2\n"))

    def test_game_and_loader_floors(self):
        check_ranges(["1.21.1"], "[1.21.1,1.22)", "[21.1.224,)")
        check_ranges(["26.4", "26.4.1"], "[26.4,26.5)", "[26.4.0.6-beta,)")
        check_ranges(["26.1.2"], "[26.1.2,26.2)", "[26.1.2.29-beta,)")
        for version in ("26.1", "26.1.1", "26.2"):
            with self.assertRaises(ValueError):
                check_ranges([version], "[26.1.2,26.2)", "[26.1.2.29-beta,)")
        with self.assertRaises(ValueError):
            check_ranges(["26.1.2"], "[26.1,26.2)", "[26.1.2.29-beta,)")


if __name__ == "__main__":
    unittest.main()
