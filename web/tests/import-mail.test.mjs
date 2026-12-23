import {test} from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {draft,errorCode,mailto,offered} from "../v217/import-mail.js";
import {readAnki} from "../v217/anki/anki-reader.js";

const root = new URL("../../tests/anki/",import.meta.url);
const shared = JSON.parse(readFileSync(new URL("import-mail.json",root)));
const sqlite = {wasmBinary:readFileSync(new URL("../v217/vendor/anki/sql-wasm-browser.wasm",import.meta.url))};

for (const {name,report,body,url} of shared.cases) test("import mail: " + name,() => {
    assert.equal(draft(report),body);
    assert.equal(mailto(body),url);
    assert.ok(url.length <= 2000);
    assert.doesNotThrow(() => decodeURIComponent(url));
});

test("a lone surrogate in a field name does not stop the draft",() => {
    const text = draft({name:"a.apkg",step:"read",error:"limit",app:"1",system:"web",facts:{types:[["a\ud800b"]]}});
    assert.match(text,/fields \(1\): a\ufffdb/);
    assert.match(mailto(text),/a%EF%BF%BDb/);
});

test("the mail is offered for a failure of the deck only",() => {
    for (const row of shared.offered) assert.equal(offered(row.step,row.error),row.offered,row.step + " " + row.error);
});

test("an error we did not raise is told by its class",() => {
    assert.equal(errorCode(Error("invalidArchive")),"invalidArchive");
    assert.equal(errorCode(new SyntaxError("Unexpected token 'п', \"привет\" is not valid JSON")),"SyntaxError");
    assert.equal(errorCode(new DOMException("full","QuotaExceededError")),"quota");
});

test("a failed reader leaves what it learned of the file",async () => {
    const options = {"modern.apkg":{limits:{notes:1}},"pair.tsv":{header:true}};
    for (const [name,{error,...known}] of Object.entries(shared.read)) {
        const facts = {};
        const got = await readAnki(name,readFileSync(new URL(name,root)),{sqlite,...options[name],facts}).then(() => undefined,e => e.code);
        facts.types?.sort();
        assert.deepEqual([got,facts],[error,known],name);
    }
});
