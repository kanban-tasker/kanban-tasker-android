package com.johnsontech.kanbantasker.feature.boards

internal data class MoveTargetProof(
    val selection: BoardTaskWindowSelection,
    val version: String,
    val placement: BoardMovePlacement,
)
