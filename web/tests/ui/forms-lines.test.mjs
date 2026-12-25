// The look of the tables of forms: a line over each row, the case column included, that shows in
// every theme without standing out, and the hint words right on their form.
// Usage: node --test web/tests/ui/forms-lines.test.mjs   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";
import { palettes } from "../../v225/theme.js";

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, theme) {
    const page = await launch(theme === undefined ? {} : { storage: { "reci.prefs": JSON.stringify({ deck: "sr-ru", theme, themeMode: "palette" }) } });
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

async function forms(page, word, table = ".forms-table") {
    await page.tap('[data-act="search"]');
    await page.type(word);
    await page.tap(".row-word", word);
    await page.waitFor("document.querySelector('.headword')");
    await page.tap(".forms-link");
    await page.waitFor(`document.querySelector('${table}')`);
}

const home = async page => {
    await page.eval("history.go(1 - history.state.depth)");
    await page.waitFor("document.querySelector('#app .screen.card')");
};

// The line over each cell of the rows `sel` picks, in the table number `nth` of those on the
// screen: its width, and its contrast, as WCAG reckons it, with what is under it, the line laid
// over the first opaque background up from the cell.
const LINES = (sel, nth = null) => `(() => {
    const rgba = s => { const m = s.match(/color\\(srgb ([\\d.]+) ([\\d.]+) ([\\d.]+)(?: \\/ ([\\d.]+))?/);
        if (m) return [+m[1], +m[2], +m[3], m[4] === undefined ? 1 : +m[4]];
        const v = s.match(/[\\d.]+/g).map(Number); return [v[0] / 255, v[1] / 255, v[2] / 255, v[3] ?? 1]; };
    const lum = c => { const [r, g, b] = c.map(x => (x <= 0.03928 ? x / 12.92 : ((x + 0.055) / 1.055) ** 2.4)); return 0.2126 * r + 0.7152 * g + 0.0722 * b; };
    const ratio = (a, b) => { const [x, y] = [lum(a), lum(b)].sort((p, q) => q - p); return (x + 0.05) / (y + 0.05); };
    const under = e => { for (; e; e = e.parentElement) { const c = rgba(getComputedStyle(e).backgroundColor); if (c[3] === 1) return c; } return [1, 1, 1, 1]; };
    const rows = ${nth === null ? `document.querySelectorAll(${JSON.stringify(sel)})`
        : `document.querySelectorAll(".forms-table")[${nth}].querySelectorAll(${JSON.stringify(sel)})`};
    return [...rows].map(tr => [...tr.children].map(cell => {
        const cs = getComputedStyle(cell), back = under(cell), line = rgba(cs.borderTopColor);
        const seen = back.slice(0, 3).map((b, i) => b + (line[i] - b) * line[3]);
        return { width: parseFloat(cs.borderTopWidth), contrast: +ratio(seen, back.slice(0, 3)).toFixed(3) };
    }));
})()`;

// A line as faint as the one of the chosen design and no heavier than a light rule: the theme's
// own line, under 1.15 on most themes, hardly shows.
function faint(cells, what) {
    for (const c of cells) {
        assert.equal(c.width, 1, `${what}: ${JSON.stringify(cells)}`);
        assert.ok(c.contrast >= 1.15 && c.contrast <= 2, `${what}: ${JSON.stringify(cells)}`);
    }
}

test("a line runs over every row of a noun's table, the case column too, in every theme", async t => {
    for (let theme = 0; theme < palettes.length; theme++) {
        const page = await app(t, theme);
        await forms(page, "брат");
        const rows = await page.eval(LINES(".forms-table tbody tr"));
        assert.equal(rows.length, 7, `${palettes[theme][0]}: the seven cases`);
        rows.forEach((cells, i) => {
            assert.equal(cells.length, 3, `${palettes[theme][0]} row ${i}`);
            faint(cells, `${palettes[theme][0]} row ${i}`);
        });
        // The yellow row of a case open keeps its lines.
        await page.tap(".case-name", "дат.");
        await page.waitFor("document.querySelector('tr.case-on')");
        faint((await page.eval(LINES("tr.case-on")))[0], `${palettes[theme][0]} yellow row`);
        faint((await page.eval(LINES("tr.case-on + tr")))[0], `${palettes[theme][0]} under the yellow row`);
        await page.close();
    }
});

test("an adjective has a line over each group of cases, none between its names and its forms", async t => {
    for (const theme of [2, 5]) {
        const page = await app(t, theme);
        await forms(page, "нов", ".adj-table");
        for (const table of [0, 1]) {
            const names = await page.eval(LINES("tbody tr.case-row", table));
            assert.ok(names.length >= 3, `table ${table}: ${names.length}`);
            for (const cells of names) faint(cells, `${palettes[theme][0]} table ${table}`);
            const forms = await page.eval(`[...document.querySelectorAll(".adj-table")[${table}].querySelectorAll("tbody tr.case-row + tr td")].map(e => parseFloat(getComputedStyle(e).borderTopWidth))`);
            assert.ok(forms.length >= 3 && forms.every(w => w === 0), `table ${table}: ${forms}`);
        }
        await page.close();
    }
});

test("a verb has a line between its persons and none over the first", async t => {
    for (const theme of [2, 5]) {
        const page = await app(t, theme);
        await forms(page, "радити", "[data-section]");
        for (const id of ["present", "perfect"]) {
            const rows = await page.eval(LINES(`[data-section="${id}"] tbody tr`));
            assert.ok(rows.length >= 3, `${id}: ${rows.length}`);
            assert.ok(rows[0].every(c => c.width === 0), `${id} first: ${JSON.stringify(rows[0])}`);
            for (const cells of rows.slice(1)) faint(cells, `${palettes[theme][0]} ${id}`);
        }
        await page.close();
    }
});

// From the baseline of the hint words to that of the form: in the chosen design about the size
// of the form and a fifth; the hint words do not touch the form either.
const BASELINES = `(() => [...document.querySelectorAll('.forms-table td')].filter(td => td.querySelector('.form-ctx')).map(td => {
    const base = e => { const s = document.createElement('span'); s.style.cssText = 'display:inline-block;width:0;height:0;vertical-align:baseline';
        e.appendChild(s); const y = s.getBoundingClientRect().top; s.remove(); return y; };
    const ctx = td.querySelector('.form-ctx'), noun = td.querySelector('.form-noun');
    return { text: td.textContent, gap: base(noun) - base(ctx), size: parseFloat(getComputedStyle(noun).fontSize) };
}))()`;

test("the hint words stand right above their form", async t => {
    const page = await app(t);
    await page.send("Emulation.setDeviceMetricsOverride", { width: 390, height: 844, deviceScaleFactor: 2, mobile: true });
    for (const word of ["кућа", "брат", "град"]) {
        await forms(page, word);
        const cells = await page.eval(BASELINES);
        assert.ok(cells.length >= 10, `${word}: ${cells.length}`);
        for (const c of cells) {
            assert.equal(c.size, 17, `${word} «${c.text}»`);
            assert.ok(c.gap <= c.size * 1.2 && c.gap >= c.size * 0.9, `${word} «${c.text}»: ${c.gap} for ${c.size}`);
        }
        await home(page);
    }
});
