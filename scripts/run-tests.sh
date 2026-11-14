#!/usr/bin/env bash
# Прогон правил по сниппетам каждого каталога.
#   scripts/run-tests.sh              - все каталоги
#   scripts/run-tests.sh cve-2021-42392 [...] - выборочно
set -uo pipefail

cd "$(dirname "$0")/.."

targets=("$@")
if [ ${#targets[@]} -eq 0 ]; then
    mapfile -t targets < <(ls -d cve-*/ | tr -d /)
fi

failed=()

for dir in "${targets[@]}"; do
    rules="$dir/$dir.yaml"
    snippet="$dir/test/$dir.java"

    if [ ! -f "$rules" ]; then
        echo "$dir: нет $rules"
        failed+=("$dir")
        continue
    fi

    echo "== $dir"

    if ! semgrep --validate --config "$rules" --metrics=off >/dev/null 2>&1; then
        echo "   конфиг невалиден"
        semgrep --validate --config "$rules" --metrics=off 2>&1 | grep '\[ERROR\]'
        failed+=("$dir")
        continue
    fi

    if [ ! -f "$snippet" ]; then
        echo "   конфиг валиден, сниппета $snippet нет"
        continue
    fi

    if semgrep --test --config "$rules" "$snippet" --metrics=off 2>&1 |
        grep -E '✖|did not pass|mismatch|missed lines|incorrect lines|All tests passed'; then
        :
    fi

    if ! semgrep --test --config "$rules" "$snippet" --metrics=off >/dev/null 2>&1; then
        failed+=("$dir")
    fi
done

echo
if [ ${#failed[@]} -eq 0 ]; then
    echo "все каталоги прошли"
else
    echo "не прошли: ${failed[*]}"
fi
