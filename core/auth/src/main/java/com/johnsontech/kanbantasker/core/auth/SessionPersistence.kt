package com.johnsontech.kanbantasker.core.auth

import java.time.Clock
import javax.inject.Inject

/** The session and its retry deadline share one encrypted envelope. */
class SessionPersistence
    @Inject
    constructor(
        internal val store: EncryptedSessionStore,
        clock: Clock,
    ) {
        internal val cooldown = SessionRefreshCooldown(clock, store)
    }
