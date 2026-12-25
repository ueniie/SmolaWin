package com.smolawin.lsposed.hook

import com.smolawin.lsposed.BuildConfig
import com.smolawin.lsposed.config.ConfigStore
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

class MainHook : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        val pkg = lpparam.packageName ?: return

        // Self-hook so our Settings UI can confirm LSPosed activation
        if (pkg == BuildConfig.APPLICATION_ID) {
            runCatching {
                XposedHelpers.findAndHookMethod(
                    ModuleStatus::class.java.name,
                    lpparam.classLoader,
                    "isModuleActive",
                    XC_MethodReplacement.returnConstant(true)
                )
            }
            return
        }

        // Never hook system_server, SystemUI, or permission/package installer core UI
        if (pkg in PROTECTED_PACKAGES) {
            return
        }

        val configReader = ConfigStore.HookConfigReader(pkg)

        // Install each subsystem independently so a ROM quirk in one never breaks the others
        runCatching { WindowResizeHooks(lpparam.classLoader, configReader).install() }
            .onFailure { HookLogger.e("WindowResizeHooks failed for $pkg", it) }

        runCatching { InputTouchHooks(lpparam.classLoader).install() }
            .onFailure { HookLogger.e("InputTouchHooks failed for $pkg", it) }

        runCatching { DisplayMetricsHooks(lpparam.classLoader, configReader).install() }
            .onFailure { HookLogger.e("DisplayMetricsHooks failed for $pkg", it) }
    }

    companion object {
        private val PROTECTED_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller"
        )
    }
}
