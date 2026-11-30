#!/usr/bin/env bash
# App JVM tests with the flags the Claude Code sandbox needs; prints a short summary, the full output goes to
# app/build/test-run.log. Works the same outside the sandbox.
#
#   scripts/test.sh                                   all JVM tests (:app:testDebugUnitTest)
#   scripts/test.sh BackendClientTest                 one class (Gradle --tests filter; '*' allowed)
#   scripts/test.sh '*ShareRouter*' -PupdateGolden    arguments starting with '-' go to Gradle as they are
set -uo pipefail
cd "$(dirname "$0")/.."

tmp="${TMPDIR:-/tmp}"
log="app/build/test-run.log"
reports="app/build/test-results/testDebugUnitTest"
mkdir -p app/build

args=(:app:testDebugUnitTest --console=plain -Pkotlin.compiler.execution.strategy=in-process
  "-Dorg.gradle.jvmargs=-Djava.io.tmpdir=$tmp" "-PtestTmpDir=$tmp")
filters=()
for a in "$@"; do
  if [[ "$a" == -* ]]; then
    args+=("$a")
  else
    filters+=("$a")
    args+=(--tests "$a")
  fi
done

echo "Running ./gradlew ${args[*]} (output in $log) ..."
./gradlew "${args[@]}" > "$log" 2>&1
status=$?
python3 scripts/test_summary.py "$reports" "$log" "$status"
if grep -q "No tests found for given includes" "$log"; then
  echo "WARNING: a filter matched no test (${filters[*]})"
fi
exit "$status"
