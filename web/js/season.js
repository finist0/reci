// The seasons and the icon of each in the tab. The counterpart of data/Season.kt and ReciCore's
// Season.swift; the dates are checked against tests/seasons.json on all three.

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
