// SQLite needs Anki's collation to scan fields (WITHOUT ROWID), even though
// its primary key is numeric. sql.js has no collation-registration API.
// Edit only the fields DDL in the private snapshot. Looking for text across
// the whole file would also replace user vocabulary or an old free page.
export function resolveFieldCollation(data) {
    const v = new DataView(data.buffer, data.byteOffset, data.byteLength);
    const page = v.getUint16(16) === 1 ? 65536 : v.getUint16(16);
    const invalid = () => { throw new Error("invalidCollection"); };
    if (page < 512 || page > 65536 || (page & (page - 1)) || data.length % page) invalid();
    const pending = [1], visited = new Set();
    const enc = new TextEncoder();
    const prefixes = ["tablefieldsfields", "tabletemplatestemplates"].map(x => enc.encode(x));
    const needle = enc.encode("COLLATE unicase");
    while (pending.length) {
        const number = pending.pop();
        if (visited.has(number) || number < 1 || number > data.length / page) invalid();
        visited.add(number);
        const base = (number - 1) * page, h = base + (number === 1 ? 100 : 0), end = base + page;
        const interior = data[h] === 5;
        if (!interior && data[h] !== 13) invalid();
        const count = v.getUint16(h + 3), pointers = h + (interior ? 12 : 8);
        if (pointers + count * 2 > end) invalid();
        if (interior) pending.push(v.getUint32(h + 8));
        for (let i = 0; i < count; i++) {
            let at = base + v.getUint16(pointers + i * 2);
            if (at < pointers + count * 2 || at >= end) invalid();
            if (interior) { pending.push(v.getUint32(at)); continue; }
            function varint() {
                let n = 0;
                for (let j = 0; j < 8 && at < end; j++) {
                    const b = data[at++];
                    n = n * 128 + (b & 127);
                    if (b < 128) return n;
                }
                invalid();
            }
            const size = varint();
            varint(); // schema rowid
            const start = at, header = varint(), body = start + header;
            const prefix = prefixes.find(p => body + p.length <= end && p.every((b,j) => data[body+j] === b));
            if (!prefix) continue;
            // Anki's fields declaration fits entirely in a single leaf cell.
            if (start + size > end || size > 4096) invalid();
            for (let k = body + prefix.length; k + needle.length <= start + size; k++) {
                if (!needle.every((b,j) => data[k+j] === b)) continue;
                data.set(enc.encode("COLLATE BINARY "), k);
                break;
            }
        }
    }
}
