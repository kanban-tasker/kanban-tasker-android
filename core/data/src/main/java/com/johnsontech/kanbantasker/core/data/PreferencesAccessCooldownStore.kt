package com.johnsontech.kanbantasker.core.data

import android.content.Context
import android.content.SharedPreferences
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PreferencesAccessCooldownStore private constructor(
    private val context: Context,
    private val scope: String,
) : AccessCooldownStore {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        environment: EnvironmentConfig,
    ) : this(
        context,
        MessageDigest
            .getInstance("SHA-256")
            .digest("${environment.name}|${environment.apiBaseUrl.trimEnd('/')}".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) },
    )

    internal fun forPlayCheckout(): AccessCooldownStore = PreferencesAccessCooldownStore(context, "play-checkout:$scope")

    override suspend fun read(accountId: Int): Long? =
        accessPreferences { preferences ->
            val value = preferences.all[key(accountId)]
            if (value != null && value !is Long) throw AccessCooldownStorageException()
            value as? Long
        }

    override suspend fun write(
        accountId: Int,
        deadlineEpochMillis: Long,
    ) {
        accessPreferences { preferences ->
            val editor = preferences.edit()
            val now = System.currentTimeMillis()
            preferences.all.forEach { (key, value) ->
                if (value !is Long || value <= now) editor.remove(key)
            }
            if (!editor.putLong(key(accountId), deadlineEpochMillis).commit()) {
                throw AccessCooldownStorageException()
            }
        }
    }

    private suspend fun <T> accessPreferences(action: (SharedPreferences) -> T): T =
        withContext(Dispatchers.IO) {
            try {
                action(context.getSharedPreferences("access_refresh_cooldown", Context.MODE_PRIVATE))
            } catch (error: CancellationException) {
                throw error
            } catch (error: IllegalStateException) {
                throw AccessCooldownStorageException(error)
            } catch (error: SecurityException) {
                throw AccessCooldownStorageException(error)
            }
        }

    private fun key(accountId: Int) = "$scope:$accountId"
}
