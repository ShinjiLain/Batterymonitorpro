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

uses_sdk = manifest.find("uses-sdk")
if uses_sdk is None:
    fail("AndroidManifest.xml has no uses-sdk element")
try:
    min_sdk = int(uses_sdk.get(ANDROID + "minSdkVersion", "0"))
    target_sdk = int(uses_sdk.get(ANDROID + "targetSdkVersion", "0"))
except ValueError:
    fail("Manifest minSdkVersion and targetSdkVersion must be numeric")
if min_sdk < 26:
    fail(f"minSdkVersion must remain >= 26, got {min_sdk}")
if target_sdk < 36:
    fail(f"targetSdkVersion must be >= 36, got {target_sdk}")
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
scene_service = next((node for node in application.findall("service")
                      if node.get(ANDROID + "name") == ".SceneOverlayService"), None)
if scene_service is None:
    fail("SceneOverlayService declaration is missing")
if scene_service.get(ANDROID + "foregroundServiceType") != "specialUse":
    fail("SceneOverlayService must declare foregroundServiceType=specialUse")
subtype = scene_service.find("property")
if subtype is None or subtype.get(ANDROID + "name") != "android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE":
    fail("SceneOverlayService must document its special-use foreground service subtype")

main_activity = (ROOT / "src/com/bh/monitor/MainActivity.java").read_text(encoding="utf-8")
for required in (
    "setAllowFileAccess(false)",
    "setAllowContentAccess(false)",
    "setAllowUniversalAccessFromFileURLs(false)",
    "https://appassets.androidplatform.net/assets/www/index.html",
    "onRenderProcessGone",
    'removeJavascriptInterface("AndroidBridge")',
):
    if required not in main_activity:
        fail(f"MainActivity WebView hardening is missing: {required}")
for forbidden in (
    "setAllowFileAccess(true)",
    "setAllowUniversalAccessFromFileURLs(true)",
    'file:///android_asset/www/index.html',
):
    if forbidden in main_activity:
        fail(f"Unsafe legacy WebView configuration remains: {forbidden}")

for required in (
    "private FrameLayout createDashboardRoot()",
    "WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()",
    "return WindowInsets.CONSUMED;",
    "private void attachDashboardWebView(WebView view)",
    "attachDashboardWebView(replacement)",
    "View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION",
):
    if required not in main_activity:
        fail(f"Android system-bar inset handling is incomplete: {required}")
if "setOnApplyWindowInsetsListener" in main_activity.split("private WebView createDashboardWebView()", 1)[1]:
    fail("Window insets must be handled by the native parent, not WebView padding")

telemetry_source = (ROOT / "src/com/bh/monitor/TelemetryCollector.java").read_text(encoding="utf-8")
current_converter = re.search(
    r"private double toMa\(double microAmps\)\s*\{([^}]+)\}",
    telemetry_source,
)
if current_converter is None or "microAmps / 1000.0" not in current_converter.group(1):
    fail("Sysfs current values must be normalized from microamps using the kernel ABI")
if "Math.abs(x) >= 20000.0" in telemetry_source:
    fail("Magnitude-based sysfs current unit guessing must not return")

tile_source = (ROOT / "src/com/bh/monitor/HudQuickSettingsTile.java").read_text(encoding="utf-8")
manifest_text = manifest_path.read_text(encoding="utf-8")
for required in (
    "BIND_QUICK_SETTINGS_TILE",
    "android.service.quicksettings.action.QS_TILE",
):
    if required not in manifest_text:
        fail(f"Quick Settings tile manifest declaration is missing: {required}")
if "SceneOverlayService.ACTION_START" not in tile_source or "SceneOverlayService.ACTION_STOP" not in tile_source:
    fail("Quick Settings tile must provide explicit HUD start/stop actions")

hud_service = (ROOT / "src/com/bh/monitor/SceneOverlayService.java").read_text(encoding="utf-8")
for required in (
    "hudAlphaStep = Math.max(3, Math.min(10",
    "DisplayRefreshController.restoreTemporary(SceneOverlayService.this, shellRef)",
    "DisplayRefreshController.apply(",
    "touch:NO-NODE",
    "executeConfirmedPowerAction",
    "private boolean requestPreferredRefreshRate(int hz)",
    "params.preferredRefreshRate = (float) hz;",
    "int activeDisplayHz = getCurrentDisplayRefreshRate();",
    "DisplayRefreshController.activeHz(SceneOverlayService.this)",
    "DisplayRefreshController.selectedHz(SceneOverlayService.this)",
    "RefreshRateTiles.ACTION_TILE_APPLIED",
):
    if required not in hud_service:
        fail(f"HUD regression check is missing: {required}")

