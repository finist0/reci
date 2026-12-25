// A reader of clean QR matrices (no camera, no image), for the tests of v225/qrcodegen.js: it checks
// the finder, timing and alignment patterns, the format and version bits, takes the mask off,
// checks every Reed-Solomon block and returns the text. Written from the standard's tables, not
// from the encoder, so that the two do not share a mistake; level M, versions 1 to 10, the
// numeric, alphanumeric and byte modes.

// Alignment pattern centres and the blocks of level M: [count, data codewords] groups and the
// error correction codewords of each block.
const ALIGN = [[], [], [6, 18], [6, 22], [6, 26], [6, 30], [6, 34], [6, 22, 38], [6, 24, 42], [6, 26, 46], [6, 28, 50]];
const BLOCKS_M = [null,
    [[[1, 16]], 10], [[[1, 28]], 16], [[[1, 44]], 26], [[[2, 32]], 18], [[[2, 43]], 24],
    [[[4, 27]], 16], [[[4, 31]], 18], [[[2, 38], [2, 39]], 22], [[[3, 36], [2, 37]], 22], [[[4, 43], [1, 44]], 26]];

const EXP = new Array(512);
const LOG = new Array(256);
for (let i = 0, x = 1; i < 255; i++) {
    EXP[i] = x;
    LOG[x] = i;
    x <<= 1;
    if (x & 0x100) x ^= 0x11d;
}
for (let i = 255; i < 512; i++) EXP[i] = EXP[i - 255];
const mul = (a, b) => (a && b ? EXP[LOG[a] + LOG[b]] : 0);

const bch = (data, bits, poly) => {
    let v = data << bits;
    for (let i = 14 + bits; i >= bits; i--) if (v & (1 << i)) v ^= poly << (i - bits);
    return (data << bits) | v;
};

const MASKS = [
    (x, y) => (x + y) % 2 === 0,
    (x, y) => y % 2 === 0,
    (x, y) => x % 3 === 0,
    (x, y) => (x + y) % 3 === 0,
    (x, y) => (Math.floor(y / 2) + Math.floor(x / 3)) % 2 === 0,
    (x, y) => ((x * y) % 2) + ((x * y) % 3) === 0,
    (x, y) => (((x * y) % 2) + ((x * y) % 3)) % 2 === 0,
    (x, y) => (((x + y) % 2) + ((x * y) % 3)) % 2 === 0,
];

function isFunction(version, size, x, y) {
    if ((x < 9 && y < 9) || (x >= size - 8 && y < 9) || (x < 9 && y >= size - 8)) return true;
    if (x === 6 || y === 6) return true;
    if (version >= 7 && ((x >= size - 11 && x < size - 8 && y < 6) || (y >= size - 11 && y < size - 8 && x < 6))) return true;
    const a = ALIGN[version];
    for (const cx of a) {
        for (const cy of a) {
            if ((cx === 6 && cy === 6) || (cx === 6 && cy === a.at(-1)) || (cx === a.at(-1) && cy === 6)) continue;
            if (Math.abs(x - cx) <= 2 && Math.abs(y - cy) <= 2) return true;
        }
    }
    return false;
}

// The patterns every code has in the same places: the three finder patterns with their light
// separators, the timing patterns between them and the alignment patterns.
function checkPatterns(m, version) {
    const size = m.length;
    const finder = (fx, fy) => {
        for (let dy = -1; dy <= 7; dy++) {
            for (let dx = -1; dx <= 7; dx++) {
                const x = fx + dx;
                const y = fy + dy;
                if (x < 0 || y < 0 || x >= size || y >= size) continue;
                const d = Math.max(Math.abs(dx - 3), Math.abs(dy - 3));
                if (m[y][x] !== (d !== 2 && d !== 4)) throw new Error(`a finder pattern at ${fx},${fy} is broken at ${x},${y}`);
            }
        }
    };
    finder(0, 0);
    finder(size - 7, 0);
    finder(0, size - 7);
    for (let i = 8; i < size - 8; i++) {
        if (m[6][i] !== (i % 2 === 0) || m[i][6] !== (i % 2 === 0)) throw new Error(`a timing pattern is broken at ${i}`);
    }
    const a = ALIGN[version];
    for (const cx of a) {
        for (const cy of a) {
            if ((cx === 6 && cy === 6) || (cx === 6 && cy === a.at(-1)) || (cx === a.at(-1) && cy === 6)) continue;
            for (let dy = -2; dy <= 2; dy++) {
                for (let dx = -2; dx <= 2; dx++) {
                    if (m[cy + dy][cx + dx] !== (Math.max(Math.abs(dx), Math.abs(dy)) !== 1)) throw new Error(`the alignment pattern at ${cx},${cy} is broken`);
                }
            }
        }
    }
}

const ALNUM = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:";

