// A choice: a field with the value in it that unfolds into the list of its entries, as a native
// <select> does, but in the place and the colours of the app (.menu-field and .menu-box in
// style.css). For the rows of the settings, the chip of the pair in the search and the import.
//
// Open, a box of its own lies over the field, on the same pixels: the first line is the value as
// it stood, the other entries come under it, and the box grows down only.
//
// The field has data-menu, a name of its own on the screen: a redraw replaces the field, and the
// open box finds the new one by it.

// The arrow of a field, turned over while it is open.
export const ARROW = "M16.59,8.59L12,13.17 7.41,8.59 6,10l6,6 6,-6z";

const EDGE = 8;
const TYPING_MS = 700, UNFOLD_MS = 150;

let shown = null;

const element = (tag, cls, ...inside) => {
    const el = document.createElement(tag);
    el.className = cls;
    el.append(...inside);
    return el;
};

const drawing = (path, cls = "") => {
    const drawn = document.createElement("template");
    drawn.innerHTML = `<svg class="ic ${cls}" viewBox="0 0 24 24" aria-hidden="true"><path d="${path}"/></svg>`;
    return drawn.content;
};

// The entry chosen; a field of the import may have none.
const chosen = (options, value) => options.find(o => o[0] === value) ?? [value, "—"];

// The field of a choice, closed: options are [value, text] of each entry. It is as wide as the
// longest of them, or of `widths`, the texts of all fields that are to be of one width: they stand
// unseen under the value, as drawings that no one reads out.
export function field(name, { title, options, value }, { lead = "", widths = options.map(o => o[1]) } = {}) {
    const present = chosen(options, value)[1];
    const text = element("span", "menu-value", present);
    text.dir = "auto";
    const unseen = element("span", "menu-widths", ...widths.map(label => {
        const line = element("i", "");
        line.dataset.text = label;
        return line;
    }));
    unseen.setAttribute("aria-hidden", "true");
    const el = element("button", "menu-field", ...(lead ? [drawing(lead)] : []), element("span", "menu-text", text, unseen), drawing(ARROW, "faint"));
    el.type = "button";
    el.value = value;
    el.dataset.menu = name;
    for (const [k, v] of [["role", "combobox"], ["aria-label", `${title}: ${present}`], ["aria-haspopup", "listbox"], ["aria-expanded", "false"]]) el.setAttribute(k, v);
    return el;
}

