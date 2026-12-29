package com.johnsontech.kanbantasker.core.notifications

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NotificationCoroutineScope
    @Inject
    constructor() {
        val value: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
