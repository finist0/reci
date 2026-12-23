package org.kostja.reci.data

import android.database.sqlite.SQLiteFullException
import android.net.Uri
import android.system.ErrnoException
import android.system.OsConstants

internal fun diskFull(e: Throwable) = e is SQLiteFullException || (e.cause as? ErrnoException)?.errno == OsConstants.ENOSPC

// The mail a user can write us after a failed import, as web/v217/import-mail.js makes it.
internal object ImportMail {
    const val ADDRESS = "reci.serbian.app@gmail.com"
    // Chrome on Windows drops an external link longer than 2048 characters without a word.
    private const val LIMIT = 2000
    private const val LINK = 900
    private const val NAME = 360
    private const val FIELD = 120
    private const val TYPES = 10
    private const val FIELDS = 20

    class Report(val name: String?, val size: Long?, val link: String?, val step: String, val error: String,
                 val app: String, val system: String, val facts: AnkiFacts)

    // What the user mends without us, or what the deck has no part in.
    private val ordinary = setOf("busy", "staleRevision", "invalidURL", "invalidLanguage", "quota")
    // A deck whose fields give no pair fails at the preview; at saving the same code means an empty name.
    fun offered(step: String, error: String) = if (error == "invalidMapping") step == "preview" else error !in ordinary

    // The message of an error we did not raise may quote the deck or a path: only its class is told.
    fun errorCode(e: Throwable) = if (diskFull(e)) "quota"
        else e.message?.takeIf { it.matches(Regex("[a-z][A-Za-z]+")) } ?: e.javaClass.simpleName

    private fun encode(text: String) = Uri.encode(text.replace("\n", "\r\n"))
    private fun line(text: String) = text.replace(Regex("""[\u0000-\u001f\u007f-\u009f\u2028\u2029]+"""), " ")
    // Cuts by the length after encoding, between characters.
    private fun cut(text: String, max: Int): String {
        var used = 0
        var at = 0
        while (at < text.length) {
            val next = at + Character.charCount(text.codePointAt(at))
            used += encode(text.substring(at, next)).length
            if (used > max) return text.substring(0, at) + "…"
            at = next
        }
        return text
    }
    // A link too long for the draft loses its query; one still too long is left for the user to paste.
    private fun shownLink(link: String): String? {
        val plain = line(link)
        return listOf(plain, plain.substringBefore('?').substringBefore('#')).firstOrNull { encode(it).length <= LINK }
    }

    fun draft(r: Report): String {
        val file = listOfNotNull(cut(line(r.name.orEmpty()).substringAfterLast('/').substringAfterLast('\\'), NAME).ifEmpty { null },
            r.size?.let { "${(it + 1023) / 1024} KB" }).joinToString(", ")
        val facts = r.facts
        return listOfNotNull(
            t("Файл: %s", file),
            r.link?.let(::shownLink)?.let { t("Ссылка на колоду: %s", it) } ?: t("Вставьте ссылку на колоду, если она есть:"),
            "",
            t("Диагностика:"),
            "step: " + r.step,
            "error: " + r.error,
            "app: " + r.app,
            "system: " + r.system,
            facts.format?.let { "format: " + it + (facts.schema?.let { v -> ", schema $v" } ?: "") },
            facts.notes?.let { "notes read: $it" },
            facts.columns?.let { "columns: $it" },
            facts.types?.let { "note types: ${it.size}" },
        ).plus(facts.types.orEmpty().take(TYPES).map { fields ->
            "fields (${fields.size}): " + fields.take(FIELDS).joinToString(", ") { cut(line(it), FIELD) } + if (fields.size > FIELDS) ", …" else ""
        }).joinToString("\n")
    }

    fun mailto(text: String): String {
        val start = "mailto:" + ADDRESS + "?subject=" + encode(t("Не удалось импортировать колоду")) + "&body="
        return start + encode(cut(text, LIMIT - start.length - encode("…").length))
    }
}
