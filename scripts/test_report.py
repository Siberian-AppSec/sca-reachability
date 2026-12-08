#!/usr/bin/env python3
"""Юнит-тесты генератора отчётов на фиксированных данных (semgrep не запускается).

Запуск: python3 scripts/test_report.py
"""

import json
import os
import sys
import tempfile
import unittest
from subprocess import CompletedProcess
from unittest.mock import patch

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import report  # noqa: E402


RULES_YAML = """rules:
  - id: demo-l1-import
    languages: [java]
    message: >
      [L1] импорт.
    metadata:
      reachability_level: L1
  - id: demo-l3-audit-metadata
    languages: [java]
    message: >
      [L3] что-то.
    metadata:
      reachability_level: L3
      subcategory: [audit]
  - id: demo-l3-audit-scalar
    languages: [java]
    message: >
      [L3] что-то.
    metadata:
      reachability_level: L3
      subcategory: audit
  - id: demo-l3-strict
    languages: [java]
    message: >
      [L3] что-то.
    metadata:
      reachability_level: L3
      subcategory: [vuln]
  - id: demo-l3-audit-message
    languages: [java]
    message: >
      [L3 audit] что-то.
    metadata:
      reachability_level: L3
  - id: demo-l3-audit-message2
    languages: [java]
    message: >
      [L3][audit] что-то.
    metadata:
      reachability_level: L3
  - id: demo-l3-unclassified
    languages: [java]
    message: >
      [L3] что-то.
    metadata:
      reachability_level: L3
"""

SNIPPET = """// ruleid: demo-l1-import, demo-l3-strict
import demo.Thing;
// ok: demo-l3-audit-metadata
import demo.Safe;
// ruleid: demo-l3-audit-metadata
call(1);
call(2);
// ok: demo-missing-rule
call(3);
"""


def target_data(expected, tolerated, clean, reported):
    return {"expected": expected, "tolerated": tolerated, "clean": clean,
            "reported": reported}


class RuleParsingTest(unittest.TestCase):
    def test_rule_class_metadata_forms(self):
        blocks = RULES_YAML.split("- id:")[1:]
        by_id = {}
        for block in blocks:
            rid = block.strip().split()[0]
            by_id[rid] = report.rule_class(block)
        self.assertEqual(by_id["demo-l3-audit-metadata"], "audit")
        self.assertEqual(by_id["demo-l3-audit-scalar"], "audit")
        self.assertEqual(by_id["demo-l3-strict"], "strict")
        self.assertIsNone(by_id["demo-l3-unclassified"])
        self.assertIsNone(by_id["demo-l1-import"])

    def test_rule_class_message_fallback(self):
        self.assertEqual(report.rule_class("message: [L3 audit] x"), "audit")
        self.assertEqual(report.rule_class("message: [L3][audit] x"), "audit")
        self.assertIsNone(report.rule_class("message: [L3] x"))

    def test_parse_rules_and_level_counts(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "rules.yaml")
            open(path, "w").write(RULES_YAML)
            rules = report.parse_rules(path)
        self.assertEqual(len(rules), 7)
        by_id = {r["id"]: r for r in rules}
        self.assertEqual(by_id["demo-l1-import"]["level"], "L1")
        self.assertEqual(by_id["demo-l3-strict"]["level"], "L3")
        counts, unclassified = report.level_counts(rules)
        self.assertEqual(counts["L1"], 1)
        self.assertEqual(counts["L3"], 1)
        self.assertEqual(counts["L3 audit"], 4)
        self.assertEqual(unclassified, ["demo-l3-unclassified"])