refresh_source = (ROOT / "src/com/bh/monitor/DisplayRefreshController.java").read_text(encoding="utf-8")
if "requestWindowRefreshRate(android.app.Activity activity, int hz)" not in refresh_source:
    fail("Dashboard refresh preference must be requested through its Activity window")
if "preferredRefreshRate = hz == 0 ? 0f : (float) hz;" not in refresh_source:
    fail("Dashboard Activity window must release or request its preferred refresh rate")
for required in (
    'putBoolean("secure_backup", true)',
    '"miui_refresh_rate"',
    '"user_refresh_rate"',
    'putBoolean("vendor_votes_migrated", true)',
    "restoreVendorSnapshot(",
    "restoreTemporary(",
    "restoreAuto(",
    "same(wanted, read(shell))",
):
    if required not in refresh_source:
        fail(f"Refresh rate restore or verification is missing: {required}")
if "if (verified) currentRefreshHz = target;" in hud_service:
    fail("Refresh-rate UI must not claim the requested target without active-mode verification")

# Refresh selection must remain consistent across the dashboard, HUD and tiles.
for required in (
    "public static int selectionHz(Context c)",
    "return p.edit().putInt(\"qs_target\", hz).commit();",
    'wanted[0] = hz + ".0";',
    'wanted[1] = hz + ".0";',
    "return restore(c, shell);",
):
    if required not in refresh_source:
        fail(f"Shared refresh selection behavior is missing: {required}")
if 'wanted[2] = String.valueOf(hz)' in refresh_source or 'wanted[3] = "1"' in refresh_source:
    fail("Normal refresh selection must not reapply HyperOS Secure overrides")
if "DisplayRefreshController.selectedHz(SceneOverlayService.this)" not in hud_service:
    fail("Mini HUD refresh selection must follow the shared saved target")
main_activity_refresh = (ROOT / "src/com/bh/monitor/MainActivity.java").read_text(encoding="utf-8")
if "DisplayRefreshController.selectionHz(MainActivity.this)" not in main_activity_refresh:
    fail("Dashboard must initialize refresh selector from the selected policy")
if "DisplayRefreshController.requestWindowRefreshRate(MainActivity.this, hz);" not in main_activity_refresh:
    fail("Dashboard selection must request refresh through the Activity window")
if "DisplayRefreshController.selectedHz(this)" not in main_activity_refresh:
    fail("Activity window refresh preference must resync after resume")
if "mode fisik Android masih" in hud_service or "Target " + '" + target' in hud_service and "tersimpan, tetapi" in hud_service:
    fail("Refresh confirmation must not present stale physical-mode warning text")
refresh_dashboard = (ROOT / "assets/www/index.html").read_text(encoding="utf-8")
if "window.onRefreshRateState" not in refresh_dashboard:
    fail("Dashboard refresh controls must restore their selected state after loading")
scene_controller = (ROOT / "src/com/bh/monitor/SceneOverlayController.java").read_text(encoding="utf-8")
if "setRefreshRate(Context context, int hz)" not in scene_controller:
    fail("Refresh commands must expose one shared Context-based service route")
if "SceneOverlayController.setRefreshRate(MainActivity.this, hz)" not in main_activity_refresh:
    fail("Control Studio must use the same refresh service route as Dashboard")
refresh_tiles = (ROOT / "src/com/bh/monitor/RefreshRateTiles.java").read_text(encoding="utf-8")
if "SceneOverlayController.setRefreshRate(app, choice)" not in refresh_tiles:
    fail("Quick Settings refresh tiles must use the same refresh service route")

