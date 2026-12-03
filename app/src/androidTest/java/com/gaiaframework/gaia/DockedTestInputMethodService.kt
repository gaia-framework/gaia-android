package com.gaiaframework.gaia

import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/** A real, docked IME window for resize/focus regressions; installed only with the test APK. */
class DockedTestInputMethodService : InputMethodService() {
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onEvaluateInputViewShown(): Boolean = true

    override fun onCreateInputView(): View =
        TextView(this).apply {
            text = "GAIA test keyboard"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.DKGRAY)
            val height = (160 * resources.displayMetrics.density).toInt()
            minimumHeight = height
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)
        }
}
