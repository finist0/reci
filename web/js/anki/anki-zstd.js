import { fail } from "./anki-error.js";

export async function unzstd(data, limit) {
    const view = new DataView(data.buffer, data.byteOffset, data.byteLength);
    if (data.length < 6 || view.getUint32(0, true) !== 0xfd2fb528) fail("invalidCollection");
    const flags = data[4], single = !!(flags & 32);
    if (flags & 11) fail("invalidCollection");
    const base = 2 ** (10 + (data[5] >> 3));
    if (!single && base * (1 + (data[5] & 7) / 8) > limit) fail("limit");
    let pos = single ? 5 : 6;
    const sizes = [single ? 1 : 0, 2, 4, 8], sizeBytes = sizes[flags >> 6];
    let size = sizeBytes === 2 ? 256 : 0;
    for (let i = 0; i < sizeBytes; i++) size += data[pos++] * 256 ** i;
    if (size > limit) fail("limit");
    // Validate the entire single frame before the decoder can allocate another window.
    let last = false;
    while (!last) {
        if (pos + 3 > data.length) fail("invalidCollection");
        const block = data[pos] + 256 * data[pos + 1] + 65536 * data[pos + 2];
        last = !!(block & 1);
        const type = (block >> 1) & 3;
        if (type === 3 || (block >> 3) > 131072) fail("invalidCollection");
        pos += 3 + (type === 1 ? 1 : block >> 3);
    }
    if (pos + (flags & 4 ? 4 : 0) !== data.length) fail("invalidCollection");
    const { Decompress } = await import("../../vendor/anki/fzstd.mjs");
    const chunks = [];
    let total = 0;
    try {
        new Decompress(chunk => {
            total += chunk.length;
            if (total > limit) fail("limit");
            chunks.push(chunk);
        }).push(data, true);
    } catch (e) { fail(e.code === "limit" ? "limit" : "invalidCollection"); }
    if (sizeBytes && total !== size) fail("invalidCollection");
    const result = new Uint8Array(total);
    let at = 0;
    for (let i = 0; i < chunks.length; i++) {
        result.set(chunks[i], at);
        at += chunks[i].length;
        chunks[i] = null;
    }
    return result;
}
