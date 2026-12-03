package com.gaiaframework.gaia

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.browser.auth.AuthTabIntent
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import com.gaiaframework.gaia.core.ui.rememberHostedAuthTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HostedAuthTabTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun signInReceivesVerifiedBrowserResultWithoutOpeningTheWebFallback() =
        exercise("/oauth/native/android/callback", Activity.RESULT_OK, "returned")

    @Test
    fun accountLinkReceivesVerifiedBrowserResult() =
        exercise("/account-access/native/android/callback", Activity.RESULT_OK, "returned")

    @Test
    fun verificationFailureDoesNotDeliverTheCallback() =
        exercise("/oauth/native/android/callback", AuthTabIntent.RESULT_VERIFICATION_FAILED, "failed")

    @Test
    fun browserDismissalDoesNotDeliverTheCallback() =
        exercise("/account-access/native/android/callback", Activity.RESULT_CANCELED, "dismissed")

    private fun exercise(path: String, resultCode: Int, expected: String) {
        val host = "callback.example.test"
        val callback = "https://$host$path"
        val returned = "$callback?state=fixture"
        val authorization = "https://issuer.example.test/authorize"
        val events = mutableListOf<String>()
        val registry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                val intent = input as Intent
                assertEquals(authorization, intent.dataString)
                assertTrue(intent.getBooleanExtra(AuthTabIntent.EXTRA_LAUNCH_AUTH_TAB, false))
                assertEquals(host, intent.getStringExtra(AuthTabIntent.EXTRA_HTTPS_REDIRECT_HOST))
                assertEquals(path, intent.getStringExtra(AuthTabIntent.EXTRA_HTTPS_REDIRECT_PATH))
                dispatchResult(requestCode, resultCode, Intent().setData(Uri.parse(returned)))
            }
        }
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = registry
        }
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                val launch = rememberHostedAuthTab(
                    callback,
                    onReturn = { assertEquals(returned, it); events.add("returned") },
                    onDismiss = { events.add("dismissed") },
                    onFailure = { events.add("failed") },
                )
                Button(onClick = { launch(authorization) }) { Text("Continue") }
            }
        }
        compose.onNodeWithText("Continue").performClick()
        compose.runOnIdle { assertEquals(listOf(expected), events) }
    }
}