class DiscoveryTest(unittest.TestCase):
    def test_discover_ignores_test_yaml(self):
        with tempfile.TemporaryDirectory() as tmp:
            old = os.getcwd()
            os.chdir(tmp)
            try:
                os.makedirs("cve-2020-1111")
                os.makedirs("cve-2020-2222")
                open("cve-2020-1111/cve-2020-1111.yaml", "w").write("rules: []\n")
                open("cve-2020-1111/cve-2020-1111.test.yaml", "w").write("# ok\n")
                open("cve-2020-2222/cve-2020-2222.test.yaml", "w").write("# ok\n")
                open("not-a-cve.yaml", "w").write("rules: []\n")
                self.assertEqual(report.discover(), ["cve-2020-1111"])
            finally:
                os.chdir(old)

    def test_suite_targets(self):
        with tempfile.TemporaryDirectory() as tmp:
            old = os.getcwd()
            os.chdir(tmp)
            try:
                os.makedirs("cve-2020-3333/test")
                open("cve-2020-3333/cve-2020-3333.yaml", "w").write("rules: []\n")
                open("cve-2020-3333/test/cve-2020-3333.java", "w").write("class A {}\n")
                open("cve-2020-3333/cve-2020-3333.java", "w").write("class B {}\n")
                open("cve-2020-3333/cve-2020-3333.test.yaml", "w").write("# ok\n")
                self.assertEqual(
                    report.suite_targets("cve-2020-3333"),
                    ["cve-2020-3333/test/cve-2020-3333.java",
                     "cve-2020-3333/cve-2020-3333.java",
                     "cve-2020-3333/cve-2020-3333.test.yaml"],
                )
            finally:
                os.chdir(old)


class AnnotationsTest(unittest.TestCase):
    def test_java_annotations(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "snippet.java")
            open(path, "w").write(SNIPPET)
            lines, expected, tolerated, clean = report.annotations(path)
        self.assertEqual(len(lines), 10)  # 9 строк текста + пустая после финального \n
        # строка после комментария, идущие подряд комментарии пропускаются
        self.assertEqual(expected["demo-l1-import"], {2})
        self.assertEqual(expected["demo-l3-strict"], {2})
        self.assertEqual(expected["demo-l3-audit-metadata"], {6})
        self.assertEqual(clean["demo-l3-audit-metadata"], {4})
        self.assertEqual(clean["demo-missing-rule"], {9})

    def test_yaml_annotations(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "fixture.test.yaml")
            open(path, "w").write(
                "# ruleid: l1-health-group-include\n"
                "management.endpoint.health.group.a.include=x\n"
                "# ok: l2-health-group-additional-path\n"
                "management.endpoint.health.group.b.additional-path=server:/z\n"
            )
            _, expected, _, clean = report.annotations(path)
        self.assertEqual(expected["l1-health-group-include"], {2})
        self.assertEqual(clean["l2-health-group-additional-path"], {4})


class RuleStatsTest(unittest.TestCase):
    RULES = [
        {"id": "r1", "level": "L1", "class": None},
        {"id": "r2", "level": "L3", "class": "strict"},
        {"id": "r3", "level": "L2", "class": None},
    ]

    def test_counts(self):
        data = [target_data(
            expected={"r1": {2, 4}, "r2": {6}},
            tolerated={"r2": {8}},
            clean={"r1": {10}, "r2": {12, 14}},
            reported={"r1": {2, 10, 16}, "r2": {6, 12, 16}},
        )]
        stats, stale = report.rule_stats(self.RULES, data)
        # r1: TP=1 (стр. 2), FN=1 (стр. 4), FP=1 (стр. 10), UNEXPECTED=1 (стр. 16)
        self.assertEqual((stats["r1"]["tp"], stats["r1"]["fn"],
                          stats["r1"]["fp"], stats["r1"]["unexpected"]), (1, 1, 1, 1))
        self.assertEqual(stats["r1"]["tn"], 0)
        # r2: TP=1 (стр. 6), tolerated-строка не считается, FP=1 (стр. 12),
        # TN=1 (стр. 14), UNEXPECTED=1 (стр. 16 без аннотации)
        self.assertEqual((stats["r2"]["tp"], stats["r2"]["fn"],
                          stats["r2"]["fp"], stats["r2"]["unexpected"]), (1, 0, 1, 1))
        self.assertEqual(stats["r2"]["tn"], 1)
        # r3 нигде не аннотирован и не срабатывает
        self.assertFalse(stats["r3"]["tested"])
        self.assertEqual(stale, [])

    def test_stale_and_unannotated(self):
        data = [target_data(
            expected={"missing": {2}},
            tolerated={},
            clean={},
            reported={"r3": {5}},
        )]
        stats, stale = report.rule_stats(self.RULES, data)
        self.assertEqual(stale, ["missing"])
        # срабатывание правила без аннотаций - неожидаемое
        self.assertEqual(stats["r3"]["unexpected"], 1)
        self.assertFalse(stats["r3"]["tested"])

    def test_strip_rule_id(self):
        ids = {"demo-l1-import"}
        self.assertEqual(report.strip_rule_id("demo-l1-import", ["cve-x"], ids),
                         "demo-l1-import")
        self.assertEqual(report.strip_rule_id("cve-x.demo-l1-import", ["cve-x"], ids),
                         "demo-l1-import")
        self.assertEqual(report.strip_rule_id("unknown-prefix.demo-l1-import", [], ids),
                         "demo-l1-import")