for component in application:
    if component.tag not in {"activity", "service", "receiver", "provider", "instrumentation"}:
        continue
    class_name = component.get(ANDROID + "name")
    if not class_name:
        continue
    qualified = package + class_name if class_name.startswith(".") else class_name
    # ShizukuProvider is supplied by the pinned provider AAR bundled during build.
    if qualified == "rikka.shizuku.ShizukuProvider":
        continue
    outer, _, nested = qualified.partition("$")
    source = ROOT / "src" / (outer.replace(".", "/") + ".java")
    if not source.is_file():
        fail(f"Manifest component {qualified} has no Java source at {source.relative_to(ROOT)}")
    if nested and f"class {nested} " not in source.read_text(encoding="utf-8"):
        fail(f"Manifest nested component {qualified} has no class declaration")

# Mini HUD size recovery must not depend on the resize panel or a visible handle.
hud_reset_checks = (
    'params.width = WindowManager.LayoutParams.WRAP_CONTENT;',
    'params.height = WindowManager.LayoutParams.WRAP_CONTENT;',
    'putBoolean("height_customized", false)',
    'private void resetHudSizeToDefault(boolean notifyUser)',
    'setOnLongClickListener(new View.OnLongClickListener()',
    'if (hudMode == MODE_MINI) resetHudSizeToDefault(false);',
    'btnResetSizeRef.setOnClickListener',
    'rowHudResizeHandles.setVisibility(View.GONE)',
)
for required in hud_reset_checks:
    if required not in hud_service:
        fail(f"Mini HUD emergency size reset is incomplete: {required}")
hud_layout = (ROOT / "res/layout/scene_hud_overlay.xml").read_text(encoding="utf-8")
if 'android:id="@+id/btn_hud_reset_size"' not in hud_layout or 'android:text="RESET"' not in hud_layout:
    fail("Mini HUD must expose a dedicated RESET size control")

# Pending feature integration must stay wired into the manifest and app bridge.
required_feature_sources = (
    "ShizukuIntegration.java",
    "DualCellCalibrator.java",
    "BatteryAlarmReceiver.java",
    "DeepSleepAnalyzer.java",
    "BatteryWidgetProvider.java",
    "BootReceiver.java",
)
source_dir = ROOT / "src/com/bh/monitor"
for name in required_feature_sources:
    if not (source_dir / name).is_file():
        fail(f"Battery Monitor Pro 3.6.0 feature source is missing: {name}")

# Shizuku must be a true opt-in integration, not an app startup requirement.
shizuku_source = (source_dir / "ShizukuIntegration.java").read_text(encoding="utf-8")
if 'getBoolean(KEY_SHIZUKU_ENABLED, false)' not in shizuku_source:
    fail("Shizuku must default to disabled on fresh installs")
if "if (!isEnabled(context)) return disabledStatus();" not in shizuku_source:
    fail("Shizuku status/diagnostics must short-circuit while integration is disabled")
if "if (!isEnabled(context)) return \"SHIZUKU_INTEGRATION_DISABLED\";" not in shizuku_source:
    fail("Shizuku permission requests must be blocked while integration is disabled")
if "if (ShizukuIntegration.isEnabled(this))" not in main_activity:
    fail("MainActivity must register Shizuku callbacks only when the integration is enabled")
dashboard = (ROOT / "assets/www/index.html").read_text(encoding="utf-8")
for required in ("Shizuku / Sui Integration", "Aktifkan integrasi Shizuku",
                 "window.__bmpShizukuEnabled=false", "AndroidBridge.setShizukuEnabled"):
    if required not in dashboard:
        fail(f"Optional Shizuku UI is incomplete: {required}")

for required in (
    ".actionbar{bottom:58px",
    ".bottomnav{height:58px",
    "#hzBar{position:fixed;bottom:116px",
):
    if required not in dashboard:
        fail(f"Dashboard bottom controls are missing safe-viewport positioning: {required}")
if "env(safe-area-inset-bottom)" in dashboard:
    fail("Dashboard must not double-apply safe-area insets handled by the native root")

for required in (
    'android:name="rikka.shizuku.ShizukuProvider"',
    'android:name=".BatteryAlarmReceiver"',
    'android:name=".BootReceiver"',
    'android:name=".BatteryWidgetProvider"',
    'android.permission.RECEIVE_BOOT_COMPLETED',
):
    if required not in manifest_text:
        fail(f"Manifest feature integration is missing: {required}")
widget_info = ROOT / "res/xml/battery_widget_info.xml"
widget_layout = ROOT / "res/layout/battery_widget.xml"
if not widget_info.is_file() or not widget_layout.is_file():
    fail("Battery home-screen widget resources are incomplete")
