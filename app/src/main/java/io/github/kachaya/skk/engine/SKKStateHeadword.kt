package io.github.kachaya.skk.engine

import android.view.KeyEvent

/**
 * 見出し語入力モード（▽）の状態を管理するクラスです。
 *
 * 漢字変換のキーとなる読み（見出し語）をバッファに蓄積します。
 * スペースキーにより漢字変換（[SKKStateHeadwordConversion]）を開始し、
 * Tab キーまたは Ctrl-I により辞書からの補完候補（Suggestions）を表示します。
 */
enum class SKKStateHeadword : SKKState {
    /** シングルトンインスタンス。 */
    INSTANCE;

    // --- 状態フラグ ---

    /**
     * この状態が一時的な入力状態（▽）であることを示します。
     *
     * @return 常に true
     */
    override fun isTransient(): Boolean = true

    /**
     * 見出し語入力中は候補選択中ではありません。
     *
     * @return 常に false
     */
    override fun isConverting(): Boolean = false

    // --- メタ情報 ---

    /**
     * 状態表示シンボルを取得します。
     *
     * @return "▽"
     */
    override fun getText(): String = "▽"

    /**
     * この状態ではアイコンを表示しません。
     *
     * @return [SKKIcon.NONE]
     */
    override fun getIcon(): SKKIcon = SKKIcon.NONE

    // --- キー入力処理 ---

    /**
     * 見出し語入力中のキー入力を処理します。
     * 変換中ではないため、通常の文字追加や特殊な拡張キー判定を行います。
     *
     * @param context SKKエンジンのコンテキスト
     * @param code    Unicode コードポイント
     * @return 常に false (SKKEngine 側で processRomaji 等へ流すため)
     */
    override fun processKey(context: SKKEngine, code: Int): Boolean = false

    /**
     * Ctrlキーと同時押しのキー入力を処理します。
     * 補完候補の選択（Ctrl-I）や、入力を 1 文字削除（Ctrl-W）する操作を処理します。
     * 見出し語入力中は、モード側によるカーソル移動をブロックします。
     *
     * @param context SKKエンジンのコンテキスト
     * @param action  割り当てられている CtrlAction
     * @return イベントを消費した場合は true
     */
    override fun processShortcutAction(context: SKKEngine, action: ShortcutAction): Boolean {
        return when (action) {
            ShortcutAction.TOGGLE_KANA -> {
                context.toggleKana()
                true
            }
            ShortcutAction.DELETE_CHAR -> {
                // DDSKK 仕様: 見出し語の 1 文字削除 (Backspace 相当)
                context.handleBackspace()
            }
            ShortcutAction.KILL_LINE_BACKWARD -> context.killHeadwordToLineStart()
            ShortcutAction.KILL_WORD_BACKWARD -> context.killWordHeadwordBackward()
            ShortcutAction.COMPLETION -> {
                // 明示的な補完開始
                val suggestions = context.suggestionList
                if (suggestions.isNullOrEmpty()) {
                    context.updateSuggestions()
                } else {
                    context.chooseAdjacentSuggestion(true)
                }
                true
            }
            ShortcutAction.KANA_KEY -> {
                context.handleKanaKey()
                true
            }
            ShortcutAction.CANCEL -> context.handleCancel()
            ShortcutAction.TOGGLE_EN_JP -> {
                context.toggleEnglishJapanese()
                true
            }
            ShortcutAction.LAUNCH_SETTINGS -> {
                context.launchSettings()
                true
            }
            ShortcutAction.OPEN_EMOJI -> {
                context.openEmojiPicker()
                true
            }
            ShortcutAction.INSERT_NEWLINE -> {
                context.handleEnter()
                context.sendShiftEnter()
                true
            }

            // カーソル移動・編集の処理: 見出し語（▽）内でのカーソル移動と編集を行う
            ShortcutAction.CURSOR_LEFT -> {
                context.moveHeadwordCursor(-1)
                true
            }
            ShortcutAction.CURSOR_RIGHT -> {
                context.moveHeadwordCursor(1)
                true
            }
            ShortcutAction.LINE_START -> {
                context.setHeadwordCursor(0)
                true
            }
            ShortcutAction.LINE_END -> {
                context.setHeadwordCursor(context.headword.length)
                true
            }
            ShortcutAction.FORWARD_DELETE -> context.deleteHeadwordCharAfterCursor()
            ShortcutAction.KILL_LINE -> context.killHeadwordToLineEnd()
            ShortcutAction.CURSOR_UP,
            ShortcutAction.CURSOR_DOWN -> true
            else -> false
        }
    }

    /**
     * Tab キーの入力を処理します。
     * 補完リストが未表示なら補完を開始し、表示中なら選択を切り替えます（DDSKK方式）。
     *
     * @param context   SKKエンジンのコンテキスト
     * @param isShifted Shift押下中かどうか
     * @return 常に true
     */
    override fun processTab(context: SKKEngine, isShifted: Boolean): Boolean {
        val suggestions = context.suggestionList
        if (suggestions.isNullOrEmpty()) {
            context.updateSuggestions()
        } else {
            context.chooseAdjacentSuggestion(!isShifted)
        }
        return true
    }

    /**
     * Enter キーの入力を処理します。
     * 確定して Direct モードへ遷移します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に true
     */
    override fun processEnter(context: SKKEngine): Boolean {
        finish(context)
        context.changeState(SKKStateDirect.INSTANCE)
        return true
    }

