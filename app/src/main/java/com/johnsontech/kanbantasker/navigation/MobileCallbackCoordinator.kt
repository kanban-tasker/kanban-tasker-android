package com.johnsontech.kanbantasker.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class MobileCallbackCoordinator(
    private val onLoginFailure: (String) -> Unit,
    private val onAccountLinkSuccess: (String?) -> Unit,
    private val onAccountFailure: (MobileCallbackFlow, String) -> Unit,
) {
    private val mutableCallbacks = MutableStateFlow<MobileCallback?>(null)
    val callbacks: StateFlow<MobileCallback?> = mutableCallbacks.asStateFlow()

    private val mutableAppleDeletionGrant = MutableStateFlow<String?>(null)
    val appleDeletionGrant: StateFlow<String?> = mutableAppleDeletionGrant.asStateFlow()
    private val mutableIdentityUnlinkGrant = MutableStateFlow<String?>(null)
    val identityUnlinkGrant: StateFlow<String?> = mutableIdentityUnlinkGrant.asStateFlow()

    fun handle(callback: MobileCallback) {
        when (callback.flow) {
            MobileCallbackFlow.Login -> onLoginFailure(callback.failureMessage())
            MobileCallbackFlow.Link -> handleLink(callback)
            MobileCallbackFlow.ReauthorizeDelete -> handleDeletionReauthorization(callback)
            MobileCallbackFlow.ReauthorizeUnlink -> handleIdentityUnlinkReauthorization(callback)
            MobileCallbackFlow.MicrosoftTodo -> mutableCallbacks.value = callback
        }
    }

    fun consumeCallback() {
        mutableCallbacks.value = null
    }

    fun clearAppleDeletionGrant() {
        mutableAppleDeletionGrant.value = null
    }

    fun clearSecrets() {
        clearAppleDeletionGrant()
        clearIdentityUnlinkGrant()
        consumeCallback()
    }

    fun clearIdentityUnlinkGrant() {
        mutableIdentityUnlinkGrant.value = null
    }

    private fun handleLink(callback: MobileCallback) {
        if (callback.errorCode == null) {
            onAccountLinkSuccess(callback.result)
        } else {
            onAccountFailure(callback.flow, callback.failureMessage())
        }
        mutableCallbacks.value = callback
    }

    private fun handleDeletionReauthorization(callback: MobileCallback) {
        clearAppleDeletionGrant()
        if (callback.errorCode == null && callback.appleGrant != null) {
            mutableAppleDeletionGrant.value = callback.appleGrant
        } else {
            onAccountFailure(callback.flow, callback.failureMessage())
        }
        mutableCallbacks.value = callback
    }

    private fun handleIdentityUnlinkReauthorization(callback: MobileCallback) {
        clearIdentityUnlinkGrant()
        if (callback.errorCode == null && callback.appleGrant != null) {
            mutableIdentityUnlinkGrant.value = callback.appleGrant
        } else {
            onAccountFailure(callback.flow, callback.failureMessage())
        }
        mutableCallbacks.value = callback
    }
}

internal data class MobileCallback(
    val flow: MobileCallbackFlow,
    val appleGrant: String?,
    val linked: String?,
    val result: String?,
    val errorCode: String?,
) {
    fun failureMessage(): String =
        when (errorCode) {
            "environment_access_denied" -> "This account does not have access to this Kanban environment."
            "account_link_required" ->
                "An account already uses this email. " +
                    "Sign in with Microsoft or Apple, then link Google in Account settings."
            "identity_link_conflict" ->
                "That sign-in method is already linked to another Kanban account. " +
                    "Sign in with that account, or unlink it there before linking it here."
            else -> flow.defaultFailureMessage
        }
}

internal enum class MobileCallbackFlow(
    val wireValue: String,
    val defaultFailureMessage: String,
) {
    Login("login", "Apple sign-in could not be completed. Please try again."),
    Link("link", "Apple identity linking could not be completed. Please try again from Settings."),
    ReauthorizeDelete(
        "reauthorize_delete",
        "Apple reauthorization could not be completed. Sign in with Apple again.",
    ),
    ReauthorizeUnlink(
        "reauthorize_unlink",
        "Apple identity verification could not be completed. Sign in with Apple again.",
    ),
    MicrosoftTodo("microsoft_todo", "Microsoft To Do authorization could not be completed."),
    ;

    companion object {
        fun fromWireValue(value: String?): MobileCallbackFlow? = entries.firstOrNull { it.wireValue == value }
    }
}
