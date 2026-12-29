package com.johnsontech.kanbantasker.core.auth

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.protobuf.ByteString
import com.johnsontech.kanbantasker.core.auth.proto.SessionEnvelope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.io.InputStream

class SessionCorruptionRecoveryTest {
    @get:Rule val folder = TemporaryFolder(ApplicationProvider.getApplicationContext<Context>().cacheDir)

    @Test fun onlyTheDamagedSessionIsResetAndItsReplacementSurvivesReopening() =
        runBlocking {
            val session = folder.newFile("secure_session.pb").apply { writeBytes(byteArrayOf(0)) }
            val siblingBytes = byteArrayOf(1, 2, 3)
            val sibling = folder.newFile("deletion_recovery.pb").apply { writeBytes(siblingBytes) }
            val replacement = SessionEnvelope.newBuilder().setRefreshTokenCiphertext(ByteString.copyFromUtf8("fixture")).build()
            var job = SupervisorJob()

            fun open() = AuthProviders.createSessionDataStore(CoroutineScope(job + Dispatchers.IO)) { session }
            try {
                val store = open()
                assertEquals(SessionEnvelope.getDefaultInstance(), store.data.first())
                assertEquals(SessionEnvelope.getDefaultInstance(), SessionEnvelope.parseFrom(session.readBytes()))
                store.updateData { replacement }
                job.cancelAndJoin()
                job = SupervisorJob()
                assertEquals(replacement, open().data.first())
                assertArrayEquals(siblingBytes, sibling.readBytes())
            } finally {
                job.cancelAndJoin()
            }
        }

    @Test fun storageReadErrorsDoNotTriggerCorruptionReplacement() =
        runBlocking {
            val failure = IOException("read failed")
            val stream =
                object : InputStream() {
                    override fun read(): Int = throw failure
                }
            assertEquals(failure, runCatching { SessionEnvelopeSerializer.readFrom(stream) }.exceptionOrNull())
        }
}
