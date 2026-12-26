// The ways of answering a card that asks for its word, «Как отвечать»: which are on, and which of
// them the next card takes. Without the screen and the storage; AnswerWays.kt and AnswerWays.swift
// follow this file, tests/answer-ways.json holds the cases of all three.

export const BUTTONS = "buttons", TILES = "tiles", SNAKE = "snake", TYPING = "typing";
// In the order of the plates in the settings, which is the order of the turns.
export const WAYS = [BUTTONS, TILES, SNAKE, TYPING];

// The setting answerWays holds the names of the ways that are on, parted by commas. What is no way,
// or none at all, as in a broken file, leaves the buttons.
export function chosen(setting) {
    const names = typeof setting === "string" ? setting.split(",") : [], on = WAYS.filter(way => names.includes(way));
    return on.length ? on : [BUTTONS];
}

// The setting after a tap on a plate; the last one stays on.
export function tapped(setting, way) {
    const was = chosen(setting), on = WAYS.filter(x => was.includes(x) !== (x === way));
    return (on.length ? on : was).join(",");
}

// The setting for one who chose a way in 2.25 or before. The keyboard won over the snake there, and
// the snake over the tiles.
export const upgraded = ({ typeAnswer, letterTiles, letterSnake }) => typeAnswer ? TYPING : letterSnake ? SNAKE : letterTiles ? TILES : BUTTONS;

export const START = { used: [], cards: [] };

// How many showings keep their way: the one on the screen, and those of other languages, whose card
// is there again when one switches back.
const KEPT = 10;

// The way a showing of a card is answered, [state, way]. fits tells whether the word suits a way;
// the buttons suit any. state is START at first, and is to be stored before the next call:
//   used: the ways that had their turn in this round; a round is over when all that are on had it
//   cards: [showing, way] of the last ones, so that one shown already keeps its way
// A way the word does not suit is passed over and keeps its turn. When all that are left are passed
// over, a new round begins without them. A round does not begin with the way of the card before
// where another suits. When the word suits none that is on, the snake gives way to the tiles, else
// there are the buttons, and nobody's turn is used.
export function turn(state, id, setting, fits) {
    const on = chosen(setting), suits = way => way === BUTTONS || fits(way);
    const kept = state.cards.find(([card]) => card === id)?.[1];
    if (on.includes(kept) && suits(kept)) return [state, kept];
    const used = state.used.filter(way => on.includes(way));
    const last = state.cards.at(-1)?.[1];
    const first = ways => ways.find(x => x !== last && suits(x)) ?? ways.find(suits);
    let way = first(on.filter(x => !used.includes(x)));
    if (way) used.push(way);
    else {
        way = first(on);
        if (!way) return [state, on.includes(SNAKE) && suits(TILES) ? TILES : BUTTONS];
        used.splice(0, used.length, way);
    }
    const cards = [...state.cards.filter(([card]) => card !== id), [id, way]].slice(-KEPT);
    return [{ used: used.length === on.length ? [] : used, cards }, way];
}
