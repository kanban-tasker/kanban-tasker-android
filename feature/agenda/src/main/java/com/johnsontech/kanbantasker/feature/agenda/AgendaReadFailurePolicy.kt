package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError

/** A nondisclosing 404 can mean revoked membership, not only a removed collection. */
internal fun AppError.removesAgendaAccess(): Boolean =
    this is AppError.Authentication || this is AppError.Access || this is AppError.FeatureDenied || this is AppError.NotFound

internal fun AppError.requiresAgendaRefresh(): Boolean =
    (this is AppError.Conflict && code == "paging_collection_changed") ||
        (this is AppError.Validation && code == "paging_cursor_invalid")
