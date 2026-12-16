package io.github.kachaya.skk.engine

import android.view.KeyEvent

/**
 * 後から変換（Ctrl-L / Ctrl-R）時の候補選択状態（▼）を管理するクラスです。
 *
 * 通常の見出し語入力（▽）から開始された変換状態（[SKKStateHeadwordConversion]）とは異なり、
 * キャンセルやバックスペース時に見出し語入力状態ではなく直接入力状態（[SKKStateDirect]）へ戻り、
 * エディタ上の元の文字列を復元します。
 */
enum class SKKStatePostConversion : SKKState {
    /** シングルトンインスタンス。 */
    INSTANCE;

    override fun isTransient(): Boolean = true

    override fun isConverting(): Boolean = true

    override fun getText(): String = "▼"

    override fun getIcon(): SKKIcon = SKKIcon.NONE

    override fun processKey(context: SKKEngine, code: Int): Boolean {
        when (code) {
            ' '.code -> context.chooseAdjacentCandidate(true)
            'x'.code -> context.chooseAdjacentCandidate(false)
            'X'.code -> context.purgeCurrentCandidate()
            else -> {
                // その他のキー入力は現在の候補を確定してから処理
                context.pickCurrentCandidate()
                context.processKey(code)
            }
        }
        return true
    }

    override fun processShortcutAction(context: SKKEngine, action: ShortcutAction): Boolean {
        return when (action) {
            ShortcutAction.CURSOR_DOWN -> {
                context.chooseCandidate2D(1, 0)
                true
            }
            ShortcutAction.CURSOR_UP -> {
                context.chooseCandidate2D(-1, 0)
                true
            }
            ShortcutAction.CURSOR_RIGHT -> {
                context.chooseCandidate2D(0, 1)
                true
            }
            ShortcutAction.CURSOR_LEFT -> {
                context.chooseCandidate2D(0, -1)
                true
            }
            ShortcutAction.KANA_KEY -> {
                context.handleKanaKey()
                true
            }
            ShortcutAction.CANCEL -> handleCancel(context)
            ShortcutAction.TOGGLE_KANA -> {
                context.toggleKana()
                true
            }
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
            ShortcutAction.DELETE_CHAR -> handleCancel(context)
            ShortcutAction.FORWARD_DELETE,
            ShortcutAction.LINE_START,
            ShortcutAction.LINE_END,
            ShortcutAction.KILL_LINE -> true
            else -> false
        }
    }

    override fun processTab(context: SKKEngine, isShifted: Boolean): Boolean {
        context.chooseAdjacentCandidate(!isShifted)
        return true
    }

    override fun processEnter(context: SKKEngine): Boolean {
        context.pickCurrentCandidate()
        return true
    }

    override fun processDpad(context: SKKEngine, keyCode: Int): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> context.chooseCandidate2D(-1, 0)
            KeyEvent.KEYCODE_DPAD_DOWN -> context.chooseCandidate2D(1, 0)
            KeyEvent.KEYCODE_DPAD_LEFT -> context.chooseCandidate2D(0, -1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> context.chooseCandidate2D(0, 1)
        }
        return true
    }

    override fun handleBackKey(context: SKKEngine): Boolean = handleCancel(context)

    override fun onEnterState(context: SKKEngine) {
    }

    override fun onExitState(context: SKKEngine) {
    }

    override fun processRomajiExtension(context: SKKEngine, text: String?, isUpper: Boolean): Boolean {
        if (text == "q") {
            context.pickCurrentCandidateAsKatakana(isUpper)
            return true
        }
        return false
    }

    override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
        context.pickCurrentCandidate()
        SKKStateDirect.INSTANCE.processText(context, text, initial, isUpper)
    }

    override fun onFinishRomaji(context: SKKEngine) {
    }

    override fun processBackspace(context: SKKEngine): Boolean = handleCancel(context)

    override fun beforeBackspace(context: SKKEngine) {
    }

    override fun afterBackspace(context: SKKEngine) {
        context.reset()
        context.changeState(SKKStateDirect.INSTANCE)
    }

    override fun handleCancel(context: SKKEngine): Boolean {
        context.reset()
        context.changeState(SKKStateDirect.INSTANCE)
        return true
    }

    override fun finish(context: SKKEngine): Boolean {
        context.pickCurrentCandidate()
        return true
    }

    override fun toggleKana(context: SKKEngine) {
        context.pickCurrentCandidate()
        SKKStateDirect.INSTANCE.toggleKana(context)
    }

    override fun getComposingText(context: SKKEngine): CharSequence {
        val candidate = context.getCurrentCandidate()
        return context.convertText(candidate)
    }
}
