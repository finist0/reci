// Offline copy of the app and its data. Every request is answered from the cache at once and
// refreshed in the background, so an update shows up on the next start.
// The winter pictures are not listed in CORE: the handler below caches the one in use on its first fetch.

const CACHE = "reci";
const ASSETS = "../app/app/src/main/";
const CORE = [
    "./", "index.html", "privacy.html", "licenses.html", "style.css", "manifest.webmanifest", "icon-180.png", "icon-192.png", "icon-192-snow.png", "icon-192-garland.png",
    "js/import-library.js", "js/app.js", "js/data.js", "js/decks.js", "js/repo.js", "js/schedule.js", "js/search.js", "js/speech.js", "js/store.js", "js/telemetry.js", "js/ui.js", "js/whatsnew.js", "js/picture.js", "js/theme.js", "js/forms.js", "js/grammar.js", "js/tutorial.js", "js/lemmas.js", "js/word-index.js", "js/tours.js", "js/tour.js", "js/tour-layout.js", "js/season.js", "js/share.js", "js/qrcodegen.js",
    ASSETS + "assets/decks.json", ASSETS + "assets/ui.json", ASSETS + "assets/words.json", ASSETS + "assets/grammar.json", ASSETS + "assets/grammar-sr-en.json",
    ASSETS + "assets/whatsnew.json", ASSETS + "assets/forms.json", ASSETS + "assets/tutorial.json", ASSETS + "assets/tours.json",
    ASSETS + "assets/index-sr.txt", ASSETS + "assets/index-ru.txt",
    ASSETS + "res/font/literata.ttf", ASSETS + "res/font/ruslan_display.ttf",
    "../app/app/build.gradle.kts",
];

self.addEventListener("install", e => {
    const files = new URL(self.location.href).searchParams.has("imports") ? CORE : CORE.filter(p => p !== "js/import-library.js");
    e.waitUntil(caches.open(CACHE).then(c => c.addAll(files)).then(() => self.skipWaiting()));
});

self.addEventListener("activate", e => e.waitUntil(self.clients.claim()));

self.addEventListener("fetch", e => {
    const req = e.request;
    if (req.method !== "GET" || new URL(req.url).origin !== location.origin) return;
    e.respondWith(caches.open(CACHE).then(async cache => {
        const cached = await cache.match(req, { ignoreSearch: true });
        const fresh = fetch(req).then(res => {
            if (res.ok) cache.put(req, res.clone());
            return res;
        });
        if (cached) {
            e.waitUntil(fresh.catch(() => {}));
            return cached;
        }
        return fresh;
    }));
});
