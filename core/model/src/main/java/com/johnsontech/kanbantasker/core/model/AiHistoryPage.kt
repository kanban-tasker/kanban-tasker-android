package com.johnsontech.kanbantasker.core.model

data class AiHistoryPage(
    val conversation: AiConversationDetail,
    val page: CollectionPage<AiConversationMessage>,
)