if not (ROOT / "assets/licenses/SHIZUKU-API-MIT.txt").is_file():
    fail("Shizuku API MIT license notice must ship with the application assets")

build_script_for_shizuku = (ROOT / "build_local.sh").read_text(encoding="utf-8")
for required in ("SHIZUKU_VERSION=\"13.1.5\"", "provider", "aidl", "shared", "maven.google.com/androidx/annotation/annotation/1.3.0"):
    if required not in build_script_for_shizuku:
        fail(f"Gradle-less Shizuku dependency pipeline is incomplete: {required}")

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

android_ci = (ROOT / ".github/workflows/android-build.yml").read_text(encoding="utf-8")
if 'platforms;android-36' not in android_ci or 'build-tools;36.0.0' not in android_ci:
    fail("Android CI must install API 36 and Build Tools 36.0.0")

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

# Direct refresh-rate tiles must remain registered and backed by a controller.
for tile in ("Hz60", "Hz90", "Hz120", "DefaultHz"):
    if f'android:name=".RefreshRateTiles${tile}"' not in manifest_text:
        fail(f"Refresh rate tile missing from manifest: {tile}")
for source in ("RefreshRateTiles.java", "DisplayRefreshController.java"):
    if not (ROOT / "src/com/bh/monitor" / source).is_file():
        fail(f"Refresh rate tile source missing: {source}")

# Dashboard modules and their tests must be packaged with the application.
dashboard_assets = ROOT / "assets/www"
for asset in ("dashboard-metrics.js", "dashboard-insights.js", "dashboard-insights.css"):
    if not (dashboard_assets / asset).is_file() or asset not in dashboard:
        fail(f"Dashboard module is missing or not referenced: {asset}")
for source in ("BasicTelemetry.java", "CpuResidency.java"):
    if not (ROOT / "src/com/bh/monitor" / source).is_file():
        fail(f"Telemetry source is missing: {source}")

# Battery Lab is bundled locally and tested with the dashboard.
for asset in ("battery-lab.js", "battery-lab-metrics.js", "battery-lab.css"):
    if not (ROOT / "assets/www" / asset).is_file() or asset not in dashboard:
        fail(f"Battery Lab asset missing or unreferenced: {asset}")
if not (ROOT / "tests/battery-lab.test.js").is_file():
    fail("Battery Lab metrics tests are missing")

if not (ROOT / "src/com/bh/monitor/CpuTickDelta.java").is_file():
    fail("CPU tick delta helper is missing")

# Monitor catalog modules must be bundled and covered by tests.
for asset in ("catalog-engine.js", "catalog-definitions.js", "catalog-ui.js", "catalog.css"):
    if not (dashboard_assets / asset).is_file() or asset not in dashboard:
        fail(f"Monitor catalog asset missing or unreferenced: {asset}")
for relative in ("tests/catalog.test.js", "tests/catalog-ui.test.js", "docs/monitor-catalog.md"):
    if not (ROOT / relative).is_file():
        fail(f"Monitor catalog file missing: {relative}")

for asset in ("root-studio.js", "root-studio.css"):
    if not (dashboard_assets / asset).is_file() or asset not in dashboard:
        fail(f"Root Studio asset missing or unreferenced: {asset}")
for relative in ("src/com/bh/monitor/RootControlCenter.java", "tests/root-studio.test.js", "docs/root-studio.md"):
    if not (ROOT / relative).is_file():
        fail(f"Root Studio file missing: {relative}")

# Each refresh tile must have its own monochrome icon.
refresh_icons = set()
for hz in (60, 90, 120):
    name = f".RefreshRateTiles$Hz{hz}"
    service = next((s for s in manifest.findall("./application/service")
                    if s.get(ANDROID + "name") == name), None)
    expected = f"@drawable/ic_tile_hz{hz}"
    if service is None or service.get(ANDROID + "icon") != expected:
        fail(f"Refresh tile icon is missing or incorrect: {name}")
    icon_path = ROOT / f"res/drawable/ic_tile_hz{hz}.xml"
    try:
        icon = ET.parse(icon_path).getroot()
    except (OSError, ET.ParseError) as exc:
        fail(f"Cannot parse refresh tile icon {hz}: {exc}")
    if icon.tag != "vector":
        fail(f"Refresh tile icon must be a vector: {hz}")
    refresh_icons.add(ET.tostring(icon))
