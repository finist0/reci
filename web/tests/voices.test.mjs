// The voice of an imported deck and what it says, by tests/speech-voices.json, which
// VoicesTest.kt and ReciCore's VoicesTests check too.
import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { pickVoice, spokenHeadword, tellsDeviceVoices } from "../v218/voices.js";

const fixture = JSON.parse(readFileSync(new URL("../../tests/speech-voices.json", import.meta.url)));

test("only an on-device voice of the language of the deck is picked", () => {
    for (const c of fixture.pick) {
        const picked = pickVoice(c.tag, c.voices.map(([name, lang, local]) => ({ name, lang, local })));
        assert.deepEqual(picked && [picked.voice.name, picked.latin], c.voice && [c.voice, c.latin], c.why);
    }
});

const android = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36";
const desktop = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36";
const iphone = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1";

test("a browser on Android does not tell the voices of the device, also as the desktop site", () => {
    const tells = (ua, ...voices) => tellsDeviceVoices(voices.map(([lang, voiceURI = lang]) => ({ lang, voiceURI })), ua);
    assert.equal(tells(android, ["de-DE"]), false);
    assert.equal(tells(desktop, ["de"], ["de_DE"]), false);
    assert.equal(tells(desktop, ["de-DE", "moz-tts:android:de_DE"]), false);
    assert.equal(tells(desktop, ["de"], ["de-DE", "urn:moz-tts:speechd:German?de"]), true);
    assert.equal(tells(iphone, ["de-DE"]), true);
});

test("only the headword text is said", () => {
    for (const [text, spoken] of fixture.spoken) assert.equal(spokenHeadword(text), spoken, JSON.stringify(text));
});
