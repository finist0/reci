export async function openSettings(page, section, tap = selector => page.tap(selector)) {
    await tap('[data-act="settings"]');
    await page.waitFor("document.querySelector('.screen.settings')");
    if (section) await enterSection(page, section);
}

export async function enterSection(page, section) {
    await page.tap(`[data-act="settingspage"][data-arg="${section}"]`);
    await page.waitFor(`!document.querySelector('[data-act="settingspage"]')`);
}

export async function settingsBack(page) {
    await page.tap('[data-act="back"]');
    await page.waitFor(`document.querySelector('[data-act="settingspage"]')`);
}
