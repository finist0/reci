#!/usr/bin/env python3
"""The review schedule of a learned word as a table of transitions, for the tests of all ports.

The model below is the reference: Schedule.kt, Schedule.swift and web/js/schedule.js must give
every row of tests/schedule.json. After a change to the model:

    python3 -I tests/schedule.py > tests/schedule.json
    python3 -I tests/schedule.py --examples    # the checks of a few typical words

A progress record here is a dict of the schedule fields: step and due, and ivl, ease, lapses and
learnedAt, which records of the versions before lack; a missing field is 0. Times are
milliseconds. learnedAt is when the word was learned first, 0 when nothing tells it.
"""
import json
import sys

DAY = 24 * 60 * 60 * 1000
FIRST_IVL, LONG_IVL, MAX_IVL, MIN_RELEARN = 7, 21, 365, 7
EASE_START, EASE_MIN, EASE_MAX, EASE_MISS, EASE_PASS = 300, 150, 350, 20, 10
# Misses while a word is learned the first time lower its ease by at most 3 * 20.
EASE_LEARN_MIN = EASE_START - 3 * EASE_MISS
# The fixed ladder of the versions before; ivl of a learned word they saved is ladder[step].
OLD_LADDER = [7, 21, 60, 180, 365]


def ease(p):
    return p.get("ease", 0) or EASE_START


def ivl(p):
    """The interval a learned word was given; derived from step for an old record."""
    return p.get("ivl", 0) or OLD_LADDER[min(p["step"], len(OLD_LADDER) - 1)]


def first_learned(p):
    """When the word was learned: as recorded, or, before its first check, an interval before the
    check. A later check or a lapse moves due, so an old record tells nothing then."""
    if p.get("learnedAt", 0):
        return p["learnedAt"]
    if p.get("ivl", 0) and p["step"] == 0 and p.get("lapses", 0) == 0:
        return max(0, p["due"] - p["ivl"] * DAY)
    return 0


def missed(p):
    """Don't know while recalling: only the first learning lowers ease."""
    p = dict(p)
    if p.get("ivl", 0) == 0 and ease(p) > EASE_LEARN_MIN:
        p["ease"] = ease(p) - EASE_MISS
    return p


def learned(p, now, long=False):
    """Third Know in recall, or a long press on a word not learned yet. A word relearned after a
    lapse keeps the date of the first time, known or not."""
    p = dict(p)
    i = p.get("ivl", 0)
    if i == 0:
        i = (LONG_IVL if long else FIRST_IVL) * ease(p) // EASE_START
        p["learnedAt"] = now
    p.update(ivl=i, step=0, due=now + i * DAY)
    return p


