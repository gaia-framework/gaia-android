package com.gaiaframework.gaia

import android.app.Activity
import android.app.Application
import android.app.Application.ActivityLifecycleCallbacks
import android.os.Bundle
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationCoordinator
import com.gaiaframework.gaia.core.notifications.ActiveConversationTracker
import com.gaiaframework.gaia.core.realtime.UserEventSocket
import com.gaiaframework.gaia.work.IntegrationExportCleanupWorker
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class GaiaApplication :
    Application(),
    Configuration.Provider {
    @Inject lateinit var fcmRegistration: PushRegistrationCoordinator

    @Inject lateinit var userEvents: UserEventSocket

    @Inject lateinit var activeConversation: ActiveConversationTracker

    @Inject lateinit var workerFactory: HiltWorkerFactory

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(android.app.ActivityManager::class.java)
        val process = manager.runningAppProcesses?.firstOrNull { it.pid == android.os.Process.myPid() }
        if (process?.processName != packageName) return
        val selected = SelectedServer.read(this) ?: return
        IntegrationExportCleanupWorker.schedule(this)
        val pushEnabled = when (BuildConfig.ENVIRONMENT) {
            "production" -> selected.usesProductionPush
            "development" -> selected.issuer == selected.website &&
                selected.website == BuildConfig.OAUTH_CALLBACK_URL.substringBefore("/oauth/")
            else -> false
        }
        if (pushEnabled) initializeFirebaseIfConfigured()
        fcmRegistration.start()
        userEvents.start()
        observeActiveConversation()
        registerActivityLifecycleCallbacks(AppStateCallbacks(userEvents, activeConversation))
    }

    private fun initializeFirebaseIfConfigured() {
        val values =
            listOf(
                BuildConfig.FIREBASE_APPLICATION_ID,
                BuildConfig.FIREBASE_API_KEY,
                BuildConfig.FIREBASE_PROJECT_ID,
                BuildConfig.FIREBASE_SENDER_ID,
            )
        if (values.any(String::isBlank) || FirebaseApp.getApps(this).isNotEmpty()) return
        val options =
            FirebaseOptions
                .Builder()
                .setApplicationId(BuildConfig.FIREBASE_APPLICATION_ID)
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID)
                .build()
        FirebaseApp.initializeApp(this, options)
    }

    private fun observeActiveConversation() {
        applicationScope.launch {
            activeConversation.conversationId.collectLatest(userEvents::updateActiveConversation)
        }
    }

    private class AppStateCallbacks(
        private val userEvents: UserEventSocket,
        private val activeConversation: ActiveConversationTracker,
    ) : ActivityLifecycleCallbacks {
        private var startedActivities = 0

        override fun onActivityStarted(activity: Activity) {
            startedActivities += 1
            if (startedActivities == 1) {
                activeConversation.setAppForeground(true)
                userEvents.updateAppState("foreground")
            }
        }

        override fun onActivityStopped(activity: Activity) {
            startedActivities = (startedActivities - 1).coerceAtLeast(0)
            if (startedActivities == 0) {
                activeConversation.setAppForeground(false)
                userEvents.updateAppState("background")
            }
        }

        override fun onActivityCreated(
            activity: Activity,
            savedInstanceState: Bundle?,
        ) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(
            activity: Activity,
            outState: Bundle,
        ) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
    }
}
