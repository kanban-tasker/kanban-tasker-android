@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.account

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Only present the current notes automatically on an upgraded installation. */
@Composable
fun UpgradeWhatsNew(versionName: String, openExternalUri: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    var visible by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(context) {
        visible = withContext(Dispatchers.IO) { context.hasUnreadUpgrade() }
    }
    if (visible) WhatsNewSheet(versionName, openExternalUri) { visible = false }
}

private val Context.releaseNotes
    get() = getSharedPreferences("release_notes", Context.MODE_PRIVATE)

private fun Context.recordReleaseNotes() {
    releaseNotes.edit().putString("seen", AndroidReleaseHighlights.ID).apply()
}

private fun Context.hasUnreadUpgrade(): Boolean {
    val seen = releaseNotes.getString("seen", null)
    // Releases before the first prompt didn't record a version. Android knows whether this was an update.
    val info = packageManager.getPackageInfo(packageName, 0)
    if (AndroidReleaseHighlights.shouldShowAfterUpgrade(seen, info.firstInstallTime, info.lastUpdateTime)) return true
    if (seen != AndroidReleaseHighlights.ID) recordReleaseNotes()
    return false
}

/** Release notes are bundled with the app. Only an explicit tap opens GitHub. */
@Composable
fun WhatsNewSettings(about: AccountAboutInfo, openExternalUri: (String) -> Unit) {
    var visible by rememberSaveable { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text("What's new") },
        supportingContent = { Text(AndroidReleaseHighlights.current.first().title) },
        leadingContent = { Icon(Icons.Outlined.AutoAwesome, contentDescription = null) },
        trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(role = Role.Button) { visible = true },
    )
    if (visible) WhatsNewSheet(about.versionName, openExternalUri) { visible = false }
}

@Composable
private fun WhatsNewSheet(
    versionName: String,
    openExternalUri: (String) -> Unit,
    dismiss: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val close = {
        context.recordReleaseNotes()
        dismiss()
    }
    KanbanModalSheet(
        title = "What's new",
        supportingText = versionName.takeIf(String::isNotBlank)?.let { "Version $it" },
        onDismissRequest = close,
        expandOnOpen = true,
        actions = { TextButton(onClick = close) { Text("Done") } },
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            AndroidReleaseHighlights.current.forEach { highlight ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(highlight.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                    Text(highlight.message, style = MaterialTheme.typography.bodyMedium)
                }
            }
            OutlinedButton(onClick = { openExternalUri(ANDROID_SOURCE_URL) }) {
                Text("View source on GitHub")
            }
        }
    }
}
