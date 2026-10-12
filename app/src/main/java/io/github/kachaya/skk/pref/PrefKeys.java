package io.github.kachaya.skk.pref;

/**
 * SharedPreferences の設定キーおよび関連定数を一括管理するクラスです。
 */
public final class PrefKeys {

    private PrefKeys() {
        // インスタンス化防止
    }

    // --- キーボード種別 ---
    public static final String KEYBOARD_TYPE_QWERTY = "qwerty";
    public static final String KEYBOARD_TYPE_STROKE = "stroke";
    public static final String KEYBOARD_TYPE_TABLET = "tablet";
    public static final String KEYBOARD_TYPE_SYMBOLS = "symbols";
    public static final String KEYBOARD_TYPE_NONE = "none";

    // --- SharedPreferences 設定キー ---
    public static final String KEYBOARD_TYPE = "keyboard_type";
    public static final String KEYBOARD_THEME = "keyboard_theme";
    public static final String S_AND_S = "s_and_s";
    public static final String AUTO_ASCII_MODE = "auto_ascii_mode";
    public static final String STARTUP_MODE = "startup_mode";
    public static final String SHOW_STATUS_BAR_ICON = "show_status_bar_icon";
    public static final String TOOLTIP_DURATION_SEC = "tooltip_duration_sec";
    public static final String TOOLTIP_POSITION = "tooltip_position";

    public static final String PHYSICAL_KEYBOARD_SHOW_SYMBOL_BAR = "physical_keyboard_show_symbol_bar";
    public static final String HAPTIC_FEEDBACK = "haptic_feedback";
    public static final String SHOW_ANNOTATION = "show_annotation";
    public static final String KEEP_CANDIDATE_BAR_VISIBLE = "keep_candidate_bar_visible";

    public static final String STROKE_ALIGN = "stroke_align";
    public static final String TABLET_ALIGN = "tablet_align";
    public static final String STROKE_WIDTH_SCALE = "stroke_width_scale";
    public static final String TABLET_WIDTH_SCALE = "tablet_width_scale";
    public static final String KEYBOARD_HEIGHT_SCALE = "keyboard_height_scale";
    public static final String CANDIDATE_HEIGHT_SCALE = "candidate_height_scale";
    public static final String CANDIDATE_FONT_SIZE = "candidate_font_size";
}
