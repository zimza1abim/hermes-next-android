# Releasing Hermes Next

Hermes Next is in no store. It is released here, as an APK.

1. Raise `appVersionName` in `app/build.gradle.kts` and both version lines and the table in `README.md`.
2. Write what changed in `release-notes/v<version>.md`.
3. Merge to `main` and run the workflow **Release GitHub APK** from the Actions tab.

It tests, builds and publishes `hermes-next-v<version>-github.apk` under the tag `v<version>`. The APK is signed with
the debug key in the repository secret `DEBUG_KEYSTORE_BASE64`, the key of the installed app. The run stops before it
builds when the secret holds another key, and before it publishes when the APK carries another certificate: Android
would refuse such an update. Keep a copy of that key; without it no installed app can be updated.

## Before a release

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug --no-daemon
python -m unittest discover -s tools/tests -p "test_*.py"
python tools/check_markdown.py
```
