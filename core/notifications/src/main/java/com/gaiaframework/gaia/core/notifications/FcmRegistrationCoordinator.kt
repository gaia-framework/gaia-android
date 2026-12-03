package com.gaiaframework.gaia.core.notifications

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.features.NotificationRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationCoordinator
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationRepository
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationState
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationStatus
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import java.security.MessageDigest
import kotlin.coroutines.resumeWithException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FcmRegistrationCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessions: SessionManager,
    private val repository: PushRegistrationRepository,
    private val notifications: NotificationRepository,
    private val settings: SettingsRepository,
) : PushRegistrationCoordinator {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val mutableState = MutableStateFlow(PushRegistrationState())
    private var started = false

    override val state = mutableState.asStateFlow()

    override fun start() {
        if (started) return
        started = true
        if (FirebaseApp.getApps(context).isEmpty()) {
            mutableState.value =
                PushRegistrationState(
                    status = PushRegistrationStatus.UNAVAILABLE,
                    message = "Firebase is not configured for this build.",
                )
            return
        }
        scope.launch {
            sessions.state.filterIsInstance<AuthSessionState.SignedIn>().collect {
                runCatching { sync() }
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun sync() {
        if (FirebaseApp.getApps(context).isEmpty()) return
        if (sessions.state.value !is AuthSessionState.SignedIn) {
            mutableState.value = PushRegistrationState()
            return
        }
        syncMutex.withLock {
            mutableState.value = PushRegistrationState(PushRegistrationStatus.SYNCING)
            try {
                val enabledOnDevice =
                    settings.settings.first().pushNotificationsEnabled && notificationPermissionGranted()
                val enabledOnServer = enabledOnDevice && notifications.preferences().categories.values.any { it.push }
                if (enabledOnServer) {
                    repository.registerFcm(currentToken(), stableDeviceId())
                    mutableState.value = PushRegistrationState(PushRegistrationStatus.REGISTERED)
                } else {
                    repository.unregisterFcm(stableDeviceId())
                    mutableState.value = PushRegistrationState(PushRegistrationStatus.DISABLED)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.value =
                    PushRegistrationState(
                        status = PushRegistrationStatus.ERROR,
                        message = "Push registration could not be completed.",
                    )
                throw error
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun onNewToken(token: String) {
        if (sessions.state.value !is AuthSessionState.SignedIn || !notificationPermissionGranted()) return
        syncMutex.withLock {
            try {
                val enabled =
                    settings.settings.first().pushNotificationsEnabled &&
                        notifications.preferences().categories.values.any { it.push }
                if (enabled) {
                    mutableState.value = PushRegistrationState(PushRegistrationStatus.SYNCING)
                    repository.registerFcm(token, stableDeviceId())
                    mutableState.value = PushRegistrationState(PushRegistrationStatus.REGISTERED)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.value =
                    PushRegistrationState(
                        status = PushRegistrationStatus.ERROR,
                        message = "Push registration could not be completed.",
                    )
                throw error
            }
        }
    }

    private fun notificationPermissionGranted(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun stableDeviceId(): String {
        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
        val digest = MessageDigest.getInstance("SHA-256").digest("gaia-android:$androidId".toByteArray())
        return digest.take(16).joinToString("") { byte -> "%02x".format(byte) }
    }

    private suspend fun currentToken(): String =
        suspendCancellableCoroutine { continuation ->
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { token -> continuation.resume(token) { _, _, _ -> } }
                .addOnFailureListener(continuation::resumeWithException)
        }
}
