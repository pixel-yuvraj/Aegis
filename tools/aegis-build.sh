#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# Gradle wrapper that keeps build output OUT of the model context.
# THIS FILE IS THE SOURCE OF TRUTH for the shorthands. CLAUDE.md points here.
#
#   full output -> build/last-build.log   (gitignored + .claudeignored)
#   stdout      -> error lines only, in build order, capped at 40
#
# Why: the whole conversation is re-sent to the model every turn, so one
# unfiltered Gradle failure gets billed dozens of times over.
#
# Read the log with Bash `grep`, NOT the Grep tool — build/ is .claudeignored,
# so the file-based tools cannot see it. Never `cat` it.
#
# Usage:
#   tools/aegis-build.sh host      :shared:testAndroidHostTest   (fast JVM suite)
#   tools/aegis-build.sh wire      :wire:jvmTest
#   tools/aegis-build.sh meta      :shared:compileCommonMainKotlinMetadata
#   tools/aegis-build.sh ios       iOS klib compile only, no test linking
#   tools/aegis-build.sh apk       :androidApp:assembleDebug
#   tools/aegis-build.sh devcomp   :shared:compileAndroidDeviceTest (compile only)
#   tools/aegis-build.sh device    connectedAndroidDeviceTest — needs AEGIS_DEVICE=1
#   tools/aegis-build.sh <raw gradle task...>
# ---------------------------------------------------------------------------

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LOG="$ROOT/build/last-build.log"
mkdir -p "$(dirname "$LOG")"

case "${1:-}" in
  host)    TASKS=(":shared:testAndroidHostTest") ;;
  wire)    TASKS=(":wire:jvmTest") ;;
  meta)    TASKS=(":shared:compileCommonMainKotlinMetadata") ;;
  ios)     TASKS=(":shared:compileKotlinIosSimulatorArm64" ":shared:compileKotlinIosArm64") ;;
  apk)     TASKS=(":androidApp:assembleDebug") ;;
  devcomp) TASKS=(":shared:compileAndroidDeviceTest") ;;
  device)
    # NOTE: this task name is inferred from the verified AGP-KMP naming family
    # (testAndroidHostTest, compileAndroidDeviceTest) and has never been run —
    # no device has been attached. Treat a "task not found" here as a naming
    # problem, not a code problem.
    if [[ "${AEGIS_DEVICE:-}" != "1" ]]; then
      echo "REFUSED: 'device' runs connectedAndroidDeviceTest, which needs a physical" >&2
      echo "phone the developer attaches on request. Ask first, then:" >&2
      echo "  AEGIS_DEVICE=1 tools/aegis-build.sh device" >&2
      exit 2
    fi
    TASKS=(":shared:connectedAndroidDeviceTest") ;;
  "")      sed -n '18,26p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2; exit 2 ;;
  *)       TASKS=("$@") ;;
esac

# Guard: refuse tasks that link iOS *test* binaries. That needs macOS, so on this
# Windows host they are a long build to a guaranteed failure. `build`/`check` only
# reach it *through* these, so the leaf tasks are named explicitly too.
FORBIDDEN='^(.*:)?(build|check|allTests|iosArm64Test|iosSimulatorArm64Test|link(Debug|Release)TestIos(Arm64|SimulatorArm64))$'
skip=0
for t in "${TASKS[@]}"; do
  # Don't inspect the operand of -x / --exclude-task: `-x check` EXCLUDES check.
  if [[ $skip -eq 1 ]]; then skip=0; continue; fi
  case "$t" in -x|--exclude-task) skip=1; continue ;; -*) continue ;; esac
  shopt -s nocasematch
  if [[ "$t" =~ $FORBIDDEN ]]; then
    shopt -u nocasematch
    echo "REFUSED: '$t' links iOS test binaries, which needs a macOS host." >&2
    echo "Use host / wire / meta / ios / apk, or an explicit compile task." >&2
    exit 2
  fi
  shopt -u nocasematch
done

# --console=plain strips ANSI and progress spam. Daemon left ON deliberately:
# iterative compiles are far faster with it.
"$ROOT/gradlew" --console=plain "${TASKS[@]}" > "$LOG" 2>&1
STATUS=$?

# Shorten absolute paths but KEEP the module segment — module attribution is the
# most useful token in an error line.
shorten() { sed -E 's|file:///.*/(shared\|wire\|androidApp)/src/|\1/src/|g'; }
# Dedupe while preserving build order (sort -u would destroy "fix the first error").
dedupe() { awk '{k=$0; sub(/^[0-9]+:/,"",k); if(!seen[k]++) print}'; }

# Test counts come from the JUnit XML, not the console — Gradle prints no summary
# on success. May be stale if the last run wasn't a test task.
test_counts() {
  local d n_t n_f n_e
  for d in "$ROOT"/*/build/test-results/*/; do
    [[ -d "$d" ]] || continue
    n_t=$(grep -ho 'tests="[0-9]*"'    "$d"TEST-*.xml 2>/dev/null | tr -dc '0-9\n' | awk '{s+=$1} END{print s+0}')
    n_f=$(grep -ho 'failures="[0-9]*"' "$d"TEST-*.xml 2>/dev/null | tr -dc '0-9\n' | awk '{s+=$1} END{print s+0}')
    n_e=$(grep -ho 'errors="[0-9]*"'   "$d"TEST-*.xml 2>/dev/null | tr -dc '0-9\n' | awk '{s+=$1} END{print s+0}')
    [[ "${n_t:-0}" -gt 0 ]] && echo "  $(basename "$d"): $n_t tests, $n_f failures, $n_e errors"
  done
}

if [[ $STATUS -eq 0 ]]; then
  echo "BUILD OK  (${TASKS[*]})"
  test_counts
  # Compatibility warnings only — this is a bleeding-edge AGP 9 / Kotlin 2.4 stack.
  grep -hE "^w: |Deprecated Gradle features|incompatible|will be removed" "$LOG" \
    | shorten | awk '!seen[$0]++' | head -12
  exit 0
fi

echo "BUILD FAILED (exit $STATUS) — full log: build/last-build.log"
test_counts
echo "--- error lines (build order) ---"
grep -nE "^e: |^FAILURE|^\* What went wrong|^Caused by:|error:|Error:|Unresolved reference|Could not (find|resolve|determine)|requires Gradle|Plugin \[id|Unsupported class file|No matching variant|has no corresponding expected declaration|has no .*actual declaration|FAILED$|tests? completed|There were failing tests|AssertionError|expected:.*but was:" "$LOG" \
  | grep -vE "^[0-9]+:[[:space:]]+at " \
  | shorten | dedupe | head -40
echo "--- end. Read more with: grep -n 'pattern' build/last-build.log ---"
echo "--- (Bash grep, not the Grep tool — build/ is .claudeignored. Never cat it.) ---"
exit $STATUS
