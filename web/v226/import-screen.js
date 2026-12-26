import { t, tOf, locale, current } from "./decks.js";
import { ImportLibrary, canonicalTag } from "./import-library.js";
import { address, linkName, stage, renew, claim, jobs, discard, replace, download, limit } from "./import-inbox.js";
import { impact, roleLabels as labels } from "./import-review.js";
import { shownMeaning } from "./deck-edits.js";
import { findLanguages, languageNames, nameOf } from "./languages.js";
import { importedSenses } from "./anki/anki-text.js";
import { plainText } from "./anki/anki-markup.js";
import { fold } from "./search.js";
import * as List from "./school-list.js";
import * as Drafts from "./list-drafts.js";
import * as Wiki from "./wiktionary.js";
import * as Mail from "./import-mail.js";
import * as T from "./telemetry.js";
import * as Catalogue from "./catalogue.js";
import * as Menu from "./menu.js";
import { steps } from "./dialog-steps.js";
import { icon } from "./ui.js";

const cors = "Нужна прямая ссылка HTTPS. Сайт должен разрешать CORS. Если ссылка не открывается, скачайте файл и выберите его здесь.";
const errors = {
    quota:"Недостаточно места. Освободите место и повторите импорт.",
    limit:"Колода слишком велика. Экспортируйте меньший раздел.",
    invalidURL:"Введите прямую ссылку HTTPS без имени пользователя и пароля",
    collectionBackup:"Резервная копия Anki не поддерживается. Экспортируйте колоду.",
    invalidMapping:"Проверьте языки и поля слова и перевода", invalidLanguage:"Проверьте языки и поля слова и перевода",
    staleRevision:"Колода изменилась. Откройте её снова.", network:cors, busy:"Завершите или закройте другой импорт",
    unsupportedFormat:"Выберите файл APKG, CSV, TSV или TXT",
    listName:"Введите название списка", listEmpty:"Добавьте в список хотя бы одно слово",
    listMissing:"Впишите перевод или уберите слова без перевода",
    deckName:"Введите название колоды", emptyWord:"Впишите и слово, и перевод",
    lastWord:"В колоде должно остаться хотя бы одно слово. Ненужную колоду можно удалить целиком.",
    catalogueNetwork:"Не удалось скачать колоду. Проверьте интернет и попробуйте ещё раз.",
    catalogueList:"Каталог не загрузился. Проверьте интернет или обновите приложение.",
    deadLink:"Файла этой колоды по ссылке больше нет",
    changedDeck:"Файл колоды изменился после нашей проверки, поэтому он не загружен. Новый файл можно взять на странице колоды.",
    wikiNetwork:"Викисловарь не ответил. Проверьте интернет и повторите или впишите перевод сами.",
    wikiBusy:"Викисловарь просит подождать. Повторите позже или впишите перевод сами."
};
const roles = ["word","meaning","example","exampleTranslation","note"];
// Stands for a language in the menus of an offer that is not among them.
const OTHER = "other";
// How many words of a deck are drawn at once: a deck may have thousands.
const PORTION = 50;
// The languages offered before the others.
const COMMON = ["sr","ru","en","es","zh","de","fr","it","ja"];
function node(tag,text) {
    const el = document.createElement(tag);
    if (text != null) { el.textContent = text; el.dir = "auto"; }
    return el;
}
function button(label,action) {
    const el = node("button",label);
    el.type = "button"; el.onclick = action;
    return el;
}
// A button or a link that is only an icon, with its name for a screen reader and a pointer.
function iconOnly(el,name) {
    el.title = el.textContent; el.setAttribute("aria-label",el.textContent);
    el.className = "deck-icon"; el.innerHTML = icon(name); return el;
}
function row(...parts) {
    const el = node("div"); el.className = "deck-line";
    el.append(...parts); return el;
}
function field(title,value) {
    // What was typed before would come in a popup of the browser, in its own colours.
    const label = node("label",title), input = node("input");
    input.value = value || ""; input.dir = "auto"; input.autocomplete = "off"; label.append(input);
    return [label,input];
}
function select(title,options,current,change,{widths,search} = {}) {
    const label = node("label",title);
    const show = value => {
        const el = Menu.field(title,{title,options,value},{widths});
        el.onclick = () => Menu.open(el,{title,options,value,search,pick(value) { show(value); change(value); }});
        label.replaceChildren(title,el);
    };
    show(current);
    return label;
}
// A way to another view: a drawing or a deck, and the arrow at the end.
function door(action,...parts) {
    const el = button(null,action), inside = node("span"), arrow = document.createElement("template");
    inside.append(...parts); arrow.innerHTML = icon("chevron_right");
    el.className = "deck-door"; el.append(inside,arrow.content);
    return el;
}
function plate(drawing,label,action) {
    const el = door(action,label);
    el.insertAdjacentHTML("afterbegin",icon(drawing));
    return el;
}
// The sides of a deck by their names on screen.
const sides = [["learned","Учу"],["translation","Перевод на"]];
// The draft of the words to add to a deck is kept apart from that of a new list.
const deckDraft = id => "deck_" + id;
function toggle(title,on,change) {
    const label = node("label"), el = node("input");
    el.type = "checkbox"; el.checked = on; el.onchange = () => change(el.checked);
    label.append(el,document.createTextNode(title)); return label;
}

// school gives the current deck, its cards and its starred cards, for a word list made here, and
// whether the first start still asks for the languages: then no deck is learned yet, so nothing
// here goes by its languages, and an import is studied at once.
export async function openLibraryScreen(changed,school,app) {

    const hash = /^#import(-error)?=([\w-]+)$/.exec(location.hash);
    if (hash) history.replaceState(history.state,"",location.pathname + location.search);
    const work = async lock => {
        if (!lock) { alert(t(errors.busy)); return; }
        const queued = (await jobs()).filter(row => !row.reserved);
        const initial = hash ? queued.find(j => j.id === hash[2]) : queued[0];
        return screen(initial && await claim(initial.id,!!navigator.locks),!!hash,hash && !initial && (hash[1] ? hash[2] : "staleRevision"),changed,school,app);
    };
    // The deck to study in columns when the screen closed for it.
    return navigator.locks ? navigator.locks.request("reci-import-review",{ifAvailable:true},work) : work(true);
}

