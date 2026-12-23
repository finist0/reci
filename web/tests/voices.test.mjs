// The voice of an imported deck and what it says, by tests/speech-voices.json, which
// VoicesTest.kt and ReciCore's VoicesTests check too.
import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { pickVoice, spokenHeadword } from "../v216/voices.js";

const fixture = JSON.parse(readFileSync(new URL("../../tests/speech-voices.json", import.meta.url)));

test("only an on-device voice of the language of the deck is picked", () => {
    for (const c of fixture.pick) {
        const picked = pickVoice(c.tag, c.voices.map(([name, lang, local]) => ({ name, lang, local })));
        assert.deepEqual(picked && [picked.voice.name, picked.latin], c.voice && [c.voice, c.latin], c.why);
    }
});

test("only the headword text is said", () => {
    for (const [text, spoken] of fixture.spoken) assert.equal(spokenHeadword(text), spoken, JSON.stringify(text));
});
