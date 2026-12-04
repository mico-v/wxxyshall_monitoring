package com.micov.wxxyshall.security

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.micov.wxxyshall.domain.SchoolSession
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SecureSessionStoreTest {
    @Test
    fun staleRequestCannotInvalidateANewerEncryptedSession() = runBlocking {
        val store = SecureSessionStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val first =
            SchoolSession(
                "synthetic-first",
                expiresIn = 3600,
                loginTime = System.currentTimeMillis() / 1000,
                sno = "test-account",
            )
        try {
            store.save(first)
            store.save(first.copy(accessToken = "synthetic-second"))
            store.invalidate(first.accessToken)
            assertEquals("synthetic-second", store.load()!!.accessToken)
            store.invalidate("synthetic-second")
            assertNull(store.load())
        } finally {
            store.clear()
        }
    }
}
