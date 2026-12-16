#!/usr/bin/env bash
# Build the signed release APK, install it over adb, and pre-grant the special permissions.
# Usage: scripts/install.sh [--debug] [--play]
#   (none)          GitHub release build (the owner's real app: don't use for tests)
#   --debug         GitHub debug build  (…bedtimemode.debug, "Bedtime RW+ Debug")
#   --debug --play  Google Play debug build (io.github.shakmax26.bedtimemode.play.debug)
# Bedtime RW+ has its own app IDs, so it installs next to the original Bedtime Mode Reworked.
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-$HOME/.local/share/devtools/jdk}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
SVC=app.bedtimemode.BedtimeListenerService
STORE=github; TYPE=release
for a in "$@"; do case "$a" in --debug) TYPE=debug ;; --play) STORE=play ;; esac; done
if [ $STORE = play ]; then PKG=io.github.shakmax26.bedtimemode.play; else PKG=io.github.shakmax26.bedtimemode; fi
[ $TYPE = debug ] && PKG="$PKG.debug"
VARIANT="${STORE^}${TYPE^}"
./gradlew "assemble$VARIANT" --console=plain -q; APK=app/build/outputs/apk/$STORE/$TYPE/app-$STORE-$TYPE.apk
# ColorOS blocks `adb install` on a "Continue installation" prompt: watch the screen and tap it
# (then "Close") ourselves, so the install never sits waiting on the phone.
tap_text() {
  local b
  b=$(adb shell "uiautomator dump /sdcard/u.xml >/dev/null 2>&1 && cat /sdcard/u.xml" 2>/dev/null |
    grep -o "text=\"$1\"[^>]*bounds=\"\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]\"" | grep -o '[0-9]\+' | tail -4 | tr '\n' ' ')
  [ -n "$b" ] || return 1
  set -- $b
  adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
}
adb install -r "$APK" &
INSTALL=$!
for _ in $(seq 1 60); do
  kill -0 $INSTALL 2>/dev/null || break
  tap_text "Continue installation" && echo "Tapped \"Continue installation\" on the phone"
  sleep 1
done
wait $INSTALL
sleep 1
tap_text "Close" && echo "Tapped \"Close\" on the phone" || true

adb shell cmd notification allow_listener "$PKG/$SVC" || true
adb shell cmd notification allow_dnd "$PKG" || true
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
adb shell cmd deviceidle whitelist "+$PKG" || true
adb shell cmd appops set "$PKG" RUN_ANY_IN_BACKGROUND allow || true
echo "Installed $APK. Logs: adb logcat -s BedtimeMode"
