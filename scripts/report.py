#!/usr/bin/env python3
"""Сводка по правилам репозитория: валидность конфигов, тесты сниппетов
и достижимость на экспериментальном Document Service.

Запуск:
    python3 scripts/report.py                # таблицы + детали расхождений
    python3 scripts/report.py --markdown     # только markdown-таблицы
    python3 scripts/report.py --experiment   # + скан experiment/ (14 CVE)
    python3 scripts/report.py --strict       # ненулевой код возврата при невалидном конфиге
    python3 scripts/report.py --ci --build-outcome ok|fail|skipped
                                            # полный CI-прогон: отчёты в reports/,
                                            # сравнение с docs/known-failures.json

Статистика по правилам (из фактических находок semgrep scan --json, не из логов):
    TP  - строка с ruleid, на которой правило сработало;
    TN  - строка с ok, на которой правило не сработало;
    FN  - строка с ruleid без срабатывания;
    FP  - срабатывание на строке с ok (подтверждённый FP);
    UNEXPECTED - срабатывание на строке без аннотации этого правила.

Тестовые сниппеты каталога: канонический test/<каталог>.java, корневой
<каталог>/<каталог>.java и конфигурационный <каталог>.test.yaml. Файл
.test.yaml — сниппет, а не конфиг правил: конфиг всегда один —
<каталог>/<каталог>.yaml.
"""

import argparse
import collections
import csv
import datetime
import glob
import json
import os
import re
import subprocess
import sys

ANNOTATION = re.compile(r"(?://|#)\s*(ruleid|ok|todoruleid|todook):\s*(.+)$")

# CVE-2026-24400 - тестовая зависимость, вне экспериментальной выборки.
EXPERIMENT_EXCLUDED = {"cve-2026-24400"}

BASELINE_FILE = "docs/known-failures.json"
REPORTS_DIR = "reports"

LEVEL_ORDER = {"L1": 1, "L2": 2, "L3 audit": 3, "L3": 4}


def semgrep(args):
    command = ["semgrep", *args, "--metrics=off", "--no-git-ignore"]
    try:
        return subprocess.run(command, capture_output=True, text=True)
    except OSError as error:
        return subprocess.CompletedProcess(command, 127, "", str(error))


def validate(rule_file):
    out = semgrep(["--validate", "--config", rule_file])
    text = out.stdout + out.stderr
    match = re.search(r"found (\d+) configuration error", text)
    errors = int(match.group(1)) if match else None
    lines = [line.strip() for line in text.splitlines() if "[ERROR]" in line]
    if out.returncode and not lines:
        lines = [text.strip() or f"semgrep --validate: код {out.returncode}"]
    return out.returncode == 0 and not errors, errors or 0, lines


def rule_class(block):
    """L3 strict / L3 audit: приоритет у metadata.subcategory, откат на префикс message."""
    sub = re.search(r"^\s*subcategory:\s*(.+)$", block, re.M)
    if sub:
        values = [v.lower() for v in re.findall(r"[A-Za-z]+", sub.group(1))]
        if "audit" in values:
            return "audit"
        if "vuln" in values:
            return "strict"
    if re.search(r"\[L3\]\s*\[audit\]|\[L3 audit\]", block):
        return "audit"
    return None


def parse_rules(rule_file):
    """Правила конфига: id, уровень и классификация L3."""
    rules = []
    text = open(rule_file, encoding="utf-8-sig").read()
    for block in re.split(r"\n(?=\s*- id:)", text):
        match = re.search(r"- id:\s*(\S+)", block)
        if not match:
            continue
        level = re.search(r"reachability_level:\s*(L\d)", block)
        if level:
            level = level.group(1)
        else:
            prefix = re.search(r"\[L(\d)\]", block)
            level = "L" + prefix.group(1) if prefix else "?"
        rules.append({"id": match.group(1), "level": level, "class": rule_class(block)})
    return rules