class SemgrepFailureTest(unittest.TestCase):
    def test_validation_requires_zero_exit(self):
        output = CompletedProcess([], 2, "found 0 configuration errors", "")
        with patch.object(report, "semgrep", return_value=output):
            self.assertFalse(report.validate("rules.yaml")[0])

    def test_snippet_scan_rejects_exit_and_json_errors(self):
        for code, errors in ((2, []), (0, [{"type": "ParseError"}])):
            with self.subTest(code=code, errors=errors):
                output = CompletedProcess([], code, json.dumps({"results": [], "errors": errors}), "")
                with patch.object(report, "semgrep", return_value=output):
                    self.assertEqual(report.findings("rules.yaml", "test.java", "cve-demo", set()),
                                     (None, code))

    def test_experiment_scan_reports_nonzero_exit_with_valid_json(self):
        data = {"results": [], "errors": [], "paths": {"scanned": []}}
        output = CompletedProcess([], 2, json.dumps(data), "")
        with tempfile.TemporaryDirectory() as root:
            os.mkdir(os.path.join(root, "experiment"))
            with open(os.path.join(root, "experiment", "build.gradle"), "w"):
                pass
            with patch.object(report, "semgrep", return_value=output) as semgrep:
                returned, code, error = report.scan_experiment(["cve-demo"], root)
                self.assertIn("*.md", semgrep.call_args.args[0])
        self.assertEqual(returned, data)
        self.assertEqual(code, 2)
        self.assertIn("кодом 2", error)

    def test_missing_experiment_is_skipped(self):
        with tempfile.TemporaryDirectory() as root:
            with patch.object(report, "semgrep") as semgrep:
                self.assertEqual(report.scan_experiment(["cve-demo"], root), (None, None, None))
                semgrep.assert_not_called()


class ExperimentTest(unittest.TestCase):
    def test_targets_exclude_readme_and_build(self):
        targets = report.experiment_targets()
        self.assertTrue(any("src/main/java" in t for t in targets))
        for forbidden in ("README", "build/", "data/", ".git", "docs/"):
            for t in targets:
                self.assertNotIn(forbidden, t, t)

    def test_experiment_stats(self):
        rules_index = {
            "cve-2020-1.l1": ("cve-2020-1", {"id": "l1", "level": "L1", "class": None}),
            "cve-2020-1.l2": ("cve-2020-1", {"id": "l2", "level": "L2", "class": None}),
            "cve-2020-2.audit": ("cve-2020-2",
                                 {"id": "audit", "level": "L3", "class": "audit"}),
            "cve-2020-3.strict": ("cve-2020-3",
                                  {"id": "strict", "level": "L3", "class": "strict"}),
        }
        data = {
            "results": [
                # два audit-срабатывания одной CVE - всё равно одна CVE
                {"check_id": "cve-2020-2.audit", "path": "experiment/a.java",
                 "start": {"line": 10}},
                {"check_id": "cve-2020-2.audit", "path": "experiment/a.java",
                 "start": {"line": 20}},
                {"check_id": "cve-2020-1.l1", "path": "experiment/b.java",
                 "start": {"line": 1}},
                {"check_id": "cve-2020-1.l2", "path": "experiment/b.java",
                 "start": {"line": 2}},
                {"check_id": "cve-2020-3.strict", "path": "experiment/c.java",
                 "start": {"line": 3}},
                {"check_id": "unknown.rule", "path": "experiment/d.java",
                 "start": {"line": 4}},
            ],
            "errors": [],
            "paths": {"scanned": ["experiment/a.java", "experiment/b.java"]},
        }
        stats = report.experiment_stats(data, rules_index, ["cve-2020-1", "cve-2020-2",
                                                            "cve-2020-3", "cve-2020-4"])
        self.assertEqual(stats["findings"], 5)
        self.assertEqual(stats["covered"], 3)
        self.assertEqual(stats["max_level"], "L3")
        self.assertEqual(stats["scanned_files"], 2)
        self.assertEqual(stats["unresolved"], ["unknown.rule"])
        row1 = stats["cves"]["cve-2020-1"]
        self.assertEqual((row1["L1"], row1["L2"], row1["L3"], row1["L3 audit"]), (1, 1, 0, 0))
        self.assertEqual(row1["max"], "L2")
        row2 = stats["cves"]["cve-2020-2"]
        self.assertEqual(row2["L3 audit"], 2)
        self.assertEqual(row2["max"], "L3 audit")
        # CVE без находок
        self.assertFalse(stats["cves"]["cve-2020-4"]["covered"])
        self.assertEqual(stats["cves"]["cve-2020-4"]["max"], "-")

    def test_experiment_stats_empty(self):
        stats = report.experiment_stats({}, {}, ["cve-2020-1"])
        self.assertEqual(stats["findings"], 0)
        self.assertEqual(stats["covered"], 0)
        self.assertEqual(stats["max_level"], "-")
        self.assertEqual(stats["errors"], [])


