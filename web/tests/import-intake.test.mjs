import test from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {address,download,limit,receiveShare} from "../v224/import-inbox.js";
import {describe,review,summary,sectionSamples,noteOf,reportedCards} from "../v224/import-worker.js";
import {inflateSync} from "../v224/vendor/anki/fflate.mjs";
import {compare,separate} from "../v224/import-review.js";
import {mergePreview,canonicalTag} from "../v224/import-library.js";

const asset = path => readFileSync(new URL(path,import.meta.url));
const fixture = name => new Blob([asset("../../tests/anki/" + name)]);
const profiles = JSON.parse(asset("../../app/app/src/main/assets/anki-languages.json"));
const sqlite = {wasmBinary:asset("../v224/vendor/anki/sql-wasm-browser.wasm")};
const input = "https://example.invalid/deck.tsv?private=key";
const mapping = {Text:["Word","Translation",null,null,null]};
const cardsOf = reviewed => { const list = []; reviewed.replay(c => list.push(c)); return list; };

test("mapping, sample and confidence follow the corrected order of the shared TSV",async () => {
    const {types,sections} = await describe(fixture("pair.tsv"),"pair.tsv",{header:true});
    assert.deepEqual(types[0].sample,["pain","bread","x"]);
    const first = types[0].mapping;
    const read = m => review({Text:m},sections.map(([id]) => id),profiles);
    const original = read(first), swapped = read({...first,word:first.meaning,meaning:first.word});
    assert.deepEqual([original.guess.learned.tag,original.guess.translation.tag],["en","fr"]);
    assert.deepEqual([swapped.guess.learned.tag,swapped.guess.translation.tag],["fr","en"]);
    assert.equal(cardsOf(swapped)[0].word,"pain");
    assert.equal(original.count,6);
    assert.equal(cardsOf(original).length,6);
    // The note goes along with its type, its mapped fields and its text before parsing.
    let kept;
    original.replay((card,note,type) => { kept ??= noteOf(note,type,original.names[type.id]); });
    assert.deepEqual({...kept,raw:new TextDecoder().decode(inflateSync(kept.raw))},
        {type:"Text",fields:original.names.Text,raw:"French: pain\nWord: bread\nNote: x"});
    const reordered = await describe(fixture("pair.tsv"),"pair.tsv",{header:true},swapped.names);
    assert.equal(reordered.types[0].mapping.word,0);
});
test("an imported card keeps its own note beside the note its report sends",async () => {
    const {types,sections} = await describe(fixture("pair.tsv"),"pair.tsv",{header:true});
    assert.equal(types[0].mapping.note,2);
    const cards = [];
    reportedCards(review({Text:types[0].mapping},sections.map(([id]) => id),profiles),c => cards.push(c));
    assert.equal(cards[0].report.type,"Text");
    const family = {...mergePreview({id:"F:notes",name:"Notes",learned:"sr",translation:"en",cards:[],sections:[]},{cards}),size:0};
    const storage = new Map([["reci.prefs",JSON.stringify({deck:"sr-en"})]]);
    globalThis.localStorage = {getItem:k => storage.get(k) ?? null,setItem:(k,v) => storage.set(k,v)};
    globalThis.document = {addEventListener() {}};
    globalThis.fetch = async url => {
        const data = readFileSync(new URL("../" + url,import.meta.url),"utf8");
        return {ok:true,json:async () => JSON.parse(data),text:async () => data};
    };
    const state = {families:[family],progress:new Map(),selections:new Map([[JSON.stringify(["sr","en"]),[family.sections[0].id]]]),revision:1};
    const R = await import("../v224/repo.js");
    await R.load({channel:{},snapshot:async choose => { choose?.(state.families); return structuredClone(state); },
        revision:async () => state.revision,select:async () => {},put:async () => {}});
    assert.deepEqual(R.words.filter(w => w.family === family.id).map(w => [w.cyr,w.note]),
        ["bread","milk","child","school","flower","friend"].map(w => [w,"x"]));
});
test("the same file imported again over its family leaves every card unchanged",async () => {
    const {types,sections} = await describe(fixture("pair.tsv"),"pair.tsv",{header:true});
    const read = family => review({Text:types[0].mapping},sections.map(([id]) => id),profiles,null,family);
    const cards = [];
    reportedCards(read(),c => cards.push(c));
    const family = mergePreview({cards:[],sections:[],learned:"fr",translation:"en"},{cards});
    const {added,changed,unchanged,retained} = read(family).comparison;
    assert.deepEqual({added,changed,unchanged,retained},{added:0,changed:0,unchanged:6,retained:0});
});
test("a file of new words without field names goes into the deck whose languages it has",async () => {
    const {cases} = JSON.parse(readFileSync(new URL("../../tests/anki/new-words.json",import.meta.url)));
    const read = async (rows,family) => {
        const {types,sections} = await describe(new File([rows.map(r => r.join("\t")).join("\n")],"words.tsv"),"words.tsv",{});
        const reviewed = review({[types[0].id]:types[0].mapping},sections.map(([id]) => id),profiles,null,family), cards = [];
        reportedCards(reviewed,c => cards.push(c));
        return {reviewed,cards};
    };
    for (const c of cases) {
        const first = await read(c.stored);
        const family = {...mergePreview({cards:[],sections:[],learned:c.learned,translation:c.translation},first),mapping:first.reviewed.names};
        const {reviewed,cards} = await read(c.file,family), {direction,added,changed,unchanged} = reviewed.comparison;
        assert.equal(direction,c.direction,c.about);
        if (c.counts) assert.deepEqual([added,changed,unchanged],c.counts,c.about);
        // The library compares again when it saves.
        assert.equal(compare(family,{cards},reviewed.names,reviewed.sameLanguages).direction,c.direction,c.about);
        // Other names prove nothing, whatever the languages.
        if (c.about === "new words of the same languages")
            assert.equal((await read(c.file,{...family,mapping:{Text:["1","3",null,null,null]}})).reviewed.comparison.direction,"uncertain");
    }
});
test("modern package subdecks retain stable ids and report skipped media and cloze",async () => {
    const {types,sections} = await describe(fixture("modern.apkg"),"modern.apkg",{sqlite});
    const maps = Object.fromEntries(types.map(v => [v.id,v.mapping]));
    const full = review(maps,sections.map(([id]) => id),profiles);
    assert.ok(full.skipped.cloze);
    assert.ok(full.skipped.mediaReferences);
    const section = sections.find(([,n]) => n.endsWith("Japanese"))[0];
    const selected = review(maps,[section],profiles);
    const cards = cardsOf(selected);
    assert.ok(cards.some(c => c.word === "ねこ"));
    const compact = summary(selected);
    assert.equal(compact.count,cards.length);
    assert.equal(compact.groups.reduce((n,g) => n + g.count,0),compact.count);
    assert.equal(compact.replay,undefined);
    for (const group of compact.groups) {
        const matching = cards.filter(c => c.notetypeId === group.id);
        assert.equal(group.count,matching.length);
        assert.ok(group.samples[0].includes(matching[0].word));
    }
    assert.ok(Object.values(sectionSamples([section])).some(fields => fields.some(s => s.includes("ねこ"))));
    assert.deepEqual(Object.keys(sectionSamples([])),[]);
    assert.ok(cards.every(c => c.sections.every(s => s.id === section)));
    await assert.rejects(describe(fixture("modern.apkg"),"backup.colpkg",{}),/collectionBackup/);
    assert.equal((await describe(fixture("pair.tsv"),"words.export",{header:true})).types[0].sample[0],"pain");
    await assert.rejects(describe(new Blob(["binary\x00\tbytes"]),"binary.export",{}),/unsupportedFormat/);
    await assert.rejects(describe({size:limit+1},"large.apkg",{}),/limit/);
});

