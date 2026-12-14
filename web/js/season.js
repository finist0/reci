// The seasonal look: snow on the card in winter, a garland over it at New Year, and the icon of
// the season in the tab. The counterpart of data/Season.kt and ReciCore's Season.swift; the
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
// drift.
export function driftPath(w, above) {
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
    for (let bx = w - 16; bx > 18;) {
        const drip = rnd() < 0.3, nx = Math.max(bx - (drip ? 8 : 14 + rnd() * 10), 16);
        d += ` Q ${fmt((bx + nx) / 2)} ${fmt(E + (drip ? 7 + rnd() * 2 : 5))} ${fmt(nx)} ${fmt(E + 3.5)}`;
        bx = nx;
    }
    return d + " Z";
}

// The low hill under the left part of a card, h high, from its bottom edge: the text of a long card
// runs on under that edge.
export function hillPath(w, h) {
    let d = "M 0 0";
    for (let x = 0; x < w - 30; x += 26) d += ` Q ${x + 13} ${fmt(h - (x % 52 ? 1.5 : 0))} ${x + 26} ${fmt(h - 2.5)}`;
    return d + ` Q ${w - 8} ${fmt(h - 2.5)} ${w} 0 Z`;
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

const svg = (w, h, body, style = "") =>
    `<svg width="${fmt(w)}" height="${fmt(h)}" viewBox="0 0 ${fmt(w)} ${fmt(h)}" style="${style}">${body}</svg>`;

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
    let html = svg(w, h, `<defs><linearGradient id="season-snow" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stop-color="${c.top}"/><stop offset="1" stop-color="${c.low}"/></linearGradient></defs>
        <path class="season-drift" d="${driftPath(w, above)}" fill="url(#season-snow)" stroke="${c.edge}" stroke-width="1.5"
            style="filter:drop-shadow(0 1px 1.5px ${c.shadow})"/>`,
        `left:0;top:${fmt(r.top - base.top - above)}px`);
    if (top.dataset.season === "garland") {
        // From the left corner to short of the star: the wire on the edge, the lights on the
        // top padding of the card, no lower than 13px.
        const x0 = 24, x1 = w - 62, n = Math.max(3, Math.round((x1 - x0) / 38)), step = (x1 - x0) / n;
        let wire = `M ${x0} 2`, lights = "";
        for (let i = 0; i < n; i++) {
            const a = x0 + i * step, mx = a + step / 2, color = c.lights[i % 4];
            wire += ` Q ${fmt(mx)} 9 ${fmt(a + step)} 2`;
            lights += `<rect x="${fmt(mx - 1.6)}" y="4.6" width="3.2" height="2.4" fill="${c.wire}"/>`
                + `<ellipse cx="${fmt(mx)}" cy="10" rx="2.9" ry="3.6" fill="${color}" style="filter:drop-shadow(0 0 2.5px ${color})"/>`;
        }
        html += svg(w, 16, `<path class="season-garland" d="${wire}" fill="none" stroke="${c.wire}" stroke-width="1"/>${lights}`,
            `left:0;top:${fmt(r.top - base.top - 3)}px`);
    }
    top.innerHTML = html;
    if (!bottom) return;
    // The hill and the snowflakes fill the gap under the card, short of what comes next.
    // What comes next may start with padding: the gap runs to the first thing drawn in it.
    const next = bottom.nextElementSibling;
    const drawn = next ? [...next.querySelectorAll("*")] : [];
    const tops = (drawn.length ? drawn : next ? [next] : []).map(e => e.getBoundingClientRect()).filter(b => b.height > 0).map(b => b.top);
    const gap = Math.max(0, (tops.length ? Math.min(...tops) : r.bottom + 10) - r.bottom);
    const hh = Math.min(10, gap - 2), hw = Math.round(w * 0.55);
    let below = hh < 3 ? "" : svg(hw, hh, `<path class="season-hill" d="${hillPath(hw, hh)}" fill="url(#season-snow)" stroke="${c.edge}" stroke-width="1.3"/>`,
        `left:18px;top:${fmt(r.bottom - bottom.getBoundingClientRect().top + 1)}px`);
    // Three snowflakes to the right of the hill, in the middle of the gap, 4px at least.
    const s = Math.min(10, gap - 4);
    if (s >= 4) {
        const y = gap / 2;
        const body = [[0.68, s], [0.79, Math.max(4, s - 2)], [0.9, Math.max(4, s - 1)]]
            .map(([f, z]) => `<path class="season-flake" d="${flakePath(w * f, y, z)}" fill="none" stroke="${c.flake}" stroke-width="1.3" stroke-linecap="round"/>`)
            .join("");
        below += svg(w, gap, body, `left:0;top:${fmt(r.bottom - bottom.getBoundingClientRect().top)}px`);
    }
    bottom.innerHTML = below;
}
