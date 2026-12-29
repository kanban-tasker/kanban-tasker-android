package com.johnsontech.kanbantasker.core.notifications

import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.SessionState
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class PushRegistrationAccessGateTest {
    private val sessionState = MutableStateFlow<SessionState>(authenticated(101))
    private val accessState = MutableStateFlow<AccessState>(AccessState.Granted(BillingOverview()))
    private val sessionGeneration = AtomicLong(1)
    private val accessGeneration = AtomicLong(1)
    private val sessionRepository =
        mockk<SessionRepository> {
            every { state } returns sessionState
            every { retiringGeneration } returns null
            every { generation } answers { sessionGeneration.get() }
        }
    private val accessRepository =
        mockk<AccessRepository> {
            every { state } returns accessState
            every { generation } answers { accessGeneration.get() }
        }
    private val gate = PushRegistrationAccessGate(sessionRepository, accessRepository)

    @Test
    fun `provider cleanup leaves authority only for unregistering the outgoing endpoint`() {
        val authority = requireNotNull(gate.capture())
        every { sessionRepository.retiringGeneration } returns 1L
        assertNull(gate.capture())
        assertFalse(gate.owns(authority))
        assertTrue(gate.captureForUnregister() == authority)
        sessionState.value = authenticated(202, sessionGeneration.incrementAndGet())
        assertNotNull(gate.capture())
        assertFalse(gate.owns(authority))
    }

    @Test
    fun `granted authenticated authority remains valid while generations are stable`() {
        val authority = gate.capture()

        assertNotNull(authority)
        assertTrue(gate.owns(requireNotNull(authority)))
    }

    @Test
    fun `access revocation during registration invalidates captured authority`() {
        val authority = requireNotNull(gate.capture())

        accessState.value = AccessState.Unavailable("Billing unavailable")
        accessGeneration.incrementAndGet()

        assertFalse(gate.owns(authority))
    }

    @Test
    fun `account switch during registration invalidates captured authority`() {
        val authority = requireNotNull(gate.capture())

        sessionState.value = authenticated(202, sessionGeneration.incrementAndGet())

        assertFalse(gate.owns(authority))
    }

    @Test
    fun `same account new session during registration invalidates captured authority`() {
        val authority = requireNotNull(gate.capture())

        val next = sessionGeneration.incrementAndGet()

        assertNull(gate.capture())
        assertFalse(gate.owns(authority))
        sessionState.value = authenticated(101, next)
        assertNotNull(gate.capture())
        assertFalse(gate.owns(authority))
    }

    @Test
    fun `generation zero is valid after restoring a session in a new process`() {
        sessionGeneration.set(0L)
        sessionState.value = authenticated(101, 0L)
        assertNotNull(gate.capture())
    }

    @Test
    fun `signed out or denied state cannot capture registration authority`() {
        sessionState.value = SessionState.SignedOut
        assertNull(gate.capture())

        sessionState.value = authenticated(101)
        accessState.value = AccessState.Denied("No access")
        assertNull(gate.capture())
    }

    private companion object {
        fun authenticated(
            accountId: Int,
            generation: Long = 1L,
        ): SessionState.Authenticated =
            SessionState.Authenticated(
                AuthUser(accountId, "User $accountId", "user$accountId@example.test"),
                generation,
            )
    }
}
