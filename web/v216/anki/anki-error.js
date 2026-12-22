export class AnkiError extends Error {
    constructor(code) {
        super(code);
        this.name = "AnkiError";
        this.code = code;
    }
}

export function fail(code) { throw new AnkiError(code); }
