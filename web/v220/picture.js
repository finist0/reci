// A picture for a message to the developer, such as a screenshot (data/Picture.kt): scaled to
// MAX_SIDE on its longer side and saved as a JPEG under MAX_BYTES, the quality lowered when it has
// to. The server takes up to 1 MB and only mails it on.

export const MAX_SIDE = 1600;
export const MAX_BYTES = 700_000;

// The size to scale w x h to: the longer side at most `max`, the shape kept.
export function fit(w, h, max = MAX_SIDE) {
    if (w <= max && h <= max) return [w, h];
    const s = max / Math.max(w, h);
    return [Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s))];
}

function base64(bytes) {
    let bin = "";
    for (let i = 0; i < bytes.length; i += 0x8000) bin += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
    return btoa(bin);
}

async function jpeg(canvas) {
    for (const q of [0.85, 0.7, 0.55, 0.4]) {
        const blob = await new Promise(ok => canvas.toBlob(ok, "image/jpeg", q));
        if (blob && blob.size <= MAX_BYTES) {
            return { type: "image/jpeg", data: base64(new Uint8Array(await blob.arrayBuffer())), size: blob.size, url: URL.createObjectURL(blob) };
        }
    }
    return null;
}

// A picture of a card for a report, drawn here from its text: no screenshot, no permission.
// blocks: [{runs: [[text, {size, weight, serif, color}]], gap}] from top to bottom, wrapped at
// spaces; the lines are laid out once for the height, then drawn. A card longer than the
// picture's longest side is cut.
export async function cardPicture(blocks, background) {
    const width = 720, pad = 36, canvas = document.createElement("canvas"), g = canvas.getContext("2d");
    const font = st => `${st.weight ?? 400} ${st.size}px ${st.serif ? "Georgia, serif" : "system-ui, sans-serif"}`;
    const lines = [];
    let y = pad;
    for (const { runs, gap = 0 } of blocks) {
        let line = [], x = 0, height = 0;
        const flush = () => {
            lines.push({ y: y + height * 0.8, line });
            y += height * 1.35;
            line = []; x = 0; height = 0;
        };
        for (const [text, st] of runs) {
            for (const word of text.split(/(\s+)/)) {
                if (!word || !line.length && /^\s/.test(word)) continue;
                g.font = font(st);
                const w = g.measureText(word).width;
                if (x + w > width - 2 * pad && line.length && !/^\s/.test(word)) flush();
                line.push({ word, x, st });
                x += w;
                height = Math.max(height, st.size);
            }
        }
        if (line.length) flush();
        y += gap;
    }
    canvas.width = width;
    canvas.height = Math.min(MAX_SIDE, Math.ceil(y + pad));
    g.fillStyle = background;
    g.fillRect(0, 0, canvas.width, canvas.height);
    for (const { y: base, line } of lines) {
        for (const { word, x, st } of line) {
            g.font = font(st);
            g.fillStyle = st.color;
            g.fillText(word, pad + x, base);
        }
    }
    const out = await jpeg(canvas);
    return out && { ...out, snapshot: true };
}

// {type, data in base64, size in bytes, url for a thumbnail} of a picture file; null when the
// browser cannot read it or even the lowest quality does not fit. The photo is turned as its
// camera meant it.
export async function jpegOf(file) {
    let bitmap;
    try {
        bitmap = await createImageBitmap(file, { imageOrientation: "from-image" });
    } catch (e) {
        // Browsers from before "from-image" refuse the option itself; they turn no photo anyway.
        if (!(e instanceof TypeError)) return null;
        try {
            bitmap = await createImageBitmap(file);
        } catch {
            return null;
        }
    }
    const [w, h] = fit(bitmap.width, bitmap.height);
    const canvas = document.createElement("canvas");
    canvas.width = w;
    canvas.height = h;
    const g = canvas.getContext("2d");
    // The default smoothing makes a scaled-down screenshot jagged.
    g.imageSmoothingQuality = "high";
    g.drawImage(bitmap, 0, 0, w, h);
    bitmap.close();
    return jpeg(canvas);
}
