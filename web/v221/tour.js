// A tour over the real screen (tours.js), the counterpart of ui/Tour.kt: the screen dimmed, a
// white ring around each target, a white arrow to it from its tip, and the main tip with the
// buttons. The screen under it takes no pointer and no key (#app is inert) and is hidden from a
// screen reader; Escape and Back skip the tour.
//
// The screens mark their targets with data-tour="<id>" (data-tour-label: the text a tip names
// with %s; data-tour-bring="no": a row in a sideways scroll, which a tour must not move). The
// layer lives outside #app, which render() rebuilds: it measures the targets again after each
// render and on a resize.

import * as R from "./repo.js";
import * as Decks from "./decks.js";
import * as SC from "./search.js";
import * as Lm from "./lemmas.js";
import { t } from "./decks.js";
import { prefs } from "./store.js";
import * as Tours from "./tours.js";
import * as L from "./tour-layout.js";

const PAD_H = 14;
const PAD_V = 10;
const BETWEEN = 8;
// The widest a tip at a target gets: the width of one on a phone, also on a computer's screen,
// where a tip as wide as the screen would be one long line.
const TIP_MAX = 360;
// How long a step waits for its targets: one still being worked out (the word of an example
// waits for the cards the words open), and any other.
const PENDING_MS = 10000;
const MISSING_MS = 2000;
// A table of an article must stay wider than the screen this long to bring the tour of an
// article: one that is wide for a moment while the fonts come in brings none.
const WIDE_SETTLED_MS = 500;

let deps = null;
// tours.json, once fetched; null until then.
let content = null;
// The news of an update were checked: no tour comes before, so none comes under them.
let newsChecked = false;

// The tour on screen: its id, the depth of its screen in the stack (1, the card), its step, the
// turn of the step when its targets are too far apart to be in view together, the targets the
// earlier turns showed, the screen of the turn when the layout splits it, whether the tip on how
// to see the tours again is up after a skip, and the tours the tips seen cover.
let run = null;
// The depth of the article of the reference opened, whose tour waits for a wide table.
let armed = null;
// The card tour the help asked for, done or not: it starts once the card is in front.
let forced = null;
// A screen opened before the tours came (tours.json, slow on a slow phone): its tour starts
// when they come, if the screen is still in front. { id, depth }.
let early = null;
// The tours closed in this page without being done, as nothing of them was on screen: not
// started again at each render, but on the next start of the app or "Show the tours again".
const missed = new Set();
// The entry of the history a running tour pushed, which Back takes off as a skip; and the ones
// taken off by the app when a tour ends, whose popstate is not a Back of the user.
let guard = false;
let ignore = 0;

// `deps`: root (#app), depth() of the stack, scene() for Tours.due, screen() (the entry on top),
// current() (the card of the user), redraw(), pending(id) (a target still being worked out),
// ended() (a tour is gone, the screen may take the focus back).
export function init(d) {
    deps = d;
    addEventListener("resize", () => run && refresh());
    document.fonts?.ready.then(() => run && refresh());
    document.addEventListener("keydown", onKey, true);
}

// A tour may start on the card without the user doing anything: only then do tours.json and the
// end of the news draw the screen again. Any other drawing would replace the buttons under a
// finger that is pressing them.
function mayStart() {
    const s = Tours.load();
    return !!forced || (!!s && (!s.done.includes(Tours.CARD) || !s.done.includes(Tours.ARTICLE)));
}

export function loaded(c) {
    content = c;
    const e = early;
    early = null;
    if (e && deps.depth() === e.depth) opened(e.id, e.depth);
    if (!run && mayStart()) deps.redraw();
}

export function newsDone() {
    newsChecked = true;
    if (mayStart()) deps.redraw();
}

const tour = id => content?.tours.find(x => x.id === id);

export const running = () => run;

// The card tour waits or runs: the strip on the statistics waits for it too.
export const holds = () => !!run || Tours.holdsOffer(Tours.load(), false);

