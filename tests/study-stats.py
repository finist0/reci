#!/usr/bin/env python3
"""The numbers of the screen «Мой прогресс» for the tests of all ports.

The model below is the reference: StudyStats.kt, StudyStats.swift and web/v223/study-stats.js must
give every case of tests/study-stats.json. After a change to the model:

    python3 -I tests/study-stats.py > tests/study-stats.json

A case has the time zone of the device, the time now and the words of the deck: "pos" for an
article, "chosen" when the word is in a section learned now, "p" the fields of its record that
are not 0. The states are those of a progress file: 0 new, 1 don't know, 2 unsure, 3 known.

"days" is what the pictures show, with days as numbers from 1 January 1970: "learned" the words by
day for 7 and 30 days and by month for 12, the last one now; "row" the days in a row, "atLeast" when
it starts before the journal; "last" the last day with cards; "monday" the first of the five weeks,
"on" the days marked in them, "note" when they start before the journal. "studyDays" and
"studyDaysFrom" of a case are the journal and its first day; without them there is none.
"""
import json
from datetime import date, datetime
from zoneinfo import ZoneInfo

DAY = 24 * 60 * 60 * 1000
OLD_LADDER = [7, 21, 60, 180, 365]
KNOWN, LEARNED = 3, 3
# A word known well: its checks are three weeks apart or more.
STRONG = 21
# The first check of a word comes five days after it was learned at the soonest, so the words
# learned within this many days are all known, today included.
RECENT = 5
HARD = 3


def summary(words, now, zone, reviews):
    def day(ms):
        d = datetime.fromtimestamp(ms / 1000, ZoneInfo(zone)).date()
        return (d - date(1970, 1, 1)).days

    today = day(now)
    out = dict(known=0, strong=0, working=0, fresh=0, unknown=0, recent=0, earlier=0, undated=0)
    due = dict(now=0, days=[0] * 7, month=0)
    hard = []
    for w in words:
        if w.get("pos") in ("compare", "note"):
            continue
        p = w["p"]
        get = lambda k: p.get(k, 0)
        if get("state") == KNOWN:
            out["known"] += 1
            ivl = get("ivl") or OLD_LADDER[min(get("step"), 4)]
            out["strong"] += ivl >= STRONG
            learned = get("learnedAt")
            if not learned and get("ivl") and not get("step") and not get("lapses"):
                learned = max(0, get("due") - get("ivl") * DAY)
            ago = today - day(learned)
            if not learned or ago < 0:
                out["undated"] += 1
            else:
                out["recent" if ago < RECENT else "earlier"] += 1
        else:
            out["working" if get("phase") or get("state") else "fresh"] += 1
            out["unknown"] += get("state") in (1, 2)
        if get("lapses") >= HARD:
            hard.append(w["key"])
        if w.get("chosen", True) and get("phase") == LEARNED and get("due") > 0:
            ahead = day(p["due"]) - today
            if p["due"] <= now:
                due["now"] += 1
            elif ahead < 7:
                due["days"][ahead] += 1
            due["month"] += p["due"] <= now or ahead < 30
    lapses = {w["key"]: w["p"].get("lapses", 0) for w in words}
    out["hard"] = sorted(hard, key=lambda k: -lapses[k])
    # Monday is 0.
    out["weekday"] = (today + 3) % 7
    out["reviews"] = due if reviews else None
    return out


def history(words, now, zone, journal, since):
    def date_of(ms):
        return datetime.fromtimestamp(ms / 1000, ZoneInfo(zone)).date()

    number = lambda d: (d - date(1970, 1, 1)).days
    today, this = number(date_of(now)), date_of(now)
    # Without a journal the records alone tell the days.
    since = today + 1 if since is None else since
    learned, days = [[0] * 7, [0] * 30, [0] * 12], {d for d in journal if since <= d <= today}
    for w in words:
        p, article = w["p"], w.get("pos") in ("compare", "note")
        get = lambda k: p.get(k, 0)
        first = 0 if article else get("learnedAt")
        if not article and not first and get("ivl") and not get("step") and not get("lapses"):
            first = max(0, get("due") - get("ivl") * DAY)
        days |= {number(date_of(ms)) for ms in (get("last"), first) if ms > 0 and number(date_of(ms)) < since}
        if not first or get("state") != KNOWN or number(date_of(first)) > today:
            continue
        d = date_of(first)
        for counts, back in zip(learned, [today - number(d)] * 2 + [(this.year - d.year) * 12 + this.month - d.month]):
            if back < len(counts):
                counts[-1 - back] += 1
    row, end = 0, today if today in days else today - 1
    while end - row in days:
        row += 1
    monday = today - (today + 3) % 7 - 28
    return dict(learned=learned, row=row, atLeast=row > 0 and end - row + 1 < since, last=max(days, default=None),
                monday=monday, on=sorted(d for d in days if d >= monday), note=monday < since)


def at(zone, text):
    return int(datetime.fromisoformat(text).replace(tzinfo=ZoneInfo(zone)).timestamp() * 1000)


