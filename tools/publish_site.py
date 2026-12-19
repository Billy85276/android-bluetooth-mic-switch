"""Assemble the download site: page + signed APK + update.json, always together so the hash matches.

python tools/publish_site.py <signed.apk> "<release notes>" <output folder>

Needs the Android SDK build tools (ANDROID_HOME). Deploy the output folder afterwards, e.g.
vercel link --yes --project bt-mic-switch && vercel deploy --prod --yes
"""
import glob
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path
from urllib.parse import quote

SITE = "https://bt-mic-switch.vercel.app"
PACKAGE = "io.github.billy85276.btmicswitch"
CERTIFICATE = "a3c0c5ed06bb0d00a4d34b365c5aeb70f9f540f14558e1387e11686f2d29dd15"  # public fingerprint

root = Path(__file__).resolve().parent.parent
apk, notes, out = Path(sys.argv[1]), sys.argv[2], Path(sys.argv[3])
tools = Path(sorted(glob.glob(os.environ["ANDROID_HOME"] + "/build-tools/35*"))[-1])
windows = os.name == "nt"


def run(*command):
    return subprocess.run([str(c) for c in command], check=True, capture_output=True, text=True,
                          encoding="utf-8", errors="replace").stdout


badging = run(tools / ("aapt2.exe" if windows else "aapt2"), "dump", "badging", apk)
package, code, name = re.search(
    r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging).groups()
certificates = run(tools / ("apksigner.bat" if windows else "apksigner"), "verify", "--print-certs", apk)
if package != PACKAGE or CERTIFICATE not in certificates:
    sys.exit("Refused: this is not the official app signed with the official key.")
if "application-debuggable" in badging:
    sys.exit("Refused: debuggable build.")
data = apk.read_bytes()
if b"10.0.2.2" in data:
    sys.exit("Refused: test build.")

shutil.copytree(root / "site", out, dirs_exist_ok=True)
(out / "download").mkdir(exist_ok=True)
(out / "download" / "latest.apk").write_bytes(data)
for legal in ("LICENSE", "NOTICE"):
    shutil.copy(root / legal, out / f"{legal}.txt")
(out / "update.json").write_text(json.dumps({
    "versionCode": int(code), "versionName": name, "apkUrl": SITE + "/download/latest.apk",
    "sha256": hashlib.sha256(data).hexdigest(), "size": len(data), "notes": notes,
}, ensure_ascii=False, indent=2), encoding="utf-8")

header = lambda key, value: {"key": key, "value": value}
(out / "vercel.json").write_text(json.dumps({"headers": [
    {"source": "/(.*)", "headers": [
        header("X-Content-Type-Options", "nosniff"), header("Referrer-Policy", "no-referrer"),
        header("Content-Security-Policy", "default-src 'self'; frame-ancestors 'none'; base-uri 'none'")]},
    {"source": "/update.json", "headers": [header("Cache-Control", "no-cache")]},
    {"source": "/download/latest.apk", "headers": [
        header("Cache-Control", "no-cache"),
        header("Content-Type", "application/vnd.android.package-archive"),
        header("Content-Disposition",
               "attachment; filename*=UTF-8''" + quote(f"藍牙麥克風切換 {name}.apk"))]},
]}, indent=2), encoding="utf-8")
print(f"{name} ({code}) ready in {out}")
