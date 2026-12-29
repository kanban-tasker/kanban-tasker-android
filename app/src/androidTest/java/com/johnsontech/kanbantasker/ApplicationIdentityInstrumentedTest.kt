package com.johnsontech.kanbantasker

import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ApplicationIdentityInstrumentedTest {
    @Test
    fun independentPackageAndAuthenticationStaySeparatedFromStoreIntegrations() {
        if (BuildConfig.ENVIRONMENT != "community") return
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("Boards (Self-hosted)", app.applicationInfo.loadLabel(app.packageManager).toString())
        assertFalse(BuildConfig.PLAY_BILLING_ENABLED)
        assertFalse(BuildConfig.PLAY_PURCHASE_DELIVERY_TEST_ENABLED)
        assertTrue(BuildConfig.FIREBASE_API_KEY.isEmpty())
        if (BuildConfig.SERVER_OIDC) {
            assertTrue(BuildConfig.APPLICATION_ID.startsWith("org.example.boards.community"))
            assertFalse(BuildConfig.APPLE_SIGN_IN_ENABLED || BuildConfig.GOOGLE_SIGN_IN_ENABLED)
            assertTrue(BuildConfig.ENTRA_CLIENT_ID.isEmpty())
        } else {
            assertTrue(BuildConfig.APPLICATION_ID.startsWith("org.example.boards.providers.h"))
            assertTrue(BuildConfig.ENTRA_CLIENT_ID.isNotEmpty() || BuildConfig.GOOGLE_SIGN_IN_ENABLED || BuildConfig.APPLE_SIGN_IN_ENABLED)
            if (BuildConfig.ENTRA_CLIENT_ID.isNotEmpty()) {
                assertTrue(BuildConfig.ENTRA_REDIRECT_URI.startsWith("msauth://${BuildConfig.APPLICATION_ID}/"))
            }
        }
    }

    @Test
    fun independentPackageOmitsStorePermissionsAndAutomaticFirebaseStartup() {
        if (BuildConfig.ENVIRONMENT != "community") return
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_PROVIDERS)
        val permissions = info.requestedPermissions.orEmpty()
        assertFalse("com.android.vending.BILLING" in permissions)
        assertFalse("com.google.android.c2dm.permission.RECEIVE" in permissions)
        assertFalse(info.providers.orEmpty().any { it.name == "com.google.firebase.provider.FirebaseInitProvider" })
    }

    @Test
    fun targetContextUsesTheActiveFlavorApplicationId() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext

        assertEquals(BuildConfig.APPLICATION_ID, appContext.packageName)
    }
}
