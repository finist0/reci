import * as R from "./repo.js";
import { ANKI_IMPORT_ENABLED, t } from "./decks.js";
import { watchErrors } from "./telemetry.js";
import { start } from "./ui.js";

watchErrors();

if ("serviceWorker" in navigator) navigator.serviceWorker.register(ANKI_IMPORT_ENABLED ? "sw.js?imports" : "sw.js").catch(() => {});

R.load().then(start).catch(err => {
    document.getElementById("app").innerHTML =
        `<div class="loading">${t("Не удалось загрузить словарь. Проверьте интернет и откройте снова.")}<br><small>${err}</small></div>`;
});
