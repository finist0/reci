// The shell and its lazy modules are an atomic install. Publish the next graph
// under new URLs and keep the previous graph available to open documents.
const CACHE = "reci-shell-216-10452d4bc2bfa109";
const integrity = {
    "v224/anki/anki-entities.js": "sha256-5I00OUV7mXvVaRR/ypJ2TeFKZZ5bnzwGrCX4hVdkpH0=",
    "v224/anki/anki-error.js": "sha256-mgBgvZKk7e7LbwUMtWkBfvwJeWyiGoBGvjs2yWzB5CI=",
    "v224/anki/anki-html.js": "sha256-GaBbaCgrnxAC974P0MahygHumjJavszp/wGQ55PRpgk=",
    "v224/anki/anki-language.js": "sha256-RUvg0zcbBiYdr8OnWSKAlYwBUoCNjYpWbMZN3O0eEfs=",
    "v224/anki/anki-markup.js": "sha256-AEELx0Vo3a0qDxIsI9gGs6ViWGTMsporB7wfTXrtGYk=",
    "v224/anki/anki-reader.js": "sha256-q18SVy4+9xg8QgLMAZjVTddRIL5UJCptm2ZhdHEkzZ8=",
    "v224/anki/anki-schema.js": "sha256-skxLVDeBw5Q3v2XOSVgm+a7/FltqFjc3DmhUIBxfItg=",
    "v224/anki/anki-text.js": "sha256-/+831MlKQktYrPbtbiWqtL2m+kv/DOPg7I084jclBvM=",
    "v224/anki/anki-zstd.js": "sha256-jtXbKg2kgAx4Jq9PCKah9tMz6Y3Szm5hgYht2hTRVSE=",
    "v224/anki/library-backup.js": "sha256-1gN1L03411i33JZUceWI3ZkgsOVxUkMKHc9/6izV5yQ=",
    "v224/app.js": "sha256-29wQComw1UtShB0do+bz06P745DujFwxzHvv9gTAESo=",
    "v224/catalogue.js": "sha256-m6qauKs8be/s9IyHmrmpWIjBuKOZUiGclw6l0a+qZVc=",
    "v224/data.js": "sha256-5q+LHaEcv7ocGzYRjCqe8ygxNd42LxrZ8JrJSD5jqqw=",
    "v224/decks.js": "sha256-AB9xcjf6VYrje9omz/ne02R9zWxjzltLcfiCKEmKtbc=",
    "v224/dialog-steps.js": "sha256-sKYjqs5A+tOwJdWIMRrSmT7MnzBNxkUPcbQskzRYaWg=",
    "v224/example-notes.js": "sha256-ytqUz2FhNSf4H+NRoF3ez8q99YXp+hpyZCHSb4p/vdQ=",
    "v224/forms.js": "sha256-+64H7sydSpH2WnU1oAVIo8rUNr+OPJn2J2bpFNsAzNc=",
    "v224/grammar.js": "sha256-LEcaaSF7qs3n8g39DZV5Df0PvgxWWbj1L5sraUKf7Ok=",
    "v224/ijekavian.js": "sha256-Ix69LsvNhfMdNbSl0R7ZQ+7OhZW/yywCZ6PnvvBoQRA=",
    "v224/import-inbox.js": "sha256-UGOYg12dRB6+wlSywGJyOoGIKdRD27r6v60+xdg9Qd4=",
    "v224/import-library.js": "sha256-E8koO2nWx7Uw4gbhdhO1zuRcVnF+NczjpcZ761stE3g=",
    "v224/import-mail.js": "sha256-tR++7L0m+ZWPIsiw6MUMi2h+QrMS9K5dpvwNllpWzNM=",
    "v224/import-review.js": "sha256-5wdDiQbL+9OQtqtCE2Rgev7Yk2GVxwoyC0vY6NkHcZg=",
    "v224/import-screen.js": "sha256-Loot7hJR0kJ5X+p99K4B0tmD04eA04sHQ8oMQDuddyM=",
    "v224/import-worker.js": "sha256-M50Sckrl2o5NX2qcHSyQ6AAkhD+Yzas6PrVqcdoSGrs=",
    "v224/lemmas.js": "sha256-4yM2rueTkQShS35eOz2ee9wKqlMbh7WDiumo0Oi70O0=",
    "v224/letter-snake.js": "sha256-3qFaOG0Cq2nM/iXH0DmPSeGw2ZIaSNw5fybt2dufmWc=",
    "v224/letter-tiles.js": "sha256-MEKlfdoX8d9U3hs7SvA7D6SSfXx5KMouZ+PNXdcNqO0=",
    "v224/list-drafts.js": "sha256-JbDYzRJGvbSU/+6ld+jf0Mo49Ac7j1GzbOLwAH3y+wU=",
    "v224/menu.js": "sha256-KucW1XszzMlBYpwmSx2ZpZWj4crCICzCadDmyoOZ0L4=",
    "v224/net.js": "sha256-3xrTPZQrbslZyVBWUzQBkAmtkziENT3x4Yb0x3ylijs=",
    "v224/note-view.js": "sha256-QidlD9v55YpVywPdcvEQXhlUn6L30fO5i4QbuM4lC0A=",
    "v224/page-lang.js": "sha256-9CpmXDpXeo8jRGx/LEreAEStUBUKMoAKcgGgBJ4VWe4=",
    "v224/picture.js": "sha256-MWoIjKw8dhxQXDHDOB5J2KZDeU6TQL0aK0kxomT2iEk=",
    "v224/progress-view.js": "sha256-61fjq1ND60bpSNkokA/BdFUCbIKpF/kLO0JG/9TIxuE=",
    "v224/qrcodegen.js": "sha256-sRqW+2nj/YcejG9Rb/ZdMWzaUvsW2/7CylxKwdfYPfY=",
    "v224/repo.js": "sha256-x0lmqBWZoPqDBEGmfxGiwUD2tR1H+h3foucbc5bio6w=",
    "v224/schedule.js": "sha256-WIZ5N5hGB7c4A50foo4vQ8MM4RgN2jEN8OT8Le3iOM4=",
    "v224/school-exercises.js": "sha256-Ee69WKc8IQlaRo2ZlnvkMYJOSLyaSnQhLqlV0TYGFKY=",
    "v224/school-list.js": "sha256-av23SD2mAzW2hO4Ki4OI40n8qdA6Dn3hYl6iZBRseHc=",
    "v224/search.js": "sha256-9EOGBR8eYIEqbTDnSIwC50G25oQY7GN7QhQrtsKw7AY=",
    "v224/season.js": "sha256-KOjk9tkcn/IvxnZSgZzl5TE8NBLjV5S92MDQ5qLn/Aw=",
    "v224/share.js": "sha256-vhlSkfn0zprEMbYgXxOERUQyLxsK2D7D3ESH+bFDp1k=",
    "v224/speech.js": "sha256-wG7JOQNLcbDz+qds8rGTmWORCT889279AWohXQELBiw=",
    "v224/store.js": "sha256-JdauLKUPdbgHPteB4B0f1AMv3dbc9FBO2SEV27qznQc=",
    "v224/study-stats.js": "sha256-xPKuTs/yo2ofK0p19AjEQlmbI65jrfSIsp2RioJ2PHM=",
    "v224/telemetry.js": "sha256-tceEXBH6uuBTHOEWUDYowcNLuGHAsCA6qZrkd5i0xX0=",
    "v224/theme.js": "sha256-VSceMQGq0KrrqUGbDhWO5Ae9MJgQL0jYw/PgBn8Ise8=",
    "v224/tour-layout.js": "sha256-oPD5mXDni9Mata/B9AzE+RqJJ+ZmZKKL10tjCAVDWD8=",
    "v224/tour.js": "sha256-b1nHIyzA+ScuYK3DZYKzwcViBCdCu0p330QWJP96R8Q=",
    "v224/tours.js": "sha256-Q8Xr0zJ7ZsXQNyTJ2BetvwqiqJKZtrKuWTEm7VBHn1o=",
    "v224/tutorial.js": "sha256-/3UdBfeVjDX/z4xFBQqNbZJr0peAuVcA5UsrcgOOIOA=",
    "v224/typed-answer.js": "sha256-lQeeX9arnHTzLie+v6UavVatJIkHDc+KbwbOkqZaLvQ=",
    "v224/ui.js": "sha256-UUMsv85CBSVa/BfrLEfisudQwxEWx6ixzG/LRlRAkD0=",
    "v224/vendor/anki/fflate.mjs": "sha256-W0gc/eMs4Dreb4jovjVh/6y1aWKuRFHaRQaw7TpsN4w=",
    "v224/vendor/anki/fzstd.mjs": "sha256-GpAfxaWMNJu9tPKqHmiGN+9WiR7FgkOp8M2GMWaw0qQ=",
    "v224/vendor/anki/sql-wasm-browser.wasm": "sha256-aRj9VMEZIBG4WvA2WoGUEShbtVebmuanMId4oXUKJ2U=",
    "v224/vendor/anki/sql-wasm.mjs": "sha256-q4N9poRLUu5qa9wxTkX4uhols1Pa5NIMoC+Eepb7VG8=",
    "v224/vendor/snowball/base-stemmer.js": "sha256-ynmCc0tTf6c2bXCQc2P3k77oLtQSeUxc1g8NYrJinsw=",
    "v224/vendor/snowball/danish-stemmer.js": "sha256-wKChTEW8SwaBCQgNa9k6IQtGJs8tuD9L5w8FdorCw7A=",
    "v224/vendor/snowball/dutch-stemmer.js": "sha256-R1kIDLMSAGqAUqhbX0fO2IB+kGWL7Qbt+JHbNoS6vtU=",
    "v224/vendor/snowball/english-stemmer.js": "sha256-dvXNDLhIRTzR620tKfzbrlmsg6jztCeB1Y1bTto4MB8=",
    "v224/vendor/snowball/french-stemmer.js": "sha256-wTpiGwIt1ww2UhmSHt4xKiXet/xODK35Mwuw05dCrNc=",
    "v224/vendor/snowball/german-stemmer.js": "sha256-262NQNDLFXsnxwY8kgoDC16D4aPZ8W8LJDpV53y8pvM=",
    "v224/vendor/snowball/italian-stemmer.js": "sha256-ktODbh5O4Tq95780C4tpmXPulWRFSsuNadluugIGjPA=",
    "v224/vendor/snowball/norwegian-stemmer.js": "sha256-JUVqEsirHM0A3rUN+D6gw63Trub/O8guKh7QgkFCk5s=",
    "v224/vendor/snowball/portuguese-stemmer.js": "sha256-VHrsc2y8dJ10M+DviVc8cE8GNidi16bd5dRFarz+7gg=",
    "v224/vendor/snowball/russian-stemmer.js": "sha256-tWjD+o4vIgBgUiAT/Q6If31HBTzN1VDf5cMhnyPPjqg=",
    "v224/vendor/snowball/spanish-stemmer.js": "sha256-2BPm3c3D1gqOZjmJzoiYwIpToXcTrB/GYLpRAp/X0CE=",
    "v224/vendor/snowball/swedish-stemmer.js": "sha256-+IheHPFOpJsOW+3IN90S5atauoIH1ILhDXeyMCnDdS8=",
    "v224/vendor/snowball/turkish-stemmer.js": "sha256-R1HzH1eAVysi2ImVO81iZolUX2gS5wccA4fgWzsgUFk=",
    "v224/version.js": "sha256-NqRbqDLjiwTBDieNAg2X1J5WVs42sF3u6NYK0r6OEXI=",
    "v224/voices.js": "sha256-p+gKZvdzQa+TgegqF33PR4YtQ9BT0anC5pXqdahN0gU=",
    "v224/whatsnew.js": "sha256-JmK87tH6+PgfGNH9aFCgBemYtQ4oX67jxnsLrG8bxUQ=",
    "v224/wiktionary.js": "sha256-q/i3dKUKWEE9QIhl5rVkQ4E/KUn19oEvMAq1UmJV5k8=",
    "v224/word-index.js": "sha256-UhMjqT08fg5CfcMocPusrTbN6bOENmp1rlZ5NPEDQMg=",
    "index.html": "sha256-5d0OEfchuQr0qUEWq85E8tnngwVJKSWxjaAvnXJMgXw=",
    "style.css": "sha256-1OsSLdC0ijIqCE7KaG0fL+hgHfzmgsLzcOlY1JeClrg=",
    "./": "sha256-5d0OEfchuQr0qUEWq85E8tnngwVJKSWxjaAvnXJMgXw="
};
const ASSETS = "../app/app/src/main/";
const CORE = [
    "./", "index.html", "privacy.html", "privacy-sr.html", "licenses.html", "style.css", "manifest.webmanifest", "icon-180.png", "icon-192.png", "icon-192-snow.png", "icon-192-garland.png",
    "manifest-import.webmanifest", "manifest-sr.webmanifest", "manifest-import-sr.webmanifest", "manifest-en.webmanifest", "manifest-import-en.webmanifest",
    "v224/page-lang.js", "v224/import-screen.js", "v224/import-inbox.js", "v224/import-worker.js", "v224/import-review.js",
    "v224/anki/library-backup.js", "v224/anki/anki-reader.js", "v224/anki/anki-schema.js", "v224/anki/anki-error.js", "v224/anki/anki-html.js",
    "v224/anki/anki-text.js", "v224/anki/anki-language.js", "v224/anki/anki-entities.js", "v224/anki/anki-zstd.js",
    "v224/vendor/anki/fflate.mjs", "v224/vendor/anki/fzstd.mjs", "v224/vendor/anki/sql-wasm.mjs", "v224/vendor/anki/sql-wasm-browser.wasm",
    ASSETS + "assets/anki-languages.json", "v224/import-library.js", "v224/app.js", "v224/data.js", "v224/decks.js", "v224/repo.js", "v224/schedule.js", "v224/search.js", "v224/ijekavian.js", "v224/speech.js", "v224/store.js", "v224/study-stats.js", "v224/telemetry.js", "v224/ui.js", "v224/whatsnew.js", "v224/version.js", "v224/picture.js", "v224/theme.js", "v224/forms.js", "v224/grammar.js", "v224/tutorial.js", "v224/lemmas.js", "v224/word-index.js", "v224/tours.js", "v224/tour.js", "v224/tour-layout.js", "v224/season.js", "v224/share.js", "v224/qrcodegen.js",
    ASSETS + "assets/decks.json", ASSETS + "assets/ui.json", ASSETS + "assets/words.json", ASSETS + "assets/grammar.json", ASSETS + "assets/grammar-sr-en.json", ASSETS + "assets/grammar-ru-sr.json",
    ASSETS + "assets/whatsnew.json", ASSETS + "assets/forms.json", ASSETS + "assets/tutorial.json", ASSETS + "assets/tours.json",
    ASSETS + "assets/index-sr.txt", ASSETS + "assets/index-ru.txt", ASSETS + "assets/ijekavian.txt",
    ASSETS + "res/font/literata.ttf", ASSETS + "res/font/ruslan_display.ttf",
    "v224/vendor/snowball/base-stemmer.js", "v224/vendor/snowball/danish-stemmer.js", "v224/vendor/snowball/dutch-stemmer.js", "v224/vendor/snowball/english-stemmer.js", "v224/vendor/snowball/french-stemmer.js", "v224/vendor/snowball/german-stemmer.js", "v224/vendor/snowball/italian-stemmer.js", "v224/vendor/snowball/norwegian-stemmer.js", "v224/vendor/snowball/portuguese-stemmer.js", "v224/vendor/snowball/russian-stemmer.js", "v224/vendor/snowball/spanish-stemmer.js", "v224/vendor/snowball/swedish-stemmer.js", "v224/vendor/snowball/turkish-stemmer.js",
    "v224/school-list.js",
    "v224/wiktionary.js",
    "v224/school-exercises.js",
    "v224/example-notes.js",
    "v224/net.js",
    "v224/note-view.js",
    "v224/voices.js",
    "v224/list-drafts.js",
    "v224/import-mail.js",
    "v224/catalogue.js",
    "v224/typed-answer.js",
    "v224/letter-snake.js",
    "v224/letter-tiles.js",
    "v224/menu.js",
    "v224/dialog-steps.js",
    "v224/progress-view.js",
    "v224/anki/anki-markup.js",
];

