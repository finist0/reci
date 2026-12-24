// Shared by the modules that make requests.

// The signal that gives a request up after ms. AbortSignal.timeout is missing before Safari 16.
export const timeout = ms => (AbortSignal.timeout ? AbortSignal.timeout(ms) : undefined);
