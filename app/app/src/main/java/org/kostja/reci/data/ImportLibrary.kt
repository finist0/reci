package org.kostja.reci.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import java.io.Closeable
import java.util.UUID

internal enum class MappingChange { SAME, REVERSED, UNCERTAIN }

internal data class ImportFamily(val id: String, val name: String, val learned: String, val translation: String)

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
               family: String = UUID.randomUUID().toString(), expected: Long = revision, confirmedPair: Boolean = false, mapping: String? = null, job: String? = null, impact: Triple<Int,Int,Int>? = null): String {
        val requested = LanguagePair(inputLanguageTag(learned),inputLanguageTag(translation))
        require(preview.cards.size in 1..50000) { "limit" }
        var moved: Pair<String,Set<String>>? = null
        change(expected,job) {
            val pair = residentPair(requested)
            checkImpact(family,expected,impact)
            run("INSERT OR IGNORE INTO families(id,name,learned,translation) VALUES(?,?,?,?)", family, name, pair.learned, pair.translation)
            if (mapping != null) {
                require(mappingChange(family,preview,mapping) == MappingChange.SAME) { "reversedMapping" }
                val prior = this@ImportLibrary.mapping(family)
                val history = org.json.JSONObject(prior ?: mapping)
                val confirmed = org.json.JSONObject(mapping)
                for (type in preview.cards.map { it.notetypeId }.distinct()) {
                    confirmed.optJSONArray(type)?.let { history.put(type,it) }
                }
                val merged = history.toString()
                run("UPDATE families SET mapping=? WHERE id=? AND mapping IS NOT ?",merged,family,merged)
            }
            if (confirmedPair) moved = rebase(family,pair.learned)
            if (confirmedPair) run("UPDATE families SET name=?,learned=?,translation=? WHERE id=? AND (name,learned,translation) != (?,?,?)", name, pair.learned, pair.translation, family,name,pair.learned,pair.translation)
            require(rows("SELECT learned,translation FROM families WHERE id=?", family).single() == listOf(pair.learned, pair.translation)) { "pairMismatch" }
            val seen = HashMap<String, List<String>>()
            val sections = HashMap<String, String>()
            for (c in preview.cards) {
                val fields = listOf(c.word, c.meaning, c.example.orEmpty(), c.exampleTranslation.orEmpty(), c.note.orEmpty())
                require(fields.all { it.toByteArray().size <= MAX_CLEAN_FIELD_BYTES }) { "limit" }
                val source = sourceKey(c,fields)
                val old = seen.put(source, fields)
                require(old == null || old == fields) { "conflictingNotes" }
                val id = rows("SELECT id FROM cards WHERE family=? AND source=?", family, source).firstOrNull()?.first()
                    ?: "I:"+UUID.randomUUID()
                if (old == null) {
                    run("INSERT OR IGNORE INTO cards(id,family,source,word,meaning,example,gloss,note) VALUES(?,?,?,?,?,?,?,?)",
                        id, family, source, *fields.toTypedArray())
                    run("UPDATE cards SET word=?,meaning=?,example=?,gloss=?,note=? WHERE id=? AND (word,meaning,example,gloss,note) != (?,?,?,?,?)", *fields.toTypedArray(), id,*fields.toTypedArray())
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
            val totals = rows("SELECT count(*),sum(length(CAST(word||meaning||example||gloss||note AS BLOB))) FROM cards").single()
            require(totals[0].toLong() <= 250000 && totals[1].toLong() <= 256L * 1024 * 1024) { "limit" }
            checkCatalogueSize()
        }
        moved?.let { (old,ids) -> Prefs.clearMovedCursor(old,ids) }
        return family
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
        require(rows("SELECT id FROM families WHERE id=?", family).isNotEmpty()) { "missingFamily" }
        run("UPDATE families SET name=? WHERE id=?", name, family)
        checkCatalogueSize()
    }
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
    fun delete(family: String, expected: Long, impact: Triple<Int,Int,Int>? = null) = change(expected) {
        checkImpact(family,expected,impact)
        run("DELETE FROM families WHERE id=?", family)
    }

    private fun checkImpact(family: String, expected: Long, shown: Triple<Int,Int,Int>?) {
        if (shown != null) require(affected(family,expected) == shown) { "staleRevision" }
    }
    fun clearProgress(learned: String) = change(null) {
        run("DELETE FROM progress WHERE card IN (SELECT c.id FROM cards c JOIN families f ON f.id=c.family WHERE f.learned=?)", learned)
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
    companion object {
        fun reversed(previous: String?, next: String): Boolean {
            if (previous == null) return false
            val old = org.json.JSONObject(previous)
            val confirmed = org.json.JSONObject(next)
            return old.keys().asSequence().any { key ->
                val a = old.optJSONArray(key)
                val b = confirmed.optJSONArray(key)
                a != null && b != null && a.optString(0) != a.optString(1) &&
                    a.optString(0) == b.optString(1) && a.optString(1) == b.optString(0)
            }
        }

        fun sourceKey(c: AnkiCard, fields: List<String> = listOf(c.word,c.meaning,c.example.orEmpty(),c.exampleTranslation.orEmpty(),c.note.orEmpty())) =
            c.guid?.let { "g:"+it } ?: c.noteId?.let { "n:"+it } ?: "t:"+JSONArray(fields).toString()
    }

    fun mappingChange(family: String, preview: AnkiPreview, next: String): MappingChange {
        val previous = mapping(family)
        val incomingTypes = preview.cards.map { it.notetypeId }.distinct()
        val selections = org.json.JSONObject(next)
        val active = org.json.JSONObject()
        incomingTypes.forEach { type -> selections.optJSONArray(type)?.let { active.put(type,it) } }
        if (reversed(previous,active.toString())) return MappingChange.REVERSED
        val known = previous?.let { org.json.JSONObject(it) }
        val confirmed = active
        val ambiguous = incomingTypes.filter { id ->
            val old = known?.optJSONArray(id)
            val incoming = confirmed.optJSONArray(id)
            old == null || incoming == null || old.optString(0) == old.optString(1) ||
                old.optString(0) != incoming.optString(0) ||
                old.optString(1) != incoming.optString(1)
        }.toSet()
        val untracked = preview.cards.filter { it.notetypeId in ambiguous }
        if (untracked.isEmpty()) return MappingChange.SAME
        // Seeded families can predate stored field names. Compare matching source notes.
        val original = contents(family)
        // New identities cannot establish that a renamed mapping of an existing
        // type still teaches the old direction. Keep that history in its family.
        val legacy = readableDatabase.rows("SELECT name FROM sqlite_master WHERE name='legacyMappings'").isNotEmpty() &&
            readableDatabase.rows("SELECT family FROM legacyMappings WHERE family=?",family).isNotEmpty()
        val needsEvidence = ambiguous.filter { legacy || (known?.has(it) ?: original.isNotEmpty()) }.toMutableSet()
        var change = MappingChange.SAME
        for (card in untracked) {
            val fields = original[sourceKey(card)]?.first ?: continue
            if (fields[0] != fields[1]) needsEvidence.remove(card.notetypeId)
            if (fields[0] != fields[1] && fields[0] == card.meaning && fields[1] == card.word) return MappingChange.REVERSED
            if (fields[0] != card.word || fields[1] != card.meaning) change = MappingChange.UNCERTAIN
        }
        return if (needsEvidence.isEmpty()) change else MappingChange.UNCERTAIN
    }

    fun mapping(family: String): String? = readableDatabase.rows(
        "SELECT mapping FROM families WHERE id=?",family).firstOrNull()?.first()?.takeIf { it.isNotEmpty() }

    fun contents(family: String): Map<String,Pair<List<String>,Map<String,String>>> {
        val memberships = readableDatabase.rows("SELECT m.card,s.source,s.name FROM memberships m JOIN sections s ON s.id=m.section WHERE s.family=?",family)
            .groupBy({ it[0] },{ it[1] to it[2] })
        return readableDatabase.rows("SELECT id,source,word,meaning,example,gloss,note FROM cards WHERE family=?",family)
            .associate { it[1] to (it.drop(2) to memberships[it[0]].orEmpty().toMap()) }
    }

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
                if (p.seen > 0 || p.phase != 0 || p.state != State.NEW) studied++
            }
        }
        require(revision == expected) { "staleRevision" }
        return Triple(cards,stars,studied)
    }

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
                ") FROM cards c JOIN families f ON f.id=c.family LEFT JOIN progress p ON p.card=c.id LEFT JOIN " +
                "memberships m ON m.card=c.id WHERE learned=? GROUP BY c.id ORDER BY f.rowid,c.rowid", learned).map { r ->
        LibraryCard(r[0],r[1],r[2],r[3],r[4],r[5],r[6],r[7].takeIf(String::isNotEmpty)?.let { Backup.decode(org.json.JSONObject(it)) },
            r[8].split(',').filter(String::isNotEmpty).toSet())
    }
}

// A named HTML reference can decode to two Unicode scalars.
internal const val MAX_CLEAN_FIELD_BYTES = 2 * 65536
private val tag = Regex("(?:[A-Za-z]{2,3}|[A-Za-z]{5,8})(?:-[A-Za-z]{4})?(?:-(?:[A-Za-z]{2}|[0-9]{3}))?(?:-(?:[A-Za-z0-9]{5,8}|[0-9][A-Za-z0-9]{3}))*(?:-[0-9A-WY-Za-wy-z](?:-[A-Za-z0-9]{2,8})+)*(?:-[Xx](?:-[A-Za-z0-9]{1,8})+)?|[Xx](?:-[A-Za-z0-9]{1,8})+")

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
