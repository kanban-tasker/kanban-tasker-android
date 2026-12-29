package com.johnsontech.kanbantasker.core.network

class AuthenticatedSessionSnapshot(
    val accountId: Int,
    val generation: Long,
    val accessToken: String,
) {
    fun hasSameOwner(other: AuthenticatedSessionSnapshot?): Boolean =
        other != null && accountId == other.accountId && generation == other.generation

    override fun toString(): String = "AuthenticatedSessionSnapshot(accountId=$accountId, generation=$generation)"
}
