// Run after changing the shell. A worker can be installing during deployment;
// integrity metadata makes it reject a response from a different publication.
import {createHash} from "node:crypto";
import {readFileSync,readdirSync,writeFileSync} from "node:fs";
import {fileURLToPath} from "node:url";

const root = new URL("./",import.meta.url);
const graph = new URL("v219/",root);
const files = readdirSync(fileURLToPath(graph),{recursive:true})
    .filter(name => /\.(?:m?js|wasm)$/.test(name)).sort().map(name => "v219/"+name);
files.push("index.html","style.css");
const hash = input => createHash("sha256").update(input).digest("base64");
const integrity = Object.fromEntries(files.map(path => [path,"sha256-"+hash(readFileSync(new URL(path,root)))]));
integrity["./"] = integrity["index.html"];
const body = JSON.stringify(integrity,null,4);
const key = "reci-shell-216-" + createHash("sha256").update(body).digest("hex").slice(0,16);
const url = new URL("sw-import.js",root);
const source = readFileSync(url,"utf8");
const output = source.replace(/const CACHE = .*?;[\s\S]*?(?=const ASSETS = )/,
    "const CACHE = "+JSON.stringify(key)+";\nconst integrity = "+body+";\n");
if (process.argv.includes("--check")) {
    if (source !== output) throw Error("Refresh the offline shell with node web/build-shell.mjs");
} else writeFileSync(url,output);
