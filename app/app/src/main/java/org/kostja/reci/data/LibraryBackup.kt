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
    const val limit = 1792 * 1024 * 1024
    private val tag = Regex("[A-Za-z]{1,8}(?:-[A-Za-z0-9]{1,8})*")
    private val columns = linkedMapOf("families" to "id,name,learned,translation,mapping",
        "sections" to "id,family,source,name","cards" to "id,family,source,word,meaning,example,gloss,note",
        "memberships" to "card,section","progress" to "card,value","selections" to "learned,translation,value")

    class Parts(private val zip: ZipFile, private val index: Map<String,List<Pair<Int,Int>>>) : java.io.Closeable {
        val grouped = index.containsKey("cardSections")
        val count = index["cards"].orEmpty().sumOf { it.second }
        fun visit(name: String, block: (List<String>) -> Unit) {
            if (name == "memberships" && grouped) {
                require(!index.containsKey("memberships"))
                val finished = HashSet<String>()
                val seen = HashSet<Int>()
                var previous: String? = null
                val ids = mutableListOf<String>()
                visit("sections") { ids.add(it.first()) }
                visit("cardSections") { row ->
                    require(row.size == 2)
                    if (previous != row[0]) {
                        require(finished.add(row[0]))
                        previous = row[0]
                        seen.clear()
                    }
                    for (token in row[1].split(' ')) {
                        val ordinal = token.toInt()
                        require(ordinal.toString() == token && ordinal in ids.indices && seen.add(ordinal))
                        block(listOf(row[0],ids[ordinal]))
                    }
                }
            }
            for ((n,count) in index[name].orEmpty()) {
                val rows = JSONArray(zip.content("part-$n.json",8*1024*1024))
                require(rows.length() == count)
                for (k in 0 until count) block(rows.getJSONArray(k).strings())
            }
        }
        fun words(scope: Int, page: Int): JSONObject =
            JSONObject(zip.content("words-$scope-$page.json",8*1024*1024)).also { require(it.length() in 1..512) }

        override fun close() = zip.close()
    }
    data class Image(val library: Parts?, val scopes: Map<String,JSONObject>, val route: JSONObject? = null) : java.io.Closeable {
        val count get() = library?.count ?: scopes.values.sumOf { it.getJSONObject("progress").length() }
        fun visitProgress(tag: String, visit: (String,JSONObject) -> Unit) {
            val file = scopes[tag] ?: return
            fun page(words: JSONObject) {
                for (key in words.keys()) visit(key,words.getJSONObject(key))
            }
            page(file.getJSONObject("progress"))
            if (library != null && file.has("pages")) {
                val index = scopes.keys.indexOf(tag)
                repeat(file.getInt("pages")) { page(library.words(index,it)) }
            }
        }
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
        val dir = File(ctx.cacheDir,"library-restore").apply { mkdirs() }
        val temp = File.createTempFile("export-", ".recibackup",dir)
        try {
            temp.outputStream().use { writeArchive(ctx,it) }
            require(temp.length() <= limit)
            readZip(ZipFile(temp)).close()
            temp.inputStream().use { it.copyTo(stream) }
        } finally { temp.delete() }
    }

    private fun writeArchive(ctx: Context, stream: OutputStream) {
        fun write(db: SQLiteDatabase?, languages: List<String>) {
            ZipOutputStream(stream).use { zip ->
                var expanded = 0L
                var entries = 0
                fun put(name: String, value: Any) {
                    val bytes = value.toString().toByteArray()
                    expanded += bytes.size + 128
                    require(++entries <= 65534 && expanded <= limit)
                    require(bytes.size <= (if (name == "manifest.json") 256 else 8)*1024*1024)
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
                val routes = Decks.all.map { it.target to it.native }.toMutableSet()
                db?.rows("SELECT learned,translation FROM families") { routes.add(it[0] to it[1]) }
                val route = Prefs.backupRoute()
                val translations = route.getJSONObject("translations")
                for (l in translations.keys().asSequence().toList())
                    if ((l to translations.optString(l)) !in routes) translations.remove(l)
                // Old catalogues can have a separate clock for every one-card family.
                val grouped = languages.size > 4096
                val manifest = JSONObject().put("app","reci-library").put("format",2).put("languages",JSONArray(languages)).put("route",route)
                if (grouped) manifest.put("groupedScopes",true)
                put("manifest.json",manifest)
                val chunks = JSONArray()
                val clocks = languages.associateWith { Prefs.clock(Backup.scopeDeck(it)) }
                val positions = clocks.filterValues { Backup.clockOffset(it) > 0 }.keys.associateWith { sortedSetOf<Long>() }
                val privateRetries = "SELECT card,value,learned FROM progress JOIN cards ON cards.id=card JOIN families ON families.id=cards.family ORDER BY progress.rowid"
                if (positions.isNotEmpty()) db?.rows(privateRetries) { row ->
                    positions[row[2]]?.let { values -> JSONObject(row[1]).optLong("showAt").takeIf { it > 0 }?.let(values::add) }
                }
                // A shared rank keeps equal retries tied across both stores.
                val ranks = positions.mapValues { (tag,values) ->
                    visitProgress(ctx,tag) { _,p -> if (p.showAt > 0) values.add(p.showAt) }
                    values.withIndex().associate { it.value to it.index + 1L }
                }
                val offsets = clocks.mapValues { (tag,clock) -> Backup.clockOffset(clock,positions=ranks[tag]?.size ?: 0) }
                val sectionIndex = mutableMapOf<String,Int>()
                for ((name,fields) in columns) {
                    var list = JSONArray()
                    var chars = 0
                    fun flush() {
                        if (list.length() == 0) return
                        val n = chunks.length()
                        put("part-$n.json",list)
                        chunks.put(JSONArray(listOf(if (name == "memberships") "cardSections" else name,list.length())))
                        list = JSONArray()
                        chars = 0
                    }
                    val projection = if (name == "families" && db?.has("legacyMappings") == true)
                        "id,name,learned,translation,coalesce(mapping,'{}'),CASE WHEN mapping IS NULL OR id IN (SELECT family FROM legacyMappings) THEN '1' ELSE '0' END"
                    else if (name == "families")
                        "id,name,learned,translation,coalesce(mapping,'{}'),CASE WHEN mapping IS NULL THEN '1' ELSE '0' END" else fields
                    fun append(values: List<String>) {
                        val length = values.sumOf { it.length }
                        if (list.length() >= 512 || chars + length > 262144) flush()
                        list.put(JSONArray(values))
                        chars += length
                    }
                    if (name == "progress" && db != null) {
                        db.rows(privateRetries) { row ->
                            val offset = offsets.getValue(row[2])
                            append(if (offset == 0L) row.take(2) else listOf(row[0],Backup.projectRetry(JSONObject(row[1]),offset,ranks=ranks[row[2]]).toString()))
                        }
                    } else if (name == "memberships" && db != null) {
                        var card = ""
                        val ordinals = mutableListOf<Int>()
                        fun group() {
                            if (ordinals.isNotEmpty()) append(listOf(card,ordinals.joinToString(" ")))
                            ordinals.clear()
                        }
                        db.rows("SELECT card,section FROM memberships ORDER BY card,rowid") { edge ->
                            if (edge[0] != card || ordinals.size == 4096) group()
                            card = edge[0]
                            ordinals.add(sectionIndex.getValue(edge[1]))
                        }
                        group()
                    } else if (db != null) db.rows("SELECT $projection FROM $name ORDER BY rowid") { row ->
                        if (name == "sections") sectionIndex[row[0]] = sectionIndex.size
                        val values = if (name == "selections") {
                            if (Decks.all.none { it.target == row[0] && it.native == row[1] } &&
                                !db.rawQuery("SELECT 1 FROM families WHERE learned=? AND translation=? LIMIT 1",row.take(2).toTypedArray()).use { it.moveToFirst() }) return@rows
                            val valid = db.rawQuery("SELECT s.id FROM sections s JOIN families f ON f.id=s.family WHERE learned=? AND translation=?",
                                arrayOf(row[0],row[1])).use { c -> buildSet<String> { while (c.moveToNext()) add(c.getString(0)) } }
                            val saved = JSONArray(row[2]).strings()
                            val kept = saved.filter { !it.startsWith("S:") || it in valid }
                            // An expired course falls back to the language defaults.
                            // An explicitly empty course stays empty.
                            if (saved.isNotEmpty() && kept.isEmpty()) return@rows
                            row.take(2) + JSONArray(kept).toString()
                        } else if (name == "cards" && row[2].startsWith("t:")) row.take(2) + "t:" + row.drop(3) else row
                        append(values)
                    }
                    flush()
                }
                put("library.json",JSONObject().put("chunks",chunks))
                var group = JSONArray()
                languages.forEachIndexed { n,language ->
                    val scope = Backup.projection(ctx,language,withProgress = false, maximum = Backup.FULL_CLOCK_MAX,positions=ranks[language]?.size ?: 0)
                    val offset = offsets.getValue(language)
                    val seed = Prefs.scopeJson(Backup.scopeDeck(language)).opt("shuffleSeed") as? Number
                    if (seed != null) scope.put("shuffleSeed64",seed.toLong().toString())
                    var page = JSONObject()
                    var count = 0
                    fun flushWords() {
                        put("words-$n-$count.json",page)
                        count++
                        page = JSONObject()
                    }
                    visitProgress(ctx,language) { id,p ->
                        if (page.length() == 512) flushWords()
                        page.put(id,Backup.projectRetry(Backup.encode(p),offset,ranks=ranks[language]))
                    }
                    if (count > 0) {
                        flushWords()
                        scope.put("pages",count)
                    } else scope.put("progress",page)
                    if (!grouped) put("scope-$n.json",scope) else {
                        val text = scope.toString()
                        if (text.toByteArray().size <= 65536) group.put(text) else {
                            group.put(JSONObject.NULL)
                            put("scope-$n.json",scope)
                        }
                        if (group.length() == 32 || n == languages.lastIndex) {
                            put("scopes-${n/32}.json",group)
                            group = JSONArray()
                        }
                    }
                }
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
            require(out.size().toLong()+n <= 64*1024*1024)
            out.write(buffer,0,n)
        }
        return Image(null,mapOf(language to JSONObject(out.toString("UTF-8")))).also(::validate)
    }

    fun read(ctx: Context, input: InputStream): Image {
        val dir = File(ctx.cacheDir,"library-restore")
        dir.mkdirs()
        val temp = File.createTempFile("restore-", ".recibackup",dir)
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
            // Android keeps the descriptor valid after unlink, including while
            // validation revisits members. Startup reaps interrupted copies.
            temp.delete()
            return readZip(zip)
        } finally { temp.delete() }
    }

    private fun readZip(zip: ZipFile): Image {
        try {
            val entries = zip.entries().asSequence().toList()
            require(entries.size in 3..65534 && entries.map { it.name }.distinct().size == entries.size)
            require(entries.all { it.size in 0..limit.toLong() } && entries.sumOf { it.size } <= limit)
            fun json(name: String, cap: Int = limit) = JSONObject(zip.content(name,cap))
            val manifest = json("manifest.json",256*1024*1024)
            require(manifest.getString("app") == "reci-library" && manifest.get("format") == 2)
            val langs = manifest.getJSONArray("languages").strings()
            require(langs.isNotEmpty() && langs.distinctBy(::languageIdentity).size == langs.size && langs.all { it.length <= 255 && tag.matches(it) })
            var pages = 0
            val grouped = manifest.opt("groupedScopes") ?: false
            require(grouped is Boolean)
            var scopeEntries = 0
            var group = JSONArray()
            val scopes = langs.mapIndexed { n,l ->
                if (grouped && n%32 == 0) {
                    group = JSONArray(zip.content("scopes-${n/32}.json",8*1024*1024))
                    require(group.length() == minOf(32,langs.size-n))
                    scopeEntries++
                }
                val scope = if (grouped && !group.isNull(n%32)) JSONObject(group.get(n%32) as String) else {
                    scopeEntries++
                    json("scope-$n.json",8*1024*1024)
                }
                if (scope.has("pages")) {
                    val count = scope.get("pages") as Int
                    require(count in 1..10000 && scope.getJSONObject("progress").length() == 0)
                    pages += count
                }
                l to scope
            }.toMap()
            val chunks = json("library.json",8*1024*1024).getJSONArray("chunks")
            require(entries.size == scopeEntries + pages + 2 + chunks.length())
            val index = mutableMapOf<String,MutableList<Pair<Int,Int>>>()
            for (n in 0 until chunks.length()) {
                val part = chunks.getJSONArray(n)
                val name = part.getString(0)
                val count = part.get(1) as? Int ?: error("invalid count")
                require(part.length() == 2 && (name in columns || name == "cardSections") && count in 1..512)
                index.getOrPut(name) { mutableListOf() }.add(n to count)
            }
            return Image(Parts(zip,index),scopes,manifest.getJSONObject("route")).also(::validate)
        } catch (error: Throwable) {
            zip.close()
            throw error
        }
    }

    private fun strictProgress(p: JSONObject, clockMax: Long = Backup.FULL_CLOCK_MAX) {
        for (key in p.keys()) {
            if (key == "fav") { require(p.get(key) is Boolean); continue }
            if (key == "favs") {
                val favs = p.get(key) as? JSONObject ?: error("invalid progress field")
                for (native in favs.keys()) require(favs.get(native) is Boolean)
                continue
            }
            val max = when (key) {
                "state","phase" -> 3L
                "ivl" -> 365L
                "ease" -> 350L
                "due","last","learnedAt" -> 9007199254740991L
                "showAt" -> clockMax
                "step","streak","lapses","seen" -> 2147483647L
                else -> error("invalid progress field")
            }
            val v = p.get(key)
            require((v is Int || v is Long) && (v as Number).toLong() in 0..max)
        }
    }

    private fun validate(image: Image) {
        for ((lang,file) in image.scopes) {
            require(filename(lang).toByteArray().size + "-journal".length <= 255 && nativeLanguageTag(lang) == lang && file.getString("app") == "reci")
            if (file.has("format")) require(file.get("format") == 1)
            require(file.isNull("prefs") || file.get("prefs") is JSONObject)
            val journal = Backup.studyDays(file,lang)
            // A progress file may be of another language: its days are left out, as its words are not known.
            require(image.library == null || !file.has("studyDays") || journal != null)
            val prefs = file.optJSONObject("prefs")
            val clockMax = if (image.library == null) Int.MAX_VALUE.toLong() else Backup.FULL_CLOCK_MAX
            if (image.library != null && file.has("shuffleSeed64")) {
                val raw = file.get("shuffleSeed64") as String
                val seed = raw.toLong()
                val settings = requireNotNull(prefs)
                val numeric = settings.get("shuffleSeed")
                val compatible = if (seed in -9007199254740991L..9007199254740991L) seed else seed.toInt().toLong()
                require(seed.toString() == raw && (numeric is Int || numeric is Long) &&
                    (numeric as Number).toLong() in setOf(seed,compatible))
                settings.put("shuffleSeed",seed)
            }
            if (prefs != null) {
                require(prefs.isNull("uiLang") || prefs.optString("uiLang") in setOf("","sr","ru","en"))
                for (k in listOf("uiLang","themeMode","searchDir","searchOff","searchPair"))
                    require(prefs.isNull(k) || prefs.get(k) is String)
                for (k in listOf("latinFirst","showBothScripts","autoSpeak","reviewKnown","useMarks","typeAnswer","letterTiles","letterSnake","accentKey","searchKeys","searchInText","searchByMeaning","searchIme"))
                    require(prefs.isNull(k) || prefs.get(k) is Boolean)
                for (k in listOf("cardMode","activeSize","cardCount","accentMode","theme","wordSize","glassDim","glassBlur","order","shuffleSeed"))
                    require(prefs.isNull(k) || prefs.get(k) is Number)
                val bounds = mapOf("cardMode" to 2,"activeSize" to 1000,"accentMode" to 2,"order" to 2,
                    "wordSize" to 100,"theme" to 100,"glassDim" to 100,"glassBlur" to 100,"cardCount" to 2147483647)
                for ((key,max) in bounds) if (!prefs.isNull(key)) {
                    val value = prefs.get(key)
                    require((value is Int || value is Long) && (value as Number).toLong() in 0..(if (key == "cardCount") clockMax else max.toLong()))
                }
                if (!prefs.isNull("categories")) require(prefs.getJSONArray("categories").strings().none { it.startsWith("S:") })
            }
            val keys = HashSet<String>()
            image.visitProgress(lang) { id,p ->
                require(id.isNotEmpty() && !id.startsWith("I:") && keys.add(id))
                strictProgress(if (image.library != null) p else Backup.encode(Backup.decode(p)),clockMax)
            }
        }
        image.route?.let { require(tag.matches(it.getString("learned")) && tag.matches(it.getString("translation"))) }
        val tables = image.library ?: return
        val family = HashSet<String>(); val sections = HashMap<String,String>(); val cards = HashMap<String,String>()
        val members = HashSet<String>()
        val pair = HashMap<String,Pair<String,String>>()
        val sources = HashSet<List<String>>()
        val digest = java.security.MessageDigest.getInstance("SHA-256")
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
                        require(row[0].isNotEmpty() && row[1].isNotEmpty() && family.add(row[0]) && row[2] in image.scopes && nativeLanguageTag(row[3]) == row[3] && row[5] in listOf("0","1"))
                        val mapping = JSONObject(row[4])
                        for (type in mapping.keys()) {
                            val names = mapping.getJSONArray(type)
                            require((0 until names.length()).all { names.isNull(it) || names.get(it) is String })
                        }
                        pair[row[0]] = row[2] to row[3]
                    }
                    "sections" -> require(row[0].startsWith("S:") && ',' !in row[0] && row[1] in family && sections.put(row[0],row[1]) == null && sources.add(listOf(name,row[1],row[2])))
                    "cards" -> {
                        val identity = if (row[2].startsWith("t:")) {
                            val hash = digest.digest(JSONArray(row.drop(3)).toString().toByteArray())
                            listOf("t:",android.util.Base64.encodeToString(hash,android.util.Base64.NO_WRAP))
                        } else listOf(row[2])
                        require(row[0].startsWith("I:") && row[1] in family && cards.put(row[0],row[1]) == null &&
                            sources.add(listOf(name,row[1]) + identity) && row[3].isNotEmpty() && row[4].isNotEmpty())
                        for (v in row.drop(3)) {
                            val size = v.toByteArray().size
                            require(size <= MAX_CLEAN_FIELD_BYTES)
                            bytes += size
                        }
                    }
                    "memberships" -> { require(row[0] in cards && cards[row[0]] == sections[row[1]] && (tables.grouped || edges.add(row[0] to row[1]))); members.add(row[0]) }
                    "progress" -> { require(row[0] in cards && schedules.add(row[0])); strictProgress(JSONObject(row[1])) }
                    "selections" -> { val route = row[0] to row[1]
                        require(tag.matches(row[0]) && tag.matches(row[1]) && selections.add(route))
                        require(JSONArray(row[2]).strings().all { !it.startsWith("S:") || sections[it]?.let(pair::get) == route }) }
                }
            }
        }
        val translations = pair.values.map { it.second }.distinct()
        require(translations.distinctBy(::languageIdentity).size == translations.size)
        val available = pair.values + Decks.all.map { it.target to it.native }
        require(selections.all { it in available })
        image.route?.let {
            require((it.getString("learned") to it.getString("translation")) in available)
            if (it.has("translations")) {
                val next = it.getJSONObject("translations")
                require(next.keys().asSequence().all { lang -> (lang to next.getString(lang)) in available })
            }
        }
        require(members == cards.keys && bytes <= 256L*1024*1024)
    }

    private fun filename(lang: String) = Backup.scopeDeck(lang).progressFilename

    private fun visitProgress(ctx: Context, lang: String, visit: (String,Progress) -> Unit) {
        val name = filename(lang)
        if (!ctx.getDatabasePath(name).exists()) return
        val db = ProgressDb(ctx,name)
        try { db.visitRows(visit) } finally { db.close() }
    }

    private fun replace(ctx: Context, lang: String, image: Image) {
        val file = image.scopes[lang]
        if ((file?.getJSONObject("progress")?.length() ?: 0) == 0 && (image.library == null || file?.has("pages") != true) &&
            !ctx.getDatabasePath(filename(lang)).exists()) return
        val db = ProgressDb(ctx,filename(lang))
        try {
            db.replaceRows(true) { write -> image.visitProgress(lang) { id,p -> write(id,Backup.decode(p)) } }
        } finally { db.close() }
    }

    private fun marker(ctx: Context) = File(ctx.filesDir,"library-restore-pending")

    fun interrupted(ctx: Context) = marker(ctx).exists()

    // The first screen only needs the routing and snapshot preferences. Record
    // that their undo finished before allowing fresh preference writes.
    fun recoverPreferences(library: ImportLibrary) {
        val db = library.writableDatabase
        if (!db.has("backupUndo")) return
        db.transaction {
            db.rows("SELECT lang,value FROM backupUndo WHERE kind='prefs'") { (lang,value) ->
                Prefs.undoScope(Backup.scopeDeck(lang),JSONObject(value))
            }
            db.execSQL("UPDATE backupUndo SET kind='restoredPrefs' WHERE kind='prefs'")
        }
    }

    fun recover(ctx: Context, library: ImportLibrary) {
        val db = library.writableDatabase
        if (!db.has("backupUndo")) { marker(ctx).delete(); return }
        recoverPreferences(library)
        db.transaction {
            db.rows("SELECT lang FROM backupUndo WHERE kind='restoredPrefs'") { (lang) ->
                val absent = db.rawQuery("SELECT 1 FROM backupUndo WHERE lang=? AND kind='absent'",arrayOf(lang)).use { it.moveToFirst() }
                val path = ctx.getDatabasePath(filename(lang))
                if (absent) {
                    if (path.exists()) check(SQLiteDatabase.deleteDatabase(path))
                } else {
                    val progress = ProgressDb(ctx,filename(lang))
                    try {
                        progress.replaceRows(true) { put ->
                            db.rawQuery("SELECT id,value FROM backupUndo WHERE lang=? AND kind='progress'",arrayOf(lang)).use { rows ->
                                while (rows.moveToNext()) put(rows.getString(0),Backup.decode(JSONObject(rows.getString(1))))
                            }
                        }
                    } finally { progress.close() }
                }
            }
            db.execSQL("DROP TABLE backupUndo")
        }
        marker(ctx).delete()
    }

    private fun reconcile(db: SQLiteDatabase, lang: String, prefs: JSONObject) {
        val previous = Prefs.clock(Backup.scopeDeck(lang))
        val clock = prefs.optLong("cardCount",previous)
        val delta = clock - previous
        db.rawQuery("SELECT card,value FROM progress JOIN cards c ON c.id=card JOIN families f ON f.id=c.family WHERE learned=?",
            arrayOf(lang)).use { cursor ->
            while (cursor.moveToNext()) {
                val p = JSONObject(cursor.getString(1))
                if (p.optLong("showAt") > 0) db.execSQL("UPDATE progress SET value=? WHERE card=?",arrayOf(
                    p.put("showAt",(p.getLong("showAt")+delta).coerceIn(0,Backup.FULL_CLOCK_MAX + Backup.clockOffset(clock))).toString(),cursor.getString(0)))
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
            require(langs.all { filename(it).toByteArray().size + "-journal".length <= 255 })
            marker(ctx).outputStream().use { it.fd.sync() }
            boundary("marker")
            sql.transaction {
                sql.execSQL("CREATE TABLE backupUndo(lang TEXT,kind TEXT,id TEXT,value TEXT)")
                sql.execSQL("CREATE INDEX backupUndoScope ON backupUndo(lang,kind)")
                for (l in langs) {
                    sql.execSQL("INSERT INTO backupUndo VALUES(?,'prefs','',?)",arrayOf(l,Prefs.previousScope(Backup.scopeDeck(l)).toString()))
                    if (!ctx.getDatabasePath(filename(l)).exists())
                        sql.execSQL("INSERT INTO backupUndo VALUES(?,'absent','','')",arrayOf(l))
                    visitProgress(ctx,l) { id,p ->
                        sql.execSQL("INSERT INTO backupUndo VALUES(?,'progress',?,?)",arrayOf(l,id,Backup.encode(p).toString()))
                    }
                }
            }
            boundary("prepared")
            try {
                sql.transaction {
                    check(sql.has("backupUndo"))
                    image.library?.let { tables ->
                        sql.execSQL("DELETE FROM families"); sql.execSQL("DELETE FROM selections")
                        // The notes of the families replaced: a restored deck has none, even if the restore is undone.
                        ImportNotes(ctx).use { it.clear() }
                        sql.execSQL("CREATE TABLE IF NOT EXISTS legacyMappings(family TEXT PRIMARY KEY REFERENCES families ON DELETE CASCADE)")
                        val sectionIndex = mutableMapOf<String,Int>()
                for ((name,fields) in columns) {
                            val values = fields.split(',').joinToString(",") { "?" }
                            tables.visit(name) { source ->
                                val row = source.toMutableList()
                                if (name == "progress") row[1] = Backup.encode(Backup.decode(JSONObject(row[1]))).toString()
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
                        replace(ctx,l,image)
                        boundary("progress:"+l)
                        val prefs = file?.optJSONObject("prefs") ?: if (image.library == null) Prefs.scopeJson(Backup.scopeDeck(l)) else JSONObject()
                        Prefs.restoreScope(Backup.scopeDeck(l),prefs,file != null,image.library == null && file?.optJSONObject("prefs") != null,
                            file?.let { Backup.studyDays(it,l) })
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
