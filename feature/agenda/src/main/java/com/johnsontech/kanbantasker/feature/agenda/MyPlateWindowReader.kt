package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.GroupedAgendaRepository
import com.johnsontech.kanbantasker.core.model.AgendaGroupSummary
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.GroupedAgendaQuery
import com.johnsontech.kanbantasker.core.model.GroupedAgendaRead
import com.johnsontech.kanbantasker.core.model.KanbanTask
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class MyPlateRefresh(
    val content: MyPlatePagedContent,
    val missingGroups: Set<String> = emptySet(),
    val missingTasks: Map<String, Set<Int>> = emptyMap(),
)

internal data class MyPlateBoundary(
    val key: String? = null,
    val groups: CollectionPage<AgendaGroupSummary>? = null,
    val tasks: CollectionPage<KanbanTask>? = null,
    val previews: Map<String, CollectionPage<KanbanTask>> = emptyMap(),
) {
    fun publish(
        previous: MyPlatePagedContent,
        preceding: Boolean,
    ): MyPlatePagedContent? {
        if (key != null) return previous.acceptTasks(key, requireNotNull(tasks), preceding)
        val accepted = previous.acceptGroups(requireNotNull(groups), preceding) ?: return null
        val keys = accepted.groups.map { it.key }.toSet()
        return accepted.copy(tasks = (previews + accepted.tasks).filterKeys { it in keys })
    }
}

