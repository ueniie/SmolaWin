package com.smolawin.lsposed.hook

object ModuleStatus {
    /**
     * Hooked by [MainHook] inside our own package to return true when LSPosed is active.
     */
    @JvmStatic
    fun isModuleActive(): Boolean = false
}
