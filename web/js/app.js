import * as R from "./repo.js";
import { ANKI_IMPORT_ENABLED, t } from "./decks.js";
import { watchErrors } from "./telemetry.js";
import { start } from "./ui.js";

watchErrors();

if ("serviceWorker" in navigator) {
    if (ANKI_IMPORT_ENABLED) {
        const worker = new URL("sw-import.js",document.baseURI);
        const action = new URL("receive-deck",document.baseURI);
        const receiver = navigator.serviceWorker.register("sw-receive.js",{scope:action.href,type:"module"});
        async function advertise() {
            const registration = await receiver;
            if (!registration.active) {
                const installing = registration.installing ?? registration.waiting;
                installing?.addEventListener("statechange",() => { if (installing.state === "activated") advertise(); });
                return;
            }
            if (navigator.serviceWorker.controller?.scriptURL === worker.href)
                document.querySelector('link[rel="manifest"]').href = "manifest-import.webmanifest";
        }
        receiver.catch(() => {});
        navigator.serviceWorker.addEventListener("controllerchange",() => advertise().catch(() => {}));
        navigator.serviceWorker.register(worker).then(advertise,() => navigator.serviceWorker.register("sw.js")).catch(() => {});
    } else navigator.serviceWorker.register("sw.js").catch(() => {});
}

R.load().then(start).catch(err => {
    document.getElementById("app").innerHTML =
        `<div class="loading">${t("Не удалось загрузить словарь. Проверьте интернет и откройте снова.")}<br><small>${err}</small></div>`;
});
