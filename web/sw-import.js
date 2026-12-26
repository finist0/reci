// The shell and its lazy modules are an atomic install. Publish the next graph
// under new URLs and keep the previous graph available to open documents.
const CACHE = "reci-shell-216-b7782b2708419fdd";
const integrity = {
    "v226/anki/anki-entities.js": "sha256-5I00OUV7mXvVaRR/ypJ2TeFKZZ5bnzwGrCX4hVdkpH0=",
    "v226/anki/anki-error.js": "sha256-mgBgvZKk7e7LbwUMtWkBfvwJeWyiGoBGvjs2yWzB5CI=",
    "v226/anki/anki-html.js": "sha256-GaBbaCgrnxAC974P0MahygHumjJavszp/wGQ55PRpgk=",
    "v226/anki/anki-language.js": "sha256-RUvg0zcbBiYdr8OnWSKAlYwBUoCNjYpWbMZN3O0eEfs=",
    "v226/anki/anki-markup.js": "sha256-AEELx0Vo3a0qDxIsI9gGs6ViWGTMsporB7wfTXrtGYk=",
    "v226/anki/anki-reader.js": "sha256-q18SVy4+9xg8QgLMAZjVTddRIL5UJCptm2ZhdHEkzZ8=",
    "v226/anki/anki-schema.js": "sha256-skxLVDeBw5Q3v2XOSVgm+a7/FltqFjc3DmhUIBxfItg=",
    "v226/anki/anki-text.js": "sha256-3NgR1O9gBTeRjwm2QkWGf2t7ziBWoYkCDM5kELjOyEw=",
    "v226/anki/anki-zstd.js": "sha256-jtXbKg2kgAx4Jq9PCKah9tMz6Y3Szm5hgYht2hTRVSE=",
    "v226/anki/library-backup.js": "sha256-rquHekS+dAVhKHr2hiSH91p6on3cM9HYlfD2m3KjHFs=",
    "v226/answer-ways.js": "sha256-OK635k7y6+Q6SL/5O/eEqyPpOhUb5nUQrhV3D/tWZXk=",
    "v226/app.js": "sha256-29wQComw1UtShB0do+bz06P745DujFwxzHvv9gTAESo=",
    "v226/catalogue.js": "sha256-ekzCFDPM7Wm8t5PEPwhVSUuXnFqLoHAkstg4oKdQf6Q=",
    "v226/data.js": "sha256-5q+LHaEcv7ocGzYRjCqe8ygxNd42LxrZ8JrJSD5jqqw=",
    "v226/deck-edits.js": "sha256-0nQVXcn3w3zDlpY/q468fNtpeLWH2VBJdYHTqp4as2Q=",
    "v226/decks.js": "sha256-o67hiEtESUACWRwKgPpWJqGVtay11DAKUQcvdFmY0/A=",
    "v226/dialog-steps.js": "sha256-sKYjqs5A+tOwJdWIMRrSmT7MnzBNxkUPcbQskzRYaWg=",
    "v226/example-notes.js": "sha256-ytqUz2FhNSf4H+NRoF3ez8q99YXp+hpyZCHSb4p/vdQ=",
    "v226/forms.js": "sha256-+64H7sydSpH2WnU1oAVIo8rUNr+OPJn2J2bpFNsAzNc=",
    "v226/grammar.js": "sha256-LEcaaSF7qs3n8g39DZV5Df0PvgxWWbj1L5sraUKf7Ok=",
    "v226/ijekavian.js": "sha256-Ix69LsvNhfMdNbSl0R7ZQ+7OhZW/yywCZ6PnvvBoQRA=",
    "v226/import-inbox.js": "sha256-RvOXpIdqTPn5zeeXanavQfvX+DNwO71SKZBcTlS5iyM=",
    "v226/import-library.js": "sha256-YRFmezCCNCt+Y3cYK+pY3Jd/BKA2wN2kyhmTUynntQY=",
    "v226/import-mail.js": "sha256-tR++7L0m+ZWPIsiw6MUMi2h+QrMS9K5dpvwNllpWzNM=",
    "v226/import-review.js": "sha256-5wdDiQbL+9OQtqtCE2Rgev7Yk2GVxwoyC0vY6NkHcZg=",
    "v226/import-screen.js": "sha256-QEIW2rxNIpH11mR3ImL8tfje0RncTflTk5wNI4V9MIo=",
    "v226/import-worker.js": "sha256-M50Sckrl2o5NX2qcHSyQ6AAkhD+Yzas6PrVqcdoSGrs=",
    "v226/language-names.js": "sha256-S854nWf5ih9IXYIUbF6cOE3EeBS9floJpm6aH2F3PDg=",
    "v226/languages.js": "sha256-Ubt1IvyNr5Gwpuh3k5AQk8wh1oabAsOFyXB+5ud+uPM=",
    "v226/lemmas.js": "sha256-4yM2rueTkQShS35eOz2ee9wKqlMbh7WDiumo0Oi70O0=",
    "v226/letter-snake.js": "sha256-2CwhBLicyv7y2u/oLjEMrL8jqb/osJR+F4FQeDzQqms=",
    "v226/letter-tiles.js": "sha256-smF/V4jNFJSrUbETW5e4C/7ClBR/nYCWw9may6YZGBY=",
    "v226/list-drafts.js": "sha256-JbDYzRJGvbSU/+6ld+jf0Mo49Ac7j1GzbOLwAH3y+wU=",
    "v226/menu.js": "sha256-NPEdMg9F+1IRQxtMOjFoUxLrBFtkRbLc+8YkH1/SzLk=",
    "v226/net.js": "sha256-3xrTPZQrbslZyVBWUzQBkAmtkziENT3x4Yb0x3ylijs=",
    "v226/note-view.js": "sha256-QidlD9v55YpVywPdcvEQXhlUn6L30fO5i4QbuM4lC0A=",
    "v226/page-lang.js": "sha256-9CpmXDpXeo8jRGx/LEreAEStUBUKMoAKcgGgBJ4VWe4=",
    "v226/picture.js": "sha256-MWoIjKw8dhxQXDHDOB5J2KZDeU6TQL0aK0kxomT2iEk=",
    "v226/progress-view.js": "sha256-61fjq1ND60bpSNkokA/BdFUCbIKpF/kLO0JG/9TIxuE=",
    "v226/qrcodegen.js": "sha256-sRqW+2nj/YcejG9Rb/ZdMWzaUvsW2/7CylxKwdfYPfY=",
    "v226/repo.js": "sha256-AcYNlV+BkJLnFflUv93wstdJY38dvBRsPHqgCsKbxiM=",
    "v226/schedule.js": "sha256-WIZ5N5hGB7c4A50foo4vQ8MM4RgN2jEN8OT8Le3iOM4=",
    "v226/school-exercises.js": "sha256-if9MABywEhJ/YnFACSRjxI5leXoLNSoXRMHrEm4Blh0=",
    "v226/school-list.js": "sha256-av23SD2mAzW2hO4Ki4OI40n8qdA6Dn3hYl6iZBRseHc=",
    "v226/search.js": "sha256-9EOGBR8eYIEqbTDnSIwC50G25oQY7GN7QhQrtsKw7AY=",
    "v226/season.js": "sha256-KOjk9tkcn/IvxnZSgZzl5TE8NBLjV5S92MDQ5qLn/Aw=",
    "v226/share.js": "sha256-vhlSkfn0zprEMbYgXxOERUQyLxsK2D7D3ESH+bFDp1k=",
    "v226/speech.js": "sha256-wG7JOQNLcbDz+qds8rGTmWORCT889279AWohXQELBiw=",
    "v226/store.js": "sha256-k41z1UQ7I2o48u4eGyiuTk8xioXCaHO39pMHGOz0ZT8=",
    "v226/study-stats.js": "sha256-xPKuTs/yo2ofK0p19AjEQlmbI65jrfSIsp2RioJ2PHM=",
    "v226/telemetry.js": "sha256-tceEXBH6uuBTHOEWUDYowcNLuGHAsCA6qZrkd5i0xX0=",
    "v226/theme.js": "sha256-VSceMQGq0KrrqUGbDhWO5Ae9MJgQL0jYw/PgBn8Ise8=",
    "v226/tour-layout.js": "sha256-oPD5mXDni9Mata/B9AzE+RqJJ+ZmZKKL10tjCAVDWD8=",
    "v226/tour.js": "sha256-b1nHIyzA+ScuYK3DZYKzwcViBCdCu0p330QWJP96R8Q=",
    "v226/tours.js": "sha256-Q8Xr0zJ7ZsXQNyTJ2BetvwqiqJKZtrKuWTEm7VBHn1o=",
    "v226/tutorial.js": "sha256-/3UdBfeVjDX/z4xFBQqNbZJr0peAuVcA5UsrcgOOIOA=",
    "v226/typed-answer.js": "sha256-coicLwwNMbZW72O8Frpt8cVJZU5geI+11rx1LX36A+4=",
    "v226/ui.js": "sha256-bt6wx1rO+36oNH2cbGv/hGgWGOIwUj/BZouwux/7Css=",
    "v226/vendor/anki/fflate.mjs": "sha256-W0gc/eMs4Dreb4jovjVh/6y1aWKuRFHaRQaw7TpsN4w=",
    "v226/vendor/anki/fzstd.mjs": "sha256-GpAfxaWMNJu9tPKqHmiGN+9WiR7FgkOp8M2GMWaw0qQ=",
    "v226/vendor/anki/sql-wasm-browser.wasm": "sha256-aRj9VMEZIBG4WvA2WoGUEShbtVebmuanMId4oXUKJ2U=",
    "v226/vendor/anki/sql-wasm.mjs": "sha256-q4N9poRLUu5qa9wxTkX4uhols1Pa5NIMoC+Eepb7VG8=",
    "v226/vendor/snowball/base-stemmer.js": "sha256-ynmCc0tTf6c2bXCQc2P3k77oLtQSeUxc1g8NYrJinsw=",
    "v226/vendor/snowball/danish-stemmer.js": "sha256-wKChTEW8SwaBCQgNa9k6IQtGJs8tuD9L5w8FdorCw7A=",
    "v226/vendor/snowball/dutch-stemmer.js": "sha256-R1kIDLMSAGqAUqhbX0fO2IB+kGWL7Qbt+JHbNoS6vtU=",
    "v226/vendor/snowball/english-stemmer.js": "sha256-dvXNDLhIRTzR620tKfzbrlmsg6jztCeB1Y1bTto4MB8=",
    "v226/vendor/snowball/french-stemmer.js": "sha256-wTpiGwIt1ww2UhmSHt4xKiXet/xODK35Mwuw05dCrNc=",
    "v226/vendor/snowball/german-stemmer.js": "sha256-262NQNDLFXsnxwY8kgoDC16D4aPZ8W8LJDpV53y8pvM=",
    "v226/vendor/snowball/italian-stemmer.js": "sha256-ktODbh5O4Tq95780C4tpmXPulWRFSsuNadluugIGjPA=",
    "v226/vendor/snowball/norwegian-stemmer.js": "sha256-JUVqEsirHM0A3rUN+D6gw63Trub/O8guKh7QgkFCk5s=",
    "v226/vendor/snowball/portuguese-stemmer.js": "sha256-VHrsc2y8dJ10M+DviVc8cE8GNidi16bd5dRFarz+7gg=",
    "v226/vendor/snowball/russian-stemmer.js": "sha256-tWjD+o4vIgBgUiAT/Q6If31HBTzN1VDf5cMhnyPPjqg=",
    "v226/vendor/snowball/spanish-stemmer.js": "sha256-2BPm3c3D1gqOZjmJzoiYwIpToXcTrB/GYLpRAp/X0CE=",
    "v226/vendor/snowball/swedish-stemmer.js": "sha256-+IheHPFOpJsOW+3IN90S5atauoIH1ILhDXeyMCnDdS8=",
    "v226/vendor/snowball/turkish-stemmer.js": "sha256-R1HzH1eAVysi2ImVO81iZolUX2gS5wccA4fgWzsgUFk=",
    "v226/version.js": "sha256-6ISn5rHHY9u6cZGfPL3aWwU4lPNvYMo33fM1VgwbAIg=",
    "v226/voices.js": "sha256-p+gKZvdzQa+TgegqF33PR4YtQ9BT0anC5pXqdahN0gU=",
    "v226/whatsnew.js": "sha256-JmK87tH6+PgfGNH9aFCgBemYtQ4oX67jxnsLrG8bxUQ=",
    "v226/wiktionary.js": "sha256-q/i3dKUKWEE9QIhl5rVkQ4E/KUn19oEvMAq1UmJV5k8=",
    "v226/word-index.js": "sha256-UhMjqT08fg5CfcMocPusrTbN6bOENmp1rlZ5NPEDQMg=",
    "index.html": "sha256-Eo2n02pu/Q7Np8/OAP8+JSVkUx/EIRZt9NArEtqb2ks=",
    "style.css": "sha256-SfS6hAwd8r2SlaGf+0jKKJ2lcv2ORa2IPPjXxePazEg=",
    "./": "sha256-Eo2n02pu/Q7Np8/OAP8+JSVkUx/EIRZt9NArEtqb2ks="
};
const ASSETS = "../app/app/src/main/";
const CORE = [
    "./", "index.html", "privacy.html", "privacy-sr.html", "licenses.html", "style.css", "manifest.webmanifest", "icon-180.png", "icon-192.png", "icon-192-snow.png", "icon-192-garland.png",
    "manifest-import.webmanifest", "manifest-sr.webmanifest", "manifest-import-sr.webmanifest", "manifest-en.webmanifest", "manifest-import-en.webmanifest",
    "v226/page-lang.js", "v226/import-screen.js", "v226/import-inbox.js", "v226/import-worker.js", "v226/import-review.js",
    "v226/anki/library-backup.js", "v226/anki/anki-reader.js", "v226/anki/anki-schema.js", "v226/anki/anki-error.js", "v226/anki/anki-html.js",
    "v226/anki/anki-text.js", "v226/anki/anki-language.js", "v226/anki/anki-entities.js", "v226/anki/anki-zstd.js",
    "v226/vendor/anki/fflate.mjs", "v226/vendor/anki/fzstd.mjs", "v226/vendor/anki/sql-wasm.mjs", "v226/vendor/anki/sql-wasm-browser.wasm",
    ASSETS + "assets/anki-languages.json", "v226/import-library.js", "v226/app.js", "v226/data.js", "v226/decks.js", "v226/repo.js", "v226/schedule.js", "v226/search.js", "v226/ijekavian.js", "v226/speech.js", "v226/store.js", "v226/study-stats.js", "v226/telemetry.js", "v226/ui.js", "v226/whatsnew.js", "v226/version.js", "v226/picture.js", "v226/theme.js", "v226/forms.js", "v226/grammar.js", "v226/tutorial.js", "v226/lemmas.js", "v226/word-index.js", "v226/tours.js", "v226/tour.js", "v226/tour-layout.js", "v226/season.js", "v226/share.js", "v226/qrcodegen.js",
    ASSETS + "assets/decks.json", ASSETS + "assets/ui.json", ASSETS + "assets/words.json", ASSETS + "assets/grammar.json", ASSETS + "assets/grammar-sr-en.json", ASSETS + "assets/grammar-ru-sr.json",
    ASSETS + "assets/whatsnew.json", ASSETS + "assets/forms.json", ASSETS + "assets/tutorial.json", ASSETS + "assets/tours.json",
    ASSETS + "assets/index-sr.txt", ASSETS + "assets/index-ru.txt", ASSETS + "assets/ijekavian.txt",
    ASSETS + "res/font/literata.ttf", ASSETS + "res/font/ruslan_display.ttf",
    "v226/vendor/snowball/base-stemmer.js", "v226/vendor/snowball/danish-stemmer.js", "v226/vendor/snowball/dutch-stemmer.js", "v226/vendor/snowball/english-stemmer.js", "v226/vendor/snowball/french-stemmer.js", "v226/vendor/snowball/german-stemmer.js", "v226/vendor/snowball/italian-stemmer.js", "v226/vendor/snowball/norwegian-stemmer.js", "v226/vendor/snowball/portuguese-stemmer.js", "v226/vendor/snowball/russian-stemmer.js", "v226/vendor/snowball/spanish-stemmer.js", "v226/vendor/snowball/swedish-stemmer.js", "v226/vendor/snowball/turkish-stemmer.js",
    "v226/school-list.js",
    "v226/wiktionary.js",
    "v226/school-exercises.js",
    "v226/example-notes.js",
    "v226/net.js",
    "v226/note-view.js",
    "v226/voices.js",
    "v226/deck-edits.js",
    "v226/languages.js",
    "v226/language-names.js",
    "v226/list-drafts.js",
    "v226/import-mail.js",
    "v226/catalogue.js",
    "v226/typed-answer.js",
    "v226/answer-ways.js", "v226/letter-snake.js",
    "v226/letter-tiles.js",
    "v226/menu.js",
    "v226/dialog-steps.js",
    "v226/progress-view.js",
    "v226/anki/anki-markup.js",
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
        event.respondWith(new Response("v226"));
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
