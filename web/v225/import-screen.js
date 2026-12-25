import { t, tOf, locale, current } from "./decks.js";
import { ImportLibrary, canonicalTag } from "./import-library.js";
import { address, linkName, stage, renew, claim, jobs, discard, replace, download, limit } from "./import-inbox.js";
import * as review from "./import-review.js";
import * as List from "./school-list.js";
import * as Drafts from "./list-drafts.js";
import * as Wiki from "./wiktionary.js";
import * as Mail from "./import-mail.js";
import * as T from "./telemetry.js";
import * as Catalogue from "./catalogue.js";
import * as Menu from "./menu.js";
import { steps } from "./dialog-steps.js";
import { icon } from "./ui.js";

const {separate,impact} = review;
const {residentIdentity} = review;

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
    catalogueNetwork:"Не удалось скачать колоду. Проверьте интернет и попробуйте ещё раз.",
    catalogueList:"Каталог не загрузился. Проверьте интернет или обновите приложение.",
    deadLink:"Файла этой колоды по ссылке больше нет",
    changedDeck:"Файл колоды изменился после нашей проверки, поэтому он не загружен. Новый файл можно взять на странице колоды.",
    wikiNetwork:"Викисловарь не ответил. Проверьте интернет и повторите или впишите перевод сами.",
    wikiBusy:"Викисловарь просит подождать. Повторите позже или впишите перевод сами."
};
const roles = ["word","meaning","example","exampleTranslation","note"];
const labels = review.roleLabels;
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
    const label = node("label",title), input = node("input");
    input.value = value || ""; input.dir = "auto"; label.append(input);
    return [label,input];
}
function select(title,options,current,change) {
    const label = node("label",title);
    const show = value => {
        const el = Menu.field(title,{title,options,value});
        el.onclick = () => Menu.open(el,{title,options,value,pick(value) { show(value); change(value); }});
        label.replaceChildren(title,el);
    };
    show(current);
    return label;
}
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
        return screen(initial && await claim(initial.id,!!navigator.locks),hash && !initial && (hash[1] ? hash[2] : "staleRevision"),changed,school,app);
    };
    // The deck to study in columns when the screen closed for it.
    return navigator.locks ? navigator.locks.request("reci-import-review",{ifAvailable:true},work) : work(true);
}