// The card the card tour is shown on: one of the deck's with all the steps speak of, short
// enough to show its flag; any card will do if the deck lacks it.
export function demoWord() {
    if (run?.id !== Tours.CARD) return null;
    return R.word(content?.demo?.[Decks.current().id] ?? "") ?? null;
}

// --- What the deck, the settings and the screen have, for the needs of the steps ---

function listHas(category, s) {
    const cards = R.words.filter(w => R.inCategory(w, category));
    const word = cards.some(w => !R.isArticle(w));
    if (word) s.add("listWord");
    if (category === "M:fav" && cards.length) s.add("favs");
    if (category === "M:fav" && word) s.add("favWord");
}

function has(w, screen) {
    const d = Decks.current(), s = new Set();
    if (R.topics.length) s.add("reference");
    if (R.words.some(w => w.pos === "phrase")) s.add("phrases");
    if (prefs.useMarks) s.add("marks");
    if (prefs.reviewKnown) s.add("review");
    if (d.target === "sr") s.add("sr");
    if (prefs.accentMode === 0) s.add("fullAccents");
    if (prefs.accentKey) s.add("accentKey");
    const p = Decks.searched();
    if (Decks.searchLetters().length && SC.effectiveDir(prefs.searchDir, prefs.searchByMeaning, p.target, p.native) !== p.native) s.add("letters");
    if (Tours.load()?.done.includes(Tours.LIST)) s.add("listDone");
    if (Lm.otherDeck(d, Decks.all)) s.add("otherDeck");
    if (screen?.name === "list") listHas(screen.arg, s);
    if (!w) return s;
    if (R.inlineLinkFor(w) || R.linksFor(w).length) s.add("topic");
    if (R.comparesFor(w).length) s.add("compare");
    if (R.formsOf(w)) s.add("forms");
    if (w.examples.length) s.add("word");
    if (d.target === "sr" && prefs.accentMode === 0 && prefs.accentKey && w.acc) s.add("accents");
    return s;
}

// The card a tour speaks of: the demo card of the card tour, else the user's.
const cardOf = id => (id === Tours.CARD ? demoWordFor() ?? deps.current() : deps.current());
const demoWordFor = () => R.word(content?.demo?.[Decks.current().id] ?? "") ?? null;

const stepsOf = id => Tours.steps(tour(id), has(id === Tours.CARD || id === Tours.ARTICLE ? cardOf(id) : null, deps.screen()));

// --- Starting and ending ---

function begin(id, depth) {
    armed = null;
    forced = null;
    run = { id, depth, step: 0, part: 0, group: 0, skipped: false, seen: [], covers: [] };
    settling = null;
    if (!guard) {
        history.pushState({ depth, tour: true }, "");
        guard = true;
    }
    deps.root.inert = true;
    settled = null;
    deps.redraw();
}

// The help asked for this tour on the screen just opened at that depth, done or not.
export function start(id, depth) {
    if (!content || !tour(id)) return;
    missed.delete(id);
    begin(id, depth);
}

// The help asked for the card tour: it starts once the card is back in front.
export function startOnCard() {
    missed.delete(Tours.CARD);
    forced = Tours.CARD;
}

// The user opened a screen in the app, at that depth of the stack: its tour starts if it is
// due. The tour of an article of the reference only waits for a wide table.
export function opened(id, depth) {
    armed = null;
    early = null;
    if (!content) early = id ? { id, depth } : null;
    if (!id || run || !content) return;
    if (Tours.opened(Tours.load(), false, id, true) === null || missed.has(id)) return;
    if (id === Tours.TOPIC) armed = depth;
    else begin(id, depth);
}

// Back or a deck switch changed the screen: the article waits no more.
export function disarm() {
    armed = null;
    early = null;
}

// Done: the tour does not come again.
function end() {
    Tours.save(Tours.finished(Tours.load(), run.id, run.covers));
    gone();
}

// Skipped: done as well, and the tip on how to see it again comes up.
function skip() {
    Tours.save(Tours.finished(Tours.load(), run.id, run.covers));
    run = { ...run, skipped: true };
    deps.redraw();
}

// The tip after a skip is closed; or the tour is left without being done, as nothing of it is
// on this screen.
function close(done = true) {
    if (!done) missed.add(run.id);
    gone();
}

