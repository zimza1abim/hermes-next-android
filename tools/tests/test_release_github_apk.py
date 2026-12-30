"""The one-button GitHub release: only the app's own key may sign it, and nothing is published unchecked."""

import base64
import contextlib
import io
import os
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from tools import restore_debug_keystore
from tools.tests.test_workflow_contracts import ROOT, read_workflow


class ReleaseWorkflowTests(unittest.TestCase):
    def setUp(self) -> None:
        self.workflow = read_workflow("release-github-apk.yml")

    def test_runs_only_by_hand_from_main(self) -> None:
        triggers = self.workflow.split("\non:\n", 1)[1].split("\npermissions:", 1)[0]
        self.assertEqual(triggers.strip(), "workflow_dispatch:")
        self.assertIn("refs/heads/main", self.workflow)

    def test_the_key_is_checked_before_the_build_and_the_apk_before_publishing(self) -> None:
        order = [self.workflow.index(step) for step in (
            "tools/restore_debug_keystore.py", ":app:stageGithubReleaseApk", "tools/verify_release_apk.py", "gh release create",
        )]
        self.assertEqual(order, sorted(order))
        self.assertEqual(self.workflow.count('--expected-cert-sha256 "$SIGNING_CERT_SHA256"'), 2)
        self.assertRegex(self.workflow, r"SIGNING_CERT_SHA256: [0-9a-f]{64}\n")

    def test_a_failed_check_inside_a_pipe_stops_the_run(self) -> None:
        # GitHub's unnamed default shell runs without pipefail: `verify | tee` would pass whatever verify says.
        self.assertRegex(self.workflow, r"defaults:\n\s+run:\n(?:\s+#.*\n)*\s+shell: bash\n")

    def test_the_key_reaches_one_step_and_is_removed(self) -> None:
        self.assertEqual(self.workflow.count("secrets."), 1)
        self.assertIn("DEBUG_KEYSTORE_BASE64: ${{ secrets.DEBUG_KEYSTORE_BASE64 }}", self.workflow)
        # An expression inside a script would put the value into the script's text.
        for script in re.findall(r"run: \|\n((?:          .*\n|\n)+)", self.workflow):
            self.assertNotIn("${{", script)
        self.assertRegex(self.workflow, r"if: always\(\)\n\s+run: rm -rf")

    def test_it_publishes_this_app_and_nothing_to_a_store(self) -> None:
        gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn(re.search(r'applicationId = "([^"]+)"', gradle).group(1) + ".github", self.workflow)
        self.assertIn(re.search(r'val distributionArtifactName = "([^$]+)', gradle).group(1), self.workflow)
        self.assertNotRegex(self.workflow, r"(?i)google-?play|bundlePlay")

    def test_the_checked_in_version_has_its_notes(self) -> None:
        gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
        version = re.search(r'val appVersionName = "([^"]+)"', gradle).group(1)
        self.assertTrue((ROOT / "release-notes" / f"v{version}.md").read_text(encoding="utf-8").strip())


class DecodeTests(unittest.TestCase):
    def test_takes_the_forms_a_pc_makes(self) -> None:
        key = bytes(range(256))
        plain = base64.b64encode(key).decode()
        wrapped = "\r\n".join(plain[i:i + 64] for i in range(0, len(plain), 64))
        for text in (plain, plain + "\n", wrapped, "\ufeff" + plain, f"-----BEGIN CERTIFICATE-----\r\n{wrapped}\r\n-----END CERTIFICATE-----\r\n"):
            self.assertEqual(restore_debug_keystore.decode(text), key)

    def test_refuses_what_is_no_base64(self) -> None:
        for text in ("", " \n", "C:\\Users\\me\\.android\\debug.keystore"):
            with self.assertRaises(ValueError):
                restore_debug_keystore.decode(text)


@unittest.skipUnless(shutil.which("keytool"), "keytool is not installed")
class RestoreTests(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        source = Path(self._tmp.name) / "source.keystore"
        subprocess.run(
            ["keytool", "-genkeypair", "-keystore", str(source), "-storepass", "android", "-keypass", "android", "-alias", "androiddebugkey",
             "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=Android Debug,O=Android,C=US"],
            check=True, capture_output=True,
        )
        self.cert = restore_debug_keystore.certificates(source)[0]
        self.secret = base64.b64encode(source.read_bytes()).decode()
        self.out = Path(self._tmp.name) / "user" / "debug.keystore"

    def restore(self, secret: str, cert: str) -> tuple[int, str]:
        said = io.StringIO()
        with mock.patch.dict(os.environ, {"DEBUG_KEYSTORE_BASE64": secret}), contextlib.redirect_stderr(said), contextlib.redirect_stdout(said):
            code = restore_debug_keystore.main(["--out", str(self.out), "--expected-cert-sha256", cert])
        return code, said.getvalue()

    def test_writes_the_apps_key(self) -> None:
        self.assertEqual(self.restore(self.secret, self.cert.upper())[0], 0)
        self.assertEqual(base64.b64encode(self.out.read_bytes()).decode(), self.secret)

    def test_another_key_leaves_nothing_behind_and_the_log_does_not_show_it(self) -> None:
        for secret in (self.secret, base64.b64encode(b"no keystore").decode(), ""):
            code, said = self.restore(secret, "0" * 64)
            self.assertEqual(code, 1)
            self.assertFalse(self.out.exists())
            self.assertIn("::error::", said)
            if secret:
                self.assertNotIn(secret[:24], said)


if __name__ == "__main__":
    unittest.main()
