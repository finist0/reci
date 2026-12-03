#!/usr/bin/env python3
"""The review schedule of a learned word as a table of transitions, for the tests of all ports.

The model below is the reference: Schedule.kt, Schedule.swift and web/js/schedule.js must give
every row of tests/schedule.json. After a change to the model:

    python3 -I tests/schedule.py > tests/schedule.json

A progress record here is a dict of the schedule fields, step and due; times are milliseconds.
"""
import json

DAY = 24 * 60 * 60 * 1000
LADDER = [7, 21, 60, 180, 365]


def learned(p, now):
    return dict(p, step=0, due=now + LADDER[0] * DAY)


def passed(p, now):
    step = p["step"] + 1
    return dict(p, step=step, due=now + LADDER[min(step, len(LADDER) - 1)] * DAY)


def failed(p):
    return dict(p, step=0, due=0)


EVENTS = {
    "learn": learned,
    "pass": passed,
    "fail": lambda p, now: failed(p),
}

# 2026-01-01 00:00 UTC, the clock of tests/learning-scenarios.json.
T0 = 1_767_225_600_000
H = 60 * 60 * 1000

# name, event, before, now
CASES = [
    ("a word learned comes back in a week", "learn", {"step": 0, "due": 0}, T0),
    ("a word relearned comes back in a week too", "learn", {"step": 3, "due": 0}, T0 + 5 * H),
    ("the first check passed: three weeks", "pass", {"step": 0, "due": T0}, T0),
    ("a late check gains nothing", "pass", {"step": 0, "due": T0}, T0 + 30 * DAY),
    ("the second: 60 days", "pass", {"step": 1, "due": T0}, T0),
    ("the third: 180 days", "pass", {"step": 2, "due": T0}, T0),
    ("the fourth: a year", "pass", {"step": 3, "due": T0}, T0),
    ("then once a year", "pass", {"step": 7, "due": T0}, T0),
    ("a Know before the check is due moves it", "pass", {"step": 1, "due": T0 + 10 * DAY}, T0),
    ("a lapse drops the check", "fail", {"step": 4, "due": T0}, T0),
]

FIELDS = ("step", "due")


def table():
    rows = []
    for name, ev, before, now in CASES:
        after = EVENTS[ev](before, now)
        rows.append({"name": name, "event": ev, "now": now, "before": before,
                     "after": {f: after.get(f, 0) for f in FIELDS}})
    return rows


if __name__ == "__main__":
    print("[")
    print(",\n".join("  " + json.dumps(r, ensure_ascii=False) for r in table()))
    print("]")
