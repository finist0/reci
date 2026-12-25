// The pictures of «Мой прогресс»: the bars of the words learned and the days with cards. Each is
// one picture to a screen reader, told in words.

import { t, locale } from "./decks.js";
import { PERIODS, dateOf } from "./study-stats.js";

const esc = s => String(s).replace(/[&<>"]/g, c => `&#${c.charCodeAt(0)};`);
const names = new Map();

function named(day, options) {
    const key = locale() + JSON.stringify(options);
    if (!names.has(key)) names.set(key, new Intl.DateTimeFormat(locale(), { ...options, timeZone: "UTC" }));
    return names.get(key).format(dateOf(day));
}

export const dayName = day => named(day, { day: "numeric", month: "long" });
const short = (day, options) => named(day, options).replace(".", "").slice(0, 3);

export const periodNames = () => [t("7 дней"), t("30 дней"), t("12 месяцев")];

// The bars of a period, the last one today or this month. A number stands over each bar where
// there is room, in the 30 days over the highest only.
export function learnedBars(counts, period, today) {
    const months = period === PERIODS.length - 1, dense = counts.length > 12, top = Math.max(...counts, 1);
    const now = dateOf(today);
    const start = i => (months ? Date.UTC(now.getUTCFullYear(), now.getUTCMonth() - counts.length + 1 + i, 1) / 86400000 : today - counts.length + 1 + i);
    const label = i => (months ? short(start(i), { month: "short" }) : !dense ? short(start(i), { weekday: "short" })
        : (counts.length - 1 - i) % 7 ? "" : String(dateOf(start(i)).getUTCDate()));
    const full = i => (months ? named(start(i), { month: "long", year: "numeric" }) : dayName(start(i)));
    const told = counts.map((n, i) => (n ? `${full(i)}: ${n}` : "")).filter(Boolean).join("; ");
    const highest = counts.lastIndexOf(top);
    return `<div class="day-bars${dense ? " dense" : ""}" role="img" aria-label="${esc(told || t("За это время слов нет"))}">${counts.map((n, i) => `
        <span class="day-bar"><span class="day-room"><span class="day-n">${n && (!dense || i === highest) ? n : ""}</span><span
            class="day-fill${n ? "" : " none"}" style="height:${Math.round(100 * n / top)}%"></span></span><span class="day-label">${esc(label(i))}</span></span>`).join("")}</div>`;
}

// Five weeks from Monday to Sunday. A day without a mark is not told as missed: nothing says so.
export function dayWeeks(weeks, today) {
    const told = weeks.filter(d => d.on).map(d => dayName(d.day)).join(", ");
    return `<div class="day-weeks" role="img" aria-label="${esc(told || t("За пять недель дней с карточками нет"))}">
        ${weeks.slice(0, 7).map(d => `<span class="day-label">${esc(short(d.day, { weekday: "short" }))}</span>`).join("")}
        ${weeks.map(d => `<span class="day-cell${d.on ? " on" : ""}${d.day === today ? " today" : ""}${d.day > today ? " ahead" : ""}">${dateOf(d.day).getUTCDate()}</span>`).join("")}</div>`;
}
