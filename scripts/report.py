#!/usr/bin/env python3
"""Сводка по правилам репозитория: валидность конфигов и расхождения с аннотациями сниппетов.

Запуск:
    python3 scripts/report.py            # таблица + детали расхождений
    python3 scripts/report.py --markdown # только markdown-таблица
    python3 scripts/report.py --strict   # ненулевой код возврата, если есть невалидный конфиг
"""

import collections
import glob
import json
import os
import re
import subprocess
import sys

ANNOTATION = re.compile(r"//\s*(ruleid|ok|todoruleid|todook):\s*(.+)$")
LEVEL_IN_MESSAGE = re.compile(r"\[L(\d)\]")


def semgrep(args):
    return subprocess.run(
        ["semgrep", *args, "--metrics=off", "--no-git-ignore"],
        capture_output=True,
        text=True,
    )


def validate(rule_file):
    out = semgrep(["--validate", "--config", rule_file])
    text = out.stdout + out.stderr
    match = re.search(r"found (\d+) configuration error", text)
    errors = int(match.group(1)) if match else None
    if errors is None:
        return False, 0, [line.strip() for line in text.splitlines() if "[ERROR]" in line]
    return errors == 0, errors, [line.strip() for line in text.splitlines() if "[ERROR]" in line]


def rule_levels(rule_file):
    """Уровни правил по metadata.reachability_level, с откатом на префикс [Ln] в message."""
    levels = collections.Counter()
    ids = []
    current = None
    meta_level = None
    message = ""
    text = open(rule_file, encoding="utf-8-sig").read()
    for block in re.split(r"\n(?=\s*- id:)", text):
        match = re.search(r"- id:\s*(\S+)", block)
        if not match:
            continue
        current = match.group(1)
        ids.append(current)
        meta_level = re.search(r"reachability_level:\s*(L\d)", block)
        message = re.search(r"\[L(\d)\]", block)
        if meta_level:
            levels[meta_level.group(1)] += 1
        elif message:
            levels["L" + message.group(1)] += 1
        else:
            levels["?"] += 1
    return ids, levels


def annotations(snippet):
    """Ожидаемые строки по аннотациям: цель - первая строка после блока комментариев."""
    lines = open(snippet, encoding="utf-8-sig").read().split("\n")
    expected = collections.defaultdict(set)
    tolerated = collections.defaultdict(set)
    for number, line in enumerate(lines, 1):
        match = ANNOTATION.search(line)
        if not match:
            continue
        kind, raw = match.group(1), match.group(2)
        target = number + 1
        while target <= len(lines) and ANNOTATION.search(lines[target - 1]):
            target += 1
        bucket = expected if kind == "ruleid" else tolerated
        for rule_id in (part.strip() for part in raw.split(",")):
            if rule_id:
                bucket[rule_id].add(target)
    return lines, expected, tolerated


def findings(rule_file, target):
    out = semgrep(["scan", "--config", rule_file, target, "--json"])
    try:
        results = json.loads(out.stdout)["results"]
    except (ValueError, KeyError):
        return None
    reported = collections.defaultdict(set)
    for item in results:
        reported[item["check_id"].split(".")[-1]].add(item["start"]["line"])
    return reported


def unknown_ids_in_extra_files(directory, ids):
    """Аннотации в остальных сниппетах каталога, ссылающиеся на несуществующие правила."""
    snippet = os.path.join(directory, "test", directory + ".java")
    found = []
    for path in glob.glob(os.path.join(directory, "**", "*"), recursive=True):
        if not os.path.isfile(path) or os.path.abspath(path) == os.path.abspath(snippet):
            continue
        if not path.endswith((".java", ".properties", ".xml", ".yml", ".yaml", ".gradle")):
            continue
        try:
            text = open(path, encoding="utf-8-sig", errors="ignore").read()
        except OSError:
            continue
        for raw in re.findall(r"(?:ruleid|ok|todoruleid|todook):\s*([^\n\r]+)", text):
            raw = re.sub(r"(-->|\*/|\?>)\s*$", "", raw)
            for rule_id in (part.strip() for part in raw.split(",")):
                if rule_id and rule_id not in ids:
                    found.append((rule_id, path))
    return sorted(set(found))


