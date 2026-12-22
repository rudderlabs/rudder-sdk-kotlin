#!/usr/bin/env bash
# Verifies that a release publishes each namespace in one Gradle build, and skips a namespace with no affected module.
#
# Runs fully offline: stub gradlew that records its arguments.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RELEASES_DIR="${SCRIPT_DIR}/.."

workdir=$(mktemp -d)
trap 'rm -rf "$workdir"' EXIT
cd "$workdir"

cat > gradlew <<'EOF'
#!/usr/bin/env bash
if [[ "$1" == "-q" && "$2" == "printDependencyChain" ]]; then
    echo "name|groupId|artifactId|version|packaging|deps"
    echo "android|com.test.sdk|android|2.0.0|aar|core:api"
    echo "core|com.test.sdk|core|1.0.0|jar|"
    echo "adjust|com.test.integration|adjust|1.0.0|aar|android:implementation"
    echo "braze|com.test.integration|braze|1.0.0|aar|android:implementation"
    exit 0
fi
echo "$*" >> gradle-calls.txt
EOF
chmod +x gradlew

fail() {
    echo "FAIL: $1"
    echo "--- expected ---"; echo "$2"
    echo "--- actual ---";   echo "$3"
    exit 1
}

all_affected="core|bumped|0.9.0|1.0.0
android|bumped|1.9.0|2.0.0
adjust|bumped|0.9.0|1.0.0
braze|new||1.0.0"

actual=$(echo "$all_affected" | bash "${RELEASES_DIR}/group-modules-by-namespace.sh" -)
expected='[{"namespace":"com.test.integration","modules":"adjust,braze"},{"namespace":"com.test.sdk","modules":"core,android"}]'
[[ "$actual" == "$expected" ]] || fail "all modules are not grouped into one entry per namespace" "$expected" "$actual"

actual=$(echo "braze|bumped|0.9.0|1.0.0" | bash "${RELEASES_DIR}/group-modules-by-namespace.sh" -)
expected='[{"namespace":"com.test.integration","modules":"braze"}]'
[[ "$actual" == "$expected" ]] || fail "a namespace with no affected module is not skipped" "$expected" "$actual"

if echo "unknown|bumped|0.9.0|1.0.0" | bash "${RELEASES_DIR}/group-modules-by-namespace.sh" - 2>/dev/null; then
    echo "FAIL: a module without a group ID does not stop the script"
    exit 1
fi

bash "${RELEASES_DIR}/publish-module.sh" "core,android" release
bash "${RELEASES_DIR}/publish-module.sh" "adjust,braze" release
actual=$(cat gradle-calls.txt)
expected=":core:publishToSonatype :android:publishToSonatype -Prelease closeAndReleaseSonatypeStagingRepository
:integrations:adjust:publishToSonatype :integrations:braze:publishToSonatype -Prelease closeAndReleaseSonatypeStagingRepository"
[[ "$actual" == "$expected" ]] || fail "a namespace is not published in one Gradle build" "$expected" "$actual"

echo "PASS: each namespace is published in one Gradle build"
