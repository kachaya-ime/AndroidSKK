package io.github.kachaya.skk.engine

/**
 * Abbrev モードの見出し語入力状態（▽）を管理するオブジェクトです。
 *
 * ローマ字かな変換を行わず、入力されたアルファベットを直接見出し語（Headword）として蓄積します。
 * スペースキーにより、蓄積された英単語等をキーとした漢字変換（[SKKStateAbbrevConversion]）を開始します。
 * Tab キーまたは Ctrl-I により辞書からの補完候補（Suggestions）を表示します。
 */
data object SKKStateAbbrev : SKKState {

    // --- 状態フラグ ---

    override val isTransient: Boolean = true

    override val isConverting: Boolean = false

    // --- メタ情報 ---

    override val text: String = "Aｱ"

    override val icon: SKKIcon = SKKIcon.ABBREV

    // --- キー入力処理 ---

    override fun processKey(context: SKKEngine, code: Int): Boolean {
        val headword = context.headword
        when (code) {
            ' '.code -> {
                if (headword.isNotEmpty()) {
                    context.abbrevConversionStart()
                }
            }
            '>'.code -> {
                // "today", "date", "now" 等のキーワード判定を行い、動的候補を表示
                if (context.showDynamicCandidates(headword.toString())) {
                    return true
                }
                headword.append('>')
            }
            '.'.code -> context.pickCurrentSuggestion()
            else -> headword.append(code.toChar())
        }
        return true
    }

    override fun processShortcutAction(context: SKKEngine, action: ShortcutAction): Boolean = when (action) {
        ShortcutAction.KANA_KEY -> {
            context.handleKanaKey()
            true
        }
        ShortcutAction.TOGGLE_KANA -> {
            // DDSKK 仕様 6.3.2: Abbrev モードでの Ctrl-Q (TOGGLE_KANA) は、
            // ▽マークから C-q 打鍵位置までのアルファベットを全角アルファベットに変換して確定
            val headword = context.headword
            if (headword.isNotEmpty()) {
                RomajiConverter.toWideLatin(headword)?.let { text ->
                    context.commitTextSKK(text, 1)
                }
            }
            context.reset()
            context.changeState(SKKStateDirect)
            true
        }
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
        ShortcutAction.CANCEL -> handleCancel(context)
        ShortcutAction.TOGGLE_EN_JP -> {
            context.toggleEnglishJapanese()
            true
        }
        ShortcutAction.DELETE_CHAR -> {
            context.handleBackspace()
            true
        }
        ShortcutAction.KILL_LINE_BACKWARD -> context.killHeadwordToLineStart()
        ShortcutAction.KILL_WORD_BACKWARD -> context.killWordHeadwordBackward()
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

        // カーソル移動・編集のガード: Abbrev 入力中はエディタの移動や削除を抑制する
        ShortcutAction.CURSOR_UP,
        ShortcutAction.CURSOR_DOWN,
        ShortcutAction.CURSOR_LEFT,
        ShortcutAction.CURSOR_RIGHT,
        ShortcutAction.FORWARD_DELETE,
        ShortcutAction.LINE_START,
        ShortcutAction.LINE_END,
        ShortcutAction.KILL_LINE -> true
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

    override fun processDpad(context: SKKEngine, keyCode: Int): Boolean = true

    override fun handleBackKey(context: SKKEngine): Boolean = handleCancel(context)

    // --- ライフサイクル ---

    override fun onEnterState(context: SKKEngine) {
        context.clearCandidates()
    }

    // --- テキスト入力処理 ---

    override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
        context.headword.append(text)
    }

    // --- 削除・キャンセル ---

    override fun processBackspace(context: SKKEngine): Boolean {
        val headword = context.headword
        if (headword.isNotEmpty()) {
            headword.deleteCharAt(headword.length - 1)
            return true
        }
        return false
    }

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
            context.commitTextSKK(headword, 1)
            return true
        }
        return false
    }

    override fun toggleKana(context: SKKEngine) {
        finish(context)
        context.changeState(SKKStateDirect)
        SKKStateDirect.toggleKana(context)
    }

    override fun getComposingText(context: SKKEngine): CharSequence = context.headword
}
