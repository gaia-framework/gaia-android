package com.gaiaframework.gaia.core.data.computers

import android.content.Context
import android.util.AtomicFile
import androidx.core.util.writeBytes
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.computers.ComputerOperation
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.network.AccountApi
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Singleton
class ComputerOperationJournal @Inject constructor(
    @ApplicationContext context: Context,
    private val configuration: EnvironmentConfiguration,
    private val account: AccountApi,
    private val session: SessionManager,
) {
    private val directory = context.noBackupFilesDir
    private val lock = Mutex()
    @Volatile private var ownerScope: Scope? = null

    data class Scope(val key: String, val generation: Long)

    suspend fun pending(): ComputerOperation? {
        val scope = scope()
        return withContext(Dispatchers.IO) { lock.withLock { read(file(scope)) } }.also { requireCurrent(scope) }
    }

    suspend fun prepare(operation: ComputerOperation, retry: Boolean): Scope {
        val scope = scope()
        withContext(Dispatchers.IO) {
            lock.withLock {
                val file = file(scope)
                val pending = read(file)
                if (retry) {
                    check(pending == operation) { "The original Computer request changed." }
                } else {
                    check(pending == null) { "Recover the original Computer request first." }
                    val bytes = Json.encodeToString(Entry(operation.computerId, operation.action, operation.id)).encodeToByteArray()
                    file.writeBytes(bytes)
                }
            }
        }
        return scope
    }

    suspend fun finish(scope: Scope, operation: ComputerOperation) = withContext(Dispatchers.IO) {
        lock.withLock {
            val file = file(scope)
            if (read(file) == operation) file.delete()
        }
    }

    fun requireCurrent(scope: Scope) = check(generation() == scope.generation)

    private suspend fun scope(): Scope {
        val generation = generation()
        ownerScope?.takeIf { it.generation == generation }?.let { return it }
        val owner = account.profile().id
        require(owner.isNotBlank())
        val identity = listOf(configuration.confirmedIssuer.orEmpty(), configuration.apiBaseUrl, owner).joinToString("\u0000")
        val key = MessageDigest.getInstance("SHA-256").digest(identity.encodeToByteArray()).joinToString("") { "%02x".format(it) }
        return Scope(key, generation).also {
            requireCurrent(it)
            ownerScope = it
        }
    }

    private fun generation() = checkNotNull((session.state.value as? AuthSessionState.SignedIn)?.sessionGeneration)

    private fun file(scope: Scope) = AtomicFile(File(directory, "computer-operation-${scope.key}"))

    private fun read(file: AtomicFile): ComputerOperation? = try {
        val entry = Json.decodeFromString<Entry>(file.openRead().bufferedReader().use { it.readText() })
        ComputerOperation(entry.computerId, entry.action, entry.id)
    } catch (_: FileNotFoundException) {
        if (file.baseFile.exists()) error("The original Computer request could not be read.")
        null
    }

    @Serializable
    private data class Entry(val computerId: String, val action: String, val id: String)
}
