package com.johnsontech.kanbantasker.core.auth

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.johnsontech.kanbantasker.core.model.ListConversionRecovery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class EncryptedListConversionRecoveryInstrumentedTest {
    @Test
    fun realKeystoreEnvelopeSurvivesDataStoreRecreationAndRemainsOwnerIsolated() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            check(context.packageName == "com.johnsontech.kanbantasker.core.auth.test")
            val file = context.dataStoreFile("conversion_native_test_${UUID.randomUUID()}.pb")
            var storageJob = SupervisorJob()

            fun store() =
                EncryptedListConversionRecoveryStore(
                    DataStoreFactory.create(
                        serializer = SessionEnvelopeSerializer,
                        scope = CoroutineScope(storageJob + Dispatchers.IO),
                        produceFile = { file },
                    ),
                    ListConversionRecoveryCipher(),
                )
            val marker =
                ListConversionRecovery(
                    operationId = UUID.randomUUID().toString(),
                    backend = "https://native-test.invalid/",
                    environment = "development",
                    accountId = 12,
                    workspaceId = 13,
                    listId = 14,
                    itemId = 15,
                    boardId = 16,
                    columnId = 17,
                    createdAtMillis = 1,
                )
            try {
                store().prepare(marker)
                storageJob.cancelAndJoin()
                assertFalse(file.readBytes().decodeToString().contains(marker.operationId))
                storageJob = SupervisorJob()
                val reopened = store()
                assertEquals(listOf(marker), reopened.read(marker.backend, marker.environment, marker.accountId))
                assertTrue(reopened.read(marker.backend, "staging", marker.accountId).isEmpty())
                assertTrue(reopened.read(marker.backend, marker.environment, marker.accountId + 1).isEmpty())
                reopened.resolve(marker.copy(columnId = 999))
                assertEquals(listOf(marker), reopened.read(marker.backend, marker.environment, marker.accountId))
                reopened.resolve(marker)
                assertTrue(reopened.read(marker.backend, marker.environment, marker.accountId).isEmpty())
            } finally {
                storageJob.cancelAndJoin()
                check(!file.exists() || file.delete())
            }
        }
}
