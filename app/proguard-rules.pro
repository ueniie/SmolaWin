# Keep Xposed module entry point and self-hook status class
-keep class com.smolawin.lsposed.hook.MainHook { *; }
-keep class com.smolawin.lsposed.hook.ModuleStatus { *; }

# Keep Xposed API references intact
-dontwarn de.robv.android.xposed.**
