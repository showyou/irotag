#!/usr/bin/env python3
"""Audit the actual merged manifest, APK permissions/signature, and SHA-256.
Run on the development machine from project root after assembleDebug.
Only writes verification/; requires SDK build-tools 35.0.0 and cmdline-tools/latest.
"""
from pathlib import Path
import hashlib
import os
import re
import subprocess
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent.parent
os.chdir(ROOT)
OUT = ROOT / "verification"
OUT.mkdir(exist_ok=True)
(OUT / "security-results.txt").unlink(missing_ok=True)
(OUT / "SHA256SUMS").unlink(missing_ok=True)
SDK = Path(os.environ.get("ANDROID_HOME", ROOT / ".tools/android-sdk"))
APK = ROOT / "app/build/outputs/apk/debug/app-debug.apk"
A = "{http://schemas.android.com/apk/res/android}"

def run(args, name):
    result = subprocess.run([str(x) for x in args], text=True, capture_output=True, check=True)
    (OUT / name).write_text(result.stdout + result.stderr)
    return result.stdout

def check_manifest(text, label):
    root = ET.fromstring(text)
    permissions = {node.get(A + "name") for node in root if node.tag.startswith("uses-permission")}
    assert permissions == {"android.permission.NFC"}, (label, permissions)
    app = root.find("application")
    assert app is not None
    assert app.get(A + "allowBackup") == "false", label
    assert app.get(A + "fullBackupContent") == "false", label
    assert app.get(A + "usesCleartextTraffic") == "false", label
    assert app.get(A + "dataExtractionRules") is not None, label
    exported = [node.get(A + "name") for node in app if node.get(A + "exported") == "true"]
    assert exported == ["jp.showyou.nfcapdutool.MainActivity"], (label, exported)
    assert not app.findall("provider") and not app.findall("service") and not app.findall("receiver"), label
    return f"{label}: permissions=NFC only; backup=false; cleartext=false; exported=launcher only"

merged = list((ROOT / "app/build/intermediates/merged_manifests/debug").rglob("AndroidManifest.xml"))
assert len(merged) == 1, merged
merged_text = merged[0].read_text()
(OUT / "merged-AndroidManifest.xml").write_text(merged_text)
results = [check_manifest(merged_text, "Merged manifest")]
manifest = run([SDK / "cmdline-tools/latest/bin/apkanalyzer", "manifest", "print", APK], "apk-manifest.xml")
results.append(check_manifest(manifest, "APK manifest"))
permissions = run([SDK / "build-tools/35.0.0/aapt2", "dump", "permissions", APK], "apk-permissions.txt")
assert "android.permission.INTERNET" not in permissions
actual = set(re.findall(r"uses-permission(?:-sdk-23)?: name='([^']+)'", permissions))
assert actual == {"android.permission.NFC"}, permissions
run([SDK / "build-tools/35.0.0/aapt2", "dump", "badging", APK], "apk-badging.txt")

backup = run([SDK / "build-tools/35.0.0/aapt2", "dump", "xmltree", APK, "--file", "res/xml/data_extraction_rules.xml"], "apk-backup-rules.txt")
assert "cloud-backup" in backup and "device-transfer" in backup
for domain in ("root", "file", "database", "sharedpref", "external", "device_root", "device_file", "device_database", "device_sharedpref"):
    assert backup.count(f'domain="{domain}"') == 2, domain
assert backup.count('path="."') == 18
results.append("APK backup rules: cloud-backup/device-transfer exclude all 9 storage domains")

run([SDK / "build-tools/35.0.0/apksigner", "verify", "--verbose", "--print-certs", "--min-sdk-version", "26", APK], "apk-signature.txt")
sha = hashlib.sha256(APK.read_bytes()).hexdigest()
(OUT / "SHA256SUMS").write_text(f"{sha}  app/build/outputs/apk/debug/app-debug.apk\n")
results += ["APK signature: verified (debug certificate; not a production signing identity)", f"APK SHA-256: {sha}", f"APK bytes: {APK.stat().st_size}", "NFC/installation/UI tests on a real Android device: NOT RUN"]
summary = "\n".join(results) + "\n"
(OUT / "security-results.txt").write_text(summary)
print(summary)
