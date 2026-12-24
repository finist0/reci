package org.kostja.reci

import android.database.sqlite.SQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Progress
import org.kostja.reci.data.ProgressDb
import org.kostja.reci.data.State
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// The progress database of the version before the schedule of each word (4), opened by this one.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProgressDbTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun version4(name: String) {
        val path = app.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL(
                "CREATE TABLE progress (key TEXT PRIMARY KEY, state INTEGER NOT NULL, " +
                    "fav INTEGER NOT NULL, seen INTEGER NOT NULL, last INTEGER NOT NULL, " +
                    "due INTEGER NOT NULL DEFAULT 0, step INTEGER NOT NULL DEFAULT 0, " +
                    "phase INTEGER NOT NULL DEFAULT 0, streak INTEGER NOT NULL DEFAULT 0, " +
                    "show_at INTEGER NOT NULL DEFAULT 0)"
            )
            db.execSQL("INSERT INTO progress VALUES ('кућа', 3, 1, 8, 1767225300000, 1770000000000, 2, 3, 0, 0)")
            db.execSQL("INSERT INTO progress VALUES ('да', 1, 0, 2, 1767225200000, 0, 0, 2, 1, 140)")
            db.version = 4
        }
    }

    @Test
    fun anUpgradeKeepsEveryRecordAndItsDueDate() {
        version4("progress-v4.db")
        val db = ProgressDb(app, "progress-v4.db")
        assertEquals(
            mapOf(
                "кућа" to Progress(State.KNOWN, true, 8, 1767225300000, due = 1770000000000, step = 2, phase = 3),
                "да" to Progress(State.DONT_KNOW, false, 2, 1767225200000, phase = 2, streak = 1, showAt = 140),
            ),
            db.loadAll(),
        )
        db.close()
    }

    @Test
    fun theScheduleOfAWordIsStoredAfterTheUpgrade() {
        version4("progress-v4b.db")
        val db = ProgressDb(app, "progress-v4b.db")
        val p = Progress(State.KNOWN, false, 31, 1767225600000, due = 1768348800000, step = 3, phase = 3, ivl = 13, ease = 190, lapses = 2)
        db.put("бити", p)
        db.close()
        assertEquals(p, ProgressDb(app, "progress-v4b.db").loadAll()["бити"])
    }

    // The database of 2.17.
    @Test
    fun anUpgradeFrom217KeepsAllProgressAndNoDayIsKnown() {
        val path = app.getDatabasePath("progress-v6.db").apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL(
                "CREATE TABLE progress (key TEXT PRIMARY KEY, state INTEGER NOT NULL, " +
                    "fav INTEGER NOT NULL, seen INTEGER NOT NULL, last INTEGER NOT NULL, " +
                    "due INTEGER NOT NULL DEFAULT 0, step INTEGER NOT NULL DEFAULT 0, " +
                    "phase INTEGER NOT NULL DEFAULT 0, streak INTEGER NOT NULL DEFAULT 0, " +
                    "show_at INTEGER NOT NULL DEFAULT 0, ivl INTEGER NOT NULL DEFAULT 0, " +
                    "ease INTEGER NOT NULL DEFAULT 0, lapses INTEGER NOT NULL DEFAULT 0, favs TEXT)"
            )
            db.execSQL("INSERT INTO progress VALUES ('кућа', 3, 1, 8, 1767225300000, 1770000000000, 2, 3, 0, 0, 65, 320, 1, '{\"ru\":false,\"en\":true}')")
            db.execSQL("INSERT INTO progress VALUES ('да', 1, 0, 2, 1767225200000, 0, 0, 2, 1, 140, 7, 280, 3, NULL)")
            db.execSQL("INSERT INTO progress VALUES ('вода', 0, 0, 1, 1767225100000, 0, 0, 1, 0, 0, 0, 0, 0, NULL)")
            db.version = 6
        }
        val want = mapOf(
            "кућа" to Progress(
                State.KNOWN, true, 8, 1767225300000, due = 1770000000000, step = 2, phase = 3, ivl = 65, ease = 320, lapses = 1,
                favs = mapOf("ru" to false, "en" to true),
            ),
            "да" to Progress(State.DONT_KNOW, false, 2, 1767225200000, phase = 2, streak = 1, showAt = 140, ivl = 7, ease = 280, lapses = 3),
            "вода" to Progress(seen = 1, last = 1767225100000, phase = 1),
        )
        val db = ProgressDb(app, "progress-v6.db")
        assertEquals(want, db.loadAll())
        val learned = want.getValue("вода").copy(state = State.KNOWN, phase = 3, ivl = 7, due = 1767830000000, learnedAt = 1767225200000)
        db.put("вода", learned)
        db.close()
        assertEquals(want + ("вода" to learned), ProgressDb(app, "progress-v6.db").loadAll())
    }

    @Test
    fun aDatabaseOfALaterVersionOpensAndKeepsWorking() {
        val path = app.getDatabasePath("progress-later.db").apply { parentFile?.mkdirs() }
        ProgressDb(app, "progress-later.db").apply { loadAll() }.close()
        SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("ALTER TABLE progress ADD COLUMN later INTEGER NOT NULL DEFAULT 0")
            db.execSQL("INSERT INTO progress (key, state, fav, seen, last, due, step, phase, later) VALUES ('кућа', 3, 0, 8, 1, 1770000000000, 2, 3, 7)")
            db.version = 8
        }
        val db = ProgressDb(app, "progress-later.db")
        assertEquals(Progress(State.KNOWN, false, 8, 1, due = 1770000000000, step = 2, phase = 3), db.loadAll()["кућа"])
        val p = Progress(State.KNOWN, false, 9, 2, due = 1771000000000, step = 3, phase = 3, ivl = 65, ease = 320)
        db.put("кућа", p)
        assertEquals(p, db.loadAll()["кућа"])
        db.close()
    }

    @Test
    fun aStarOfEachTranslationIsKeptBesideTheOneOf215() {
        version4("progress-v4c.db")
        val db = ProgressDb(app, "progress-v4c.db")
        val saved = db.loadAll().getValue("кућа")
        assertTrue(saved.fav)
        assertEquals(emptyMap<String, Boolean>(), saved.favs)
        val p = Progress(fav = true, favs = mapOf("ru" to false, "en" to true))
        db.put("кућа", p)
        assertEquals(p, db.loadAll()["кућа"])
        db.close()
    }

    @Test
    fun aDatabaseLeftByAnOlderAppAfterThisOneOpensAgain() {
        val path = app.getDatabasePath("progress-back.db").apply { parentFile?.mkdirs() }
        ProgressDb(app, "progress-back.db").apply { loadAll() }.close()
        SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.version = 5 }
        val db = ProgressDb(app, "progress-back.db")
        val p = Progress(favs = mapOf("en" to true), learnedAt = 1767225200000)
        db.put("кућа", p)
        assertEquals(p, db.loadAll()["кућа"])
        db.close()
    }
}