function gone() {
    run = null;
    settled = null;
    settling = null;
    deps.root.inert = false;
    hide();
    if (guard) {
        guard = false;
        ignore++;
        history.back();
    }
    deps.ended();
    deps.redraw();
}

// "Show the tours again": every tour waits again; the card tour starts once the card is in front.
export function again() {
    Tours.save(Tours.again());
    missed.clear();
    armed = null;
}

// A popstate: true when it was the tour's. Back during a tour skips it, and on the tip after a
// skip closes the tip.
export function popped(state) {
    if (ignore > 0) {
        ignore--;
        deps.redraw();
        return true;
    }
    if (!run) return false;
    if (state?.tour) return true;
    guard = false;
    if (run.skipped) {
        close();
    } else {
        skip();
        history.pushState({ depth: run.depth, tour: true }, "");
        guard = true;
    }
    return true;
}

function onKey(ev) {
    if (!run) return;
    if (ev.key === "Escape") {
        ev.preventDefault();
        ev.stopPropagation();
        if (run.skipped) close();
        else skip();
    } else if (ev.key === "Enter" && ev.target === layer?.querySelector(".tour-main")) {
        ev.preventDefault();
        layer.querySelector(".tour-next")?.click();
    }
}

// --- After each render of the app ---

export function afterRender() {
    if (run) {
        if (run.depth !== deps.depth()) close(false);
        else refresh();
        return;
    }
    if (ignore > 0 || !content) return;
    const screen = deps.screen();
    if (armed !== null && armed === deps.depth() && screen?.name === "topic") watchTable();
    trigger();
}

// The card or the article tour, when its time comes (Tours.due).
function trigger() {
    const screen = deps.screen();
    const onCard = deps.depth() === 1 && screen?.name === "card" && !screen.report && !screen.legend;
    if (forced && onCard && !deps.scene().busy) return begin(forced, 1);
    const s = Tours.load();
    if (!s || !newsChecked) return;
    const current = deps.current();
    const article = !!current && R.isArticle(current);
    const shown = [];
    if (!s.done.includes(Tours.CARD) && !missed.has(Tours.CARD) && stepsOf(Tours.CARD).length) shown.push(Tours.CARD);
    if (article && !s.done.includes(Tours.ARTICLE) && !missed.has(Tours.ARTICLE) && stepsOf(Tours.ARTICLE).length) shown.push(Tours.ARTICLE);
    const id = Tours.due(s, false, { ...deps.scene(), onCard, article, shown });
    if (id) begin(id, 1);
}

// The first table of the article on screen wider than the screen, if any.
const wideTable = () => [...deps.root.querySelectorAll(".topic .g-table")].find(e => e.scrollWidth - e.clientWidth > PAD_H / 2) ?? null;

let tableTimer = 0;

function watchTable() {
    clearTimeout(tableTimer);
    if (!wideTable()) return;
    const at = armed;
    tableTimer = setTimeout(() => {
        if (!run && armed === at && deps.depth() === at && deps.screen()?.name === "topic" && wideTable()) begin(Tours.TOPIC, at);
    }, WIDE_SETTLED_MS);
}

// --- The targets on screen ---

function anchor(id) {
    if (id === "topic.table") return wideTable()?.querySelector("thead") ?? null;
    return deps.root.querySelector(`[data-tour="${id}"]`);
}

// The part of an element in view: inside the window and every ancestor that clips it.
function visible(el) {
    let r = el.getBoundingClientRect();
    let box = { l: r.left, t: r.top, r: r.right, b: r.bottom };
    const cut = o => (box = { l: Math.max(box.l, o.l), t: Math.max(box.t, o.t), r: Math.min(box.r, o.r), b: Math.min(box.b, o.b) });
    for (let p = el.parentElement; p && p !== document.body; p = p.parentElement) {
        const s = getComputedStyle(p);
        if (s.overflowX !== "visible" || s.overflowY !== "visible") {
            const q = p.getBoundingClientRect();
            cut({ l: q.left + p.clientLeft, t: q.top + p.clientTop, r: q.left + p.clientLeft + p.clientWidth, b: q.top + p.clientTop + p.clientHeight });
        }
    }
    cut({ l: 0, t: 0, r: innerWidth, b: innerHeight });
    return { box, whole: r };
}

