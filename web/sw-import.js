// The shell and its lazy modules are an atomic install. Publish the next graph
// under new URLs and keep the previous graph available to open documents.
const CACHE = "reci-shell-216-7de729f10da0c904";
const integrity = {
    "v218/anki/anki-entities.js": "sha256-5I00OUV7mXvVaRR/ypJ2TeFKZZ5bnzwGrCX4hVdkpH0=",
    "v218/anki/anki-error.js": "sha256-mgBgvZKk7e7LbwUMtWkBfvwJeWyiGoBGvjs2yWzB5CI=",
    "v218/anki/anki-html.js": "sha256-GaBbaCgrnxAC974P0MahygHumjJavszp/wGQ55PRpgk=",
    "v218/anki/anki-language.js": "sha256-RUvg0zcbBiYdr8OnWSKAlYwBUoCNjYpWbMZN3O0eEfs=",
    "v218/anki/anki-markup.js": "sha256-AEELx0Vo3a0qDxIsI9gGs6ViWGTMsporB7wfTXrtGYk=",
    "v218/anki/anki-reader.js": "sha256-q18SVy4+9xg8QgLMAZjVTddRIL5UJCptm2ZhdHEkzZ8=",
    "v218/anki/anki-schema.js": "sha256-skxLVDeBw5Q3v2XOSVgm+a7/FltqFjc3DmhUIBxfItg=",
    "v218/anki/anki-text.js": "sha256-/+831MlKQktYrPbtbiWqtL2m+kv/DOPg7I084jclBvM=",
    "v218/anki/anki-zstd.js": "sha256-jtXbKg2kgAx4Jq9PCKah9tMz6Y3Szm5hgYht2hTRVSE=",
    "v218/anki/library-backup.js": "sha256-3V3zdOyRhegAKGi6MMpPKEq1CFvdt4HArJVyAPdk/5Q=",
    "v218/app.js": "sha256-29wQComw1UtShB0do+bz06P745DujFwxzHvv9gTAESo=",
    "v218/catalogue.js": "sha256-mVDaojNhUn9K4eLFLeyi0roVz3x4l4rtbsmBVuiUOpc=",
    "v218/data.js": "sha256-RU6dnxW5l1TSe2zGNAVkv4sD8qXlxq/7MalxFzOiMa4=",
    "v218/decks.js": "sha256-+U0n7b0vQebSTvmgmNhb8xL0BhNMVVYSlB9aZ08yrK8=",
    "v218/example-notes.js": "sha256-ytqUz2FhNSf4H+NRoF3ez8q99YXp+hpyZCHSb4p/vdQ=",
    "v218/forms.js": "sha256-cWxILJCiDOHR8ZBlQWaOcuEhp1HHliYtA278CBba/4I=",
    "v218/grammar.js": "sha256-LEcaaSF7qs3n8g39DZV5Df0PvgxWWbj1L5sraUKf7Ok=",
    "v218/ijekavian.js": "sha256-Ix69LsvNhfMdNbSl0R7ZQ+7OhZW/yywCZ6PnvvBoQRA=",
    "v218/import-inbox.js": "sha256-UGOYg12dRB6+wlSywGJyOoGIKdRD27r6v60+xdg9Qd4=",
    "v218/import-library.js": "sha256-E8koO2nWx7Uw4gbhdhO1zuRcVnF+NczjpcZ761stE3g=",
    "v218/import-mail.js": "sha256-tR++7L0m+ZWPIsiw6MUMi2h+QrMS9K5dpvwNllpWzNM=",
    "v218/import-review.js": "sha256-5wdDiQbL+9OQtqtCE2Rgev7Yk2GVxwoyC0vY6NkHcZg=",
    "v218/import-screen.js": "sha256-RO4He7FK8Sq2aL3JB3TJYfX5Ku8P/9Yj++d4Snpfafw=",
    "v218/import-worker.js": "sha256-M50Sckrl2o5NX2qcHSyQ6AAkhD+Yzas6PrVqcdoSGrs=",
    "v218/lemmas.js": "sha256-4yM2rueTkQShS35eOz2ee9wKqlMbh7WDiumo0Oi70O0=",
    "v218/list-drafts.js": "sha256-JbDYzRJGvbSU/+6ld+jf0Mo49Ac7j1GzbOLwAH3y+wU=",
    "v218/net.js": "sha256-3xrTPZQrbslZyVBWUzQBkAmtkziENT3x4Yb0x3ylijs=",
    "v218/note-view.js": "sha256-QidlD9v55YpVywPdcvEQXhlUn6L30fO5i4QbuM4lC0A=",
    "v218/page-lang.js": "sha256-9CpmXDpXeo8jRGx/LEreAEStUBUKMoAKcgGgBJ4VWe4=",
    "v218/picture.js": "sha256-MWoIjKw8dhxQXDHDOB5J2KZDeU6TQL0aK0kxomT2iEk=",
    "v218/qrcodegen.js": "sha256-sRqW+2nj/YcejG9Rb/ZdMWzaUvsW2/7CylxKwdfYPfY=",
    "v218/repo.js": "sha256-hUn6ZjXUWQJuMGcqNJ/WiergXJiVRy9WyldaC8y9Q68=",
    "v218/schedule.js": "sha256-WIZ5N5hGB7c4A50foo4vQ8MM4RgN2jEN8OT8Le3iOM4=",
    "v218/school-exercises.js": "sha256-+Eh6eOs05iZ7GHakaJwqkgHMnZ9S8V8lI3j7Hb1nEtE=",
    "v218/school-list.js": "sha256-av23SD2mAzW2hO4Ki4OI40n8qdA6Dn3hYl6iZBRseHc=",
    "v218/search.js": "sha256-9EOGBR8eYIEqbTDnSIwC50G25oQY7GN7QhQrtsKw7AY=",
    "v218/season.js": "sha256-KOjk9tkcn/IvxnZSgZzl5TE8NBLjV5S92MDQ5qLn/Aw=",
    "v218/share.js": "sha256-vhlSkfn0zprEMbYgXxOERUQyLxsK2D7D3ESH+bFDp1k=",
    "v218/speech.js": "sha256-wG7JOQNLcbDz+qds8rGTmWORCT889279AWohXQELBiw=",
    "v218/store.js": "sha256-rp9A8cYHEfY87EqcgzMyN8tTyRfWBtZM5K/ZQ1IIJz0=",
    "v218/study-stats.js": "sha256-CW7XQmzCgoL1ORNIe1MoLC3T030CDsAAVh9k822jv3E=",
    "v218/telemetry.js": "sha256-tceEXBH6uuBTHOEWUDYowcNLuGHAsCA6qZrkd5i0xX0=",
    "v218/theme.js": "sha256-mcibit+wUkTEnf0L0ZckdvBIYvhvQixSpgKwp/qlNiI=",
    "v218/tour-layout.js": "sha256-oPD5mXDni9Mata/B9AzE+RqJJ+ZmZKKL10tjCAVDWD8=",
    "v218/tour.js": "sha256-mrveHrTE2MMwZ4H/RtKhMp//EfKuKYnljMDS7TpgZEo=",
    "v218/tours.js": "sha256-Q8Xr0zJ7ZsXQNyTJ2BetvwqiqJKZtrKuWTEm7VBHn1o=",
    "v218/tutorial.js": "sha256-/3UdBfeVjDX/z4xFBQqNbZJr0peAuVcA5UsrcgOOIOA=",
    "v218/typed-answer.js": "sha256-Zul6Ro2zhYG95qubq/4jBrIR5KKN+tEUrRuFQp61y54=",
    "v218/ui.js": "sha256-AEvJxKuvqvPp7Pkt/gXxbcgXsAZ16ojF/4BmLb2ljlk=",
    "v218/vendor/anki/fflate.mjs": "sha256-W0gc/eMs4Dreb4jovjVh/6y1aWKuRFHaRQaw7TpsN4w=",
    "v218/vendor/anki/fzstd.mjs": "sha256-GpAfxaWMNJu9tPKqHmiGN+9WiR7FgkOp8M2GMWaw0qQ=",
    "v218/vendor/anki/sql-wasm-browser.wasm": "sha256-aRj9VMEZIBG4WvA2WoGUEShbtVebmuanMId4oXUKJ2U=",
    "v218/vendor/anki/sql-wasm.mjs": "sha256-q4N9poRLUu5qa9wxTkX4uhols1Pa5NIMoC+Eepb7VG8=",
    "v218/vendor/snowball/base-stemmer.js": "sha256-ynmCc0tTf6c2bXCQc2P3k77oLtQSeUxc1g8NYrJinsw=",
    "v218/vendor/snowball/danish-stemmer.js": "sha256-wKChTEW8SwaBCQgNa9k6IQtGJs8tuD9L5w8FdorCw7A=",
    "v218/vendor/snowball/dutch-stemmer.js": "sha256-R1kIDLMSAGqAUqhbX0fO2IB+kGWL7Qbt+JHbNoS6vtU=",
    "v218/vendor/snowball/english-stemmer.js": "sha256-dvXNDLhIRTzR620tKfzbrlmsg6jztCeB1Y1bTto4MB8=",
    "v218/vendor/snowball/french-stemmer.js": "sha256-wTpiGwIt1ww2UhmSHt4xKiXet/xODK35Mwuw05dCrNc=",
    "v218/vendor/snowball/german-stemmer.js": "sha256-262NQNDLFXsnxwY8kgoDC16D4aPZ8W8LJDpV53y8pvM=",
    "v218/vendor/snowball/italian-stemmer.js": "sha256-ktODbh5O4Tq95780C4tpmXPulWRFSsuNadluugIGjPA=",
    "v218/vendor/snowball/norwegian-stemmer.js": "sha256-JUVqEsirHM0A3rUN+D6gw63Trub/O8guKh7QgkFCk5s=",
    "v218/vendor/snowball/portuguese-stemmer.js": "sha256-VHrsc2y8dJ10M+DviVc8cE8GNidi16bd5dRFarz+7gg=",
    "v218/vendor/snowball/russian-stemmer.js": "sha256-tWjD+o4vIgBgUiAT/Q6If31HBTzN1VDf5cMhnyPPjqg=",
    "v218/vendor/snowball/spanish-stemmer.js": "sha256-2BPm3c3D1gqOZjmJzoiYwIpToXcTrB/GYLpRAp/X0CE=",
    "v218/vendor/snowball/swedish-stemmer.js": "sha256-+IheHPFOpJsOW+3IN90S5atauoIH1ILhDXeyMCnDdS8=",
    "v218/vendor/snowball/turkish-stemmer.js": "sha256-R1HzH1eAVysi2ImVO81iZolUX2gS5wccA4fgWzsgUFk=",
    "v218/version.js": "sha256-nr0xLCr5BmqlCqDVkEeKLIFIvqOxrwnyQgoP8oKQLDs=",
    "v218/voices.js": "sha256-p+gKZvdzQa+TgegqF33PR4YtQ9BT0anC5pXqdahN0gU=",
    "v218/whatsnew.js": "sha256-8AOxL305wL4xBAt4zSpClsNBVsZY1h28CXirihMElHY=",
    "v218/wiktionary.js": "sha256-q/i3dKUKWEE9QIhl5rVkQ4E/KUn19oEvMAq1UmJV5k8=",
    "v218/word-index.js": "sha256-UhMjqT08fg5CfcMocPusrTbN6bOENmp1rlZ5NPEDQMg=",
    "index.html": "sha256-/3NMAsCajyLtueG/FpvXhQ6olobNQch3cY8h8BjGOzw=",
    "style.css": "sha256-TErg0in8hSfbt+S4cWVRVFJ1i/paV4HW7Qd9ZaXVhZ0=",
    "./": "sha256-/3NMAsCajyLtueG/FpvXhQ6olobNQch3cY8h8BjGOzw="
};
const ASSETS = "../app/app/src/main/";
const CORE = [
    "./", "index.html", "privacy.html", "privacy-sr.html", "licenses.html", "style.css", "manifest.webmanifest", "icon-180.png", "icon-192.png", "icon-192-snow.png", "icon-192-garland.png",
    "manifest-import.webmanifest", "manifest-sr.webmanifest", "manifest-import-sr.webmanifest", "manifest-en.webmanifest", "manifest-import-en.webmanifest",
    "v218/page-lang.js", "v218/import-screen.js", "v218/import-inbox.js", "v218/import-worker.js", "v218/import-review.js",
    "v218/anki/library-backup.js", "v218/anki/anki-reader.js", "v218/anki/anki-schema.js", "v218/anki/anki-error.js", "v218/anki/anki-html.js",
    "v218/anki/anki-text.js", "v218/anki/anki-language.js", "v218/anki/anki-entities.js", "v218/anki/anki-zstd.js",
    "v218/vendor/anki/fflate.mjs", "v218/vendor/anki/fzstd.mjs", "v218/vendor/anki/sql-wasm.mjs", "v218/vendor/anki/sql-wasm-browser.wasm",
    ASSETS + "assets/anki-languages.json", "v218/import-library.js", "v218/app.js", "v218/data.js", "v218/decks.js", "v218/repo.js", "v218/schedule.js", "v218/search.js", "v218/ijekavian.js", "v218/speech.js", "v218/store.js", "v218/study-stats.js", "v218/telemetry.js", "v218/ui.js", "v218/whatsnew.js", "v218/version.js", "v218/picture.js", "v218/theme.js", "v218/forms.js", "v218/grammar.js", "v218/tutorial.js", "v218/lemmas.js", "v218/word-index.js", "v218/tours.js", "v218/tour.js", "v218/tour-layout.js", "v218/season.js", "v218/share.js", "v218/qrcodegen.js",
    ASSETS + "assets/decks.json", ASSETS + "assets/ui.json", ASSETS + "assets/words.json", ASSETS + "assets/grammar.json", ASSETS + "assets/grammar-sr-en.json", ASSETS + "assets/grammar-ru-sr.json",
    ASSETS + "assets/whatsnew.json", ASSETS + "assets/forms.json", ASSETS + "assets/tutorial.json", ASSETS + "assets/tours.json",
    ASSETS + "assets/index-sr.txt", ASSETS + "assets/index-ru.txt", ASSETS + "assets/ijekavian.txt",
    ASSETS + "res/font/literata.ttf", ASSETS + "res/font/ruslan_display.ttf",
    "v218/vendor/snowball/base-stemmer.js", "v218/vendor/snowball/danish-stemmer.js", "v218/vendor/snowball/dutch-stemmer.js", "v218/vendor/snowball/english-stemmer.js", "v218/vendor/snowball/french-stemmer.js", "v218/vendor/snowball/german-stemmer.js", "v218/vendor/snowball/italian-stemmer.js", "v218/vendor/snowball/norwegian-stemmer.js", "v218/vendor/snowball/portuguese-stemmer.js", "v218/vendor/snowball/russian-stemmer.js", "v218/vendor/snowball/spanish-stemmer.js", "v218/vendor/snowball/swedish-stemmer.js", "v218/vendor/snowball/turkish-stemmer.js",
    "v218/school-list.js",
    "v218/wiktionary.js",
    "v218/school-exercises.js",
    "v218/example-notes.js",
    "v218/net.js",
    "v218/note-view.js",
    "v218/voices.js",
    "v218/list-drafts.js",
    "v218/import-mail.js",
    "v218/catalogue.js",
    "v218/typed-answer.js",
    "v218/anki/anki-markup.js",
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
        event.respondWith(new Response("v218"));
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
