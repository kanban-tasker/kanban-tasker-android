package com.johnsontech.kanbantasker.core.data

import java.io.IOException

/** Sanitized storage-boundary failure; raw platform errors are retained only as causes. */
class AccessCooldownStorageException(
    cause: Throwable? = null,
) : IOException("Could not read or save access retry timing. Please try again.", cause)
