// The seasonal look: snow on the card and on the surfaces of the card screen that face up in
// winter, a garland on the card at New Year, and the icon of the season in the tab. The counterpart of data/Season.kt and ReciCore's Season.swift; the
// dates are checked against tests/seasons.json on all three.

// The season of a date (month 1..12): "" for none, "snow" from 1 December to the end of
// February, "garland" on top of the snow from 15 December to 15 January, both days counted.
// Spring, summer and autumn come here later, under the same setting.
export function seasonOf(year, month, day) {
    if ((month === 12 && day >= 15) || (month === 1 && day <= 15)) return "garland";
    if (month === 12 || month <= 2) return "snow";
    return "";
}

// The date of the device; the UI tests set window.reciToday ("YYYY-MM-DD") instead, so that
// no test depends on the day it runs.
export function today() {
    const fake = globalThis.reciToday;
    if (fake) {
        const [year, month, day] = fake.split("-").map(Number);
        return { year, month, day };
    }
    const now = new Date();
    return { year: now.getFullYear(), month: now.getMonth() + 1, day: now.getDate() };
}

// The season shown now: none with the setting «Сезонное оформление» off.
export function current(on) {
    if (!on) return "";
    const { year, month, day } = today();
    return seasonOf(year, month, day);
}

// The icon of the season in the tab; the installed app keeps the icon of the manifest.
export const iconFile = season => (season ? `icon-192-${season}.png` : "icon-192.png");

export function showIcon(season) {
    const link = document.querySelector('link[rel="icon"]');
    const file = iconFile(season);
    if (link && link.getAttribute("href") !== file) link.setAttribute("href", file);
}

// --- The drawing ---------------------------------------------------------------------------

// The same drift every time: a fixed seed for its lumps and drips.
function random(seed) {
    return () => (seed = (seed * 16807) % 2147483647) / 2147483647;
}

const fmt = n => n.toFixed(1);

// The drift lying on the top edge of a card w wide: `above` over the edge, the lower edge 3.5px
// under it with drips of at most 9px onto the card, whose text starts 16px or more below and
// whose star 10px below. The ends lie on the rounded corners. Coordinates from the top of the
// drift. With a garland the drips give way to small lumps at the points where its wire hangs
// (`pins`, from the left of the card): there and at its ends the drift comes down to PINNED
// under the edge, and no lower.
export const PINNED = 5;

export function driftPath(w, above, pins = null) {
    const rnd = random(11);
    const E = above;
    const t = x => 2.5 + (above - 3) * Math.pow(Math.sin((Math.PI * x) / w), 0.6);
    let x = 14;
    let d = `M 12 ${fmt(E + 5)} Q 12 ${fmt(E - 2)} ${x} ${fmt(E - t(x))}`;
    while (x < w - 40) {
        const nx = Math.min(x + 26 + rnd() * 26, w - 16), mx = (x + nx) / 2;
        d += ` Q ${fmt(mx)} ${fmt(Math.max(0.3, E - t(mx) - 1.5 - rnd() * 2))} ${fmt(nx)} ${fmt(E - t(nx))}`;
        x = nx;
    }
    d += ` Q ${w - 12} ${fmt(E - 2)} ${w - 12} ${fmt(E + 5)}`;
    if (pins) {
        // Shallow scallops, at most 24px wide, between the lumps that hold the wire.
        const edge = (from, to) => {
            const k = Math.max(1, Math.ceil((from - to) / 24)), s = (from - to) / k;
            for (let i = 1; i <= k; i++) d += ` Q ${fmt(from - (i - 0.5) * s)} ${fmt(E + 5)} ${fmt(from - i * s)} ${fmt(E + 3.5)}`;
        };
        let bx = w - 16;
        for (const p of [...pins].reverse()) {
            edge(bx, p + 4);
            d += ` Q ${fmt(p)} ${fmt(E + 2 * PINNED - 3.5)} ${fmt(p - 4)} ${fmt(E + 3.5)}`;
            bx = p - 4;
        }
        edge(bx, 16);
        return d + " Z";
    }
    for (let bx = w - 16; bx > 18;) {
        const drip = rnd() < 0.3, nx = Math.max(bx - (drip ? 8 : 14 + rnd() * 10), 16);
        d += ` Q ${fmt((bx + nx) / 2)} ${fmt(E + (drip ? 7 + rnd() * 2 : 5))} ${fmt(nx)} ${fmt(E + 3.5)}`;
        bx = nx;
    }
    return d + " Z";
}