async function screen(initial,shared,initialError,changed,school,app) {
    const dialog = node("dialog"), title = node("h2",t("Мои колоды")), message = node("p"), report = node("div");
    dialog.className = "import-dialog"; dialog.setAttribute("aria-label",title.textContent);
    message.setAttribute("role","status");
    const body = node("fieldset"), close = iconOnly(button(t("Назад"),() => back()),"back");
    const cancel = button(t("Отмена"),() => controller?.abort());
    const header = node("header");
    close.className = "round";
    header.className = "import-header";
    header.append(close,title,message);
    dialog.append(header,report,body,cancel);
    document.body.append(dialog);
    const ended = new Promise(resolve => dialog.addEventListener("close",resolve,{once:true}));
    // Back of a phone is one of the history then, and Escape a key like others. A browser that knows
    // no closedby may cancel the dialog by Back.
    dialog.setAttribute("closedby","none");
    const escape = event => { if (event.key === "Escape" && !event.isComposing) { event.preventDefault(); back(); } };
    document.addEventListener("keydown",escape);
    dialog.oncancel = event => { event.preventDefault(); if (event.cancelable) back(); else if (!busy) leave(undefined,true); };
    let job = initial, worker, controller, busy = false, library, family, revision = 0, families = [], progress;
    let doc, mappings, selected, editingType, options, result, counts, publication, retryStudy = false;
    let name, pickerMarker, correction;
    // The languages chosen in the form on screen, "" for one not chosen yet.
    let pair = {learned:"",translation:""};
    // The names typed there for languages that are not in the menus.
    let typed = null;
    let draft = null, dictionary, columns;
    // The view that an import, a form or a failure comes back to.
    let place = "decks";
    // Whether the decks were read, and how many cards each has.
    let read = false, sizes = new Map();
    // The open deck: the words looked for and how many are drawn, the name being typed and the word
    // being corrected, {id, word, meaning, was}, null for none.
    let look = null, renaming = null, editing = null;
    // The texts of its cards as the search compares them, made at the first letter typed.
    let folded = null;
    // The catalogue on screen: {decks, kept, origins, filter}.
    let browsing = null;
    // Whether the form of a message on screen has something typed or chosen in it, null for no form.
    let filled = null;
    // The open deck, if it may be offered for the catalogue: {link, learned, translation}.
    let offer = null;
    // Columns read the deck from the study projection, which holds the pair learned.
    const ownPair = f => !school.first() && f.learned === school.deck().target && f.translation === school.deck().native;
    const studyColumns = id => button(t("Учить столбиком"),() => leave(id));
    // The file of this import, with its deck of the catalogue if it came from there, and the step
    // an action takes with it: null for any other action.
    let tried = {}, step = null;
    // Reads the decks, and the cards of the one to open.
    async function load(id) {
        read = false;
        library ??= await ImportLibrary.open(indexedDB,false);
        const snapshot = await library?.snapshot(families => families.find(f => f.id === id)?.learned ?? "");
        revision = snapshot?.revision ?? 0; families = snapshot?.families ?? [];
        progress = snapshot?.progress ?? new Map();
        sizes = await library?.sizes() ?? new Map();
        family = families.find(f => f.id === id); folded = null;
        counts = family && impact(family,progress);
        offer = family ? offerOf(await Catalogue.kept(),(await library.origins()).get(id),family.learned,family.translation) : null;
        read = true;
    }
    function offerOf(decks,origin,learned,translation) {
        const link = Catalogue.own(decks,origin);
        return link === null ? null : {link,learned,translation};
    }
    const offerButton = () => button(t("Предложить эту колоду в каталог"),() => offerView(offer));
    function openDraft(key) {
        keepDraft();
        draft = Drafts.open(key);
        listView();
    }
    // The draft holds words for a deck, or for the open one.
    const toDeck = () => draft.pair.startsWith(deckDraft(""));
    const addingTo = () => draft.pair === deckDraft(family?.id) ? family : null;
    function keepDraft() { if (draft) Drafts.keep(draft); }
    function forgetDraft() {
        Drafts.drop(draft.pair);
        draft = null;
    }
    function forgetJob() {
        job = null;
        worker?.terminate(); worker = null; doc = null; result = null;
    }
    async function retire() {
        if (job) await discard(job.id);
        forgetJob();
    }
    // The import is given up, also one that another tab has discarded.
    async function drop() {
        try { await retire(); }
        catch (error) { if (error.code !== "lostReview") throw error; forgetJob(); }
    }
    // What one step back from the view on screen does; from the first one it closes the dialog.
    let up = leave;
    const way = steps(window,back);
    function back() {
        if (busy || Menu.close()) return;
        message.textContent = ""; report.replaceChildren();
        return up();
    }
    function view(depth,above) { up = above; way.show(depth); }
    function shut() {
        way.show(0);
        dialog.close();
    }
    const views = {decks:decksView,file:fileView,catalogue:catalogueView,list:listView,deck:deckView,published:publishedView};
    function show() {
        // The open deck may be gone by another tab.
        if (family || place !== "deck" && !(place === "list" && toDeck())) return views[place]();
        editing = renaming = null;
        decksView();
    }
    // How deep the view is that an import or a form is opened from.
    const under = () => place === "decks" ? 1 : 2;
    const toDecks = () => run(async () => { await load(); decksView(); });
    // A file chosen in this view goes with it, an import left from before waits in My decks.
    const backFromImport = () => run(async () => {
        if (job?.id !== initial?.id) await drop();
        await load(); decksView();
    });
    const unsaved = () => editing && (editing.word !== editing.was.word || editing.meaning !== editing.was.meaning) ||
        renaming !== null && renaming.trim() !== family.name;
    // Whether the form of a message may be left: what is typed is lost only by a yes.
    function dropForm() {
        if (filled?.() && !confirm(t("Сообщение не отправлено. Закрыть без него?"))) return false;
        filled = null;
        return true;
    }
    // The same for the open deck, also where another word is opened, and for a form over it.
    function abandon() {
        if (!dropForm()) return false;
        if (unsaved() && !confirm(t("Исправление не сохранено. Закрыть без него?"))) return false;
        editing = renaming = null;
        return true;
    }
    // An unsaved list is lost only by a yes. A second Escape or Back closes the dialog whatever the
    // page says; the list then stays.
    function leave(study,forced = false) {
        if (!forced && !abandon()) return;
        if (!forced && draft) {
            if ((draft.rows.length || draft.text.trim()) &&
                !confirm(t(toDeck() ? "Слова не добавлены. Закрыть и потерять их?" : "Список не сохранён. Закрыть и потерять его?"))) return;
            forgetDraft();
        }
        return run(async () => {
            await pickerMarker;
            await drop();
            columns = study;
            shut();
        });
    }
    async function run(fn,canCancel = false) {
        if (busy) return;
        busy = true; body.disabled = close.disabled = true;
        cancel.hidden = !canCancel; controller = new AbortController();
        message.textContent = ""; report.replaceChildren(); step = null;
        try { await fn(); controller.signal.throwIfAborted(); }
        catch (error) {
            let failure = error;
            try {
                if (controller.signal.aborted) { step = null; await retire(); show(); return; }
                if (error.message === "staleRevision" && place !== "published") {
                    await load(family?.id);
                    if (doc) { result = null; mappingView(); } else show();
                } else if (!doc) show();
            } catch (recoveryError) { failure = recoveryError; }
            if (failure.code === "lostReview") {
                forgetJob();
                show();
            }
            message.textContent = t(failure.name === "QuotaExceededError" ? "Недостаточно места. Освободите место и повторите импорт." :
                errors[failure.message] ?? "Не удалось прочитать или сохранить колоду");
            await offerMail(Mail.errorCode(failure));
        } finally {
            busy = false; body.disabled = close.disabled = false; cancel.hidden = true; controller = null;
        }
    }
    async function offerMail(error) {
        if (!step || !Mail.offered(step,error)) return;
        if (tried.deck) {
            const {deck,reason} = tried, problem = Catalogue.problemOf(step,reason);
            if (reason && T.deadDeck(deck.id,reason,deck.file))
                report.append(node("p",t("Мы узнаем об этом: номер колоды в каталоге и код ошибки уйдут с анонимной статистикой.")));
            if (reason === "sum") report.append(pageLink(deck.page,t("Страница колоды")));
            report.append(button(t("Сообщить о проблеме"),() => flagView(deck,problem)));
            return;
        }
        const text = Mail.draft({...tried,step,error,app:app(),system:[T.platform(),await T.osName(),T.browser()].join(", ")});
        const mail = node("a",t("Написать нам письмо")), copied = node("p");
        mail.href = Mail.mailto(text); mail.className = "import-mail";
        copied.setAttribute("role","status");
        report.replaceChildren(node("p",t("Расскажите нам, что не получилось: откроется черновик письма с названием файла, диагностикой и ссылкой на колоду, если она известна. В ссылке может быть ключ доступа. Прочитайте черновик, поправьте и отправьте сами. Файл колоды к письму не прикладывается.")),
            mail,node("p",Mail.ADDRESS),button(t("Скопировать текст письма"),async () => {
                try { await navigator.clipboard.writeText(text); copied.textContent = t("Текст письма скопирован"); }
                catch { copied.textContent = t("Не получилось скопировать"); }
            }),copied);
    }
    function ask(data,each) {
        const signal = controller.signal;
        signal.throwIfAborted();
        worker ??= new Worker(new URL("./import-worker.js",import.meta.url),{type:"module"});
        return new Promise((ok,no) => {
            const finish = (error,value,fatal = false) => {
                clearTimeout(timer); signal.removeEventListener("abort",abort);
                if (fatal) { worker?.terminate(); worker = null; doc = null; result = null; }
                if (error) no(error);
                else ok(value);
            };
            const abort = () => finish(Error("cancelled"),null,true);
            const deadline = () => setTimeout(() => finish(Error("limit"),null,true),120000);
            let timer = deadline();
            signal.addEventListener("abort",abort,{once:true});
            worker.onerror = e => { e.preventDefault(); finish(Error("invalidCollection"),null,true); };
            worker.onmessage = ({data}) => {
                if (data.total !== undefined) {
                    message.textContent = t("Подготовка предпросмотра…") + " " + data.done + "/" + data.total;
                    clearTimeout(timer); timer = deadline();
                } else if (data.cards) {
                    each(data.cards);
                    clearTimeout(timer); timer = deadline();
                } else {
                    tried.facts = data.facts;
                    finish(data.error && Object.assign(Error(data.error),{name:data.name}),data.result);
                }
            };
            worker.postMessage(data);
        });
    }
    async function parse() {
        controller.signal.throwIfAborted();
        doc = null; result = null;
        tried = {name:job.name,size:job.file.size,link:tried.link ?? job.origin,deck:tried.deck}; step = "read";
        doc = await ask({file:job.file,name:job.name || "",options});
        if (!job.opened) { await replace({...job,opened:true}); job.opened = true; }
        controller.signal.throwIfAborted();
        const {deck} = tried;
        mappings = Object.assign(Object.create(null),Object.fromEntries(doc.types.map(v =>
            [v.id,{...(deck && Catalogue.mapping(deck,v.fields) || v.mapping)}])));
        if (deck) correction = {name:deck.title,learned:deck.learn,translation:deck.from};
        editingType = doc.types[0]?.id;
        selected = new Set(doc.sections.map(([id]) => id));
        mappingView();
    }
    // The deck of the catalogue an import is of.
    const knownDeck = async (address,id) => Catalogue.known(await Catalogue.kept(),address,id);
    // An import taken up after the page was closed, perhaps before its file was checked.
    async function resume() {
        const deck = await knownDeck(job.origin,job.deck);
        tried = {deck}; step = "download";
        if (deck?.sha256 && await Catalogue.sha256(job.file) !== deck.sha256) {
            if (job.origin === Catalogue.source(deck)) {
                await retire();
                tried.reason = Catalogue.gone("changedDeck");
                throw Error("changedDeck");
            }
            tried.deck = undefined;
        }
        await parse();
    }
    async function accept(file,deck) {
        if (!file) return;
        tried = {name:file.name,size:file.size,deck}; step = "open";
        if (file.size > limit) throw Error("limit");
        // Another file of the same page: its name, languages and fields are its own.
        if (deck?.sha256 && await Catalogue.sha256(file) !== deck.sha256) deck = tried.deck = undefined;
        const origin = deck && Catalogue.source(deck);
        if (pickerMarker) await pickerMarker;
        if (job && !job.file && !job.link) {
            const received = {...job,file,name:file.name,origin,deck:deck?.id};
            await replace(received); job = received;
        } else {
            await retire();
            job = await stage({file,origin,deck:deck?.id});
        }
        options = {}; correction = null; await parse();
    }
    const languageName = tag => tag ? nameOf(tag,locale()) : "";
    // The languages a deck may be set to: those met most first, then the others by their names.
    let named = null;
    function languageChoices(other) {
        const first = [...new Set([...COMMON,...families.flatMap(f => [f.learned,f.translation]).map(canonicalTag)])];
        named ??= languageNames(locale());
        return [...first.map(tag => [tag,languageName(tag)]),...(other ? [[OTHER,t("Языка нет в списке")]] : []),...named.filter(([tag]) => !first.includes(tag))];
    }
    // The language of a deck stands in its menu whether it is among the others or not.
    function languageMenu(title,value,pick,other) {
        const all = languageChoices(other), own = value && canonicalTag(value);
        const present = value ? all.find(([tag]) => tag === own)?.[1] ?? languageName(value) : t("Выберите язык");
        const search = {label:t("Найти язык"),none:t("Ничего не найдено"),kept:OTHER,find:query => findLanguages(all,query,locale())};
        return select(title,[[value,present],...all.filter(([tag]) => tag !== own)],value,pick,{widths:[present],search});
    }
    // The two languages of a deck in one row; pick gets the side and its new language.
    function languageRow(of,pick,other = false) {
        const el = node("div"); el.className = "import-filters";
        for (const [side,title] of sides) el.append(languageMenu(t(title),of[side],tag => pick(side,tag),other));
        return el;
    }
    // The row of a form, which keeps the choice in `pair` until the form is sent. Only an offer may
    // name a language that has no code: a deck of the library needs one.
    function languages(learned,translation,{other = false,changed = () => {}} = {}) {
        pair = {learned,translation}; typed = {learned:"",translation:""};
        const draw = () => [languageRow(pair,(side,tag) => {
            pair[side] = tag; message.textContent = "";
            const before = shown;
            shown = draw(); before[0].before(...shown);
            for (const el of before) el.remove();
            changed(side,tag);
        },other),...sides.filter(([side]) => pair[side] === OTHER).map(([side,title]) => {
            const [label,input] = field(t("%s: какой язык?",t(title)),typed[side]);
            input.maxLength = 60; input.oninput = () => { typed[side] = input.value; };
            return label;
        })];
        let shown = draw();
        body.append(...shown);
    }
    function nameField(value) {
        const [label,input] = field(t("Название колоды"),value); input.maxLength = 256;
        name = input; body.append(label);
    }
    function currentName() {
        if (!name.value.trim() || name.value.trim().length > 256) throw Error("invalidMapping");
        return name.value.trim();
    }
    const pairText = f => languageName(f.learned) + " → " + languageName(f.translation);
    const impactText = () => t("Карточек: %d, звёзд: %d, с прогрессом: %d",...counts);
    // A change is in the library whatever happens now: when the decks cannot be read after it, the
    // view says so and Back reads them again.
    async function stored(id,text = t("Изменения сохранены")) {
        try { await changed(); await load(id); }
        catch { publishedView(); return; }
        publication = null;
        if (family) { if (look?.id !== id) enter(id); else deckView(); } else decksView();
        message.textContent = text;
    }
    // Runs an action of the open deck and gives the focus back to its place, which is drawn anew.
    const act = (fn,selector) => run(fn).then(() => body.querySelector(selector)?.focus({preventScroll:true}));
    function decksView() {
        place = "decks"; family = undefined; browsing = null; look = null;
        view(1,leave);
        dialog.scrollTop = 0;
        body.replaceChildren();
        if (!read) body.append(button(t("Повторить"),toDecks));
        else if (!families.length) body.append(node("p",t("Своих колод и списков пока нет.")));
        for (const f of families) {
            const el = door(() => run(async () => { await load(f.id); if (family) enter(f.id); else decksView(); }),
                node("b",f.name),node("small",pairText(f) + " · " + t("Карточек: %d",sizes.get(f.id) ?? 0)));
            el.dataset.family = f.id;
            body.append(el);
        }
        if (job?.file || job?.link) leftover();
        // A list goes by the languages learned, and the first start has not asked for them yet.
        const ways = node("div"); ways.className = "deck-ways"; body.append(ways);
        if (!school.first()) ways.append(plate("add",t("Создать новый список"),() => {
            const {target,native} = school.deck();
            openDraft(target + "_" + native);
        }));
        ways.append(plate("folder_open",t("Загрузить колоду из файла"),fileView),
            plate("book",t("Выбрать колоду из готового каталога"),() => run(openCatalogue)));
    }
    // An import begun before and neither saved nor given up.
    function leftover() {
        const el = node("section");
        el.className = "deck-leftover";
        body.append(el);
        el.append(node("h3",t("Незавершённый импорт")),node("p",job.name || job.link));
        if (job.file) textOptions(el);
        else if (job.attempted) el.append(node("p",t("Загрузка не завершена. Проверьте ссылку и нажмите «Скачать и проверить» ещё раз.")));
        el.append(button(t("Продолжить"),() => job.file ? run(resume,true) : fileView()),
            button(t("Отмена"),() => run(async () => { await retire(); show(); })));
    }
    function fileView() {
        place = "file";
        view(2,backFromImport);
        dialog.scrollTop = 0;
        body.replaceChildren(node("h3",t("Колода из файла")),
            node("p",t("Выберите файл Anki (.apkg), CSV, TSV или TXT либо вставьте прямую HTTPS-ссылку на файл колоды.")),picker());
        if (job?.link && !job.file && job.attempted) body.append(node("p",t("Загрузка не завершена. Проверьте ссылку и нажмите «Скачать и проверить» ещё раз.")));
        const [label,link] = field(t("Ссылка HTTPS"),job?.link);
        link.type = "url";
        body.append(label,node("p",t(cors)),button(t("Скачать и проверить"),() => run(() => fetchLink(address(link.value)),true)));
        if (job?.file) leftover();
    }
    // What is left on screen when a saved change could not be read back or studied at once.
    function publishedView() {
        place = "published";
        view(2,() => run(async () => { await changed(); await load(); publication = null; retryStudy = false; decksView(); }));
        dialog.scrollTop = 0;
        body.replaceChildren(node("p",t("Изменения сохранены")));
        if (retryStudy) body.append(button(t("Сохранить и учить"),() => run(study)));
    }
    function enter(id) {
        look = {id,query:"",shown:PORTION};
        editing = renaming = null;
        deckView();
    }
    // One's own deck or list: its name, languages and words, each changed in its place.
    function deckView() {
        place = "deck";
        view(2,() => {
            const typing = editing || renaming !== null, id = editing?.id;
            if (!abandon()) return;
            if (!typing) return toDecks();
            deckView();
            wordRow(id)?.focus({preventScroll:true});
        });
        // Drawn again after a change, the deck stays where it was scrolled to.
        const at = body.querySelector(".deck-words") ? dialog.scrollTop : 0;
        const id = family.id, words = node("div"), more = button(null,() => { look.shown += PORTION; drawWords(); });
        words.className = "deck-words";
        body.replaceChildren(nameRow(),languageRow(family,setLanguage),node("p",impactText()));
        if (ownPair(family)) body.append(studyColumns(id));
        body.append(row(node("h4",t("Слова")),button(t("Добавить слова"),() => openDraft(deckDraft(id)))));
        if (family.cards.length > PORTION) {
            const [label,search] = field(t("Найти слово"),look.query);
            search.type = "search";
            search.oninput = () => { look.query = search.value; look.shown = PORTION; drawWords(); };
            body.append(label);
        }
        body.append(words,more);
        if (offer) body.append(offerButton());
        const remove = button(t("Удалить колоду"),() => {
            if (confirm(t("Удалить колоду вместе с её прогрессом и избранным?") + "\n" + impactText())) run(async () => {
                await library.delete(id,revision,counts);
                editing = renaming = null;
                if (draft?.pair === deckDraft(id)) draft = null;
                Drafts.drop(deckDraft(id));
                await stored();
            });
        });
        remove.className = "deck-delete";
        body.append(remove);
        function drawWords() {
            const found = matching();
            words.replaceChildren(...found.slice(0,look.shown).map(c => editing?.id === c.id ? wordEditor(c) : wordButton(c)));
            if (!found.length) words.append(node("p",t("Ничего не найдено")));
            more.hidden = found.length <= look.shown;
            more.textContent = t("Показать ещё: %d",Math.min(PORTION,found.length - look.shown));
        }
        drawWords();
        dialog.scrollTop = at;
    }
    const wordRow = id => id && body.querySelector(`[data-card="${CSS.escape(id)}"]`);
    function matching() {
        const {learned,translation,cards} = family, query = look.query.trim();
        if (!query) return cards;
        folded ??= cards.map(c => [fold(c.fields[0],learned),fold(shownMeaning(c.fields[1]),translation)]);
        const word = fold(query,learned), meaning = fold(query,translation);
        return cards.filter((_,i) => folded[i][0].includes(word) || folded[i][1].includes(meaning));
    }
    function nameRow() {
        if (renaming === null) {
            const title = node("h3",family.name);
            title.className = "deck-name";
            return row(title,iconOnly(button(t("Переименовать"),() => {
                message.textContent = "";
                renaming = family.name;
                deckView();
                const input = body.querySelector(".deck-name");
                input.focus(); input.select();
            }),"edit"));
        }
        const input = node("input"), save = () => {
            const text = renaming.trim();
            if (!text) { message.textContent = t(errors.deckName); return; }
            act(async () => {
                if (text !== family.name) await library.rename(family.id,text,revision);
                renaming = null;
                if (text === family.name) deckView(); else await stored(family.id);
            },".deck-name + button");
        };
        input.className = "deck-name"; input.value = renaming; input.autocomplete = "off"; input.maxLength = 256; input.dir = "auto";
        input.setAttribute("aria-label",t("Название колоды"));
        input.oninput = () => { renaming = input.value; };
        input.onkeydown = e => { if (e.key === "Enter" && !e.isComposing) { e.preventDefault(); save(); } };
        return row(input,iconOnly(button(t("Сохранить"),save),"check"));
    }
    // The cards keep their progress in other languages. The language of the other side trades places.
    function setLanguage(side,tag) {
        const other = side === "learned" ? "translation" : "learned", next = {learned:family.learned,translation:family.translation,[side]:tag};
        if (tag === canonicalTag(family[other])) next[other] = family[side];
        const {id} = family;
        act(async () => { await library.correct(id,next.learned,next.translation,revision,counts); await stored(id); },
            `[data-menu="${t(side === "learned" ? "Учу" : "Перевод на")}"]`);
    }
    function wordButton(c) {
        const meaning = importedSenses(c.fields[1]).map(s => plainText(s.text)).join("; ");
        const el = button(null,() => {
            if (!abandon()) return;
            message.textContent = "";
            const was = {word:c.fields[0].replace(/\s+/g," "),meaning:shownMeaning(c.fields[1])};
            editing = {id:c.id,...was,was};
            deckView();
            wordRow(c.id).focus({preventScroll:true});
            wordRow(c.id).scrollIntoView({block:"nearest"});
        });
        el.className = "deck-word"; el.dataset.card = c.id;
        el.setAttribute("aria-expanded","false");
        el.append(node("b",c.fields[0]),node("span",meaning));
        return el;
    }
    function wordEditor(c) {
        const el = node("div"), {id} = family, {was} = editing;
        const [wordLabel,word] = field(t("Слово"),editing.word), meaningLabel = node("label",t("Перевод")), meaning = node("textarea");
        word.oninput = () => { editing.word = word.value; };
        word.onkeydown = e => { if (e.key === "Enter" && !e.isComposing) { e.preventDefault(); save(); } };
        meaning.rows = Math.min(6,editing.meaning.split("\n").length + 1); meaning.dir = "auto"; meaning.value = editing.meaning;
        meaning.oninput = () => { editing.meaning = meaning.value; };
        meaningLabel.append(meaning);
        const rowOf = c => `[data-card="${CSS.escape(c?.id ?? "")}"]`;
        // Only what was typed is sent: the other text keeps its formatting.
        const save = () => act(async () => {
            const typed = Object.fromEntries(["word","meaning"].filter(k => editing[k] !== was[k]).map(k => [k,editing[k]]));
            if (!Object.keys(typed).length) { editing = null; deckView(); return; }
            await library.revise(id,{changed:[{id:c.id,...typed}]},revision);
            editing = null;
            await stored(id);
        },rowOf(c));
        const remove = () => {
            const near = matching(), at = near.indexOf(c);
            const [,starred,studied] = impact({cards:[c]},progress);
            const question = t("Убрать «%s» из колоды?",c.fields[0]) + (starred || studied ? "\n" + t("Прогресс и звезда этого слова пропадут.") : "");
            // The library refuses to take the last word, and says why.
            if (family.cards.length > 1 && !confirm(question)) return;
            act(async () => {
                await library.revise(id,{removed:[c.id]},revision);
                editing = null;
                await stored(id);
            },rowOf(near[at + 1] ?? near[at - 1]));
        };
        const buttons = node("div");
        buttons.className = "deck-buttons";
        buttons.append(button(t("Сохранить"),save),button(t("Отмена"),back),button(t("Убрать"),remove));
        el.className = "deck-editor"; el.dataset.card = c.id; el.tabIndex = -1;
        el.setAttribute("role","group"); el.setAttribute("aria-label",c.fields[0]);
        el.append(wordLabel,meaningLabel,buttons);
        return el;
    }
    // The field that takes a file from the device, of the deck of the catalogue if one is given.
    function picker(title = t("Выбрать файл"),deck) {
        const file = node("input"), label = node("label",title);
        file.type = "file"; file.accept = ".apkg,.colpkg,.txt,.csv,.tsv,text/plain,text/csv,text/tab-separated-values,application/octet-stream,application/zip";
        label.append(file);
        file.onclick = () => {
            pickerMarker = (async () => {
                await retire();
                job = await stage({});
            })();
            pickerMarker = pickerMarker.catch(e => { message.textContent = t(e.name === "QuotaExceededError" ? errors.quota : errors.busy); });
        };
        file.oncancel = () => run(async () => { await pickerMarker; await retire(); });
        file.onchange = () => run(() => accept(file.files[0],deck),true);
        return label;
    }
    async function fetchLink(url,deck) {
        if (!deck) {
            // What a page may not fetch stays an ordinary link: its message says to take the file by hand.
            const listed = await knownDeck(url);
            if (listed && Catalogue.direct(listed)) deck = listed;
        }
        tried = {name:linkName(url),link:url,deck}; step = "download";
        // The list is long: without it the message and «Отмена» are both in sight.
        if (deck) { body.replaceChildren(node("h3",deck.title)); message.textContent = t("Загрузка колоды…"); }
        if (!job?.link || url !== job.link) {
            await pickerMarker; await retire();
            // Keep ownership even if Cancel arrives during the IndexedDB write.
            job = await stage({link:url,deck:deck?.id});
        }
        controller.signal.throwIfAborted();
        if (!job.attempted) { await replace({...job,attempted:true}); job.attempted = true; }
        controller.signal.throwIfAborted();
        const transfer = new AbortController();
        const abort = () => transfer.abort();
        controller.signal.addEventListener("abort",abort,{once:true});
        const deadline = setTimeout(abort,120000);
        try {
            await download(job,transfer.signal);
            if (deck && await Catalogue.sha256(job.file) !== deck.sha256) throw Error("changedDeck");
        } catch (e) {
            controller.signal.throwIfAborted();
            const kept = e.name === "QuotaExceededError" || ["limit","unsupportedFormat","busy","changedDeck"].includes(e.message);
            if (!deck) throw kept ? e : Error("network");
            await retire();
            tried.reason = Catalogue.gone(kept ? e.message : "network",e.status);
            throw kept ? e : Error(tried.reason ? "deadLink" : "catalogueNetwork");
        } finally { clearTimeout(deadline); controller.signal.removeEventListener("abort",abort); }
        message.textContent = ""; options = {}; correction = null; await parse();
    }
    async function openCatalogue() {
        message.textContent = t("Загрузка каталога…");
        const list = await Catalogue.load();
        message.textContent = "";
        // The way to AnkiWeb is there without the list too.
        place = "catalogue";
        if (!list) { browsing = {decks:[],origins:[],filter:Catalogue.NO_FILTER,failed:true}; throw Error("catalogueList"); }
        browsing = {...list,origins:[...(await library?.origins())?.values() ?? []],filter:Catalogue.NO_FILTER};
        catalogueView();
        if (list.kept) message.textContent = t("Каталог не обновился. Показан тот, что загрузился раньше.");
    }
    function pageLink(address,title) {
        const el = node("a",title);
        el.href = address; el.target = "_blank"; el.rel = "noopener noreferrer"; el.className = "import-mail";
        return el;
    }
    function catalogueView() {
        place = "catalogue";
        view(2,backFromImport);
        dialog.scrollTop = 0;
        body.replaceChildren(node("h3",t("Каталог колод")));
        body.append(node("p",t("Ещё больше колод есть на сайте AnkiWeb. Выберите там нужную, скачайте файл и откройте его здесь.")),
            pageLink(Catalogue.ANKIWEB,t("Открыть AnkiWeb")),picker(t("Выбрать скачанный файл")));
        const {decks,origins,filter,failed} = browsing, {compare} = new Intl.Collator(locale());
        const filters = node("div");
        filters.className = "import-filters";
        for (const [side,label] of [["learn","Учу"],["from","Перевод на"]]) {
            const options = Catalogue.languages(decks,side,filter,languageName,compare)
                .map(([tag,n]) => [tag,(tag === Catalogue.ANY ? t("любой") : languageName(tag)) + " (" + n + ")"]);
            filters.append(select(t(label),options,filter[side],v => { browsing.filter = {...filter,[side]:v}; catalogueView(); }));
        }
        if (!failed) body.append(filters);
        const listed = failed ? [] : Catalogue.listed(decks,filter,languageName,compare);
        if (!failed && !listed.length) body.append(node("p",t("Ничего не найдено")));
        for (const deck of listed) {
            const item = node("div"), direct = Catalogue.direct(deck);
            item.className = "list-row"; item.dataset.deck = deck.id;
            const size = deck.size && Math.max(deck.size / 1048576,.1).toLocaleString(locale(),{minimumFractionDigits:1,maximumFractionDigits:1});
            const about = [Catalogue.KINDS[deck.kind] && t(Catalogue.KINDS[deck.kind]),deck.level,deck.cards && t("Карточек: %d",deck.cards),
                size && t("%s МБ",size)].filter(Boolean).join(" · ");
            item.append(row(node("h4",deck.title),iconOnly(pageLink(deck.page,t("Страница колоды")),"open_in_new")),node("small",languageName(deck.learn) + " → " + languageName(deck.from)),node("p",tOf(deck.about)));
            if (about) item.append(node("small",about));
            item.append(node("small",t("Автор: %s",deck.author) + " · " + t("Лицензия: %s",deck.licence ?? t("не указана"))));
            if (origins.includes(Catalogue.source(deck))) item.append(node("small",t("Эта колода уже есть в «Моих колодах»")));
            if (!direct && deck.file) item.append(node("p",t("Скачайте файл и выберите его здесь.")),pageLink(deck.file,t("Скачать файл")));
            else if (!direct) item.append(node("p",t("Откройте страницу колоды, скачайте с неё файл и выберите его здесь.")),
                pageLink(deck.page,t("Открыть страницу колоды")));
            item.append(row(direct ? button(t("Скачать и добавить"),() => run(() => fetchLink(Catalogue.source(deck),deck),true)) :
                picker(t("Выбрать скачанный файл"),deck),iconOnly(button(t("Сообщить о проблеме"),() => flagView(deck)),"flag")));
            body.append(item);
        }
        body.append(node("p",t("Знаете хорошую колоду или сделали свою? Расскажите нам.")),button(t("Предложить колоду"),() => offerView()));
    }
    // The end of a form for a message: the comment, the email and the buttons. text() gives the
    // message, or null with the reason on screen; answers() gives what else is filled in.
    function messageForm(comment,goes,text,answers) {
        const label = node("label",comment), input = node("textarea");
        input.rows = 4; input.dir = "auto"; input.maxLength = Catalogue.LONGEST; label.append(input);
        const [mailLabel,mail] = field(t("Почта для ответа, если нужен ответ"),T.state.email);
        mail.type = "email"; mail.autocomplete = "email";
        body.append(label,mailLabel,node("p",t("Вместе с сообщением уйдёт: %s.",goes)),
            button(t("Отправить"),() => {
                const email = mail.value.trim(), words = text(input.value);
                if (words === null) return;
                if (email && !T.isEmail(email)) { message.textContent = t("Проверьте адрес почты"); return; }
                run(async () => {
                    const sent = await T.sendFeedback({kind:"app",text:words},email,app());
                    filled = null;
                    show();
                    message.textContent = t(sent ? "Спасибо! Сообщение отправлено" : "Сообщение уйдёт, когда появится интернет");
                });
            }));
        const now = () => JSON.stringify([input.value.trim(),mail.value.trim(),answers()]), before = now();
        filled = () => now() !== before;
        view(under() + 1,() => { if (dropForm()) show(); });
    }
    function flagView(deck,problem = "") {
        message.textContent = ""; report.replaceChildren(); dialog.scrollTop = 0;
        body.replaceChildren(node("h3",t("Проблема с колодой")),node("p",deck.title));
        const choice = select(t("Что не так?"),[["","—"],...Object.entries(Catalogue.PROBLEMS).map(([k,v]) => [k,t(v)])],problem,v => { problem = v; });
        body.append(choice);
        messageForm(t("Подробнее, если нужно"),t("название и ссылка колоды, версия приложения, устройство и настройки"),comment => {
            if (problem) return Catalogue.flagText(deck,problem,comment);
            message.textContent = t("Выберите, что не так");
            return null;
        },() => problem);
    }
    // A deck of the library brings its link, if it came by one, and its languages.
    function offerView(deck) {
        message.textContent = ""; report.replaceChildren(); dialog.scrollTop = 0;
        body.replaceChildren(node("h3",t("Предложить колоду")),node("p",t("Нужна ссылка на страницу или файл колоды в интернете. Перед тем как добавить её в каталог, мы проверим колоду и лицензию.")),
            node("p",t("Предложить можно колоду для любого языка, даже если его нет в приложении.")));
        const [label,link] = field(t("Ссылка HTTPS"),deck?.link);
        link.type = "url"; link.maxLength = Catalogue.LONGEST; body.append(label);
        languages(deck?.learned ?? "",deck?.translation ?? "",{other:true});
        messageForm(t("Коротко о колоде"),t("ссылка и языки колоды, версия приложения, устройство и настройки"),comment => {
            try {
                const url = address(link.value);
                const [learn,from] = sides.map(([side]) => pair[side] === OTHER ? Catalogue.languageText(typed[side]) : pair[side] && canonicalTag(pair[side]));
                const missing = sides.filter((_,i) => ![learn,from][i]).map(([,title]) => t(title));
                if (missing.length) { message.textContent = t("Не указан язык: %s",missing.join(", ")); return null; }
                return Catalogue.offerText({link:url,learn,from,comment});
            } catch (error) {
                message.textContent = t(errors[error.message] ?? errors.invalidLanguage);
                return null;
            }
        },() => [link.value.trim(),pair,typed]);
    }
    function listView() {
        place = "list";
        const to = addingTo(), d = to ? {target:to.learned,native:to.translation} : school.deck(), lang = d.target;
        // Our dictionary and the favourites at hand are those of the pair learned.
        const own = !to || ownPair(to);
        view(to ? 3 : 2,to ? deckView : decksView);
        body.replaceChildren();
        const index = () => own ? dictionary ??= List.dictionaryIndex(school.words(),lang) : new Map();
        const add = rows => {
            const has = new Set(to?.cards.map(c => fold(c.fields[0],lang)));
            const fresh = rows.filter(r => !has.has(fold(r.word,lang)));
            draft.rows = List.merge(draft.rows,fresh,lang); listView();
            message.textContent = fresh.length < rows.length ? t("Уже есть в колоде: %d",rows.length - fresh.length) : "";
        };
        const addTyped = () => { const typed = draft.text; draft.text = ""; add(List.rowsOf(List.splitWords(typed,lang),index(),lang)); };
        body.append(node("h3",to ? t("Добавить слова") : t("Новый список")));
        if (to) body.append(node("p",to.name));
        body.append(node("p",pairText({learned:lang,translation:d.native})));
        if (to?.sections.length > 1) body.append(node("p",t("Слова войдут в раздел «%s».",to.sections.at(-1).name)));
        if (!to) {
            const [label,title] = field(t("Название списка"),draft.name);
            title.maxLength = 256;
            title.oninput = () => { draft.name = title.value; };
            body.append(label);
        }
        const textLabel = node("label",t("Слова")), text = node("textarea");
        text.rows = 5; text.dir = "auto"; text.value = draft.text;
        text.oninput = () => { draft.text = text.value; };
        textLabel.append(text);
        body.append(node("p",t("По слову в строке или через запятую. Перевод можно дать после тире.")),textLabel,
            button(t("Добавить слова"),addTyped));
        if (own) body.append(button(t("Добавить избранное"),() => {
            const {rows,skipped} = List.favouriteRows(school.favourites());
            add(rows);
            if (!rows.length) message.textContent = t("В избранном нет слов для этой пары языков");
            else if (skipped) message.textContent = [message.textContent,t("Пропущены сравнения и заметки: %d",skipped)].filter(Boolean).join(". ");
        }));
        const missing = List.needsTranslation(draft.rows), wiki = Wiki.source(d.target,d.native);
        if (wiki && missing) body.append(node("p",t("Слова без перевода можно поискать в Викисловаре: по кнопке они будут отправлены на %s.",wiki.host)),
            button(t("Найти в Викисловаре: %d",missing),() => findMissing(wiki.host)));
        if (draft.rows.length) body.append(node("h4",t("Слов: %d",draft.rows.length)));
        const origins = {deck:"Из словаря",own:"Свой перевод",private:"Из моей колоды",wiki:"Викисловарь"};
        draft.rows.forEach((row,i) => {
            const item = node("div"), [label,input] = field(row.word,row.meanings.join("; "));
            item.className = "list-row";
            input.placeholder = t("Нужен перевод");
            input.oninput = () => { draft.rows[i] = List.retyped(draft.rows[i],input.value); };
            item.append(label);
            if (origins[row.origin]) item.append(node("small",t(origins[row.origin])));
            item.append(button(t("Убрать"),() => { draft.rows.splice(i,1); listView(); }));
            body.append(item);
        });
        body.append(button(t(to ? "Сохранить в колоду" : "Сохранить список"),() => { if (draft.text.trim()) addTyped(); (to ? saveWords : saveList)(); }));
    }
    // Only the words listed in the confirmation leave the device, one request each. Found rows keep
    // their place when a later word fails.
    function findMissing(host) {
        const to = addingTo(), d = to ? {target:to.learned,native:to.translation} : school.deck(), words = draft.rows.filter(r => !r.meanings.length).map(r => r.word);
        if (!confirm(t("Отправить эти слова на %s?",host) + "\n\n" + words.join("\n"))) return;
        run(async () => {
            try {
                let found = 0, failure = null;
                for (const word of words) {
                    controller.signal.throwIfAborted();
                    const each = new AbortController(), stop = () => each.abort();
                    controller.signal.addEventListener("abort",stop,{once:true});
                    const timer = setTimeout(stop,15000);
                    let hit;
                    try { hit = await Wiki.lookUp(word,d.target,d.native,each.signal); }
                    catch (error) {
                        controller.signal.throwIfAborted();
                        failure = error.message === "busy" ? "wikiBusy" : "wikiNetwork";
                        break;
                    } finally { clearTimeout(timer); controller.signal.removeEventListener("abort",stop); }
                    const i = draft.rows.findIndex(r => r.word === word);
                    if (hit) {
                        draft.rows[i] = {...draft.rows[i],meanings:hit.senses,example:hit.example,exampleTr:hit.exampleTr,
                            note:"Wiktionary (CC BY-SA 4.0): " + hit.url,origin:"wiki"};
                        found++;
                    }
                }
                listView();
                message.textContent = (failure ? t(errors[failure]) + " " : "") + t("Нашлось в Викисловаре: %d из %d",found,words.length);
            } finally {
                // A dialog closed by force has kept its list, which may be saved elsewhere by now.
                if (dialog.open) keepDraft();
            }
        },true);
    }
    // A draft the library would refuse stays on screen with the reason.
    function saveList() {
        const title = draft.name.trim(), d = school.deck();
        const problem = !title ? "listName" : !draft.rows.length ? "listEmpty" : List.needsTranslation(draft.rows) ? "listMissing" : null;
        if (problem) { message.textContent = t(errors[problem]); return; }
        run(async () => {
            library ??= await ImportLibrary.open();
            const id = await library.commit({name:title,learned:d.target,translation:d.native},List.previewOf(draft.rows,title));
            forgetDraft();
            await stored(id);
        });
    }
    function saveWords() {
        const problem = !draft.rows.length ? "listEmpty" : List.needsTranslation(draft.rows) ? "listMissing" : null;
        // With nothing left to add the message may say already that the deck has the words.
        if (problem === "listMissing" || problem && !message.textContent) message.textContent = t(errors[problem]);
        if (problem) return;
        run(async () => {
            const added = await library.revise(family.id,{added:List.previewOf(draft.rows,"").cards},revision);
            forgetDraft();
            await stored(family.id,t("Добавлено слов: %d",added));
        });
    }
    function textOptions(into = body) {
        if (doc ? !doc.text : /\.(apkg|colpkg)$/i.test(job.name)) return;
        options ??= {};
        const reparse = (key,value) => run(async () => { options[key] = value; await parse(); },true);
        into.append(select(t("Разделитель"),[["",t("Автоматически")],["\t","⇥"],[",",","],[";",";"],["|","|"],[" ","␣"],[":",":"]],
            options.separator || "",v => reparse("separator",v || undefined)),
            select("HTML",[["",t("Автоматически")],["true",t("Да")],["false",t("Нет")]],String(options.html ?? ""),v => reparse("html",v ? v === "true" : undefined)),
            toggle(t("Первая строка содержит названия полей"),!!options.header,v => reparse("header",v)));
    }
    function mappingView() {
        view(under() + 1,() => run(async () => { await drop(); show(); }));
        body.replaceChildren(); textOptions();
        const branches = new Map();
        for (const [id,label] of doc.sections) {
            let path = "";
            // Keep unusually deep names selectable without building every prefix.
            const parts = label.length <= 1024 ? label.split("::",33) : [label];
            for (const part of parts.length > 32 ? [label] : parts) {
                path = path ? path + "::" + part : part;
                if (!branches.has(path)) branches.set(path,[]);
                branches.get(path).push(id);
            }
        }
        const exact = new Map();
        for (const [id,label] of doc.sections) {
            if (!exact.has(label)) exact.set(label,[]);
            exact.get(label).push(id);
        }
        function sectionChoice(label,ids) {
            const choice = toggle(label,ids.every(id => selected.has(id)),on => {
                for (const id of ids) if (on) selected.add(id); else selected.delete(id);
                run(async () => {
                    step = "read";
                    const samples = await ask({samples:[...selected]});
                    for (const type of doc.types) type.sample = samples[type.id] ?? [];
                    mappingView();
                },true);
            });
            choice.firstChild.indeterminate = !choice.firstChild.checked && ids.some(id => selected.has(id));
            body.append(choice);
        }
        for (const [path,ids] of branches) {
            sectionChoice(path,ids);
            const own = exact.get(path);
            if (own && own.length < ids.length) sectionChoice(path + " · " + t("Только этот раздел"),own);
        }
        if (doc.types.length > 1) body.append(select(t("Тип записи"),doc.types.map(v => [v.id,v.name]),editingType,v => {
            editingType = v; mappingView();
        }));
        for (const type of doc.types.filter(v => v.id === editingType)) {
            const m = Object.hasOwn(mappings,type.id) && mappings[type.id];
            body.append(toggle(type.name,!!m,on => {
                if (on) mappings[type.id] = {...type.mapping}; else delete mappings[type.id];
                mappingView();
            }));
            if (!m) continue;
            body.append(node("p",[type.sample[m.word],type.sample[m.meaning]].join(" — ")),
                button(t("Поменять поля местами"),() => { [m.word,m.meaning] = [m.meaning,m.word]; mappingView(); }));
            roles.forEach((role,i) => {
                const items = type.fields.map((v,n) => [String(n),v]).filter(([n]) =>
                    i >= 2 || Number(n) !== m[i === 0 ? "meaning" : "word"]);
                if (i >= 2) items.unshift(["","—"]);
                body.append(select(t(labels[i]),items,String(m[role] ?? ""),v => {
                    if (v === "") delete m[role]; else m[role] = Number(v);
                    mappingView();
                }));
            });
        }
        body.append(button(t("Предпросмотр"),() => run(async () => {
            message.textContent = t("Подготовка предпросмотра…"); step = "preview";
            result = await ask({mappings,selected:[...selected],course:school.first() ? [] : [current().target,current().native]});
            message.textContent = "";
            confirmView();
        },true)));
    }
    function confirmView() {
        view(under() + 2,mappingView);
        body.replaceChildren();
        const {guess,skipped:sk} = result;
        body.append(node("h3",t("Предпросмотр")),node("p",t("Карточек: %d",result.count)));
        if (sk.cloze) body.append(node("p",t("Пропущены задания с пропусками: %d",sk.cloze)));
        if (sk.emptyAfterMedia) body.append(node("p",t("Пропущены записи только с медиа: %d",sk.emptyAfterMedia)));
        if (sk.emptyRequired) body.append(node("p",t("Пропущены записи с пустыми полями: %d",sk.emptyRequired)));
        if (sk.oversized) body.append(node("p",t("Пропущены записи с очень длинным полем: %d",sk.oversized)));
        body.append(node("p",t("Аудио и изображения не импортируются.")));
        for (const group of result.groups) {
            const type = doc.types.find(v => v.id === group.id);
            body.append(node("h4",type.name + " · " + t("Карточек: %d",group.count)));
            for (const sample of group.samples) body.append(node("p",sample));
        }
        const paths = doc.sections.filter(([id]) => selected.has(id)).map(([,title]) => title.split("::"));
        const common = [];
        for (const [i,part] of (paths[0] ?? []).entries()) {
            if (!paths.every(p => p[i] === part)) break;
            common.push(part);
        }
        const section = common.join("::");
        const suggested = section && section !== "Imported deck" ? section : job.name?.replace(/\.[^.]*$/,"");
        nameField(correction?.name ?? (suggested || t("Импортированная колода")).slice(0,256));
        const defaults = [guess.learned,guess.translation].map(g => g.tag ?? "");
        languages(correction?.learned ?? defaults[0],correction?.translation ?? defaults[1],{changed(side,tag) {
            correction = {...correction,[side]:tag}; update();
        }});
        const guesses = [guess.learned,guess.translation].map(g => (languageName(g.tag) || "—") + " · " + t(({likely:"Вероятно",possible:"Возможно"})[g.confidence] || "Не определено"));
        body.append(node("p",t("Определено автоматически") + ": " + guesses.join(" → ")));
        const problem = node("p"); body.append(problem);
        const update = () => {
            try { canonicalTag(pair.learned); canonicalTag(pair.translation); problem.textContent = ""; }
            catch { problem.textContent = t(errors.invalidMapping); }
        };
        name.oninput = () => { correction = {...correction,name:name.value}; };
        update();
        for (const [label,studyNow] of [["Сохранить колоду",false],["Сохранить и учить",true]].slice(school.first() ? 1 : 0))
            body.append(button(t(label),() => run(() => save(studyNow))));
    }
    async function save(studyNow) {
        step = "save";
        const a = canonicalTag(pair.learned), b = canonicalTag(pair.translation);
        const title = currentName();
        if (!result.comparison.total) throw Error("invalidMapping");
        // A suspended fallback reviewer may have lost its bytes to another tab.
        await renew(job.id);
        library ??= await ImportLibrary.open();
        const cards = [];
        await ask({cards:true},batch => cards.push(...batch));
        await renew(job.id);
        const origin = tried.deck ? Catalogue.source(tried.deck) : job.origin ?? job.name;
        publication = await library.commit({name:title,learned:a,translation:b,origin},{cards},revision,
            {job:job.id,mapping:result.names});
        step = null;
        retryStudy = studyNow;
        publishedView();
        await retire();
        if (studyNow) await study(); else await stored(publication.id);
    }
    async function study() {
        await changed(publication);
        retryStudy = false;
        shut();
    }
    dialog.ondragover = e => e.preventDefault();
    dialog.ondrop = e => { e.preventDefault(); if (!busy && place !== "published" && e.dataTransfer.files.length === 1 && abandon()) run(() => accept(e.dataTransfer.files[0]),true); };
    dialog.showModal();
    // A page that goes away tells no more than this.
    document.addEventListener("visibilitychange",keepDraft);
    addEventListener("pagehide",keepDraft);
    const heartbeat = setInterval(() => { if (job) renew(job.id).catch(() => {}); },30000);
    try {
        await run(async () => {
            await load();
            controller.signal.throwIfAborted();
            if (job) {
                publication = await library?.published(job.id);
                if (publication) { publishedView(); await retire(); await stored(publication.id); return; }
            }
            // A link sent to the app is asked about at once.
            if (shared && job?.link && !job.file) fileView(); else decksView();
            if (job?.file && !job.opened) { options = {}; await resume(); }
            if (initialError) {
                const code = Object.hasOwn(errors,initialError) ? initialError : "unsupportedFormat";
                message.textContent = t(errors[code]);
                step = "open";
                await offerMail(code);
            }
        },true);
        await ended;
        return columns;
    } finally {
        await way.end();
        document.removeEventListener("keydown",escape);
        keepDraft();
        document.removeEventListener("visibilitychange",keepDraft);
        removeEventListener("pagehide",keepDraft);
        clearInterval(heartbeat); worker?.terminate(); library?.channel?.close(); library?.db.close(); dialog.remove();
    }
}
