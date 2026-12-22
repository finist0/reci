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
    for (const q of [0.85, 0.7, 0.55, 0.4]) {
        const blob = await new Promise(ok => canvas.toBlob(ok, "image/jpeg", q));
        if (blob && blob.size <= MAX_BYTES) {
            return { type: "image/jpeg", data: base64(new Uint8Array(await blob.arrayBuffer())), size: blob.size, url: URL.createObjectURL(blob) };
        }
    }
    return null;
}
