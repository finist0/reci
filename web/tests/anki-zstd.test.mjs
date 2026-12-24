import { test } from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { readFileSync } from "node:fs";
import { unzstd } from "../v218/anki/anki-zstd.js";

const fixture = name => readFileSync(new URL("../../tests/anki/zstd/" + name, import.meta.url));
for (const row of JSON.parse(fixture("expected.json"))) test(row.file, async () => {
    const result = unzstd(fixture(row.file), 128 * 1024 * 1024);
    if (row.error) await assert.rejects(result, { name: "AnkiError", code: row.error });
    else {
        const decoded = Buffer.from(await result);
        assert.deepEqual(decoded, fixture(row.input));
        assert.equal(createHash("sha256").update(decoded).digest("hex"), row.sha256);
    }
});
