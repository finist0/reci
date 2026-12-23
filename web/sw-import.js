// The shell and its lazy modules are an atomic install. Publish the next graph
// under new URLs and keep the previous graph available to open documents.
const CACHE = "reci-shell-216-22111174eb51cf64";
const integrity = {
    "v216/anki/anki-entities.js": "sha256-5I00OUV7mXvVaRR/ypJ2TeFKZZ5bnzwGrCX4hVdkpH0=",
    "v216/anki/anki-error.js": "sha256-mgBgvZKk7e7LbwUMtWkBfvwJeWyiGoBGvjs2yWzB5CI=",
    "v216/anki/anki-html.js": "sha256-Oi83jyu2gG1iJtN7wW/r5qOJ4SM25vQhvlveA71LmyI=",
    "v216/anki/anki-language.js": "sha256-WBGG5/VQOqoOekymnv1uCBd/DdWMUlfNNihk5db2DDg=",
    "v216/anki/anki-reader.js": "sha256-plpTjVJRWn6u44cwJmgSF9DEmHjq+O0DuZG2TVnUUec=",
    "v216/anki/anki-schema.js": "sha256-skxLVDeBw5Q3v2XOSVgm+a7/FltqFjc3DmhUIBxfItg=",
    "v216/anki/anki-text.js": "sha256-2bRVo5MmTXv2MJaKMM59IMEZXq2DZtbevImw47aytQk=",
    "v216/anki/anki-zstd.js": "sha256-jtXbKg2kgAx4Jq9PCKah9tMz6Y3Szm5hgYht2hTRVSE=",
    "v216/anki/library-backup.js": "sha256-1InKkQUBfAbu2gqCZkp6MlNUdgqL1S2+Pr+Hek4VdIc=",
    "v216/app.js": "sha256-pIEnC75AVRCrPrOq1T4mZU3FR9VLmFcRwPB6VmplXrA=",
    "v216/data.js": "sha256-52bSW5UXYEe76nAo5WhSIPmJVeqMRii1or59OddQYA8=",
    "v216/decks.js": "sha256-TA1QSoDDJUZthPJp43i2kmsabnwggNNctI/AjI1tOnk=",
    "v216/example-notes.js": "sha256-ytqUz2FhNSf4H+NRoF3ez8q99YXp+hpyZCHSb4p/vdQ=",
    "v216/forms.js": "sha256-YShnX3j/b256E2xqhYY1a/cJAX6zewSdzVXiUY4rD18=",
    "v216/grammar.js": "sha256-t9NU1HSLB4mU3XQgJcQ0mCWfhr7u76FfagiTihIfPWc=",
    "v216/import-inbox.js": "sha256-KQyyq+c/NQhuvn6Z9iLKFXzYZShTgEBfhgjUdFc6iPQ=",
    "v216/import-library.js": "sha256-zlvQ5WDvyevl3hUN+AE1k2dj4lbLTkxb90PTT/v6Qac=",
    "v216/import-mail.js": "sha256-tR++7L0m+ZWPIsiw6MUMi2h+QrMS9K5dpvwNllpWzNM=",
    "v216/import-review.js": "sha256-vlyaQYQywSppVuXsUN2NWqreRJWjt295WDA67H6s6XI=",
    "v216/import-screen.js": "sha256-wTyF0B8bn7tvgyv4noPm6vMXOaa3c47sEoCxcaoddGA=",
    "v216/import-worker.js": "sha256-bLp11hJGD+S/0/hVYRtiETHP6+sM/Vt4zTcV+29SjmQ=",
    "v216/lemmas.js": "sha256-4yM2rueTkQShS35eOz2ee9wKqlMbh7WDiumo0Oi70O0=",
    "v216/list-drafts.js": "sha256-JbDYzRJGvbSU/+6ld+jf0Mo49Ac7j1GzbOLwAH3y+wU=",
    "v216/net.js": "sha256-3xrTPZQrbslZyVBWUzQBkAmtkziENT3x4Yb0x3ylijs=",
    "v216/note-view.js": "sha256-QidlD9v55YpVywPdcvEQXhlUn6L30fO5i4QbuM4lC0A=",
    "v216/picture.js": "sha256-MWoIjKw8dhxQXDHDOB5J2KZDeU6TQL0aK0kxomT2iEk=",
    "v216/qrcodegen.js": "sha256-sRqW+2nj/YcejG9Rb/ZdMWzaUvsW2/7CylxKwdfYPfY=",
    "v216/repo.js": "sha256-jZjwlt2x+VmsPTVoFFAMHIUBiLjFje8WcmHxpZJk0Pg=",
    "v216/schedule.js": "sha256-a4qcGu8gaYHzICHQV1pfdd4F7z7btJWrth8DCOh9rQU=",
    "v216/school-exercises.js": "sha256-+Eh6eOs05iZ7GHakaJwqkgHMnZ9S8V8lI3j7Hb1nEtE=",
    "v216/school-list.js": "sha256-g6YezK0DTqTVC2+vnwFvcr8iUQswGc4xSm1Yu9pAWdE=",
    "v216/search.js": "sha256-uq5l4tggNA276Z7X0yat8gbdGU1jCPMglIN7CLEffd4=",
    "v216/season.js": "sha256-KOjk9tkcn/IvxnZSgZzl5TE8NBLjV5S92MDQ5qLn/Aw=",
    "v216/share.js": "sha256-vhlSkfn0zprEMbYgXxOERUQyLxsK2D7D3ESH+bFDp1k=",
    "v216/speech.js": "sha256-wG7JOQNLcbDz+qds8rGTmWORCT889279AWohXQELBiw=",
    "v216/store.js": "sha256-RW60icEfv4CZ547EGYSNUM7VQmlU0QY5u+dawePZNHg=",
    "v216/telemetry.js": "sha256-Zo75Lfd3OkHcXrQaFFmG8Y94FFbx1eFerdfN++sH8SA=",
    "v216/theme.js": "sha256-mcibit+wUkTEnf0L0ZckdvBIYvhvQixSpgKwp/qlNiI=",
    "v216/tour-layout.js": "sha256-oPD5mXDni9Mata/B9AzE+RqJJ+ZmZKKL10tjCAVDWD8=",
    "v216/tour.js": "sha256-Kp9GHiD3qhzUOMpD9lk9YXYmEBfWWTRfiieK6eciv2M=",
    "v216/tours.js": "sha256-vc29Y6p8EvrfKD4+vJL85lL/lxLWlqv2gZlsm0x8nxM=",
    "v216/tutorial.js": "sha256-/3UdBfeVjDX/z4xFBQqNbZJr0peAuVcA5UsrcgOOIOA=",
    "v216/typed-answer.js": "sha256-MTXBTV+Jicpx74WYSgUeZytwMK5Ppo2xTZUFJ3elHUU=",
    "v216/ui.js": "sha256-trDtS0KFl1MNZWYdENSBIp3lQVNwJXUnBkVIuX3ZnFs=",
    "v216/vendor/anki/fflate.mjs": "sha256-W0gc/eMs4Dreb4jovjVh/6y1aWKuRFHaRQaw7TpsN4w=",
    "v216/vendor/anki/fzstd.mjs": "sha256-GpAfxaWMNJu9tPKqHmiGN+9WiR7FgkOp8M2GMWaw0qQ=",
    "v216/vendor/anki/sql-wasm-browser.wasm": "sha256-aRj9VMEZIBG4WvA2WoGUEShbtVebmuanMId4oXUKJ2U=",
    "v216/vendor/anki/sql-wasm.mjs": "sha256-q4N9poRLUu5qa9wxTkX4uhols1Pa5NIMoC+Eepb7VG8=",
    "v216/vendor/snowball/base-stemmer.js": "sha256-ynmCc0tTf6c2bXCQc2P3k77oLtQSeUxc1g8NYrJinsw=",
    "v216/vendor/snowball/danish-stemmer.js": "sha256-wKChTEW8SwaBCQgNa9k6IQtGJs8tuD9L5w8FdorCw7A=",
    "v216/vendor/snowball/dutch-stemmer.js": "sha256-R1kIDLMSAGqAUqhbX0fO2IB+kGWL7Qbt+JHbNoS6vtU=",
    "v216/vendor/snowball/english-stemmer.js": "sha256-dvXNDLhIRTzR620tKfzbrlmsg6jztCeB1Y1bTto4MB8=",
    "v216/vendor/snowball/french-stemmer.js": "sha256-wTpiGwIt1ww2UhmSHt4xKiXet/xODK35Mwuw05dCrNc=",
    "v216/vendor/snowball/german-stemmer.js": "sha256-262NQNDLFXsnxwY8kgoDC16D4aPZ8W8LJDpV53y8pvM=",
    "v216/vendor/snowball/italian-stemmer.js": "sha256-ktODbh5O4Tq95780C4tpmXPulWRFSsuNadluugIGjPA=",
    "v216/vendor/snowball/norwegian-stemmer.js": "sha256-JUVqEsirHM0A3rUN+D6gw63Trub/O8guKh7QgkFCk5s=",
    "v216/vendor/snowball/portuguese-stemmer.js": "sha256-VHrsc2y8dJ10M+DviVc8cE8GNidi16bd5dRFarz+7gg=",
    "v216/vendor/snowball/russian-stemmer.js": "sha256-tWjD+o4vIgBgUiAT/Q6If31HBTzN1VDf5cMhnyPPjqg=",
    "v216/vendor/snowball/spanish-stemmer.js": "sha256-2BPm3c3D1gqOZjmJzoiYwIpToXcTrB/GYLpRAp/X0CE=",
    "v216/vendor/snowball/swedish-stemmer.js": "sha256-+IheHPFOpJsOW+3IN90S5atauoIH1ILhDXeyMCnDdS8=",
    "v216/vendor/snowball/turkish-stemmer.js": "sha256-R1HzH1eAVysi2ImVO81iZolUX2gS5wccA4fgWzsgUFk=",
    "v216/voices.js": "sha256-p+gKZvdzQa+TgegqF33PR4YtQ9BT0anC5pXqdahN0gU=",
    "v216/whatsnew.js": "sha256-8AOxL305wL4xBAt4zSpClsNBVsZY1h28CXirihMElHY=",
    "v216/wiktionary.js": "sha256-q/i3dKUKWEE9QIhl5rVkQ4E/KUn19oEvMAq1UmJV5k8=",
    "v216/word-index.js": "sha256-UhMjqT08fg5CfcMocPusrTbN6bOENmp1rlZ5NPEDQMg=",
    "index.html": "sha256-bdQP3aJP+0jV4ElpVvfdPkORFtkB3K4ymQSk+8+z8h4=",
    "style.css": "sha256-3GN7iUlAWqD9byBzl2ZyYe9jIRvzBoHANdOd2fyHqq8=",
    "./": "sha256-bdQP3aJP+0jV4ElpVvfdPkORFtkB3K4ymQSk+8+z8h4="
};
const ASSETS = "../app/app/src/main/";
const CORE = [
    "./", "index.html", "privacy.html", "licenses.html", "style.css", "manifest.webmanifest", "icon-180.png", "icon-192.png", "icon-192-snow.png", "icon-192-garland.png",
    "manifest-import.webmanifest", "v216/import-screen.js", "v216/import-inbox.js", "v216/import-worker.js", "v216/import-review.js",
    "v216/anki/library-backup.js", "v216/anki/anki-reader.js", "v216/anki/anki-schema.js", "v216/anki/anki-error.js", "v216/anki/anki-html.js",
    "v216/anki/anki-text.js", "v216/anki/anki-language.js", "v216/anki/anki-entities.js", "v216/anki/anki-zstd.js",
    "v216/vendor/anki/fflate.mjs", "v216/vendor/anki/fzstd.mjs", "v216/vendor/anki/sql-wasm.mjs", "v216/vendor/anki/sql-wasm-browser.wasm",
    ASSETS + "assets/anki-languages.json", "v216/import-library.js", "v216/app.js", "v216/data.js", "v216/decks.js", "v216/repo.js", "v216/schedule.js", "v216/search.js", "v216/speech.js", "v216/store.js", "v216/telemetry.js", "v216/ui.js", "v216/whatsnew.js", "v216/picture.js", "v216/theme.js", "v216/forms.js", "v216/grammar.js", "v216/tutorial.js", "v216/lemmas.js", "v216/word-index.js", "v216/tours.js", "v216/tour.js", "v216/tour-layout.js", "v216/season.js", "v216/share.js", "v216/qrcodegen.js",
    ASSETS + "assets/decks.json", ASSETS + "assets/ui.json", ASSETS + "assets/words.json", ASSETS + "assets/grammar.json", ASSETS + "assets/grammar-sr-en.json",
    ASSETS + "assets/whatsnew.json", ASSETS + "assets/forms.json", ASSETS + "assets/tutorial.json", ASSETS + "assets/tours.json",
    ASSETS + "assets/index-sr.txt", ASSETS + "assets/index-ru.txt",
    ASSETS + "res/font/literata.ttf", ASSETS + "res/font/ruslan_display.ttf",
    "../app/app/build.gradle.kts",
    "v216/vendor/snowball/base-stemmer.js", "v216/vendor/snowball/danish-stemmer.js", "v216/vendor/snowball/dutch-stemmer.js", "v216/vendor/snowball/english-stemmer.js", "v216/vendor/snowball/french-stemmer.js", "v216/vendor/snowball/german-stemmer.js", "v216/vendor/snowball/italian-stemmer.js", "v216/vendor/snowball/norwegian-stemmer.js", "v216/vendor/snowball/portuguese-stemmer.js", "v216/vendor/snowball/russian-stemmer.js", "v216/vendor/snowball/spanish-stemmer.js", "v216/vendor/snowball/swedish-stemmer.js", "v216/vendor/snowball/turkish-stemmer.js",
    "v216/school-list.js",
    "v216/wiktionary.js",
    "v216/school-exercises.js",
    "v216/example-notes.js",
    "v216/net.js",
    "v216/note-view.js",
    "v216/voices.js",
    "v216/list-drafts.js",
    "v216/import-mail.js",
    "v216/typed-answer.js",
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
        event.respondWith(new Response("v216"));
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
