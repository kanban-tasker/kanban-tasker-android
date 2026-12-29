package com.johnsontech.kanbantasker.core.auth

import android.util.Log
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.microsoft.identity.client.exception.MsalException
import com.microsoft.identity.client.exception.MsalServiceException
import retrofit2.HttpException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LogcatAuthDiagnostics
    @Inject
    constructor(
        private val environment: EnvironmentConfig,
    ) : AuthDiagnostics {
        override fun providerFailure(
            stage: String,
            error: Throwable,
        ) {
            val fields = commonFields(stage, error)
            if (error is MsalException) {
                fields["provider_error"] = error.errorCode.orEmpty()
                fields["provider_suberror"] = error.subErrorCode.orEmpty()
                fields["correlation_id"] = error.correlationId.orEmpty()
                fields["cli_error"] = error.cliTelemErrorCode.orEmpty()
                fields["cli_suberror"] = error.cliTelemSubErrorCode.orEmpty()
            }
            if (error is MsalServiceException) fields["http_status"] = error.httpStatusCode.toString()
            write("auth_provider_failed", fields)
        }

        override fun sessionFailure(
            stage: String,
            error: Throwable,
            mappedError: AppError,
        ) {
            val fields = commonFields(stage, error)
            fields["app_error"] = mappedError::class.java.simpleName
            if (error is HttpException) fields["http_status"] = error.code().toString()
            write("auth_session_failed", fields)
        }

        private fun commonFields(
            stage: String,
            error: Throwable,
        ): MutableMap<String, String> =
            mutableMapOf(
                "environment" to environment.name,
                "stage" to stage,
                "exception" to error::class.java.simpleName,
            )

        private fun write(
            event: String,
            fields: Map<String, String>,
        ) {
            val details =
                fields
                    .filterValues(String::isNotBlank)
                    .toSortedMap()
                    .entries
                    .joinToString(separator = "; ") { (key, value) -> "$key=${sanitize(value)}" }
            Log.w(TAG, "$event. $details")
        }

        private fun sanitize(value: String): String =
            value
                .replace('\n', ' ')
                .replace('\r', ' ')
                .take(MAX_FIELD_LENGTH)

        private companion object {
            const val TAG = "KanbanAuth"
            const val MAX_FIELD_LENGTH = 160
        }
    }
