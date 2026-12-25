// A phone-sized headless Chrome driven over the DevTools protocol, and a static server for the
// repository, so the UI tests need nothing but Node and Chrome. CHROME overrides the binary.

import { spawn } from "node:child_process";
import { createServer } from "node:http";
import { createServer as httpsServer } from "node:https";
import { mkdtempSync, readFileSync, rmSync, statSync } from "node:fs";
import { tmpdir } from "node:os";
import { extname, join, normalize, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = resolve(fileURLToPath(import.meta.url), "../../../..");
const TYPES = {
    ".html": "text/html", ".js": "text/javascript", ".mjs": "text/javascript", ".css": "text/css",
    ".json": "application/json", ".webmanifest": "application/manifest+json", ".png": "image/png",
    ".svg": "image/svg+xml", ".ttf": "font/ttf", ".kts": "text/plain",
};

// The statistics server is faked at /srv: it keeps what it gets and answers with `status`.
// `files` stands in for repository files: "/app/app/build.gradle.kts" -> its text.
export function serve({ files = {}, onRequest, intercept, tls } = {}) {
    const posts = [];
    const status = { ping: 204, feedback: 204, forget: 204 };
    const handle = (req, res) => {
        if (intercept?.(req,res)) return;
        onRequest?.(req);
        const srv = req.url.match(/^\/srv\/(ping|feedback|forget)$/);
        if (srv && req.method === "POST") {
            let body = "";
            req.on("data", c => (body += c));
            req.on("end", () => {
                posts.push({ kind: srv[1], body: JSON.parse(body) });
                res.writeHead(status[srv[1]]);
                res.end();
            });
            return;
        }
        let path = normalize(decodeURIComponent(new URL(req.url, "http://x").pathname));
        if (path.endsWith("/")) path += "index.html";
        if (path in files) {
            res.writeHead(200, { "content-type": TYPES[extname(path)] ?? "text/plain" });
            res.end(files[path]);
            return;
        }
        // The notes on examples come only from `files`: they change with the site, and a test of
        // something else must not depend on which examples have one.
        if (path.startsWith("/dict/notes/")) {
            res.writeHead(404);
            res.end();
            return;
        }
        const file = join(ROOT, path);
        try {
            if (!file.startsWith(ROOT) || !statSync(file).isFile()) throw new Error();
            res.writeHead(200, { "content-type": TYPES[extname(file)] ?? "application/octet-stream" });
            res.end(readFileSync(file));
        } catch {
            res.writeHead(404);
            res.end();
        }
    };
    const server = tls ? httpsServer(tls,handle) : createServer(handle);
    return new Promise(ok => server.listen(0, "127.0.0.1", () => ok({
        url: `${tls ? "https" : "http"}://127.0.0.1:${server.address().port}/web/`,
        posts,
        status,
        // Answers a request `intercept` held back.
        handle,
        close: () => server.close(),
    })));
}

const sleep = ms => new Promise(r => setTimeout(r, ms));

// `telemetry` is the stored statistics state the page starts with; by default the notice about
// statistics was already shown and closed, so that it does not get in the way of other tests.
// `storage` holds more local storage entries, set for the first page load only. `lang` is the
// language the browser asks pages in; a first start takes the interface language from it. A
// first start asks for the languages only with `intro`, so that other tests start on the cards.
// The tours over the screens come only with `tours`, for the same reason. `today` is the date the
// app takes for the device's ("YYYY-MM-DD", v225/season.js): a summer day unless a test asks for
// another, so that no test sees the winter icon just because it runs in winter.
export async function launch({ telemetry = { noticeShown: true, noticeClosed: true }, storage = {}, lang = "ru-RU", intro = false, tours = false, trustedSpki, today = "2026-07-01" } = {}) {
    if (!intro) storage = { "reci.intro": "done", ...storage };
    if (!tours) storage = { "reci.tours": "off", ...storage };
    const profile = mkdtempSync(join(tmpdir(), "reci-ui-"));
    const chrome = spawn(process.env.CHROME ?? "google-chrome", ["--headless=new", ...(trustedSpki ? ["--ignore-certificate-errors-spki-list="+trustedSpki] : []), "--disable-gpu", "--no-first-run",
        "--no-default-browser-check", "--remote-debugging-port=0", `--user-data-dir=${profile}`, "--lang=ru", "about:blank"],
    { stdio: ["ignore", "ignore", "pipe"], detached: true });
    let stderr = "";
    chrome.stderr.on("data", d => { stderr = (stderr + d).slice(-2000); });
    let port;
    // A cold CI runner has been seen to take more than ten seconds over the first start.
    for (let i = 0; i < 300 && !port; i++) {
        await sleep(100);
        try {
            port = readFileSync(join(profile, "DevToolsActivePort"), "utf-8").split("\n")[0];
        } catch {}
    }
    if (!port) throw new Error(`Chrome did not start; set CHROME to its binary. Its last words:\n${stderr}`);
    const tabs = await (await fetch(`http://127.0.0.1:${port}/json`)).json();
    const ws = new WebSocket(tabs.find(t => t.type === "page").webSocketDebuggerUrl);
    await new Promise(r => ws.addEventListener("open", r, { once: true }));

    let id = 0;
    const waiting = new Map();
    const errors = [];
    ws.addEventListener("message", ev => {
        const m = JSON.parse(ev.data);
        if (m.id && waiting.has(m.id)) {
            waiting.get(m.id)(m);
            waiting.delete(m.id);
        } else if (m.method === "Runtime.exceptionThrown") {
            errors.push(m.params.exceptionDetails.exception?.description ?? m.params.exceptionDetails.text);
        } else if (m.method === "Runtime.consoleAPICalled" && m.params.type === "error") {
            errors.push(m.params.args.map(a => a.value ?? a.description).join(" "));
        }
    });
    const send = (method, params = {}) => new Promise((ok, fail) => {
        if (ws.readyState !== WebSocket.OPEN) return fail(new Error(`${method}: the browser is closed`));
        const n = ++id;
        waiting.set(n, m => (m.error ? fail(new Error(`${method}: ${m.error.message}`)) : ok(m.result)));
        ws.send(JSON.stringify({ id: n, method, params }));
    });
    await send("Runtime.enable");
    await send("Page.enable");
    await send("Network.enable");
    await send("Emulation.setDeviceMetricsOverride", { width: 390, height: 844, deviceScaleFactor: 2, mobile: true });
    await send("Emulation.setTouchEmulationEnabled", { enabled: true, maxTouchPoints: 5 });
    // CPU=4: a page four times slower, as on a slow runner or phone.
    if (process.env.CPU) await send("Emulation.setCPUThrottlingRate", { rate: Number(process.env.CPU) });
    if (lang) await send("Emulation.setUserAgentOverride", { userAgent: (await send("Browser.getVersion")).userAgent, acceptLanguage: lang });
    await send("Page.addScriptToEvaluateOnNewDocument", { source: `
        window.reciServer = location.origin + "/srv";
        window.reciToday = ${JSON.stringify(today)};
        addEventListener("click", () => (window.reciClicked = true), true);
        try {
            if (!localStorage.getItem("reci.telemetry")) localStorage.setItem("reci.telemetry", ${JSON.stringify(JSON.stringify(telemetry))});
            if (!sessionStorage.getItem("reci.preset")) {
                sessionStorage.setItem("reci.preset", "1");
                for (const [k, v] of Object.entries(${JSON.stringify(storage)})) localStorage.setItem(k, v);
            }
        } catch {}` });

    const page = {
        errors,
        sleep,
        send,
        async eval(expr) {
            const r = await send("Runtime.evaluate", { expression: expr, awaitPromise: true, returnByValue: true });
            if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description ?? r.exceptionDetails.text);
            return r.result.value;
        },
        async open(url) {
            const errs = errors.length;
            const { errorText } = await send("Page.navigate", { url });
            if (errorText) throw new Error(`${url}: ${errorText}`);
            await page.started(errs);
        },
        async reload() {
            // The old document shows its screen until the new one replaces it.
            await page.eval("window.reciOld = true");
            const errs = errors.length;
            await send("Page.reload", {});
            await page.started(errs, "!window.reciOld");
        },
        // A start that throws fails at once, one that is only slow gets a minute.
        async started(errs, also = "true") {
            await page.waitFor(`(${also}) && document.querySelector('.screen')`, 60000, () => {
                if (errors.length > errs) throw new Error(`the page broke while starting:\n${errors.slice(errs).join("\n")}`);
            });
        },
        // `check` runs between the tries and may throw to stop the wait early.
        async waitFor(expr, ms = 20000, check = () => {}) {
            const end = Date.now() + ms;
            for (;;) {
                if (await page.eval(`(async () => !!(await (${expr})))()`).catch(() => false)) return;
                check();
                if (Date.now() > end) break;
                await sleep(50);
            }
            const state = await page.eval("document.readyState + ' ' + location.href").catch(e => e.message);
            throw new Error(`timed out after ${ms} ms waiting for ${expr} (page: ${state}; errors: ${JSON.stringify(errors)})`);
        },
        // The opposite wait, for what must not change: whether `expr` holds at every look through
        // `ms`; false at the first look it does not.
        async stays(expr, ms) {
            const holds = () => page.eval(`(async () => !!(await (${expr})))()`).catch(() => false);
            for (const end = Date.now() + ms; Date.now() < end; await sleep(50)) if (!await holds()) return false;
            return holds();
        },
        // Centre of the first element matching the selector whose text includes `text`.
        async point(sel, text = "") {
            const p = await page.eval(`(() => { const el = [...document.querySelectorAll(${JSON.stringify(sel)})]
                .find(e => e.textContent.includes(${JSON.stringify(text)}));
                if (!el) return null; el.scrollIntoView({ block: "nearest" }); const r = el.getBoundingClientRect();
                return { x: r.x + r.width / 2, y: r.y + r.height / 2 }; })()`);
            if (!p) throw new Error(`no ${sel} "${text}" on screen`);
            return p;
        },
        // A real touch, so the page sees the same events as from a finger. The page tells a tap
        // from a hold by the times of the events too, and a busy page acks the start of a touch
        // late: the times are given, or a tap would last as long as the page was busy.
        tap: async (sel, text = "", hold = 0) => page.touch(await page.point(sel, text), hold),
        async touch({ x, y }, hold = 0) {
            await page.eval("window.reciClicked = false");
            const start = Date.now() / 1000;
            await send("Input.dispatchTouchEvent", { type: "touchStart", touchPoints: [{ x, y }], timestamp: start });
            await sleep(hold || 40);
            await send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [], timestamp: start + (hold || 40) / 1000 });
            // A busy page gets the click long after the touch. A disabled button never gets one.
            if (!hold) await page.waitFor("window.reciClicked !== false", 2000).catch(() => {});
            await sleep(200);
        },
        // One finger through the middles of the elements, lifted at the last unless told to stay.
        async draw(selectors, { lift = true } = {}) {
            const points = [];
            for (const sel of selectors) points.push(await page.point(sel));
            await send("Input.dispatchTouchEvent", { type: "touchStart", touchPoints: [points[0]] });
            for (const p of points.slice(1)) await send("Input.dispatchTouchEvent", { type: "touchMove", touchPoints: [p] });
            if (lift) await page.lift();
        },
        lift: () => send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [] }),
        // A choice (v225/menu.js) by the name of its field: its entries as [value, text], the one
        // chosen first,
        // and a pick by the finger, as a person makes it.
        async menuOptions(name) {
            await page.tap(`[data-menu="${name}"]`);
            const options = await page.eval(`[...document.querySelectorAll(".drop-menu [role=option]")].map(o => [o.dataset.value, (o.querySelector('.menu-value') ?? o).textContent])`);
            await page.escape();
            return options;
        },
        async choose(name, value) {
            await page.tap(`[data-menu="${name}"]`);
            await page.tap(`.drop-menu [data-value="${value}"]`);
        },
        longPress: (sel, text = "") => page.tap(sel, text, 800),
        async type(text) {
            await send("Input.insertText", { text });
            await sleep(150);
        },
        async enter() {
            for (const type of ["keyDown", "keyUp"]) {
                await send("Input.dispatchKeyEvent", { type, key: "Enter", code: "Enter", windowsVirtualKeyCode: 13, text: type === "keyDown" ? "\r" : undefined });
            }
            await sleep(150);
        },
        // A key without a text, by its name and its Windows code.
        async key(key, code) {
            for (const type of ["rawKeyDown", "keyUp"])
                await send("Input.dispatchKeyEvent", { type, key, code: key, windowsVirtualKeyCode: code });
            await sleep(150);
        },
        escape: () => page.key("Escape", 27),
        // Shift+reload: the new document skips the installed worker.
        async forceReload() {
            await page.eval("window.reciOld = true");
            const errs = errors.length;
            await send("Page.reload", { ignoreCache: true });
            await page.started(errs, "!window.reciOld");
        },
        async offline(on) {
            await send("Network.emulateNetworkConditions", { offline: on, latency: 0, downloadThroughput: -1, uploadThroughput: -1 });
        },
        text: () => page.eval("document.getElementById('app').innerText"),
        async close() {
            ws.close();
            // Chrome's helper processes keep writing the profile after the browser exits: stop the
            // whole process group, and never let a leftover temporary profile fail a test.
            const alive = () => {
                try {
                    process.kill(-chrome.pid, 0);
                    return true;
                } catch {
                    return false;
                }
            };
            try {
                process.kill(-chrome.pid, "SIGTERM");
            } catch {}
            for (let i = 0; i < 50 && alive(); i++) await sleep(100);
            if (alive()) process.kill(-chrome.pid, "SIGKILL");
            try {
                rmSync(profile, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 });
            } catch {}
        },
    };
    return page;
}
