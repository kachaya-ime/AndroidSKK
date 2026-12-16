package io.github.kachaya.skk.engine

import android.view.KeyEvent

/**
 * 確定モード（通常の直接入力状態）を管理するクラスです。
 *
 * SKK の基本となる状態であり、入力された文字はローマ字かな変換を経て直接エディタへコミットされます。
 * 大文字入力（Shift押下）による見出し語入力（[SKKStateHeadword]）への遷移や、
 * スラッシュ入力による Abbrev モード（[SKKStateAbbrev]）への遷移の起点となります。
 * また、単語登録セッション中のスペースキー等の特殊な挙動もこのクラスで制御されます。
 */
enum class SKKStateDirect : SKKState {
    /** シングルトンインスタンス。 */
    INSTANCE;

    // --- 状態フラグ ---

    /**
     * 確定モードは一時的な入力状態ではありません。
     *
     * @return 常に false
     */
    override fun isTransient(): Boolean = false

    /**
     * 確定モードは候補選択中ではありません。
     *
     * @return 常に false
     */
    override fun isConverting(): Boolean = false

    // --- メタ情報 ---

    /**
     * 確定モードでは状態を示すシンボルを表示しません。
     *
     * @return null
     */
    override fun getText(): String? = null

    /**
     * 確定モードでは状態を示すアイコンを表示しません。
     *
     * @return [SKKIcon.NONE]
     */
    override fun getIcon(): SKKIcon = SKKIcon.NONE

    // --- キー入力処理 ---

    /**
     * キー入力を処理します。
     * 単語登録中など、特定のコンテキストにおけるスペースキー等の挙動を制御します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param code    Unicode コードポイント、または特殊な制御コード
     * @return イベントを消費した場合は true
     */
    override fun processKey(context: SKKEngine, code: Int): Boolean {
        val isSpace = code == ' '.code
        val hasRegistration = !context.isRegistrationStackEmpty()

        if (isSpace && hasRegistration) {
            val regInfo = context.peekRegistrationInfo()
            val entryLen = regInfo?.entry?.length ?: 0
            if (entryLen == 0) {
                return true // 登録単語が空の状態でのスペースは無視
            }
        }
        return false
    }

    /**
     * Ctrl キーと同時押しのキー入力を処理します。
     * 再変換（Ctrl-U）、かなモードへの復帰（Ctrl-J）、キャンセル（Ctrl-G）、
     * および単語登録中のカーソル移動ブロックなどを処理します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param action  割り当てられている CtrlAction
     * @return イベントを消費した場合は true
     */
    override fun processShortcutAction(context: SKKEngine, action: ShortcutAction): Boolean {
        return when (action) {
            ShortcutAction.RE_CONVERSION -> context.reConversion()
            ShortcutAction.CONVERT_PREV_WORD -> context.convertTextBeforeCursor()
            ShortcutAction.CONVERT_NEXT_WORD -> context.convertTextAfterCursor()
            ShortcutAction.KANA_KEY -> {
                context.handleKanaKey()
                true
            }
            ShortcutAction.CANCEL -> context.handleCancel()
            ShortcutAction.TOGGLE_KANA -> {
                context.toggleKana()
                true
            }
            ShortcutAction.TOGGLE_EN_JP -> {
                context.toggleEnglishJapanese()
                true
            }
            ShortcutAction.FORWARD_DELETE -> {
                context.sendDownUpKeyEvents(KeyEvent.KEYCODE_FORWARD_DEL)
                true
            }
            ShortcutAction.DELETE_CHAR -> {
                if (!context.handleBackspace()) {
                    context.sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                }
                true
            }
            ShortcutAction.LINE_START -> {
                context.sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_HOME)
                true
            }
            ShortcutAction.LINE_END -> {
                context.sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_END)
                true
            }
            ShortcutAction.KILL_LINE -> context.handleKillLine()
            ShortcutAction.KILL_LINE_BACKWARD -> context.handleKillLineBackward()
            ShortcutAction.KILL_WORD_BACKWARD -> context.handleKillWordBackward()
            ShortcutAction.LAUNCH_SETTINGS -> {
                context.launchSettings()
                true
            }
            ShortcutAction.OPEN_EMOJI -> {
                context.openEmojiPicker()
                true
            }
            ShortcutAction.INSERT_NEWLINE -> {
                context.sendShiftEnter()
                true
            }

