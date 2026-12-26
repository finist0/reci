// The word of a card as a snake in a small field of letters, without the screen: the letters lie in
// neighbouring cells, across or down, and the learner draws a line through them. How the field is
// filled, what the line takes as the finger moves, and what a lift of the finger means. The words
// and their wrong letters are those of letter-tiles.js, the way through the field that of the
// exercise «Змейка из букв» (school-exercises.js); tests/letter-snake.json holds the cases.
//
// Everything follows from the seed: no Math.random and no clock here.

import { fieldFor, longestWord, neighbours, trail as wayThrough } from "./school-exercises.js";
import { RUDE, below, elsewhere, filler, fits, flat, isGap, lookalike, oneOf, rude, same, split, starts, type as typeTile, typed as typedTile, verdict as tilesVerdict, wordOf } from "./letter-tiles.js";

// The letters of the word one by one, where they have room, else a word in pieces of two or three.
// Null for a phrase without that room, and for a word too long in pieces too.
function pieces(s, rows, longest, phrase) {
    const most = longestWord(rows);
    s.single = s.word.units.length <= most;
    if (s.single) return split(s, () => 1);
    if (phrase) return null;
    for (let i = 0; i < 8; i++) {
        const ends = split(s, () => Math.min(oneOf(s, [2, 2, 3]), longest));
        if (ends.length <= most) return ends;
    }
    const ends = split(s, () => longest);
    return ends.length <= most ? ends : null;
}

const around = (cell, s) => [cell - s.cols, cell + 1, cell + s.cols, cell - 1].filter(c => c >= 0 && c < s.cells.length && neighbours(c, cell, s.cols));

// The letters of the other cells: mostly a slip for the letter that comes next beside them. None
// goes on with the word where it stands, so they never lead a line of right letters away. The first
// letter may be there again: the line starts at the marked cell only. None is a space or a hyphen,
// and beside the letter before one none is the letter after it: a line that forgets the space
// finds nothing to go on with.
function fill(s) {
    const { units } = s.word;
    for (let cell = 0; cell < s.cells.length; cell++) {
        if (s.cells[cell] !== null) continue;
        const beside = around(cell, s).map(c => s.laid.indexOf(c)).filter(i => i >= 0);
        const places = beside.map(i => s.ends[i]).flatMap(at => (isGap(units[at]) ? [at, at + 1] : [at]));
        const ok = text => !rude(text) && s.cells.filter(c => c !== null && same(c) === same(text)).length < 2 &&
            places.every(at => at === units.length || !fits({ ...s, at }, text) && !elsewhere({ ...s, at }, text));
        const next = beside.map(i => i + 1).filter(i => i < s.ends.length);
        let i = next.length ? oneOf(s, next) : below(s, s.ends.length);
        if (isGap(units[s.ends[i] - 1])) i++;
        const piece = [i ? s.ends[i - 1] : 0, s.ends[i]];
        const text = below(s, 4) !== 0 && lookalike(s, piece, ok) || filler(s, piece[1] - piece[0], ok);
        if (!text) return false;
        s.cells[cell] = text;
    }
    return true;
}

// The rest of the word after a right beginning of it, as the cells of a line through the field, or
// null where the line leads nowhere: a letter the word has twice can take it to the wrong place.
// dead is told of each beginning tried that leads nowhere.
function onward(s, trail, at, dead = () => {}) {
    if (at === s.word.units.length) return trail;
    let way = null;
    for (const c of trail.length ? around(trail.at(-1), s) : [s.first]) {
        const text = s.cells[c];
        if (trail.includes(c) || !fits({ ...s, at }, text)) continue;
        way = onward(s, [...trail, c], s.starts.indexOf(s.starts[at] + same(text).length), dead) ?? way;
    }
    if (!way) dead(trail);
    return way;
}

function misleads(s) {
    let found = false;
    onward(s, [], 0, () => (found = true));
    return found;
}

// Whether a line through the field can spell the text.
function spells(s, text) {
    const from = (cell, rest, way) => {
        const here = s.cells[cell];
        if (here.startsWith(rest)) return true;
        return rest.startsWith(here) && around(cell, s).some(c => !way.includes(c) && from(c, rest.slice(here.length), [...way, c]));
    };
    return s.cells.some((_, cell) => from(cell, text, [cell]));
}

