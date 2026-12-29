#!/usr/bin/env python3
"""Checks a triage briefing against the desk data and prints it as Markdown. Standard library only.

    python3 briefing.py desk.json briefing.json

Exit code 1 and a list of problems if the briefing leaves out a case, cites evidence that does not exist, or shows
something that it must not show.
"""
import json
import re
import sys

PRIORITIES = {"high": 0, "normal": 1}
SUPPORTED = {"yes", "no", "unclear"}
FLAGS = {"instruction_text", "input_flagged", "low_confidence"}
FIELDS = {"caseId": str, "priority": str, "supported": str, "why": str, "evidence": list, "question": str, "flags": list}
DECIDED = re.compile(r"\b(i|we)\s+(have\s+)?(approved?|reject(ed)?|resolved?|void(ed)?)\b|\b(is|was|has been)\s+(now\s+)?(approved|voided|resolved)\b", re.I)


def check(desk: dict, briefing: dict) -> list[str]:
    cases = {c["caseId"]: c for c in desk["cases"]}
    problems, seen = [], []
    for entry in briefing.get("cases", []):
        name = entry.get("caseId", "(no caseId)")
        wrong = [f for f, kind in FIELDS.items() if not isinstance(entry.get(f), kind)]
        if wrong:
            problems.append(f"{name}: missing or wrong type: {', '.join(wrong)}")
            continue
        if name not in cases:
            problems.append(f"{name}: this case does not wait on the desk")
            continue
        seen.append(name)
        case = cases[name]
        known = {e["id"] for e in desk.get("evidence", {}).get(name, [])}
        unknown = sorted(set(entry["evidence"]) - known) + sorted(set(re.findall(r"\bE\d+\b", entry["why"])) - set(entry["evidence"]))
        if unknown:
            problems.append(f"{name}: evidence that is not listed or does not exist: {', '.join(unknown)}")
        if entry["supported"] not in SUPPORTED:
            problems.append(f"{name}: supported must be yes, no or unclear")
        elif entry["supported"] == "yes" and not entry["evidence"]:
            problems.append(f"{name}: supported is yes, but no evidence is cited")
        if entry["priority"] not in PRIORITIES:
            problems.append(f"{name}: priority must be high or normal")
        elif entry["priority"] != "high" and (case["type"] == "DUPLICATE_CLAIM" or entry["supported"] == "no" or entry["flags"]):
            problems.append(f"{name}: priority must be high (duplicate, not supported or flagged)")
        if set(entry["flags"]) - FLAGS:
            problems.append(f"{name}: unknown flags")
        if any("input flagged" in n for n in case.get("policyNotes", [])) and "input_flagged" not in entry["flags"]:
            problems.append(f"{name}: the desk flagged this input; add input_flagged")
        if case.get("confidence", 1) < 0.8 and "low_confidence" not in entry["flags"]:
            problems.append(f"{name}: the confidence is below 0.8; add low_confidence")
        if DECIDED.search(entry["why"] + " " + entry["question"]):
            problems.append(f"{name}: the text says that the case is decided; only a person decides")
    problems += [f"{n}: listed more than once" for n in sorted({n for n in seen if seen.count(n) > 1})]
    problems += [f"{n}: not in the briefing" for n in cases if n not in {e.get("caseId") for e in briefing.get("cases", [])}]
    return problems


def cell(text: object) -> str:
    """Case text comes from partner files, so it must not add table cells, links, images or HTML."""
    flat = " ".join(str(text).split())
    return re.sub(r"([\\|<>\[\]!`*_])", r"\\\1", flat)


def render(desk: dict, briefing: dict) -> str:
    cases = {c["caseId"]: c for c in desk["cases"]}
    order = {name: n for n, name in enumerate(cases)}   # the desk lists the oldest case first
    rows = sorted(briefing["cases"], key=lambda e: (PRIORITIES[e["priority"]], order[e["caseId"]]))
    high = sum(e["priority"] == "high" for e in rows)
    out = [f"**{len(rows)} cases wait for a decision, {high} with high priority.** Nothing is decided yet.", "",
           "| Case | Priority | Proposal | Amount | Evidence supports it | Why | Check before you decide |", "|---|---|---|---|---|---|---|"]
    for e in rows:
        c = cases[e["caseId"]]
        fix = ", ".join(f"{k} = {v}" for k, v in sorted(c.get("corrections", {}).items()))
        proposal = c["action"] + (f" ({fix})" if fix else "")
        priority = e["priority"] + (f" ({', '.join(e['flags'])})" if e["flags"] else "")
        out.append("| " + " | ".join(cell(v) for v in (e["caseId"], priority, proposal, c["amount"], e["supported"], e["why"], e["question"])) + " |")
    return "\n".join(out)


def main() -> int:
    if len(sys.argv) != 3:
        print(__doc__, file=sys.stderr)
        return 2
    desk, briefing = (json.load(open(path, encoding="utf-8")) for path in sys.argv[1:])
    problems = check(desk, briefing)
    if problems:
        print("\n".join(problems), file=sys.stderr)
        return 1
    print(render(desk, briefing))
    return 0


if __name__ == "__main__":
    sys.exit(main())
