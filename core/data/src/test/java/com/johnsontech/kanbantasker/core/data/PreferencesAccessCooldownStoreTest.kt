package com.johnsontech.kanbantasker.core.data

import android.content.Context
import android.content.SharedPreferences
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreferencesAccessCooldownStoreTest {
    @Test
    fun `malformed persisted deadline reports storage failure instead of bypassing cooldown`() =
        runTest {
            val fixture = Fixture()
            fixture.store().write(7, System.currentTimeMillis() + 60_000)
            fixture.values[fixture.values.keys.single()] = "invalid"

            val failure = runCatching { fixture.store().read(7) }.exceptionOrNull()
            org.junit.Assert.assertTrue(failure is AccessCooldownStorageException)
        }

    @Test
    fun `persistence is isolated by account environment and backend`() =
        runTest {
            val fixture = Fixture()
            val deadline = System.currentTimeMillis() + 60_000
            fixture.store().write(7, deadline)

            assertEquals(deadline, fixture.store().read(7))
            assertNull(fixture.store().read(8))
            assertNull(fixture.store(name = "staging").read(7))
            assertNull(fixture.store(base = "https://another.invalid/").read(7))
            assertEquals(deadline, fixture.store(base = "https://acceptance.invalid").read(7))
        }

    @Test
    fun `Play deadlines survive restart independently of access refresh and other accounts or servers`() =
        runTest {
            val fixture = Fixture()
            val deadline = System.currentTimeMillis() + 60_000
            fixture.store().forPlayCheckout().write(7, deadline)
            assertNull(fixture.store().read(7))
            fixture.store().write(7, deadline + 30_000)

            assertEquals(deadline, fixture.store().forPlayCheckout().read(7))
            assertEquals(deadline + 30_000, fixture.store().read(7))
            assertNull(fixture.store().forPlayCheckout().read(8))
            assertNull(fixture.store(name = "staging").forPlayCheckout().read(7))
            assertNull(fixture.store(base = "https://another.invalid/").forPlayCheckout().read(7))
        }

    @Test
    fun `write removes expired and malformed state without removing active accounts`() =
        runTest {
            val fixture = Fixture()
            val deadline = System.currentTimeMillis() + 60_000
            fixture.values["expired"] = 1L
            fixture.values["malformed"] = "invalid"
            fixture.store().write(7, deadline)
            fixture.store().write(8, deadline)

            assertEquals(2, fixture.values.size)
            assertEquals(deadline, fixture.store().read(7))
            assertEquals(deadline, fixture.store().read(8))
        }

    private class Fixture {
        val values = mutableMapOf<String, Any>()
        private val context = mockk<Context>()
        private val preferences = mockk<SharedPreferences>()
        private val editor = mockk<SharedPreferences.Editor>()

        init {
            every { context.getSharedPreferences("access_refresh_cooldown", Context.MODE_PRIVATE) } returns preferences
            every { preferences.all } answers { values.toMap() }
            every { preferences.edit() } returns editor
            every { editor.remove(any()) } answers {
                values.remove(firstArg<String>())
                editor
            }
            every { editor.putLong(any(), any()) } answers {
                values[firstArg()] = secondArg<Long>()
                editor
            }
            every { editor.commit() } returns true
        }

        fun store(
            name: String = "development",
            base: String = "https://acceptance.invalid/",
        ) = PreferencesAccessCooldownStore(context, EnvironmentConfig(name, base, base, "acceptance", "test", false))
    }
}