// A phrase with more signs than this is too long whatever stands in brackets, and its variants take
// long to make.
const TEXT = 100;

// The word of a card laid in a field, or null where the tiles do better: fewer than four letters,
// as the first is given, a word too long, or no letters to take the wrong ones from. The options are those of the tiles,
// but for rows, the most rows there is place for, and longest, the most letters in a cell. A space
// and a hyphen have cells of their own; a phrase is laid letter by letter or not at all.
export function start({ rows = 5, longest = 3, ...card }, seed) {
    if (card.phrase && card.answer.length > TEXT) return null;
    const s = wordOf({ ...card, gaps: true }, 14);
    if (!s || s.word.units.filter(u => !isGap(u)).length < 4) return null;
    s.seed = seed;
    s.ends = pieces(s, rows, longest, card.phrase);
    if (!s.ends) return null;
    Object.assign(s, fieldFor(s.ends.length, rows), { trail: [] });
    for (let i = 0; i < 8; i++) {
        s.laid = wayThrough(s.ends.length, s.cols, s.rows, n => below(s, n));
        s.first = s.laid[0];
        s.cells = Array(s.cols * s.rows).fill(null);
        s.laid.forEach((cell, k) => (s.cells[cell] = s.word.units.slice(k ? s.ends[k - 1] : 0, s.ends[k]).join("")));
        if (!fill(s)) return null;
        if (!misleads(s) && !RUDE.some(text => spells(s, text))) break;
    }
    return s;
}

// The field of a question of the exercise «Змейка из букв»: made there, drawn as that of a card.
export function fromField({ letters: units, cells, cols, rows, path, start }, lang) {
    const word = { units, shown: units, before: units.map(() => ""), after: "" };
    return { lang: lang.split("-")[0], word, flat: flat(word), starts: starts(word), also: [], cols, rows, cells, laid: path, first: start,
        at: 0, trail: [], tried: [], slips: [] };
}

// --- The line ---

// How near the middle of a cell the line has to come, in cells: a finger that cuts a corner does
// not take the cell it only touches.
const HIT = 0.36;

const cellAt = (s, x, y) => (x < 0 || y < 0 || x >= s.cols || y >= s.rows ? null : Math.floor(y) * s.cols + Math.floor(x));
const distance = (s, cell, x, y) => Math.hypot(x - cell % s.cols - 0.5, y - Math.floor(cell / s.cols) - 0.5);

// A finger down at x, y, counted in cells from the corner of the field: the line goes on from its
// last cell or into the next one, is cut at a cell it has, or starts anew. Null beside the field.
export function press(s, x, y) {
    const cell = cellAt(s, x, y);
    return cell === null ? null : pressCell(s, cell, x, y);
}

// The same without a finger: a stroke of one cell.
export function pressCell(s, cell, x = 0, y = 0) {
    const at = s.trail.indexOf(cell), last = s.trail.at(-1);
    const trail = at >= 0 ? s.trail.slice(0, at + 1) : last !== undefined && neighbours(last, cell, s.cols) ? [...s.trail, cell] : [cell];
    // Lifted at once from the last cell, the finger takes it off.
    return { trail, x, y, near: new Map(), again: cell === last };
}

// The line after one more cell: back over the one before the last takes the last off.
function step(s, trail, cell) {
    if (trail.at(-2) === cell) return trail.slice(0, -1);
    return trail.includes(cell) || !neighbours(trail.at(-1), cell, s.cols) ? trail : [...trail, cell];
}

// The line after the finger moved straight to x, y.
export function follow(s, line, x, y) {
    const count = Math.max(1, Math.ceil(Math.hypot(x - line.x, y - line.y) * 8));
    let { trail, near, again } = line;
    near = new Map(near);
    for (let i = 1; i <= count; i++) {
        const px = line.x + (x - line.x) * i / count, py = line.y + (y - line.y) * i / count;
        const cell = cellAt(s, px, py);
        if (cell === null) continue;
        const d = distance(s, cell, px, py), last = trail.at(-1);
        near.set(cell, Math.min(d, near.get(cell) ?? 1));
        if (d > HIT || cell === last) continue;
        let next = step(s, trail, cell);
        // A corner cut: of the two cells between, the one the finger came clearly nearer to.
        if (next === trail && Math.abs(cell % s.cols - last % s.cols) === 1 && Math.abs(Math.floor(cell / s.cols) - Math.floor(last / s.cols)) === 1) {
            const [a, b] = around(last, s).filter(c => neighbours(c, cell, s.cols)).sort((a, b) => (near.get(a) ?? 1) - (near.get(b) ?? 1));
            if ((near.get(b) ?? 1) - (near.get(a) ?? 1) > 0.1) next = step(s, step(s, trail, a), cell);
        }
        if (next === trail) continue;
        [trail, again, near] = [next, false, new Map()];
    }
    return { trail, x, y, near, again };
}

