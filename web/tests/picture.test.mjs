// The size a picture for a message is scaled to (v225/picture.js), the same as data/Picture.kt.
// Usage: node --test web/tests/picture.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { fit, MAX_SIDE } from "../v225/picture.js";

test("a picture is scaled to its longer side, keeping its shape", () => {
    assert.equal(MAX_SIDE, 1600);
    assert.deepEqual(fit(1440, 2133), [1080, 1600]);
    assert.deepEqual(fit(3200, 1800), [1600, 900]);
    assert.deepEqual(fit(800, 600), [800, 600]);
    assert.deepEqual(fit(40000, 10), [1600, 1]);
});
