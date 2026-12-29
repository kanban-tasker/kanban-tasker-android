package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.Board

internal sealed interface TodayQuickTaskResolution {
    data class OpenEditor(
        val board: Board,
    ) : TodayQuickTaskResolution

    data class ChooseBoard(
        val boards: List<Board>,
    ) : TodayQuickTaskResolution

    data object BoardRequired : TodayQuickTaskResolution
}

internal object TodayQuickTaskPolicy {
    fun resolve(
        boards: List<Board>,
        openSingleBoardDirectly: Boolean,
    ): TodayQuickTaskResolution =
        when (val resolution = AgendaQuickTaskPolicy.resolve(boards, openSingleBoardDirectly)) {
            AgendaQuickTaskResolution.BoardRequired -> TodayQuickTaskResolution.BoardRequired
            is AgendaQuickTaskResolution.OpenEditor -> TodayQuickTaskResolution.OpenEditor(resolution.board)
            is AgendaQuickTaskResolution.ChooseBoard -> TodayQuickTaskResolution.ChooseBoard(resolution.boards)
        }
}
