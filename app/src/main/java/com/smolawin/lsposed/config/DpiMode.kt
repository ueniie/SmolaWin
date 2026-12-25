package com.smolawin.lsposed.config

enum class DpiMode(val id: Int) {
    /** Keep the system densityDpi unchanged (1:1 physical pixels, ideal for games). */
    KEEP_ORIGINAL(0),

    /** Scale densityDpi proportionally to min(targetW/physW, targetH/physH) so UI shrinks cleanly without crowding. */
    AUTO_SCALE(1),

    /** Force a user-defined fixed densityDpi inside the app. */
    CUSTOM_DPI(2);

    companion object {
        fun fromId(id: Int): DpiMode = entries.firstOrNull { it.id == id } ?: KEEP_ORIGINAL
    }
}
