package com.johnsontech.kanbantasker

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.johnsontech.kanbantasker.attachment.AttachmentShareManager
import com.johnsontech.kanbantasker.core.model.DownloadedAttachment
import kotlinx.coroutines.launch
import java.io.File

internal class MainActivityExternalActions(
    private val activity: ComponentActivity,
    private val attachmentShareManager: AttachmentShareManager,
) {
    fun openDownloadedAttachment(download: DownloadedAttachment) {
        val file = File(download.localPath)
        if (!file.isFile) return
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
        val intent =
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, download.contentType)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { activity.startActivity(Intent.createChooser(intent, "Open attachment")) }
    }

    fun shareDownloadedAttachment(download: DownloadedAttachment) {
        activity.lifecycleScope.launch {
            runCatching { attachmentShareManager.prepare(download) }
                .onSuccess { payload ->
                    val sendIntent = attachmentShareManager.createSendIntent(payload)
                    runCatching {
                        activity.startActivity(Intent.createChooser(sendIntent, "Share attachment"))
                    }.onFailure { showAttachmentShareFailure() }
                }.onFailure { showAttachmentShareFailure() }
        }
    }

    fun copyText(value: String) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Kora response", value))
    }

    fun openExternalUri(value: String) {
        val uri = runCatching { Uri.parse(value) }.getOrNull() ?: return
        if (uri.scheme?.lowercase() !in setOf("http", "https", "mailto")) return
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
    }

    fun openPlayListing() {
        val marketIntent =
            Intent(Intent.ACTION_VIEW, Uri.parse(playListingMarketUri(activity.packageName)))
                .setPackage(PLAY_STORE_PACKAGE)
        try {
            activity.startActivity(marketIntent)
        } catch (_: ActivityNotFoundException) {
            openExternalUri(playListingWebUrl(activity.packageName))
        }
    }

    private fun showAttachmentShareFailure() {
        Toast.makeText(activity, "Attachment could not be shared.", Toast.LENGTH_LONG).show()
    }
}

internal fun playListingMarketUri(applicationId: String): String = "market://details?id=$applicationId"

internal fun playListingWebUrl(applicationId: String): String = "https://play.google.com/store/apps/details?id=$applicationId"

private const val PLAY_STORE_PACKAGE = "com.android.vending"
