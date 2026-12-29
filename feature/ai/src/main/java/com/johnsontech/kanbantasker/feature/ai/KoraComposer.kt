@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel

@Composable
internal fun MessageComposer(
    state: KoraUiState,
    actions: KoraActions,
    onViewPlans: () -> Unit,
) {
    Column(
        Modifier.imePadding().navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        state.regionalAvailability?.takeUnless { it.available }?.let {
            Text(it.message, modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
        }
        state.quotedText?.let { quote ->
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(quote, Modifier.weight(1f), maxLines = 2)
                    TextButton(onClick = actions.clearQuote) { Text("Remove") }
                }
            }
        }
        if (LocalCommerceVisible.current && state.draft.isNotBlank() &&
            state.quotePurpose != KoraQuotePurpose.SendAuthorization &&
            state.regionalAvailability?.available != false
        ) {
            CreditQuotePanel(state, actions, onViewPlans)
        }
        if (LocalCommerceVisible.current && state.creditRefreshStale) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Credit balance may be out of date.", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = actions.refreshCredits) { RecoveryActionLabel("Retry") }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = state.draft,
                onValueChange = actions.updateDraft,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Ask Kora") },
                enabled = !state.busy,
                maxLines = 5,
            )
            IconButton(
                onClick = actions.send,
                enabled =
                    canSendFromComposer(state),
            ) {
                if (state.quotePurpose == KoraQuotePurpose.SendAuthorization) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.AutoMirrored.Outlined.Send, "Send")
                }
            }
        }
    }
}

@Composable
private fun CreditQuotePanel(
    state: KoraUiState,
    actions: KoraActions,
    onViewPlans: () -> Unit,
) {
    when {
        state.quotePurpose == KoraQuotePurpose.Estimate ->
            KoraCreditStatusRow {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("Estimating Kora credits…")
            }
        state.usageQuote != null -> QuoteResult(state, onViewPlans)
        else ->
            KoraCreditStatusRow {
                Text(koraCreditLabel(state.displayedCredits, includeAvailableSuffix = true), Modifier.weight(1f))
                TextButton(
                    onClick = actions.estimate,
                    enabled = state.draft.isNotBlank() && !state.busy && state.aiEnabled && state.contextAvailable,
                ) { Text("Estimate") }
            }
    }
}

@Composable
private fun QuoteResult(
    state: KoraUiState,
    onViewPlans: () -> Unit,
) {
    val quote = requireNotNull(state.usageQuote)
    KoraCreditStatusRow {
        if (quote.allowed) {
            Icon(Icons.Outlined.CheckCircleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                "Estimated—up to ${quote.estimatedQuantity} credits · " +
                    "at least ${(quote.availableQuantity - quote.estimatedQuantity).coerceAtLeast(0)} remaining",
                Modifier.weight(1f),
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text(
                "You need ${quote.insufficientQuantity} more credits for this message.",
                Modifier.weight(1f),
                color = MaterialTheme.colorScheme.error,
            )
            if (state.regionalAvailability?.available == true) {
                TextButton(onClick = onViewPlans) { Text("View credits and plans") }
            }
        }
    }
}

@Composable
private fun KoraCreditStatusRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp)
            .testTag("kora-credit-status"),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

private fun canSendFromComposer(state: KoraUiState): Boolean =
    state.draft.isNotBlank() &&
        !state.busy &&
        !state.messageLoading &&
        !state.messageRefreshRequired &&
        state.aiEnabled &&
        state.regionalAvailability?.available != false &&
        state.contextAvailable
