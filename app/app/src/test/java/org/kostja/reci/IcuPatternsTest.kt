package org.kostja.reci

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

// Android compiles regexes with ICU, which throws on these flags, while the JVM under Robolectric
// accepts them. A [\s\p{Z}] class means the same on both.
class IcuPatternsTest {
    private val unsupported = Regex("""\(\?[a-zA-Z-]*[uU][a-zA-Z-]*[:)]|UNICODE_CHARACTER_CLASS|CANON_EQ""")

    @Test
    fun noSourceUsesARegexFlagThatIcuRejects() {
        val hits = File("src/main/java").walk().filter { it.isFile }.flatMap { file ->
            file.readLines().withIndex().filter { unsupported.containsMatchIn(it.value) }.map { "${file.name}:${it.index + 1}: ${it.value.trim()}" }
        }.toList()
        assertEquals("", hits.joinToString("\n"))
    }
}
