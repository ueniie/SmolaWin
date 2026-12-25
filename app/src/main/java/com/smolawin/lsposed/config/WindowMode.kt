package com.smolawin.lsposed.config

enum class WindowMode(val id: Int) {
    /**
     * Resizes the Activity window itself (WindowManager.LayoutParams) with a pitch-black
     * FLAG_DIM_BEHIND backdrop. Works for standard Views, Compose, WebView, SurfaceView,
     * Unity, Unreal, and NativeActivity.
     */
    WINDOW_LAYOUT(0),

    /**
     * Keeps the Activity window fullscreen with a solid black DecorView background and
     * constrains content via locked DecorView padding. Best compatibility fallback for
     * ROMs or apps that force fullscreen LayoutParams or apply rounded corners to smaller windows.
     */
    DECOR_PADDING(1);

    companion object {
        fun fromId(id: Int): WindowMode = entries.firstOrNull { it.id == id } ?: WINDOW_LAYOUT
    }
}