def level_counts(rules):
    counts = collections.Counter()
    unclassified = []
    for rule in rules:
        if rule["level"] == "L3" and rule["class"] == "audit":
            counts["L3 audit"] += 1
        elif rule["level"] == "L3":
            if rule["class"] == "strict":
                counts["L3"] += 1
            else:
                unclassified.append(rule["id"])
        else:
            counts[rule["level"]] += 1
    return counts, unclassified


def suite_targets(directory):
    """Тестовые сниппеты каталога: test/<dir>.java, <dir>/<dir>.java, <dir>.test.yaml."""
    targets = []
    for candidate in (
        os.path.join(directory, "test", directory + ".java"),
        os.path.join(directory, directory + ".java"),
        os.path.join(directory, directory + ".test.yaml"),
    ):
        if os.path.exists(candidate):
            targets.append(candidate)
    return targets


def annotations(snippet):
    """Ожидания по аннотациям: цель - первая строка после блока комментариев."""
    lines = open(snippet, encoding="utf-8-sig").read().split("\n")
    expected = collections.defaultdict(set)
    tolerated = collections.defaultdict(set)
    clean = collections.defaultdict(set)
    for number, line in enumerate(lines, 1):
        match = ANNOTATION.search(line)
        if not match:
            continue
        kind, raw = match.group(1), match.group(2)
        target = number + 1
        while target <= len(lines) and ANNOTATION.search(lines[target - 1]):
            target += 1
        if kind == "ruleid":
            bucket = expected
        elif kind == "ok":
            bucket = clean
        else:
            bucket = tolerated
        for rule_id in (part.strip() for part in raw.split(",")):
            if rule_id:
                bucket[rule_id].add(target)
    return lines, expected, tolerated, clean


def strip_rule_id(check_id, prefixes, known_ids):
    """check_id в выводе semgrep имеет вид <префикс-конфига>.<id правила>."""
    if check_id in known_ids:
        return check_id
    for prefix in prefixes:
        if check_id.startswith(prefix + "."):
            candidate = check_id[len(prefix) + 1:]
            if candidate in known_ids:
                return candidate
    return check_id.split(".")[-1]


def scan_json(out):
    try:
        data = json.loads(out.stdout)
    except ValueError:
        return None
    if (isinstance(data, dict) and isinstance(data.get("results"), list)
            and isinstance(data.get("errors"), list)):
        return data
    return None


def findings(rule_file, target, directory, known_ids):
    out = semgrep(["scan", "--config", rule_file, target, "--json"])
    data = scan_json(out)
    if out.returncode or data is None or data["errors"]:
        return None, out.returncode
    reported = collections.defaultdict(set)
    for item in data["results"]:
        rule_id = strip_rule_id(item["check_id"], [directory], known_ids)
        reported[rule_id].add(item["start"]["line"])
    return reported, out.returncode


def rule_stats(rules, targets_data):
    """TP/TN/FP/FN/UNEXPECTED по правилам поверх данных всех сниппетов каталога."""
    stats = {}
    for rule in rules:
        rid = rule["id"]
        tp = tn = fp = fn = unexpected = 0
        tested = False
        for td in targets_data:
            expected = td["expected"].get(rid, set())
            tolerated = td["tolerated"].get(rid, set())
            clean = td["clean"].get(rid, set())
            reported = td["reported"].get(rid, set())
            tp += len(expected & reported)
            fn += len(expected - reported)
            fp += len(reported & clean)
            tn += len(clean - reported)
            unexpected += len(reported - expected - tolerated - clean)
            if expected or tolerated or clean:
                tested = True
        stats[rid] = {
            "tp": tp, "tn": tn, "fp": fp, "fn": fn,
            "unexpected": unexpected, "tested": tested,
        }
    stale = set()
    ids = {rule["id"] for rule in rules}
    for td in targets_data:
        for bucket in ("expected", "tolerated", "clean"):
            stale.update(set(td[bucket]) - ids)
    return stats, sorted(stale)


