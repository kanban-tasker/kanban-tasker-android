package com.johnsontech.kanbantasker.core.auth

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import com.google.protobuf.InvalidProtocolBufferException
import com.johnsontech.kanbantasker.core.auth.proto.SessionEnvelope
import java.io.InputStream
import java.io.OutputStream

object SessionEnvelopeSerializer : Serializer<SessionEnvelope> {
    override val defaultValue: SessionEnvelope = SessionEnvelope.getDefaultInstance()

    override suspend fun readFrom(input: InputStream): SessionEnvelope =
        try {
            SessionEnvelope.parseFrom(input)
        } catch (error: InvalidProtocolBufferException) {
            throw when (val cause = error.unwrapIOException()) {
                error -> CorruptionException("Unable to read encrypted session envelope.", error)
                else -> cause
            }
        }

    override suspend fun writeTo(
        t: SessionEnvelope,
        output: OutputStream,
    ) {
        t.writeTo(output)
    }
}
