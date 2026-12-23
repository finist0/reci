import { t } from "./decks.js";

export const ADDRESS = "reci.serbian.app@gmail.com";
// Chrome on Windows drops an external link longer than 2048 characters without a word.
const LIMIT = 2000;
const LINK = 900, NAME = 360, FIELD = 120, TYPES = 10, FIELDS = 20;

// What the user mends without us, or what the deck has no part in.
const ordinary = new Set(["busy","staleRevision","invalidURL","invalidLanguage","quota"]);
// A deck whose fields give no pair fails at the preview; at saving the same code means an empty name.
export const offered = (step,error) => error === "invalidMapping" ? step === "preview" : !ordinary.has(error);

// The message of an error we did not raise may quote the deck or a path: only its class is told.
export const errorCode = ({name,message}) => name === "QuotaExceededError" ? "quota" : /^[a-z][A-Za-z]+$/.test(message) ? message : name;

const encode = text => encodeURIComponent(text.replaceAll("\n","\r\n"));
const line = text => text.replace(/[\u0000-\u001f\u007f-\u009f\u2028\u2029]+/g," ").replace(/\p{Cs}/gu,"\ufffd");
// Cuts by the length after encoding, between characters.
function cut(text,max) {
    let used = 0, out = "";
    for (const c of text) {
        used += encode(c).length;
        if (used > max) return out + "…";
        out += c;
    }
    return text;
}
// A link too long for the draft loses its query; one still too long is left for the user to paste.
function shownLink(link) {
    const plain = line(link).replace(/^(\w+:\/\/)[^\/?#]*@/,"$1");
    return [plain,plain.split(/[?#]/)[0]].find(s => encode(s).length <= LINK);
}

// {name,size,link,step,error,app,system,facts}: facts is what the reader learned of the file before
// it failed, {format,schema,notes,columns,types}, types being the field names of each note type.
export function draft({name = "",size,link,step,error,app,system,facts = {}}) {
    const file = [cut(line(name).split(/[\/\\]/).pop(),NAME),size != null && Math.ceil(size/1024) + " KB"].filter(Boolean).join(", ");
    const url = link && shownLink(link);
    const {format,schema,notes,columns,types} = facts;
    return [
        t("Файл: %s",file),
        url ? t("Ссылка на колоду: %s",url) : t("Вставьте ссылку на колоду, если она есть:"),
        "",
        t("Диагностика:"),
        "step: " + step,
        "error: " + error,
        "app: " + app,
        "system: " + system,
        format && "format: " + format + (schema != null ? ", schema " + schema : ""),
        notes != null && "notes read: " + notes,
        columns != null && "columns: " + columns,
        types && "note types: " + types.length,
        ...(types ?? []).slice(0,TYPES).map(fields => "fields (" + fields.length + "): " +
            fields.slice(0,FIELDS).map(f => cut(line(String(f)),FIELD)).join(", ") + (fields.length > FIELDS ? ", …" : "")),
    ].filter(row => typeof row === "string").join("\n");
}

export function mailto(text) {
    const start = "mailto:" + ADDRESS + "?subject=" + encode(t("Не удалось импортировать колоду")) + "&body=";
    return start + encode(cut(text,LIMIT - start.length - encode("…").length));
}