def unknown_ids_in_extra_files(directory, ids, targets):
    """Аннотации в дополнительных файлах каталога, ссылающиеся на несуществующие правила."""
    found = []
    skip = {os.path.abspath(t) for t in targets}
    for path in glob.glob(os.path.join(directory, "**", "*"), recursive=True):
        if not os.path.isfile(path) or os.path.abspath(path) in skip:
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
    rules = parse_rules(rule_file)
    ids = {rule["id"] for rule in rules}
    targets = suite_targets(directory)
    row = {
        "dir": directory,
        "rules": rules,
        "valid": None,
        "config_errors": [],
        "targets": [],
        "stale": [],
        "stale_extra": [],
        "stats": {},
        "scan_failed": False,
    }
    ok, _, errors = validate(rule_file)
    row["valid"] = ok
    row["config_errors"] = errors
    if not ok:
        return row
    row["stale_extra"] = unknown_ids_in_extra_files(directory, ids, targets)
    targets_data = []
    for target in targets:
        lines, expected, tolerated, clean = annotations(target)
        reported, _ = findings(rule_file, target, directory, ids)
        if reported is None:
            row["scan_failed"] = True
            continue
        test_exit = semgrep(["--test", "--config", rule_file, target]).returncode
        targets_data.append({
            "path": target,
            "lines": lines,
            "expected": expected,
            "tolerated": tolerated,
            "clean": clean,
            "reported": reported,
            "test_exit": test_exit,
        })
    row["targets"] = targets_data
    row["stats"], row["stale"] = rule_stats(rules, targets_data)
    return row


def failing_rules(row):
    return sorted(
        rid for rid, s in row["stats"].items()
        if s["fn"] or s["fp"] or s["unexpected"]
    )


def suite_status(row, baseline):
    if not row["valid"] or row["scan_failed"]:
        return "невалиден"
    if not row["targets"]:
        return "нет сниппета"
    if row["stale"] or row["stale_extra"]:
        return "битые id"
    failing = failing_rules(row)
    known = set(baseline.get(row["dir"], {}).get("rules", []))
    if failing and not set(failing) - known:
        return "известная проблема"
    if failing:
        return "не прошли: " + ", ".join(failing)
    if any(t["test_exit"] for t in row["targets"]):
        return "ошибка semgrep --test"
    return "ok"


# --- экспериментальный проект -------------------------------------------------

def experiment_targets():
    """Только исходники: без README, build/, data/ и прочих артефактов."""
    return [
        "experiment/src/main/java",
        "experiment/src/tls-lab/java",
        "experiment/src/main/resources",
        "experiment/build.gradle",
        "experiment/settings.gradle",
    ]


def scan_experiment(directories, root):
    if not os.path.isdir(os.path.join(root, "experiment")):
        return None, None, None
    targets = [t for t in experiment_targets() if os.path.exists(os.path.join(root, t))]
    if not targets:
        return None, None, "в каталоге experiment/ нет исходников и конфигурации для сканирования"
    args = ["scan", "--json", "--exclude", "*.md", "--exclude", "*.markdown"]
    for directory in directories:
        args += ["--config", os.path.join(directory, directory + ".yaml")]
    args += targets
    out = semgrep(args)
    data = scan_json(out)
    error = None
    if out.returncode:
        error = f"semgrep scan experiment/ завершился с кодом {out.returncode}"
    elif data is None:
        error = "semgrep scan experiment/ не вернул корректный JSON"
    return data, out.returncode, error


