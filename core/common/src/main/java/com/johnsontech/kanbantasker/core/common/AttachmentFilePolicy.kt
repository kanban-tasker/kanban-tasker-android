package com.johnsontech.kanbantasker.core.common

/** Only independent builds can defer file size limits to their operator's upload session. */
class AttachmentFilePolicy(
    private val environment: String,
    private val availableBytes: Long,
) {
    fun checkSize(bytes: Long) {
        require(bytes >= 0) { "Invalid attachment size." }
        require(environment == "community" || bytes <= MANAGED_MAX_BYTES) {
            "Attachments must be 150 MB or smaller."
        }
        require(bytes <= availableBytes) { "Not enough space on this device to copy the attachment." }
    }

    companion object {
        const val MANAGED_MAX_BYTES = 150L * 1024 * 1024
    }
}