def passed(p, now):
    """Know on a learned word; before it is due nothing changes."""
    p = dict(p)
    if now < p["due"]:
        return p
    late = 0 if p["due"] == 0 else (now - p["due"]) // DAY
    i, e = ivl(p), ease(p)
    n = min(MAX_IVL, max(i + 1, (i + min(late // 2, i)) * e // 100))
    p.update(ivl=n, ease=min(EASE_MAX, e + EASE_PASS), step=p["step"] + 1, due=now + n * DAY,
             learnedAt=first_learned(p))
    return p


def failed(p):
    """Don't know on a learned word: one step back, two when it fails again right after
    relearning; never below a week."""
    p = dict(p)
    e = max(EASE_MIN, ease(p) - EASE_MISS)
    i = ivl(p)
    for _ in range(2 if p.get("lapses", 0) > 0 and p["step"] == 0 else 1):
        i = i * 100 // e
    p.update(ivl=max(MIN_RELEARN, i), ease=e, lapses=p.get("lapses", 0) + 1, step=0, due=0,
             learnedAt=first_learned(p))
    return p


EVENTS = {
    "miss": lambda p, now: missed(p),
    "learn": lambda p, now: learned(p, now),
    "long": lambda p, now: learned(p, now, long=True),
    "pass": passed,
    "fail": lambda p, now: failed(p),
}

# 2026-01-01 00:00 UTC, the clock of tests/learning-scenarios.json.
T0 = 1_767_225_600_000
H = 60 * 60 * 1000

# name, event, before, now
CASES = [
    ("a miss on a new word lowers ease", "miss", {"step": 0, "due": 0}, T0),
    ("a second miss", "miss", {"step": 0, "due": 0, "ease": 280}, T0),
    ("misses of the first learning stop at 240", "miss", {"step": 0, "due": 0, "ease": 240}, T0),
    ("a miss while relearning changes nothing", "miss", {"step": 0, "due": 0, "ivl": 7, "ease": 280, "lapses": 1}, T0),
    ("a word learned without misses comes back in a week", "learn", {"step": 0, "due": 0}, T0),
    ("one miss: 6 days", "learn", {"step": 0, "due": 0, "ease": 280}, T0),
    ("three misses: 5 days", "learn", {"step": 0, "due": 0, "ease": 240}, T0),
    ("a word relearned after a lapse keeps the interval the lapse gave", "learn",
     {"step": 0, "due": 0, "ivl": 19, "ease": 250, "lapses": 1}, T0),
    ("an old record left in recall by a lapse learns as a new word", "learn", {"step": 0, "due": 0}, T0 + 5 * H),
    ("a long press on a new word: 3 weeks", "long", {"step": 0, "due": 0}, T0),
    ("a long press after two misses", "long", {"step": 0, "due": 0, "ease": 260}, T0),
    ("a long press while relearning keeps the lapse interval", "long",
     {"step": 0, "due": 0, "ivl": 12, "ease": 280, "lapses": 1}, T0),
    ("a check passed on time", "pass", {"step": 0, "due": T0, "ivl": 7}, T0),
    ("a day late: no bonus", "pass", {"step": 0, "due": T0, "ivl": 7}, T0 + DAY),
    ("1.9 days late counts as one day", "pass", {"step": 0, "due": T0, "ivl": 7}, T0 + DAY + 21 * H),
    ("two days late: one day of bonus", "pass", {"step": 0, "due": T0, "ivl": 7}, T0 + 2 * DAY),
    ("a month late: the bonus stops at the interval", "pass", {"step": 0, "due": T0, "ivl": 7}, T0 + 30 * DAY),
    ("half a year instead of a month", "pass", {"step": 1, "due": T0, "ivl": 21, "ease": 310}, T0 + 150 * DAY),
    ("the interval stops at a year", "pass", {"step": 3, "due": T0, "ivl": 208, "ease": 330}, T0 + 3 * DAY),
    ("a year stays a year and ease stops at 350", "pass", {"step": 6, "due": T0, "ivl": 365, "ease": 350}, T0 + 2 * 365 * DAY),
    ("low ease still grows the interval", "pass", {"step": 1, "due": T0, "ivl": 10, "ease": 150, "lapses": 4}, T0),
    ("the interval grows by a day at least", "pass", {"step": 1, "due": T0, "ivl": 1, "ease": 150}, T0),
    ("a Know before the check is due changes nothing", "pass",
     {"step": 1, "due": T0 + 10 * DAY, "ivl": 21, "ease": 310}, T0),
    ("a Know a moment before it is due changes nothing", "pass", {"step": 0, "due": T0, "ivl": 7}, T0 - 1),
    ("an old record: step 2 is 60 days", "pass", {"step": 2, "due": T0}, T0),
    ("an old record 200 days late", "pass", {"step": 0, "due": T0}, T0 + 200 * DAY),
    ("an old record past the ladder", "pass", {"step": 7, "due": T0}, T0),
    ("a word learned before checks had a date (due 0): no lateness", "pass", {"step": 0, "due": 0}, T0),
    ("the first lapse at a week: back to a week", "fail", {"step": 1, "due": T0, "ivl": 7, "ease": 310}, T0),
    ("a lapse at 65 days: one step back", "fail", {"step": 2, "due": T0, "ivl": 65, "ease": 320}, T0),
    ("a lapse at the first check after relearning: two steps back", "fail",
     {"step": 0, "due": T0, "ivl": 21, "ease": 300, "lapses": 1}, T0),
    ("a lapse at the first check after relearning from 200 days: two steps back", "fail",
     {"step": 0, "due": T0, "ivl": 200, "ease": 300, "lapses": 1}, T0),
    ("a lapse at the first check of a word never failed: one step back", "fail",
     {"step": 0, "due": T0, "ivl": 60, "ease": 300}, T0),
    ("an old lapse and later checks: one step back", "fail", {"step": 5, "due": T0, "ivl": 365, "ease": 340, "lapses": 1}, T0),
    ("two lapses in a row from 114", "fail", {"step": 0, "due": T0, "ivl": 114, "ease": 320, "lapses": 1}, T0),
    ("ease stops at 150", "fail", {"step": 1, "due": T0, "ivl": 100, "ease": 160, "lapses": 3}, T0),
    ("ease at 150 stays", "fail", {"step": 1, "due": T0, "ivl": 100, "ease": 150, "lapses": 4}, T0),
    ("an old record at step 2", "fail", {"step": 2, "due": T0}, T0),
    ("a word learned before checks had a date fails to a week", "fail", {"step": 0, "due": 0}, T0),
    ("a Don't know before the check is due is a lapse", "fail", {"step": 1, "due": T0 + 10 * DAY, "ivl": 21, "ease": 310}, T0),
    ("the first check of an old record saves the day the word was learned", "pass",
     {"step": 0, "due": T0, "ivl": 6, "ease": 280}, T0 + 3 * DAY),
    ("a failed first check saves the day the word was learned", "fail", {"step": 0, "due": T0, "ivl": 21}, T0),
    ("a Know before the check is due leaves the day to the due date", "pass", {"step": 0, "due": T0, "ivl": 7}, T0 - DAY),
    ("later checks keep the date", "pass", {"step": 1, "due": T0, "ivl": 21, "ease": 310, "learnedAt": T0 - 28 * DAY}, T0),
    ("a lapse keeps the date", "fail", {"step": 2, "due": T0, "ivl": 65, "ease": 320, "learnedAt": T0 - 93 * DAY}, T0),
    ("a word relearned keeps the date of the first time", "learn",
     {"step": 0, "due": 0, "ivl": 19, "ease": 250, "lapses": 1, "learnedAt": T0 - 40 * DAY}, T0),
    ("a check after relearning tells no date of an old record", "pass", {"step": 0, "due": T0, "ivl": 7, "ease": 280, "lapses": 1}, T0),
]

FIELDS = ("step", "due", "ivl", "ease", "lapses", "learnedAt")


def table():
    rows = []
    for name, ev, before, now in CASES:
        after = EVENTS[ev](before, now)
        rows.append({"name": name, "event": ev, "now": now, "before": before,
                     "after": {f: after.get(f, 0) for f in FIELDS}})
    return rows


def run(name, misses, events, long=False):
    """Checks of one word: the interval after each ("x" after a lapse) and the day it falls on."""
    now = 0
    p = {"step": 0, "due": 0}
    for _ in range(misses):
        p = missed(p)
    p = learned(p, now, long)
    ivls, days = [str(p["ivl"])], [p["due"] // DAY]
    for ev, late in events:
        now = p["due"] + late * DAY
        if ev == "pass":
            p = passed(p, now)
        else:
            p = failed(p)
            p = learned(p, now)
        ivls.append(("" if ev == "pass" else "x") + str(p["ivl"]))
        days.append(p["due"] // DAY)
    print(f"{name:44} {', '.join(ivls):28} days {days}")


if __name__ == "__main__":
    if sys.argv[1:] != ["--examples"]:
        print("[")
        print(",\n".join("  " + json.dumps(r, ensure_ascii=False) for r in table()))
        print("]")
        sys.exit()
    run("clean word, on time", 0, [("pass", 0)] * 4)
    run("long press", 0, [("pass", 0)] * 3, long=True)
    run("2 misses while learning", 2, [("pass", 0)] * 4)
    run("6 misses while learning (capped at 3)", 6, [("pass", 0)] * 4)
    run("lapse at the first check (MIN_RELEARN 7)", 0, [("fail", 0)] + [("pass", 0)] * 4)
    run("lapse at 65", 0, [("pass", 0), ("pass", 0), ("fail", 0), ("pass", 0), ("pass", 0)])
    run("old lapse, 5 checks, lapse at 365", 0, [("pass", 0), ("fail", 0)] + [("pass", 0)] * 5 + [("fail", 0), ("pass", 0)])
    run("lapse at 365 and right after", 0, [("pass", 0)] * 4 + [("fail", 0), ("fail", 0), ("pass", 0)])
    run("ivl 21 answered 150 days late", 0, [("pass", 0), ("pass", 150)])
    print("old step 0, 200 days late ->", passed({"step": 0, "due": DAY}, 201 * DAY)["ivl"])
    print("due 0 (v3), Know on the word screen ->", passed({"step": 0, "due": 0}, 100 * DAY)["ivl"])
    print("Know before due ->", passed({"step": 1, "due": 10 * DAY, "ivl": 21}, 5 * DAY))