def experiment_stats(data, rules_index, cves):
    """rules_index: {check_id (с префиксом и без): (каталог, правило)}."""
    by_cve = {
        directory: {"L1": 0, "L2": 0, "L3": 0, "L3 audit": 0, "rules": set()}
        for directory in cves
    }
    flat = []
    unresolved = []
    for item in data.get("results", []):
        directory, rule = rules_index.get(item["check_id"], (None, None))
        if rule is None:
            unresolved.append(item["check_id"])
            continue
        if rule["level"] == "L3":
            bucket = "L3 audit" if rule["class"] == "audit" else "L3"
        else:
            bucket = rule["level"]
        row = by_cve[directory]
        if bucket in row:
            row[bucket] += 1
        row["rules"].add(rule["id"])
        flat.append({
            "cve": directory,
            "rule": rule["id"],
            "level": rule["level"],
            "class": rule["class"] or "",
            "path": item["path"],
            "line": item["start"]["line"],
        })
    for row in by_cve.values():
        levels = [k for k, v in row.items() if k in LEVEL_ORDER and v]
        row["max"] = max(levels, key=lambda k: LEVEL_ORDER[k]) if levels else "-"
    summary = {
        "cves": {
            directory: {
                "L1": row["L1"], "L2": row["L2"], "L3": row["L3"], "L3 audit": row["L3 audit"],
                "rules": len(row["rules"]), "max": row["max"],
                "covered": any(row[k] for k in ("L1", "L2", "L3", "L3 audit")),
            }
            for directory, row in by_cve.items()
        },
        "findings": len(flat),
        "matched_rules": len({(f["cve"], f["rule"]) for f in flat}),
        "covered": sum(1 for r in by_cve.values()
                       if any(r[k] for k in ("L1", "L2", "L3", "L3 audit"))),
        "max_level": max((r["max"] for r in by_cve.values() if r["max"] != "-"),
                         key=lambda k: LEVEL_ORDER[k], default="-"),
        "scanned_files": len(data.get("paths", {}).get("scanned", [])),
        "errors": data.get("errors", []),
        "unresolved": unresolved,
        "findings_flat": flat,
    }
    return summary


# --- baseline и вердикт CI ----------------------------------------------------

def load_baseline(path):
    try:
        data = json.load(open(path, encoding="utf-8"))
    except (OSError, ValueError):
        return {}
    return data if isinstance(data, dict) else {}


def apply_baseline(rows, baseline):
    """Известные проблемы - из baseline; всё, что сверх него - регрессия."""
    errors, known, resolved = [], [], []
    for row in rows:
        directory = row["dir"]
        if not row["valid"] or row["scan_failed"]:
            errors.append(f"{directory}: невалидный конфиг или ошибка скана")
            continue
        if not row["targets"]:
            continue
        if row["stale"] or row["stale_extra"]:
            errors.append(f"{directory}: аннотации с несуществующими id")
            continue
        failing = set(failing_rules(row))
        base = set(baseline.get(directory, {}).get("rules", []))
        new = failing - base
        if new:
            errors.append(f"{directory}: новые расхождения — " + ", ".join(sorted(new)))
        elif failing:
            known.append((directory, sorted(failing)))
        if base - failing:
            resolved.append((directory, sorted(base - failing)))
        if not failing and any(t["test_exit"] for t in row["targets"]):
            errors.append(
                f"{directory}: semgrep --test упал без учтённых расхождений")
    return {"errors": errors, "known": known, "resolved": resolved}


# --- вывод --------------------------------------------------------------------

def markdown_suites(rows, baseline):
    print("### Правила и тесты")
    print()
    print("| Каталог | Правил | L1 | L2 | L3 | L3 audit | Тесты | Статус |")
    print("|---|---|---|---|---|---|---|---|")
    total_rules = tested = passed = 0
    for row in rows:
        counts, _ = level_counts(row["rules"])
        suite_tested = sum(1 for s in row["stats"].values() if s["tested"])
        suite_passed = sum(
            1 for s in row["stats"].values()
            if s["tested"] and not s["fn"] and not s["fp"] and not s["unexpected"]
        )
        total_rules += len(row["rules"])
        tested += suite_tested
        passed += suite_passed
        print("| `{dir}` | {rules} | {l1} | {l2} | {l3} | {l3a} | {t}/{p} | {status} |".format(
            dir=row["dir"],
            rules=len(row["rules"]),
            l1=counts.get("L1", 0),
            l2=counts.get("L2", 0),
            l3=counts.get("L3", 0),
            l3a=counts.get("L3 audit", 0),
            t=suite_passed,
            p=suite_tested,
            status=suite_status(row, baseline),
        ))
    known = sum(1 for row in rows if suite_status(row, baseline) == "известная проблема")
    print()
    print("Итого: {cves} CVE, {rules} правил, {passed}/{tested} тестов пройдено, "
          "{known} известных проблем (docs/known-failures.json).".format(
              cves=len(rows), rules=total_rules, passed=passed,
              tested=tested, known=known))


