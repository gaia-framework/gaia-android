package com.gaiaframework.gaia

import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkIntegrationFiles
import com.gaiaframework.gaia.core.model.IntegrationDownload
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.security.MessageDigest

/** Explicitly opted-in read of a development download; credentials and file contents stay in memory. */
class IntegrationDownloadLiveAcceptanceTest {
    @Test
    fun authenticatedDownloadMatchesTheSavedFile() =
        runBlocking {
            val arguments = InstrumentationRegistry.getArguments()
            assumeTrue(arguments.getString("gaiaIntegrationDownloadLive") == "true")
            val expectedBytes = requireNotNull(arguments.getString("expectedBytes")).toInt()
            val expectedHash = requireNotNull(arguments.getString("expectedSha256"))
            require(expectedBytes in 1..10 * 1024 * 1024)
            require(Regex("[a-f0-9]{64}").matches(expectedHash))

            SignedInDevelopmentFixture().use { fixture ->
                fixture.awaitSignIn()
                val reference =
                    requireNotNull(IntegrationDownload.parse(arguments.getString("downloadPath"), fixture.configuration.apiBaseUrl))
                val repository = NetworkIntegrationFiles(fixture.configuration, fixture.client)
                val file = repository.fetch(reference)
                assertEquals(expectedBytes, file.bytes.size)
                val actualHash = MessageDigest.getInstance("SHA-256").digest(file.bytes).joinToString("") { "%02x".format(it) }
                assertEquals(expectedHash, actualHash)
            }
        }
}
