package com.gaiaframework.gaia

import android.content.Context
import android.util.AtomicFile
import com.gaiaframework.gaia.core.network.auth.DiscoveredServer
import java.io.File
import java.io.IOException
import java.net.URISyntaxException
import java.util.UUID
import org.json.JSONException
import org.json.JSONObject

internal data class SelectedServer(val website: String, val issuer: String, val api: String, val generation: String) {
    // The release Firebase project belongs only to the official installation.
    val usesProductionPush: Boolean
        get() = issuer == "https://api.gaiaframework.com" && website == "https://chat.gaiaframework.com"

    companion object {
        private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "selected-server.json"))

        fun read(context: Context): SelectedServer? = try {
            val json = JSONObject(file(context).readFully().toString(Charsets.UTF_8))
            val generation = json.getString("generation")
            require(UUID.fromString(generation).toString() == generation)
            val profile = DiscoveredServer(json.getString("website"), json.getString("issuer"), json.getString("api"))
            profile.validate()
            SelectedServer(profile.website, profile.issuer, profile.apiBase, generation)
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        } catch (_: URISyntaxException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

        fun save(context: Context, server: DiscoveredServer) {
            val json = JSONObject().put("website", server.website).put("issuer", server.issuer)
                .put("api", server.apiBase).put("generation", UUID.randomUUID().toString())
            val storage = file(context)
            val stream = storage.startWrite()
            try {
                stream.write(json.toString().toByteArray(Charsets.UTF_8))
                storage.finishWrite(stream)
            } catch (error: java.io.IOException) {
                storage.failWrite(stream)
                throw error
            }
        }
    }
}
