// The way back through the views of a dialog, over a history that behaves as that of a browser: go()
// comes later, and an entry added cuts off those ahead.

import { test } from "node:test";
import assert from "node:assert/strict";
import { steps } from "../v225/dialog-steps.js";

function browser(depth) {
    const entries = Array.from({ length: depth }, (_, i) => ({ depth: i + 1 }));
    let at = depth - 1, busy = 0;
    const win = new EventTarget();
    win.history = {
        get state() { return entries[at]; },
        pushState(state) { entries.splice(++at, Infinity, state); },
        go(n) {
            busy++;
            setImmediate(() => {
                busy--;
                if (!entries[at + n]) return;
                at += n;
                win.dispatchEvent(Object.assign(new Event("popstate"), { state: entries[at] }));
            });
        },
    };
    const calm = async () => { do await new Promise(setImmediate); while (busy); };
    const later = async run => {
        busy++;
        await new Promise(setImmediate);
        busy--;
        run();
    };
    return { win, calm, later, depth: () => entries[at].depth, press: async n => { win.history.go(n); await calm(); } };
}

// A dialog whose views are 1, 2, 3 ... deep; `slow` as a step that takes its time.
function dialog(b, { slow = false } = {}) {
    const seen = { view: 0, closed: null };
    const way = steps(b.win, () => {
        const step = () => {
            if (seen.stay) return;
            seen.view--;
            if (seen.view) way.show(seen.view);
            else seen.closed = way.end();
        };
        return slow ? b.later(step) : step();
    });
    seen.open = n => { seen.view = n; way.show(n); };
    return [seen, way];
}

for (const slow of [false, true]) test(`every Back of the browser is one step, and the last one closes the dialog${slow ? ", also when a step takes its time" : ""}`, async () => {
    const b = browser(2), [seen] = dialog(b, { slow });
    for (const n of [1, 2, 3, 4]) seen.open(n);
    assert.equal(b.depth(), 6);
    for (const n of [3, 2, 1]) {
        await b.press(-1);
        assert.deepEqual([seen.view, b.depth()], [n, 2 + n]);
    }
    await b.press(-1);
    await seen.closed;
    assert.deepEqual([seen.view, b.depth()], [0, 2], "the screen under the dialog");
});

test("a button that goes back takes the browser with it, and the dialog closed from any depth leaves the screen under it", async () => {
    const b = browser(3), [seen, way] = dialog(b);
    for (const n of [1, 2, 3]) seen.open(n);
    seen.open(1);
    await b.calm();
    assert.equal(b.depth(), 4);
    seen.open(2);
    await b.calm();
    seen.open(3);
    // Another step before the browser has moved.
    seen.open(2);
    seen.open(1);
    await b.calm();
    assert.equal(b.depth(), 4);
    seen.open(3);
    await b.calm();
    await way.end();
    assert.equal(b.depth(), 3);
    await b.press(-1);
    assert.deepEqual([seen.view, b.depth()], [3, 2], "the dialog is no longer asked");
});

test("a view that comes after the dialog was closed adds no entry", async () => {
    const b = browser(2), [, way] = dialog(b);
    way.show(1);
    way.show(2);
    const closed = way.end();
    way.show(3);
    await closed;
    way.show(3);
    await b.calm();
    assert.equal(b.depth(), 2);
});

test("a view that stays keeps its place in the history", async () => {
    const b = browser(1), [seen] = dialog(b);
    seen.open(1);
    seen.open(2);
    seen.stay = true;
    for (const n of [-1, -1, -2]) {
        await b.press(n);
        assert.deepEqual([seen.view, b.depth()], [2, 3]);
    }
    seen.stay = false;
    await b.press(-1);
    assert.deepEqual([seen.view, b.depth()], [1, 2]);
    await b.press(1);
    assert.deepEqual([seen.view, b.depth()], [1, 2], "Forward opens nothing");
});
