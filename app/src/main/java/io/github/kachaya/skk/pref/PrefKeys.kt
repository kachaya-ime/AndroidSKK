package io.github.kachaya.skk.pref

/**
 * SharedPreferences の設定キーおよび関連定数を一括管理するオブジェクトです。
 */
object PrefKeys {

    // --- キーボード種別 ---
    const val KEYBOARD_TYPE_QWERTY = "qwerty"
    const val KEYBOARD_TYPE_STROKE = "stroke"
    const val KEYBOARD_TYPE_TABLET = "tablet"
    const val KEYBOARD_TYPE_SYMBOLS = "symbols"
    const val KEYBOARD_TYPE_NONE = "none"

    // --- SharedPreferences 設定キー ---
    const val KEYBOARD_TYPE = "keyboard_type"
    const val KEYBOARD_THEME = "keyboard_theme"
    const val S_AND_S = "s_and_s"
    const val AUTO_ASCII_MODE = "auto_ascii_mode"
    const val STARTUP_MODE = "startup_mode"
    const val SHOW_STATUS_BAR_ICON = "show_status_bar_icon"
    const val TOOLTIP_DURATION_SEC = "tooltip_duration_sec"
    const val TOOLTIP_POSITION = "tooltip_position"

    const val PHYSICAL_KEYBOARD_SHOW_SYMBOL_BAR = "physical_keyboard_show_symbol_bar"
    const val HAPTIC_FEEDBACK = "haptic_feedback"
    const val SHOW_ANNOTATION = "show_annotation"
    const val KEEP_CANDIDATE_BAR_VISIBLE = "keep_candidate_bar_visible"

    const val STROKE_ALIGN = "stroke_align"
    const val TABLET_ALIGN = "tablet_align"
    const val STROKE_WIDTH_SCALE = "stroke_width_scale"
    const val TABLET_WIDTH_SCALE = "tablet_width_scale"
    const val KEYBOARD_HEIGHT_SCALE = "keyboard_height_scale"
    const val CANDIDATE_HEIGHT_SCALE = "candidate_height_scale"
    const val CANDIDATE_FONT_SIZE = "candidate_font_size"
}
