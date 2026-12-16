package io.github.kachaya.skk.engine

import android.view.KeyEvent

/**
 * Abbrev モードでの変換候補選択状態（▼）を管理するオブジェクトです。
 *
 * [SKKStateAbbrev] で入力された見出し語に基づき、辞書から検索された候補リストの中から
 * ユーザーが目的の単語を選択しているフェーズです。
 */
data object SKKStateAbbrevConversion : SKKState {

    // --- 状態フラグ ---

    override val isTransient: Boolean = true

    override val isConverting: Boolean = true

    // --- メタ情報 ---

    override val text: String = "▼"

    override val icon: SKKIcon = SKKIcon.NONE

    // --- キー入力処理 ---

    override fun processKey(context: SKKEngine, code: Int): Boolean {
        when (code) {
            ' '.code -> context.chooseAdjacentCandidate(true)
            '>'.code -> {
                context.pickCurrentCandidate()
                context.changeState(SKKStateHeadword)
                context.headword.append('>')
            }
            'x'.code -> context.chooseAdjacentCandidate(false)
            'X'.code -> context.purgeCurrentCandidate()
            else -> {
                context.pickCurrentCandidate()
                context.processKey(code)
            }
        }
        return true
    }

    override fun processShortcutAction(context: SKKEngine, action: ShortcutAction): Boolean = when (action) {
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
        ShortcutAction.DELETE_CHAR -> {
            context.handleBackspace()
            true
        }
        ShortcutAction.FORWARD_DELETE,
        ShortcutAction.LINE_START,
        ShortcutAction.LINE_END,
        ShortcutAction.KILL_LINE -> true
        else -> false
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

    // --- テキスト入力処理 ---

    override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
        context.pickCurrentCandidate()
        SKKStateDirect.processText(context, text, initial, isUpper)
    }

    // --- 削除・キャンセル ---

    override fun processBackspace(context: SKKEngine): Boolean = false

    override fun afterBackspace(context: SKKEngine) {
        context.changeState(SKKStateAbbrev)
    }

    override fun handleCancel(context: SKKEngine): Boolean {
        context.changeState(SKKStateAbbrev)
        return true
    }

    // --- 確定・モード切替 ---

    override fun finish(context: SKKEngine): Boolean {
        context.pickCurrentCandidate()
        return true
    }

    override fun toggleKana(context: SKKEngine) {
        context.pickCurrentCandidate()
        SKKStateDirect.toggleKana(context)
    }

    override fun getComposingText(context: SKKEngine): CharSequence =
        context.convertText(context.currentCandidate)
}
