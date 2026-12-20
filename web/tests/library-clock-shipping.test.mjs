import {test} from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";

test("shipping scheduling still advances past the exchange counter limit",async () => {
    const {failed,passed} = await import("../js/schedule.js");
    assert.equal(failed({lapses:2147483647,step:0,ivl:7}).lapses,2147483648);
    assert.equal(passed({due:0,step:2147483647,ivl:7},0).step,2147483648);
    const disk = new Map([["reci.prefs",JSON.stringify({deck:"sr-ru",uiLang:"ru"})]]);
    globalThis.localStorage = {getItem:k => disk.get(k) ?? null,setItem:(k,v) => disk.set(k,v),removeItem:k => disk.delete(k)};
    const D = await import("../js/decks.js"), R = await import("../js/repo.js"), S = await import("../js/store.js");
    assert.equal(D.ANKI_IMPORT_ENABLED,false);
    globalThis.fetch = async url => {
        if (/\/words[^/]*\.json$/.test(url)) return {json:async () => [{key:"solo",cyr:"solo",level:3,pos:"noun"}]};
        const text = readFileSync(new URL("../"+url,import.meta.url),"utf8");
        return {json:async () => JSON.parse(text),text:async () => text};
    };
    await R.load();
    R.setCategories(["L3"],0);
    S.setPref("cardCount",2147483647);
    for (const clock of [2147483648,2147483649]) {
        R.step(1);
        assert.equal(R.current()?.key,"solo");
        assert.equal(S.prefs.cardCount,clock);
        assert.ok(R.markShown(R.current()));
    }
});
