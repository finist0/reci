#!/usr/bin/env python3
"""The numbers of the screen «Мой прогресс» for the tests of all ports.

The model below is the reference: StudyStats.kt, StudyStats.swift and web/v224/study-stats.js must
give every case of tests/study-stats.json. After a change to the model:

    python3 -I tests/study-stats.py > tests/study-stats.json

A case has the time zone of the device, the time now and the words of the deck: "pos" for an
article, "chosen" when the word is in a section learned now, "p" the fields of its record that
are not 0. The states are those of a progress file: 0 new, 1 don't know, 2 unsure, 3 known.

"days" is what the pictures show, with days as numbers from 1 January 1970: "learned" the words by
day for 7 and 30 days and by month for 12, the last one now; "row" the days in a row, "atLeast" when
the days before it may be missing; "last" the last day with cards; "monday" the first of the five weeks,
"on" the days marked in them, "note" when days in them may be missing. "studyDays" and
"studyDaysFrom" of a case are the journal: up to the day studyDaysFrom it was taken from the records
and may lack days, 0 when it is whole. Without them there is none.

    python3 -I tests/study-stats.py journal > tests/study-journal.json

How the journal is written. "writing": the journal before (null: none), the words with their records,
which stay as they are, the times of the answers and the journal after them. "others": the records
of the other languages and of all own decks, null when those cannot be read. "backups": the two keys
of a backup of Serbian, or of a saved state, and whether they are well formed; a backup is refused
otherwise, a saved state has no journal then.
"""
import json
import sys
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


def date_of(ms, zone):
    return datetime.fromtimestamp(ms / 1000, ZoneInfo(zone)).date()


def number(d):
    return (d - date(1970, 1, 1)).days


def first_learned(w):
    get = lambda k: w["p"].get(k, 0)
    if w.get("pos") in ("compare", "note"):
        return 0
    if not get("learnedAt") and get("ivl") and not get("step") and not get("lapses"):
        return max(0, get("due") - get("ivl") * DAY)
    return get("learnedAt")


def told(words, zone):
    """The days the records tell."""
    return {number(date_of(ms, zone)) for w in words for ms in (w["p"].get("last", 0), first_learned(w)) if ms > 0}


def begun(p, zone, d):
    """Whether a record tells of study before this answer: more than one first look on this day.

    A word put in turn to be learned has phase 1 before it is shown. A star is no study."""
    get = lambda k: p.get(k, 0)
    return get("state") != 0 or get("phase") > 1 or get("seen") > 1 or (get("last") > 0 and number(date_of(get("last"), zone)) != d)


def answered(journal, words, zone, now, others=()):
    d = number(date_of(now, zone))
    if journal is None:
        days = {x for x in told(words, zone) if x < d}
        since = d if days or others is None or any(begun(p, zone, d) for p in [*(w["p"] for w in words), *others]) else 0
    else:
        days, since = {x for x in journal[0] if x <= d}, min(journal[1], d)
    return sorted(days | {d}), since


