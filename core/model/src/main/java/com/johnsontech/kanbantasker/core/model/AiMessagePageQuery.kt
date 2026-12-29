package com.johnsontech.kanbantasker.core.model

data class AiMessagePageQuery(
    val cursor: String? = null,
    val pageSize: Int = 50,
    val anchorMessageId: Long? = null,
    val beforeMessageId: Long? = null,
) {
    init {
        require(pageSize in 1..50)
        require(anchorMessageId == null || anchorMessageId > 0)
        require(beforeMessageId == null || beforeMessageId > 0)
        require(anchorMessageId == null || beforeMessageId == null)
    }
}
