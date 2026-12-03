package com.gaiaframework.gaia

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.network.auth.DiscoveredServer
import java.io.File
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SelectedServerTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val files = TemporaryFolder(app.cacheDir)

    @Test
    fun productionPushRequiresBothOfficialOrigins() {
        val official = SelectedServer("https://chat.gaiaframework.com", "https://api.gaiaframework.com", "https://api.gaiaframework.com/v1", "test")
        assertTrue(official.usesProductionPush)
        assertFalse(official.copy(issuer = "https://custom.example.test").usesProductionPush)
        assertFalse(official.copy(website = "https://custom.example.test").usesProductionPush)
    }

    @Test
    fun invalidSelectionsReturnToSetupAndCanBeReplaced() {
        val context = object : ContextWrapper(app) {
            override fun getNoBackupFilesDir(): File = files.root
        }
        val profile = DiscoveredServer("https://web.example.test", "https://api.example.test", "https://api.example.test/custom/v1")
        val record = File(files.root, "selected-server.json")
        assertNull(SelectedServer.read(context))
        SelectedServer.save(context, profile)
        val original = requireNotNull(SelectedServer.read(context))
        val valid = record.readText()
        val invalid = listOf(
            "{",
            "{}",
            JSONObject(valid).put("generation", "invalid").toString(),
            JSONObject(valid).put("website", "not a URL").toString(),
            JSONObject(valid).put("api", "https://another.example.test").toString(),
        )
        for (content in invalid) {
            record.writeText(content)
            assertNull(SelectedServer.read(context))
        }
        SelectedServer.save(context, profile)
        val recovered = requireNotNull(SelectedServer.read(context))
        assertEquals(original.copy(generation = recovered.generation), recovered)
        assertNotEquals(UUID.fromString(original.generation), UUID.fromString(recovered.generation))
    }
}
