#!/usr/bin/env python3
"""Write the signing key from the DEBUG_KEYSTORE_BASE64 secret and check that it is the app's.

The `github` APK is signed with Android's debug key. A build machine without one makes a new one, and an APK
signed with that cannot update the installed app. So the key comes from a secret, and the run stops here when
its certificate is not the expected one. Prints certificate digests only, never the key.
"""

from __future__ import annotations

import argparse
import base64
import binascii
import os
import re
import subprocess
import sys
from pathlib import Path

SECRET = "DEBUG_KEYSTORE_BASE64"
# Android Studio and Gradle make every debug keystore with these; they protect nothing.
STORE_PASSWORD = "android"
KEYTOOL_SHA256_RE = re.compile(r"SHA-?256:\s*((?:[0-9A-Fa-f]{2}:){31}[0-9A-Fa-f]{2})")


def decode(text: str) -> bytes:
    """The keystore in [text]: plain base64, wrapped lines, or what `certutil -encode` writes around them."""
    lines = [line.strip().lstrip("\ufeff") for line in text.splitlines()]
    joined = re.sub(r"\s", "", "".join(line for line in lines if not line.startswith("-----")))
    if not joined:
        raise ValueError(f"the secret {SECRET} is missing or empty")
    try:
        return base64.b64decode(joined, validate=True)
    except binascii.Error as exc:
        raise ValueError(f"the secret {SECRET} is not base64 ({exc})") from exc


def certificates(keystore: Path) -> list[str]:
    result = subprocess.run(
        ["keytool", "-J-Duser.language=en", "-list", "-v", "-keystore", str(keystore), "-storepass", STORE_PASSWORD],
        capture_output=True, text=True, timeout=60,
    )
    if result.returncode != 0:
        raise ValueError(f"the secret {SECRET} is not a debug keystore that opens with Android's own password")
    return [match.replace(":", "").lower() for match in KEYTOOL_SHA256_RE.findall(result.stdout)]


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--out", required=True, help="Where to write the keystore")
    parser.add_argument("--expected-cert-sha256", required=True, help="Certificate digest of the installed app")
    args = parser.parse_args(argv)

    out = Path(args.out)
    try:
        key = decode(os.environ.get(SECRET, ""))
        out.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        out.touch(mode=0o600)
        out.write_bytes(key)
        found = certificates(out)
        if found != [args.expected_cert_sha256.lower()]:
            raise ValueError(
                f"the key in {SECRET} is not the one the installed app is signed with: "
                f"expected {args.expected_cert_sha256.lower()}, found {', '.join(found) or 'none'}"
            )
    except (ValueError, OSError, subprocess.TimeoutExpired) as exc:
        out.unlink(missing_ok=True)
        print(f"::error::Signing key refused: {exc}", file=sys.stderr)
        return 1
    print(f"Signing certificate: {found[0]}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
