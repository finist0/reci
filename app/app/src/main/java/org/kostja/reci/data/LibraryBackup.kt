package org.kostja.reci.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal object LibraryBackup {
    const val limit = 384 * 1024 * 1024
    private val tag = Regex("[A-Za-z]{1,8}(?:-[A-Za-z0-9]{1,8})*")
    private val columns = linkedMapOf("families" to "id,name,learned,translation,mapping",
        "sections" to "id,family,source,name","cards" to "id,family,source,word,meaning,example,gloss,note",
        "memberships" to "card,section","progress" to "card,value","selections" to "learned,translation,value")

    class Parts(private val zip: ZipFile, private val index: Map<String,List<Pair<Int,Int>>>) : java.io.Closeable {
        val count = index["cards"].orEmpty().sumOf { it.second }
        fun visit(name: String, block: (List<String>) -> Unit) {
            for ((n,count) in index[name].orEmpty()) {
                val rows = JSONArray(zip.content("part-$n.json",8*1024*1024))
                require(rows.length() == count)
                for (k in 0 until count) block(rows.getJSONArray(k).strings())
            }
        }
        override fun close() = zip.close()
    }
    data class Image(val library: Parts?, val scopes: Map<String,JSONObject>, val route: JSONObject? = null) : java.io.Closeable {
        val count get() = library?.count ?: scopes.values.sumOf { it.getJSONObject("progress").length() }
        override fun close() { library?.close() }
    }
    private fun SQLiteDatabase.rows(query: String, visit: (List<String>) -> Unit) =
        rawQuery(query,null).use { c -> while (c.moveToNext()) visit(List(c.columnCount) { c.getString(it).orEmpty() }) }
    private fun SQLiteDatabase.has(name: String) = rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",arrayOf(name)).use { it.moveToFirst() }
    private fun SQLiteDatabase.transaction(block: () -> Unit) {
        beginTransaction()
        try { block(); setTransactionSuccessful() } finally { endTransaction() }
    }

    fun export(ctx: Context, stream: OutputStream) {
        fun write(db: SQLiteDatabase?, languages: List<String>) {
            ZipOutputStream(stream).use { zip ->
                var expanded = 0L
                var entries = 0
                fun put(name: String, value: Any) {
                    val bytes = value.toString().toByteArray()
                    expanded += bytes.size + 128
                    require(++entries <= 10000 && expanded <= limit)
                    require(!name.startsWith("part-") || bytes.size <= 8*1024*1024)
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
                put("manifest.json",JSONObject().put("app","reci-library").put("format",2).put("languages",JSONArray(languages)).put("route",Prefs.backupRoute()))
                val chunks = JSONArray()
                for ((name,fields) in columns) {
                    var list = JSONArray()
                    var chars = 0
                    fun flush() {
                        if (list.length() == 0) return
                        val n = chunks.length()
                        put("part-$n.json",list)
                        chunks.put(JSONArray(listOf(name,list.length())))
                        list = JSONArray()
                        chars = 0
                    }
                    val projection = if (name == "families" && db?.has("legacyMappings") == true)
                        "id,name,learned,translation,coalesce(mapping,'{}'),CASE WHEN mapping IS NULL OR id IN (SELECT family FROM legacyMappings) THEN '1' ELSE '0' END"
                    else if (name == "families")
                        "id,name,learned,translation,coalesce(mapping,'{}'),CASE WHEN mapping IS NULL THEN '1' ELSE '0' END" else fields
                    if (db != null) db.rows("SELECT $projection FROM $name ORDER BY rowid") { row ->
                        val values = if (name == "selections") {
                            val valid = db.rawQuery("SELECT s.id FROM sections s JOIN families f ON f.id=s.family WHERE learned=? AND translation=?",
                                arrayOf(row[0],row[1])).use { c -> buildSet<String> { while (c.moveToNext()) add(c.getString(0)) } }
                            val saved = JSONArray(row[2]).strings()
                            val kept = saved.filter { !it.startsWith("S:") || it in valid }
                            // An expired course falls back to the language defaults.
                            // An explicitly empty course stays empty.
                            if (saved.isNotEmpty() && kept.isEmpty()) return@rows
                            row.take(2) + JSONArray(kept).toString()
                        } else row
                        val length = values.sumOf { it.length }
                        if (list.length() >= 512 || chars + length > 262144) flush()
                        list.put(JSONArray(values))
                        chars += length
                    }
                    flush()
                }
                put("library.json",JSONObject().put("chunks",chunks))
                languages.forEachIndexed { n,language -> put("scope-$n.json",Backup.projection(ctx,language)) }
            }
        }
        val builtins = Decks.all.map { it.target }
        if (!ctx.getDatabasePath("import-library.db").exists()) { write(null,builtins.distinct()); return }
        ImportLibrary(ctx).use { library ->
            val db = library.readableDatabase
            db.transaction { write(db,(builtins + library.pairs().map { it.learned }).distinct()) }
        }
    }

    fun compatible(input: InputStream, language: String): Image {
        require(Decks.all.any { it.target == language })
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(65536)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(out.size().toLong()+n <= limit)
            out.write(buffer,0,n)
        }
        return Image(null,mapOf(language to JSONObject(out.toString("UTF-8")))).also(::validate)
    }

    fun read(ctx: Context, input: InputStream): Image {
        val temp = File.createTempFile("restore-", ".recibackup",ctx.cacheDir)
        try {
            temp.outputStream().use { output ->
                val buffer = ByteArray(65536)
                var size = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    size += n; require(size <= limit)
                    output.write(buffer,0,n)
                }
            }
            val zip = ZipFile(temp)
            try {
                val entries = zip.entries().asSequence().toList()
                require(entries.size in 3..10000 && entries.map { it.name }.distinct().size == entries.size)
                require(entries.all { it.size in 0..limit.toLong() } && entries.sumOf { it.size } <= limit)
                fun json(name: String, cap: Int = limit) = JSONObject(zip.content(name,cap))
                val manifest = json("manifest.json",1024*1024)
                require(manifest.getString("app") == "reci-library" && manifest.getInt("format") == 2)
                val langs = manifest.getJSONArray("languages").strings()
                require(langs.isNotEmpty() && langs.distinct().size == langs.size && langs.all { it.length <= 255 && tag.matches(it) })
                val scopes = langs.mapIndexed { n,l -> l to json("scope-$n.json") }.toMap()
                val chunks = json("library.json",1024*1024).getJSONArray("chunks")
                require(entries.size == langs.size + 2 + chunks.length())
                val index = mutableMapOf<String,MutableList<Pair<Int,Int>>>()
                for (n in 0 until chunks.length()) {
                    val part = chunks.getJSONArray(n)
                    val name = part.getString(0)
                    val count = part.getInt(1)
                    require(part.length() == 2 && name in columns && count in 1..512)
                    index.getOrPut(name) { mutableListOf() }.add(n to count)
                }
                return Image(Parts(zip,index),scopes,manifest.optJSONObject("route")).also(::validate)
            } catch (error: Throwable) {
                zip.close()
                throw error
            }
        } finally { temp.delete() }
    }

    private fun validate(image: Image) {
        for ((lang,file) in image.scopes) {
            require(tag.matches(lang) && file.getString("app") == "reci")
            if (file.has("format")) require(file.getInt("format") == 1)
            val prefs = file.optJSONObject("prefs")
            if (prefs != null) {
                for (k in listOf("uiLang","themeMode","searchDir","searchOff"))
                    require(prefs.isNull(k) || prefs.get(k) is String)
                for (k in listOf("latinFirst","showBothScripts","autoSpeak","reviewKnown","useMarks","accentKey","searchKeys","searchInText","searchByMeaning"))
                    require(prefs.isNull(k) || prefs.get(k) is Boolean)
                for (k in listOf("cardMode","activeSize","cardCount","accentMode","theme","wordSize","glassDim","glassBlur","order","shuffleSeed"))
                    require(prefs.isNull(k) || prefs.get(k) is Number)
                require(prefs.optLong("cardCount") in 0..Int.MAX_VALUE.toLong())
                if (!prefs.isNull("categories")) require(prefs.getJSONArray("categories").strings().none { it.startsWith("S:") })
            }
            val rows = file.getJSONObject("progress")
            for (id in rows.keys()) { require(!id.startsWith("I:")); Backup.decode(rows.getJSONObject(id)) }
        }
        image.route?.let { require(tag.matches(it.getString("learned")) && tag.matches(it.getString("translation"))) }
        val tables = image.library ?: return
        val family = HashSet<String>(); val sections = HashMap<String,String>(); val cards = HashMap<String,String>()
        val members = HashSet<String>()
        val pair = HashMap<String,Pair<String,String>>()
        val sources = HashSet<List<String>>()
        val edges = HashSet<Pair<String,String>>()
        val schedules = HashSet<String>()
        val selections = HashSet<Pair<String,String>>()
        var bytes = 0L
        for ((name,fields) in columns) {
            if (name == "cards") require(tables.count <= 250000)
            tables.visit(name) { row ->
                require(row.size == fields.split(',').size + if (name == "families") 1 else 0)
                when (name) {
                    "families" -> {
                        require(row[0].isNotEmpty() && row[1].isNotEmpty() && family.add(row[0]) && row[2] in image.scopes && tag.matches(row[3]) && row[5] in listOf("0","1"))
                        val mapping = JSONObject(row[4])
                        for (type in mapping.keys()) {
                            val names = mapping.getJSONArray(type)
                            require((0 until names.length()).all { names.isNull(it) || names.get(it) is String })
                        }
                        pair[row[0]] = row[2] to row[3]
                    }
                    "sections" -> require(row[0].startsWith("S:") && row[1] in family && sections.put(row[0],row[1]) == null && sources.add(listOf(name,row[1],row[2])))
                    "cards" -> {
                        require(row[0].startsWith("I:") && row[1] in family && cards.put(row[0],row[1]) == null && sources.add(listOf(name,row[1],row[2])) && row[3].isNotEmpty() && row[4].isNotEmpty())
                        for (v in row.drop(3)) { val size = v.toByteArray().size; require(size <= 65536); bytes += size }
                    }
                    "memberships" -> { require(row[0] in cards && cards[row[0]] == sections[row[1]] && edges.add(row[0] to row[1])); members.add(row[0]) }
                    "progress" -> { require(row[0] in cards && schedules.add(row[0])); Backup.decode(JSONObject(row[1])) }
                    "selections" -> { val route = row[0] to row[1]
                        require(tag.matches(row[0]) && tag.matches(row[1]) && selections.add(route))
                        require(JSONArray(row[2]).strings().all { !it.startsWith("S:") || sections[it]?.let(pair::get) == route }) }
                }
            }
        }
        require(members == cards.keys && bytes <= 256L*1024*1024)
    }

    private fun replace(ctx: Context, lang: String, progress: Map<String,Progress>) {
        val store = Backup.scopeDeck(lang).store
        val db = ProgressDb(ctx,if (store == Decks.FIRST) "progress.db" else "progress-$store.db")
        try { db.replaceAll(progress) } finally { db.close() }
    }

    private fun marker(ctx: Context) = File(ctx.filesDir,"library-restore-pending")

    fun interrupted(ctx: Context) = marker(ctx).exists()

    fun recover(ctx: Context, library: ImportLibrary) {
        val db = library.writableDatabase
        if (!db.has("backupUndo")) { marker(ctx).delete(); return }
        db.transaction {
            if (!db.has("backupUndo")) return@transaction
            val records = HashMap<String,MutableMap<String,Progress>>()
            db.rows("SELECT lang,kind,id,value FROM backupUndo ORDER BY rowid") { (lang,kind,id,value) ->
                val deck = Backup.scopeDeck(lang)
                val rows = records.getOrPut(lang) { HashMap() }
                if (kind == "prefs") Prefs.undoScope(deck,JSONObject(value)) else rows[id] = Backup.decode(JSONObject(value))
            }
            for ((lang,rows) in records) replace(ctx,lang,rows)
            db.execSQL("DROP TABLE backupUndo")
        }
        marker(ctx).delete()
    }

    private fun reconcile(db: SQLiteDatabase, lang: String, prefs: JSONObject) {
        val delta = prefs.optInt("cardCount",0).toLong() - Prefs.languageCount(lang)
        db.rawQuery("SELECT card,value FROM progress JOIN cards c ON c.id=card JOIN families f ON f.id=c.family WHERE learned=?",
            arrayOf(lang)).use { cursor ->
            while (cursor.moveToNext()) {
                val p = JSONObject(cursor.getString(1))
                if (p.optInt("showAt") > 0) db.execSQL("UPDATE progress SET value=? WHERE card=?",arrayOf(
                    p.put("showAt",(p.getLong("showAt")+delta).coerceIn(0,Int.MAX_VALUE.toLong())).toString(),cursor.getString(0)))
            }
        }
        val shipped = prefs.optJSONArray("categories")?.strings()?.filterNot { it.startsWith("S:") } ?: return
        for (d in Decks.all.filter { it.target == lang }) {
            db.rawQuery("SELECT value FROM selections WHERE learned=? AND translation=?",arrayOf(lang,d.native)).use { c ->
                if (c.moveToFirst()) {
                    val ids = shipped + JSONArray(c.getString(0)).strings().filter { it.startsWith("S:") }
                    db.execSQL("UPDATE selections SET value=? WHERE learned=? AND translation=?",arrayOf(JSONArray(ids.distinct()).toString(),lang,d.native))
                }
            }
        }
    }

    fun restore(ctx: Context, image: Image, boundary: (String) -> Unit = {}) {
        validate(image)
        ImportLibrary(ctx).use { library ->
            recover(ctx,library)
            val sql = library.writableDatabase
            val langs = image.scopes.keys + if (image.library == null) emptyList() else Decks.all.map { it.target } + library.pairs().map { it.learned }
            sql.transaction {
                sql.execSQL("CREATE TABLE backupUndo(lang TEXT,kind TEXT,id TEXT,value TEXT)")
                for (l in langs) {
                    sql.execSQL("INSERT INTO backupUndo VALUES(?,'prefs','',?)",arrayOf(l,Prefs.previousScope(Backup.scopeDeck(l)).toString()))
                    val rows = Backup.projection(ctx,l).getJSONObject("progress")
                    for (id in rows.keys()) sql.execSQL("INSERT INTO backupUndo VALUES(?,'progress',?,?)",arrayOf(l,id,rows.getJSONObject(id).toString()))
                }
            }
            marker(ctx).outputStream().use { it.fd.sync() }
            boundary("prepared")
            try {
                sql.transaction {
                    check(sql.has("backupUndo"))
                    image.library?.let { tables ->
                        sql.execSQL("DELETE FROM families"); sql.execSQL("DELETE FROM selections")
                        sql.execSQL("CREATE TABLE IF NOT EXISTS legacyMappings(family TEXT PRIMARY KEY REFERENCES families ON DELETE CASCADE)")
                        for ((name,fields) in columns) {
                            val values = fields.split(',').joinToString(",") { "?" }
                            tables.visit(name) { source ->
                                val row = source.toMutableList()
                                if (name == "cards" && row[2].startsWith("t:")) row[2] = "t:"+JSONArray(row.drop(3)).toString()
                                if (name == "families") {
                                    val legacy = row.removeAt(5) == "1"
                                    if (legacy && row[4] != "{}") {
                                        sql.execSQL("INSERT INTO families($fields) VALUES($values)",row.toTypedArray())
                                        sql.execSQL("INSERT INTO legacyMappings VALUES(?)",arrayOf(row[0]))
                                        return@visit
                                    }
                                    if (legacy && row[4] == "{}") {
                                        sql.execSQL("INSERT INTO families(id,name,learned,translation) VALUES(?,?,?,?)",row.take(4).toTypedArray())
                                        return@visit
                                    }
                                }
                                sql.execSQL("INSERT INTO $name($fields) VALUES($values)",row.toTypedArray())
                            }
                        }
                    }
                    boundary("library")
                    for (l in langs) {
                        val file = image.scopes[l]
                        if (image.library == null) file?.optJSONObject("prefs")?.let { reconcile(sql,l,it) }
                        val rows = file?.getJSONObject("progress") ?: JSONObject()
                        replace(ctx,l,rows.keys().asSequence().associateWith { Backup.decode(rows.getJSONObject(it)) })
                        boundary("progress:"+l)
                        val prefs = file?.optJSONObject("prefs") ?: if (image.library == null) Prefs.scopeJson(Backup.scopeDeck(l)) else JSONObject()
                        Prefs.restoreScope(Backup.scopeDeck(l),prefs,file != null,image.library == null && file?.optJSONObject("prefs") != null)
                        boundary("prefs:"+l)
                    }
                    image.route?.let { route ->
                        Prefs.restoreRoute(route,library.pairs().toSet(),langs)
                        boundary("route")
                    }
                    sql.execSQL("UPDATE library SET revision=revision+1")
                    sql.execSQL("DROP TABLE backupUndo")
                }
            } catch (e: Exception) { recover(ctx,library); throw e }
            marker(ctx).delete()
            boundary("committed")
        }
    }
}

private fun JSONArray.strings() = (0 until length()).map { get(it) as String }

private fun ZipFile.content(name: String, cap: Int): String {
    val entry = requireNotNull(getEntry(name))
    require(entry.size in 0..cap.toLong())
    val bytes = ByteArray(entry.size.toInt())
    getInputStream(entry).use { stream ->
        java.io.DataInputStream(stream).readFully(bytes)
        require(stream.read() == -1)
    }
    require(java.util.zip.CRC32().apply { update(bytes) }.value == entry.crc)
    return bytes.decodeToString(throwOnInvalidSequence = true)
}