async function screen(initial,initialError,changed,school,app) {
    const dialog = node("dialog"), title = node("h2",t("Мои колоды")), message = node("p"), report = node("div");
    dialog.className = "import-dialog"; dialog.setAttribute("aria-label",title.textContent);
    message.setAttribute("role","status");
    const body = node("fieldset"), list = node("datalist"), close = button("←",() => back());
    list.id = "import-language-codes";
    const cancel = button(t("Отмена"),() => controller?.abort());
    const header = node("header");
    close.setAttribute("aria-label",t("Назад"));
    header.className = "import-header";
    header.append(close,title);
    dialog.append(header,message,report,body,list,cancel);
    document.body.append(dialog);
    const ended = new Promise(resolve => dialog.addEventListener("close",resolve,{once:true}));
    // Back of a phone is one of the history then, and Escape a key like others. A browser that knows
    // no closedby may cancel the dialog by Back.
    dialog.setAttribute("closedby","none");
    const escape = event => { if (event.key === "Escape" && !event.isComposing) { event.preventDefault(); back(); } };
    document.addEventListener("keydown",escape);
    dialog.oncancel = event => { event.preventDefault(); if (event.cancelable) back(); else if (!busy) leave(undefined,true); };
    let job = initial, worker, controller, busy = false, library, family, revision = 0, families = [], progress;
    let doc, mappings, selected, editingType, options, result, comparison, counts, publication, retryStudy = false;
    let name, learned, translation, pickerMarker, correction;
    let draft = null, dictionary, listing = false, columns;
    // The catalogue on screen: {decks, kept, origins, filter}. Null on the other views.
    let browsing = null;
    // The import in hand or the open family, if it may be offered for the catalogue: {link, learned, translation}.
    let offer = null;
    // Columns read the deck from the study projection, which holds the pair learned.
    const ownPair = f => !school.first() && f.learned === school.deck().target && f.translation === school.deck().native;
    const studyColumns = id => button(t("Учить столбиком"),() => leave(id));
    // The file of this import, with its deck of the catalogue if it came from there, and the step
    // an action takes with it: null for any other action.
    let tried = {}, step = null;
    async function catalogue(id) {
        library ??= await ImportLibrary.open(indexedDB,false);
        const snapshot = await library?.snapshot(families => families.find(f => f.id === id)?.learned ?? "");
        revision = snapshot?.revision ?? 0; families = snapshot?.families ?? [];
        progress = snapshot?.progress ?? new Map();
        family = families.find(f => f.id === id);
        counts = family && impact(family,progress);
        offer = family ? offerOf(await Catalogue.kept(),(await library.origins()).get(id),family.learned,family.translation) : null;
    }
    function offerOf(decks,origin,learned,translation) {
        const link = Catalogue.own(decks,origin);
        return link === null ? null : {link,learned,translation};
    }
    const offerButton = () => button(t("Предложить эту колоду в каталог"),() => offerView(offer));
    function openDraft() {
        const {target,native} = school.deck();
        keepDraft();
        draft = Drafts.open(target + "_" + native);
        listView();
    }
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
    // How deep the view is that an import or a form is opened from.
    const under = () => publication || family || listing || browsing ? 2 : 1;
    // An unsaved list is lost only by a yes. A second Escape or Back closes the dialog whatever the
    // page says; the list then stays.
    function leave(study,forced = false) {
        if (!forced && draft) {
            if ((draft.rows.length || draft.text.trim()) && !confirm(t("Список не сохранён. Закрыть и потерять его?"))) return;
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
                if (controller.signal.aborted) { step = null; await retire(); firstView(); return; }
                if (error.message === "staleRevision" && !publication) {
                    await catalogue(job?.target ?? family?.id);
                    if (doc) { result = null; mappingView(); } else libraryView();
                } else if (listing && !doc) {
                    listView();
                } else if (browsing && !doc) {
                    catalogueView();
                } else if (!doc && !publication) {
                    libraryView();
                    if (!job) body.append(button(t("Мои колоды"),() => run(async () => { await catalogue(); libraryView(); })));
                }
            } catch (recoveryError) { failure = recoveryError; }
            if (failure.code === "lostReview") {
                forgetJob();
                libraryView();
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
        doc = await ask({file:job.file,name:job.name || "",options,history:family?.mapping});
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
    // The deck of the catalogue an import is of. An update of a deck here keeps that deck's own
    // name, languages and fields.
    const knownDeck = async (address,id) => family ? undefined : Catalogue.known(await Catalogue.kept(),address,id);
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
            job = await stage({file,origin,deck:deck?.id,target:family?.id});
        }
        options = {}; correction = null; await parse();
    }
    const languageTags = new Map();
    const languageValue = tag => tag ? languageName(tag) + " · " + tag : "";
    const readLanguage = input => languageTags.get(input.value) ?? input.value.trim();
    let listingLanguages = false;
    async function languageOptions(preferred) {
        if (listingLanguages) return;
        listingLanguages = true;
        const display = new Intl.DisplayNames([locale()],{type:"language",fallback:"none"});
        const seen = new Set();
        const add = tag => {
            if (seen.has(tag)) return;
            seen.add(tag);
            let label, autonym;
            try {
                label = display.of(tag);
                if (!label || label === tag || tag === "und") return;
                autonym = new Intl.DisplayNames([tag],{type:"language"}).of(tag);
            } catch { return; }
            const value = languageValue(tag);
            languageTags.set(value,tag);
            list.append(new Option(label === autonym ? label : label + " · " + autonym,value));
        };
        for (const tag of [...preferred,"sr","ru","en","es","zh","de","fr","it","ja",...navigator.languages,...families.flatMap(f => [f.learned,f.translation])]) add(tag);
        const alphabet = "abcdefghijklmnopqrstuvwxyz";
        for (const a of alphabet) for (const b of alphabet) add(a+b);
        // Intl exposes display names but does not enumerate language tags.
        // Yield between initials so manual entry works throughout the scan.
        for (const a of alphabet) {
            await new Promise(ok => setTimeout(ok,0));
            if (!dialog.open) return;
            for (const b of alphabet) for (const c of alphabet) add(a+b+c);
        }
    }
    function languageName(tag) {
        if (!tag) return "";
        try { return new Intl.DisplayNames([locale()],{type:"language"}).of(tag); } catch { return tag; }
    }
    function languages(a,b) {
        void languageOptions([a,b].filter(Boolean));
        const [la,x] = field(t("Учу"),languageValue(a)), [lb,y] = field(t("Перевод на"),languageValue(b));
        for (const el of [x,y]) { el.setAttribute("list",list.id); el.placeholder = t("Язык или код BCP 47"); }
        for (const tag of [a,b]) if (tag) languageTags.set(languageValue(tag),tag);
        for (const input of [x,y]) input.addEventListener("focus",() => {
            const current = Array.from(list.options).find(option => option.value === input.value);
            if (current) list.prepend(current);
            input.select();
        });
        learned = x; translation = y; body.append(la,lb);
    }
    function nameField(value) {
        const [label,input] = field(t("Название колоды"),value); input.maxLength = 256;
        name = input; body.append(label);
    }
    function currentName() {
        if (!name.value.trim() || name.value.trim().length > 256) throw Error("invalidMapping");
        return name.value.trim();
    }
    const impactText = () => t("Карточек: %d, звёзд: %d, с прогрессом: %d",...counts);
    async function managed(action) {
        const id = family.id;
        if (action === "rename") await library.rename(id,currentName(),revision);
        else {
            if (!confirm(t(action === "delete" ? "Удалить колоду вместе с её прогрессом и избранным?" : "Изменить языки") + "\n" + impactText())) return;
            if (action === "delete") await library.delete(id,revision,counts);
            else await library.correct(id,readLanguage(learned),readLanguage(translation),revision,counts);
        }
        family = null; families = []; libraryView();
        await changed(); await catalogue(); libraryView(); message.textContent = t("Изменения сохранены");
    }
    function firstView() {
        if (listing) listView(); else if (browsing) catalogueView(); else libraryView();
    }
    function libraryView() {
        listing = false; browsing = null;
        view(under(),publication ? () => run(async () => { await changed(); await catalogue(); publication = null; libraryView(); }) :
            family ? () => run(async () => { await drop(); await catalogue(); libraryView(); }) : leave);
        // The message is at the top, and the header would cover what a kept position shows first.
        dialog.scrollTop = 0;
        body.replaceChildren();
        if (publication) {
            body.append(node("p",t("Изменения сохранены")));
            if (retryStudy) body.append(button(t("Сохранить и учить"),() => run(study)));
            if (offer) body.append(offerButton());
            body.append(button(t("Мои колоды"),back));
            return;
        }
        if (family) {
            body.append(node("h3",family.name),node("p",impactText()));
            if (ownPair(family)) body.append(studyColumns(family.id));
            nameField(family.name);
            body.append(button(t("Переименовать"),() => run(() => managed("rename"))));
            languages(family.learned,family.translation);
            body.append(button(t("Изменить языки"),() => run(() => managed("correct"))),
                button(t("Удалить колоду"),() => run(() => managed("delete"))));
            if (offer) body.append(offerButton());
            body.append(button(t("Назад"),back));
        } else {
            for (const f of families) body.append(button(f.name + " · " + f.learned + " → " + f.translation,
                () => run(async () => { await retire(); await catalogue(f.id); libraryView(); })));
            if (!job && !school.first()) body.append(button(t("Создать список"),openDraft));
        }
        body.append(node("h3",t(family ? "Обновить эту колоду" : "Импортировать")));
        if (!family && !families.length) body.append(node("p",t("Выберите файл Anki (.apkg), CSV, TSV или TXT либо вставьте прямую HTTPS-ссылку на файл колоды.")));
        if (job?.link && job.attempted) body.append(node("p",t("Загрузка не завершена. Проверьте ссылку и нажмите «Скачать и проверить» ещё раз.")));
        body.append(picker());
        const [linkLabel,link] = field(t("Ссылка HTTPS"),job?.link);
        link.type = "url"; body.append(linkLabel,node("p",t(cors)),button(t("Скачать и проверить"),() => run(() => fetchLink(address(link.value)),true)));
        if (job?.file) {
            body.append(node("p",t("Незавершённый импорт")));
            textOptions(); body.append(button(t("Продолжить"),() => run(resume,true)),button(t("Отмена"),() => run(async () => { await retire(); libraryView(); })));
        }
        if (!family && !job) body.append(node("h3",t("Каталог колод")),node("p",t("Готовые колоды Anki, которые сделали другие люди.")),
            button(t("Открыть каталог"),() => run(openCatalogue)));
    }
    // The field that takes a file from the device, of the deck of the catalogue if one is given.
    function picker(title = t("Выбрать файл"),deck) {
        const file = node("input"), label = node("label",title);
        file.type = "file"; file.accept = ".apkg,.colpkg,.txt,.csv,.tsv,text/plain,text/csv,text/tab-separated-values,application/octet-stream,application/zip";
        label.append(file);
        file.onclick = () => {
            pickerMarker = (async () => {
                await retire();
                job = await stage({target:family?.id});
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
            job = await stage({link:url,deck:deck?.id,target:family?.id});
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
        // A file that could not be read is of the catalogue, and would hide its button in My decks.
        view(2,() => run(async () => { await drop(); libraryView(); }));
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
        body.append(node("p",t("Знаете хорошую колоду или сделали свою? Расскажите нам.")),button(t("Предложить колоду"),() => offerView()),
            button(t("Мои колоды"),back));
    }
    // The end of a form for a message: the comment, the email and the buttons. text() gives the
    // message, or null with the reason on screen.
    function messageForm(comment,goes,text) {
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
                    firstView();
                    message.textContent = t(sent ? "Спасибо! Сообщение отправлено" : "Сообщение уйдёт, когда появится интернет");
                });
            }),button(t(browsing ? "Назад к каталогу" : "Назад"),back));
        view(under() + 1,firstView);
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
        });
    }
    // A deck of the library brings its link, if it came by one, and its languages.
    function offerView(deck) {
        message.textContent = ""; report.replaceChildren(); dialog.scrollTop = 0;
        body.replaceChildren(node("h3",t("Предложить колоду")),node("p",t("Нужна ссылка на страницу или файл колоды в интернете. Перед тем как добавить её в каталог, мы проверим колоду и лицензию.")));
        const [label,link] = field(t("Ссылка HTTPS"),deck?.link);
        link.type = "url"; link.maxLength = Catalogue.LONGEST; body.append(label);
        languages(deck?.learned ?? current().target,deck?.translation ?? current().native);
        messageForm(t("Коротко о колоде"),t("ссылка и языки колоды, версия приложения, устройство и настройки"),comment => {
            try {
                return Catalogue.offerText({link:address(link.value),learn:canonicalTag(readLanguage(learned)),from:canonicalTag(readLanguage(translation)),comment});
            } catch (error) {
                message.textContent = t(errors[error.message] ?? errors.invalidLanguage);
                return null;
            }
        });
    }
    function listView() {
        listing = true;
        view(2,libraryView);
        body.replaceChildren();
        const d = school.deck(), lang = d.target;
        const index = () => dictionary ??= List.dictionaryIndex(school.words(),lang);
        const add = rows => { draft.rows = List.merge(draft.rows,rows,lang); listView(); };
        const addTyped = () => { const typed = draft.text; draft.text = ""; add(List.rowsOf(List.splitWords(typed,lang),index(),lang)); };
        const [nameLabel,title] = field(t("Название списка"),draft.name);
        title.maxLength = 256;
        title.oninput = () => { draft.name = title.value; };
        const textLabel = node("label",t("Слова")), text = node("textarea");
        text.rows = 5; text.dir = "auto"; text.value = draft.text;
        text.oninput = () => { draft.text = text.value; };
        textLabel.append(text);
        body.append(node("h3",t("Новый список")),node("p",d.target + " → " + d.native),nameLabel,
            node("p",t("По слову в строке или через запятую. Перевод можно дать после тире.")),textLabel,
            button(t("Добавить слова"),addTyped),
            button(t("Добавить избранное"),() => {
                const {rows,skipped} = List.favouriteRows(school.favourites());
                add(rows);
                message.textContent = rows.length ? skipped ? t("Пропущены сравнения и заметки: %d",skipped) : "" : t("В избранном нет слов для этой пары языков");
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
        body.append(button(t("Сохранить список"),() => { if (draft.text.trim()) addTyped(); saveList(); }),button(t("Мои колоды"),back));
    }
    // Only the words listed in the confirmation leave the device, one request each. Found rows keep
    // their place when a later word fails.
    function findMissing(host) {
        const d = school.deck(), words = draft.rows.filter(r => !r.meanings.length).map(r => r.word);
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
            forgetDraft(); listing = false;
            // The list is saved whatever happens now: the view says so and offers to read it again.
            try { await changed(); await catalogue(); }
            catch { publication = id; libraryView(); return; }
            libraryView(); message.textContent = t("Изменения сохранены");
            body.prepend(studyColumns(id));
        });
    }
    function textOptions() {
        if (doc ? !doc.text : /\.(apkg|colpkg)$/i.test(job.name)) return;
        options ??= {};
        const reparse = (key,value) => run(async () => { options[key] = value; await parse(); },true);
        body.append(select(t("Разделитель"),[["",t("Автоматически")],["\t","⇥"],[",",","],[";",";"],["|","|"],[" ","␣"],[":",":"]],
            options.separator || "",v => reparse("separator",v || undefined)),
            select("HTML",[["",t("Автоматически")],["true",t("Да")],["false",t("Нет")]],String(options.html ?? ""),v => reparse("html",v ? v === "true" : undefined)),
            toggle(t("Первая строка содержит названия полей"),!!options.header,v => reparse("header",v)));
    }
    function mappingView() {
        view(under() + 1,() => run(async () => { await drop(); firstView(); }));
        body.replaceChildren(); textOptions();
        if (job?.target && !family) body.append(node("p",t("Исходная колода удалена. Подтвердите новый импорт.")));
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
            result = await ask({mappings,selected:[...selected],family,course:school.first() ? [] : [current().target,current().native]});
            message.textContent = "";
            comparison = result.comparison;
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
        nameField(correction?.name ?? family?.name ?? (suggested || t("Импортированная колода")).slice(0,256));
        const defaults = [guess.learned,guess.translation].map(g => g.tag ?? "");
        if (family) defaults.splice(0,2,...(comparison.direction === "reversed" ? [family.translation,family.learned] : [family.learned,family.translation]));
        languages(correction?.learned ?? defaults[0],correction?.translation ?? defaults[1]);
        const guesses = [guess.learned,guess.translation].map(g => (languageName(g.tag) || "—") + " · " + t(({likely:"Вероятно",possible:"Возможно"})[g.confidence] || "Не определено"));
        body.append(node("p",t("Определено автоматически") + ": " + guesses.join(" → ")));
        const summary = node("p"); body.append(summary);
        const update = () => {
            let a,b;
            try { a = canonicalTag(readLanguage(learned)); b = canonicalTag(readLanguage(translation)); }
            catch { summary.textContent = t(errors.invalidMapping); return; }
            const fresh = separate(comparison,family,a,b);
            summary.textContent = t("Новых: %d, изменено: %d, сохранено прежних: %d",fresh ? comparison.total : comparison.added,
                fresh ? 0 : comparison.changed,fresh ? 0 : comparison.retained) + ". " + t("Без изменений: %d",fresh ? 0 : comparison.unchanged);
            if (fresh) summary.textContent += " " + t(comparison.direction === "reversed" ? "Обратное направление будет сохранено в новой колоде без прогресса." :
                comparison.direction === "uncertain" ? "Поля изменились. Карточки будут сохранены в новой колоде без прогресса." :
                "Выбранные разделы будут сохранены в новой колоде без прогресса.");
        };
        learned.oninput = () => { correction = {...correction,learned:readLanguage(learned)}; update(); };
        translation.oninput = () => { correction = {...correction,translation:readLanguage(translation)}; update(); };
        name.oninput = () => { correction = {...correction,name:name.value}; };
        update();
        for (const [label,studyNow] of [["Сохранить колоду",false],["Сохранить и учить",true]].slice(school.first() ? 1 : 0))
            body.append(button(t(label),() => run(() => save(studyNow))));
        body.append(button(t("Выбор полей"),back));
    }
    async function save(studyNow) {
        step = "save";
        const a = canonicalTag(readLanguage(learned)), b = canonicalTag(readLanguage(translation));
        const title = currentName();
        if (!comparison.total) throw Error("invalidMapping");
        const fresh = separate(comparison,family,a,b);
        if (family && !fresh && (a !== residentIdentity(family.learned) || b !== residentIdentity(family.translation)) && !confirm(impactText())) return;
        // A suspended fallback reviewer may have lost its bytes to another tab.
        await renew(job.id);
        library ??= await ImportLibrary.open();
        const cards = [];
        await ask({cards:true},batch => cards.push(...batch));
        await renew(job.id);
        const origin = tried.deck ? Catalogue.source(tried.deck) : job.origin ?? job.name;
        publication = await library.commit({id:fresh ? undefined : family?.id,name:title,learned:a,translation:b,origin},{cards},revision,
            {job:job.id,mapping:result.names,sameLanguages:result.sameLanguages,impact:counts});
        offer = offerOf(await Catalogue.kept(),origin,a,b);
        step = null;
        retryStudy = studyNow;
        libraryView();
        await retire();
        if (studyNow) await study(); else await changed();
    }
    async function study() {
        await changed(publication);
        retryStudy = false;
        shut();
    }
    dialog.ondragover = e => e.preventDefault();
    dialog.ondrop = e => { e.preventDefault(); if (!publication && e.dataTransfer.files.length === 1) run(() => accept(e.dataTransfer.files[0]),true); };
    dialog.showModal();
    // A page that goes away tells no more than this.
    document.addEventListener("visibilitychange",keepDraft);
    addEventListener("pagehide",keepDraft);
    const heartbeat = setInterval(() => { if (job) renew(job.id).catch(() => {}); },30000);
    try {
        await run(async () => {
            await catalogue(job?.target);
            controller.signal.throwIfAborted();
            if (job) {
                publication = await library?.published(job.id);
                if (publication) { libraryView(); await retire(); await changed(); }
            }
            libraryView();
            if (job?.file && !job.opened) { options = {}; await resume(); }
            if (initialError) {
                const code = Object.hasOwn(errors,initialError) ? initialError : "unsupportedFormat";
                message.textContent = t(errors[code]);
                step = "open";
                await offerMail(code);
            }
            else if (job?.target && !family) message.textContent = t("Исходная колода удалена. Подтвердите новый импорт.");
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
