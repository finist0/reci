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

export async function confirmPreview(page) {
    const key = await page.eval(`(() => {
        const pager = document.querySelector(".theme-pager");
        const preview = pager.children[Math.round(pager.scrollLeft / pager.clientWidth)];
        return preview.querySelector("[data-act=picktheme]").disabled ? null : preview.dataset.mode;
    })()`);
    if (key !== null) await page.tap(`[data-act="picktheme"][data-arg="${key}"]`);
}
