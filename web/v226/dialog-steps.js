// The way back through the views of a dialog. Each view is an entry of the history over the screen
// under the dialog, so that Back of the browser takes one step of the dialog and not one of the
// screen. A browser skips the entries added without a tap after them: a view gets its entry when it
// is opened, never after a Back.

// back() takes one step back in the dialog, or none; its promise, if any, ends with the step.
export function steps(win, back) {
    const { history } = win, base = history.state?.depth ?? 1;
    // The view on screen, the entry the browser is at and the last one there is, from the screen
    // under the dialog as 0.
    let view = 0, at = 0, last = 0;
    let moving = false, home;
    // A closed dialog may still finish a step, and its view is not shown any more.
    let ended = false;
    function follow() {
        if (moving) return;
        if (view === at) {
            if (!view) home?.();
        } else if (view <= last) {
            moving = true;
            history.go(view - at);
        } else {
            while (at < view) history.pushState({ depth: base + ++at }, "");
            last = at;
        }
    }
    async function popped(e) {
        at = (e.state?.depth ?? 1) - base;
        if (moving) moving = false;
        else if (at < view) await back();
        follow();
    }
    win.addEventListener("popstate", popped);
    return {
        // The view now on screen is this deep.
        show(depth) {
            if (ended) return;
            view = depth;
            follow();
        },
        // Back to the screen under the dialog.
        async end() {
            ended = true;
            const there = new Promise(resolve => { home = resolve; });
            view = 0;
            follow();
            await there;
            win.removeEventListener("popstate", popped);
        },
    };
}
