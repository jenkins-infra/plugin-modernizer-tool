#!/usr/bin/env bash
set -euo pipefail

script=$(cd "$(dirname "$0")/../scripts" && pwd)/plugin-stats-url.sh
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cd "$tmp"

properties=plugin-modernizer-core/src/main/resources/urls.properties
mkdir -p "$(dirname "$properties")"
echo 'plugin.stats.installations.plugin.url=https://stats.jenkins.io/jenkins-stats/svg/202602-plugins.csv' > "$properties"

# Serve local fixtures instead of contacting stats.jenkins.io.
cat > curl <<'STUB'
#!/usr/bin/env bash
case "${!#}" in
    */svg/) cat listing ;;
    */svg/202603-plugins.csv) cat stats ;;
    *) exit 1 ;;
esac
STUB

chmod +x curl
export PATH="$PWD:$PATH"

failures=0
check() {
    local name=$1 month=$2 csv=$3 expected=$4 actual status=0
    echo "$month-plugins.csv" > listing
    printf '%s\n' "$csv" > stats
    actual=$(bash "$script" 2>errors) || status=$?

    if [[ $expected == reject && $status == 1 && -z $actual ]] &&
        grep -q 'Failed to validate 202603-plugins.csv' errors; then
        return 0
    elif [[ $status == 0 && $actual == "$expected-plugins.csv" ]]; then
        return 0
    fi

    echo "FAIL: $name (expected $expected, got '$actual', exit $status)" >&2
    cat errors >&2
    failures=$((failures + 1))
}

check stale 202601 '' 202602
check unchanged 202602 '' 202602
check empty 202603 '' reject
check nonnumeric 202603 '"abc","n/a"' reject
check overflow 202603 '"abc","2147483648"' reject
check comma 202603 '"a,b","123"' reject
check maximum 202603 '"abc","2147483647"' 202603
check zero 202603 '"abc","0"' 202603
check mixed 202603 $'"abc","123"\n"def","2147483648"' reject

[[ $failures == 0 ]] || exit 1
echo "Plugin stats tests passed"
