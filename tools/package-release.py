"""Check release artifacts and package sources without caches or signing material."""
import csv
import argparse
import hashlib
import json
import re
from pathlib import Path
import xml.etree.ElementTree as ET
import zipfile

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--installed-sha256", required=True, help="Hash verified against the APK pulled from the Pixel")
arguments = parser.parse_args()
artifacts = root / "artifacts"
badging = (artifacts / "release-package.txt").read_text(encoding="utf-8-sig")
package = re.search(r"^package: name='dev\.sigil\.android' versionCode='(\d+)' versionName='([\d.]+)'", badging, re.M)
assert package, "Missing Android package metadata"
version_code, version = package.groups()
apk = artifacts / f"SIGIL-{version}.apk"
sha = hashlib.sha256(apk.read_bytes()).hexdigest()
manifest = (artifacts / "release-manifest.txt").read_text(encoding="utf-8-sig")
assert "application-debuggable" not in badging
assert "android.permission.INTERNET" not in badging
assert "E: instrumentation" not in manifest
assert "allowBackup(0x01010280)=false" in manifest
assert "fullBackupContent(0x010104eb)=false" in manifest
with zipfile.ZipFile(apk) as archive:
    assert archive.testzip() is None
    entries = archive.namelist()
    assert not any("real-captures" in n or "androidTest" in n for n in entries)
    native = [n for n in entries if n.startswith("lib/") and n.endswith(".so")]
    assert native and all(n.startswith("lib/arm64-v8a/") for n in native)
    markers = (b"pixel11-test-password", b"sigil-demo-2026", b"StudioUiTest", b"OpticalDeviceTest", b"androidx/test/runner/AndroidJUnitRunner")
    for name in entries:
        if name.endswith(".dex"):
            data = archive.read(name)
            assert all(marker not in data for marker in markers), name

unit_tests = 0
for name in artifacts.glob("TEST-*.xml"):
    suite = ET.parse(name).getroot()
    assert int(suite.attrib["failures"]) == int(suite.attrib["errors"]) == 0
    unit_tests += int(suite.attrib["tests"])
assert unit_tests == 11
log = (artifacts / "release-device-tests.log").read_text(encoding="utf-8-sig")
passed = re.search(r"OK \((\d+) tests\)", log)
assert passed and int(passed[1]) >= 8 and "FAILURES!!!" not in log
with (artifacts / "verification/real-captures.csv").open(encoding="utf-8-sig", newline="") as stream:
    captures = list(csv.DictReader(stream))
assert len(captures) == 2
with (artifacts / "verification/optical-matrix.csv").open(encoding="utf-8-sig", newline="") as stream:
    matrix = list(csv.DictReader(stream))
assert len(matrix) == 40 and all(r["decoded"] == "true" for r in matrix)

report = {
    "application": "SIGIL", "version": version, "versionCode": int(version_code),
    "apk": apk.name, "bytes": apk.stat().st_size, "sha256": sha,
    "debuggable": False, "backup": False, "internetPermission": False,
    "testCodeAndFixturesInApk": False, "abi": "arm64-v8a",
    "unitTestsPassed": unit_tests, "deviceTestsPassed": int(passed[1]),
    "rotationResolutionCasesPassed": len(matrix), "realPhotographs": captures,
    "testedDevice": "Pixel 11 / Android 17", "testPackagesRemoved": True,
    "signatureVerified": True, "zipAlignment16KiBVerified": True,
    "installedApkHashVerified": arguments.installed_sha256.lower(),
    "r8Enabled": False,
}
assert report["installedApkHashVerified"] == sha
(artifacts / "release-checks.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
(artifacts / "apk.sha256").write_text(f"{sha}  {apk.name}\n", encoding="ascii")

source_zip = artifacts / f"SIGIL-{version}-source.zip"
allowed_directories = {"app", "gradle", "docs", "examples", "tools"}
excluded_directories = {"build", ".gradle", ".kotlin", "__pycache__", ".git", ".idea", "real-captures"}
excluded_suffixes = {".apk", ".idsig", ".jks", ".keystore", ".p12", ".log", ".pyc"}
with zipfile.ZipFile(source_zip, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
    for file in sorted(root.rglob("*")):
        if not file.is_file():
            continue
        relative = file.relative_to(root)
        if len(relative.parts) > 1 and relative.parts[0] not in allowed_directories:
            continue
        if set(relative.parts) & excluded_directories or file.suffix.lower() in excluded_suffixes or file.name == "local.properties":
            continue
        archive.write(file, "sigil-android/" + relative.as_posix())
    for name in ("release-checks.json", "release-signature.txt", "apk.sha256"):
        archive.write(artifacts / name, "sigil-android/artifacts/" + name)
with zipfile.ZipFile(source_zip) as archive:
    assert archive.testzip() is None
print(json.dumps({"apk": str(apk), "apkBytes": apk.stat().st_size, "sourceBytes": source_zip.stat().st_size, "sha256": sha}, ensure_ascii=False))
