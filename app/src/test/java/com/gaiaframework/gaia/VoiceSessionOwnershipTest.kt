package com.gaiaframework.gaia

import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.features.RealtimeRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import com.gaiaframework.gaia.feature.voice.TranslationText
import com.gaiaframework.gaia.feature.voice.VoiceAction
import com.gaiaframework.gaia.feature.voice.VoiceViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceSessionOwnershipTest {
    @get:Rule val main = MainDispatcherRule()

    @Test
    fun completedTranslationSurvivesOwnerRecreationAndEndsWithItsSession() = runTest(main.dispatcher) {
        val first = AuthSessionState.SignedIn(100, 1, "first")
        val auth = MutableStateFlow<AuthSessionState>(first)
        val sessions = mockk<SessionManager> { every { state } returns auth }
        val voice = MutableStateFlow(VoiceSessionState())
        val controller = mockk<VoiceSessions> {
            every { state } returns voice
            every { stop() } answers { voice.value = VoiceSessionState() }
        }
        val repository = mockk<RealtimeRepository> { coEvery { providers() } returns emptyList() }
        val preferences = mockk<SettingsRepository> { every { settings } returns MutableStateFlow(AppSettings()) }
        val factory = viewModelFactory { initializer { VoiceViewModel(repository, preferences, controller) } }
        val activity = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        val sessionStore = ViewModelProvider(
            activity,
            viewModelFactory { initializer { PrivateFeatureSessionStore(sessions) } },
        )[PrivateFeatureSessionStore::class.java]

        fun openVoice(): VoiceViewModel {
            val parent = mockk<HasDefaultViewModelProviderFactory> {
                every { defaultViewModelCreationExtras } returns CreationExtras.Empty
            }
            val owner = requireNotNull(sessionStore.owner(parent, privateFeatureScope(auth.value)))
            return ViewModelProvider(owner, factory)[VoiceViewModel::class.java]
        }

        try {
            val original = openVoice()
            voice.value = VoiceSessionState(mode = VoiceSessionMode.Translation, sourceTranscript = "Hello", translatedTranscript = "Hola")
            original.onAction(VoiceAction.Stop)
            runCurrent()

            val reopened = openVoice()
            assertSame(original, reopened)
            assertEquals(TranslationText("Hello", "Hola"), reopened.state.value.completedTranslation)

            auth.value = AuthSessionState.SignedOut
            runCurrent()
            assertNull(sessionStore.owner(mockk(), privateFeatureScope(first)))
            auth.value = AuthSessionState.SignedIn(100, 2, "second")
            assertNull(openVoice().state.value.completedTranslation)
        } finally {
            activity.viewModelStore.clear()
        }
    }
}
