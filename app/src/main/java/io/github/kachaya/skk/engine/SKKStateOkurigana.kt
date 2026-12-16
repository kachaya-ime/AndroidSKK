package io.github.kachaya.skk.engine

/**
 * 送り仮名入力中（▽）の状態を管理するオブジェクトです。
 *
 * 見出し語入力モード（[SKKStateHeadword]）に続き、動詞や形容詞等の「送り仮名」を入力するフェーズです。
 * 送り仮名の最初の文字が入力された時点でその子音（送り子音）を特定し、
 * ローマ字変換が完了したタイミングで辞書検索（変換）を開始します。
 */
data object SKKStateOkurigana : SKKState {

    // --- 状態フラグ ---

    override val isTransient: Boolean = true

    override val isConverting: Boolean = false

    // --- メタ情報 ---

    override val text: String = "▽"

    override val icon: SKKIcon = SKKIcon.NONE

    // --- キー入力処理 ---

    override fun processKey(context: SKKEngine, code: Int): Boolean = false

    override fun processShortcutAction(context: SKKEngine, action: ShortcutAction): Boolean = when (action) {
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
        ShortcutAction.DELETE_CHAR -> {
            context.handleBackspace()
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

        // カーソル移動・編集のガード: 送り入力中はエディタの移動や削除を抑制する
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

    override fun processTab(context: SKKEngine, isShifted: Boolean): Boolean = true

    override fun processEnter(context: SKKEngine): Boolean {
        finish(context)
        context.changeState(SKKStateDirect)
        return true
    }

    override fun processDpad(context: SKKEngine, keyCode: Int): Boolean = true

    override fun handleBackKey(context: SKKEngine): Boolean = handleCancel(context)

    // --- テキスト入力処理 ---

    override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
        if (text == null) return
        val currentOkr = context.okurigana
        if (currentOkr == null) {
            context.okurigana = text
            context.setOkuriConsonant(initial.toString())
        } else {
            context.okurigana = currentOkr + text
        }
    }

    override fun onFinishRomaji(context: SKKEngine) {
        context.conversionStart()
    }

    // --- 削除・キャンセル ---

    override fun processBackspace(context: SKKEngine): Boolean {
        val okr = context.okurigana
        if (!okr.isNullOrEmpty()) {
            context.okurigana = okr.substring(0, okr.length - 1)
            return true
        }
        return false
    }

    override fun afterBackspace(context: SKKEngine) {
        if (context.okurigana.isNullOrEmpty()) {
            context.okurigana = null
            context.setOkuriConsonant(null)
            context.changeState(SKKStateHeadword)
        }
    }

    override fun handleCancel(context: SKKEngine): Boolean {
        context.okurigana = null
        context.setOkuriConsonant(null)
        context.changeState(SKKStateHeadword)
        return true
    }

    // --- 確定・モード切替 ---

    override fun finish(context: SKKEngine): Boolean = SKKStateHeadword.finish(context)

    override fun toggleKana(context: SKKEngine) {
        finish(context)
        context.changeState(SKKStateDirect)
        SKKStateDirect.toggleKana(context)
    }

    override fun getComposingText(context: SKKEngine): CharSequence = buildString {
        append(context.convertText(context.headword))
        append('*')
        context.okurigana?.let { okr ->
            append(context.convertText(okr))
        }
    }
}
