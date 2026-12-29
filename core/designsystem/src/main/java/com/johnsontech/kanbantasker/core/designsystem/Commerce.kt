package com.johnsontech.kanbantasker.core.designsystem

import androidx.compose.runtime.staticCompositionLocalOf

// Presentation only. AccessRepository still validates workspace_access.
val LocalCommerceVisible = staticCompositionLocalOf { true }

// A connected independent server has commerce but need not have a Personal plan.
val LocalHostedCatalog = staticCompositionLocalOf { true }
