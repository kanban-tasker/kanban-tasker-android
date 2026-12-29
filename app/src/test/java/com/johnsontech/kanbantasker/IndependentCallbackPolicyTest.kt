package com.johnsontech.kanbantasker

import com.johnsontech.kanbantasker.navigation.MobileCallbackFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IndependentCallbackPolicyTest {
    @Test
    fun verifiedTodoDoesNotDependOnApple() {
        assertTrue(independentCallbackAllowed("microsoft_todo", verified = true, appleEnabled = false))
        MobileCallbackFlow.entries.filterNot { it == MobileCallbackFlow.MicrosoftTodo }.forEach {
            assertFalse(independentCallbackAllowed(it.wireValue, verified = true, appleEnabled = false))
        }
    }

    @Test
    fun everyCallbackRequiresVerificationAndAKnownFlow() {
        MobileCallbackFlow.entries.forEach {
            assertFalse(independentCallbackAllowed(it.wireValue, verified = false, appleEnabled = true))
            assertTrue(independentCallbackAllowed(it.wireValue, verified = true, appleEnabled = true))
        }
        assertFalse(independentCallbackAllowed(null, verified = true, appleEnabled = true))
        assertFalse(independentCallbackAllowed("other", verified = true, appleEnabled = true))
    }
}
