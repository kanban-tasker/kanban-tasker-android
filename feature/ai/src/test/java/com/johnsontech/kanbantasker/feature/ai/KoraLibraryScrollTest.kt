package com.johnsontech.kanbantasker.feature.ai

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AiRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AiConversationPageQuery
import com.johnsontech.kanbantasker.core.model.AiConversationSummary
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.InstantValue
import io.mockk.coEvery
import io.mockk.coJustRun
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class KoraLibraryScrollTest {
    @Test
    fun `held newest measurement rejects replaced workspace and reader`() =
        runTest {
            val admitted = outgoingState()
            val replacements =
                listOf(admitted.copy(workspaceId = 8), admitted.copy(messageReaderGeneration = 2))
            for (replacement in replacements) {
                val count = mutableStateOf(0)
                val list = scrollList(count)
                var current = admitted
                val pending = launch { scrollKoraTranscriptToNewest(list, admitted) { current } }
                try {
                    runCurrent()
                    assertFalse("The actual layout wait must be held", pending.isCompleted)
                    current = replacement
                    Snapshot.withMutableSnapshot { count.value = 3 }
                    runCurrent()
                    assertTrue("A released obsolete wait must finish", pending.isCompleted)
                    coVerify(exactly = 0) { list.scrollToItem(any(), any()) }
                } finally {
                    pending.cancelAndJoin()
                }
            }
        }

    @Test
    fun `held newest measurement scrolls once for the admitted owner`() =
        runTest {
            val admitted = outgoingState()
            val count = mutableStateOf(0)
            val list = scrollList(count)
            val pending = launch { scrollKoraTranscriptToNewest(list, admitted) { admitted } }
            try {
                runCurrent()
                assertFalse(pending.isCompleted)
                Snapshot.withMutableSnapshot { count.value = 3 }
                runCurrent()
                assertTrue(pending.isCompleted)
                coVerify(exactly = 1) { list.scrollToItem(2, 0) }
            } finally {
                pending.cancelAndJoin()
            }
        }

    @Test
    fun `hidden regional feature error does not stall newest transcript measurement`() =
        runTest {
            val admitted = outgoingState().copy(error = AppError.FeatureDenied("Unavailable"))
            val count = mutableStateOf(3)
            val list = scrollList(count)
            val pending = launch { scrollKoraTranscriptToNewest(list, admitted) { admitted } }
            try {
                runCurrent()
                assertTrue(pending.isCompleted)
                coVerify(exactly = 1) { list.scrollToItem(2, 0) }
            } finally {
                pending.cancelAndJoin()
            }
        }

    @Test
    fun `gesture during held measurement prevents automatic newest scroll`() =
        runTest {
            val admitted = outgoingState()
            val count = mutableStateOf(0)
            val scrolling = mutableStateOf(false)
            val list = scrollList(count, scrolling)
            val pending = launch { scrollKoraTranscriptToNewest(list, admitted) { admitted } }
            try {
                runCurrent()
                assertFalse(pending.isCompleted)
                Snapshot.withMutableSnapshot { scrolling.value = true }
                runCurrent()
                assertTrue(pending.isCompleted)
                coVerify(exactly = 0) { list.scrollToItem(any(), any()) }
            } finally {
                pending.cancelAndJoin()
            }
        }

    private fun outgoingState() =
        KoraUiState(
            workspaceId = 7,
            messageReaderGeneration = 1,
            pendingOutgoing = KoraOutgoingMessage("client-1", "Pending message"),
            sending = true,
        )

    private fun scrollList(
        count: MutableState<Int>,
        scrolling: MutableState<Boolean> = mutableStateOf(false),
    ): LazyListState {
        val layout = mockk<LazyListLayoutInfo>()
        every { layout.totalItemsCount } answers { count.value }
        val list = mockk<LazyListState>()
        every { list.layoutInfo } returns layout
        every { list.isScrollInProgress } answers { scrolling.value }
        every { list.firstVisibleItemIndex } returns 0
        every { list.firstVisibleItemScrollOffset } returns 0
        coJustRun { list.scrollToItem(any(), any()) }
        return list
    }

    @Test
    fun `dismissing a continuation failure does not automatically retry`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            try {
                val repository = mockk<AiRepository>()
                val workspaces = mockk<WorkspaceRepository>()
                every { repository.collectionOwner } returns MutableStateFlow(CollectionOwner("test", 1, 1, 1))
                every { workspaces.selectedWorkspaceId } returns MutableStateFlow(7)
                val date = InstantValue(Instant.parse("2026-10-04T00:00:00Z"))
                val rows = (1L..50L).reversed().map { AiConversationSummary(it, 7, null, "Conversation $it", date, date, date) }
                val first = Outcome.Success(CollectionPage(rows, "next", "v1", 1000))
                coEvery { repository.conversationWindow(7, AiConversationPageQuery(), any()) } returns first
                coEvery { repository.conversationWindow(7, AiConversationPageQuery(anchorConversationId = 50), any()) } returns first
                coEvery { repository.conversationWindow(7, AiConversationPageQuery(anchorConversationId = 1), any()) } returns
                    Outcome.Failure(AppError.Network("Offline"))
                val model = KoraLibraryViewModel(repository, workspaces)
                runCurrent()
                model.loadMore()
                runCurrent()
                model.dismissError()
                repeat(3) { model.loadMore() }
                runCurrent()
                coVerify(exactly = 1) { repository.conversationWindow(7, AiConversationPageQuery(anchorConversationId = 1), any()) }
                assertTrue(model.state.value.continuationPaused)
                model.refresh()
                runCurrent()
                model.loadMore()
                runCurrent()
                coVerify(exactly = 2) { repository.conversationWindow(7, AiConversationPageQuery(anchorConversationId = 1), any()) }
            } finally {
                Dispatchers.resetMain()
            }
        }
}
