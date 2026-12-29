package com.pinyinkeys.ime.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Lightweight haptic feedback helper using Android's zero-permission View haptics.
 * Used for toggles, radio selections, saves, and confirmations.
 */
object Haptics {
    fun selection(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun confirm(view: View) {
        val flag = if (Build.VERSION.SDK_INT >= 30) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.KEYBOARD_TAP
        }
        view.performHapticFeedback(flag)
    }

    fun warning(view: View) {
        val flag = if (Build.VERSION.SDK_INT >= 30) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(flag)
    }
}
