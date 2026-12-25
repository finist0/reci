// The shell and its lazy modules are an atomic install. Publish the next graph
// under new URLs and keep the previous graph available to open documents.
const CACHE = "reci-shell-216-7efe9b72f02363b4";
const integrity = {
    "v225/anki/anki-entities.js": "sha256-5I00OUV7mXvVaRR/ypJ2TeFKZZ5bnzwGrCX4hVdkpH0=",
    "v225/anki/anki-error.js": "sha256-mgBgvZKk7e7LbwUMtWkBfvwJeWyiGoBGvjs2yWzB5CI=",
    "v225/anki/anki-html.js": "sha256-GaBbaCgrnxAC974P0MahygHumjJavszp/wGQ55PRpgk=",
    "v225/anki/anki-language.js": "sha256-RUvg0zcbBiYdr8OnWSKAlYwBUoCNjYpWbMZN3O0eEfs=",
    "v225/anki/anki-markup.js": "sha256-AEELx0Vo3a0qDxIsI9gGs6ViWGTMsporB7wfTXrtGYk=",
    "v225/anki/anki-reader.js": "sha256-q18SVy4+9xg8QgLMAZjVTddRIL5UJCptm2ZhdHEkzZ8=",
    "v225/anki/anki-schema.js": "sha256-skxLVDeBw5Q3v2XOSVgm+a7/FltqFjc3DmhUIBxfItg=",
    "v225/anki/anki-text.js": "sha256-3NgR1O9gBTeRjwm2QkWGf2t7ziBWoYkCDM5kELjOyEw=",
    "v225/anki/anki-zstd.js": "sha256-jtXbKg2kgAx4Jq9PCKah9tMz6Y3Szm5hgYht2hTRVSE=",
    "v225/anki/library-backup.js": "sha256-1gN1L03411i33JZUceWI3ZkgsOVxUkMKHc9/6izV5yQ=",
    "v225/app.js": "sha256-29wQComw1UtShB0do+bz06P745DujFwxzHvv9gTAESo=",
    "v225/catalogue.js": "sha256-ekzCFDPM7Wm8t5PEPwhVSUuXnFqLoHAkstg4oKdQf6Q=",
    "v225/data.js": "sha256-5q+LHaEcv7ocGzYRjCqe8ygxNd42LxrZ8JrJSD5jqqw=",
    "v225/deck-edits.js": "sha256-0nQVXcn3w3zDlpY/q468fNtpeLWH2VBJdYHTqp4as2Q=",
    "v225/decks.js": "sha256-o67hiEtESUACWRwKgPpWJqGVtay11DAKUQcvdFmY0/A=",
    "v225/dialog-steps.js": "sha256-sKYjqs5A+tOwJdWIMRrSmT7MnzBNxkUPcbQskzRYaWg=",
    "v225/example-notes.js": "sha256-ytqUz2FhNSf4H+NRoF3ez8q99YXp+hpyZCHSb4p/vdQ=",
    "v225/forms.js": "sha256-+64H7sydSpH2WnU1oAVIo8rUNr+OPJn2J2bpFNsAzNc=",
    "v225/grammar.js": "sha256-LEcaaSF7qs3n8g39DZV5Df0PvgxWWbj1L5sraUKf7Ok=",
    "v225/ijekavian.js": "sha256-Ix69LsvNhfMdNbSl0R7ZQ+7OhZW/yywCZ6PnvvBoQRA=",
    "v225/import-inbox.js": "sha256-RvOXpIdqTPn5zeeXanavQfvX+DNwO71SKZBcTlS5iyM=",
    "v225/import-library.js": "sha256-wcQnkMtuEPvE7/HQ1hZanWz6hZ1K/sfNDPS8p8T/ts4=",
    "v225/import-mail.js": "sha256-tR++7L0m+ZWPIsiw6MUMi2h+QrMS9K5dpvwNllpWzNM=",
    "v225/import-review.js": "sha256-5wdDiQbL+9OQtqtCE2Rgev7Yk2GVxwoyC0vY6NkHcZg=",
    "v225/import-screen.js": "sha256-SguSU/1iJ/xxsTKNvsgfl308uSu+oknkUoHXbbBrR0U=",
    "v225/import-worker.js": "sha256-M50Sckrl2o5NX2qcHSyQ6AAkhD+Yzas6PrVqcdoSGrs=",
    "v225/language-names.js": "sha256-S854nWf5ih9IXYIUbF6cOE3EeBS9floJpm6aH2F3PDg=",
    "v225/languages.js": "sha256-Ubt1IvyNr5Gwpuh3k5AQk8wh1oabAsOFyXB+5ud+uPM=",
    "v225/lemmas.js": "sha256-4yM2rueTkQShS35eOz2ee9wKqlMbh7WDiumo0Oi70O0=",
    "v225/letter-snake.js": "sha256-3qFaOG0Cq2nM/iXH0DmPSeGw2ZIaSNw5fybt2dufmWc=",
    "v225/letter-tiles.js": "sha256-MEKlfdoX8d9U3hs7SvA7D6SSfXx5KMouZ+PNXdcNqO0=",
    "v225/list-drafts.js": "sha256-JbDYzRJGvbSU/+6ld+jf0Mo49Ac7j1GzbOLwAH3y+wU=",
    "v225/menu.js": "sha256-NPEdMg9F+1IRQxtMOjFoUxLrBFtkRbLc+8YkH1/SzLk=",
    "v225/net.js": "sha256-3xrTPZQrbslZyVBWUzQBkAmtkziENT3x4Yb0x3ylijs=",
    "v225/note-view.js": "sha256-QidlD9v55YpVywPdcvEQXhlUn6L30fO5i4QbuM4lC0A=",
    "v225/page-lang.js": "sha256-9CpmXDpXeo8jRGx/LEreAEStUBUKMoAKcgGgBJ4VWe4=",
    "v225/picture.js": "sha256-MWoIjKw8dhxQXDHDOB5J2KZDeU6TQL0aK0kxomT2iEk=",
    "v225/progress-view.js": "sha256-61fjq1ND60bpSNkokA/BdFUCbIKpF/kLO0JG/9TIxuE=",
    "v225/qrcodegen.js": "sha256-sRqW+2nj/YcejG9Rb/ZdMWzaUvsW2/7CylxKwdfYPfY=",
    "v225/repo.js": "sha256-x0lmqBWZoPqDBEGmfxGiwUD2tR1H+h3foucbc5bio6w=",
    "v225/schedule.js": "sha256-WIZ5N5hGB7c4A50foo4vQ8MM4RgN2jEN8OT8Le3iOM4=",
    "v225/school-exercises.js": "sha256-Ee69WKc8IQlaRo2ZlnvkMYJOSLyaSnQhLqlV0TYGFKY=",
    "v225/school-list.js": "sha256-av23SD2mAzW2hO4Ki4OI40n8qdA6Dn3hYl6iZBRseHc=",
    "v225/search.js": "sha256-9EOGBR8eYIEqbTDnSIwC50G25oQY7GN7QhQrtsKw7AY=",
    "v225/season.js": "sha256-KOjk9tkcn/IvxnZSgZzl5TE8NBLjV5S92MDQ5qLn/Aw=",
    "v225/share.js": "sha256-vhlSkfn0zprEMbYgXxOERUQyLxsK2D7D3ESH+bFDp1k=",
    "v225/speech.js": "sha256-wG7JOQNLcbDz+qds8rGTmWORCT889279AWohXQELBiw=",
    "v225/store.js": "sha256-JdauLKUPdbgHPteB4B0f1AMv3dbc9FBO2SEV27qznQc=",
    "v225/study-stats.js": "sha256-xPKuTs/yo2ofK0p19AjEQlmbI65jrfSIsp2RioJ2PHM=",
    "v225/telemetry.js": "sha256-tceEXBH6uuBTHOEWUDYowcNLuGHAsCA6qZrkd5i0xX0=",
    "v225/theme.js": "sha256-VSceMQGq0KrrqUGbDhWO5Ae9MJgQL0jYw/PgBn8Ise8=",
    "v225/tour-layout.js": "sha256-oPD5mXDni9Mata/B9AzE+RqJJ+ZmZKKL10tjCAVDWD8=",
    "v225/tour.js": "sha256-b1nHIyzA+ScuYK3DZYKzwcViBCdCu0p330QWJP96R8Q=",
    "v225/tours.js": "sha256-Q8Xr0zJ7ZsXQNyTJ2BetvwqiqJKZtrKuWTEm7VBHn1o=",
    "v225/tutorial.js": "sha256-/3UdBfeVjDX/z4xFBQqNbZJr0peAuVcA5UsrcgOOIOA=",
    "v225/typed-answer.js": "sha256-lQeeX9arnHTzLie+v6UavVatJIkHDc+KbwbOkqZaLvQ=",
    "v225/ui.js": "sha256-cE9ODLx2neaCSldBEEjwLlDUIJoKrLmL/qT+lnZijgg=",
    "v225/vendor/anki/fflate.mjs": "sha256-W0gc/eMs4Dreb4jovjVh/6y1aWKuRFHaRQaw7TpsN4w=",
    "v225/vendor/anki/fzstd.mjs": "sha256-GpAfxaWMNJu9tPKqHmiGN+9WiR7FgkOp8M2GMWaw0qQ=",
    "v225/vendor/anki/sql-wasm-browser.wasm": "sha256-aRj9VMEZIBG4WvA2WoGUEShbtVebmuanMId4oXUKJ2U=",
    "v225/vendor/anki/sql-wasm.mjs": "sha256-q4N9poRLUu5qa9wxTkX4uhols1Pa5NIMoC+Eepb7VG8=",
    "v225/vendor/snowball/base-stemmer.js": "sha256-ynmCc0tTf6c2bXCQc2P3k77oLtQSeUxc1g8NYrJinsw=",
    "v225/vendor/snowball/danish-stemmer.js": "sha256-wKChTEW8SwaBCQgNa9k6IQtGJs8tuD9L5w8FdorCw7A=",
    "v225/vendor/snowball/dutch-stemmer.js": "sha256-R1kIDLMSAGqAUqhbX0fO2IB+kGWL7Qbt+JHbNoS6vtU=",
    "v225/vendor/snowball/english-stemmer.js": "sha256-dvXNDLhIRTzR620tKfzbrlmsg6jztCeB1Y1bTto4MB8=",
    "v225/vendor/snowball/french-stemmer.js": "sha256-wTpiGwIt1ww2UhmSHt4xKiXet/xODK35Mwuw05dCrNc=",
    "v225/vendor/snowball/german-stemmer.js": "sha256-262NQNDLFXsnxwY8kgoDC16D4aPZ8W8LJDpV53y8pvM=",
    "v225/vendor/snowball/italian-stemmer.js": "sha256-ktODbh5O4Tq95780C4tpmXPulWRFSsuNadluugIGjPA=",
    "v225/vendor/snowball/norwegian-stemmer.js": "sha256-JUVqEsirHM0A3rUN+D6gw63Trub/O8guKh7QgkFCk5s=",
    "v225/vendor/snowball/portuguese-stemmer.js": "sha256-VHrsc2y8dJ10M+DviVc8cE8GNidi16bd5dRFarz+7gg=",
    "v225/vendor/snowball/russian-stemmer.js": "sha256-tWjD+o4vIgBgUiAT/Q6If31HBTzN1VDf5cMhnyPPjqg=",
    "v225/vendor/snowball/spanish-stemmer.js": "sha256-2BPm3c3D1gqOZjmJzoiYwIpToXcTrB/GYLpRAp/X0CE=",
    "v225/vendor/snowball/swedish-stemmer.js": "sha256-+IheHPFOpJsOW+3IN90S5atauoIH1ILhDXeyMCnDdS8=",
    "v225/vendor/snowball/turkish-stemmer.js": "sha256-R1HzH1eAVysi2ImVO81iZolUX2gS5wccA4fgWzsgUFk=",
    "v225/version.js": "sha256-QuypWKtPN/iT/oxnEiSAICGEthSRvXlEEcbzK3WlhAk=",
    "v225/voices.js": "sha256-p+gKZvdzQa+TgegqF33PR4YtQ9BT0anC5pXqdahN0gU=",
    "v225/whatsnew.js": "sha256-JmK87tH6+PgfGNH9aFCgBemYtQ4oX67jxnsLrG8bxUQ=",
    "v225/wiktionary.js": "sha256-q/i3dKUKWEE9QIhl5rVkQ4E/KUn19oEvMAq1UmJV5k8=",
    "v225/word-index.js": "sha256-UhMjqT08fg5CfcMocPusrTbN6bOENmp1rlZ5NPEDQMg=",
    "index.html": "sha256-jXbKbfQ6hhTDfsu0NOG+gwv0rMKEqJNwLJEuNMvYJJk=",
    "style.css": "sha256-R2LfxFCzJaiyQ0lafXQUsj7YdRJ+eLLrh4SnjOwFyjk=",
    "./": "sha256-jXbKbfQ6hhTDfsu0NOG+gwv0rMKEqJNwLJEuNMvYJJk="
};
const ASSETS = "../app/app/src/main/";
const CORE = [
    "./", "index.html", "privacy.html", "privacy-sr.html", "licenses.html", "style.css", "manifest.webmanifest", "icon-180.png", "icon-192.png", "icon-192-snow.png", "icon-192-garland.png",
    "manifest-import.webmanifest", "manifest-sr.webmanifest", "manifest-import-sr.webmanifest", "manifest-en.webmanifest", "manifest-import-en.webmanifest",
    "v225/page-lang.js", "v225/import-screen.js", "v225/import-inbox.js", "v225/import-worker.js", "v225/import-review.js",
    "v225/anki/library-backup.js", "v225/anki/anki-reader.js", "v225/anki/anki-schema.js", "v225/anki/anki-error.js", "v225/anki/anki-html.js",
    "v225/anki/anki-text.js", "v225/anki/anki-language.js", "v225/anki/anki-entities.js", "v225/anki/anki-zstd.js",
    "v225/vendor/anki/fflate.mjs", "v225/vendor/anki/fzstd.mjs", "v225/vendor/anki/sql-wasm.mjs", "v225/vendor/anki/sql-wasm-browser.wasm",
    ASSETS + "assets/anki-languages.json", "v225/import-library.js", "v225/app.js", "v225/data.js", "v225/decks.js", "v225/repo.js", "v225/schedule.js", "v225/search.js", "v225/ijekavian.js", "v225/speech.js", "v225/store.js", "v225/study-stats.js", "v225/telemetry.js", "v225/ui.js", "v225/whatsnew.js", "v225/version.js", "v225/picture.js", "v225/theme.js", "v225/forms.js", "v225/grammar.js", "v225/tutorial.js", "v225/lemmas.js", "v225/word-index.js", "v225/tours.js", "v225/tour.js", "v225/tour-layout.js", "v225/season.js", "v225/share.js", "v225/qrcodegen.js",
    ASSETS + "assets/decks.json", ASSETS + "assets/ui.json", ASSETS + "assets/words.json", ASSETS + "assets/grammar.json", ASSETS + "assets/grammar-sr-en.json", ASSETS + "assets/grammar-ru-sr.json",
    ASSETS + "assets/whatsnew.json", ASSETS + "assets/forms.json", ASSETS + "assets/tutorial.json", ASSETS + "assets/tours.json",
    ASSETS + "assets/index-sr.txt", ASSETS + "assets/index-ru.txt", ASSETS + "assets/ijekavian.txt",
    ASSETS + "res/font/literata.ttf", ASSETS + "res/font/ruslan_display.ttf",
    "v225/vendor/snowball/base-stemmer.js", "v225/vendor/snowball/danish-stemmer.js", "v225/vendor/snowball/dutch-stemmer.js", "v225/vendor/snowball/english-stemmer.js", "v225/vendor/snowball/french-stemmer.js", "v225/vendor/snowball/german-stemmer.js", "v225/vendor/snowball/italian-stemmer.js", "v225/vendor/snowball/norwegian-stemmer.js", "v225/vendor/snowball/portuguese-stemmer.js", "v225/vendor/snowball/russian-stemmer.js", "v225/vendor/snowball/spanish-stemmer.js", "v225/vendor/snowball/swedish-stemmer.js", "v225/vendor/snowball/turkish-stemmer.js",
    "v225/school-list.js",
    "v225/wiktionary.js",
    "v225/school-exercises.js",
    "v225/example-notes.js",
    "v225/net.js",
    "v225/note-view.js",
    "v225/voices.js",
    "v225/deck-edits.js",
    "v225/languages.js",
    "v225/language-names.js",
    "v225/list-drafts.js",
    "v225/import-mail.js",
    "v225/catalogue.js",
    "v225/typed-answer.js",
    "v225/letter-snake.js",
    "v225/letter-tiles.js",
    "v225/menu.js",
    "v225/dialog-steps.js",
    "v225/progress-view.js",
    "v225/anki/anki-markup.js",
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
        event.respondWith(new Response("v225"));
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