// How far a line is the word: how many of its cells, and how many letters those are.
function begins(s, trail) {
    let cells = 0, at = 0;
    if (trail[0] !== s.first) return { cells, at };
    while (cells < trail.length && fits({ ...s, at }, s.cells[trail[cells]])) {
        const goal = s.starts[at] + s.cells[trail[cells++]].length;
        while (s.starts[at] < goal) at++;
    }
    return { cells, at };
}

export const done = s => s.at === s.word.units.length;

// Whether the line is the whole word already, before the finger is lifted.
export const complete = (s, trail) => begins(s, trail).at === s.word.units.length;

// The finger lifted: [the state after it, how]. A right beginning of the word stays, and the word
// goes on from there: "right". The first letter that is not is a mistake, "wrong", and goes off with
// all after it; "again" is one made before at the same place, or no mistake: another right answer of
// the card, and any letter after a right beginning that leads nowhere, where none could be right. A
// line that starts beside the marked cell takes nothing: "elsewhere".
export function lift(s, line) {
    const trail = line.again ? line.trail.slice(0, -1) : line.trail;
    if (trail.length && trail[0] !== s.first) return [s, "elsewhere"];
    const { cells, at } = begins(s, trail);
    if (cells === trail.length) return [{ ...s, trail, at, tried: at === s.at ? s.tried : [] }, "right"];
    const text = s.cells[trail[cells]], drawn = same(trail.map(c => s.cells[c]).join(""));
    const kept = { ...s, trail: trail.slice(0, cells), at, tried: at === s.at ? s.tried : [] };
    const after = { ...kept, tried: [...new Set([...kept.tried, trail[cells]])] };
    if (!onward(s, kept.trail, at)) return [kept, "again"];
    if (s.also.some(a => a.flat === drawn)) return [s, "again"];
    if (s.slips.some(x => x.at === at && x.text === text)) return [after, "again"];
    const slips = [...s.slips, { at, text }].sort((a, b) => a.at - b.at);
    return [{ ...after, slips }, "wrong"];
}

// The letters of a line: the word as far as it is found, then those drawn since.
export function built(s, trail = s.trail) {
    const { shown, before, after } = s.word, known = s.trail.every((c, i) => trail[i] === c);
    const word = shown.slice(0, known ? s.at : 0).map((u, i) => before[i] + u).join("");
    return word + (done(s) ? after : before[known ? s.at : 0]) + trail.slice(known ? s.trail.length : 0).map(c => s.cells[c]).join("");
}

export const verdict = tilesVerdict;

// --- The keyboard of a computer ---

// A way to the end of the word, from the line as it is if it leads there.
const route = s => (s.trail.length ? onward(s, s.trail, s.at) : null) ?? s.laid;

// The cells a letter typed can mean: the right one, and the wrong ones the line can go to.
function choices(s) {
    const way = route(s), right = way[way.findIndex((_, i) => begins(s, way.slice(0, i + 1)).at > s.at)];
    const tiles = [{ id: right, text: s.cells[right] }];
    for (const c of s.trail.length ? around(s.trail.at(-1), s) : []) {
        if (!s.trail.includes(c) && !fits(s, s.cells[c]) && !tiles.some(x => x.text === s.cells[c])) tiles.push({ id: c, text: s.cells[c] });
    }
    return { lang: s.lang, tiles, line: cell => (cell === null ? null : { trail: cell === right ? way.slice(0, way.indexOf(cell) + 1) : [...s.trail, cell], again: false }) };
}

// As type and typed of the tiles, but what is taken is a line to be lifted.
export function type(s, held, letter) {
    const c = choices(s), r = typeTile(c, held, letter);
    return { ...r, take: c.line(r.take) };
}

export function typed(s, held) {
    const c = choices(s);
    return c.line(typedTile(c, held));
}
