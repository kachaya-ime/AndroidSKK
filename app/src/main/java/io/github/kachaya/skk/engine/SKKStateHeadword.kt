package io.github.kachaya.skk.engine

import android.view.KeyEvent

/**
 * 見出し語入力モード（▽）の状態を管理するオブジェクトです。
 *
 * 漢字変換のキーとなる読み（見出し語）をバッファに蓄積します。
 * スペースキーにより漢字変換（[SKKStateHeadwordConversion]）を開始し、
 * Tab キーまたは Ctrl-I により辞書からの補完候補（Suggestions）を表示します。
 */
data object SKKStateHeadword : SKKState {

    // --- 状態フラグ ---

    override val isTransient: Boolean = true

    override val isConverting: Boolean = false

    // --- メタ情報 ---

    override val text: String = "▽"

    override val icon: SKKIcon = SKKIcon.NONE

    // --- キー入力処理 ---

    override fun processKey(context: SKKEngine, code: Int): Boolean = false

    override fun processShortcutAction(context: SKKEngine, action: ShortcutAction): Boolean = when (action) {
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
            context.headwordCursor = 0
            true
        }
        ShortcutAction.LINE_END -> {
            context.headwordCursor = context.headword.length
            true
        }
        ShortcutAction.FORWARD_DELETE -> context.deleteHeadwordCharAfterCursor()
        ShortcutAction.KILL_LINE -> context.killHeadwordToLineEnd()
        ShortcutAction.CURSOR_UP,
        ShortcutAction.CURSOR_DOWN -> true
        else -> false
    }

    override fun processTab(context: SKKEngine, isShifted: Boolean): Boolean {
        val suggestions = context.suggestionList
        if (suggestions.isNullOrEmpty()) {
            context.updateSuggestions()
        } else {
            context.chooseAdjacentSuggestion(!isShifted)
        }
        return true
    }

    override fun processEnter(context: SKKEngine): Boolean {
        finish(context)
        context.changeState(SKKStateDirect)
        return true
    }

    override fun processDpad(context: SKKEngine, keyCode: Int): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> context.moveHeadwordCursor(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> context.moveHeadwordCursor(1)
        }
        return true
    }

    override fun handleBackKey(context: SKKEngine): Boolean = handleCancel(context)

    // --- ライフサイクル ---

    override fun onEnterState(context: SKKEngine) {
        context.clearCandidates()
        context.resetHeadwordCursor()
    }

    // --- テキスト入力処理 ---

    override fun processRomajiExtension(context: SKKEngine, text: String?, isUpper: Boolean): Boolean {
        if (text == null) return false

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
                context.changeState(SKKStateOkurigana)
            } else {
                // 選択中の補完候補（Suggestion）があればそれを採用
                context.currentSuggestion?.let { suggestion ->
                    context.headword.setLength(0)
                    context.headword.append(suggestion)
                }
                toggleKana(context)
            }
            return true
        }
        return false
    }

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
                context.changeState(SKKStateOkurigana)
                SKKStateOkurigana.processText(context, text, initial, false)
            }
        } else if (text != null) {
            context.insertHeadwordText(text)
        }
    }

    // --- 削除・キャンセル ---

    override fun processBackspace(context: SKKEngine): Boolean =
        context.deleteHeadwordCharBeforeCursor()

    override fun afterBackspace(context: SKKEngine) {
        if (context.headword.isEmpty() && !context.isComposing) {
            context.changeState(SKKStateDirect)
        }
    }

    override fun handleCancel(context: SKKEngine): Boolean {
        context.changeState(SKKStateDirect)
        return true
    }

    // --- 確定・モード切替 ---

    override fun finish(context: SKKEngine): Boolean {
        val headword = context.headword
        if (headword.isNotEmpty()) {
            val text = context.convertText(headword)
            context.commitTextSKK(text, 1)
        }
        return true
    }

    override fun toggleKana(context: SKKEngine) {
        val headword = context.headword
        if (headword.isNotEmpty()) {
            context.getToggledKanaMode()?.let { toggledMode ->
                val text = toggledMode.convertText(headword)
                context.commitTextSKK(text, 1)
            }
        }
        context.changeState(SKKStateDirect)
    }

    override fun getComposingText(context: SKKEngine): CharSequence =
        context.convertText(context.headword)
}
