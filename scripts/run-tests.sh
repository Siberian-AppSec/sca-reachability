#!/usr/bin/env bash
# Прогон правил по сниппетам каждого каталога.
#   scripts/run-tests.sh                     - все каталоги
#   scripts/run-tests.sh cve-2021-42392 [...] - выборочно
#
# Сниппеты каталога: test/<каталог>.java (канонический), <каталог>/<каталог>.java
# и <каталог>.test.yaml. Для каждого сниппета semgrep --test выполняется один раз,
# вывод не фильтруется, код возврата фиксируется. Статистика TP/TN/FP/UNEXPECTED -
# python3 scripts/report.py, известные отклонения - docs/known-failures.json.
set -uo pipefail

cd "$(dirname "$0")/.."

targets=("$@")
if [ ${#targets[@]} -eq 0 ]; then
    mapfile -t targets < <(ls -d cve-*/ | tr -d /)
fi

failed=()
missing=()

for dir in "${targets[@]}"; do
    rules="$dir/$dir.yaml"

    echo "== $dir"

    if [ ! -f "$rules" ]; then
        echo "   нет конфига $rules"
        failed+=("$dir")
        continue
    fi

    if ! semgrep --validate --config "$rules" --metrics=off >/dev/null 2>&1; then
        echo "   конфиг невалиден:"
        semgrep --validate --config "$rules" --metrics=off 2>&1 | grep '\[ERROR\]' || true
        failed+=("$dir")
        continue
    fi

    snippets=()
    for candidate in "$dir/test/$dir.java" "$dir/$dir.java" "$dir/$dir.test.yaml"; do
        [ -f "$candidate" ] && snippets+=("$candidate")
    done

    if [ ${#snippets[@]} -eq 0 ]; then
        echo "   конфиг валиден, сниппетов нет (missing test)"
        missing+=("$dir")
        continue
    fi

    for snippet in "${snippets[@]}"; do
        semgrep --test --config "$rules" "$snippet" --metrics=off
        rc=$?
        if [ "$rc" -ne 0 ]; then
            echo "   $snippet: semgrep --test завершился с кодом $rc"
            failed+=("$dir")
        fi
    done
done

echo
if [ ${#missing[@]} -gt 0 ]; then
    echo "без сниппета (missing test): ${missing[*]}"
fi
if [ ${#failed[@]} -eq 0 ]; then
    echo "все каталоги прошли"
else
    echo "не прошли: $(printf '%s\n' "${failed[@]}" | sort -u | tr '\n' ' ')"
    exit 1
fi