def markdown_experiment(stats, cves):
    print()
    print("### Экспериментальный проект (Document Service)")
    print()
    if stats is None:
        message = ("Каталог `experiment/` отсутствует; проверка пропущена."
                   if not os.path.isdir("experiment") else "Результаты сканирования недоступны.")
        print(message)
        return
    if stats["scan_exit"] or stats["errors"]:
        print("Сканирование завершилось с ошибкой; результаты могут быть неполными.")
        print()
    print("| CVE | L1 | L2 | L3 | L3 audit | Правил сработало | Макс. уровень |")
    print("|---|---|---|---|---|---|---|")
    for directory in cves:
        row = stats["cves"][directory]
        print("| {cve} | {l1} | {l2} | {l3} | {l3a} | {rules} | {max} |".format(
            cve=directory.replace("cve-", "CVE-").upper(),
            l1=row["L1"], l2=row["L2"], l3=row["L3"], l3a=row["L3 audit"],
            rules=row["rules"], max=row["max"],
        ))
    print()
    print("Итого: {cves} CVE, {findings} находок ({rules} сработавших правил), "
          "{covered}/{total} CVE с признаками, максимальный уровень — {max}.".format(
              cves=len(cves), findings=stats["findings"],
              rules=stats["matched_rules"], covered=stats["covered"],
              total=len(cves), max=stats["max_level"]))
    print()
    print("Находки — срабатывания правил на намеренно уязвимом коде, не подтверждённые")
    print("уязвимости; L0 (версия зависимости) и динамическая проверка этим сканом не оцениваются.")


def markdown_build(outcome):
    print()
    print("### Сборка")
    print()
    label = {"ok": "PASS", "fail": "FAIL"}.get(outcome, "не выполнялась")
    print("Document Service (`./gradlew clean build`): " + label)


def markdown_verdict(verdict, build_outcome):
    print()
    print("### Ошибки")
    print()
    if build_outcome == "fail":
        print("- сборка Document Service завершилась с ошибкой (не ошибка Semgrep)")
    for line in verdict["errors"]:
        print("- " + line)
    if not verdict["errors"] and build_outcome != "fail":
        print("- нет")
    if verdict["known"]:
        print()
        print("Известные проблемы (baseline, CI не роняют):")
        for directory, rules in verdict["known"]:
            print(f"- {directory}: " + ", ".join(rules))
    if verdict["resolved"]:
        print()
        print("Решённые проблемы — удалите их из " + BASELINE_FILE + ":")
        for directory, rules in verdict["resolved"]:
            print(f"- {directory}: " + ", ".join(rules))


def details(rows):
    for row in rows:
        problems = (
            row["config_errors"]
            or row["stale"]
            or row["stale_extra"]
            or failing_rules(row)
            or (row["targets"] and any(t["test_exit"] for t in row["targets"]))
        )
        counts, unclassified = level_counts(row["rules"])
        if not (problems or unclassified):
            continue
        print()
        print(row["dir"])
        for line in row["config_errors"]:
            print("  ошибка конфига:", line)
        for rule_id in row["stale"]:
            print("  аннотация без правила:", rule_id)
        for rule_id, path in row["stale_extra"]:
            print(f"  аннотация без правила: {rule_id} ({path})")
        for rule_id in unclassified:
            print("  L3 без классификации (subcategory/message):", rule_id)
        for target in row["targets"]:
            for rid in sorted(set(target["expected"]) | set(target["reported"])):
                lines = target["lines"]
                for line in sorted(target["expected"][rid] - target["reported"][rid]):
                    print(f"  FN {rid} @{line}: {lines[line - 1].strip()[:100]}")
                for line in sorted(target["reported"][rid] & target["clean"].get(rid, set())):
                    print(f"  FP {rid} @{line}: {lines[line - 1].strip()[:100]}")
                for line in sorted(
                    target["reported"][rid]
                    - target["expected"][rid]
                    - target["tolerated"].get(rid, set())
                    - target["clean"].get(rid, set())
                ):
                    print(f"  UNEXPECTED {rid} @{line}: {lines[line - 1].strip()[:100]}")
        for target in row["targets"]:
            if target["test_exit"]:
                print(f"  semgrep --test {target['path']}: код {target['test_exit']}")


