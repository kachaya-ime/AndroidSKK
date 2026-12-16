package io.github.kachaya.skk.engine

import android.view.KeyEvent

/**
 * 確定モード（通常の直接入力状態）を管理するオブジェクトです。
 *
 * SKK の基本となる状態であり、入力された文字はローマ字かな変換を経て直接エディタへコミットされます。
 * 大文字入力（Shift押下）による見出し語入力（[SKKStateHeadword]）への遷移や、
 * スラッシュ入力による Abbrev モード（[SKKStateAbbrev]）への遷移の起点となります。
 * また、単語登録セッション中のスペースキー等の特殊な挙動もこのオブジェクトで制御されます。
 */
data object SKKStateDirect : SKKState {

    // --- 状態フラグ ---

    override val isTransient: Boolean = false

    override val isConverting: Boolean = false

    // --- メタ情報 ---

    override val text: String? = null

    override val icon: SKKIcon = SKKIcon.NONE

    // --- キー入力処理 ---

    override fun processKey(context: SKKEngine, code: Int): Boolean {
        val isSpace = code == ' '.code
        val hasRegistration = !context.isRegistrationStackEmpty

        if (isSpace && hasRegistration) {
            val regInfo = context.peekRegistrationInfo()
            val entryLen = regInfo?.entry?.length ?: 0
            if (entryLen == 0) {
                return true // 登録単語が空の状態でのスペースは無視
            }
        }
        return false
    }

    override fun processShortcutAction(context: SKKEngine, action: ShortcutAction): Boolean = when (action) {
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
            !context.isRegistrationStackEmpty
        }
        else -> false
    }

    override fun processTab(context: SKKEngine, isShifted: Boolean): Boolean = false

    override fun processEnter(context: SKKEngine): Boolean {
        if (!context.isRegistrationStackEmpty) {
            context.finishRegistration()
            return true
        }
        return false
    }

    override fun processDpad(context: SKKEngine, keyCode: Int): Boolean {
        // 単語登録中（バッファあり）の状態であれば、システムへのカーソル移動をブロックする
        return !context.canMoveCursor()
    }

    override fun handleBackKey(context: SKKEngine): Boolean = false

    // --- ライフサイクル ---

    override fun onEnterState(context: SKKEngine) {
        context.clearBuffers()
    }

    // --- テキスト入力処理 ---

    override fun processRomajiExtension(context: SKKEngine, text: String?, isUpper: Boolean): Boolean {
        if (text == null) return false

        return when (text) {
            "q" -> {
                if (isUpper) {
                    context.changeState(SKKStateHeadword)
                } else {
                    toggleKana(context)
                }
                true
            }
            "l" -> {
                context.changeMode(if (isUpper) SKKModeFullLatin else SKKModeHalfLatin, true)
                true
            }
            "/" -> {
                context.changeState(SKKStateAbbrev, true)
                true
            }
            ">", "<", "?" -> {
                // DDSKK 仕様: 接頭辞・接尾辞トリガによる見出し語入力開始
                context.changeState(SKKStateHeadword)
                context.headword.append('>')
                true
            }
            else -> false
        }
    }

    override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
        if (isUpper) {
            context.changeState(SKKStateHeadword)
            if (text != null) {
                SKKStateHeadword.processText(context, text, initial, false)
            }
        } else if (text != null) {
            val converted = context.convertText(text)
            context.commitTextSKK(converted, 1)
        }
    }

    // --- 削除・キャンセル ---

    override fun processBackspace(context: SKKEngine): Boolean {
        if (!context.isRegistrationStackEmpty) {
            val regInfo = context.peekRegistrationInfo()
            val entry = regInfo?.entry
            if (entry != null && entry.isNotEmpty()) {
                entry.deleteCharAt(entry.length - 1)
            } else {
                // バッファが空なら登録自体をキャンセル
                context.cancelRegister()
            }
            return true
        }
        return false
    }

    override fun handleCancel(context: SKKEngine): Boolean {
        if (!context.isRegistrationStackEmpty) {
            context.cancelRegister()
            return true
        }
        return context.reConversion()
    }

    // --- 確定・モード切替 ---

    override fun finish(context: SKKEngine): Boolean = false

    override fun toggleKana(context: SKKEngine) {
        context.getToggledKanaMode()?.let { nextMode ->
            context.changeMode(nextMode, false)
        }
    }

    override fun getComposingText(context: SKKEngine): CharSequence? = null
}