def history(words, now, zone, journal):
    today, this = number(date_of(now, zone)), date_of(now, zone)
    days = {d for d in (journal[0] if journal else told(words, zone)) if d <= today}
    # Without a journal any day may be missing.
    since = journal[1] if journal else today
    learned = [[0] * 7, [0] * 30, [0] * 12]
    for w in words:
        get, first = lambda k: w["p"].get(k, 0), first_learned(w)
        if not first or get("state") != KNOWN or number(date_of(first, zone)) > today:
            continue
        d = date_of(first, zone)
        for counts, back in zip(learned, [today - number(d)] * 2 + [(this.year - d.year) * 12 + this.month - d.month]):
            if back < len(counts):
                counts[-1 - back] += 1
    row, end = 0, today if today in days else today - 1
    while end - row in days:
        row += 1
    monday = today - (today + 3) % 7 - 28
    return dict(learned=learned, row=row, atLeast=row > 0 and end - row + 1 <= since, last=max(days, default=None),
                monday=monday, on=sorted(d for d in days if d >= monday), note=monday <= since)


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
    yield "days: a whole journal alone, the records are not asked", z, now, True, shown(0, 1, 2, 3), ([today - 2, today], 0)
    yield "days: a whole journal is exact and has no note", z, now, True, {}, ([today - 2, today - 1, today], 0)
    yield "days: a row that reaches back into the days from the records", z, now, True, {}, ([today - 4, today - 3, today - 2, today - 1, today], today - 1)
    yield "days: a row from the first day of the journal may be longer", z, now, True, {}, ([today - 5, today - 2, today - 1, today], today - 2)
    yield "days: a row that starts later is exact", z, now, True, shown(1, 2, 3), ([today - 5, today - 3, today - 1, today], today - 3)
    yield "days: the note while the five weeks start on the first day", z, now, True, {}, ([today - 31, today], today - 31)
    yield "days: no note once they start after it", z, now, True, {}, ([today - 32, today], today - 32)
    yield "days: a journal of an old day, nothing since", z, now, True, {}, ([today - 50], 0)
    yield "days: days to come in the journal do not count", z, now, True, {}, ([today, today + 1], 0)
    yield "days: words by day and by month, a forgotten one leaves its bar", z, now, True, {
        **{str(n): learned(ago(n)) for n in (0, 1, 6, 7, 29, 30)}, "a year ago": learned(at(z, "2026-01-01T00:00")),
        "too old": learned(at(z, "2025-12-31T23:59")), "forgotten": dict(state=1, phase=2, ivl=7, lapses=1, learnedAt=ago(1)),
        "again": dict(state=3, phase=3, ivl=7, lapses=1, due=now + 7 * DAY, learnedAt=ago(1)), "to come": learned(ago(-1))}
    yield "days: the first minute of a day in another zone", "Pacific/Kiritimati", at("Pacific/Kiritimati", "2026-12-25T00:01"), True, {
        "a": dict(phase=1, last=at("Pacific/Kiritimati", "2026-12-24T23:59"))}
    yield "days: over the night of 25 hours", z, at(z, "2026-10-26T00:10"), True, {
        "a": learned(at(z, "2026-10-25T00:10")), "b": learned(at(z, "2026-10-24T23:50"))}


def listed(words):
    ws = []
    for key, w in words.items():
        pos, p, chosen = (w + (True,))[:3] if isinstance(w, tuple) else (None, w, True)
        ws.append({"key": key, **({"pos": pos} if pos else {}), **({} if chosen else {"chosen": False}), "p": p})
    return ws


def writing():
    z, today = "Europe/Belgrade", 20811
    now = at(z, "2026-12-24T18:00")
    ago = lambda n: now - n * DAY
    shown = lambda *back: {f"shown {n}": dict(phase=1, seen=1, last=ago(n)) for n in back}
    yield "a new learner: the journal is whole", z, None, {}, [now]
    yield "only cards of today before: whole too", z, None, shown(0), [now]
    yield "words put in turn and not shown yet: whole too", z, None, {"in turn": dict(phase=1)}, [now]
    yield "a star is no study", z, None, {"star": dict(fav=True), "new star": dict(favs={"ru": True})}, [now]
    yield "a word answered today before there was a journal", z, None, {"a": dict(state=1, phase=1, seen=1, last=now)}, [now, ago(-1)]
    yield "a word on its way, answered today", z, None, {"a": dict(phase=2, seen=1, last=now)}, [now]
    yield "a card shown again today has lost its first day", z, None, {"a": dict(phase=1, seen=2, last=now)}, [now]
    yield "a hidden article without a day", z, None, {"note": ("note", dict(state=3, phase=3))}, [now]
    yield "only a day to come", z, None, shown(-2), [now]
    yield "progress in another language: its days stay there", z, None, {}, [now, ago(-1)], [learned(ago(5))]
    yield "another language only looked at today: whole", z, None, shown(0), [now], [dict(phase=1, seen=1, last=now), dict(phase=1)]
    yield "another language looked at the day before", z, None, {}, [now], [dict(phase=1, seen=1, last=ago(1))]
    yield "own decks that cannot be read", z, None, {}, [now], None
    yield "a whole journal stays whole beside another language", z, ([today - 1], 0), {}, [now], [learned(ago(5))]
    yield "the days the records tell are taken once", z, None, {**shown(1, 5), "learned": learned(ago(3)), "note": ("note", dict(state=3, phase=3, last=ago(8)))}, [now, ago(-1)]
    yield "records of days to come are left out", z, None, shown(-2, 1), [now]
    yield "a second answer of the day changes nothing", z, None, {}, [now, now + 60000]
    yield "days without an answer stay out", z, None, {}, [now, ago(-1), ago(-4)]
    yield "a journal there: the records are not asked", z, ([today - 3], 0), shown(1, 2), [now]
    yield "the clock ran ahead at the first answer", z, None, shown(1), [ago(-400), now, ago(-1)]
    yield "the clock ran ahead later", z, ([today - 1], 0), {}, [ago(-3), now]
    yield "the clock set back a day", z, ([today - 4, today], today), {}, [ago(1)]
    yield "a day put in before the last one", z, ([today - 4, today - 1], today - 4), {}, [now]
    yield "just before and just after midnight", z, None, {}, [at(z, "2026-12-24T23:59:59"), at(z, "2026-12-25T00:00")]
    yield "the day of the device, not of UTC", "Pacific/Kiritimati", None, {}, [at("UTC", "2026-12-24T12:30")]


