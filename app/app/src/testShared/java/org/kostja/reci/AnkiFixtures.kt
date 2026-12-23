package org.kostja.reci

import org.kostja.reci.data.*

// The readers stream notes and cards; the tests look at them as lists.
internal fun AnkiSource(notes: List<AnkiNote>, types: Map<String, AnkiType>, html: Boolean,
                        hints: Map<String, Map<String, String>> = emptyMap(),
                        readingFields: Map<String, Set<String>> = emptyMap()) =
    AnkiSource(types, html, AnkiSummary().apply { notes.forEach(::add) }, hints, readingFields) { each -> notes.forEach(each) }

internal val AnkiSource.notes: List<AnkiNote> get() = buildList { forEachNote(::add) }

internal fun AnkiSource.copy(notes: List<AnkiNote> = this.notes, types: Map<String, AnkiType> = this.types,
                             hints: Map<String, Map<String, String>> = this.hints,
                             readingFields: Map<String, Set<String>> = this.readingFields) = AnkiSource(notes, types, html, hints, readingFields)

internal val AnkiPreview.cards: List<AnkiCard> get() = buildList { forEachCard(::add) }

internal fun AnkiPreview(cards: List<AnkiCard>, cloze: Int, emptyAfterMedia: Int, emptyRequired: Int, mediaReferences: Int, oversized: Int = 0) =
    AnkiPreview(cards.size, cards.take(4), cards.groupBy { it.notetypeId }.mapValues { it.value.size to it.value.first() },
        cloze, emptyAfterMedia, emptyRequired, mediaReferences, oversized) { each -> cards.forEach { each(it, null) } }

internal fun AnkiPreview.copy(cards: List<AnkiCard>) = AnkiPreview(cards, cloze, emptyAfterMedia, emptyRequired, mediaReferences, oversized)
