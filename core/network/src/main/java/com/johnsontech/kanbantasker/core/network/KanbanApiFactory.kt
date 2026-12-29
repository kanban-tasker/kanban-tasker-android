package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.domain.AccountDeletionRecoverySignals
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.ProtocolException
import java.util.concurrent.TimeUnit

// Only Kanban's first-party clients derive from this neutral base. Keep the same TLS
// socket factory as well as the pool, but never share auth policy or dispatcher slots.
class KanbanTransport {
    private val base = OkHttpClient()

    internal fun newClient(): OkHttpClient.Builder = base.newBuilder().dispatcher(Dispatcher())
}

class KanbanApiFactory(
    private val environment: EnvironmentConfig,
    private val tokenCoordinator: AuthTokenCoordinator,
    private val deletionSignals: AccountDeletionRecoverySignals? = null,
    private val transport: KanbanTransport = KanbanTransport(),
) {
    fun create(): KanbanApiService {
        val client = authenticatedHttpClient(environment, tokenCoordinator, deletionSignals, transport)
        val api =
            Retrofit
                .Builder()
                .baseUrl(environment.apiBaseUrl)
                .callFactory(AccountPinnedCallFactory(client, tokenCoordinator))
                .addConverterFactory(NetworkJson.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(KanbanApiService::class.java)
        return CapabilityObservingKanbanApiService(api, environment.apiBaseUrl, tokenCoordinator)
    }
}

class KanbanSessionApiFactory(
    private val environment: EnvironmentConfig,
    private val transport: KanbanTransport = KanbanTransport(),
) {
    fun create(): KanbanSessionApiService =
        Retrofit
            .Builder()
            .baseUrl(environment.apiBaseUrl)
            .client(sessionHttpClient(environment, transport))
            .addConverterFactory(NetworkJson.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(KanbanSessionApiService::class.java)
}

internal fun authenticatedHttpClient(
    environment: EnvironmentConfig,
    tokenCoordinator: AuthTokenCoordinator,
    deletionSignals: AccountDeletionRecoverySignals? = null,
    transport: KanbanTransport = KanbanTransport(),
): OkHttpClient =
    baseHttpClientBuilder(environment, transport)
        .addInterceptor(BearerTokenInterceptor(tokenCoordinator))
        .addInterceptor(EnvironmentAccessInterceptor(tokenCoordinator))
        .apply { deletionSignals?.let { addInterceptor(DeletionRecoveryInterceptor(it)) } }
        .authenticator(SessionAuthenticator(tokenCoordinator))
        .build()

internal fun sessionHttpClient(
    environment: EnvironmentConfig,
    transport: KanbanTransport = KanbanTransport(),
): OkHttpClient {
    val api = environment.apiBaseUrl.toHttpUrl()
    return baseHttpClientBuilder(environment, transport)
        // A 307 or 308 can replay a credential-bearing POST. Reject before following the redirect.
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            if (!request.url.sameOriginAs(api)) throw ProtocolException("Session request outside the API origin")
            val response = chain.proceed(request)
            if (response.isRedirect) {
                val destination = response.header("Location")?.let(request.url::resolve)
                if (destination != null && !destination.sameOriginAs(api)) {
                    response.close()
                    throw ProtocolException("Session redirect outside the API origin")
                }
            }
            response
        }.build()
}

private fun HttpUrl.sameOriginAs(api: HttpUrl): Boolean = scheme == api.scheme && host == api.host && port == api.port

private fun baseHttpClientBuilder(
    environment: EnvironmentConfig,
    transport: KanbanTransport,
): OkHttpClient.Builder {
    val logging = SafeHttpLoggingInterceptor(enabled = environment.name == "development")
    return transport
        .newClient()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(75, TimeUnit.SECONDS)
        .addInterceptor(logging)
}