            // カーソル移動のガード
            ShortcutAction.CURSOR_UP,
            ShortcutAction.CURSOR_DOWN,
            ShortcutAction.CURSOR_LEFT,
            ShortcutAction.CURSOR_RIGHT -> {
                // 単語登録中はモード側に処理を流さず、カーソル移動をブロックする
                !context.isRegistrationStackEmpty()
            }
            else -> false
        }
    }

    /**
     * Tab キーの入力を処理します。確定モードでは消費しません。
     *
     * @param context   SKKエンジンのコンテキスト
     * @param isShifted Shift押下中かどうか
     * @return 常に false
     */
    override fun processTab(context: SKKEngine, isShifted: Boolean): Boolean = false

    /**
     * Enter キーの入力を処理します。
     * 単語登録中の場合は登録を完了（確定）させます。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 単語登録を完了した場合は true
     */
    override fun processEnter(context: SKKEngine): Boolean {
        if (!context.isRegistrationStackEmpty()) {
            context.finishRegistration()
            return true
        }
        return false
    }

    /**
     * 方向（DPAD）キー入力を処理します。
     * 見出し語入力中でなければ、システムによる標準的なカーソル移動を許可します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param keyCode KeyEventで定義されているキーコード
     * @return イベントを消費した場合は true
     */
    override fun processDpad(context: SKKEngine, keyCode: Int): Boolean {
        // 単語登録中（バッファあり）の状態であれば、システムへのカーソル移動をブロックする
        return !context.canMoveCursor()
    }

    /**
     * 確定モードでは Back キーイベントを消費しません。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に false
     */
    override fun handleBackKey(context: SKKEngine): Boolean = false

    // --- ライフサイクル ---

    /**
     * 確定モードに遷移した際の初期化処理を行います。
     * 進行中のローマ字変換バッファ、変換候補、補完リストをリセットし、
     * クリーンな直接入力状態を構築します。単語登録スタックは維持されます。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun onEnterState(context: SKKEngine) {
        context.clearBuffers()
    }

    /**
     * 確定モードを脱ける際の処理を行います。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun onExitState(context: SKKEngine) {
    }

    // --- テキスト入力処理 ---

    /**
     * ローマ字かな変換エンジンによる拡張入力（q, l, /, >, <, ? 等）を処理します。
     * かなモードのトグル、英数モードへの切替、Abbrev 状態（[SKKStateAbbrev]）への遷移、
     * および接頭辞・接尾辞を伴う見出し語入力の開始を行います。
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

        return when (text) {
            "q" -> {
                if (isUpper) {
                    context.changeState(SKKStateHeadword.INSTANCE)
                } else {
                    toggleKana(context)
                }
                true
            }
            "l" -> {
                if (isUpper) {
                    context.changeMode(SKKModeFullLatin.INSTANCE, true)
                } else {
                    context.changeMode(SKKModeHalfLatin.INSTANCE, true)
                }
                true
            }
            "/" -> {
                context.changeState(SKKStateAbbrev.INSTANCE, true)
                true
            }
            ">", "<", "?" -> {
                // DDSKK 仕様: 接頭辞・接尾辞トリガによる見出し語入力開始
                context.changeState(SKKStateHeadword.INSTANCE)
                context.headword.append('>')
                true
            }
            else -> false
        }
    }

    /**
     * 確定したテキストを処理します。
     * 大文字入力の場合は見出し語入力状態（[SKKStateHeadword]）へ遷移して入力を継続します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param text    入力されたかな、または記号文字列
     * @param initial 入力に使われた最初の 1 文字
     * @param isUpper 大文字入力（Shift押下）されたかどうか
     */
    override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
        if (isUpper) {
            context.changeState(SKKStateHeadword.INSTANCE)
            if (text != null) {
                SKKStateHeadword.INSTANCE.processText(context, text, initial, false)
            }
        } else {
            if (text != null) {
                val converted = context.convertText(text)
                context.commitTextSKK(converted, 1)
            }
        }
    }

    /**
     * ローマ字かな変換が完了した際の通知を処理します。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun onFinishRomaji(context: SKKEngine) {
    }

    // --- 削除・キャンセル ---

    /**
     * バックスペースキーによる削除処理を行います。
     * 単語登録中の場合は、登録バッファの末尾を 1 文字削除します。
     * バッファが空の状態で押された場合は、単語登録をキャンセルして前の状態に戻ります。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 削除イベントを消費した場合は true
     */
    override fun processBackspace(context: SKKEngine): Boolean {
        if (!context.isRegistrationStackEmpty()) {
            val regInfo = context.peekRegistrationInfo()
            val len = regInfo?.entry?.length ?: 0
            if (len > 0) {
                regInfo!!.entry.deleteCharAt(len - 1)
            } else {
                // バッファが空なら登録自体をキャンセル
                context.cancelRegister()
            }
            return true
        }
        return false
    }

    /**
     * バックスペース前の処理を行います。確定モードでは特に行いません。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun beforeBackspace(context: SKKEngine) {
    }

    /**
     * バックスペース後の処理を行います。確定モードでは特に行いません。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun afterBackspace(context: SKKEngine) {
    }

    /**
     * 入力操作の中断処理を行います。
     * 単語登録セッションの中断や、再変換のトリガーとして機能します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 何らかの中断処理が実行された場合は true
     */
    override fun handleCancel(context: SKKEngine): Boolean {
        val hasRegistration = !context.isRegistrationStackEmpty()
        if (hasRegistration) {
            context.cancelRegister()
            return true
        }
        return context.reConversion()
    }

    // --- 確定・モード切替 ---

    /**
     * 現在の入力を強制的に確定させます。確定モードでは特に行いません。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に false
     */
    override fun finish(context: SKKEngine): Boolean = false

    /**
     * かなモード（ひらがな/カタカナ）を交互に切り替えます。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun toggleKana(context: SKKEngine) {
        val nextMode = context.getToggledKanaMode()
        if (nextMode != null) {
            context.changeMode(nextMode, false)
        }
    }

    /**
     * 未確定文字列を取得します。確定モードでは常に null です。
     *
     * @param context SKKエンジンのコンテキスト
     * @return null
     */
    override fun getComposingText(context: SKKEngine): CharSequence? = null
}