// m[y][x], true for dark, without the quiet zone. Throws on anything it cannot read.
export function decode(m) {
    const size = m.length;
    const version = (size - 17) / 4;
    if (!Number.isInteger(version) || version < 1 || version > 10) throw new Error(`bad size ${size}`);
    if (m.some(row => row.length !== size)) throw new Error("not square");
    checkPatterns(m, version);
    const at = (x, y) => (m[y][x] ? 1 : 0);

    const first = [[8, 0], [8, 1], [8, 2], [8, 3], [8, 4], [8, 5], [8, 7], [8, 8], [7, 8], [5, 8], [4, 8], [3, 8], [2, 8], [1, 8], [0, 8]];
    const second = [...Array(8).keys()].map(i => [size - 1 - i, 8]).concat([...Array(7).keys()].map(i => [8, size - 7 + i]));
    const read = places => places.reduce((v, [x, y], i) => v | (at(x, y) << i), 0);
    const format = read(first);
    if (format !== read(second)) throw new Error("the two copies of the format differ");
    const data = (format ^ 0x5412) >> 10;
    if (bch(data, 10, 0x537) !== (format ^ 0x5412)) throw new Error("bad format bits");
    if (data >> 3 !== 0) throw new Error("not level M");
    const mask = data & 7;
    if (!m[size - 8][8]) throw new Error("no dark module");

    if (version >= 7) {
        let v = 0;
        for (let i = 0; i < 18; i++) v |= at(size - 11 + (i % 3), Math.floor(i / 3)) << i;
        let w = 0;
        for (let i = 0; i < 18; i++) w |= at(Math.floor(i / 3), size - 11 + (i % 3)) << i;
        if (v !== w || v >> 12 !== version || bch(version, 12, 0x1f25) !== v) throw new Error("bad version bits");
    }

    const bits = [];
    for (let right = size - 1; right >= 1; right -= 2) {
        if (right === 6) right = 5;
        for (let vert = 0; vert < size; vert++) {
            for (let j = 0; j < 2; j++) {
                const x = right - j;
                const y = ((right + 1) & 2) === 0 ? size - 1 - vert : vert;
                if (!isFunction(version, size, x, y)) bits.push(at(x, y) ^ (MASKS[mask](x, y) ? 1 : 0));
            }
        }
    }
    const codewords = [];
    for (let i = 0; i + 8 <= bits.length; i += 8) codewords.push(bits.slice(i, i + 8).reduce((v, b) => (v << 1) | b, 0));

    const [groups, ec] = BLOCKS_M[version];
    const lens = groups.flatMap(([n, len]) => Array(n).fill(len));
    const blocks = lens.map(() => []);
    let k = 0;
    for (let i = 0; i < Math.max(...lens); i++) lens.forEach((len, b) => i < len && blocks[b].push(codewords[k++]));
    for (let i = 0; i < ec; i++) blocks.forEach(b => b.push(codewords[k++]));
    if (codewords.length !== k) throw new Error(`${codewords.length} codewords, ${k} expected`);
    for (const b of blocks) {
        for (let j = 0; j < ec; j++) {
            const s = b.reduce((acc, c) => mul(acc, EXP[j]) ^ c, 0);
            if (s !== 0) throw new Error("a Reed-Solomon block does not check");
        }
    }

    const stream = blocks.flatMap((b, i) => b.slice(0, lens[i])).flatMap(c => [...Array(8).keys()].map(i => (c >> (7 - i)) & 1));
    let p = 0;
    const take = n => stream.slice(p, (p += n)).reduce((v, b) => (v << 1) | b, 0);
    // Segments up to the terminator, or to the end of the data where it has no room.
    let text = "";
    const modes = [];
    while (stream.length - p >= 4) {
        const mode = take(4);
        if (mode === 0) break;
        modes.push(mode);
        const small = version < 10;
        if (mode === 1) {
            let n = take(small ? 10 : 12);
            for (; n >= 3; n -= 3) text += String(take(10)).padStart(3, "0");
            if (n === 2) text += String(take(7)).padStart(2, "0");
            if (n === 1) text += String(take(4));
        } else if (mode === 2) {
            let n = take(small ? 9 : 11);
            for (; n >= 2; n -= 2) {
                const v = take(11);
                text += ALNUM[Math.floor(v / 45)] + ALNUM[v % 45];
            }
            if (n === 1) text += ALNUM[take(6)];
        } else if (mode === 4) {
            const n = take(small ? 8 : 16);
            text += new TextDecoder("utf-8", { fatal: true }).decode(Uint8Array.from({ length: n }, () => take(8)));
        } else {
            throw new Error(`mode ${mode} is not read here`);
        }
        if (p > stream.length) throw new Error("the length runs past the data");
    }
    return { text, mask, version, modes };
}

// The modules of an SVG made by v225/share.js: a square of n modules with the code 4 modules in.
export function matrixOfSvg(s) {
    const n = Number(s.match(/viewBox="0 0 (\d+) \d+"/)[1]);
    const m = Array.from({ length: n - 8 }, () => new Array(n - 8).fill(false));
    for (const [, x, y] of (s.match(/ d="([^"]*)"/)?.[1] ?? "").matchAll(/M(\d+) (\d+)h1v1h-1z/g)) {
        const cx = Number(x) - 4;
        const cy = Number(y) - 4;
        if (cx < 0 || cy < 0 || cx >= n - 8 || cy >= n - 8) throw new Error("a module in the quiet zone");
        m[cy][cx] = true;
    }
    return m;
}