test("compare all memberships of a GUID before deciding to move progress",() => {
    const a = {id:"a",name:"A"}, b = {id:"b",name:"B"};
    const card = {notetypeId:"Text",guid:"g",word:"cat",meaning:"chat",sections:[a,b]};
    const family = mergePreview({cards:[],sections:[],mapping,learned:"en",translation:"fr"},{cards:[card]});
    const one = {...card,sections:[a]};
    const subset = compare(family,{cards:[one]},mapping);
    assert.equal(subset.partial,true);
    assert.equal(separate(subset,family,"en","de"),true);
    assert.equal(separate(subset,family,"en ","fr"),false);
    const all = compare(family,{cards:[one,{...card,sections:[b]}]},mapping);
    assert.deepEqual([all.total,all.unchanged,all.partial,all.direction],[1,1,false,"same"]);
    assert.equal(separate(all,family,"en","de"),false);
    const reverse = compare(family,{cards:[{...card,word:"chat",meaning:"cat"}]},mapping);
    assert.equal(reverse.direction,"reversed");
    assert.equal(separate(reverse,family,"en","fr"),true);
    const weak = {Text:["1","2",null,null,null]};
    const uncertain = compare({...family,mapping:weak},{cards:[{...card,word:"dog",meaning:"chien"}]},weak);
    assert.equal(uncertain.direction,"uncertain");
});

