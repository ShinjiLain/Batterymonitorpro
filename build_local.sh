#!/usr/bin/env bash
set -euo pipefail

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
if [ ! -d "$SDK" ]; then
  echo "[ERROR] Android SDK tidak ditemukan di: $SDK"
  echo "Set ANDROID_HOME ke lokasi Android SDK."
  exit 1
fi

BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -n 1 || true)"
PLAT="$(ls -d "$SDK"/platforms/android-* 2>/dev/null | sort -V | tail -n 1 || true)"

if [ -z "$BT" ] || [ ! -x "$BT/aapt2" ] || [ ! -x "$BT/d8" ] || [ ! -x "$BT/zipalign" ] || [ ! -x "$BT/apksigner" ]; then
  echo "[ERROR] build-tools lengkap (aapt2/d8/zipalign/apksigner) tidak ditemukan di $SDK/build-tools"
  exit 1
fi
if [ -z "$PLAT" ] || [ ! -f "$PLAT/android.jar" ]; then
  echo "[ERROR] android.jar tidak ditemukan di $SDK/platforms"
  exit 1
fi

echo "SDK  : $SDK"
echo "BT   : $BT"
echo "PLAT : $PLAT"

rm -rf build
mkdir -p build/gen build/classes build/dex

echo "[1/6] Compile resources (aapt2)..."
"$BT/aapt2" compile --dir res -o build/res.zip

echo "[2/6] Link resources & assets (aapt2)..."
"$BT/aapt2" link   -o build/unsigned.apk   -I "$PLAT/android.jar"   --manifest AndroidManifest.xml   --java build/gen   -A assets   build/res.zip

echo "[3/6] Compile Java sources (javac)..."
find build/gen src -name "*.java" ! -name "HudService.java" ! -name "SceneRealtimeMonitor.java" ! -name "MainActivitySceneHook.java" > build/sources.txt
javac -encoding UTF-8 -source 1.8 -target 1.8   -bootclasspath "$PLAT/android.jar"   -d build/classes   @build/sources.txt

echo "[4/6] Convert bytecode to DEX (d8)..."
mapfile -t CLASS_FILES < <(find build/classes -name "*.class" | sort)
"$BT/d8" --min-api 26 --lib "$PLAT/android.jar" --output build/dex "${CLASS_FILES[@]}"
(cd build/dex && zip -q -u ../unsigned.apk classes*.dex)

echo "[5/6] Align APK (zipalign)..."
"$BT/zipalign" -p -f 4 build/unsigned.apk build/aligned.apk

echo "[6/6] Sign & verify APK (apksigner)..."
# A persistent keystore can be supplied through environment variables.
# Without it, a local debug keystore is generated (not suitable for stable CI updates).
if [ -n "${BMP_KEYSTORE_PATH:-}" ]; then
  KS="$BMP_KEYSTORE_PATH"
  : "${BMP_KEYSTORE_PASSWORD:?BMP_KEYSTORE_PASSWORD wajib diisi untuk keystore kustom}"
  : "${BMP_KEY_ALIAS:?BMP_KEY_ALIAS wajib diisi untuk keystore kustom}"
  : "${BMP_KEY_PASSWORD:?BMP_KEY_PASSWORD wajib diisi untuk keystore kustom}"
  STORE_PASS="$BMP_KEYSTORE_PASSWORD"
  KEY_ALIAS="$BMP_KEY_ALIAS"
  KEY_PASS="$BMP_KEY_PASSWORD"
  if [ ! -f "$KS" ]; then
    echo "[ERROR] Keystore kustom tidak ditemukan: $KS"
    exit 1
  fi
else
  KS="bh_debug.jks"
  STORE_PASS="bhmonitor123"
  KEY_ALIAS="bhkey"
  KEY_PASS="$STORE_PASS"
  if [ ! -f "$KS" ]; then
    keytool -genkeypair -keystore "$KS" \
      -keyalg RSA -keysize 2048 -validity 10000 \
      -alias "$KEY_ALIAS" -storepass "$STORE_PASS" -keypass "$KEY_PASS" \
      -dname "CN=BatteryMonitorPro, OU=Personal, O=BH, L=Bandung, ST=JawaBarat, C=ID" >/dev/null 2>&1
  fi
fi

"$BT/apksigner" sign \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --ks "$KS" \
  --ks-key-alias "$KEY_ALIAS" \
  --ks-pass "pass:$STORE_PASS" \
  --key-pass "pass:$KEY_PASS" \
  --out build/BatteryMonitorPro.apk \
  build/aligned.apk

"$BT/apksigner" verify --verbose build/BatteryMonitorPro.apk | head -n 10
ls -lh build/BatteryMonitorPro.apk
echo "SUKSES: build/BatteryMonitorPro.apk siap di-install!"
