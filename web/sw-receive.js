import {ANKI_IMPORT_ENABLED} from "./js/decks.js";
import {receiveShare} from "./js/import-inbox.js";

const base = new URL("./",self.location.href);
self.addEventListener("install",event => event.waitUntil(self.skipWaiting()));
self.addEventListener("activate",event => event.waitUntil(self.clients.claim()));
self.addEventListener("fetch",event => {
    const url = new URL(event.request.url);
    if (event.request.method !== "POST" || url.origin !== base.origin || url.pathname !== base.pathname+"receive-deck") return;
    // The OS may retain the manifest after the app rolls back.
    event.respondWith(ANKI_IMPORT_ENABLED ? receiveShare(event.request,base) : Response.redirect(base,303));
});