// options: [value, text] of each entry; pick gets the value of another entry than the one chosen.
// A long list has a line to search it under the first one: find(text) gives the values it finds, the
// best first, `kept` is a value that stays whatever is typed, and `none` says that nothing is found.
export function open(button, { title, options, value, pick, search }) {
    close();
    // Its key may be pressed when it is scrolled off the screen.
    button.scrollIntoView({ block: "nearest" });
    const dialog = button.closest("dialog");
    const entry = ([v], inside, cls) => {
        const item = element("div", cls, ...inside);
        item.setAttribute("role", "option");
        item.setAttribute("aria-selected", String(v === value));
        item.tabIndex = -1;
        item.dataset.value = v;
        return item;
    };
    const present = chosen(options, value), others = options.filter(o => o[0] !== value);
    // The first line has what the field has in it, drawn by the same rules.
    const head = entry(present, [...button.children].map(x => x.cloneNode(true)), "menu-head");
    const rest = element("div", "menu-rest", ...others.map(o => {
        const text = element("span", "", o[1]);
        text.dir = "auto";
        return entry(o, [text], "");
    }));
    rest.setAttribute("role", "none");
    const entries = [...rest.children], texts = [present, ...others].map(o => o[1]);
    const line = search ? searchLine(search) : null;
    // What the arrows go through, from the top down.
    let items = [head, ...(line ? [line] : []), ...entries];
    const list = element("div", `menu-box drop-menu ${button.querySelector(".ic:first-child") ? "led" : ""}`, head, ...(line ? [line] : []), rest);
    list.id = "drop-menu";
    list.setAttribute("role", "listbox");
    list.setAttribute("aria-label", title);
    // Nothing outside an open dialog can be reached, so its menu is inside it.
    (dialog ?? document.body).append(list);

    const abort = new AbortController();
    const menu = shown = { list, head, line, rest, button, abort, dialog, at: null };
    const find = () => {
        if (!menu.button?.isConnected)
            menu.button = (dialog ?? document).querySelector(`[data-menu="${CSS.escape(button.dataset.menu)}"]`);
        return menu.button;
    };
    const choose = v => {
        if (v === value) return void close();
        head.querySelector(".menu-value").textContent = options.find(o => o[0] === v)[1];
        close();
        pick(v);
        // A dialog draws itself anew at once, the app later and keeps the focus itself.
        find()?.focus({ preventScroll: true });
    };

    // Seen before the page sees them: a tap beside the menu closes it and does nothing else. On the
    // dialog, not the document, as an iPhone sends no click for a text without a listener near it.
    const listen = (target, type, run) => target.addEventListener(type, run, { capture: true, signal: abort.signal });
    const beside = ev => {
        if (list.contains(ev.target)) return;
        ev.preventDefault();
        ev.stopPropagation();
        if (ev.type === "click") close();
    };
    listen(dialog ?? document, "mousedown", beside);
    listen(dialog ?? document, "click", beside);
    // A redraw sets the scroll of the screen again: only one that moves the button closes.
    listen(document, "scroll", ev => {
        if (ev.target === rest || !find()) return;
        const r = menu.button.getBoundingClientRect();
        if (Math.abs(r.top - menu.at.top) > 1 || Math.abs(r.left - menu.at.left) > 1) close();
    });
    const resized = () => {
        makeRoom();
        place();
    };
    listen(window, "resize", resized);
    // The keyboard of a phone takes the room of the list, and the page is not told of it otherwise.
    if (line && globalThis.visualViewport) for (const type of ["resize", "scroll"]) listen(visualViewport, type, resized);
    // The way back of a phone cancels the dialog; where it may be refused, it closes the menu alone.
    if (dialog) listen(dialog, "cancel", ev => {
        close();
        if (!ev.cancelable) return;
        ev.preventDefault();
        ev.stopImmediatePropagation();
    });
    const told = () => {
        menu.button.setAttribute("aria-expanded", "true");
        menu.button.setAttribute("aria-controls", list.id);
    };
    menu.observer = new MutationObserver(() => {
        if (!list.isConnected || !find()) return void close();
        told();
        // The redraw took the room made in the old screen away.
        makeRoom();
        place();
    });
    menu.observer.observe(document.body, { childList: true, subtree: true });

    list.addEventListener("click", ev => {
        const item = ev.target.closest("[role=option]");
        if (item) choose(item.dataset.value);
    });
    // What the line finds, the best first, the present value too.
    let found = [];
    if (line) {
        const none = element("p", "menu-none");
        none.setAttribute("role", "status");
        rest.after(none);
        line.addEventListener("input", () => {
            const query = line.value.trim();
            found = query ? search.find(query).filter(v => v !== search.kept) : [];
            const kept = entries.find(e => e.dataset.value === search.kept);
            // The value chosen is above: found, it is not said to be missing.
            const seen = query ? [...found.map(v => entries.find(e => e.dataset.value === v)).filter(Boolean), ...(kept ? [kept] : [])] : entries;
            kept?.classList.toggle("menu-kept", !!query);
            none.textContent = query && !found.length ? search.none : "";
            rest.replaceChildren(...seen);
            rest.scrollTop = 0;
            items = [head, line, ...seen];
        });
    }
    let typed = "", typedAt = 0;
    list.addEventListener("keydown", ev => {
        // The keys of a method of input are its own.
        if (ev.isComposing) return;
        const i = items.indexOf(document.activeElement), writing = !!line && document.activeElement === line;
        const letter = ev.key.length === 1 && ev.key !== " " && !ev.ctrlKey && !ev.altKey && !ev.metaKey;
        let to = null;
        if (ev.key === "Tab") {
            // The focus is on the button again when the browser moves it on.
            close();
            return;
        } else if (ev.key === "ArrowDown") to = Math.min(i + 1, items.length - 1);
        else if (ev.key === "ArrowUp") to = Math.max(i - 1, 0);
        // The rest is typed into the line, and so is a letter over an entry: it comes there by itself.
        else if (writing && ev.key !== "Enter" && ev.key !== "Escape") return void ev.stopPropagation();
        else if (line && (letter || ev.key === "Backspace")) return void line.focus({ preventScroll: true });
        else if (ev.key === "Home") to = 0;
        else if (ev.key === "End") to = items.length - 1;
        else if (letter) {
            typed = ev.timeStamp - typedAt < TYPING_MS ? typed + ev.key.toLowerCase() : ev.key.toLowerCase();
            typedAt = ev.timeStamp;
            // One letter again and again goes through the entries that start with it.
            const one = [...typed].every(c => c === typed[0]);
            to = startsWith(texts, one ? typed[0] : typed, one ? i + 1 : i);
        } else if (ev.key !== "Enter" && ev.key !== " " && ev.key !== "Escape") return;
        ev.preventDefault();
        ev.stopPropagation();
        if (ev.key === "Escape") close();
        else if (writing && ev.key === "Enter") {
            // The best of what is found; the present value closes the list and changes nothing.
            if (!ev.repeat && found.length) choose(found[0]);
        } else if (ev.key === "Enter" || ev.key === " ") {
            // A key held since it opened the menu would choose at once.
            if (!ev.repeat && i >= 0) choose(items[i].dataset.value);
        } else if (to !== null) focus(items[to]);
    });

    told();
    makeRoom();
    place();
    if (!shown) return;
    // With a finger the list is seen first: the line would bring the keyboard over it.
    focus(line && !matchMedia("(pointer: coarse)").matches ? line : head);
    turn(shown, list.offsetHeight, true);
}

