"""The staged APK and every publishing consumer must agree on the fork identity."""
import ast
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]

class ForkReleaseIdentityTests(unittest.TestCase):
    def test_staging_and_workflow_artifact_prefixes_agree(self):
        gradle = (ROOT / 'app/build.gradle.kts').read_text()
        prefix = re.search(r'val distributionArtifactName = "([^$]+)', gradle).group(1)
        for name in ['1-orchestration-release.yml', '2-publish-github-apk.yml', '_publish-play-store.yml']:
            workflow = (ROOT / '.github/workflows' / name).read_text()
            prefixes = re.findall(r'(hermes-[a-z]+-v)(?=[$*])', workflow)
            self.assertTrue(prefixes, name)
            self.assertEqual(set(prefixes), {prefix}, name)

    def test_package_verification_and_publish_targets_agree(self):
        gradle = (ROOT / 'app/build.gradle.kts').read_text()
        package = re.search(r'applicationId = "([^"]+)"', gradle).group(1)
        workflow = (ROOT / '.github/workflows/1-orchestration-release.yml').read_text()
        self.assertEqual(re.search(r'--expected-package ([\w.]+)', workflow).group(1), package + '.github')
        play = (ROOT / '.github/workflows/_publish-play-store.yml').read_text()
        self.assertEqual(re.search(r'packageName: ([\w.]+)', play).group(1), package)
        tree = ast.parse((ROOT / 'tools/publish_play_listing.py').read_text())
        value = next(n.value.value for n in tree.body if isinstance(n, ast.Assign)
                     and any(isinstance(t, ast.Name) and t.id == 'PACKAGE_NAME' for t in n.targets))
        self.assertEqual(value, package)
