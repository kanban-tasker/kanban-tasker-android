@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.account

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class NoticeDocument(
    val label: String,
    val filename: String,
) {
    Project("Project license", "LICENSE.txt"),
    Dependencies("Dependency notices", "THIRD_PARTY_NOTICES.md"),
    Terms("Third-party licenses", "THIRD_PARTY_LICENSES.txt"),
}

@Composable
internal fun NoticeDialog(onClose: () -> Unit) {
    var selection by rememberSaveable { mutableStateOf<NoticeDocument?>(null) }
    val document = selection
    val back: () -> Unit = { if (document == null) onClose() else selection = null }
    AlertDialog(
        onDismissRequest = back,
        title = { Text(document?.label ?: "Licenses and notices") },
        text = {
            if (document == null) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    NoticeDocument.entries.forEach { entry ->
                        TextButton(onClick = { selection = entry }, modifier = Modifier.fillMaxWidth()) {
                            Text(entry.label)
                        }
                    }
                }
            } else {
                key(document) { NoticeText(document) }
            }
        },
        confirmButton = { TextButton(onClick = back) { Text(if (document == null) "Close" else "Back") } },
    )
}

@Composable
private fun NoticeText(document: NoticeDocument) {
    val assets = LocalContext.current.assets
    val paragraphs by produceState<List<String>?>(null, document) {
        value = withContext(Dispatchers.IO) {
            try {
                assets.open("notices/" + document.filename).bufferedReader().use { reader ->
                    // Bound individual layouts for long license files, while keeping blank lines.
                    reader.lineSequence().chunked(12).map { it.joinToString("\n") }.toList()
                }
            } catch (_: IOException) {
                listOf("This document could not be opened.")
            }
        }
    }
    val text = paragraphs
    if (text == null) {
        Text("Loading…")
    } else {
        SelectionContainer {
            LazyColumn { items(text) { Text(it, style = MaterialTheme.typography.bodySmall) } }
        }
    }
}
