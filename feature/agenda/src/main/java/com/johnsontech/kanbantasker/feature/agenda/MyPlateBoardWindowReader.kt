package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.GroupedAgendaRepository
import com.johnsontech.kanbantasker.core.model.AgendaBoardOption
import com.johnsontech.kanbantasker.core.model.AgendaBoardWindowQuery
import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class MyPlateBoardRead(
    val page: CollectionPage<AgendaBoardOption>,
    val missingAnchor: Int? = null,
    val choices: Map<Int, MyPlateBoardOption?> = emptyMap(),
)

/** Bounded discovery and independent scalar proof; publication remains in the owned pager. */
internal class MyPlateBoardWindowReader(
    private val repository: GroupedAgendaRepository,
) {
    suspend fun read(
        query: AgendaQuery,
        page: MyPlateBoardPage,
        owner: CollectionOwner,
        preceding: Boolean,
        continuation: Boolean,
    ): Outcome<MyPlateBoardRead> = if (continuation) continueWindow(query, page, owner, preceding) else refreshWindow(query, page, owner)

    private suspend fun continueWindow(
        query: AgendaQuery,
        page: MyPlateBoardPage,
        owner: CollectionOwner,
        preceding: Boolean,
    ): Outcome<MyPlateBoardRead> {
        val request =
            AgendaBoardWindowQuery(
                query,
                page.version,
                anchorBoardId =
                    page.items
                        .lastOrNull()
                        ?.identity
                        ?.boardId
                        .takeUnless { preceding },
                beforeBoardId =
                    page.items
                        .firstOrNull()
                        ?.identity
                        ?.boardId
                        .takeIf { preceding },
            )
        val result = repository.boardWindow(request, expectedOwner = owner)
        if (result is Outcome.Success) return Outcome.Success(MyPlateBoardRead(result.value))
        if ((result as Outcome.Failure).error !is AppError.NotFound) return result
        val proof = repository.boardWindow(AgendaBoardWindowQuery(query), expectedOwner = owner)
        return if (proof is Outcome.Failure) {
            Outcome.Failure(AppError.Access("Board choice access could not be confirmed."))
        } else {
            Outcome.Failure(AppError.Conflict("Board choices changed.", "paging_collection_changed"))
        }
    }

    private suspend fun refreshWindow(
        query: AgendaQuery,
        page: MyPlateBoardPage,
        owner: CollectionOwner,
    ): Outcome<MyPlateBoardRead> {
        val first = repository.boardWindow(AgendaBoardWindowQuery(query), expectedOwner = owner)
        if (first is Outcome.Failure) return first
        if (page.items.isEmpty()) return resolveChoices(query, page, (first as Outcome.Success).value, owner)
        val version = (first as Outcome.Success).value.collectionVersion
        val anchor =
            page.items
                .first()
                .identity.boardId
        val request = AgendaBoardWindowQuery(query, version, anchorBoardId = anchor)
        return when (val result = repository.boardWindow(request, expectedOwner = owner)) {
            is Outcome.Success -> refillChoices(request, page, result.value, owner)
            is Outcome.Failure -> if (result.error is AppError.NotFound) recoverWindow(request, page, owner) else result
        }
    }

    private suspend fun recoverWindow(
        request: AgendaBoardWindowQuery,
        page: MyPlateBoardPage,
        owner: CollectionOwner,
    ): Outcome<MyPlateBoardRead> {
        val proof = repository.boardWindow(request.copy(anchorBoardId = null), expectedOwner = owner)
        if (proof is Outcome.Failure) return Outcome.Failure(AppError.Access("Board choice access could not be confirmed."))
        val neighbor =
            page.items.firstOrNull { it.identity.boardId != request.anchorBoardId && it.identity.boardId in page.position.visible }
                ?: page.items.drop(1).firstOrNull()
        val replacement = request.copy(anchorBoardId = neighbor?.identity?.boardId)
        val recovered = if (neighbor == null) proof else repository.boardWindow(replacement, expectedOwner = owner)
        return when (recovered) {
            is Outcome.Failure -> recovered
            is Outcome.Success ->
                when (val result = refillChoices(replacement, page, recovered.value, owner)) {
                    is Outcome.Failure -> result
                    is Outcome.Success -> Outcome.Success(result.value.copy(missingAnchor = request.anchorBoardId))
                }
        }
    }

    private suspend fun refillChoices(
        request: AgendaBoardWindowQuery,
        previous: MyPlateBoardPage,
        first: CollectionPage<AgendaBoardOption>,
        owner: CollectionOwner,
    ): Outcome<MyPlateBoardRead> =
        when (val filled = refillBoards(request, first, previous.items.size, owner)) {
            is Outcome.Failure -> filled
            is Outcome.Success -> resolveChoices(request.agenda, previous, filled.value, owner)
        }

    private suspend fun refillBoards(
        request: AgendaBoardWindowQuery,
        first: CollectionPage<AgendaBoardOption>,
        size: Int,
        owner: CollectionOwner,
    ): Outcome<CollectionPage<AgendaBoardOption>> {
        var page = first
        val seen = mutableSetOf<String>()
        repeat(5) {
            currentCoroutineContext().ensureActive()
            val cursor = page.nextCursor ?: return Outcome.Success(page)
            if (page.items.size >= size.coerceAtMost(MY_PLATE_TASK_LIMIT)) return Outcome.Success(page)
            check(seen.add(cursor))
            val result = repository.boardWindow(request, cursor, owner)
            if (result is Outcome.Failure) return result
            val next = (result as Outcome.Success).value
            page = next.copy(items = page.items + next.items, totalCount = first.totalCount)
            require(
                page.items.size <= MY_PLATE_TASK_LIMIT &&
                    page.items
                        .map { row -> row.id }
                        .distinct()
                        .size == page.items.size,
            )
        }
        return Outcome.Success(page)
    }

    private suspend fun resolveChoices(
        query: AgendaQuery,
        previous: MyPlateBoardPage,
        page: CollectionPage<AgendaBoardOption>,
        owner: CollectionOwner,
    ): Outcome<MyPlateBoardRead> {
        val choices = listOfNotNull(previous.selected, previous.draftSelected).distinctBy { it.identity }
        var resolved = emptyMap<Int, MyPlateBoardOption?>()
        for (choice in choices) {
            currentCoroutineContext().ensureActive()
            val request = AgendaBoardWindowQuery(query.copy(query = ""), page.collectionVersion, anchorBoardId = choice.identity.boardId)
            when (val point = repository.boardWindow(request, expectedOwner = owner)) {
                is Outcome.Success -> {
                    val board = point.value.items.first()
                    resolved =
                        resolved +
                        (
                            board.id to
                                MyPlateBoardOption(MyPlateBoardIdentity(board.workspaceId, board.id), board.name, board.workspaceName)
                        )
                }
                is Outcome.Failure -> {
                    if (point.error !is AppError.NotFound) return point
                    val proof = repository.boardWindow(request.copy(anchorBoardId = null), expectedOwner = owner)
                    if (proof is Outcome.Failure) return Outcome.Failure(AppError.Access("Selected board access could not be confirmed."))
                    resolved = resolved + (choice.identity.boardId to null)
                }
            }
        }
        return Outcome.Success(MyPlateBoardRead(page, choices = resolved))
    }
}