const sizeOf = b => ({ w: Math.max(0, b.r - b.l), h: Math.max(0, b.b - b.t) });

// The label a tip names with %s: the short one a narrow row of buttons shows.
function label(id) {
    const el = anchor(id);
    if (!el) return "";
    return (el.closest(".tight") && el.dataset.brief) || el.dataset.tourLabel || "";
}

const frame = () => new Promise(r => requestAnimationFrame(() => r()));
const sleep = ms => new Promise(r => setTimeout(r, ms));

async function waitFor(f, ms) {
    const end = Date.now() + ms;
    while (!f() && Date.now() < end) await sleep(50);
}

// --- The step on screen ---

// The targets of the step settled: which of them this turn shows, which never came. Kept with
// the key of the step and turn it was worked out for.
let settled = null;
let settling = null;

const keyOf = r => `${r.id}|${r.step}|${r.group}|${r.skipped}`;

function refresh() {
    const r = run;
    const steps = stepsOf(r.id);
    // Nothing of it is left here: it goes, not done, and comes when there is something to show.
    if (!steps.length && !r.skipped) return close(false);
    const at = Math.min(r.step, steps.length - 1);
    const step = r.skipped ? null : steps[at];
    // After a skip the card points at the gear; another screen has none, and says the way in
    // words alone.
    const onCard = r.id === Tours.CARD || r.id === Tours.ARTICLE;
    const ids = step ? step.tips.map(p => p.anchor) : onCard ? ["card.settings"] : [];
    const key = keyOf(r);
    if (settled?.key !== key) {
        draw(null);
        if (settling !== key) settle(key, ids, r.seen);
        return;
    }
    const { inView, gone: lost } = settled;
    // Targets left for another turn of this step.
    const more = ids.some(id => !r.seen.includes(id) && !inView.includes(id) && !lost.includes(id));
    // None of the targets of the step came, and it has no text of its own: on to the next step,
    // or the tour goes, not done, if it showed nothing at all.
    if (step && !inView.length && !step.main?.trim()) {
        if (more) next(1, steps.length, true, []);
        else if (at < steps.length - 1) next(1, steps.length);
        else if (at === 0 && r.group === 0) close(false);
        else end();
        return;
    }
    // The tips seen cover other tours (the tick of the lists, told in the favourites).
    const covers = (step?.tips ?? []).filter(p => inView.includes(p.anchor)).flatMap(p => p.covers ?? []);
    if (covers.some(c => !r.covers.includes(c))) run = { ...r, covers: [...new Set([...r.covers, ...covers])] };
    show(steps, at, step, ids, inView, more, onCard);
}

async function settle(key, ids, seen) {
    settling = key;
    const left = ids.filter(id => !seen.includes(id));
    const stale = () => !run || keyOf(run) !== key || settling !== key;
    await waitFor(() => stale() || !left.some(id => deps.pending(id)), PENDING_MS);
    await waitFor(() => stale() || left.every(id => anchor(id)), MISSING_MS);
    if (stale()) return;
    // The first target is brought into view last, so that it is surely in view.
    for (const id of [...left].reverse()) {
        const el = anchor(id);
        if (el && el.dataset.tourBring !== "no") el.scrollIntoView({ block: "nearest", inline: "nearest" });
    }
    await frame();
    await frame();
    if (stale()) return;
    // Targets that never came are left out of the step. One scrolled out of view is there, out
    // of sight: it waits for another turn, with the ones after it.
    let gone = left.filter(id => !anchor(id));
    const inView = left.filter(id => !gone.includes(id)).filter((id, i) => {
        const { box, whole } = visible(anchor(id));
        const s = sizeOf(box);
        return s.w >= 1 && s.h >= 1 && (i === 0 || (s.w >= whole.width - 1 && s.h >= whole.height - 1));
    });
    // Not even the first target came into view: another turn would show nothing again.
    if (!inView.length) gone = left;
    settled = { key, inView, gone };
    settling = null;
    refresh();
}