def backups():
    pair = lambda days, since, tag="sr": {"studyDays": {tag: days}, "studyDaysFrom": {tag: since}}
    yield "whole", pair([20811], 0), True
    yield "first day after the days of the records", pair([20801, 20811], 20811), True
    yield "a first day that is none of the days", pair([5], 6), True
    yield "no journal", {}, True
    yield "not in order", pair([6, 5], 0), False
    yield "a day twice", pair([5, 5], 0), False
    yield "a part of a day", pair([5.5], 0), False
    yield "below zero", pair([-1], 0), False
    yield "a text", pair(["5"], 0), False
    yield "no days", pair([], 0), False
    yield "a number for the list", pair(5, 0), False
    yield "a first day below zero", pair([5], -1), False
    yield "a first day that is a text", pair([5], "0"), False
    yield "no first day", {"studyDays": {"sr": [5]}}, False
    yield "no list", {"studyDaysFrom": {"sr": 5}}, False
    yield "two languages", {"studyDays": {"sr": [5], "ru": [5]}, "studyDaysFrom": {"sr": 0, "ru": 0}}, False
    yield "the keys tell two languages", {"studyDays": {"sr": [5]}, "studyDaysFrom": {"ru": 0}}, False
    yield "no language", {"studyDays": {}, "studyDaysFrom": {}}, False
    yield "null", {"studyDays": None, "studyDaysFrom": None}, False


def steps():
    form = lambda j: j and {"studyDays": j[0], "studyDaysFrom": j[1]}
    for name, zone, before, words, answers, *more in writing():
        ws, after, others = listed(words), before, more[0] if more else []
        for now in answers:
            after = answered(after, ws, zone, now, others)
        yield {"name": name, "zone": zone, "before": form(before), "words": ws, "others": others, "answers": answers, "after": form(after)}


def rows():
    for name, zone, now, reviews, words, *kept in cases():
        journal, ws = kept[0] if kept else None, listed(words)
        yield {"name": name, "zone": zone, "now": now, "reviewKnown": reviews, "words": ws,
               **(dict(zip(("studyDays", "studyDaysFrom"), journal)) if journal else {}),
               "expect": summary(ws, now, zone, reviews), "days": history(ws, now, zone, journal)}


if __name__ == "__main__":
    lines = lambda items: ",\n".join("  " + json.dumps(r, ensure_ascii=False) for r in items)
    if sys.argv[1:] == ["journal"]:
        good = ({"name": n, "file": f, "valid": v} for n, f, v in backups())
        print('{"writing": [\n' + lines(steps()) + '\n],\n"backups": [\n' + lines(good) + "\n]}")
    else:
        print("[\n" + lines(rows()) + "\n]")
