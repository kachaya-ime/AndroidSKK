package io.github.kachaya.skk.engine

import android.view.KeyEvent

/**
 * 漢字変換モード（▼）の状態を管理するオブジェクトです。
 *
 * 提示された変換候補リスト（[Candidate]）の中から、ユーザーが目的の単語を選択しているフェーズです。
 */
data object SKKStateHeadwordConversion : SKKState {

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
                // 現在の候補を確定し、即座に接尾語入力（>）を伴う見出し語入力を開始
                context.pickCurrentCandidate()
                context.changeState(SKKStateHeadword)
                context.headword.append('>')
            }
            'x'.code -> context.chooseAdjacentCandidate(false)
            'X'.code -> {
                // 選択中の候補をユーザー辞書から削除
                context.purgeCurrentCandidate()
            }
            else -> {
                // その他のキー入力は現在の候補を確定してから処理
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

    override fun processRomajiExtension(context: SKKEngine, text: String?, isUpper: Boolean): Boolean {
        if (text == "q") {
            context.pickCurrentCandidateAsKatakana(isUpper)
            return true
        }
        return false
    }

    override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
        context.pickCurrentCandidate()
        SKKStateDirect.processText(context, text, initial, isUpper)
    }

    // --- 削除・キャンセル ---

    override fun processBackspace(context: SKKEngine): Boolean = false

    override fun beforeBackspace(context: SKKEngine) {
        context.okurigana?.let { okurigana ->
            context.headword.append(okurigana)
            context.okurigana = null
            context.setOkuriConsonant(null)
        }
        context.restoreRemainingHeadword()
    }

    override fun afterBackspace(context: SKKEngine) {
        context.changeState(if (context.headword.isEmpty()) SKKStateDirect else SKKStateHeadword)
    }

    override fun handleCancel(context: SKKEngine): Boolean {
        context.changeState(SKKStateHeadword)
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