class BaselineTest(unittest.TestCase):
    def _row(self, directory, failing, valid=True, targets=True, test_exit=0):
        return {
            "dir": directory,
            "valid": valid,
            "scan_failed": False,
            "targets": [{"test_exit": test_exit}] if targets else [],
            "stale": [],
            "stale_extra": [],
            "stats": {rid: {"fn": 1, "fp": 0, "unexpected": 0} for rid in failing},
        }

    def test_known_new_resolved(self):
        baseline = {"cve-1": {"rules": ["a", "b"]}, "cve-2": {"rules": ["x"]}}
        rows = [self._row("cve-1", ["a"]), self._row("cve-2", ["x", "y"]),
                self._row("cve-3", ["z"])]
        verdict = report.apply_baseline(rows, baseline)
        # полностью покрытая baseline-ом проблема - известная
        self.assertEqual(verdict["known"], [("cve-1", ["a"])])
        # cve-2: "y" сверх baseline, cve-3: не в baseline - обе новые регрессии
        self.assertEqual(verdict["errors"], [
            "cve-2: новые расхождения — y",
            "cve-3: новые расхождения — z",
        ])
        # "b" из baseline больше не падает - решённая, запись пора удалить
        self.assertEqual(verdict["resolved"], [("cve-1", ["b"])])

    def test_invalid_config_is_error(self):
        verdict = report.apply_baseline([self._row("cve-1", [], valid=False)], {})
        self.assertEqual(verdict["errors"], ["cve-1: невалидный конфиг или ошибка скана"])

    def test_missing_snippet_is_not_error(self):
        verdict = report.apply_baseline([self._row("cve-1", [], targets=False)], {})
        self.assertEqual(verdict["errors"], [])

    def test_unexplained_test_failure(self):
        verdict = report.apply_baseline([self._row("cve-1", [], test_exit=2)], {})
        self.assertEqual(verdict["errors"],
                         ["cve-1: semgrep --test упал без учтённых расхождений"])

    def test_load_baseline_errors(self):
        with tempfile.TemporaryDirectory() as tmp:
            missing = os.path.join(tmp, "missing.json")
            self.assertEqual(report.load_baseline(missing), {})
            broken = os.path.join(tmp, "broken.json")
            open(broken, "w").write("{")
            self.assertEqual(report.load_baseline(broken), {})
            fine = os.path.join(tmp, "fine.json")
            open(fine, "w").write('{"cve-1": {"rules": ["a"]}}')
            self.assertEqual(report.load_baseline(fine), {"cve-1": {"rules": ["a"]}})


if __name__ == "__main__":
    unittest.main()
