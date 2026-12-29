package com.johnsontech.kanbantasker.core.network

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

internal class CapabilityObservingKanbanApiService(
    private val delegate: KanbanApiService,
    private val baseUrl: String,
    private val coordinator: AuthTokenCoordinator,
    private val nowNanos: () -> Long = System::nanoTime,
) : KanbanApiService by delegate {
    private val gate = Mutex()
    private var observation: CapabilityObservation? = null

    override suspend fun pagingCapabilities(): PagingCapabilitiesWire {
        val authority = AuthenticatedRequestOwnership.capture()
        authority?.ensureCurrent()
        val key = ownerKey(authority)
        if (key == null) return delegate.pagingCapabilities().copied()
        return gate.withLock {
            coroutineContext.ensureActive()
            ensureCurrent(authority, key)
            observation?.takeIf { it.key == key && it.isFresh(nowNanos()) }?.let { return@withLock it.value.copied() }
            observation = null
            val response = delegate.pagingCapabilities()
            coroutineContext.ensureActive()
            ensureCurrent(authority, key)
            if (response.canObserve()) observation = CapabilityObservation(key, response.copied(), nowNanos())
            response.copied()
        }
    }

    private fun ownerKey(authority: AuthenticatedRequestOwner?): CapabilityOwnerKey? {
        if (authority == null) return null
        val session = coordinator.sessionSnapshot()
        if (session?.accountId != authority.accountId || session.generation != authority.generation) {
            throw StaleAuthenticatedRequestException()
        }
        return CapabilityOwnerKey(baseUrl, session.accountId, session.generation)
    }

    private fun ensureCurrent(
        authority: AuthenticatedRequestOwner?,
        key: CapabilityOwnerKey,
    ) {
        authority?.ensureCurrent()
        if (ownerKey(authority) != key) throw StaleAuthenticatedRequestException()
        authority?.ensureCurrent()
    }
}

private data class CapabilityOwnerKey(
    val baseUrl: String,
    val accountId: Int,
    val generation: Long,
)

private data class CapabilityObservation(
    val key: CapabilityOwnerKey,
    val value: PagingCapabilitiesWire,
    val observedAtNanos: Long,
) {
    fun isFresh(now: Long): Boolean = now - observedAtNanos in 0 until TimeUnit.MINUTES.toNanos(1)
}

private fun PagingCapabilitiesWire.copied(): PagingCapabilitiesWire = copy(collections = collections.toList())

private fun PagingCapabilitiesWire.canObserve(): Boolean =
    version == 1 && defaultPageSize == 50 && maxPageSize == 100 && collections.all { it.isNotBlank() }