// "Next": the next screen of the turn, the next turn of the step, or the next step. `parts`:
// the screens of this turn; `more`: targets of the step are left for another turn; `shown`: the
// targets this turn showed.
function next(parts, steps, more = false, shown = []) {
    const r = run;
    if (r.part + 1 < parts) run = { ...r, part: r.part + 1 };
    else if (more) run = { ...r, group: r.group + 1, part: 0, seen: [...r.seen, ...shown] };
    else if (r.step + 1 < steps) run = { ...r, step: r.step + 1, part: 0, group: 0, seen: [] };
    else return end();
    deps.redraw();
}

// --- Drawing ---

let layer = null;
let lastSpoken = "";
let lastFocus = "";
let liveTimer = 0;
// How long a step stays in the live region, which stands after the buttons: a screen reader that
// goes on through the tour would read the whole step a second time there.
const SAID_MS = 7000;
// The placements of the last layout, kept while nothing they depend on changes.
let cache = { sig: "", placements: [] };

const ESC = { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" };
const esc = s => String(s).replace(/[&<>"]/g, c => ESC[c]);

// A text of tours.json with its **bold** parts.
const html = s => s.split("**").map((p, i) => (i % 2 ? `<b>${esc(p)}</b>` : esc(p))).join("");
const plain = s => s.replaceAll("**", "");

function ensureLayer() {
    if (layer) return layer;
    layer = document.createElement("div");
    layer.className = "tour-layer";
    layer.hidden = true;
    layer.setAttribute("role", "dialog");
    layer.setAttribute("aria-modal", "true");
    layer.innerHTML = `<svg class="tour-scrim" aria-hidden="true"></svg><div class="tour-tips" aria-hidden="true"></div>
        <div class="tour-main" tabindex="-1" role="group"><div class="tour-texts"></div>
            <div class="tour-buttons"><button class="tour-skip"></button><span class="tour-count" aria-hidden="true"></span><button class="tour-next"></button></div></div>
        <div class="sr-only" aria-live="polite" data-tour-live></div>
        <div class="tour-tip tour-measure" aria-hidden="true"></div>`;
    // Every press stops here; after a skip, one tap anywhere closes the tip.
    layer.addEventListener("click", ev => {
        if (!run || ev.target.closest("button")) return;
        if (run.skipped) close();
    });
    layer.querySelector(".tour-skip").addEventListener("click", () => run && !run.skipped && skip());
    layer.addEventListener("contextmenu", ev => ev.preventDefault());
    document.body.append(layer);
    return layer;
}

function hide() {
    if (!layer) return;
    layer.hidden = true;
    delete layer.dataset.shown;
    delete layer.dataset.said;
    lastSpoken = "";
    lastFocus = "";
    cache = { sig: "", placements: [] };
}

// The safe area of the screen, from the insets of the page.
function insets() {
    const probe = document.createElement("div");
    probe.style.cssText = "position:fixed;visibility:hidden;padding:env(safe-area-inset-top) env(safe-area-inset-right) env(safe-area-inset-bottom) env(safe-area-inset-left)";
    document.body.append(probe);
    const s = getComputedStyle(probe);
    const out = { top: parseFloat(s.paddingTop) || 0, right: parseFloat(s.paddingRight) || 0, bottom: parseFloat(s.paddingBottom) || 0, left: parseFloat(s.paddingLeft) || 0 };
    probe.remove();
    return out;
}

// The size of a text in a tip, at most maxW wide with its padding. `whole`: a tip of a target,
// which must not break a word; the main tip takes any width.
function measure(text, maxW, whole = false) {
    const m = layer.querySelector(".tour-measure");
    m.style.maxWidth = `${maxW}px`;
    m.innerHTML = text;
    if (whole && m.scrollWidth > m.clientWidth + 0.5) return { w: maxW, h: 100000 };
    const r = m.getBoundingClientRect();
    return { w: Math.min(maxW, Math.ceil(r.width)), h: Math.ceil(r.height) };
}

// The scrim only, while the targets are measured; or the step.
function draw(p) {
    ensureLayer();
    layer.hidden = false;
    layer.setAttribute("aria-label", t("Тур по экрану"));
    const svg = layer.querySelector(".tour-scrim");
    const W = innerWidth, H = innerHeight;
    svg.setAttribute("width", W);
    svg.setAttribute("height", H);
    svg.setAttribute("viewBox", `0 0 ${W} ${H}`);
    const radius = b => Math.min(Math.min(b.w, b.h) / 2, L.CORNER);
    const rings = p?.rings ?? [];
    const arrows = p?.arrows ?? [];
    const rect = (b, extra) => `<rect x="${b.l}" y="${b.t}" width="${b.w}" height="${b.h}" rx="${radius(b)}" ${extra}/>`;
    // An open head along the end of the curve.
    const heads = arrows.map(a => {
        const dx = a.to.x - a.via.x, dy = a.to.y - a.via.y, len = Math.hypot(dx, dy);
        if (len <= 0.01) return "";
        const ux = dx / len, uy = dy / len, back = 8, half = 5;
        return `<path class="tour-head" d="M${a.to.x - ux * back - uy * half},${a.to.y - uy * back + ux * half} L${a.to.x},${a.to.y} L${a.to.x - ux * back + uy * half},${a.to.y - uy * back - ux * half}"/>`;
    });
    svg.innerHTML = `<defs><mask id="tour-holes"><rect width="${W}" height="${H}" fill="#fff"/>${rings.map(b => rect(b, 'fill="#000"')).join("")}</mask></defs>
        <rect class="tour-dim" width="${W}" height="${H}" mask="url(#tour-holes)"/>
        ${rings.map(b => rect(b, 'class="tour-glow"')).join("")}
        ${rings.map((b, n) => rect(b, `class="tour-ring" data-ring="${esc(p.ids[n])}"`)).join("")}
        ${arrows.map(a => `<path class="tour-arrow" d="M${a.from.x},${a.from.y} Q${a.via.x},${a.via.y} ${a.to.x},${a.to.y}"/>`).join("")}${heads.join("")}`;
    if (!p) {
        layer.querySelector(".tour-tips").innerHTML = "";
        layer.querySelector(".tour-main").hidden = true;
        delete layer.dataset.shown;
    }
}

const place = (el, b) => Object.assign(el.style, { left: `${b.l}px`, top: `${b.t}px`, width: `${b.w}px`, height: `${b.h}px` });

function show(steps, at, step, ids, inView, more, onCard) {
    const r = run;
    const ar = L.area(innerWidth, innerHeight, insets());
    // The targets found on screen.
    const found = ids.map((id, i) => i).filter(i => inView.includes(ids[i]) && anchor(ids[i]) && (s => s.w >= 1 && s.h >= 1)(sizeOf(visible(anchor(ids[i])).box)));
    const boxes = found.map(i => {
        const b = visible(anchor(ids[i])).box;
        return new L.Box(b.l, b.t, b.r, b.b);
    });
    const skipText = t(content.skip);
    const tipText = p => (p.text.includes("%s") ? t(p.text, label(p.anchor)) : t(p.text));
    const tips = step ? found.map(i => tipText(step.tips[i])) : onCard ? [skipText] : [];
    const mainText = !step && !onCard ? skipText : step?.main?.trim() ? t(step.main) : null;
    const paragraphs = merged => [...(mainText ? [mainText] : []), ...merged.map(i => tips[i])];

    const buttonsH = Math.max(44, measure(esc(t("Пропустить")), 10000).h - 2 * PAD_V + 20);
    const sig = JSON.stringify([ar, boxes, tips, mainText, buttonsH]);
    if (cache.sig !== sig) {
        const placements = L.place(ar, boxes, (i, w) => measure(html(tips[i]), Math.min(w, TIP_MAX), true), (w, merged) => {
            const texts = paragraphs(merged).map(s => measure(html(s), w).h - 2 * PAD_V);
            return { w, h: 2 * PAD_V + texts.reduce((a, b) => a + b, 0) + BETWEEN * texts.length + buttonsH };
        }, mainText === null && boxes.length === 1);
        cache = { sig, placements };
    }
    const { placements } = cache;
    const p = placements[Math.min(r.part, placements.length - 1)];
    const shownIds = p.targets.map(n => ids[found[n]]);
    draw({ ...p, ids: shownIds });

    // The tips at their targets, said with the main tip.
    const tipsAt = layer.querySelector(".tour-tips");
    tipsAt.replaceChildren();
    p.targets.forEach((n, k) => {
        if (!p.tips[k]) return;
        const el = document.createElement("div");
        el.className = "tour-tip";
        el.dataset.tip = ids[found[n]];
        el.innerHTML = html(tips[n]);
        place(el, p.tips[k]);
        tipsAt.append(el);
    });

    const last = r.skipped || (at === steps.length - 1 && r.part >= placements.length - 1 && !more);
    const main = layer.querySelector(".tour-main");
    main.hidden = false;
    place(main, p.main);
    const texts = main.querySelector(".tour-texts");
    texts.innerHTML = paragraphs(p.merged).map(s => `<p>${html(s)}</p>`).join("") +
        `<span class="sr-only">${p.tips.map((b, k) => (b ? esc(plain(tips[p.targets[k]])) : "")).filter(Boolean).join(" ")}</span>`;
    texts.classList.toggle("scroll", p.scroll);
    texts.classList.toggle("none", !paragraphs(p.merged).length);
    const buttons = main.querySelector(".tour-buttons");
    buttons.style.height = `${buttonsH}px`;
    const nextButton = main.querySelector(".tour-next");
    nextButton.textContent = r.skipped ? t("Понятно") : last ? t("Готово") : t("Дальше");
    nextButton.onclick = () => {
        if (!run) return;
        if (run.skipped) close();
        else if (!last) next(placements.length, steps.length, more, inView);
        else end();
    };
    const skipButton = main.querySelector(".tour-skip");
    skipButton.hidden = r.skipped;
    skipButton.textContent = t("Пропустить");
    // The count of the steps goes first when the buttons have no room for it, then «Пропустить»
    // gets less room, never the main button.
    const count = main.querySelector(".tour-count");
    count.textContent = !r.skipped && steps.length > 1 ? `${at + 1} / ${steps.length}` : "";
    count.hidden = false;
    if (skipButton.scrollWidth > skipButton.clientWidth + 0.5 || buttons.scrollWidth > buttons.clientWidth + 0.5) count.hidden = true;
    main.setAttribute("aria-label", count.textContent && !count.hidden ? t("Шаг %d из %d", at + 1, steps.length) : t("Тур по экрану"));

    // The whole step for a screen reader: the main text, then the tips, those in the main tip
    // and those at their targets, in their order; and the focus on the main tip at each step.
    const spoken = [...paragraphs(p.merged), ...p.tips.map((b, k) => (b ? tips[p.targets[k]] : null)).filter(Boolean)].map(plain).join("\n");
    const live = layer.querySelector("[data-tour-live]");
    const focusKey = `${keyOf(r)}|${r.part}`;
    if (spoken !== lastSpoken || focusKey !== lastFocus) {
        lastSpoken = spoken;
        live.textContent = "";
        clearTimeout(liveTimer);
        liveTimer = setTimeout(() => {
            if (!run) return;
            live.textContent = spoken;
            layer.dataset.said = focusKey;
            liveTimer = setTimeout(() => (live.textContent = ""), SAID_MS);
        }, 50);
    }
    if (focusKey !== lastFocus) {
        lastFocus = focusKey;
        main.focus({ preventScroll: true });
    }
    // For the tests: the step and the screen of it on show; said: once it is in the live region.
    layer.dataset.shown = focusKey;
}

// For the tests: the layout of the step on screen, and the targets of each step of the tour.
export function shownLayout() {
    return cache.placements.length && run ? { part: run.part, placements: cache.placements } : null;
}

export const plan = () => (run ? stepsOf(run.id).map(s => s.tips.map(p => p.anchor)) : null);
