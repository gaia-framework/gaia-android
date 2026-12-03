package com.gaiaframework.gaia

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.model.AuthSessionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@Composable
internal fun SessionContent(content: @Composable (ViewModelStoreOwner) -> Unit) {
    val scope = LocalPrivateFeatureScope.current
    key(scope) {
        val session = hiltViewModel<PrivateFeatureSessionStore>()
        val parent = checkNotNull(LocalViewModelStoreOwner.current) as HasDefaultViewModelProviderFactory
        session.owner(parent, scope)?.let { content(it) }
    }
}

/** Retain private feature state through rotation, and release it even if logout happens on another page. */
@HiltViewModel
internal class PrivateFeatureSessionStore
    @Inject
    constructor(
        private val sessions: SessionManager,
    ) : ViewModel() {
        private var generation: Long? = null
        private var store = ViewModelStore()

        init {
            viewModelScope.launch {
                sessions.state.collect { resetIfChanged((it as? AuthSessionState.SignedIn)?.sessionGeneration) }
            }
        }

        fun owner(
            parent: HasDefaultViewModelProviderFactory,
            scope: String,
        ): ViewModelStoreOwner? {
            val signedIn = sessions.state.value as? AuthSessionState.SignedIn ?: return null
            if (privateFeatureScope(signedIn) != scope) return null
            resetIfChanged(signedIn.sessionGeneration)
            return object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory by parent {
                override val viewModelStore = store
            }
        }

        private fun resetIfChanged(current: Long?) {
            if (generation != current) {
                store.clear()
                store = ViewModelStore()
                generation = current
            }
        }

        override fun onCleared() = store.clear()
    }