test("a private download validates HTTPS, omits credentials and bounds the decoded stream",async () => {
    for (const bad of ["file:///card","http://local/deck","https://u:p@site/x","https://site/a b"]) assert.throws(() => address(bad),/invalidURL/);
    assert.equal(address(input+"#fragment"),input);
    const job = {link:input};
    const transport = async (url,opts) => {
        assert.equal(url,input);
        assert.equal(opts.credentials,"omit");
        assert.equal(opts.cache,"no-store");
        assert.equal(opts.referrerPolicy,"no-referrer");
        assert.equal(opts.redirect,"error");
        return new Response("hello");
    };
    const persist = async () => {};
    await download(job,undefined,transport,persist);
    assert.equal(await job.file.text(),"hello");
    assert.equal(job.name,"deck.tsv");
    assert.equal(job.link,undefined);
    // A report of a card names the link without the query, where tokens live.
    assert.equal(job.origin,"https://example.invalid/deck.tsv");
    await assert.rejects(download({link:input},undefined,async () => new Response("x",{headers:{"Content-Length":String(limit+1)}}),persist),/limit/);
    await assert.rejects(download({link:input},undefined,async () => new Response("no",{status:403}),persist),/network/);
});

test("resume only appends the exact range and strong validator for the partial representation",async () => {
    const job = {link:input}, persist = async () => {};
    let read = false;
    const interrupted = new ReadableStream({pull(c) {
        if (read) c.error(Error("offline"));
        else { read = true; c.enqueue(new TextEncoder().encode("ab")); }
    }});
    await assert.rejects(download(job,undefined,async () => new Response(interrupted,{headers:{ETag:'"v1"'}}),persist),/offline/);
    assert.equal(await job.partial.text(),"ab");
    const good = {...job};
    await download(good,undefined,async (url,{headers}) => {
        assert.equal(headers.Range,"bytes=2-");
        assert.equal(headers["If-Range"],'"v1"');
        return new Response("cd",{status:206,headers:{"Content-Range":"bytes 2-3/4",ETag:'"v1"'}});
    },persist);
    assert.equal(await good.file.text(),"abcd");
    let count = 0;
    await download(job,undefined,async (url,{headers}) => {
        if (++count === 1) return new Response("cd",{status:206,headers:{"Content-Range":"bytes 2-3/4",ETag:'"v2"'}});
        assert.equal(headers.Range,undefined);
        return new Response("replacement");
    },persist);
    assert.equal(await job.file.text(),"replacement");
});

