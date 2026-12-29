package com.johnsontech.kanbantasker.core.auth

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceExportTransferTest {
    private val origin = "http://127.0.0.1:51470"
    private val link = "$origin/transfers?grant=abc-123_Z"
    private val installation =
        EnvironmentConfig(
            name = "community",
            apiBaseUrl = "$origin/",
            webBaseUrl = "http://127.0.0.1:51472/",
            applicationId = "org.example.boards.community",
            versionName = "test",
            playBillingEnabled = false,
        )

    @Test
    fun permitsTheSelfHostedTransferForTheConfiguredLoopbackPort() {
        assertTrue(installation.isCommunityExportTransfer(link))
        assertTrue(installation.copy(apiBaseUrl = origin).isCommunityExportTransfer(link))
        assertTrue(installation.copy(apiBaseUrl = "http://127.0.0.1").isCommunityExportTransfer(link.replace(":51470", "")))
        val custom = installation.copy(apiBaseUrl = "http://127.0.0.1:5010/")
        assertTrue(custom.isCommunityExportTransfer(link.replace("51470", "5010")))
    }

    @Test
    fun managedAndRemoteInstallationsCannotUseTheCommunityException() {
        for (name in listOf("staging", "production", "development", "stagingPlayLocal")) {
            assertFalse(installation.copy(name = name).isCommunityExportTransfer(link))
        }
        for (url in listOf("https://api.example.invalid", "https://127.0.0.1:51470", "http://10.0.2.2:51470")) {
            val other = installation.copy(apiBaseUrl = url)
            assertFalse(other.isCommunityExportTransfer(link))
            assertFalse(other.isCommunityExportTransfer(link.replace(origin, url)))
        }
    }

    @Test
    fun rejectsOtherOriginsPathsAndMalformedTransferLinks() {
        val rejected =
            listOf(
                link.replace("51470", "51471"),
                link.replace("127.0.0.1", "localhost"),
                link.replace("transfers", "signin"),
                "$origin/transfers?grant=",
                "$link&redirect=other",
                "$link#extra",
                "$link/path",
            )
        for (url in rejected) {
            assertFalse(installation.isCommunityExportTransfer(url))
        }
    }
}