// A pile of snow w wide and at most h high lying on a flat top edge, from the left end of the
// pile: thicker to the left and tapering to the right, with a lump here and there, unlike from
// pile to pile (`seed`). The bottom lies on the edge at y = h; `fill` is the whole pile, `edge`
// its top outline only, so no line runs along the surface it lies on.
export function capPath(w, h, seed) {
    const rnd = random(seed);
    const n = Math.max(4, Math.round(w / 9));
    const p = [[0, h]];
    for (let i = 1; i < n; i++) {
        const u = i / n;
        const f = Math.pow(Math.sin(Math.PI * Math.pow(u, 0.6)), 0.6);
        const t = Math.min(h, h * f * (0.75 + 0.12 * rnd() + (rnd() < 0.3 ? 0.2 : 0)));
        p.push([w * u, h - t]);
    }
    p.push([w, h]);
    let d = `M 0 ${fmt(h)}`;
    for (let i = 1; i < n; i++) {
        const [x, y] = p[i], [nx, ny] = p[i + 1];
        d += i + 1 < n ? ` Q ${fmt(x)} ${fmt(y)} ${fmt((x + nx) / 2)} ${fmt((y + ny) / 2)}` : ` Q ${fmt(x)} ${fmt(y)} ${fmt(w)} ${fmt(h)}`;
    }
    return { edge: d, fill: d + " Z" };
}

// Where snow lies on the card screen besides the card: [what it lies on, start and length as
// parts of the straight top edge, the most height, seed]. Each pile is unlike the others.
const CAPS = [
    [".topbar .deck", 0.06, 0.62, 8, 3],
    [".topbar .icons", 0, 0.45, 7, 5],
    [".topbar .icons", 0.66, 0.25, 4.5, 9],
    [".controls .marks", 0, 0.45, 9, 13],
];

// The garland from the left corner of a card w wide to short of its star: the points where its
// wire hangs, from the left of the card. A light hangs in the middle of each span.
export function garlandPins(w) {
    const x0 = 24, x1 = w - 62, n = Math.max(3, Math.round((x1 - x0) / 38)), step = (x1 - x0) / n;
    return Array.from({ length: n + 1 }, (_, i) => x0 + i * step);
}

// A small six-armed snowflake of size s centred at x, y.
export function flakePath(x, y, s) {
    const r = s / 2;
    let d = "";
    for (let k = 0; k < 6; k++) {
        const a = (Math.PI / 3) * k + Math.PI / 2;
        d += `M ${fmt(x)} ${fmt(y)} L ${fmt(x + r * Math.cos(a))} ${fmt(y - r * Math.sin(a))} `;
        if (s >= 6) {
            const bx = x + r * 0.55 * Math.cos(a), by = y - r * 0.55 * Math.sin(a);
            for (const side of [-1, 1]) {
                const b = a + (side * Math.PI) / 4;
                d += `M ${fmt(bx)} ${fmt(by)} L ${fmt(bx + r * 0.4 * Math.cos(b))} ${fmt(by - r * 0.4 * Math.sin(b))} `;
            }
        }
    }
    return d.trim();
}

const LIGHTS = { light: ["#E5483D", "#E8B020", "#3C8FE0", "#3FA34D"], dark: ["#FF7A6E", "#FFD866", "#7CC4FF", "#8FE08F"] };

// Colours by the base of the palette on screen, so that every palette and Своя тема get them.
function colors(dark) {
    return dark
        ? { top: "#F4F8FC", low: "#BFD1E1", edge: "#8FA7BC", shadow: "rgba(0,0,0,.55)", flake: "#B4D2EC", wire: "#8A939C", lights: LIGHTS.dark }
        : { top: "#FFFFFF", low: "#C9DCEB", edge: "#7E9CB6", shadow: "rgba(40,70,100,.35)", flake: "#5F8DB8", wire: "#6E7780", lights: LIGHTS.light };
}

const svg = (w, h, body, style = "", attrs = "") =>
    `<svg width="${fmt(w)}" height="${fmt(h)}" viewBox="0 0 ${fmt(w)} ${fmt(h)}" style="${style}" ${attrs}>${body}</svg>`;