def compare(directory):
    rule_file = os.path.join(directory, directory + ".yaml")
    snippet = os.path.join(directory, "test", directory + ".java")
    ids, levels = rule_levels(rule_file)
    row = {
        "dir": directory,
        "rules": len(ids),
        "levels": levels,
        "valid": None,
        "config_errors": [],
        "snippet": os.path.exists(snippet),
        "stale": [],
        "stale_extra": [],
        "unannotated": [],
        "fn": [],
        "fp": [],
    }
    ok, _, errors = validate(rule_file)
    row["valid"] = ok
    row["config_errors"] = errors
    if not ok:
        return row
    row["stale_extra"] = unknown_ids_in_extra_files(directory, ids)
    if not row["snippet"]:
        return row

    lines, expected, tolerated = annotations(snippet)
    reported = findings(rule_file, snippet)
    if reported is None:
        row["valid"] = False
        row["config_errors"] = ["scan failed"]
        return row

    annotated = set(expected) | set(tolerated)
    row["stale"] = sorted(annotated - set(ids))
    row["unannotated"] = sorted(set(reported) - annotated)
    for rule_id in sorted(set(expected) | set(reported)):
        for line in sorted(expected[rule_id] - reported[rule_id]):
            row["fn"].append((rule_id, line, lines[line - 1].strip()))
        for line in sorted(reported[rule_id] - expected[rule_id]):
            row["fp"].append((rule_id, line, lines[line - 1].strip()))
    return row


def status(row):
    if not row["valid"]:
        return "config invalid"
    if not row["snippet"]:
        return "нет сниппета"
    if row["stale"] or row["stale_extra"]:
        return "битые id"
    if row["unannotated"]:
        return "неаннотированные правила"
    if row["fn"] or row["fp"]:
        return "расхождение строк"
    return "ok"


def markdown(rows):
    print("| Каталог | Правил | L1 | L2 | L3 | Конфиг | Аннотации |")
    print("|---|---|---|---|---|---|---|")
    for row in rows:
        levels = row["levels"]
        print(
            "| `{dir}` | {rules} | {l1} | {l2} | {l3} | {valid} | {status} |".format(
                dir=row["dir"],
                rules=row["rules"],
                l1=levels.get("L1", 0),
                l2=levels.get("L2", 0),
                l3=levels.get("L3", 0),
                valid="ok" if row["valid"] else "невалиден",
                status=status(row),
            )
        )


def details(rows):
    for row in rows:
        problems = (
            row["config_errors"]
            or row["stale"]
            or row["stale_extra"]
            or row["unannotated"]
            or row["fn"]
            or row["fp"]
        )
        if not problems:
            continue
        print()
        print(row["dir"])
        for line in row["config_errors"]:
            print("  ошибка конфига:", line)
        for rule_id in row["stale"]:
            print("  аннотация без правила:", rule_id)
        for rule_id, path in row["stale_extra"]:
            print(f"  аннотация без правила: {rule_id} ({path})")
        for rule_id in row["unannotated"]:
            print("  правило срабатывает, но не аннотировано:", rule_id)
        for rule_id, line, code in row["fn"]:
            print(f"  FN {rule_id} @{line}: {code[:100]}")
        for rule_id, line, code in row["fp"]:
            print(f"  FP {rule_id} @{line}: {code[:100]}")


def main():
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    os.chdir(root)
    directories = sorted(
        os.path.dirname(path) for path in glob.glob("cve-*/cve-*.yaml")
    )
    rows = [compare(directory) for directory in directories]

    markdown(rows)
    if "--markdown" not in sys.argv:
        details(rows)
        print()
        print(
            "итого: {total} каталогов, {clean} без расхождений, {invalid} с невалидным конфигом".format(
                total=len(rows),
                clean=sum(1 for row in rows if status(row) == "ok"),
                invalid=sum(1 for row in rows if not row["valid"]),
            )
        )

    if "--strict" in sys.argv and any(not row["valid"] for row in rows):
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
