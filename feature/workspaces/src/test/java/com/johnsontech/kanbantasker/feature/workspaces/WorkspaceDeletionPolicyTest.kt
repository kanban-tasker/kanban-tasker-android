package com.johnsontech.kanbantasker.feature.workspaces

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.Workspace
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class WorkspaceDeletionPolicyTest {
    @Test
    fun `only an archived owner gets the permanent deletion action`() {
        val archived = InstantValue(Instant.EPOCH)

        assertTrue(canRequestPermanentDeletion(Workspace(1, "Owned", role = "Owner", archivedAt = archived)))
        assertFalse(canRequestPermanentDeletion(Workspace(2, "Active", role = "Owner")))
        assertFalse(canRequestPermanentDeletion(Workspace(3, "Member", role = "Member", archivedAt = archived)))
    }
}
