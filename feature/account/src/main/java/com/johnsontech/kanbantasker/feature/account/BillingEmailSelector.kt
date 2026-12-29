@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.account

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

internal data class BillingEmailSelectorPresentation(
    val verifiedEmails: List<String>,
    val selectedEmail: String,
    val selectionVerified: Boolean,
) {
    val hasChoices: Boolean get() = verifiedEmails.isNotEmpty()
    val isReadOnlySingleChoice: Boolean get() = verifiedEmails.size == 1 && selectionVerified
    val displayEmail: String get() = selectedEmail.takeIf(String::isNotBlank) ?: verifiedEmails.singleOrNull().orEmpty()
    val requiresReplacement: Boolean get() = !selectionVerified && displayEmail.isNotBlank()
    val canChoose: Boolean get() = verifiedEmails.size > 1 || requiresReplacement
}

internal object BillingEmailSelectorPolicy {
    fun create(
        identities: List<String>,
        selectedEmail: String,
    ): BillingEmailSelectorPresentation {
        val verified =
            identities
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinctBy(String::lowercase)
                .sortedWith(String.CASE_INSENSITIVE_ORDER)
        return BillingEmailSelectorPresentation(
            verifiedEmails = verified,
            selectedEmail = selectedEmail,
            selectionVerified = verified.any { it.equals(selectedEmail, ignoreCase = true) },
        )
    }
}

@Composable
internal fun BillingEmailSelector(
    verifiedEmails: List<String>,
    selectedEmail: String,
    enabled: Boolean,
    onSelected: (String) -> Unit,
) {
    val presentation =
        remember(verifiedEmails, selectedEmail) {
            BillingEmailSelectorPolicy.create(verifiedEmails, selectedEmail)
        }
    if (!presentation.hasChoices) {
        MissingVerifiedEmailGuidance()
        return
    }
    BillingEmailSelectorField(presentation, enabled, onSelected)
}

@Composable
private fun MissingVerifiedEmailGuidance() {
    Text(
        "Link or verify a sign-in method before changing the billing contact.",
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun BillingEmailSelectorField(
    presentation: BillingEmailSelectorPresentation,
    enabled: Boolean,
    onSelected: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val canOpen = enabled && presentation.canChoose
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (canOpen) expanded = it },
        modifier = Modifier.fillMaxWidth(),
    ) {
        OutlinedTextField(
            value = presentation.displayEmail,
            onValueChange = {},
            modifier =
                Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = canOpen)
                    .testTag(BILLING_EMAIL_SELECTOR_TAG),
            label = { Text("Billing email") },
            readOnly = true,
            enabled = enabled,
            isError = presentation.requiresReplacement,
            supportingText =
                if (presentation.requiresReplacement) {
                    { Text("This address is no longer verified. Select a verified replacement.") }
                } else {
                    null
                },
            trailingIcon =
                if (presentation.canChoose) {
                    {
                        Icon(
                            Icons.Outlined.ArrowDropDown,
                            contentDescription = "Choose billing email",
                        )
                    }
                } else {
                    null
                },
            singleLine = true,
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            presentation.verifiedEmails.forEach { email ->
                DropdownMenuItem(
                    text = { Text(email) },
                    modifier = Modifier.testTag("$BILLING_EMAIL_OPTION_TAG_PREFIX$email"),
                    onClick = {
                        expanded = false
                        onSelected(email)
                    },
                )
            }
        }
    }
}

internal const val BILLING_EMAIL_SELECTOR_TAG = "billing-email-selector"
internal const val BILLING_EMAIL_OPTION_TAG_PREFIX = "billing-email-option:"
