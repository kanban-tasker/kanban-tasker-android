package com.johnsontech.kanbantasker.core.auth

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import com.johnsontech.kanbantasker.core.auth.proto.SessionEnvelope
import com.johnsontech.kanbantasker.core.domain.AccountDeletionRecoveryStore
import com.johnsontech.kanbantasker.core.domain.DeletedAccountSessionCleaner
import com.johnsontech.kanbantasker.core.domain.ListConversionRecoveryStore
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.network.AuthTokenCoordinator
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AuthBindings {
    @Binds @Singleton
    abstract fun sessionRepository(implementation: DefaultSessionRepository): SessionRepository

    @Binds @Singleton
    abstract fun deletedSessionCleaner(implementation: DefaultSessionRepository): DeletedAccountSessionCleaner

    @Binds @Singleton
    abstract fun tokenCoordinator(implementation: DefaultSessionRepository): AuthTokenCoordinator

    @Binds @Singleton
    abstract fun microsoftSignInClient(implementation: DefaultMicrosoftSignInClient): MicrosoftSignInClient

    @Binds @Singleton
    abstract fun googleSignInClient(implementation: DefaultGoogleSignInClient): GoogleSignInClient

    @Binds @Singleton
    abstract fun authDiagnostics(implementation: LogcatAuthDiagnostics): AuthDiagnostics
}

@Module
@InstallIn(SingletonComponent::class)
object AuthProviders {
    @Provides @Singleton
    fun listConversionRecoveryStore(
        @ApplicationContext context: Context,
        cipher: ListConversionRecoveryCipher,
    ): ListConversionRecoveryStore =
        EncryptedListConversionRecoveryStore(
            DataStoreFactory.create(
                serializer = SessionEnvelopeSerializer,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
                produceFile = { context.dataStoreFile("list_conversion_recovery.pb") },
            ),
            cipher,
        )

    @Provides @Singleton
    fun deletionRecoveryStore(
        @ApplicationContext context: Context,
        cipher: DeletionRecoveryCipher,
    ): AccountDeletionRecoveryStore =
        EncryptedDeletionRecoveryStore(
            DataStoreFactory.create(
                serializer = SessionEnvelopeSerializer,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
                produceFile = { context.dataStoreFile("deletion_recovery.pb") },
            ),
            cipher,
        )

    @Provides @Singleton
    fun errorMapper(): NetworkErrorMapper = NetworkErrorMapper()

    @Provides
    @Singleton
    fun sessionDataStore(
        @ApplicationContext context: Context,
    ): DataStore<SessionEnvelope> =
        createSessionDataStore(CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
            context.dataStoreFile("secure_session.pb")
        }

    internal fun createSessionDataStore(
        scope: CoroutineScope,
        produceFile: () -> File,
    ): DataStore<SessionEnvelope> =
        DataStoreFactory.create(
            serializer = SessionEnvelopeSerializer,
            corruptionHandler = ReplaceFileCorruptionHandler { SessionEnvelopeSerializer.defaultValue },
            scope = scope,
            produceFile = produceFile,
        )
}