# --- отчёты CI ----------------------------------------------------------------

def write_reports(rows, experiment, verdict, build_outcome, meta):
    os.makedirs(os.path.join(REPORTS_DIR, "snippets"), exist_ok=True)
    os.makedirs(os.path.join(REPORTS_DIR, "experiment"), exist_ok=True)

    if experiment:
        raw = experiment.pop("raw", {})
        with open(os.path.join(REPORTS_DIR, "experiment", "semgrep.json"), "w",
                  encoding="utf-8") as fh:
            json.dump(raw, fh, ensure_ascii=False, indent=2)
        with open(os.path.join(REPORTS_DIR, "experiment", "findings.csv"), "w", newline="",
                  encoding="utf-8") as fh:
            writer = csv.writer(fh)
            writer.writerow(["cve", "rule", "level", "class", "file", "line"])
            for f in experiment["findings_flat"]:
                writer.writerow([f["cve"], f["rule"], f["level"], f["class"],
                                 f["path"], f["line"]])

    summary = {
        "meta": meta,
        "snippet_suites": [
            {
                "cve": row["dir"],
                "valid": row["valid"],
                "rules": row["rules"],
                "targets": [
                    {"path": t["path"], "test_exit": t["test_exit"]} for t in row["targets"]
                ],
                "stale": row["stale"],
                "stale_extra": [list(x) for x in row["stale_extra"]],
                "stats": row["stats"],
                "status": suite_status(row, meta["baseline"]),
            }
            for row in rows
        ],
        "experiment": experiment,
        "build": {"outcome": build_outcome},
        "verdict": verdict,
    }
    with open(os.path.join(REPORTS_DIR, "summary.json"), "w", encoding="utf-8") as fh:
        json.dump(summary, fh, ensure_ascii=False, indent=2, default=list)

    with open(os.path.join(REPORTS_DIR, "snippets", "results.json"), "w", encoding="utf-8") as fh:
        json.dump(
            [
                {
                    "cve": row["dir"],
                    "rule": rid,
                    "level": next(r["level"] for r in row["rules"] if r["id"] == rid),
                    "class": next(r["class"] for r in row["rules"] if r["id"] == rid),
                    **stats,
                }
                for row in rows
                for rid, stats in row["stats"].items()
            ],
            fh, ensure_ascii=False, indent=2,
        )
    with open(os.path.join(REPORTS_DIR, "snippets", "results.csv"), "w", newline="",
              encoding="utf-8") as fh:
        writer = csv.writer(fh)
        writer.writerow(["cve", "rule", "level", "class", "tested",
                         "tp", "tn", "fp", "fn", "unexpected"])
        for row in rows:
            for rid, stats in row["stats"].items():
                rule = next(r for r in row["rules"] if r["id"] == rid)
                writer.writerow([row["dir"], rid, rule["level"], rule["class"] or "",
                                 stats["tested"], stats["tp"], stats["tn"],
                                 stats["fp"], stats["fn"], stats["unexpected"]])
    return summary


# --- запуск -------------------------------------------------------------------

def discover():
    """Каталоги CVE с основным конфигом <каталог>/<каталог>.yaml.

    Файл <каталог>.test.yaml - тестовый сниппет, а не конфиг правил.
    """
    return sorted(
        d for d in glob.glob("cve-*")
        if os.path.isdir(d) and os.path.isfile(os.path.join(d, d + ".yaml"))
    )


def git_commit():
    try:
        return subprocess.run(
            ["git", "rev-parse", "--short", "HEAD"],
            capture_output=True, text=True, check=True,
        ).stdout.strip()
    except (OSError, subprocess.CalledProcessError):
        return os.environ.get("GITHUB_SHA", "unknown")


def semgrep_version():
    try:
        return subprocess.run(
            ["semgrep", "--version"], capture_output=True, text=True, check=True
        ).stdout.strip().split("\n")[0]
    except (OSError, subprocess.CalledProcessError):
        return "unknown"


