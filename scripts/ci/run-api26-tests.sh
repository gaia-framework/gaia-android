#!/usr/bin/env bash
set -euo pipefail

diagnostics_dir="app/build/outputs/ci-diagnostics/api26"
mkdir -p "$diagnostics_dir"

capture_host_state() {
  free -m
  df -h /
  ps -eo pid,comm,rss,%cpu --sort=-rss | head -n 25

  for resource in cpu memory io; do
    if [[ -r "/proc/pressure/$resource" ]]; then
      printf '\n%s pressure\n' "$resource"
      cat "/proc/pressure/$resource"
    fi
  done
}

capture_exit_state() {
  local result=$?
  trap - EXIT

  # Diagnostics must neither mask the test result nor block on a hung emulator.
  capture_host_state > "$diagnostics_dir/host-after.txt" 2>&1 || true
  printf '%s\n' "$result" > "$diagnostics_dir/exit-code.txt"
  if [[ "$result" -ne 0 ]]; then
    timeout 10s adb logcat -d -b crash -t 200 > "$diagnostics_dir/crash-logcat.txt" 2>&1 || true
  fi

  exit "$result"
}

trap capture_exit_state EXIT
capture_host_state > "$diagnostics_dir/host-before.txt" 2>&1 || true

# APKs are prebuilt by CI. Reserve resources for QEMU while Gradle installs and tests.
# A stuck guest gets a bounded failure, not an automatic retry or a passing result.
timeout --signal=TERM --kill-after=30s 20m \
  ./gradlew --no-daemon --stacktrace --no-parallel --max-workers=2 \
  '-Dorg.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8' \
  connectedDevelopmentDebugAndroidTest :core:ui:connectedDebugAndroidTest \
  :feature:integrations:connectedDebugAndroidTest

# App instrumentation does not discover the chat library's separate native test package.
chat_tests=(
  com.gaiaframework.gaia.feature.chats.AgentTeamAcceptanceTest
  com.gaiaframework.gaia.feature.chats.TeamCoordinationAcceptanceTest
  com.gaiaframework.gaia.feature.chats.SubagentsDialogAcceptanceTest
  com.gaiaframework.gaia.feature.chats.ParentProgressPresentationTest
  com.gaiaframework.gaia.feature.chats.ConversationPanesTest
  com.gaiaframework.gaia.feature.chats.ChatAudioOptionsTest
  com.gaiaframework.gaia.feature.chats.ChatVideoOptionsTest
)
chat_classes=$(IFS=,; echo "${chat_tests[*]}")
timeout --signal=TERM --kill-after=30s 5m \
  ./gradlew --no-daemon --stacktrace --no-parallel --max-workers=2 \
  '-Dorg.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8' \
  "-Pandroid.testInstrumentationRunnerArguments.class=$chat_classes" \
  :feature:chats:connectedDebugAndroidTest
