#!/usr/bin/env python3
"""Fast repository integrity checks for Battery Monitor Pro (stdlib only)."""
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"


def fail(message: str) -> None:
    print(f"[FAIL] {message}", file=sys.stderr)
    raise SystemExit(1)


manifest_path = ROOT / "AndroidManifest.xml"
try:
    manifest = ET.parse(manifest_path).getroot()
except (ET.ParseError, OSError) as exc:
    fail(f"AndroidManifest.xml cannot be parsed: {exc}")

package = manifest.get("package", "")
version_name = manifest.get(ANDROID + "versionName", "")
version_code = manifest.get(ANDROID + "versionCode", "")
if package != "com.bh.monitor":
    fail(f"Unexpected application package: {package!r}")
if not version_name:
    fail("Manifest android:versionName is missing")
try:
    if int(version_code) < 1:
        raise ValueError
except ValueError:
    fail(f"Manifest android:versionCode must be a positive integer: {version_code!r}")

xml_files = [manifest_path, *sorted((ROOT / "res").rglob("*.xml"))]
for path in xml_files:
    try:
        ET.parse(path)
    except (ET.ParseError, OSError) as exc:
        fail(f"Invalid XML in {path.relative_to(ROOT)}: {exc}")

application = manifest.find("application")
if application is None:
    fail("AndroidManifest.xml has no application element")
for component in application:
    if component.tag not in {"activity", "service", "receiver", "provider", "instrumentation"}:
        continue
    class_name = component.get(ANDROID + "name")
    if not class_name:
        continue
    qualified = package + class_name if class_name.startswith(".") else class_name
    source = ROOT / "src" / (qualified.replace(".", "/") + ".java")
    if not source.is_file():
        fail(f"Manifest component {qualified} has no Java source at {source.relative_to(ROOT)}")

readme = (ROOT / "README.md").read_text(encoding="utf-8")
documented_versions = re.findall(
    r"^## (?:Fitur|Patch|BatteryMonitorPro) (\d+(?:\.\d+){1,2})",
    readme,
    flags=re.MULTILINE,
)
if documented_versions:
    def version_key(value: str):
        return tuple(int(part) for part in value.split("."))
    latest_documented = max(documented_versions, key=version_key)
    if latest_documented != version_name:
        fail(
            f"Manifest versionName {version_name} does not match latest README release "
            f"{latest_documented}"
        )

workflow_refs = [
    ".github/workflows/android-build.yml",
    ".github/workflows/build.yml",
]
for relative in workflow_refs:
    if relative not in readme:
        fail(f"README does not document workflow: {relative}")
    if not (ROOT / relative).is_file():
        fail(f"Documented workflow does not exist: {relative}")

build_script = (ROOT / "build_local.sh").read_text(encoding="utf-8")
for required in ("set -euo pipefail", 'apksigner" verify', "BMP_KEYSTORE_PATH"):
    if required not in build_script:
        fail(f"build_local.sh is missing required build/signing contract: {required}")

gitignore_path = ROOT / ".gitignore"
if not gitignore_path.is_file():
    fail(".gitignore is missing")
gitignore = gitignore_path.read_text(encoding="utf-8")
for required in ("/build/", "*.jks", "*.keystore"):
    if required not in gitignore:
        fail(f".gitignore must exclude generated/private file pattern {required}")

print(
    "[OK] Project integrity checks passed: "
    f"{len(xml_files)} XML files, manifest {package} v{version_name} ({version_code}), "
    f"{len(workflow_refs)} documented workflow paths."
)
