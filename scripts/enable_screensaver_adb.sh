#!/usr/bin/env bash
# One-command ADB setup to register Watery Blue PhotoFrame as the default system standby screensaver
# on Hisense 32X8N-PRO (海信大白 X8 Pro) without root.
set -euo pipefail

TARGET="${1:-192.168.124.42:5555}"
TIMEOUT_MIN="${2:-3}"
TIMEOUT_MS=$((TIMEOUT_MIN * 60000))
PKG="com.guimi.photoframe"
DREAM="${PKG}/${PKG}.dream.PhotoFrameDreamService"

echo "Connecting to ${TARGET}..."
adb connect "${TARGET}" >/dev/null

echo "Granting standard settings permissions so timeout & screensaver can be adjusted from Web UI / screen..."
adb -s "${TARGET}" shell pm grant "${PKG}" android.permission.WRITE_SECURE_SETTINGS
adb -s "${TARGET}" shell appops set "${PKG}" WRITE_SETTINGS allow
adb -s "${TARGET}" shell pm grant "${PKG}" android.permission.POST_NOTIFICATIONS 2>/dev/null || true

echo "Adding ${PKG} to Doze battery whitelist..."
adb -s "${TARGET}" shell dumpsys deviceidle whitelist "+${PKG}" >/dev/null

echo "Enabling native Android DreamService screensaver (${TIMEOUT_MIN} min idle timeout)..."
adb -s "${TARGET}" shell settings put secure screensaver_components "${DREAM}"
adb -s "${TARGET}" shell settings put secure screensaver_activate_on_sleep 1
adb -s "${TARGET}" shell settings put secure screensaver_activate_on_dock 1
adb -s "${TARGET}" shell settings put secure screensaver_enabled 1
adb -s "${TARGET}" shell settings put system screen_off_timeout "${TIMEOUT_MS}"

echo "Done! Verifying configuration:"
adb -s "${TARGET}" shell '
  echo "screensaver_enabled=$(settings get secure screensaver_enabled)"
  echo "screensaver_components=$(settings get secure screensaver_components)"
  echo "screen_off_timeout=$(settings get system screen_off_timeout) ms"
'
