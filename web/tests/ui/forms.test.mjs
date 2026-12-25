// The table of forms of a noun: the way to it from the card, what it shows and where it leads.
// Usage: node --test "web/tests/ui/*.test.mjs"   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { serve, launch } from "./chrome.mjs";

const DECKS = JSON.parse(readFileSync(new URL("../../../app/app/src/main/assets/decks.json", import.meta.url), "utf-8"));

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, opts) {
    const page = await launch(opts);
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

// The card of a word, found by the search; its row shows it as `shown` (in Latin, say).
async function card(page, word, shown = word) {
    await page.tap('[data-act="search"]');
    await page.type(word);
    await page.tap(".row-word", shown);
    await page.waitFor("document.querySelector('.headword')");
}

async function forms(page, word, shown = word) {
    await card(page, word, shown);
    await page.tap(".forms-link");
    await page.waitFor("document.querySelector('.forms-table')");
}

// A row of the table: the case name and question, then the singular and the plural.
const row = (page, c) => page.eval(`[...document.querySelectorAll('tr[data-case="${c}"] td')].map(e => e.textContent)`);
const hasRow = (page, c) => page.eval(`!!document.querySelector('tr[data-case="${c}"]')`);
const text = page => page.eval("document.getElementById('app').innerText");

test("a noun's grammar line leads to its own table instead of the topic links", async t => {
    const page = await app(t);
    await card(page, "вожња");
    assert.equal(await page.eval("document.querySelector('.gram .forms-link').textContent"), "склонение ›");
    assert.equal(await page.eval("document.querySelector('.links')"), null, "no § links under a noun with a table");
    await page.tap(".forms-link");
    await page.waitFor("document.querySelector('.forms-table')");
    assert.deepEqual(await row(page, "gen"), ["без нове вожње", "без нових вожњи"]);
    assert.equal(await hasRow(page, "voc"), false, "a lifeless noun has no vocative");
    assert.match(await text(page), /Счёт\n1\s*вожња\n2–4\s*вожње\n5\+\s*вожњи/i);
});

test("the links under the table open the topics of the reference", async t => {
    const page = await app(t);
    await forms(page, "кућа");
    const links = await page.eval("[...document.querySelectorAll('.forms-screen .links .link')].map(e => e.textContent)");
    assert.equal(links.length, 3);
    assert.ok(links.every(l => l.startsWith("§ ")), links.join());
    await page.tap(".forms-screen .links .link", links[0]);
    await page.waitFor("document.querySelector('.screen.topic')");
});

test("an irregular word says what is special and a living being has a vocative", async t => {
    const page = await app(t);
    await forms(page, "брат");
    assert.match(await text(page), /особое склонение: мн\. ч\. браћа/);
    assert.deepEqual(await row(page, "voc"), ["нови брате", "нова браћо"]);
    assert.deepEqual(await row(page, "acc"), ["видим новог брата", "видим нову браћу"]);
    assert.deepEqual(await row(page, "ins"), ["са новим братом", "са новом браћом"]);
});

test("a masculine in -а agrees as a feminine in the plural and counts with двојица", async t => {
    const page = await app(t);
    await forms(page, "судија");
    assert.deepEqual(await row(page, "nom"), ["нови судија", "нове судије"]);
    assert.match(await text(page), /2 \/ 3 \/ 4\s*двојица \/ тројица \/ четворица судија/);
});

test("the noun stands out from the words around it and a thing takes no са", async t => {
    const page = await app(t);
    await forms(page, "кућа");
    assert.deepEqual(await row(page, "ins"), ["новом кућом", "новим кућама"]);
    assert.deepEqual(await page.eval(`[...document.querySelectorAll('tr[data-case="gen"] .form-noun')].map(e => e.textContent)`), ["куће", "кућа"]);
});

test("a collective plural says so and has no counting", async t => {
    const page = await app(t);
    await forms(page, "магаре");
    assert.match(await text(page), /мн\. ч\. \(собир\.\)/);
    assert.deepEqual(await row(page, "gen"), ["без новог магарета", "без нове магаради"]);
    assert.doesNotMatch(await text(page), /Счёт/i);
});

test("a lifeless noun people are called by keeps its vocative", async t => {
    const page = await app(t);
    await forms(page, "душа");
    assert.deepEqual(await row(page, "voc"), ["нова душо", "нове душе"]);
});

test("the table follows the Latin setting", async t => {
    const page = await app(t, { storage: { "reci.prefs": JSON.stringify({ deck: "sr-ru", latinFirst: true }) } });
    await forms(page, "кућа", "kuća");
    assert.deepEqual(await row(page, "loc"), ["u novoj kući", "u novim kućama"]);
});

test("a noun without a table keeps its topic links", async t => {
    const page = await app(t);
    await card(page, "сафари");
    assert.equal(await page.eval("document.querySelector('.forms-link')"), null);
    assert.ok(await page.eval("document.querySelectorAll('.links .link').length > 0"));
});

test("the English deck has the table, and links from it exactly when it has a reference", async t => {
    const page = await app(t, { lang: "de-DE" });
    assert.equal(await page.eval("import('./v225/decks.js').then(D => D.current().id)"), "sr-en");
    await forms(page, "кућа");
    assert.deepEqual(await row(page, "gen"), ["без нове куће", "без нових кућа"]);
    // Whichever decks have a reference: the test holds before and after sr-en gets one.
    const withReference = await page.eval("import('./v225/repo.js').then(R => R.topics.length > 0)");
    assert.equal(withReference, !!DECKS.find(d => d.id === "sr-en").grammar);
    assert.equal(await page.eval("document.querySelectorAll('.forms-screen .links .link').length > 0"), withReference);
});

test("a deck without a reference has the table but no links under it", async t => {
    const bare = await serve({ files: { "/app/app/src/main/assets/decks.json":
        JSON.stringify(DECKS.map(d => (d.id === "sr-en" ? { ...d, grammar: "" } : d))) } });
    t.after(() => bare.close());
    const page = await launch({ lang: "de-DE" });
    t.after(() => page.close());
    await page.open(bare.url);
    await forms(page, "кућа");
    assert.deepEqual(await row(page, "gen"), ["без нове куће", "без нових кућа"]);
    assert.equal(await page.eval("document.querySelector('.forms-screen .links')"), null);
});

// --- The cases short, the hint words above the forms, the popup of a case ---

const SHORT = ["им.", "род.", "дат.", "вин.", "твор.", "местн."];
const cases = page => page.eval("[...document.querySelectorAll('.forms-table tbody .case-name')].map(e => [e.textContent, e.getAttribute('aria-label')])");
const popup = page => page.eval("document.querySelector('.case-pop')?.innerText ?? null");
const lit = page => page.eval("[...document.querySelectorAll('.forms-table tr.case-on')].map(e => e.dataset.case)");
const openCase = (page, short) => page.tap(".case-name", short);
const box = (page, sel) => page.eval(`(r => r && { l: r.left, t: r.top, r: r.right, b: r.bottom, h: r.height })(document.querySelector(${JSON.stringify(sel)})?.getBoundingClientRect())`);
// Back to the card, from where forms() starts.
const home = async page => {
    await page.eval("history.go(1 - history.state.depth)");
    await page.waitFor("document.querySelector('#app .screen.card')");
};
const size = (page, width, height) => page.send("Emulation.setDeviceMetricsOverride", { width, height, deviceScaleFactor: 2, mobile: true });

test("the cases are named short, and a screen reader hears them whole", async t => {
    const page = await app(t);
    await forms(page, "кућа");
    assert.deepEqual(await cases(page), [["им.", "именительный"], ["род.", "родительный"], ["дат.", "дательный"],
        ["вин.", "винительный"], ["твор.", "творительный"], ["местн.", "местный"]]);
    assert.deepEqual(await page.eval("[...document.querySelectorAll('.case-name')].map(e => e.getAttribute('aria-expanded'))"), Array(6).fill("false"));
    // The questions are in the popup now, not in the table.
    assert.doesNotMatch(await page.eval("document.querySelector('.forms-table').innerText"), /кога\? чега\?/);
});

test("a living being has the vocative, short as the others", async t => {
    const page = await app(t);
    await forms(page, "брат");
    assert.deepEqual((await cases(page)).map(c => c[0]), ["им.", "род.", "дат.", "вин.", "зв.", "твор.", "местн."]);
});

test("the hint words stand small above the form and the form keeps a line of its own", async t => {
    const page = await app(t);
    await forms(page, "кућа");
    const cell = await page.eval(`(() => {
        const td = document.querySelector('tr[data-case="gen"] td');
        const ctx = td.querySelector('.form-ctx'), noun = td.querySelector('.form-noun');
        const a = ctx.getBoundingClientRect(), b = noun.getBoundingClientRect();
        // The box of the form takes the height of its letters, more than its tight line, and
        // stands over that line by half the difference.
        const line = b.top + (b.height - parseFloat(getComputedStyle(noun).lineHeight)) / 2;
        return { ctx: ctx.textContent, noun: noun.textContent, above: a.bottom <= line + 1, left: Math.abs(a.left - b.left) < 1,
            small: parseFloat(getComputedStyle(ctx).fontSize) < parseFloat(getComputedStyle(noun).fontSize), lines: noun.getClientRects().length };
    })()`);
    assert.deepEqual(cell, { ctx: "без нове", noun: "куће", above: true, left: true, small: true, lines: 1 });
    // The row reads as before, the hint words first: the words of a cell are one phrase.
    assert.deepEqual(await row(page, "gen"), ["без нове куће", "без нових кућа"]);
});

// The widest forms of the deck, measured as the table shows them. At the width of the smallest
// phone a form keeps its line, smaller where it must, and nothing sticks out of the screen; only
// the very longest words (пољопривредницима) break there, at the smallest size. On an ordinary
// phone none breaks.
const WIDEST = `(async () => {
    const R = await import('./v225/repo.js');
    const c = document.createElement('canvas').getContext('2d');
    c.font = '600 17px Literata, Georgia, serif';
    const best = { sg: [0, null], pl: [0, null] };
    for (const w of R.words) {
        const p = R.formsOf(w);
        if (!p) continue;
        for (const r of R.formsTable(p)) for (const n of ['sg', 'pl']) for (const f of r[n]?.noun.split(' / ') ?? []) {
            const width = c.measureText(f).width;
            if (width > best[n][0]) best[n] = [width, w.cyr];
        }
    }
    return [...new Set([best.sg[1], best.pl[1]])];
})()`;
const LAYOUT = `(() => {
    const scroll = document.querySelector('.forms-screen .scroll');
    const noun = document.querySelector('.form-noun');
    const line = parseFloat(getComputedStyle(noun).lineHeight) || 24;
    return {
        broken: [...document.querySelectorAll('.forms-table .nw')].filter(e => e.getClientRects().length > 1 || e.getBoundingClientRect().height > line * 1.5).map(e => e.textContent),
        out: [...document.querySelectorAll('.forms-table td, .forms-table th')].filter(e => e.scrollWidth > e.clientWidth + 1 || e.getBoundingClientRect().right > innerWidth).map(e => e.textContent),
        wide: scroll.scrollWidth > scroll.clientWidth + 1 || document.documentElement.scrollWidth > innerWidth + 1,
        size: parseFloat(getComputedStyle(noun).fontSize),
        sizes: new Set([...document.querySelectorAll('.form-noun')].map(e => getComputedStyle(e).fontSize)).size,
    };
})()`;

test("ordinary forms keep their line at full size on a screen 320 px wide", async t => {
    const page = await app(t);
    await size(page, 320, 568);
    for (const word of ["кућа", "град", "лекар", "брат", "магаре"]) {
        await forms(page, word);
        assert.deepEqual(await page.eval(LAYOUT), { broken: [], out: [], wide: false, size: 17, sizes: 1 }, word);
        await home(page);
    }
    // пријатељима and учитељицама need a smaller size there: all the forms of the table take it.
    for (const word of ["пријатељ", "учитељица"]) {
        await forms(page, word);
        const m = await page.eval(LAYOUT);
        assert.deepEqual({ ...m, size: undefined }, { broken: [], out: [], wide: false, size: undefined, sizes: 1 }, word);
        assert.ok(m.size < 17 && m.size >= 12, `${word}: ${m.size}`);
        await home(page);
    }
});

test("the widest forms of the deck fit a phone and never stick out of the smallest one", async t => {
    const page = await app(t);
    const words = await page.eval(WIDEST);
    assert.ok(words.length >= 1 && words.every(Boolean), words.join());
    for (const word of words) {
        await size(page, 390, 844);
        await forms(page, word);
        const phone = await page.eval(LAYOUT);
        assert.deepEqual([phone.broken, phone.out, phone.wide], [[], [], false], `${word} at 390 px`);
        assert.ok(phone.size >= 12, `${word}: ${phone.size}`);
        await size(page, 320, 568);
        // The table is fitted again on the resize event, which comes with the next frame.
        await page.waitFor("innerWidth === 320 && new Promise(ok => requestAnimationFrame(() => ok(true)))");
        const small = await page.eval(LAYOUT);
        assert.deepEqual([small.out, small.wide, small.sizes], [[], false, 1], `${word} at 320 px`);
        assert.equal(small.size, 12, `${word} at the smallest size`);
        await home(page);
    }
});

test("a tap on a case opens its full name, its questions and the article, and lights its row", async t => {
    const page = await app(t);
    await forms(page, "кућа");
    assert.equal(await popup(page), null);
    await openCase(page, "дат.");
    assert.equal(await popup(page), "Дательный падеж\nкоме? чему? — кому? чему?\n§ Падежи: обзор");
    assert.deepEqual(await lit(page), ["dat"]);
    assert.equal(await page.eval(`document.querySelector('tr[data-case="dat"] .case-name').getAttribute('aria-expanded')`), "true");
    assert.equal(await page.eval("document.querySelector('.case-pop').getAttribute('role')"), "dialog");
    assert.equal(await page.eval("document.querySelector('.case-pop').getAttribute('aria-label')"), "Дательный падеж");
    // The row is yellow: the colour of «не уверен» mixed into the card, the other rows as they were.
    const bg = sel => page.eval(`[...document.querySelectorAll('${sel}')].map(e => getComputedStyle(e).backgroundColor)`);
    const on = await bg('tr[data-case="dat"] > *'), off = await bg('tr[data-case="gen"] > td');
    assert.equal(new Set(on).size, 1, on.join());
    assert.ok(!off.includes(on[0]), `${on[0]} / ${off.join()}`);
    // The popup stands below its case, over the rows after it, whole on the screen.
    const p = await box(page, ".case-pop"), c = await box(page, 'tr[data-case="dat"] .case-name');
    assert.ok(p.t >= c.b - 6 && p.l >= c.l - 1, JSON.stringify({ p, c }));
    assert.ok(await page.eval(`(r => document.elementFromPoint((r.left + r.right) / 2, (r.top + r.bottom) / 2)?.closest('.case-pop') !== null)(document.querySelector('.case-pop').getBoundingClientRect())`));
});

test("another case moves the popup and the yellow row; the same case closes it", async t => {
    const page = await app(t);
    await forms(page, "кућа");
    await openCase(page, "дат.");
    await openCase(page, "род.");
    assert.match(await popup(page), /^Родительный падеж\nкога\? чега\? — кого\? чего\?/);
    assert.deepEqual(await lit(page), ["gen"]);
    await openCase(page, "род.");
    assert.equal(await popup(page), null);
    assert.deepEqual(await lit(page), []);
    assert.equal(await page.eval(`document.querySelector('tr[data-case="gen"] .case-name').getAttribute('aria-expanded')`), "false");
});

test("the popup closes on a tap elsewhere and on Escape, and keeps the screen", async t => {
    const page = await app(t);
    await forms(page, "кућа");
    await openCase(page, "вин.");
    // A tap on a form, then on the grammar line: no popup, still the table.
    await page.tap('tr[data-case="nom"] td');
    assert.equal(await popup(page), null);
    assert.deepEqual(await lit(page), []);
    assert.ok(await page.eval("!!document.querySelector('.forms-table')"));
    await openCase(page, "вин.");
    // A tap inside the popup, not on its link, leaves it open.
    await page.tap(".case-pop .case-title");
    assert.match(await popup(page), /^Винительный падеж/);
    await page.send("Input.dispatchKeyEvent", { type: "keyDown", key: "Escape", code: "Escape", windowsVirtualKeyCode: 27 });
    await page.send("Input.dispatchKeyEvent", { type: "keyUp", key: "Escape", code: "Escape", windowsVirtualKeyCode: 27 });
    await page.waitFor("!document.querySelector('.case-pop')");
    assert.ok(await page.eval("!!document.querySelector('.forms-table')"), "Escape closes the popup, not the screen");
    const depth = await page.eval("history.state.depth");
    await openCase(page, "вин.");
    await page.eval("history.back()");
    await page.waitFor(`!document.querySelector('.case-pop') && history.state.depth === ${depth}`);
    assert.ok(await page.eval("!!document.querySelector('.forms-table')"), "Back closes the popup, not the screen");
});

test("the keyboard opens a case, stays on it and closes it with Escape", async t => {
    const page = await app(t);
    await forms(page, "кућа");
    await page.eval(`document.querySelector('tr[data-case="loc"] .case-name').focus()`);
    await page.enter();
    assert.match(await popup(page), /^Местный падеж/);
    assert.equal(await page.eval("document.activeElement?.dataset.arg"), "loc");
    // The popup follows its case: a screen reader reads it next.
    assert.equal(await page.eval("document.activeElement.nextElementSibling?.className"), "case-pop");
    await page.send("Input.dispatchKeyEvent", { type: "keyDown", key: "Escape", code: "Escape", windowsVirtualKeyCode: 27 });
    await page.waitFor("!document.querySelector('.case-pop')");
    assert.equal(await page.eval("document.activeElement?.dataset.arg"), "loc");
});

test("the link of the popup opens the article on the cases, and Back finds the table without it", async t => {
    const page = await app(t);
    await forms(page, "кућа");
    await openCase(page, "дат.");
    await page.tap(".case-pop .case-link");
    await page.waitFor("document.querySelector('.screen.topic')");
    assert.match(await text(page), /Падежи: обзор/);
    await page.eval("history.back()");
    await page.waitFor("document.querySelector('.forms-table')");
    assert.equal(await popup(page), null);
    assert.deepEqual(await lit(page), []);
});

test("the popup of the last case is whole on a small screen", async t => {
    const page = await app(t);
    await size(page, 320, 568);
    await forms(page, "брат");
    await openCase(page, "местн.");
    await page.waitFor("document.querySelector('.case-pop')");
    const p = await box(page, ".case-pop");
    assert.ok(p.t >= 0 && p.b <= 568 && p.l >= 0 && p.r <= 320, JSON.stringify(p));
    const s = await box(page, ".forms-screen .scroll");
    assert.ok(p.b <= s.b + 0.5 && p.t >= s.t - 0.5, `inside the scroll: ${JSON.stringify({ p, s })}`);
});

test("a living being is asked с ким? in the instrumental, and the vocative asks nothing", async t => {
    const page = await app(t);
    await forms(page, "брат");
    await openCase(page, "твор.");
    assert.match(await popup(page), /^Творительный падеж\nс ким\? — с кем\?/);
    await openCase(page, "зв.");
    assert.match(await popup(page), /^Звательный падеж\nобращение\n/);
    await home(page);
    await forms(page, "кућа");
    await openCase(page, "твор.");
    assert.match(await popup(page), /^Творительный падеж\nчиме\? — чем\?/);
    // The popup stands over the row under its case: a tap beside it closes it first.
    await page.tap(".forms-screen .gram");
    await openCase(page, "местн.");
    assert.match(await popup(page), /^Местный падеж\nо коме\? о чему\? — о ком\? о чём\?/);
});

test("the popup follows the Latin setting in its Serbian question", async t => {
    const page = await app(t, { storage: { "reci.prefs": JSON.stringify({ deck: "sr-ru", latinFirst: true }) } });
    await forms(page, "кућа", "kuća");
    await openCase(page, "дат.");
    assert.match(await popup(page), /^Дательный падеж\nkome\? čemu\? — кому\? чему\?/);
});

test("an English interface names the cases and asks in English", async t => {
    const page = await app(t, { lang: "de-DE" });
    await forms(page, "кућа");
    assert.deepEqual((await cases(page)).map(c => c[0]), ["nom.", "gen.", "dat.", "acc.", "ins.", "loc."]);
    assert.equal((await cases(page))[2][1], "dative");
    await openCase(page, "dat.");
    assert.match(await popup(page), /^Dative case\nкоме\? чему\? — to whom\? to what\?/);
});

test("a Serbian interface gives the question once", async t => {
    const page = await app(t, { storage: { "reci.prefs": JSON.stringify({ deck: "sr-ru", uiLang: "sr" }) } });
    await forms(page, "кућа");
    assert.deepEqual((await cases(page)).map(c => c[0]), ["ном.", "ген.", "дат.", "ак.", "инстр.", "лок."]);
    await openCase(page, "ген.");
    assert.match(await popup(page), /^Генитив\nкога\? чега\?\n/);
    assert.doesNotMatch(await popup(page), / — /);
});

test("a deck without a reference has the popup without the link", async t => {
    const bare = await serve({ files: { "/app/app/src/main/assets/decks.json":
        JSON.stringify(DECKS.map(d => (d.id === "sr-en" ? { ...d, grammar: "" } : d))) } });
    t.after(() => bare.close());
    const page = await launch({ lang: "de-DE" });
    t.after(() => page.close());
    await page.open(bare.url);
    await forms(page, "кућа");
    await openCase(page, "dat.");
    assert.equal(await popup(page), "Dative case\nкоме? чему? — to whom? to what?");
    assert.equal(await page.eval("document.querySelector('.case-pop .case-link')"), null);
});

// Relative luminance and contrast, as WCAG reckons them, of the colours the page computes.
const CONTRAST = `(() => {
    const rgb = s => { const m = s.match(/color\\(srgb ([\\d.]+) ([\\d.]+) ([\\d.]+)/); if (m) return m.slice(1, 4).map(Number);
        return s.match(/[\\d.]+/g).slice(0, 3).map(x => x / 255); };
    const lum = s => { const [r, g, b] = rgb(s).map(c => (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4)); return 0.2126 * r + 0.7152 * g + 0.0722 * b; };
    const ratio = (a, b) => { const [x, y] = [lum(a), lum(b)].sort((p, q) => q - p); return (x + 0.05) / (y + 0.05); };
    const cell = document.querySelector('tr.case-on td'), noun = cell.querySelector('.form-noun'), ctx = cell.querySelector('.form-ctx');
    const bg = getComputedStyle(cell).backgroundColor;
    return { noun: ratio(getComputedStyle(noun).color, bg), ctx: ratio(getComputedStyle(ctx).color, bg) };
})()`;

test("the yellow row keeps its words readable in a light and a dark theme", async t => {
    for (const theme of [null, 5]) {
        const page = await app(t, theme === null ? {} : { storage: { "reci.prefs": JSON.stringify({ deck: "sr-ru", theme }) } });
        await forms(page, "кућа");
        await openCase(page, "род.");
        const c = await page.eval(CONTRAST);
        assert.ok(c.noun >= 4.5 && c.ctx >= 3, `theme ${theme}: ${JSON.stringify(c)}`);
    }
});

// --- The tour of the screen ---

const TOURS_BUT_FORMS = JSON.stringify({ done: ["card", "article", "categories", "list", "favourites", "search", "reference", "topic", "settings"] });
const tourShown = page => page.waitFor("document.querySelector('.tour-layer:not([hidden])')?.dataset.shown");
const tourOn = page => page.eval("import('./v225/tour.js').then(T => T.running()?.id ?? null)");
// The tip of the step and the ring around its target, with the box of the first case.
const tourStep = page => page.eval(`(() => {
    const box = e => { const r = e.getBoundingClientRect(); return { l: r.left, t: r.top, r: r.right, b: r.bottom }; };
    const l = document.querySelector('.tour-layer');
    return { tips: [...l.querySelectorAll('.tour-tip[data-tip]')].map(e => [e.dataset.tip, e.textContent]),
        main: [...l.querySelectorAll('.tour-main .tour-texts p')].map(p => p.textContent),
        rings: [...l.querySelectorAll('[data-ring]')].map(e => [e.dataset.ring, box(e)]),
        target: box(document.querySelector('[data-tour="forms.case"]')), first: document.querySelector('[data-tour="forms.case"]').dataset.arg,
        next: l.querySelector('.tour-next').textContent };
})()`);
const meets = (a, b) => a.l < b.r && b.l < a.r && a.t < b.b && b.t < a.b;

test("the table of forms has a tour of its own, once, with a tip on the first case", async t => {
    const page = await launch({ tours: true, storage: { "reci.tours": TOURS_BUT_FORMS } });
    t.after(() => page.close());
    await page.open(server.url);
    await card(page, "кућа");
    assert.equal(await tourOn(page), null);
    await page.tap(".forms-link");
    await tourShown(page);
    assert.equal(await tourOn(page), "forms");
    const s = await tourStep(page);
    assert.equal(s.first, "nom");
    // A lone tip may stand in the main one.
    assert.deepEqual(s.tips.length ? s.tips.map(p => p[1]) : s.main, ["Тап по падежу — его полное название, вопросы и статья в справочнике"]);
    assert.equal(s.rings.length, 1);
    assert.equal(s.rings[0][0], "forms.case");
    assert.ok(meets(s.rings[0][1], s.target), JSON.stringify(s));
    assert.equal(s.next, "Готово");
    await page.eval("document.querySelector('.tour-layer .tour-next').click()");
    await page.waitFor("!document.querySelector('.tour-layer:not([hidden])')");
    assert.ok(JSON.parse(await page.eval("localStorage.getItem('reci.tours')")).done.includes("forms"));
    // The tour opened no popup, and the table works under it as before.
    assert.equal(await popup(page), null);
    await openCase(page, "им.");
    assert.match(await popup(page), /^Именительный падеж\nко\? шта\? — кто\? что\?/);
    // Once is enough: the next table comes without it.
    await home(page);
    await forms(page, "град");
    assert.ok(await page.stays("import('./v225/tour.js').then(T => !T.running())", 800), "the tour came again");
});

// An adjective or a verb has no case to tap: its table starts no tour, which would wait for a
// target in vain and end as missed, and the tour comes on the first table of a noun after it.
test("the table of an adjective or a verb leaves the tour of the forms to the first noun", async t => {
    const page = await launch({ tours: true, storage: { "reci.tours": TOURS_BUT_FORMS } });
    t.after(() => page.close());
    await page.open(server.url);
    for (const [word, table] of [["нов", ".adj-table"], ["радити", "[data-section]"]]) {
        await card(page, word);
        await page.tap(".forms-link");
        await page.waitFor(`document.querySelector('${table}')`);
        assert.equal(await tourOn(page), null, word);
        await page.stays("!document.querySelector('.tour-layer:not([hidden])')", 800);
        assert.equal(await page.eval("!!document.querySelector('.tour-layer:not([hidden])')"), false, word);
        await home(page);
    }
    assert.ok(!JSON.parse(await page.eval("localStorage.getItem('reci.tours')")).done.includes("forms"));
    await card(page, "кућа");
    await page.tap(".forms-link");
    await tourShown(page);
    assert.equal(await tourOn(page), "forms");
    assert.equal((await tourStep(page)).first, "nom");
});

test("the tip of the tour leaves the article out where the deck has no reference", async t => {
    const bare = await serve({ files: { "/app/app/src/main/assets/decks.json":
        JSON.stringify(DECKS.map(d => (d.id === "sr-en" ? { ...d, grammar: "" } : d))) } });
    t.after(() => bare.close());
    const page = await launch({ lang: "de-DE", tours: true, storage: { "reci.tours": TOURS_BUT_FORMS } });
    t.after(() => page.close());
    await page.open(bare.url);
    await forms(page, "кућа");
    await tourShown(page);
    const s = await tourStep(page);
    assert.deepEqual(s.tips.length ? s.tips.map(p => p[1]) : s.main, ["Tap a case for its full name and its questions"]);
});
