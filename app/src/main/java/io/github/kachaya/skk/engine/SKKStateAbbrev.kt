package io.github.kachaya.skk.engine

/**
 * Abbrev モードの見出し語入力状態（▽）を管理するクラスです。
 *
 * ローマ字かな変換を行わず、入力されたアルファベットを直接見出し語（Headword）として蓄積します。
 * スペースキーにより、蓄積された英単語等をキーとした漢字変換（[SKKStateAbbrevConversion]）を開始します。
 * Tab キーまたは Ctrl-I により辞書からの補完候補（Suggestions）を表示します。
 */
enum class SKKStateAbbrev : SKKState {
    /** シングルトンインスタンス。 */
    INSTANCE;

    // --- 状態フラグ ---

    /**
     * この状態が一時的な入力状態であることを示します。
     *
     * @return 常に true
     */
    override fun isTransient(): Boolean = true

    /**
     * Abbrev モードは候補選択中ではありません。
     *
     * @return 常に false
     */
    override fun isConverting(): Boolean = false

    // --- メタ情報 ---

    /**
     * 状態表示シンボルを取得します。
     *
     * @return "Aｱ"
     */
    override fun getText(): String = "Aｱ"

    /**
     * abbrev モード有効時に表示するアイコンの種類を取得します。
     *
     * @return [SKKIcon.ABBREV]
     */
    override fun getIcon(): SKKIcon = SKKIcon.ABBREV

    // --- キー入力処理 ---

    /**
     * キー入力を処理します。
     * 入力されたアルファベットを見出し語バッファに追加し、スペースキーで変換を開始します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param code    Unicode コードポイント
     * @return 常に true（イベントを消費）
     */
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

    /**
     * Ctrlキーと同時押しのキー入力を処理します。
     * 補完候補の選択や削除、キャンセル等を処理します。
     * Abbrev 入力中は、モード側によるカーソル移動をブロックします。
     *
     * @param context SKKエンジンのコンテキスト
     * @param action  割り当てられている CtrlAction
     * @return イベントを消費した場合は true
     */
    override fun processShortcutAction(context: SKKEngine, action: ShortcutAction): Boolean {
        return when (action) {
            ShortcutAction.KANA_KEY -> {
                context.handleKanaKey()
                true
            }
            ShortcutAction.TOGGLE_KANA -> {
                // DDSKK 仕様 6.3.2: Abbrev モードでの Ctrl-Q (TOGGLE_KANA) は、
                // ▽マークから C-q 打鍵位置までのアルファベットを全角アルファベットに変換して確定
                val headword = context.headword
                if (headword.isNotEmpty()) {
                    val text = RomajiConverter.toWideLatin(headword)
                    if (text != null) {
                        context.commitTextSKK(text, 1)
                    }
                }
                context.reset()
                context.changeState(SKKStateDirect.INSTANCE)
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
            ShortcutAction.CANCEL -> {
                // キャンセル（SKKState のデフォルト処理を統合）
                handleCancel(context)
            }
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
    }

    /**
     * Tab キーの入力を処理します。
     * 補完リストが未表示なら補完を開始し、表示中なら選択を切り替えます。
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
     * Enter キー入力を処理します。確定して Direct モードへ遷移します。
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
     * 方向キー入力を処理します。
     * Abbrev 入力中は、標準のカーソル移動動作を抑制します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param keyCode KeyEvent で定義されているキーコード
     * @return 常に true
     */
    override fun processDpad(context: SKKEngine, keyCode: Int): Boolean = true

    /**
     * Back キー入力を処理します。キャンセルとして扱います。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に true
     */
    override fun handleBackKey(context: SKKEngine): Boolean = handleCancel(context)

    // --- ライフサイクル ---

    /**
     * Abbrev 入力状態へ遷移した際の初期化を行います。
     * 前の状態の候補表示が残らないよう、クリーンアップを実行します。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun onEnterState(context: SKKEngine) {
        context.clearCandidates()
    }

    override fun onExitState(context: SKKEngine) {
    }

    // --- テキスト入力処理 ---

    override fun processRomajiExtension(context: SKKEngine, text: String?, isUpper: Boolean): Boolean = false

    /**
     * テキスト入力を処理します。入力されたテキストを見出し語バッファに追加します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param text    入力されたテキスト
     * @param initial 入力に使われた最初の 1 文字
     * @param isUpper 大文字入力（Shift押下）されたかどうか
     */
    override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
        val headword = context.headword
        headword.append(text)
    }

    override fun onFinishRomaji(context: SKKEngine) {
    }

    // --- 削除・キャンセル ---

    /**
     * バックスペースキーによる削除処理を行います。
     * @param context SKKエンジンのコンテキスト
     * @return 削除イベントを消費した場合は true
     */
    override fun processBackspace(context: SKKEngine): Boolean {
        val headword = context.headword
        val len = headword.length
        if (len > 0) {
            headword.deleteCharAt(len - 1)
            return true
        }
        return false
    }

    override fun beforeBackspace(context: SKKEngine) {
    }

    /**
     * バックスペース後の処理を行います。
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
     * Abbrev 入力をキャンセルし、確定モード（[SKKStateDirect]）へ戻ります。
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
     * 現在のバッファ内容をそのまま確定させます。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 確定処理が行われた場合は true
     */
    override fun finish(context: SKKEngine): Boolean {
        val headword = context.headword
        val len = headword.length
        if (len > 0) {
            context.commitTextSKK(headword, 1)
            return true
        }
        return false
    }

    /**
     * かなモード（ひらがな/カタカナ）をトグルします。
     * 確定させてから Direct モードのトグル処理を呼びます。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun toggleKana(context: SKKEngine) {
        finish(context)
        context.changeState(SKKStateDirect.INSTANCE)
        SKKStateDirect.INSTANCE.toggleKana(context)
    }

    /**
     * エディタに表示する未確定の文字列を取得します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 現在のバッファ内容
     */
    override fun getComposingText(context: SKKEngine): CharSequence = context.headword
}
