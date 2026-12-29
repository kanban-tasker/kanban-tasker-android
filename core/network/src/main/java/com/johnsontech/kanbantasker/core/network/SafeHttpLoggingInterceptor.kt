package com.johnsontech.kanbantasker.core.network

import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Query names and values, headers, bodies and exception messages never enter development logs. */
internal class SafeHttpLoggingInterceptor(
    private val enabled: Boolean,
    private val logger: HttpLoggingInterceptor.Logger = HttpLoggingInterceptor.Logger.DEFAULT,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        if (!enabled) return chain.proceed(chain.request())
        val request = chain.request()
        val route = "${request.method} ${request.url.encodedPath}"
        val started = System.nanoTime()
        logger.log("--> $route")
        try {
            val response = chain.proceed(request)
            val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
            logger.log("<-- ${response.code} $route (${elapsed}ms)")
            return response
        } catch (error: IOException) {
            logger.log("<-- failed $route (${error.javaClass.simpleName})")
            throw error
        }
    }
}
