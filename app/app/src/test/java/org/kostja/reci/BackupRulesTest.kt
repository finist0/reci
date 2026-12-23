package org.kostja.reci

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

// What only this phone may keep: the statistics id, a picture waiting to go out and the notes kept
// for a report of an imported card.
class BackupRulesTest {
    private val kept = setOf("sharedpref:telemetry.xml", "sharedpref:telemetry_picture.xml", "database:import-notes.db")

    private fun excluded(file: String, section: String): Set<String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/xml/$file"))
        val root = doc.documentElement
        val parent = if (root.tagName == section) root else root.getElementsByTagName(section).item(0) as org.w3c.dom.Element
        val nodes = parent.getElementsByTagName("exclude")
        return (0 until nodes.length).map { nodes.item(it) as org.w3c.dom.Element }
            .map { it.getAttribute("domain") + ":" + it.getAttribute("path") }.toSet()
    }

    @Test
    fun theOldBackupLeavesThemOut() = assertEquals(kept, excluded("backup_rules.xml", "full-backup-content"))

    @Test
    fun cloudBackupAndDeviceTransferLeaveThemOut() {
        assertEquals(kept, excluded("data_extraction_rules.xml", "cloud-backup"))
        assertEquals(kept, excluded("data_extraction_rules.xml", "device-transfer"))
    }
}
