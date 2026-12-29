package com.johnsontech.kanbantasker.core.auth

import android.os.Build
import javax.inject.Inject

class DeviceNameProvider
    @Inject
    constructor() {
        val name: String =
            listOf(Build.MANUFACTURER, Build.MODEL)
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinct()
                .joinToString(" ")
                .ifBlank { "Android device" }
                .take(120)
    }