    /**
     * 方向（DPAD）キー入力を処理します。
     * 見出し語入力中は、標準のカーソル移動動作を抑制します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param keyCode キーコード
     * @return 常に true
     */
    override fun processDpad(context: SKKEngine, keyCode: Int): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            context.moveHeadwordCursor(-1)
            return true
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            context.moveHeadwordCursor(1)
            return true
        }
        return true
    }

    /**
     * Back キーイベントを処理します。
     * 一時的な状態（▽）であるため、キャンセルとして処理します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に true
     */
    override fun handleBackKey(context: SKKEngine): Boolean = handleCancel(context)

    // --- ライフサイクル ---

    /**
     * 見出し語入力状態へ遷移した際の初期化を行います。
     * 前の状態（変換中など）の候補表示が残らないよう、クリーンアップを実行します。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun onEnterState(context: SKKEngine) {
        context.clearCandidates()
        context.resetHeadwordCursor()
    }

    override fun onExitState(context: SKKEngine) {
    }

    // --- テキスト入力処理 ---

    /**
     * ローマ字かな変換 engine による拡張コマンド（q, >, <, ?, . 等）を処理します。
     * かなトグル、動的候補提示、および接頭辞・接尾辞を伴う変換の開始を行います。
     *
     * @param context SKKエンジンのコンテキスト
     * @param text    確定したかな、または拡張コマンド文字
     * @param isUpper 大文字入力（Shift押下）されたかどうか
     * @return 拡張コマンドとして処理された場合は true
     */
    override fun processRomajiExtension(context: SKKEngine, text: String?, isUpper: Boolean): Boolean {
        if (text == null) {
            return false
        }

        if (text.endsWith(">") || text.endsWith("<") || text.endsWith("?")) {
            val headwordBuffer = context.headword

            // トリガー文字の前の残り（'y' など）があれば見出し語に追加
            if (text.length > 1) {
                headwordBuffer.append(text.substring(0, text.length - 1))
            }

            val headwordStr = headwordBuffer.toString()
            // "today", "date", "now" 等のキーワード判定を行い、動的候補を表示
            if (context.showDynamicCandidates(headwordStr)) {
                return true
            }
            // キーワードでなければ辞書検索（接頭辞・接尾辞として ">" を付与）
            headwordBuffer.append('>')
            context.conversionStart()
            return true
        }

        if (text == "q") { // DDSKK 仕様: 見出し語入力中に q でカタカナ変換確定 / Q で送り仮名待ちへ
            if (isUpper) {
                context.setOkuriConsonant(null)
                context.okurigana = null
                context.changeState(SKKStateOkurigana.INSTANCE)
            } else {
                // 選択中の補完候補（Suggestion）があればそれを採用
                val suggestion = context.getCurrentSuggestion()
                if (suggestion != null) {
                    context.headword.setLength(0)
                    context.headword.append(suggestion)
                }
                toggleKana(context)
            }
            return true
        }
        return false
    }

    /**
     * 確定したかなテキストを見出し語バッファに追加します。
     *
     * スペースが入力された場合は変換を開始します。
     * 大文字入力（Shift押下）された場合は送り仮名入力状態（[SKKStateOkurigana]）へ遷移します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param text    確定したかなテキスト
     * @param initial 入力に使われた最初の 1 文字
     * @param isUpper 大文字入力（Shift押下）されたかどうか
     */
    override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
        if (text == " ") {
            context.conversionStart()
            return
        }
        if (isUpper) {
            if (context.headword.isEmpty()) {
                if (text != null) {
                    context.insertHeadwordText(text)
                }
            } else {
                context.setOkuriConsonant(null)
                context.okurigana = null
                context.changeState(SKKStateOkurigana.INSTANCE)
                SKKStateOkurigana.INSTANCE.processText(context, text, initial, false)
            }
        } else {
            if (text != null) {
                context.insertHeadwordText(text)
            }
        }
    }

    override fun onFinishRomaji(context: SKKEngine) {
    }

    // --- 削除・キャンセル ---

    /**
     * 見出し語バッファから 1 文字削除します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 削除が行われた場合は true
     */
    override fun processBackspace(context: SKKEngine): Boolean {
        return context.deleteHeadwordCharBeforeCursor()
    }

    override fun beforeBackspace(context: SKKEngine) {
    }

    /**
     * 見出し語バッファから文字が削除された後の処理を行います。
     * バッファが空になった場合は確定モード（[SKKStateDirect]）へ戻ります。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun afterBackspace(context: SKKEngine) {
        val headword = context.headword
        val len = headword.length
        val hasComposing = context.hasComposing()

        if (len == 0 && !hasComposing) {
            context.changeState(SKKStateDirect.INSTANCE)
        }
    }

    /**
     * 見出し語入力をキャンセルし、確定モード（[SKKStateDirect]）へ戻ります。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に true
     */
    override fun handleCancel(context: SKKEngine): Boolean {
        context.changeState(SKKStateDirect.INSTANCE)
        return true
    }

    // --- 確定・モード切替 ---

    /**
     * 現在の見出し語バッファの内容をそのまま確定させます。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に true
     */
    override fun finish(context: SKKEngine): Boolean {
        val headword = context.headword
        val len = headword.length
        if (len > 0) {
            val text = context.convertText(headword)
            context.commitTextSKK(text, 1)
        }
        return true
    }

    /**
     * ひらがな/カタカナをトグルした際、現在のバッファ内容をトグル後の文字種で確定させます。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun toggleKana(context: SKKEngine) {
        val headword = context.headword
        val len = headword.length
        if (len > 0) {
            val toggledMode = context.getToggledKanaMode()
            if (toggledMode != null) {
                val text = toggledMode.convertText(headword)
                context.commitTextSKK(text, 1)
            }
        }
        context.changeState(SKKStateDirect.INSTANCE)
    }

    /**
     * エディタに表示する未確定の見出し語文字列を取得します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 現在の見出し語、または null
     */
    override fun getComposingText(context: SKKEngine): CharSequence {
        val headword = context.headword
        return context.convertText(headword)
    }
}
