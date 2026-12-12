@file:Suppress("FunctionNaming")

package com.gaiaframework.gaia

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.designsystem.GaiaMark
import com.gaiaframework.gaia.core.designsystem.GaiaPageTheme
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.network.auth.DiscoveredServer
import com.gaiaframework.gaia.core.network.auth.ServerDiscovery
import com.gaiaframework.gaia.core.network.auth.UnsupportedAndroidCallback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Runs outside the session process. The existing network graph remains pinned until confirmation. */
class ServerSetupActivity : ComponentActivity() {
    private val discovery = ServerDiscovery(BuildConfig.OAUTH_CALLBACK_URL)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { GaiaTheme { GaiaPageTheme { SetupContent() } } }
    }

    @Composable
    private fun SetupContent() {
        var address by rememberSaveable { mutableStateOf(SelectedServer.read(this)?.website.orEmpty()) }
        var reviewed by rememberSaveable(stateSaver = reviewedServerSaver) { mutableStateOf<DiscoveredServer?>(null) }
        var busy by remember { mutableStateOf(false) }
        var error by rememberSaveable { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        val keyboard = LocalSoftwareKeyboardController.current

        fun submit() {
            if (busy || address.isBlank()) return
            val profile = reviewed
            keyboard?.hide()
            busy = true
            error = null
            scope.launch {
                try {
                    submitSelection(address, profile) { reviewed = it }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (unsupported: UnsupportedAndroidCallback) {
                    reviewed = null
                    error = unsupported.message
                } catch (_: Exception) {
                    reviewed = null
                    error = "Could not verify this GAIA server. Check the HTTPS address and try again."
                } finally {
                    busy = false
                }
            }
        }

        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.systemBarsPadding().imePadding().fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier
                        .widthIn(max = 520.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    GaiaMark(Modifier.size(56.dp))
                    GaiaHeading("Connect to a server")
                    OutlinedTextField(
                        value = address,
                        onValueChange = { value ->
                            address = value
                            reviewed = null
                            error = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        singleLine = true,
                        isError = error != null,
                        label = { Text("GAIA website") },
                        placeholder = { Text("https://gaia.example.com") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                    )
                    reviewed?.let { ReviewedServerDetails(it) }
                    error?.let {
                        Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
                    }
                    SetupActions(busy, address.isNotBlank(), reviewed != null, ::submit)
                }
            }
        }
    }

    private suspend fun submitSelection(
        address: String,
        reviewed: DiscoveredServer?,
        onReview: (DiscoveredServer) -> Unit,
    ) {
        if (reviewed == null) {
            onReview(discovery.discover(address))
            return
        }
        discovery.confirm(reviewed)
        SelectedServer.save(this, reviewed)
        restartSession()
    }

    @Composable
    private fun SetupActions(
        busy: Boolean,
        hasAddress: Boolean,
        reviewed: Boolean,
        submit: () -> Unit,
    ) {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = submit, enabled = hasAddress && !busy) {
                Text(if (reviewed) "Connect" else "Review server")
            }
            TextButton(onClick = { finish() }) { Text("Cancel") }
        }
    }

    @Composable
    private fun ReviewedServerDetails(server: DiscoveredServer) {
        SelectionContainer {
            GaiaCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AddressDetail("Website", server.website)
                    if (server.website != server.issuer) AddressDetail("Account server", server.issuer)
                    AddressDetail("API", server.apiBase)
                }
            }
        }
    }

    @Composable
    private fun AddressDetail(
        label: String,
        value: String,
    ) {
        Column {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
    }

    @Suppress("DEPRECATION")
    private fun restartSession() {
        val parent = intent.getParcelableExtra<Messenger>(PARENT)
        val reopen =
            Runnable {
                if (!isFinishing) {
                    val launch = Intent(this, MainActivity::class.java)
                    startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    finish()
                }
            }
        if (parent == null) {
            reopen.run()
            return
        }
        try {
            parent.binder.linkToDeath({ runOnUiThread(reopen) }, 0)
            parent.send(Message.obtain(null, RESTART))
        } catch (_: RemoteException) {
            reopen.run()
        }
    }

    companion object {
        private val reviewedServerSaver =
            Saver<DiscoveredServer?, List<String>>(
                save = { server -> server?.let { listOf(it.website, it.issuer, it.apiBase) } },
                restore = { DiscoveredServer(it[0], it[1], it[2]) },
            )

        private const val PARENT = "sessionProcess"
        private const val RESTART = 1

        fun open(activity: Activity) {
            val shutdown =
                Messenger(
                    Handler(Looper.getMainLooper()) { message ->
                        if (message.what == RESTART) Process.killProcess(Process.myPid())
                        true
                    },
                )
            activity.startActivity(Intent(activity, ServerSetupActivity::class.java).putExtra(PARENT, shutdown))
        }
    }
}
