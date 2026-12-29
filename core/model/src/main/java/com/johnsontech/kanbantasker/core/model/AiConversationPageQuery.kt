package com.johnsontech.kanbantasker.core.model

data class AiConversationPageQuery(
    val cursor: String? = null,
    val pageSize: Int = 50,
    val anchorConversationId: Long? = null,
    val beforeConversationId: Long? = null,
) {
    init {
        require(pageSize in 1..50)
        require(anchorConversationId == null || anchorConversationId > 0)
        require(beforeConversationId == null || beforeConversationId > 0)
        require(anchorConversationId == null || beforeConversationId == null)
    }
}
