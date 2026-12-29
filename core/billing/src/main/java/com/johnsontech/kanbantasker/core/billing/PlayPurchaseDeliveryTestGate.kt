package com.johnsontech.kanbantasker.core.billing

import android.content.Context
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

internal interface PlayPurchaseDeliveryTestGate {
    suspend fun beforeVerification(productId: String)

    suspend fun verificationFinished(productId: String)
}

internal object NoOpPlayPurchaseDeliveryTestGate : PlayPurchaseDeliveryTestGate {
    override suspend fun beforeVerification(productId: String) = Unit

    override suspend fun verificationFinished(productId: String) = Unit
}

internal enum class PlayPurchaseDeliveryTestState { IDLE, ARMED, PAUSED, RESUMED }

internal data class PlayPurchaseDeliveryTestGateState(
    val state: PlayPurchaseDeliveryTestState,
    val productId: String? = null,
)

internal data class PlayPurchaseDeliveryTestTransition(
    val state: PlayPurchaseDeliveryTestGateState,
    val pause: Boolean,
)

internal object PlayPurchaseDeliveryTestStatePolicy {
    fun beforeVerification(
        state: PlayPurchaseDeliveryTestGateState,
        productId: String,
    ): PlayPurchaseDeliveryTestTransition =
        when {
            !state.targets(productId) -> PlayPurchaseDeliveryTestTransition(state, pause = false)
            state.state == PlayPurchaseDeliveryTestState.ARMED ->
                PlayPurchaseDeliveryTestTransition(
                    state.copy(state = PlayPurchaseDeliveryTestState.PAUSED),
                    pause = true,
                )
            state.state == PlayPurchaseDeliveryTestState.PAUSED ->
                PlayPurchaseDeliveryTestTransition(
                    state.copy(state = PlayPurchaseDeliveryTestState.RESUMED),
                    pause = false,
                )
            else -> PlayPurchaseDeliveryTestTransition(state, pause = false)
        }

    fun afterVerification(
        state: PlayPurchaseDeliveryTestGateState,
        productId: String,
    ): PlayPurchaseDeliveryTestGateState =
        if (state.targets(productId) && state.state == PlayPurchaseDeliveryTestState.RESUMED) {
            PlayPurchaseDeliveryTestGateState(PlayPurchaseDeliveryTestState.IDLE)
        } else {
            state
        }

    private fun PlayPurchaseDeliveryTestGateState.targets(productId: String): Boolean = this.productId == productId
}

internal class FilePlayPurchaseDeliveryTestGate(
    context: Context,
) : PlayPurchaseDeliveryTestGate {
    private val stateFile = File(context.filesDir, STATE_FILE)
    private val mutex = Mutex()

    override suspend fun beforeVerification(productId: String) {
        val shouldPause =
            mutex.withLock {
                val transition = PlayPurchaseDeliveryTestStatePolicy.beforeVerification(readState(), productId)
                writeState(transition.state)
                transition.pause
            }
        if (shouldPause) awaitCancellation()
    }

    override suspend fun verificationFinished(productId: String) {
        mutex.withLock {
            writeState(PlayPurchaseDeliveryTestStatePolicy.afterVerification(readState(), productId))
        }
    }

    private fun readState(): PlayPurchaseDeliveryTestGateState {
        val parts = runCatching { stateFile.readText().trim().split(':', limit = 2) }.getOrDefault(emptyList())
        val state =
            parts.firstOrNull()?.let { raw ->
                runCatching { PlayPurchaseDeliveryTestState.valueOf(raw.uppercase()) }.getOrNull()
            } ?: PlayPurchaseDeliveryTestState.IDLE
        return PlayPurchaseDeliveryTestGateState(state, parts.getOrNull(1)?.takeIf(String::isNotBlank))
    }

    private fun writeState(state: PlayPurchaseDeliveryTestGateState) {
        val suffix = state.productId?.let { ":$it" }.orEmpty()
        stateFile.writeText(state.state.name.lowercase() + suffix)
    }

    private companion object {
        const val STATE_FILE = "play-purchase-delivery-test-gate"
    }
}
