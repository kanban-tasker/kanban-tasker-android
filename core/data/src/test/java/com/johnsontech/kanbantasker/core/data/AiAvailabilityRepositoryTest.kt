package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AiAvailability
import com.johnsontech.kanbantasker.core.network.AiAvailabilityApi
import com.johnsontech.kanbantasker.core.network.AiAvailabilityDto
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class AiAvailabilityRepositoryTest {
    private val api = mockk<AiAvailabilityApi>()
    private val repository = DefaultAiAvailabilityRepository(api)

    @Test
    fun `malformed decisions and network failures cannot allow new work`() =
        runTest {
            for (response in listOf(AiAvailabilityDto(true, "denied", "v1"), AiAvailabilityDto(true, null, ""))) {
                coEvery { api.check() } returns response
                assertEquals(AiAvailability.Unavailable, repository.check())
            }
            coEvery { api.check() } throws IOException("fixture")
            assertEquals(AiAvailability.Unavailable, repository.check())
        }

    @Test
    fun `fresh checks can change decision without changing account or credits`() =
        runTest {
            coEvery { api.check() } returnsMany
                listOf(
                    AiAvailabilityDto(true, null, "v1"),
                    AiAvailabilityDto(false, "ai_region_unsupported", "v1"),
                )
            assertEquals(true, repository.check().available)
            assertEquals("ai_region_unsupported", repository.check().reason)
        }
}
