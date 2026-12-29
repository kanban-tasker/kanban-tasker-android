package com.johnsontech.kanbantasker.navigation

import androidx.navigation3.runtime.NavKey
import com.johnsontech.kanbantasker.feature.shell.AppRoute
import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationBackStackTest {
    @Test
    fun verifiedKoraTaskOpensExactNativeEditorOnceAndBackReturnsToSavedConversation() {
        val chat = AppRoute.KoraConversation(12)
        val stack: MutableList<NavKey> = mutableListOf(AppRoute.More, chat)
        val target =
            com.johnsontech.kanbantasker.feature.ai.KoraUiEffect
                .OpenTask(42, 61, 8)
        repeat(2) { stack.openVerifiedKoraTask(target) }
        assertEquals(listOf(AppRoute.More, chat, AppRoute.TaskEditor(42, 8, 61)), stack)
        stack.popNavigationDestination()
        assertEquals(listOf(AppRoute.More, chat), stack)
        stack.openVerifiedKoraTask(target)
        assertEquals(AppRoute.TaskEditor(42, 8, 61), stack.last())
    }

    @Test
    fun delayedKoraNavigationIsIgnoredAfterLeavingConversation() {
        val stack: MutableList<NavKey> = mutableListOf(AppRoute.More)
        stack.openVerifiedKoraTask(
            com.johnsontech.kanbantasker.feature.ai.KoraUiEffect
                .OpenTask(42, 61, 8),
        )
        assertEquals(listOf(AppRoute.More), stack)
    }

    @Test
    fun popNavigationDestinationKeepsTheRootDestination() {
        val backStack: MutableList<NavKey> = mutableListOf(AppRoute.Today)

        backStack.popNavigationDestination()

        assertEquals(listOf(AppRoute.Today), backStack)
    }

    @Test
    fun popNavigationDestinationRemovesOnlyTheCurrentDestination() {
        val backStack: MutableList<NavKey> = mutableListOf(AppRoute.More, AppRoute.Billing)

        backStack.popNavigationDestination()

        assertEquals(listOf(AppRoute.More), backStack)
    }

    @Test
    fun navigateToSingleDestinationDoesNotDuplicateTheCurrentCallbackTarget() {
        val backStack: MutableList<NavKey> = mutableListOf(AppRoute.More, AppRoute.AccountSettings)

        backStack.navigateToSingleDestination(AppRoute.AccountSettings)

        assertEquals(listOf(AppRoute.More, AppRoute.AccountSettings), backStack)
    }

    @Test
    fun navigateToSingleDestinationReturnsToAnExistingCallbackTarget() {
        val backStack: MutableList<NavKey> =
            mutableListOf(AppRoute.More, AppRoute.AccountSettings, AppRoute.Billing)

        backStack.navigateToSingleDestination(AppRoute.AccountSettings)

        assertEquals(listOf(AppRoute.More, AppRoute.AccountSettings), backStack)
    }
}
