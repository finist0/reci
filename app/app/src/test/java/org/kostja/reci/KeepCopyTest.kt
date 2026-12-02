package org.kostja.reci

import androidx.compose.foundation.text.contextmenu.data.TextContextMenuData
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.kostja.reci.ui.KeepCopy

// The menus a toolbar wrapped in KeepCopy shows while the selection under it changes.
class KeepCopyTest {
    private fun menu(vararg keys: Any) = TextContextMenuData(keys.map { key -> TextContextMenuItem(key, key.toString()) {} })

    private val word = menu(TextContextMenuKeys.CopyKey, TextContextMenuKeys.SelectAllKey)
    private val otherWord = menu(TextContextMenuKeys.CopyKey)
    private val dropped = menu(TextContextMenuKeys.SelectAllKey)

    // The platform toolbar reads the menu once for each state of the selection, in turn.
    private fun shown(vararg states: TextContextMenuData): List<TextContextMenuData> {
        var current = states.first()
        val selection = object : TextContextMenuDataProvider {
            override fun position(destinationCoordinates: LayoutCoordinates) = Offset.Zero
            override fun contentBounds(destinationCoordinates: LayoutCoordinates) = Rect.Zero
            override fun data() = current
        }
        val seen = mutableListOf<TextContextMenuData>()
        val platform = object : TextContextMenuProvider {
            override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
                for (state in states) {
                    current = state
                    seen += dataProvider.data()
                }
            }
        }
        runBlocking { KeepCopy(platform).showTextContextMenu(selection) }
        return seen
    }

    @Test
    fun aDroppedSelectionLeavesTheLastMenuWithCopy() {
        assertEquals(listOf(word, word, word), shown(word, dropped, dropped))
    }

    @Test
    fun aNewSelectionBringsItsOwnMenu() {
        assertEquals(listOf(word, otherWord, otherWord), shown(word, otherWord, dropped))
    }

    @Test
    fun aMenuWithoutCopyFromTheStartIsShownAsItIs() {
        assertEquals(listOf(dropped, word), shown(dropped, word))
    }
}
