package org.kostja.reci.ui

import androidx.compose.foundation.text.contextmenu.data.TextContextMenuData
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

// A SelectionContainer whose toolbar closes with its menu intact (see KeepCopy). The outer
// container only lends the platform's toolbar, which Compose does not make public otherwise.
@Composable
fun TextSelection(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    SelectionContainer {
        val toolbar = LocalTextContextMenuToolbarProvider.current
        CompositionLocalProvider(LocalTextContextMenuToolbarProvider provides remember(toolbar) { toolbar?.let(::KeepCopy) }) {
            SelectionContainer(modifier, content)
        }
    }
}

// Copy in the toolbar, and a tap on the text, drop the selection and only then close the
// toolbar, which meanwhile rebuilds its menu for the empty selection: a lone "Select all". The
// toolbar keeps the last menu that had Copy in it, so it closes as it was.
internal class KeepCopy(private val platform: TextContextMenuProvider) : TextContextMenuProvider {
    override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
        var shown: TextContextMenuData? = null
        platform.showTextContextMenu(object : TextContextMenuDataProvider by dataProvider {
            override fun data(): TextContextMenuData {
                val data = dataProvider.data()
                if (shown == null || data.components.any { it.key == TextContextMenuKeys.CopyKey }) shown = data
                return shown!!
            }
        })
    }
}