// The line a long list is searched by. An iPhone zooms the page to a smaller text than 16px.
function searchLine({ label }) {
    const input = element("input", "menu-search");
    for (const [k, v] of [["type", "text"], ["placeholder", label], ["aria-label", label], ["autocomplete", "off"], ["autocapitalize", "off"], ["spellcheck", "false"], ["enterkeyhint", "go"], ["dir", "auto"]])
        input.setAttribute(k, v);
    return input;
}

// The lowest line of the screen that a menu may take: over the keyboard, if it is searched.
const low = ({ line }) => (line && globalThis.visualViewport ? Math.min(innerHeight, visualViewport.offsetTop + visualViewport.height) : innerHeight) - EDGE;

// The first text from `from` on, and round again, that starts with what was typed; null for none.
export function startsWith(texts, typed, from) {
    for (let k = 0; k < texts.length; k++) {
        const i = (from + k) % texts.length;
        if (texts[i].toLowerCase().startsWith(typed)) return i;
    }
    return null;
}

// How far to scroll the page up for a box from top to bottom to end over the edge of the screen:
// no further than to the top of the page seen. What does not fit even so scrolls in the box.
export const lift = (box, page) => Math.max(0, Math.min(box.bottom - page.bottom, box.top - page.top));

// The box only grows down, so the page goes up for it, past its end if need be.
function makeRoom() {
    const { list, head, rest, button, dialog } = shown;
    const page = dialog ?? button.closest("[data-scroll]");
    if (!page) return;
    lay(shown, button);
    rest.style.maxHeight = "";
    const field = button.getBoundingClientRect();
    // The header of a dialog stays over what is scrolled, and would cover the field once closed.
    const header = dialog?.querySelector("header");
    const top = header ? header.getBoundingClientRect().bottom : page.getBoundingClientRect().top;
    const up = lift({ top: field.top, bottom: field.bottom + list.offsetHeight - head.offsetHeight },
        { top: Math.max(0, top) + EDGE, bottom: low(shown) });
    const short = Math.ceil(up - (page.scrollHeight - page.clientHeight - page.scrollTop));
    if (short > 0) {
        shown.lengthened = page;
        page.style.paddingBottom = `${parseFloat(getComputedStyle(page).paddingBottom) + short}px`;
    }
    page.scrollTop += up;
}

