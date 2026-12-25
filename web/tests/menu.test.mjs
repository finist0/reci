// How far the page goes up for an open choice, and what a letter finds in it (v224/menu.js).

import { test } from "node:test";
import assert from "node:assert/strict";
import { lift, startsWith } from "../v224/menu.js";

const page = { top: 60, bottom: 560 };

test("a box with room under it leaves the page where it is", () => {
    assert.equal(lift({ top: 100, bottom: 560 }, page), 0);
});

test("the page goes up by what the box lacks", () => {
    assert.equal(lift({ top: 500, bottom: 640 }, page), 80);
});

test("a box longer than the page takes its first line to the top and no further", () => {
    assert.equal(lift({ top: 500, bottom: 1500 }, page), 440);
});

test("a first line already at the top stays there", () => {
    assert.equal(lift({ top: 50, bottom: 1500 }, page), 0);
});

test("a letter finds the next entry that starts with it, round the end, in any case", () => {
    const names = ["Русский", "Српски", "English", "Румынский"];
    assert.equal(startsWith(names, "р", 1), 3);
    assert.equal(startsWith(names, "р", 4), 0);
    assert.equal(startsWith(names, "рум", 0), 3);
    assert.equal(startsWith(names, "я", 0), null);
});
