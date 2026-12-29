package com.johnsontech.kanbantasker.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class IncomingTaskLinkCoordinatorTest {
    private val target = AppTaskDeepLink(7, 8, 9)
    private val denied = Outcome.Failure(AppError.Access("private diagnostics"))

    @Test
    fun successfulLinkHasOnlyItsExactTarget() {
        val coordinator = IncomingTaskLinkCoordinator()
        coordinator.request(7, 9)
        val request = requireNotNull(coordinator.begin())
        coordinator.publish(request, Outcome.Success(target), true)
        val current = target.copy(requestId = request.generation)
        assertEquals(current, coordinator.target.value)
        assertNull(coordinator.failure.value)
        assertNull(coordinator.begin())
        coordinator.consumeTarget(current.copy())
        assertNull(coordinator.target.value)
    }

    @Test
    fun unavailableLinkHasFeedbackAndNoNavigation() {
        val coordinator = IncomingTaskLinkCoordinator()
        coordinator.request(7, 9)
        coordinator.publish(requireNotNull(coordinator.begin()), denied, true)
        assertNull(coordinator.target.value)
        assertEquals("This task or its workspace is no longer available to this account.", coordinator.failure.value?.message)
        assertNull(coordinator.begin())
    }

    @Test
    fun repeatedBeginKeepsTheInflightRequestValid() {
        val coordinator = IncomingTaskLinkCoordinator()
        coordinator.request(7, 9)
        val first = requireNotNull(coordinator.begin())
        val repeated = requireNotNull(coordinator.begin())
        assertEquals(first, repeated)
        coordinator.publish(first, Outcome.Success(target), true)
        assertEquals(target.copy(requestId = first.generation), coordinator.target.value)
        coordinator.publish(repeated, denied, true)
        assertNull(coordinator.failure.value)
        assertNull(coordinator.begin())
    }

    @Test
    fun supersededRequestCannotPublishFailureOrNavigation() {
        val coordinator = IncomingTaskLinkCoordinator()
        coordinator.request(7, 9)
        val stale = requireNotNull(coordinator.begin())
        coordinator.request(7, 10)
        coordinator.publish(stale, denied, true)
        coordinator.publish(stale, Outcome.Success(target), true)
        assertNull(coordinator.failure.value)
        assertNull(coordinator.target.value)
        assertEquals(7 to 10, coordinator.begin()?.target)
    }

    @Test
    fun accessInvalidationRejectsInflightResultAndRetainsRequestForFreshValidation() {
        val coordinator = IncomingTaskLinkCoordinator()
        coordinator.request(7, 9)
        val stale = requireNotNull(coordinator.begin())
        coordinator.invalidatePresentation()
        coordinator.publish(stale, denied, true)
        coordinator.publish(stale, Outcome.Success(target), true)
        assertNull(coordinator.failure.value)
        assertNull(coordinator.target.value)
        assertNotNull(coordinator.begin())
    }

    @Test
    fun changedSessionCannotPublishEitherResult() {
        val coordinator = IncomingTaskLinkCoordinator()
        coordinator.request(7, 9)
        val request = requireNotNull(coordinator.begin())
        coordinator.publish(request, denied, false)
        coordinator.publish(request, Outcome.Success(target), false)
        assertNull(coordinator.failure.value)
        assertNull(coordinator.target.value)
    }

    @Test
    fun dismissingOldFailureDoesNotDismissNewAttempt() {
        val coordinator = IncomingTaskLinkCoordinator()
        coordinator.request(7, 9)
        coordinator.publish(requireNotNull(coordinator.begin()), denied, true)
        val old = requireNotNull(coordinator.failure.value)
        coordinator.request(7, 9)
        assertNull(coordinator.failure.value)
        coordinator.publish(requireNotNull(coordinator.begin()), denied, true)
        coordinator.consumeFailure(old)
        val current = requireNotNull(coordinator.failure.value)
        coordinator.consumeFailure(current)
        assertNull(coordinator.failure.value)
    }

    @Test
    fun oldTargetConsumptionDoesNotClearNewEqualTarget() {
        val coordinator = IncomingTaskLinkCoordinator()
        coordinator.request(7, 9)
        coordinator.publish(requireNotNull(coordinator.begin()), Outcome.Success(target), true)
        val old = requireNotNull(coordinator.target.value)
        coordinator.request(7, 9)
        coordinator.publish(requireNotNull(coordinator.begin()), Outcome.Success(target.copy()), true)
        val next = requireNotNull(coordinator.target.value)
        assertEquals(old.taskId, next.taskId)
        org.junit.Assert.assertNotEquals(old.requestId, next.requestId)
        coordinator.consumeTarget(old.copy())
        assertEquals(next, coordinator.target.value)
        coordinator.consumeTarget(next.copy())
        assertNull(coordinator.target.value)
    }
}
