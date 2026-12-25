package com.smolawin.lsposed.config

enum class SizeSpecMode(val id: Int) {
    /** Exact pixel dimensions, e.g. 1920 x 1080. */
    EXACT_PX(0),

    /** Percentage of physical display dimensions, e.g. 85% x 80%. Great for foldables. */
    PERCENTAGE(1),

    /** Fixed aspect ratio (e.g. 16:9) fitted inside physical screen, then scaled by aspectScalePercent. */
    ASPECT_SCALE(2);

    companion object {
        fun fromId(id: Int): SizeSpecMode = entries.firstOrNull { it.id == id } ?: EXACT_PX
    }
}
