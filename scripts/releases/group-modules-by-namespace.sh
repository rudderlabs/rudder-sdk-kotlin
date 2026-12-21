#!/usr/bin/env bash
# Groups the affected modules by Maven group ID, because Maven Central accepts one namespace per deployment.
#
# Input: file path ($1) or stdin ("-") containing: module|bump|oldVersion|newVersion
# Output: JSON array, e.g. [{"namespace":"com.rudderstack.sdk.kotlin","modules":"core,android"}]

set -euo pipefail
set -f

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=./common.sh
source "${SCRIPT_DIR}/common.sh"

input="${1:--}"
if [[ "$input" == "-" ]]; then
    affected=$(cat)
else
    affected=$(cat "$input")
fi

chain=$(get_dependency_chain)

pairs=""
while IFS='|' read -r module _; do
    [[ -z "$module" ]] && continue
    validate_module_name "$module"
    group_id=$(echo "$chain" | awk -F'|' -v name="$module" '$1 == name { print $2 }')
    if [[ -z "$group_id" ]]; then
        echo "Error: no group ID for module: $module" >&2
        exit 1
    fi
    pairs+="${group_id}|${module}"$'\n'
done <<< "$affected"

printf '%s' "$pairs" | jq -R -s -c '
    [split("\n")[] | select(length > 0) | split("|")]
    | group_by(.[0])
    | map({namespace: .[0][0], modules: (map(.[1]) | join(","))})'
