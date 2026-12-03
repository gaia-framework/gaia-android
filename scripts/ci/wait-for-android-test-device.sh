#!/usr/bin/env bash

set -euo pipefail

readonly timeout_seconds="${1:-180}"
readonly required_stable_checks="${ANDROID_TEST_DEVICE_STABLE_CHECKS:-10}"
readonly deadline=$((SECONDS + timeout_seconds))

stable_checks=0

while ((SECONDS < deadline)); do
  timeout 5 adb wait-for-device >/dev/null 2>&1 || true
  adb shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
  adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
  adb shell input swipe 500 1600 500 300 250 >/dev/null 2>&1 || true
  adb shell svc power stayon true >/dev/null 2>&1 || true

  boot_completed="$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
  user_state="$(adb shell dumpsys user 2>/dev/null | tr -d '\r' || true)"
  package_service="$(adb shell service check package 2>/dev/null | tr -d '\r' || true)"

  if [[ "$boot_completed" == "1" && "$user_state" == *"RUNNING_UNLOCKED"* && "$package_service" == *"found"* ]]; then
    stable_checks=$((stable_checks + 1))
    if ((stable_checks >= required_stable_checks)); then
      echo "Android test device is booted, unlocked, and package-service ready."
      exit 0
    fi
  else
    stable_checks=0
  fi

  sleep 2
done

echo "Android test device did not become stably ready within ${timeout_seconds} seconds." >&2
adb devices -l >&2 || true
adb shell getprop sys.boot_completed >&2 || true
adb shell dumpsys user >&2 || true
adb shell service check package >&2 || true
exit 1
