package com.gaiaframework.gaia

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isRoot

/** Wait for the platform dialog to finish resizing before measuring or tapping Compose content. */
internal fun ComposeTestRule.closeDialogKeyboardAndAwaitLayout() {
    waitForIdle()
    onView(isRoot()).inRoot(isDialog()).perform(ViewActions.closeSoftKeyboard())
    waitUntil(5_000) {
        var ready = false
        onView(isRoot()).inRoot(isDialog()).check { view, error ->
            if (error != null) throw error
            val keyboardVisible = ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime())
            ready = view.hasWindowFocus() && view.isLaidOut && !view.isLayoutRequested && keyboardVisible == false
        }
        ready
    }
    waitForIdle()
}
