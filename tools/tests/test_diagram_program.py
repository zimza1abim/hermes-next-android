"""The program that draws diagrams is the published one, unchanged, and is named in the notices."""

import hashlib
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PROGRAM = ROOT / "app/src/main/assets/diagrams/pele.js"
# package/dist/pele.global.js of https://registry.npmjs.org/pele/-/pele-1.13.0.tgz
VERSION = "1.13.0"
SHA256 = "0b0a46c57a5a6971670c09f5ec4066705bd78505f90fd11adf6260325efa0910"


class DiagramProgramTest(unittest.TestCase):
    def test_it_is_the_published_file(self) -> None:
        self.assertEqual(hashlib.sha256(PROGRAM.read_bytes()).hexdigest(), SHA256)

    def test_the_notices_name_it_with_its_licence(self) -> None:
        for notices in ("THIRD-PARTY-NOTICES", "app/src/main/assets/third-party-notices.txt"):
            text = (ROOT / notices).read_text(encoding="utf-8")
            self.assertIn(f"Pele {VERSION}", text)
            self.assertIn("Copyright (c) 2026 kepano", text)


if __name__ == "__main__":
    unittest.main()
