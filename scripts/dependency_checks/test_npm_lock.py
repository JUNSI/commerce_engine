import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import scan_dependencies as scan


class NpmLockGraphTest(unittest.TestCase):
    def test_real_npm_rejects_missing_direct_or_transitive_packages(self):
        frontend = scan.ROOT / "admin-console"
        lock = scan.read_json(frontend / "package-lock.json")
        package_json = (frontend / "package.json").read_bytes()
        # Disposable copies exercise npm's validation without fetching anything.
        for missing in (None, "node_modules/@ant-design/icons", "node_modules/@babel/helper-plugin-utils"):
            with self.subTest(missing=missing), tempfile.TemporaryDirectory() as directory:
                fixture = Path(directory)
                (fixture / "package.json").write_bytes(package_json)
                packages = dict(lock["packages"])
                if missing:
                    packages.pop(missing)
                (fixture / "package-lock.json").write_text(json.dumps({**lock, "packages": packages}))
                log = fixture / "npm.log"
                if missing:
                    with self.assertRaisesRegex(ValueError, "incomplete or inconsistent"):
                        scan.check_npm_lock(fixture, log)
                    self.assertIn("missing:", log.read_text())
                else:
                    scan.check_npm_lock(fixture, log)


if __name__ == "__main__":
    unittest.main()
