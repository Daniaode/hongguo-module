package com.hmodule.controls

/**
 * "画面铺满" (fill the screen) — upstream issue #1 asked for a way to remove the
 * black bars above/below (or left/right) of a vertically-shot drama.
 *
 * Two mechanisms exist in the host, in order of preference:
 *
 * 1. `TTVideoEngine.setDisplayMode(View, int)` — the player's own scale mode.
 *    Stable across 7.3.x and 7.4.x, but it needs the numeric mode constants.
 * 2. View-level cropping — if the engine mode is unavailable, scale the render
 *    view and clip it. Works on any version but can soften the picture, so it is
 *    only a fallback and is surfaced as such in the UI.
 *
 * This class only decides *which* mode to request; it performs no reflection, so
 * the decision is unit-testable.
 */
enum class ScreenFill(val key: String, val title: String, val description: String) {
    OFF("off", "原始比例", "保持红果默认显示，可能出现黑边"),
    FIT("fit", "适应屏幕", "完整显示画面，保留黑边"),
    FILL("fill", "画面铺满", "裁掉多余边缘，填满屏幕"),
    FILL_CROP_X("fill_x", "横向铺满", "只裁左右，适合横屏素材"),
    FILL_CROP_Y("fill_y", "纵向铺满", "只裁上下，适合竖屏短剧");

    companion object {
        const val PREF_KEY = "guoplus_screen_fill"
        fun fromKey(key: String?): ScreenFill = entries.firstOrNull { it.key == key } ?: OFF
    }
}

object ScreenFillPolicy {
    /**
     * `TTVideoEngine` display-mode constants, mirrored from the upstream SDK.
     * 0 = DEFAULT (letterbox), 1 = ASPECT_FILL (crop), 2 = ASPECT_FIT.
     * Kept as data so a wrong guess degrades to the default rather than crashing.
     */
    const val DISPLAY_DEFAULT = 0
    const val DISPLAY_ASPECT_FILL = 1
    const val DISPLAY_ASPECT_FIT = 2

    /**
     * Display mode to request, or null when the player must not be touched at
     * all. OFF is the only null case: it means "leave the host exactly as it is".
     */
    fun displayMode(fill: ScreenFill): Int? = when (fill) {
        ScreenFill.OFF -> null
        ScreenFill.FIT -> DISPLAY_ASPECT_FIT
        ScreenFill.FILL, ScreenFill.FILL_CROP_X, ScreenFill.FILL_CROP_Y -> DISPLAY_ASPECT_FILL
    }

    /**
     * Fallback scale factor for the render view. 1f means "do not touch it".
     * Covers overscan so the crop hides the letterbox instead of showing it.
     */
    fun viewScaleX(fill: ScreenFill): Float = when (fill) {
        ScreenFill.FILL, ScreenFill.FILL_CROP_X -> 1.08f
        else -> 1f
    }

    fun viewScaleY(fill: ScreenFill): Float = when (fill) {
        ScreenFill.FILL, ScreenFill.FILL_CROP_Y -> 1.08f
        else -> 1f
    }

    fun needsEngineMode(fill: ScreenFill): Boolean = displayMode(fill) == DISPLAY_ASPECT_FILL

    fun needsViewCrop(fill: ScreenFill): Boolean = viewScaleX(fill) > 1f || viewScaleY(fill) > 1f

    /** Only a non-OFF profile may touch the player. */
    fun isActive(fill: ScreenFill): Boolean = fill != ScreenFill.OFF
}
