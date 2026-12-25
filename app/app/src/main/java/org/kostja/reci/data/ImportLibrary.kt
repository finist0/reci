package org.kostja.reci.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.util.UUID

internal enum class MappingChange { SAME, REVERSED, UNCERTAIN }

internal data class ImportFamily(val id: String, val name: String, val learned: String, val translation: String)

// What a report of an imported card offers to send: the source identity of its note, its deck,
// the file or link the deck came from, and the note; null where none is kept (ImportNotes).
internal class ImportReport(val key: String, val deck: String, val origin: String?, val note: AnkiNoteInfo?)

// SQLiteOpenHelper has close() on API 28 but only implements AutoCloseable from API 29.
internal class ImportLibrary(private val context: Context) : SQLiteOpenHelper(context, "import-library.db", null, 2), Closeable {
    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)
    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // An intervening downgrade retains columns but lowers user_version.
        if (oldVersion < 2 && db.rows("PRAGMA table_info(families)").none { it[1] == "mapping" }) {
            db.execSQL("ALTER TABLE families ADD COLUMN mapping TEXT")
        }
    }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE library(revision INTEGER NOT NULL)")
        db.execSQL("INSERT INTO library(revision) VALUES(0)")
        db.execSQL("CREATE TABLE families(id TEXT PRIMARY KEY, name TEXT NOT NULL, learned TEXT NOT NULL, translation TEXT NOT NULL, mapping TEXT)")
        db.execSQL("CREATE INDEX family_pair ON families(learned,translation)")
        db.execSQL("CREATE TABLE sections(id TEXT PRIMARY KEY, family TEXT NOT NULL REFERENCES families ON DELETE " +
                "CASCADE, source TEXT NOT NULL, name TEXT NOT NULL, UNIQUE(family,source))")
        db.execSQL("CREATE TABLE cards(id TEXT PRIMARY KEY, family TEXT NOT NULL REFERENCES families ON DELETE " +
                "CASCADE, source TEXT NOT NULL, word TEXT NOT NULL, meaning TEXT NOT NULL, example TEXT NOT " +
                "NULL, gloss TEXT NOT NULL, note TEXT NOT NULL, UNIQUE(family,source))")
        db.execSQL("CREATE TABLE memberships(card TEXT NOT NULL REFERENCES cards ON DELETE CASCADE, section TEXT " +
                "NOT NULL REFERENCES sections ON DELETE CASCADE, PRIMARY KEY(card,section))")
        db.execSQL("CREATE INDEX section_cards ON memberships(section,card)")
        db.execSQL("CREATE TABLE progress(card TEXT PRIMARY KEY REFERENCES cards ON DELETE CASCADE, value TEXT NOT NULL)")
        db.execSQL("CREATE TABLE selections(learned TEXT NOT NULL, translation TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(learned,translation))")
    }

    private fun SQLiteDatabase.rows(sql: String, vararg args: String) = rawQuery(sql, arrayOf(*args)).use { c ->
        buildList { while (c.moveToNext()) add(List(c.columnCount) { c.getString(it).orEmpty() }) }
    }
    private fun SQLiteDatabase.run(sql: String, vararg args: String) = execSQL(sql, arrayOf(*args))
    val revision get() = readableDatabase.rows("SELECT revision FROM library").single()[0].toLong()

    private fun change(expected: Long?, job: String? = null, block: SQLiteDatabase.() -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            require(expected == null || expected == revision) { "staleRevision" }
            val before = if (expected != null) db.rows("SELECT total_changes()").single()[0] else null
            db.block()
            if (expected != null && before != db.rows("SELECT total_changes()").single()[0]) db.execSQL("UPDATE library SET revision=revision+1")
            if (job != null) {
                db.execSQL("CREATE TABLE IF NOT EXISTS published(job TEXT PRIMARY KEY)")
                val staged = java.io.File(context.cacheDir,"anki-intake").list().orEmpty().toSet()
                for (row in db.rows("SELECT job FROM published")) {
                    if (row[0] !in staged) db.run("DELETE FROM published WHERE job=?",row[0])
                }
                db.run("INSERT OR IGNORE INTO published VALUES(?)",job)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun published(job: String) = readableDatabase.rows("SELECT 1 FROM sqlite_master WHERE name='published'").isNotEmpty() &&
        readableDatabase.rows("SELECT 1 FROM published WHERE job=?",job).isNotEmpty()



    fun commit(name: String, learned: String, translation: String, preview: AnkiPreview,
               family: String = UUID.randomUUID().toString(), expected: Long = revision, confirmedPair: Boolean = false, mapping: String? = null, job: String? = null, impact: Triple<Int,Int,Int>? = null, origin: String? = null,
               sameLanguages: Boolean = false): String {
        val requested = LanguagePair(inputLanguageTag(learned),inputLanguageTag(translation))
        require(preview.count in 1..50000) { "limit" }
        var moved: Pair<String,Set<String>>? = null
        // The notes stay only if the library change does.
        ImportNotes(context).use { kept -> kept.write { notes -> change(expected,job) {
            val pair = residentPair(requested)
            checkImpact(family,expected,impact)
            run("INSERT OR IGNORE INTO families(id,name,learned,translation) VALUES(?,?,?,?)", family, name, pair.learned, pair.translation)
            val check = mapping?.let { ImportComparison(this@ImportLibrary,family,it).also { c -> c.sameLanguages = sameLanguages } }
            if (mapping != null) {
                val prior = this@ImportLibrary.mapping(family)
                val history = org.json.JSONObject(prior ?: mapping)
                val confirmed = org.json.JSONObject(mapping)
                for (type in preview.types.keys) {
                    confirmed.optJSONArray(type)?.let { history.put(type,it) }
                }
                val merged = history.toString()
                run("UPDATE families SET mapping=? WHERE id=? AND mapping IS NOT ?",merged,family,merged)
            }
            if (confirmedPair) moved = rebase(family,pair.learned)
            if (confirmedPair) run("UPDATE families SET name=?,learned=?,translation=? WHERE id=? AND (name,learned,translation) != (?,?,?)", name, pair.learned, pair.translation, family,name,pair.learned,pair.translation)
            require(rows("SELECT learned,translation FROM families WHERE id=?", family).single() == listOf(pair.learned, pair.translation)) { "pairMismatch" }
            if (!origin.isNullOrEmpty()) notes.origin(family, origin)
            // Repeated notes are recognised by digests, so this map stays small.
            val seen = HashMap<String, String>()
            val sections = HashMap<String, String>()
            preview.forEachCardWithNote { c, note ->
                val fields = listOf(c.word, c.meaning, c.example.orEmpty(), c.exampleTranslation.orEmpty(), c.note.orEmpty())
                checkFields(fields)
                val source = sourceKey(c,fields)
                val signature = digest(JSONArray(fields).toString())
                val old = seen.put(digest(source), signature)
                require(old == null || old == signature) { "conflictingNotes" }
                val id = rows("SELECT id FROM cards WHERE family=? AND source=?", family, source).firstOrNull()?.first()
                    ?: "I:"+UUID.randomUUID()
                if (old == null) {
                    // Compared before its row changes; a repeat has the same fields.
                    check?.add(c)
                    run("INSERT OR IGNORE INTO cards(id,family,source,word,meaning,example,gloss,note) VALUES(?,?,?,?,?,?,?,?)",
                        id, family, source, *fields.toTypedArray())
                    run("UPDATE cards SET word=?,meaning=?,example=?,gloss=?,note=? WHERE id=? AND (word,meaning,example,gloss,note) != (?,?,?,?,?)", *fields.toTypedArray(), id,*fields.toTypedArray())
                    if (note != null) notes.note(family, source, note)
                }
                for (s in c.sections) {
                    val section = sections.getOrPut(s.id) {
                        val key = rows("SELECT id FROM sections WHERE family=? AND source=?", family, s.id).firstOrNull()?.first()
                            ?: "S:"+UUID.randomUUID()
                        run("INSERT OR IGNORE INTO sections(id,family,source,name) VALUES(?,?,?,?)", key, family, s.id, s.name)
                        run("UPDATE sections SET name=? WHERE id=? AND name!=?", s.name, key,s.name)
                        key
                    }
                    run("INSERT OR IGNORE INTO memberships(card,section) VALUES(?,?)", id, section)
                }
            }
            require(check == null || check.change == MappingChange.SAME) { "reversedMapping" }
            checkTextSize()
            checkCatalogueSize()
        } } }
        moved?.let { (old,ids) -> Prefs.clearMovedCursor(old,ids) }
        return family
    }
    private fun SQLiteDatabase.checkTextSize() {
        val totals = rows("SELECT count(*),sum(length(CAST(word||meaning||example||gloss||note AS BLOB))) FROM cards").single()
        require(totals[0].toLong() <= 250000 && totals[1].toLong() <= 256L * 1024 * 1024) { "limit" }
    }
    // Text already has a separate budget. Reserve the worst JSON escaping for
    // metadata, plus space for each card's future schedule and section ordinals.
    private fun SQLiteDatabase.checkCatalogueSize() {
        for (role in listOf("learned","translation")) {
            val tags = rows("SELECT DISTINCT $role FROM families").map { it[0] }
            require(tags.distinctBy(::languageIdentity).size == tags.size) { "invalidLanguage" }
        }
        val query = """
            SELECT (SELECT coalesce(sum(262144 + 6 * length(CAST(id||name||learned||translation||coalesce(mapping,'{}') AS BLOB))),0) FROM families)
                 + (SELECT coalesce(sum(1280 + 6 * length(CAST(source||name AS BLOB))),0) FROM sections)
                 + (SELECT coalesce(sum(448 + CASE WHEN substr(source,1,2)='t:' THEN 0 ELSE 6 * length(CAST(source AS BLOB)) END),0) FROM cards)
                 + (SELECT 8 * count(*) FROM memberships)
        """.trimIndent()
        require(rows(query).single()[0].toLong() <= 224L * 1024 * 1024) { "limit" }
        val oversized = listOf(
            "families" to "length(CAST(name||coalesce(mapping,'{}') AS BLOB))",
            "sections" to "length(CAST(source||name AS BLOB))",
            "cards" to "CASE WHEN substr(source,1,2)='t:' THEN 0 ELSE length(CAST(source AS BLOB)) END"
        ).any { (table,size) -> rows("SELECT 1 FROM $table WHERE $size > 262144 LIMIT 1").isNotEmpty() }
        require(!oversized) { "limit" }
    }

    private fun SQLiteDatabase.rebase(family: String, learned: String): Pair<String,Set<String>>? {
        val old = rows("SELECT learned FROM families WHERE id=?",family).single()[0]
        if (old == learned) return null
        val clock = Prefs.clock(Backup.scopeDeck(learned))
        val delta = clock - Prefs.clock(Backup.scopeDeck(old))
        for ((id,json) in rows("SELECT card,value FROM progress JOIN cards ON card=id WHERE family=?",family)) {
            val p = Backup.decode(org.json.JSONObject(json))
            if (p.showAt > 0) run("UPDATE progress SET value=? WHERE card=?",Backup.encode(
                p.copy(showAt=(p.showAt+delta).coerceIn(0,Backup.FULL_CLOCK_MAX + Backup.clockOffset(clock)))).toString(),id)
        }
        return old to rows("SELECT id FROM cards WHERE family=?",family).map { it[0] }.toSet()
    }

    fun rename(family: String, name: String, expected: Long) = change(expected) {
        val old = requireNotNull(rows("SELECT name FROM families WHERE id=?", family).firstOrNull()) { "missingFamily" }[0]
        run("UPDATE families SET name=? WHERE id=?", name, family)
        // The only section of a deck, when it has the name of the deck as that of a list has, follows
        // a new name. One of several would take the name of another for good.
        run("UPDATE sections SET name=? WHERE family=? AND name=? AND (SELECT count(*) FROM sections WHERE family=?)=1", name, family, old, family)
        checkCatalogueSize()
    }

    // The words of a deck in its order.
    fun words(family: String) = readableDatabase.rows("SELECT id,word,meaning FROM cards WHERE family=? ORDER BY rowid", family)
        .map { DeckWord(it[0], it[1], it[2]) }

    // Corrects, adds and removes words of a deck, all or none, and gives how many were added. A
    // corrected card keeps its id, and by it the progress, the star and the sections; a removed one
    // takes all of its own along. Refused with "staleRevision", "emptyWord", "lastWord" or "limit".
    fun revise(family: String, edits: DeckEdits, expected: Long, newId: () -> String = { UUID.randomUUID().toString() }): Int {
        var added = 0
        // The notes change only if the library does.
        ImportNotes(context).use { kept -> kept.write { notes -> change(expected) {
            val learned = requireNotNull(rows("SELECT learned FROM families WHERE id=?", family).firstOrNull()) { "staleRevision" }[0]
            val changed = edits.changed.associateBy { it.id }
            val touched = (changed.keys + edits.removed).map { id ->
                requireNotNull(rows("SELECT rowid,id,source,word,meaning FROM cards WHERE id=? AND family=?", id, family).firstOrNull()) { "staleRevision" }
            }.sortedBy { it[0].toLong() }
            var written = false
            for ((_, id, source, word, meaning) in touched) {
                if (id in edits.removed) {
                    run("DELETE FROM cards WHERE id=?", id)
                    notes.remove(family, source)
                    written = true
                    continue
                }
                val edit = changed.getValue(id)
                val texts = listOf(edit.word?.let { DeckEdits.typedWord(it) } ?: word, edit.meaning?.let { DeckEdits.typedMeaning(it) } ?: meaning)
                require(texts.none(String::isEmpty)) { "emptyWord" }
                if (texts == listOf(word, meaning)) continue
                checkFields(texts)
                // A card known by its whole text would be another one in a backup, which rebuilds that text.
                val own = if (source.startsWith("t:")) "g:" + newId() else source
                run("UPDATE cards SET source=?,word=?,meaning=? WHERE id=?", own, texts[0], texts[1], id)
                if (own != source) notes.move(family, source, own)
                written = true
            }
            if (edits.added.isNotEmpty()) {
                // The end of the deck is the end of its last section.
                val section = rows("SELECT id FROM sections WHERE family=? ORDER BY rowid DESC LIMIT 1", family).single()[0]
                val known = words(family).map { SchoolList.Row(it.word, emptyList(), "", "", "", "") }
                for (row in SchoolList.merge(known, edits.added, learned).drop(known.size)) {
                    val fields = listOf(row.word, row.meanings.joinToString("; "), row.example, row.exampleTr, row.note)
                    checkFields(fields)
                    val id = "I:" + newId()
                    run("INSERT INTO cards(id,family,source,word,meaning,example,gloss,note) VALUES(?,?,?,?,?,?,?,?)",
                        id, family, "g:" + newId(), *fields.toTypedArray())
                    run("INSERT INTO memberships(card,section) VALUES(?,?)", id, section)
                    added++
                }
            }
            if (!written && added == 0) return@change
            val size = size(family)
            require(size > 0) { "lastWord" }
            require(size <= 50000 || added == 0) { "limit" }
            run("DELETE FROM sections WHERE family=? AND NOT EXISTS (SELECT 1 FROM memberships WHERE section=sections.id)", family)
            checkTextSize()
            checkCatalogueSize()
        } } }
        return added
    }
    private fun checkFields(fields: List<String>) =
        require(fields.all { it.toByteArray().size <= MAX_CLEAN_FIELD_BYTES }) { "limit" }

    private fun SQLiteDatabase.residentPair(requested: LanguagePair): LanguagePair {
        fun spelling(role: String, value: String): String {
            val id = languageIdentity(value)
            return rows("SELECT DISTINCT $role FROM families").firstOrNull { languageIdentity(it[0]) == id }?.first() ?: id
        }
        return LanguagePair(spelling("learned",requested.learned),spelling("translation",requested.translation))
    }

    fun correct(family: String, learned: String, translation: String, expected: Long, impact: Triple<Int,Int,Int>? = null) {
        var moved: Pair<String,Set<String>>? = null
        change(expected) {
            require(rows("SELECT id FROM families WHERE id=?", family).isNotEmpty()) { "missingFamily" }
            checkImpact(family,expected,impact)
            val pair = residentPair(LanguagePair(inputLanguageTag(learned),inputLanguageTag(translation)))
            moved = rebase(family,pair.learned)
            run("UPDATE families SET learned=?,translation=? WHERE id=?", pair.learned, pair.translation, family)
            checkCatalogueSize()
        }
        moved?.let { (old,ids) -> Prefs.clearMovedCursor(old,ids) }
    }
    fun delete(family: String, expected: Long, impact: Triple<Int,Int,Int>? = null) {
        change(expected) {
            checkImpact(family,expected,impact)
            run("DELETE FROM families WHERE id=?", family)
        }
        ImportNotes(context).use { it.forget(family) }
    }

    private fun checkImpact(family: String, expected: Long, shown: Triple<Int,Int,Int>?) {
        if (shown != null) require(affected(family,expected) == shown) { "staleRevision" }
    }
    fun clearProgress(learned: String) = change(null) {
        run("DELETE FROM progress WHERE card IN (SELECT c.id FROM cards c JOIN families f ON f.id=c.family WHERE f.learned=?)", learned)
    }
    // Whether the progress of a card, of any language, is such.
    fun studied(begun: (Progress) -> Boolean): Boolean = readableDatabase.rawQuery("SELECT value FROM progress", null).use { c ->
        generateSequence { if (c.moveToNext()) c.getString(0) else null }.any { begun(Backup.decode(JSONObject(it))) }
    }
    fun update(card: String, before: Progress, after: Progress): Progress? {
        var result: Progress? = null
        change(null) {
            val row = rows("SELECT p.value FROM cards c LEFT JOIN progress p ON p.card=c.id WHERE c.id=?", card).firstOrNull()
            if (row != null) {
                val saved = row[0].takeIf { it.isNotEmpty() }?.let { Backup.decode(org.json.JSONObject(it)) } ?: Progress()
                // A scheduler update owns the review fields; the star has a separate writer.
                val schedule = if (before.copy(fav = after.fav) == after) saved else after
                result = schedule.copy(fav = if (before.fav == after.fav) saved.fav else after.fav)
                run("INSERT OR REPLACE INTO progress(card,value) VALUES(?,?)",card,Backup.encode(requireNotNull(result)).toString())
            }
        }
        return result
    }
    fun initializeSelection(learned: String, translation: String, initial: String): String {
        change(null) { run("INSERT OR IGNORE INTO selections(learned,translation,value) VALUES(?,?,?)", learned, translation, initial) }
        return requireNotNull(selection(learned, translation))
    }
    fun select(learned: String, translation: String, value: String) = change(null) {
        run("INSERT OR REPLACE INTO selections(learned,translation,value) VALUES(?,?,?)", learned, translation, value)
    }
    fun selection(learned: String, translation: String) = readableDatabase.rows(
        "SELECT value FROM selections WHERE learned=? AND translation=?", learned, translation
    ).firstOrNull()?.first()
    fun report(card: String): ImportReport? {
        val (source, deck, family) = readableDatabase.rows("SELECT c.source,f.name,f.id FROM cards c JOIN families f ON f.id=c.family WHERE c.id=?", card)
            .firstOrNull() ?: return null
        return ImportNotes(context).use { ImportReport(source, deck, it.origin(family), it.note(family, source)) }
    }

    companion object {
        fun sourceKey(c: AnkiCard, fields: List<String> = listOf(c.word,c.meaning,c.example.orEmpty(),c.exampleTranslation.orEmpty(),c.note.orEmpty())) =
            c.guid?.let { "g:"+it } ?: c.noteId?.let { "n:"+it } ?: "t:"+JSONArray(fields).toString()

        fun digest(text: String): String = java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    fun mapping(family: String): String? = readableDatabase.rows(
        "SELECT mapping FROM families WHERE id=?",family).firstOrNull()?.first()?.takeIf { it.isNotEmpty() }

    // Seeded families can predate stored field names.
    fun legacy(family: String) = readableDatabase.rows("SELECT name FROM sqlite_master WHERE name='legacyMappings'").isNotEmpty() &&
        readableDatabase.rows("SELECT family FROM legacyMappings WHERE family=?",family).isNotEmpty()

    // How many cards each deck has.
    fun sizes() = readableDatabase.rows("SELECT family,count(*) FROM cards GROUP BY family").associate { it[0] to it[1].toInt() }
    fun size(family: String) = readableDatabase.rows("SELECT count(*) FROM cards WHERE family=?",family).single()[0].toInt()

    fun card(family: String, source: String) = readableDatabase.rows(
        "SELECT id,word,meaning,example,gloss,note FROM cards WHERE family=? AND source=?",family,source).firstOrNull()

    fun memberships(card: String) = readableDatabase.rows(
        "SELECT s.source,s.name FROM memberships m JOIN sections s ON s.id=m.section WHERE m.card=?",card).associate { it[0] to it[1] }

    fun affected(family: String, expected: Long): Triple<Int,Int,Int> {
        require(revision == expected) { "staleRevision" }
        var cards = 0
        var stars = 0
        var studied = 0
        readableDatabase.rawQuery("SELECT p.value FROM cards c LEFT JOIN progress p ON p.card=c.id WHERE c.family=?",arrayOf(family)).use { rows ->
            while (rows.moveToNext()) {
                cards++
                if (rows.isNull(0)) continue
                val p = Backup.decode(org.json.JSONObject(rows.getString(0)))
                if (p.fav) stars++
                if (begun(p)) studied++
            }
        }
        require(revision == expected) { "staleRevision" }
        return Triple(cards,stars,studied)
    }

    private fun begun(p: Progress) = p.seen > 0 || p.phase != 0 || p.state != State.NEW
    // Whether a card has a star or progress.
    fun begun(card: String) = readableDatabase.rows("SELECT value FROM progress WHERE card=?", card).firstOrNull()
        ?.let { Backup.decode(JSONObject(it[0])) }?.let { it.fav || begun(it) } == true

    // The names of the sections of a deck in its order.
    fun sectionNames(family: String) = readableDatabase.rows("SELECT name FROM sections WHERE family=? ORDER BY rowid", family).map { it[0] }

    fun sectionIds(family: String) = readableDatabase.rows("SELECT id FROM sections WHERE family=?", family)
        .map { it[0] }.toSet()

    fun families() = readableDatabase.rows("SELECT id,name,learned,translation FROM families ORDER BY rowid")
        .map { ImportFamily(it[0], it[1], it[2], it[3]) }

    fun pairs() = readableDatabase.rows("SELECT DISTINCT learned,translation FROM families ORDER BY learned,translation").map { LanguagePair(it[0],it[1]) }
    fun sections(learned: String, translation: String) = readableDatabase.rows(
        "SELECT s.id,f.name,s.name,f.id FROM sections s JOIN families f ON f.id=s.family " +
                "WHERE learned=? AND translation=? ORDER BY f.rowid,s.rowid", learned, translation
    ).map { LibrarySection(it[0],it[1],it[2],it[3]) }
    fun cards(learned: String) = readableDatabase.rows("SELECT " +
                "c.id,translation,word,meaning,example,gloss,note,coalesce(value,''),coalesce(group_concat(m.section),'' " +
                "),c.family FROM cards c JOIN families f ON f.id=c.family LEFT JOIN progress p ON p.card=c.id LEFT JOIN " +
                "memberships m ON m.card=c.id WHERE learned=? GROUP BY c.id ORDER BY f.rowid,c.rowid", learned).map { r ->
        LibraryCard(r[0],r[1],r[2],r[3],r[4],r[5],r[6],r[7].takeIf(String::isNotEmpty)?.let { Backup.decode(org.json.JSONObject(it)) },
            r[8].split(',').filter(String::isNotEmpty).toSet(), r[9])
    }
}

// Compares converted cards one at a time with the family they update: whether
// the fields still teach the same direction, and which cards are new, changed
// or unchanged. Without a library every card is new.
internal class ImportComparison(private val library: ImportLibrary?, private val family: String, next: String) {
    private val known = library?.mapping(family)?.let { JSONObject(it) }
    private val selections = JSONObject(next)
    private val legacy = library?.legacy(family) == true
    private val size = library?.size(family) ?: 0
    private val ambiguous = HashMap<String, Boolean>()
    private val otherWord = HashSet<String>()
    private val needsEvidence = HashSet<String>()
    // The types whose word and meaning fields kept their names.
    private val keptNames = HashSet<String>()
    // Set once both columns of the file read as the languages of the family (sameLanguages below).
    var sameLanguages = false
    // Per note type: the cards that keep a side in its place, those with both sides changed and, for
    // a word field of another name or a number, how many more cards keep their word than change it.
    private class Sides(var kept: Int = 0, var lost: Int = 0, var words: Int = 0)
    private val sides = HashMap<String, Sides>()
    // The types with a stored card.
    private val met = HashSet<String>()
    private var swapped = false
    private var reversedCard = false
    // Per source digest: null when the family lacks it, else whether it is unchanged so far.
    private val keys = HashMap<String, Boolean?>()

    fun add(card: AnkiCard) {
        val type = card.notetypeId
        val weak = ambiguous.getOrPut(type) {
            val old = known?.optJSONArray(type)
            val incoming = selections.optJSONArray(type)
            if (old != null && incoming != null && old.optString(0) != old.optString(1) &&
                old.optString(0) == incoming.optString(1) && old.optString(1) == incoming.optString(0)) swapped = true
            // A field without a name of its own shows nothing: a text file numbers its columns.
            fun numbered(i: Int) = incoming!!.isNull(i) || incoming.getString(i).all { it in '0'..'9' }
            if (old == null || incoming == null || old.optString(0) != incoming.optString(0) || numbered(0)) otherWord += type
            if (old != null && incoming != null && !legacy && old.optString(0) != old.optString(1) &&
                (0..1).all { !old.isNull(it) && !incoming.isNull(it) && old.getString(it).isNotEmpty() && old.getString(it) == incoming.getString(it) }) keptNames += type
            (old == null || incoming == null || old.optString(0) == old.optString(1) ||
                old.optString(0) != incoming.optString(0) || old.optString(1) != incoming.optString(1) || numbered(0) || numbered(1)).also {
                // A new identity cannot show that a renamed mapping of an existing
                // type still teaches the old direction.
                if (it && (legacy || (known?.has(type) ?: (size > 0)))) needsEvidence += type
            }
        }
        val fields = listOf(card.word, card.meaning, card.example.orEmpty(), card.exampleTranslation.orEmpty(), card.note.orEmpty())
        val source = ImportLibrary.sourceKey(card, fields)
        val row = library?.card(family, source)
        val before = row?.drop(1)
        if (before != null) {
            met += type
            // An earlier version stored some texts otherwise: without their formatting, a table
            // without its dots or a plural with the quote of its deck. One equal side is enough to see
            // that the sides were not exchanged.
            // An author may write a card anew: the cards that keep a side outvote those.
            val (stored, meaning) = before.map(AnkiMarkup::plain)
            val word = AnkiReader.umlautPlural(stored)
            val incoming = AnkiMarkup.plain(card.meaning)
            // The author may exchange the texts under names that stay.
            if (word != meaning && word == AnkiReader.umlautPlural(incoming) && meaning == card.word) reversedCard = true
            else if (weak) {
                val s = sides.getOrPut(type) { Sides() }
                if (word != card.word && meaning != incoming) s.lost++ else if (word != meaning) s.kept++
                // Under another name, or a mere number, the word may be that of another language:
                // the cards tell.
                if (word != meaning && type in otherWord) s.words += if (word == card.word) 1 else -1
            }
        }
        val key = ImportLibrary.digest(source)
        if (row == null) { keys.putIfAbsent(key, null); return }
        val state = keys[key]
        if (state == false) return
        val sections = library?.memberships(row[0]).orEmpty()
        keys[key] = (state == true || before == fields) && card.sections.all { sections[it.id] == it.name }
    }

    // New cards alone show nothing of the direction, their languages do. They are read off the whole
    // file, so they speak for its only note type, and under the names it had.
    private fun vouched(type: String) = sameLanguages && ambiguous.size == 1 && type in keptNames && type !in met

    val change get() = when {
        swapped || reversedCard -> MappingChange.REVERSED
        needsEvidence.any { (sides[it]?.kept ?: 0) == 0 && !vouched(it) } || sides.values.any { it.lost > it.kept || it.words < 0 } -> MappingChange.UNCERTAIN
        else -> MappingChange.SAME
    }
    // New, changed and kept cards; a different direction starts a new family.
    val changes: Triple<Int, Int, Int> get() {
        if (change != MappingChange.SAME) return Triple(keys.size, 0, 0)
        val matched = keys.values.count { it != null }
        return Triple(keys.size - matched, matched - unchanged, size - matched)
    }
    val unchanged get() = if (change != MappingChange.SAME) 0 else keys.values.count { it == true }
}

// A named HTML reference can decode to two Unicode scalars.
internal const val MAX_CLEAN_FIELD_BYTES = 2 * 65536
private val tag = Regex("(?:[A-Za-z]{2,3}|[A-Za-z]{5,8})(?:-[A-Za-z]{4})?(?:-(?:[A-Za-z]{2}|[0-9]{3}))?(?:-(?:[A-Za-z0-9]{5,8}|[0-9][A-Za-z0-9]{3}))*(?:-[0-9A-WY-Za-wy-z](?:-[A-Za-z0-9]{2,8})+)*(?:-[Xx](?:-[A-Za-z0-9]{1,8})+)?|[Xx](?:-[A-Za-z0-9]{1,8})+")

// What the languages of the two columns read as. A column not recognised vouches for nothing, nor do two
// columns of one language: exchanged, they read the same.
internal fun sameLanguages(guess: AnkiLanguages.Languages, family: ImportFamily): Boolean {
    fun primary(tag: String) = languageIdentity(tag).substringBefore('-')
    return primary(family.learned) != primary(family.translation) &&
        listOf(guess.learned.tag to family.learned, guess.translation.tag to family.translation).all { (read, own) ->
            read != null && primary(read) == primary(own)
        }
}

internal fun languageIdentity(tag: String): String {
    val primary = tag.substringBefore('-')
    val current = when (primary) { "iw" -> "he"; "ji" -> "yi"; "in" -> "id"; "mo" -> "ro"; else -> primary }
    return current + tag.removePrefix(primary)
}

// Backups may contain a tag accepted by an earlier build. Tighten only new input.
internal fun inputLanguageTag(value: String): String {
    val normalized = nativeLanguageTag(value)
    val seen = mutableSetOf<String>()
    var inExtension = false
    for (part in normalized.split('-').drop(if (normalized.startsWith("x-")) 0 else 1)) {
        if (part == "x") break
        if (part.length == 1) inExtension = true
        if (part.length == 1 || (!inExtension && (part.length >= 5 || part.length == 4 && part[0].isDigit()))) {
            require(seen.add(part)) { "invalidLanguage" }
        }
    }
    return normalized
}

internal fun nativeLanguageTag(value: String): String {
    require(value.length <= 255 && tag.matches(value)) { "invalidLanguage" }
    var extension = false
    return value.lowercase(java.util.Locale.ROOT).split('-').mapIndexed { i, part ->
        if (part.length == 1) extension = true
        when {
            i == 0 || extension -> part
            part.length == 4 && part.all { it in 'a'..'z' } -> part.replaceFirstChar { it.uppercaseChar() }
            part.length == 2 -> part.uppercase(java.util.Locale.ROOT)
            else -> part
        }
    }.joinToString("-")
}
