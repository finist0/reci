package org.kostja.reci.data

internal class AnkiError(val code: String) : IllegalArgumentException(code)

internal data class AnkiSection(val id: String, val name: String)
internal data class AnkiType(val id: String, val name: String, val fields: List<String>)
internal data class AnkiNote(val guid: String?, val notetypeId: String, val fields: List<String>,
                             val sections: List<AnkiSection>, val cloze: Boolean = false, val noteId: String? = null, val oversized: Boolean = false)
internal data class AnkiSource(val notes: List<AnkiNote>, val types: Map<String, AnkiType>, val html: Boolean,
                               val hints: Map<String, Map<String, String>> = emptyMap(),
                               val readingFields: Map<String, Set<String>> = emptyMap())
internal data class AnkiMapping(val word: Int = 0, val meaning: Int = 1, val example: Int? = null,
                                val exampleTranslation: Int? = null, val note: Int? = null)
internal data class AnkiCard(val noteId: String?, val notetypeId: String, val guid: String?, val sections: List<AnkiSection>, val word: String, val meaning: String,
                             val example: String?, val exampleTranslation: String?, val note: String?)
internal data class AnkiPreview(val cards: List<AnkiCard>, val cloze: Int, val emptyAfterMedia: Int,
                                val emptyRequired: Int, val mediaReferences: Int, val oversized: Int = 0)

internal data class AnkiLimits(val input: Int = 64 * 1024 * 1024, val collection: Int = 64 * 1024 * 1024,
                               val notes: Int = 100000, val cards: Int = 50000,
                               val cleanBytes: Int = 64 * 1024 * 1024)