const coreURLs = new Set(CORE.map(path => new URL(path,self.location.href).href));
const shellURLs = new Set(Object.keys(integrity).map(path => new URL(path,self.location.href).href));
// Controlled clients finish their session before switching module graphs.
self.addEventListener("install", event => {
    event.waitUntil(caches.open(CACHE).then(cache => cache.addAll(CORE.map(path => new Request(new URL(path,self.location.href),
        {cache:"reload",integrity:integrity[path] ?? ""})))));
});
// An earlier shell serves only the pages alive at this activation, which may
// still load its modules through caches.match. Once they are gone, drop the
// other shells of this scope found at activation: a shell made later is that
// of a newer worker. That worker may also reuse a shell found here, when an
// earlier build is published again, so nothing goes while one is on its way.
// "reci" keeps the released installation's dictionaries. The pages and shells
// wait in the cache: the browser stops an idle worker, and its variables
// with it.
const scope = new URL("./",self.location.href).href, waitingShells = new URL("shell-pages",self.location.href).href;
const newerWorker = () => self.registration.installing || self.registration.waiting;
const pages = async () => (await self.clients.matchAll({type:"all",includeUncontrolled:true})).map(client => client.id);
async function settleShells() {
    const shells = [];
    for (const name of await caches.keys())
        if (name !== CACHE && name.startsWith("reci-shell-") && await (await caches.open(name)).match(scope)) shells.push(name);
    const ids = await pages();
    if (!ids.length && !newerWorker()) for (const name of shells) await caches.delete(name);
    else if (shells.length) await (await caches.open(CACHE)).put(waitingShells,new Response(JSON.stringify({ids,shells})));
}
async function dropShellsOnceAlone() {
    if (newerWorker()) return;
    const cache = await caches.open(CACHE), waiting = await cache.match(waitingShells);
    if (!waiting) return;
    const {ids,shells} = await waiting.json(), alive = new Set(await pages());
    if (ids.some(id => alive.has(id))) return;
    for (const name of shells) await caches.delete(name);
    await cache.delete(waitingShells);
}
// A released page opened by a forced refresh holds no worker and keeps its
// whole progress map in memory. Reload every page claimed on an upgrade so
// it cannot save that map over the new graph's answers. The navigation is
// not awaited: it waits for this activation to finish.
self.addEventListener("activate", event => event.waitUntil((async () => {
    await self.clients.claim();
    if (await caches.match(new URL("js/app.js",self.location.href).href,{cacheName:"reci"}))
        for (const client of await self.clients.matchAll({type:"window"})) client.navigate(client.url).catch(() => {});
    // Last, and allowed to fail: a full storage must not undo the lines above.
    await settleShells().catch(() => {});
})()));
self.addEventListener("message", event => {
    if (event.data === "bypass-private-download") event.ports[0]?.postMessage(true);
});
self.addEventListener("fetch", event => {
    const req = event.request, url = new URL(req.url);
    if (req.mode === "navigate") event.waitUntil(dropShellsOnceAlone().catch(() => {}));
    if (req.method === "GET" && url.href === new URL("module-set",self.location.href).href) {
        event.respondWith(new Response("v224"));
        return;
    }
    if (req.method !== "GET" || url.origin !== self.location.origin || req.cache === "no-store") return;
    // A navigation keeps its fragment in the request URL: a shared deck
    // arrives at ./#import=<job>, which must still open this shell.
    url.search = url.hash = "";
    // Application code is immutable within a shell. Shipped data may be
    // corrected independently and is refreshed in the background below.
    const mutable = coreURLs.has(url.href);
    if (shellURLs.has(url.href)) {
        event.respondWith(caches.open(CACHE).then(cache => cache.match(url.href)).then(hit => hit ?? fetch(req)));
        return;
    }
    if (/\/(?:v[0-9]+|js)\//.test(url.pathname)) {
        event.respondWith(caches.match(req).then(hit => hit || fetch(req)));
        return;
    }
    // Keep dictionaries cached by the previous installation available offline.
    event.respondWith(caches.open(mutable ? CACHE : "reci").then(async cache => {
        const key = mutable ? url.href : req;
        const cached = await cache.match(key);
        const fresh = fetch(req, mutable ? {cache:"no-cache"} : {}).then(async response => {
            if (response.ok) await cache.put(key,response.clone());
            return response;
        });
        if (!cached) return fresh;
        event.waitUntil(fresh.catch(() => {}));
        return cached;
    }));
});
