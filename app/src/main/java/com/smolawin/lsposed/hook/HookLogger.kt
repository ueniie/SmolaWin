package com.smolawin.lsposed.hook

import com.smolawin.lsposed.config.WindowConfig
import de.robv.android.xposed.XposedBridge

object HookLogger {
    private const val TAG = "SmolaWin"

    inline fun d(config: WindowConfig, msg: () -> String) {
        if (config.debugLogging) {
            XposedBridge.log("$TAG: ${msg()}")
        }
    }

    fun e(msg: String, t: Throwable? = null) {
        XposedBridge.log("$TAG [ERR]: $msg")
        if (t != null) {
            XposedBridge.log(t)
        }
    }
}