if len(refresh_icons) != 3:
    fail("Refresh tile icons must be distinct")

for relative in ("src/com/bh/monitor/PerformanceControls.java", "src/com/bh/monitor/PerformancePolicy.java", "tests/PerformancePolicyTest.java"):
    if not (ROOT / relative).is_file():
        fail(f"Performance control file missing: {relative}")

# The independent Pulse HUD must coexist with the original Scene HUD and tile.
for service_name in (".HudQuickSettingsTile", ".PulseHudTile", ".PulseHudService"):
    if not any(s.get(ANDROID + "name") == service_name for s in manifest.findall("./application/service")):
        fail(f"HUD service missing: {service_name}")
pulse_tile = next(s for s in manifest.findall("./application/service")
                  if s.get(ANDROID + "name") == ".PulseHudTile")
if pulse_tile.get(ANDROID + "icon") != "@drawable/ic_pulse_hud":
    fail("Pulse HUD tile icon missing")
for relative in (
    "res/drawable/ic_pulse_hud.xml",
    "src/com/bh/monitor/PulseHudService.java",
    "src/com/bh/monitor/PulseHudTile.java",
    "src/com/bh/monitor/PulseHudView.java",
    "src/com/bh/monitor/PulseHudMode.java",
    "tests/PulseHudModeTest.java",
    "src/com/bh/monitor/PulseHudPermissionActivity.java",
    "src/com/bh/monitor/PulseLaunchGate.java",
    "tests/PulseLaunchGateTest.java",
    "src/com/bh/monitor/PulseTelemetry.java",
    "src/com/bh/monitor/PulseMetrics.java",
    "tests/PulseMetricsTest.java",
    "docs/pulse-mini-hud.md",
):
    if not (ROOT / relative).is_file():
        fail(f"Pulse HUD file missing: {relative}")

# Pulse modes and the control inventory must be bundled.
for relative in (
    "src/com/bh/monitor/PulseHudOptions.java",
    "src/com/bh/monitor/ControlStudio.java",
    "src/com/bh/monitor/KernelControls.java",
    "src/com/bh/monitor/KernelValuePolicy.java",
    "tests/KernelValuePolicyTest.java",
    "assets/www/action-prefs.js",
    "assets/www/action-studio.js",
    "assets/www/action-studio.css",
    "tests/action-prefs.test.js",
    "docs/control-studio.md",
):
    if not (ROOT / relative).is_file():
        fail(f"Control Studio file missing: {relative}")

# Keep the published Control Studio inventory accurate.
def count_controls(relative, pattern):
    source = (ROOT / relative).read_text(encoding="utf-8")
    return len(re.findall(pattern, source, flags=re.MULTILINE))

root_controls = (
    count_controls("src/com/bh/monitor/RootControlCenter.java", r'\b(?:hw|choice|range)\("')
    + count_controls("src/com/bh/monitor/PerformanceControls.java", r'\b(?:vm|disk)\("')
    + count_controls("src/com/bh/monitor/KernelControls.java", r'\b(?:vm|queue|scheduler)\("')
)
basic_controls = (
    count_controls("src/com/bh/monitor/ControlStudio.java", r'\b(?:system|audio|hud)\("')
    + count_controls("assets/www/action-prefs.js", r'^    \["')
)
if root_controls != 50 or basic_controls != 50:
    fail(f"Control Studio inventory mismatch: root={root_controls}, non-root={basic_controls}")


# Preserve the legacy AOSP refresh path and keep vendor Secure writes out of normal selection.
refresh_controller = (source_dir / "DisplayRefreshController.java").read_text(encoding="utf-8")
for required in (
    'wanted[0] = hz + ".0";',
    'wanted[1] = hz + ".0";',
    'String cmd = command(0, wanted[0])',
    'command(1, wanted[1])',
    'restoreVendorSnapshot(p, shell)',
    '"vendor_votes_migrated"',
):
    if required not in refresh_controller:
        fail(f"Legacy refresh-rate path or migration is incomplete: {required}")
scene_service = (source_dir / "SceneOverlayService.java").read_text(encoding="utf-8")
if "requestPreferredRefreshRate(target);" not in scene_service:
    fail("Scene/Mini HUD must request the selected refresh rate through WindowManager")