/** Paired preview on first admission; real-ID refill of only the ten retained groups thereafter. */
internal class MyPlateWindowReader(
    private val repository: GroupedAgendaRepository,
) {
    suspend fun boundary(
        content: MyPlatePagedContent,
        key: String?,
        preceding: Boolean,
        owner: CollectionOwner,
    ): Outcome<MyPlateBoundary> {
        val result = if (key == null) headerBoundary(content, preceding, owner) else taskBoundary(content, key, preceding, owner)
        if (result !is Outcome.Failure || result.error !is AppError.NotFound) return result
        val proof = confirm(content.query, owner)
        return if (proof is Outcome.Failure) {
            proof
        } else {
            Outcome.Failure(
                AppError.Conflict("The My Plate anchor changed.", "paging_collection_changed"),
            )
        }
    }

    private suspend fun headerBoundary(
        content: MyPlatePagedContent,
        preceding: Boolean,
        owner: CollectionOwner,
    ): Outcome<MyPlateBoundary> {
        val incoming = content.headerCapacity(preceding)
        require(incoming > 0)
        val query =
            content.query.copy(
                anchorGroupKey =
                    content.groups
                        .lastOrNull()
                        ?.key
                        .takeUnless { preceding },
                beforeGroupKey =
                    content.groups
                        .firstOrNull()
                        ?.key
                        .takeIf { preceding },
                pageSize = incoming + if (preceding) 0 else 1,
            )
        val result = repository.groups(query, expectedOwner = owner)
        if (result is Outcome.Failure) return result
        val page = (result as Outcome.Success).value
        var previews = emptyMap<String, CollectionPage<KanbanTask>>()
        for (group in page.items.filter { next -> content.groups.none { it.key == next.key } }) {
            val preview = repository.tasks(content.query.copy(pageSize = 8), group.key, null, owner)
            if (preview is Outcome.Failure) return preview
            val tasks = (preview as Outcome.Success).value
            require(tasks.totalCount == group.totalCount)
            previews = previews + (group.key to tasks)
        }
        return Outcome.Success(MyPlateBoundary(groups = page, previews = previews))
    }

    private suspend fun taskBoundary(
        content: MyPlatePagedContent,
        key: String,
        preceding: Boolean,
        owner: CollectionOwner,
    ): Outcome<MyPlateBoundary> {
        val page = content.tasks.getValue(key)
        val query =
            content.query.copy(
                anchorTaskId =
                    page.items
                        .lastOrNull()
                        ?.id
                        .takeUnless { preceding },
                beforeTaskId =
                    page.items
                        .firstOrNull()
                        ?.id
                        .takeIf { preceding },
                pageSize = 50,
            )
        return when (val result = repository.tasks(query, key, null, owner)) {
            is Outcome.Failure -> result
            is Outcome.Success -> Outcome.Success(MyPlateBoundary(key = key, tasks = result.value))
        }
    }

    suspend fun read(
        query: GroupedAgendaQuery,
        previous: MyPlatePagedContent?,
        owner: CollectionOwner,
    ): Outcome<MyPlateRefresh> {
        if (previous == null) return initial(query, owner)
        val summary = repository.summary(query, owner)
        if (summary is Outcome.Failure) return summary
        val version = (summary as Outcome.Success).value
        val pinned = query.copy(collectionVersion = version.collectionVersion)
        val groups = headerPage(pinned, previous, owner)
        if (groups is Outcome.Failure) return groups
        val header = (groups as Outcome.Success).value
        return when (val checked = repository.confirmMissingGroups(pinned, previous, header, owner)) {
            is Outcome.Failure -> checked
            is Outcome.Success -> refreshContent(pinned, previous, checked.value, version, owner)
        }
    }

    private suspend fun refreshContent(
        query: GroupedAgendaQuery,
        previous: MyPlatePagedContent,
        header: HeaderRead,
        version: com.johnsontech.kanbantasker.core.model.GroupedAgendaSummary,
        owner: CollectionOwner,
    ): Outcome<MyPlateRefresh> {
        var content =
            MyPlatePagedContent(
                query,
                version,
                header.page.items,
                header.page.nextCursor,
                requireNotNull(header.page.totalCount),
                emptyMap(),
                headerPosition =
                    MyPlateWindowPosition(
                        hasEarlier = previous.headerPosition.hasEarlier,
                        hasMore =
                            header.page.nextCursor != null,
                    ),
            )
        var missing = emptyMap<String, Set<Int>>()
        for (group in header.page.items) {
            currentCoroutineContext().ensureActive()
            val old = previous.tasks[group.key]
            val page = taskPage(query, group.key, old, previous.taskPositions[group.key], owner)
            if (page is Outcome.Failure) return page
            val accepted = (page as Outcome.Success).value
            content =
                content.copy(
                    tasks = content.tasks + (group.key to accepted.page),
                    taskPositions =
                        content.taskPositions +
                            (
                                group.key to
                                    MyPlateWindowPosition(
                                        hasEarlier = previous.taskPositions[group.key]?.hasEarlier == true,
                                        hasMore =
                                            accepted.page.nextCursor != null,
                                    )
                            ),
                )
            if (accepted.missing != null) missing = missing + (group.key to setOf(accepted.missing))
        }
        return Outcome.Success(MyPlateRefresh(content, header.missing, missing))
    }

    private suspend fun initial(
        query: GroupedAgendaQuery,
        owner: CollectionOwner,
    ): Outcome<MyPlateRefresh> =
        when (val result = repository.view(query, expectedOwner = owner)) {
            is Outcome.Failure -> result
            is Outcome.Success -> Outcome.Success(MyPlateRefresh((result.value as GroupedAgendaRead.Paged).toContent(query)))
        }

    private suspend fun headerPage(
        query: GroupedAgendaQuery,
        previous: MyPlatePagedContent,
        owner: CollectionOwner,
    ): Outcome<HeaderRead> {
        val anchor =
            previous.groups
                .firstOrNull()
                ?.key
                .takeIf { previous.headerPosition.hasEarlier }
        val request = query.copy(anchorGroupKey = anchor, pageSize = MY_PLATE_HEADER_LIMIT)
        val result = repository.groups(request, expectedOwner = owner)
        if (result !is Outcome.Failure || result.error !is AppError.NotFound || anchor == null) return result.headerRead()
        return recoverHeaders(query, previous, owner)
    }

    private suspend fun recoverHeaders(
        query: GroupedAgendaQuery,
        previous: MyPlatePagedContent,
        owner: CollectionOwner,
    ): Outcome<HeaderRead> {
        val anchor = requireNotNull(previous.groups.firstOrNull()?.key)
        val proof = confirm(query, owner)
        if (proof is Outcome.Failure) return proof
        val neighbor =
            previous.groups
                .drop(1)
                .firstOrNull()
                ?.key
        if (neighbor == null) {
            return repository.groups(query.copy(pageSize = MY_PLATE_HEADER_LIMIT), expectedOwner = owner).headerRead(setOf(anchor))
        }
        val before = repository.groups(query.copy(beforeGroupKey = neighbor, pageSize = 1), expectedOwner = owner)
        if (before is Outcome.Failure) return repository.confirmRecoveryFailure(before, query, owner)
        val replacement =
            (before as Outcome.Success)
                .value.items
                .lastOrNull()
                ?.key ?: neighbor
        val recovered =
            repository.groups(
                query.copy(anchorGroupKey = replacement, pageSize = MY_PLATE_HEADER_LIMIT),
                expectedOwner = owner,
            )
        return when (recovered) {
            is Outcome.Failure -> repository.confirmRecoveryFailure(recovered, query, owner)
            is Outcome.Success -> recovered.headerRead(setOf(anchor))
        }
    }

    private suspend fun taskPage(
        query: GroupedAgendaQuery,
        key: String,
        previous: CollectionPage<KanbanTask>?,
        position: MyPlateWindowPosition<Int>?,
        owner: CollectionOwner,
    ): Outcome<TaskRead> {
        val anchor =
            previous
                ?.items
                ?.firstOrNull()
                ?.id
                .takeIf { position?.hasEarlier == true }
        val request = query.copy(anchorTaskId = anchor, pageSize = if (previous == null) 8 else 50)
        val result = repository.tasks(request, key, null, owner)
        if (result is Outcome.Success) {
            val filled = refill(request, key, result.value, previous?.items?.size ?: 8, owner)
            if (filled is Outcome.Failure) return filled
            return confirmMissingViewport(query, key, (filled as Outcome.Success).value, position?.first, owner)
        }
        if ((result as Outcome.Failure).error !is AppError.NotFound || anchor == null) return result
        return recoverTask(query, key, previous, position, owner)
    }

    private suspend fun recoverTask(
        query: GroupedAgendaQuery,
        key: String,
        previous: CollectionPage<KanbanTask>?,
        position: MyPlateWindowPosition<Int>?,
        owner: CollectionOwner,
    ): Outcome<TaskRead> {
        val anchor = requireNotNull(previous?.items?.firstOrNull()?.id)
        val proof = confirm(query, owner)
        if (proof is Outcome.Failure) return proof
        val neighbor = survivingTask(previous, position, anchor)
        val replacement = query.copy(anchorTaskId = neighbor, pageSize = 50)
        val recovered = repository.tasks(replacement, key, null, owner)
        if (recovered is Outcome.Failure) return repository.confirmRecoveryFailure(recovered, query, owner)
        val filled = refill(replacement, key, (recovered as Outcome.Success).value, previous?.items?.size ?: 50, owner)
        return when (filled) {
            is Outcome.Failure -> filled
            is Outcome.Success -> Outcome.Success(filled.value.copy(missing = anchor))
        }
    }

    private suspend fun refill(
        query: GroupedAgendaQuery,
        key: String,
        first: CollectionPage<KanbanTask>,
        size: Int,
        owner: CollectionOwner,
    ): Outcome<TaskRead> {
        var page = first
        val seen = mutableSetOf<String>()
        repeat(5) {
            currentCoroutineContext().ensureActive()
            val cursor = page.nextCursor ?: return Outcome.Success(TaskRead(page))
            if (page.items.size >= size.coerceAtMost(MY_PLATE_TASK_LIMIT)) return Outcome.Success(TaskRead(page))
            check(seen.add(cursor))
            val result = repository.tasks(query, key, cursor, owner)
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
        return Outcome.Success(TaskRead(page))
    }

    private suspend fun confirmMissingViewport(
        query: GroupedAgendaQuery,
        key: String,
        read: TaskRead,
        visible: Int?,
        owner: CollectionOwner,
    ): Outcome<TaskRead> {
        if (visible == null || read.page.items.any { it.id == visible }) return Outcome.Success(read)
        val point = repository.tasks(query.copy(anchorTaskId = visible, pageSize = 1), key, null, owner)
        if (point is Outcome.Success) return Outcome.Success(read)
        if ((point as Outcome.Failure).error !is AppError.NotFound) return point
        val proof = confirm(query, owner)
        return if (proof is Outcome.Failure) proof else Outcome.Success(read.copy(missing = visible))
    }

    suspend fun confirm(
        query: GroupedAgendaQuery,
        owner: CollectionOwner,
    ): Outcome<Unit> =
        when (
            val proof =
                repository.summary(
                    query.copy(anchorGroupKey = null, beforeGroupKey = null, anchorTaskId = null, beforeTaskId = null),
                    owner,
                )
        ) {
            is Outcome.Success -> Outcome.Success(Unit)
            is Outcome.Failure -> Outcome.Failure(AppError.Access("My Plate access could not be confirmed. Refresh to try again."))
        }
}

private data class HeaderRead(
    val page: CollectionPage<AgendaGroupSummary>,
    val missing: Set<String> = emptySet(),
)

private data class TaskRead(
    val page: CollectionPage<KanbanTask>,
    val missing: Int? = null,
)

private suspend fun GroupedAgendaRepository.confirmMissingGroups(
    query: GroupedAgendaQuery,
    previous: MyPlatePagedContent,
    read: HeaderRead,
    owner: CollectionOwner,
): Outcome<HeaderRead> {
    val protected = previous.headerPosition.visible + setOfNotNull(previous.taskPin?.first)
    val uncovered =
        protected -
            read.page.items
                .map { it.key }
                .toSet() - read.missing
    var missing = read.missing
    for (key in uncovered) {
        currentCoroutineContext().ensureActive()
        val point = groups(query.copy(anchorGroupKey = key, pageSize = 1), expectedOwner = owner)
        if (point is Outcome.Success) continue
        if ((point as Outcome.Failure).error !is AppError.NotFound) return point
        val proof = summary(query, owner)
        if (proof is Outcome.Failure) return Outcome.Failure(AppError.Access("My Plate access could not be confirmed."))
        missing = missing + key
    }
    return Outcome.Success(read.copy(missing = missing))
}

private fun Outcome<CollectionPage<AgendaGroupSummary>>.headerRead(missing: Set<String> = emptySet()): Outcome<HeaderRead> =
    when (this) {
        is Outcome.Failure -> this
        is Outcome.Success -> Outcome.Success(HeaderRead(value, missing))
    }

private fun survivingTask(
    previous: CollectionPage<KanbanTask>?,
    position: MyPlateWindowPosition<Int>?,
    missing: Int,
): Int? =
    previous?.items?.firstOrNull { it.id != missing && it.id in position?.visible.orEmpty() }?.id
        ?: previous?.items?.firstOrNull { it.id != missing }?.id

private suspend fun GroupedAgendaRepository.confirmRecoveryFailure(
    failure: Outcome.Failure,
    query: GroupedAgendaQuery,
    owner: CollectionOwner,
): Outcome.Failure {
    if (failure.error !is AppError.NotFound) return failure
    return when (summary(query, owner)) {
        is Outcome.Success ->
            Outcome.Failure(AppError.Conflict("The protected My Plate window changed. Refresh to retry.", "paging_anchor_missing"))
        is Outcome.Failure -> Outcome.Failure(AppError.Access("My Plate access could not be confirmed. Refresh to try again."))
    }
}