// The box over the field, to the pixel. A chip has no text while it is closed and so is narrower
// than its box.
function lay(menu, button) {
    const { list, head, line, rest } = menu;
    const field = button.getBoundingClientRect(), chip = !button.querySelector(".menu-text").offsetParent;
    Object.assign(list.style, { top: `${field.top}px`, left: `${field.left}px`, width: chip ? "max-content" : `${field.width}px`,
        maxWidth: `${innerWidth - EDGE - field.left}px` });
    const height = field.height - 2 * list.clientTop;
    head.style.minHeight = `${height}px`;
    list.style.setProperty("--line", `${height}px`);
    rest.style.maxHeight = `${Math.max(0, low(menu) - field.bottom - (line?.offsetHeight ?? 0))}px`;
}

function place() {
    const { button } = shown, field = button.getBoundingClientRect();
    if (field.bottom < 0 || field.top > innerHeight) return void close();
    lay(shown, button);
    shown.at = button.getBoundingClientRect();
}

// The box unfolds from its first line and folds to it; at once for those who asked for less motion.
function turn({ list, head }, full, out) {
    if (matchMedia("(prefers-reduced-motion: reduce)").matches) return null;
    const heights = [head.offsetHeight + 2 * list.clientTop, full].map(h => ({ height: `${h}px` }));
    return list.animate(out ? heights : heights.reverse(), { duration: UNFOLD_MS, easing: "ease-out" });
}

// What is left of a closed menu, only to be seen: it goes to where the field is drawn next.
function fold(menu, name) {
    const { list, dialog } = menu;
    list.classList.replace("drop-menu", "menu-fold");
    for (const k of ["id", "role", "aria-label"]) list.removeAttribute(k);
    list.inert = true;
    const folding = turn(menu, list.offsetHeight, false);
    if (!folding) return void list.remove();
    folding.onfinish = folding.oncancel = () => list.remove();
    requestAnimationFrame(() => {
        const field = (dialog ?? document).querySelector(`[data-menu="${CSS.escape(name)}"]`);
        if (field) lay(menu, field);
        else list.remove();
    });
}

// Within the menu only: scrollIntoView would move the page under it too.
function focus(item) {
    const { rest } = shown;
    item.focus({ preventScroll: true });
    if (!rest.contains(item)) return;
    const box = rest.getBoundingClientRect(), at = item.getBoundingClientRect(), kept = rest.querySelector(".menu-kept");
    // The entry that stays lies over the end of the list.
    const bottom = kept && kept !== item ? kept.getBoundingClientRect().top : box.bottom;
    if (at.top < box.top) rest.scrollTop -= box.top - at.top;
    else if (at.bottom > bottom) rest.scrollTop += at.bottom - bottom;
}

// Whether there was a menu to close. The focus goes back to its button.
export function close() {
    if (!shown) return false;
    const menu = shown, { list, button, abort, observer, lengthened } = menu;
    shown = null;
    abort.abort();
    observer.disconnect();
    if (lengthened) lengthened.style.paddingBottom = "";
    if (list.isConnected && button) fold(menu, button.dataset.menu);
    else list.remove();
    if (button?.isConnected) {
        button.setAttribute("aria-expanded", "false");
        button.removeAttribute("aria-controls");
        button.focus({ preventScroll: true });
    }
    return true;
}

// The arrows open the menu of the button in focus, as they do that of a native one.
export function openByArrow(ev) {
    if (ev.key !== "ArrowDown" && ev.key !== "ArrowUp" || !ev.target.matches?.('[aria-haspopup="listbox"]')) return;
    ev.preventDefault();
    ev.target.click();
}
