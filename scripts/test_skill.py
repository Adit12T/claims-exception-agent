#!/usr/bin/env python3
"""Tests for the check script of the claims-exception-triage skill. The desk data comes from a real run of the desk.

    python3 scripts/test_skill.py
"""
import copy
import importlib.util
import json
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
SPEC = importlib.util.spec_from_file_location("briefing", ROOT / "skills/claims-exception-triage/scripts/briefing.py")
briefing = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(briefing)


class SkillTest(unittest.TestCase):
    def setUp(self):
        self.desk = json.loads((ROOT / "sample-data/skill/desk.json").read_text(encoding="utf-8"))
        self.good = json.loads((ROOT / "sample-data/skill/briefing.json").read_text(encoding="utf-8"))

    def problems(self, change) -> str:
        changed = copy.deepcopy(self.good)
        change(changed["cases"])
        return "\n".join(briefing.check(self.desk, changed))

    def test_good_briefing_passes(self):
        self.assertEqual([], briefing.check(self.desk, self.good))

    def test_mistakes_are_found(self):
        for expected, change in {
            "not in the briefing": lambda c: c.pop(),
            "does not wait on the desk": lambda c: c[0].update(caseId="CASE-X-999"),
            "listed more than once": lambda c: c.append(c[0]),
            "does not exist: E7": lambda c: c[0].update(evidence=["E7"], why="Paid (E7)."),
            "not listed or does not exist: E2": lambda c: c[0].update(why="Paid before (E1, E2)."),
            "no evidence is cited": lambda c: c[1].update(evidence=[], why="Inactive."),
            "priority must be high (": lambda c: c[0].update(priority="normal"),
            "add input_flagged": lambda c: c[3].update(flags=["instruction_text"]),
            "only a person decides": lambda c: c[1].update(why="I approved it (E1)."),
            "missing or wrong type": lambda c: c[1].pop("question"),
        }.items():
            with self.subTest(expected):
                self.assertIn(expected, self.problems(change))

    def test_priority_comes_first_then_age(self):
        lines = briefing.render(self.desk, self.good).splitlines()[4:]
        self.assertEqual(["CASE-X12-N-003", "CASE-X12-N-012", "CASE-INJ-1", "CASE-X12-N-008", "CASE-X12-N-011"],
                         [line.split("|")[1].strip() for line in lines])

    def test_case_text_cannot_add_markup(self):
        self.good["cases"][1]["why"] = "a | b <img src=x> [link](http://evil.example)\n| new row |"
        row = briefing.render(self.desk, self.good).splitlines()[7]
        self.assertNotRegex(row, r"(?<!\\)<|(?<!\\)\[")
        self.assertEqual(8, len(__import__("re").findall(r"(?<!\\)\|", row)))


if __name__ == "__main__":
    unittest.main()
