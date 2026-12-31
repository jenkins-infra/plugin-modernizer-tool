#!/usr/bin/env bash
set -euo pipefail

base=https://stats.jenkins.io/jenkins-stats/svg
properties=plugin-modernizer-core/src/main/resources/urls.properties

fetch() {
    curl -fsSL --retry 2 --max-time 30 "$1"
}

latest=$(fetch "$base/" |
    grep -oP '(?<![\w.-])[0-9]{4}(?:0[1-9]|1[0-2])-plugins\.csv(?![\w.-])' |
    LC_ALL=C sort -u | tail -n 1) || {
    echo "No monthly plugin CSV found" >&2
    exit 1
}

# Avoid downgrading if the directory listing is stale.
current=$(sed -n 's/^plugin[.]stats[.]installations[.]plugin[.]url=//p' "$properties" | tr -d '\r')
pinned=${current##*/}
[[ "$current" == "$base/$pinned" && "$pinned" =~ ^[0-9]{6}-plugins[.]csv$ ]] || exit 1

if [[ "$latest" < "$pinned" || "$latest" == "$pinned" ]]; then
    echo "$pinned"
    exit 0
fi

# CSVUtils.parseStats splits on commas and parses counts as Java integers.
if ! fetch "$base/$latest" | tr -d '\r' | awk -F '"' '
    /^"[^",]+","[0-9]+"$/ && $4 + 0 <= 2147483647 { rows++; next }
    NF { bad = 1 }
    END { exit (bad || !rows) }'; then
    echo "Failed to validate $latest" >&2
    exit 1
fi

echo "$latest"