test("only a bounded multipart POST stages a share and redirects under the installed scope",async () => {
    const base = "https://example.invalid/reci/web/";
    const target = new URL("receive-deck",base);
    let job;
    const enqueue = async data => { job = data; return {id:"opaque"}; };
    const send = form => receiveShare(new Request(target,{method:"POST",body:form}),base,enqueue);
    const form = new FormData();
    form.set("text",input);
    const link = await send(form);
    assert.equal(link.status,303);
    assert.equal(link.headers.get("Location"),base+"#import=opaque");
    assert.equal(job.link,input);
    form.delete("text"); form.append("files",fixture("pair.tsv"),"words.tsv");
    await send(form);
    assert.equal(job.file.name,"words.tsv");
    assert.equal(await job.file.text(),await fixture("pair.tsv").text());
    form.append("files",fixture("pair.tsv"),"more.tsv");
    assert.equal((await send(form)).headers.get("Location"),base+"#import-error=unsupportedFormat");
    assert.equal((await send("not a share")).headers.get("Location"),base+"#import-error=unsupportedFormat");
    const req = new Request(target,{method:"POST",body:form,headers:{"Content-Type":"multipart/form-data; boundary=x","Content-Length":String(limit*2)}});
    assert.equal((await receiveShare(req,base,enqueue)).headers.get("Location"),base+"#import-error=limit");
    form.delete("files"); form.set("url",input);
    const full = await receiveShare(new Request(target,{method:"POST",body:form}),base,async () => { throw new DOMException("full","QuotaExceededError"); });
    assert.equal(full.headers.get("Location"),base+"#import-error=quota");
    const denied = await receiveShare(new Request(target,{method:"POST",body:form}),base,async () => { throw Error("busy"); });
    assert.equal(denied.headers.get("Location"),base+"#import-error=busy");
});

test("the installed worker installs the reader and bypasses private GETs",async () => {

    {
        let files,installation;
        const handlers = {};
        const worker = {location:new URL("https://example.invalid/reci/web/sw.js"),
            addEventListener:(name,fn) => { handlers[name] = fn; },skipWaiting() {}};
        const cache = {addAll:list => { files = list.map(req => new URL(req.url).pathname.replace("/reci/web/","").replace("/reci/app/","../app/")); }};
        const sw = asset("../sw-import.js").toString();
        new Function("self","caches","location",sw)(worker,{open:async () => cache},worker.location);
        handlers.install({waitUntil:p => { installation = p; }});
        await installation;
        const optional = files.filter(path => /(?:import-|anki[-/])/.test(path));
        assert.ok(optional.length > 0);
        for (const file of optional) assert.ok(asset("../"+file).length,file);
        const req = new Request(new URL("private?key=secret",worker.location),{headers:{Accept:"application/vnd.anki"},cache:"no-store"});
        let intercepted = false;
        handlers.fetch({request:req,respondWith:p => { intercepted = true; p.catch(() => {}); }});
        assert.equal(intercepted,false);
    }
});

test("manual language tags validate extensions and share canonical aliases",() => {
    assert.equal(canonicalTag("iw"),"he");
    assert.equal(canonicalTag("in-ID"),"id-ID");
    assert.equal(canonicalTag("X-Local"),"x-local");
    assert.throws(() => canonicalTag("en-u"),/invalidLanguage/);
});

test("quota keeps the retry address and a denied range retries a plain GET",async () => {
    const job = {link:input};
    const denied = () => { throw new DOMException("full","QuotaExceededError"); };
    await assert.rejects(download(job,undefined,async () => new Response("bytes"),denied),{name:"QuotaExceededError"});
    assert.deepEqual(job,{link:input});
    const headers = [];
    Object.assign(job,{etag:'"v"',partial:new Blob(["a"])});
    await download(job,undefined,async (_,opts) => {
        headers.push(opts.headers.Range);
        if (opts.headers.Range) throw TypeError("preflight");
        return new Response("new",{headers:{"Content-Disposition":'attachment; filename="lesson.tsv"'}});
    },async () => {});
    assert.deepEqual(headers,["bytes=1-",undefined]);
    assert.equal(job.name,"lesson.tsv");
    assert.equal(await job.file.text(),"new");
});

