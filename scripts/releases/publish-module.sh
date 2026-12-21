#!/usr/bin/env bash
# Publishes one or more modules to Maven in one Gradle build.
#
# Usage:
#   publish-module.sh <modules> <mode> [snapshotModules]
#
#   modules         — comma-separated module names (e.g. "adjust" or "core,android")
#   mode            — "snapshot" or "release"
#   snapshotModules — comma-separated list of snapshot modules (snapshot mode only,
#                     e.g. "core,android,adjust")
#
# A release build opens one staging repository, so all modules of a release must share one group ID.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=./common.sh
source "${SCRIPT_DIR}/common.sh"

modules="${1:-}"
mode="${2:-}"
snapshot_modules="${3:-}"

if [[ -z "$modules" ]]; then
    echo "Error: module names are required as \$1" >&2
    exit 1
fi

if [[ -z "$mode" ]]; then
    echo "Error: mode is required as \$2 (\"snapshot\" or \"release\")" >&2
    exit 1
fi

if [[ "$mode" != "snapshot" && "$mode" != "release" ]]; then
    echo "Error: mode must be \"snapshot\" or \"release\", got \"${mode}\"" >&2
    exit 1
fi

publish_tasks=()
IFS=',' read -r -a module_list <<< "$modules"
for module in "${module_list[@]}"; do
    gradle_path="$(module_to_gradle_path "$module")"
    publish_tasks+=("${gradle_path}:publishToSonatype")
done

case "$mode" in
    snapshot)
        ./gradlew "${publish_tasks[@]}" -PsnapshotModules="${snapshot_modules}"
        ;;
    release)
        ./gradlew "${publish_tasks[@]}" -Prelease closeAndReleaseSonatypeStagingRepository
        ;;
    *)
        echo "Error: unexpected mode: ${mode}" >&2
        exit 1
        ;;
esac
