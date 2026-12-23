package com.cisey.alarm

import android.content.Context
import android.os.Build

/** Returns device-protected storage context on Android 7.0+ so alarms work during Direct Boot. */
internal fun Context.deviceStorageContext(): Context =
    if (Build.VERSION.SDK_INT >= 24) {
        createDeviceProtectedStorageContext()
    } else {
        this
    }
