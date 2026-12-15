package org.kostja.reci.data

import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

// Where a friend gets the app, for "Поделиться приложением": the tiles in the order of their
// grid, row by row. tests/share-app.json holds the same links, which the iPhone app and the web
// version keep too.
object ShareApp {
    // about: what the link opens, under its QR code.
    class Target(val id: String, val title: String, val summary: String, val about: String, val url: String)

    // Production, which anyone can open: a link to the testing track would not work for a friend.
    const val PLAY = "https://play.google.com/store/apps/details?id=org.kostja.reci"
    const val APP_STORE = "https://apps.apple.com/app/id6831608708"
    // Each GitHub release carries the APK under this name, so the link always gets the latest one.
    const val APK = "https://github.com/finist0/reci/releases/latest/download/reci-release.apk"
    const val WEB = "https://finist0.github.io/reci/web/"

    val targets: List<Target>
        get() = listOf(
            Target("play", "Google Play", "Android", t("Страница приложения в Google Play, для Android"), PLAY),
            Target("appstore", "App Store", t("iPhone и iPad"), t("Страница приложения в App Store, для iPhone и iPad"), APP_STORE),
            Target("apk", t("APK-файл"), t("Android без Google Play"), t("Файл для установки на Android без Google Play"), APK),
            Target("web", t("Веб-версия"), t("В браузере"), t("Приложение в браузере, на телефоне или компьютере"), WEB),
        )

    fun target(id: String) = targets.firstOrNull { it.id == id }

    // The text with all the links, for the share icon over the tiles.
    val text: String
        get() = Decks.shareText + "\nAndroid: $PLAY\niPhone: $APP_STORE\n" + t("Компьютер:") + " $WEB"
}

// The modules of a QR code, row by row, true for dark, without the quiet zone around: ZXing's
// encoder at error correction level M. Without a character set the text goes in ISO-8859-1 with
// no ECI header, which every scanner reads; the links are plain ASCII (ShareAppTest).
object Qr {
    fun encode(text: String): Array<BooleanArray> {
        val m = Encoder.encode(text, ErrorCorrectionLevel.M, emptyMap<EncodeHintType, Any>()).matrix
        return Array(m.height) { y -> BooleanArray(m.width) { x -> m.get(x, y).toInt() == 1 } }
    }
}
