package com.johnsontech.kanbantasker.core.model

sealed interface ListTagGroupKey {
    data class Protected(
        val handle: String,
        val identity: String = handle,
    ) : ListTagGroupKey {
        override fun equals(other: Any?): Boolean = other is Protected && identity == other.identity

        override fun hashCode(): Int = identity.hashCode()

        override fun toString(): String = "Protected($identity)"
    }
}

data class ListTagGroup(
    val key: ListTagGroupKey,
    val isUntagged: Boolean,
    val displayValue: String,
    val itemCount: Int,
)

data class ListTagGroupPage(
    val page: CollectionPage<ListTagGroup>,
    val uniqueItemCount: Int?,
    val membershipCount: Int?,
)
