package com.gaiaframework.gaia

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.store.ProtoUserEventCursorStore
import com.gaiaframework.gaia.core.model.UserEventCursor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ServerEventCursorTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val files = TemporaryFolder(app.cacheDir)

    @Test
    fun switchingServersStartsBothEventStreamsAtTheirOwnCursors() = runBlocking {
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = files.root
        }
        val configuration = AppConfigurationModule.environmentConfiguration(app)
        fun store(generation: String?): ProtoUserEventCursorStore =
            ProtoUserEventCursorStore(context, configuration.copy(serverGeneration = generation))

        val legacy = store(null)
        val first = store(UUID.randomUUID().toString())
        val second = store(UUID.randomUUID().toString())
        legacy.update(UserEventCursor(800, 900))
        assertEquals(UserEventCursor(), first.read())
        first.update(UserEventCursor(640, 700))
        assertEquals(UserEventCursor(), second.read())
        second.update(UserEventCursor(1, 2))
        assertEquals(UserEventCursor(640, 700), first.read())
        assertEquals(UserEventCursor(1, 2), second.read())
        assertEquals(UserEventCursor(800, 900), legacy.read())
    }
}