def main():
    ap = argparse.ArgumentParser(description="Сводка по правилам CVE-Path")
    ap.add_argument("--markdown", action="store_true", help="только markdown-таблицы")
    ap.add_argument("--strict", action="store_true",
                    help="ненулевой код возврата при невалидном конфиге")
    ap.add_argument("--experiment", action="store_true",
                    help="дополнительно просканировать experiment/")
    ap.add_argument("--ci", action="store_true",
                    help="полный прогон: отчёты в reports/, вердикт по baseline")
    ap.add_argument("--build-outcome", choices=["ok", "fail", "skipped"],
                    default="skipped", help="результат сборки experiment/")
    args = ap.parse_args()

    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    os.chdir(root)

    directories = discover()
    rows = [compare(directory) for directory in directories]
    baseline = load_baseline(BASELINE_FILE)
    experiment = None
    experiment_error = None
    experiment_scan_exit = None
    if args.ci or args.experiment:
        included = [d for d in directories if d not in EXPERIMENT_EXCLUDED]
        rules_index = {}
        for directory in included:
            for rule in parse_rules(os.path.join(directory, directory + ".yaml")):
                rules_index[directory + "." + rule["id"]] = (directory, rule)
                rules_index.setdefault(rule["id"], (directory, rule))
        data, experiment_scan_exit, experiment_error = scan_experiment(included, root)
        if data is not None:
            experiment = experiment_stats(data, rules_index, included)
            experiment["raw"] = data
            experiment["scan_exit"] = experiment_scan_exit

    markdown_suites(rows, baseline)
    if args.ci or args.experiment:
        markdown_experiment(experiment, included)
    if args.ci:
        markdown_build(args.build_outcome)
    verdict = apply_baseline(rows, baseline)
    experiment_errors = []
    if experiment_error:
        experiment_errors.append("эксперимент: " + experiment_error)
    if experiment:
        if experiment.get("errors"):
            experiment_errors.append("эксперимент: ошибки semgrep: "
                                     + json.dumps(experiment["errors"], ensure_ascii=False))
        if experiment.get("unresolved"):
            experiment_errors.append("эксперимент: неизвестные id правил в находках: "
                                     + ", ".join(sorted(set(experiment["unresolved"]))))
    verdict["errors"].extend(experiment_errors)
    if args.ci:
        markdown_verdict(verdict, args.build_outcome)
    if not args.markdown and not args.ci:
        details(rows)
        print()
        print("итого: {total} каталогов, {clean} без расхождений, {invalid} с невалидным конфигом".format(
            total=len(rows),
            clean=sum(1 for row in rows if suite_status(row, baseline) == "ok"),
            invalid=sum(1 for row in rows if not row["valid"] or row["scan_failed"]),
        ))
        for error in experiment_errors:
            print(error)
        print()
        print("разбор расхождений: docs/known-issues.md, baseline: " + BASELINE_FILE)

    if args.ci:
        meta = {
            "commit": git_commit(),
            "semgrep": semgrep_version(),
            "generated_utc": datetime.datetime.now(datetime.timezone.utc)
                .strftime("%Y-%m-%d %H:%M UTC"),
            "build_outcome": args.build_outcome,
            "baseline": baseline,
            "experiment_scan_exit": experiment_scan_exit,
            "experiment_error": experiment_error,
        }
        write_reports(rows, experiment, verdict, args.build_outcome, meta)
        # подробный вариант сводки - в артефакт
        with open(os.path.join(REPORTS_DIR, "summary.md"), "w", encoding="utf-8") as fh:
            sys.stdout, saved = fh, sys.stdout
            try:
                markdown_suites(rows, baseline)
                markdown_experiment(experiment, included)
                markdown_build(args.build_outcome)
                markdown_verdict(verdict, args.build_outcome)
                print()
                print("## Детали")
                details(rows)
            finally:
                sys.stdout = saved

    if args.strict and any(not row["valid"] for row in rows):
        return 1
    if args.ci and (verdict["errors"] or args.build_outcome == "fail"):
        return 1
    if args.experiment and experiment_errors:
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
