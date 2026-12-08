package com.hrex.rexnative

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo

object OrientationHelper {
    const val SYSTEM = "system"
    const val PORTRAIT = "portrait"
    const val LANDSCAPE = "landscape"

    fun requestedOrientation(value: String): Int = when (value) {
        PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    fun next(value: String): String =
        if (value == LANDSCAPE) PORTRAIT else LANDSCAPE
}

fun Context.findActivity(): Activity? {
    var context: Context? = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}