// Draws the season into its places around the card once the screen is laid out: .season-top
// before the card and .season-bottom after it, both of no height. Nothing of it takes a tap,
// and it lies only in the gaps around the card and in the top padding of the card.
export function decorate(root, dark) {
    const top = root.querySelector(".season-top"), bottom = root.querySelector(".season-bottom");
    const card = top?.nextElementSibling;
    if (!top || !card) return;
    const c = colors(dark);
    const r = card.getBoundingClientRect(), base = top.getBoundingClientRect();
    const w = r.width;
    // Over the edge the drift fills the gap under the top bar, short of what is in it.
    const bar = root.querySelector(".topbar");
    const barBottom = bar ? Math.max(...[...bar.querySelectorAll(".clock, .deck, .icons")].map(e => e.getBoundingClientRect().bottom)) : r.top - 10;
    const above = Math.max(3, Math.min(12, r.top - barBottom - 1));
    const h = above + 10;
    const pins = top.dataset.season === "garland" ? garlandPins(w) : null;
    let html = svg(w, h, `<defs><linearGradient id="season-snow" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stop-color="${c.top}"/><stop offset="1" stop-color="${c.low}"/></linearGradient></defs>
        <path class="season-drift" d="${driftPath(w, above, pins)}" fill="url(#season-snow)" stroke="${c.edge}" stroke-width="1.5"
            style="filter:drop-shadow(0 1px 1.5px ${c.shadow})"/>`,
        `left:0;top:${fmt(r.top - base.top - above)}px`);
    if (pins) {
        // The wire hangs from the lumps of the drift, its top on their outline; the lights hang
        // below it over the top padding of the card, a quarter larger where that is 20px or more:
        // their bottom is 0.5 + 7.9k under the wire's top.
        const pad = parseFloat(getComputedStyle(card.querySelector(".card-scroll") ?? card).paddingTop) || 0;
        const k = pad >= 20 ? 1.25 : 1, y = v => fmt(0.5 + v * k);
        let wire = `M ${fmt(pins[0])} 0.5`, lights = "";
        for (let i = 0; i + 1 < pins.length; i++) {
            const mx = (pins[i] + pins[i + 1]) / 2, color = c.lights[i % 4];
            wire += ` Q ${fmt(mx)} ${y(3.5)} ${fmt(pins[i + 1])} 0.5`;
            lights += `<rect x="${fmt(mx - 1.4 * k)}" y="${y(1.2)}" width="${fmt(2.8 * k)}" height="${fmt(1.8 * k)}" fill="${c.wire}"/>`
                + `<ellipse cx="${fmt(mx)}" cy="${y(5.2)}" rx="${fmt(2.3 * k)}" ry="${fmt(2.7 * k)}" fill="${color}" style="filter:drop-shadow(0 0 2px ${color})"/>`;
        }
        html += svg(w, 12, `<path class="season-garland" d="${wire}" fill="none" stroke="${c.wire}" stroke-width="1"/>${lights}`,
            `left:0;top:${fmt(r.top - base.top + PINNED + 0.75)}px`);
    }
    // The snowflakes lie in the gap under the card, short of what comes next. What comes next
    // may start with padding: the gap runs to the first thing drawn in it.
    const next = bottom?.nextElementSibling;
    const drawn = next ? [...next.querySelectorAll("*")] : [];
    const tops = (drawn.length ? drawn : next ? [next] : []).map(e => e.getBoundingClientRect()).filter(b => b.height > 0).map(b => b.top);
    const gap = Math.max(0, (tops.length ? Math.min(...tops) : r.bottom + 10) - r.bottom);
    const s = bottom ? Math.min(10, gap - 4) : 0;
    // Snow on the top edges of the chip of the words, of the buttons beside it and of the
    // answers: on the straight part of each edge, within the room over it, left of the
    // snowflakes.
    const over = b => Math.max(-Infinity, ...[...root.querySelectorAll(".card-wrap, .tip")].map(o => o.getBoundingClientRect())
        .filter(o => o.height > 0 && o.bottom <= b.top + 0.5).map(o => o.bottom));
    for (const [sel, from, len, most, seed] of CAPS) {
        const host = root.querySelector(sel);
        if (!host) continue;
        const b = host.getBoundingClientRect();
        if (b.height <= 0) continue;
        const rad = Math.min(parseFloat(getComputedStyle(host).borderTopLeftRadius) || 0, b.height / 2);
        const straight = b.width - 2 * rad;
        const x0 = b.left + rad + from * straight;
        let x1 = x0 + len * straight;
        if (sel.includes("marks") && s >= 4) x1 = Math.min(x1, r.left + w * 0.68 - s / 2 - 8);
        // Over the top bar the room runs from its top, elsewhere from what lies above, 1px off.
        const room = b.top - (sel.includes("topbar") ? host.closest(".topbar").getBoundingClientRect().top : over(b));
        const ch = Math.min(most, room - (sel.includes("topbar") ? 1 : 3));
        if (x1 - x0 < 8 || ch < 2.5) continue;
        const { fill, edge } = capPath(x1 - x0, ch, seed);
        html += svg(x1 - x0, ch, `<path class="season-cap" d="${fill}" fill="url(#season-snow)"/>`
            + `<path class="season-cap-edge" d="${edge}" fill="none" stroke="${c.edge}" stroke-width="1.3" stroke-linecap="round"/>`,
            `left:${fmt(x0 - base.left)}px;top:${fmt(b.top - base.top - ch)}px`, `data-on="${sel.split(" ")[1].slice(1)}"`);
    }
    top.innerHTML = html;
    if (!bottom) return;
    // Three snowflakes in the right part of the gap under the card, in its middle, 4px at least.
    let below = "";
    if (s >= 4) {
        const y = gap / 2;
        const body = [[0.68, s], [0.79, Math.max(4, s - 2)], [0.9, Math.max(4, s - 1)]]
            .map(([f, z]) => `<path class="season-flake" d="${flakePath(w * f, y, z)}" fill="none" stroke="${c.flake}" stroke-width="1.3" stroke-linecap="round"/>`)
            .join("");
        below += svg(w, gap, body, `left:0;top:${fmt(r.bottom - bottom.getBoundingClientRect().top)}px`);
    }
    bottom.innerHTML = below;
}
