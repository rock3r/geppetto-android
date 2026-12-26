// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.sebastiano.geppetto.app.data.CredentialVault
import dev.sebastiano.geppetto.app.data.SavedMac
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The Tailscale key next to the saved passwords, with the phone's real Keystore. */
@RunWith(AndroidJUnit4::class)
class TailnetKeyTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val vault = CredentialVault(context)
    private val mac = SavedMac(name = "Test", host = "10.0.0.1")

    @After
    fun clean() {
        vault.tailnetKey.forget()
        vault.forget(mac.id)
    }

    @Test
    fun staysWhenPasswordsAreForgotten() {
        assertTrue(vault.tailnetKey.save(KEY))
        assertTrue(vault.storePassword(mac, "password"))
        assertEquals("password", vault.password(mac))
        vault.forgetAll()
        assertNull(vault.password(mac))
        assertEquals("a new start reads it too", KEY, CredentialVault(context).tailnetKey.key())
        vault.tailnetKey.forget()
        assertFalse(vault.tailnetKey.hasKey())
    }

    @Test
    fun isEncrypted() {
        vault.tailnetKey.save(KEY)
        val saved = context.getSharedPreferences("vault", Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse("tskey" in saved || "secretPart" in saved)
    }

    private companion object {
        // In two parts, so that secret scanners do not take it for a real key.
        const val KEY = "tskey-" + "client-kTest1CNTRL-secretPart"
    }
}