test("a file named by its link has a readable name, and a broken escape or a hidden slash stays as it is",async () => {
    for (const [link,name] of [["https://example.org/%D0%A1%D1%80%D0%BF%201.tsv?key=%41","Срп 1.tsv"],["https://example.org/50%.tsv","50%.tsv"],["https://example.org/a%2Fb.tsv","a%2Fb.tsv"]]) {
        const job = {link};
        await download(job,undefined,async () => new Response("a\tb"),async () => {});
        assert.equal(job.name,name);
    }
});

test("a resumable stream checkpoints complete chunks before the next read",async () => {
    const job = {link:input}, saved = [];
    let send;
    const body = new ReadableStream({start(controller) { send = controller; }});
    const pending = download(job,undefined,async () => new Response(body,{headers:{etag:'"stable"'}}),async row => {
        saved.push({...row});
    });
    send.enqueue(new Uint8Array(4*1024*1024));
    await new Promise(ok => setTimeout(ok,0));
    assert.equal(saved[0]?.partial.size,4*1024*1024);
    send.close();
    await pending;
    assert.equal(saved.at(-1).link,undefined);
});

test("a multipart body that stalls reaches its deadline without staging",async t => {
    t.mock.timers.enable({apis:["setTimeout"]});
    let cancelled = false, staged = false;
    const base = "https://example.invalid/web/";
    const body = new ReadableStream({cancel() { cancelled = true; }});
    const req = new Request(base+"receive-deck",{method:"POST",body,duplex:"half",
        headers:{"Content-Type":"multipart/form-data; boundary=delayed"}});
    const reply = receiveShare(req,base,async () => { staged = true; });
    t.mock.timers.tick(120001);
    assert.equal((await reply).headers.get("Location"),base+"#import-error=limit");
    assert.ok(cancelled);
    assert.equal(staged,false);
});

test("a card-limit text deck sends counts and bounded samples before confirmation",async () => {
    const count = 50000;
    const rows = Array.from({length:count},(_,i) => "word "+i+"\ttranslation "+i);
    const {types,sections} = await describe(new Blob([rows.join("\n")]),"large.tsv",{});
    const selected = review({Text:types[0].mapping},sections.map(([id]) => id),profiles);
    const packet = summary(selected);
    assert.equal(packet.count,count);
    assert.equal(packet.groups[0].count,count);
    assert.equal(packet.groups[0].samples.length,3);
    assert.ok(JSON.stringify(packet).length < 4096);
});

test("a private link checks the controlling worker's behaviour before sending its URL",async t => {
    const origin = new URL(input).origin;
    Object.defineProperty(globalThis,"location",{configurable:true,value:{origin}});
    const workers = {};
    Object.defineProperty(navigator,"serviceWorker",{configurable:true,value:workers});
    t.after(() => { delete globalThis.location; delete navigator.serviceWorker; });
    let calls = 0;
    const transport = async (url,options) => {
        assert.equal(url,input);
        assert.equal(options.cache,"no-store");
        calls++;
        return new Response("front\\tback");
    };
    for (const [script,source,allowed] of [
        ["sw.js",asset("./ui/fixtures/sw-v215.txt"),false],
        ["sw.js",asset("../sw-import.js"),true],
        ["sw-import.js",asset("../sw-import.js"),true]
    ]) {
        const handlers = {}, location = new URL(script,origin);
        new Function("self",source.toString())({location,addEventListener:(name,fn) => handlers[name] = fn});
        workers.controller = {scriptURL:location.href,postMessage(data,ports) {
            assert.ok(!JSON.stringify(data).includes(input));
            handlers.message?.({data,ports});
        }};
        const before = calls, job = {link:input};
        const result = download(job,undefined,transport,async () => {});
        if (allowed) { await result; assert.equal(await job.file.text(),"front\\tback"); }
        else await assert.rejects(result,/network/);
        assert.equal(calls-before,Number(allowed));
    }
});