def learned(when, ivl=7, **more):
    """A word not checked yet, as 2.17 saved it: no learnedAt."""
    return dict(state=3, phase=3, ivl=ivl, due=when + ivl * DAY, **more)


def cases():
    z = "Europe/Belgrade"
    now = at(z, "2026-12-24T18:00")
    ago = lambda n: now - n * DAY

    yield "nothing learned yet", z, now, True, {"а": {}, "б": {}}
    yield "words by how far they are", z, now, True, {
        "new": {}, "shown but not answered": dict(seen=1), "shown": dict(phase=1, seen=1),
        "forgotten new": dict(phase=1, state=1), "recalled": dict(phase=2, streak=2),
        "unsure of an old version": dict(state=2), "known": learned(ago(1)),
        "known well": dict(state=3, phase=3, ivl=65, step=2, due=now + 40 * DAY, learnedAt=ago(90))}
    yield "hidden articles are not known words", z, now, True, {
        "compare": ("compare", dict(state=3, phase=3)), "note": ("note", dict(state=3, phase=3)),
        "note left": ("note", dict(seen=3)), "phrase": ("phrase", learned(ago(2))), "word": {}}
    yield "known well starts at three weeks, by the old ladder too", z, now, True, {
        "20": dict(state=3, phase=3, ivl=20, step=1, due=now + DAY), "21": dict(state=3, phase=3, ivl=21, step=1, due=now + DAY),
        "old 0": dict(state=3, phase=3, due=now + DAY), "old 1": dict(state=3, phase=3, step=1, due=now + DAY),
        "old 9": dict(state=3, phase=3, step=9, due=now + DAY)}
    yield "checks turned off: no forecast, the rest stays", z, now, False, {"а": learned(ago(8)), "б": learned(ago(1))}
    yield "the forecast counts the words of the sections learned", z, now, True, {
        "chosen": learned(ago(8)), "left out": (None, learned(ago(8)), False),
        "left out later": (None, learned(ago(5)), False), "later": learned(ago(5))}
    yield "a word without a date of its check is not in the forecast", z, now, True, {
        "old": dict(state=3, phase=3), "forgotten": dict(state=1, phase=2, ivl=7, ease=280, lapses=1)}
    yield "the forecast by day, up to thirty days with today", z, now, True, {
        "just now": dict(state=3, phase=3, ivl=9, step=1, due=now),
        "a moment later": dict(state=3, phase=3, ivl=9, step=1, due=now + 1),
        "last moment of today": dict(state=3, phase=3, ivl=9, step=1, due=at(z, "2026-12-24T23:59:59")),
        "midnight": dict(state=3, phase=3, ivl=9, step=1, due=at(z, "2026-12-25T00:00")),
        "day 6": dict(state=3, phase=3, ivl=9, step=1, due=at(z, "2026-12-30T23:59")),
        "day 7": dict(state=3, phase=3, ivl=9, step=1, due=at(z, "2026-12-31T00:00")),
        "day 29": dict(state=3, phase=3, ivl=30, step=1, due=at(z, "2027-01-22T23:59")),
        "day 30": dict(state=3, phase=3, ivl=30, step=1, due=at(z, "2027-01-23T00:00"))}
    yield "learned within five days, today and its first moment included", z, now, True, {
        "today": learned(ago(0)), "held": learned(ago(0), 21), "in the morning": learned(at(z, "2026-12-20T00:00"), 5),
        "the evening before": learned(at(z, "2026-12-19T23:59"), 7)}
    yield "a date saved is taken as it is", z, now, True, {
        "recent": dict(state=3, phase=3, ivl=7, ease=280, lapses=1, due=now + 5 * DAY, learnedAt=ago(2)),
        "relearned today": dict(state=3, phase=3, ivl=7, ease=280, lapses=1, due=now + 7 * DAY, learnedAt=ago(40)),
        "checked": dict(state=3, phase=3, ivl=21, step=1, due=now + 9 * DAY, learnedAt=ago(20))}
    yield "a day not known is told as such", z, now, True, {
        "checked before": dict(state=3, phase=3, ivl=21, step=1, due=now + 9 * DAY),
        "relearned before": dict(state=3, phase=3, ivl=7, lapses=1, due=now + 7 * DAY),
        "no schedule": dict(state=3, phase=3, due=now + 6 * DAY),
        "clock set back since": dict(state=3, phase=3, ivl=7, due=now + 9 * DAY)}
    yield "a word being learned again is not known, whatever its date", z, now, True, {
        "again": dict(state=1, phase=2, ivl=7, lapses=1, learnedAt=ago(1))}
    yield "hard words from three lapses, the most lapses first, then as in the deck", z, now, True, {
        "two": dict(state=3, phase=3, ivl=7, lapses=2, due=now + DAY), "three": dict(state=3, phase=3, ivl=7, lapses=3, due=now + DAY),
        "five": dict(state=1, phase=2, ivl=7, lapses=5), "three too": dict(state=1, phase=2, ivl=7, lapses=3)}

    words = {"a": learned(at("UTC", "2026-12-19T23:30")), "b": learned(at("UTC", "2026-12-24T12:00"), 1)}
    for zone in ("UTC", "Pacific/Kiritimati", "Pacific/Pago_Pago", "Asia/Kolkata"):
        yield "the same moments by the days of " + zone, zone, at("UTC", "2026-12-24T12:30"), True, words
    for moment in ("2026-12-24T23:59:59", "2026-12-25T00:00"):
        yield "the day changes at " + moment, z, at(z, moment), True, {
            "a": learned(at(z, "2026-12-20T12:00")), "b": dict(state=3, phase=3, ivl=9, step=1, due=at(z, "2026-12-25T10:00"))}
    # The night the clocks go forward has 23 hours, the one they go back 25.
    yield "a short day", z, at(z, "2027-03-27T23:30"), True, {
        "next": dict(state=3, phase=3, ivl=9, step=1, due=at(z, "2027-03-28T23:45")),
        "after": dict(state=3, phase=3, ivl=9, step=1, due=at(z, "2027-03-29T00:15"))}
    yield "a long day", z, at(z, "2026-10-25T23:30"), True, {
        "first": learned(at(z, "2026-10-21T00:30"), 5), "before": learned(at(z, "2026-10-20T23:45"), 6),
        "next": dict(state=3, phase=3, ivl=9, step=1, due=at(z, "2026-10-26T23:45"))}

    # Thursday 24 December 2026 is day 20811.
    shown = lambda *back: {f"shown {n}": dict(phase=1, seen=1, last=ago(n)) for n in back}
    today = 20811
    yield "days: no journal, the records tell the least there was", z, now, True, shown(0, 1, 2, 4)
    yield "days: today not over yet does not break the row", z, now, True, shown(1, 2)
    yield "days: a whole day missed breaks it", z, now, True, shown(2, 3)
    yield "days: an article shown counts, one hidden is no word learned", z, now, True, {
        "note": ("note", dict(state=3, phase=3, last=now)), "word": learned(ago(1))}
    yield "days: a showing to come does not count", z, now, True, shown(-1, -2)
    yield "days: the journal alone from its first day on", z, now, True, shown(0, 1, 2, 3), [today - 2, today], today - 2
    yield "days: the row goes on from the journal into the records", z, now, True, shown(3, 4), [today - 2, today - 1, today], today - 2
    yield "days: a row that starts with the journal is exact", z, now, True, shown(4), [today - 2, today - 1, today], today - 2
    yield "days: the first answer today, cards shown before", z, now, True, shown(0, 1), [today], today
    yield "days: the five weeks start with the journal", z, now, True, shown(40), [today - 31, today], today - 31
    yield "days: the journal starts a day after the five weeks", z, now, True, shown(40), [today - 30, today], today - 30
    yield "days: a journal of an old day, nothing since", z, now, True, {}, [today - 50], today - 50
    yield "days: days to come in the journal do not count", z, now, True, {}, [today, today + 1], today
    yield "days: words by day and by month, a forgotten one leaves its bar", z, now, True, {
        **{str(n): learned(ago(n)) for n in (0, 1, 6, 7, 29, 30)}, "a year ago": learned(at(z, "2026-01-01T00:00")),
        "too old": learned(at(z, "2025-12-31T23:59")), "forgotten": dict(state=1, phase=2, ivl=7, lapses=1, learnedAt=ago(1)),
        "again": dict(state=3, phase=3, ivl=7, lapses=1, due=now + 7 * DAY, learnedAt=ago(1)), "to come": learned(ago(-1))}
    yield "days: the first minute of a day in another zone", "Pacific/Kiritimati", at("Pacific/Kiritimati", "2026-12-25T00:01"), True, {
        "a": dict(phase=1, last=at("Pacific/Kiritimati", "2026-12-24T23:59"))}, [today + 1], today + 1
    yield "days: over the night of 25 hours", z, at(z, "2026-10-26T00:10"), True, {
        "a": learned(at(z, "2026-10-25T00:10")), "b": learned(at(z, "2026-10-24T23:50"))}


def rows():
    for name, zone, now, reviews, words, *kept in cases():
        journal, since = kept or ([], None)
        ws = []
        for key, w in words.items():
            pos, p, chosen = (w + (True,))[:3] if isinstance(w, tuple) else (None, w, True)
            ws.append({"key": key, **({"pos": pos} if pos else {}), **({} if chosen else {"chosen": False}), "p": p})
        yield {"name": name, "zone": zone, "now": now, "reviewKnown": reviews, "words": ws,
               **({"studyDays": journal, "studyDaysFrom": since} if kept else {}),
               "expect": summary(ws, now, zone, reviews), "days": history(ws, now, zone, journal, since)}


if __name__ == "__main__":
    print("[")
    print(",\n".join("  " + json.dumps(r, ensure_ascii=False) for r in rows()))
    print("]")
