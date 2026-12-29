package com.johnsontech.kanbantasker

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.johnsontech.kanbantasker.core.notifications.PushRegistrationCoordinator
import com.johnsontech.kanbantasker.session.AccountLifecycleCoordinator
import com.johnsontech.kanbantasker.widget.TodayWidgetCoordinator
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class KanbanTaskerApplication :
    Application(),
    Configuration.Provider {
    @Inject lateinit var pushRegistrationCoordinator: PushRegistrationCoordinator

    @Inject lateinit var todayWidgetCoordinator: TodayWidgetCoordinator

    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var accountLifecycleCoordinator: AccountLifecycleCoordinator

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        accountLifecycleCoordinator.start()
        if (initializeFirebase()) pushRegistrationCoordinator.start()
        todayWidgetCoordinator.start()
    }

    private fun initializeFirebase(): Boolean {
        if (FirebaseApp.getApps(this).isNotEmpty()) return true
        val options = firebaseOptions() ?: return false
        FirebaseApp.initializeApp(this, options)
        return true
    }

    private fun firebaseOptions(): FirebaseOptions? {
        if (
            BuildConfig.FIREBASE_APPLICATION_ID.isBlank() ||
            !FIREBASE_API_KEY_PATTERN.matches(BuildConfig.FIREBASE_API_KEY)
        ) {
            return null
        }
        return FirebaseOptions
            .Builder()
            .setApplicationId(BuildConfig.FIREBASE_APPLICATION_ID)
            .setApiKey(BuildConfig.FIREBASE_API_KEY)
            .apply {
                BuildConfig.FIREBASE_PROJECT_ID.takeIf(String::isNotBlank)?.let(::setProjectId)
                BuildConfig.FIREBASE_SENDER_ID.takeIf(String::isNotBlank)?.let(::setGcmSenderId)
            }.build()
    }

    private companion object {
        val FIREBASE_API_KEY_PATTERN = Regex("^AIza[0-9A-Za-z_-]{35}$")
    }
}
