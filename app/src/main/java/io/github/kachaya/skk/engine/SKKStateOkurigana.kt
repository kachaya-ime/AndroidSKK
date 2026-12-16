package io.github.kachaya.skk.engine

/**
 * 送り仮名入力中（▽）の状態を管理するクラスです。
 *
 * 見出し語入力モード（[SKKStateHeadword]）に続き、動詞や形容詞等の「送り仮名」を入力するフェーズです。
 * 送り仮名の最初の文字が入力された時点でその子音（送り子音）を特定し、
 * ローマ字変換が完了したタイミングで辞書検索（変換）を開始します。
 */
enum class SKKStateOkurigana : SKKState {
    /** シングルトンインスタンス。 */
    INSTANCE;

    // --- 状態フラグ ---

    /**
     * この状態が一時的なもの（確定が必要な状態）であることを示します。
     *
     * @return 常に true
     */
    override fun isTransient(): Boolean = true

    /**
     * 送り仮名入力中は候補選択中ではありません。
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
     * 送り仮名入力中のキー入力を処理します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param code    Unicode コードポイント
     * @return 常に false (SKKEngine 側で processRomaji 等へ流すため)
     */
    override fun processKey(context: SKKEngine, code: Int): Boolean = false

    /**
     * 送り仮名入力中の制御キー処理を行います。
     * 送り入力中は、モード側によるカーソル移動をブロックします。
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
    }

    /**
     * Tab キーの入力を処理します。
     * 送り仮名入力中は標準の Tab 動作を抑制します。
     *
     * @param context   SKKエンジンのコンテキスト
     * @param isShifted Shift押下中かどうか
     * @return 常に true
     */
    override fun processTab(context: SKKEngine, isShifted: Boolean): Boolean = true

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
     * 方向キーの入力を処理します。
     * 送り仮名入力中は標準の移動動作を抑制します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param keyCode キーコード
     * @return 常に true
     */
    override fun processDpad(context: SKKEngine, keyCode: Int): Boolean = true

    /**
     * Back キーイベントを処理します。キャンセルとして処理します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に true
     */
    override fun handleBackKey(context: SKKEngine): Boolean = handleCancel(context)

    // --- ライフサイクル ---

    override fun onEnterState(context: SKKEngine) {
    }

    override fun onExitState(context: SKKEngine) {
    }

    // --- テキスト入力処理 ---

    override fun processRomajiExtension(context: SKKEngine, text: String?, isUpper: Boolean): Boolean = false

    /**
     * 入力されたテキストを送り仮名バッファに追加します。
     *
     * 送り仮名の 1 文字目の場合は、その入力に使われた最初の子音を「送り子音」として
     * [SKKEngine] に登録します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param text    入力されたテキスト
     * @param initial 入力に使われた最初の文字
     * @param isUpper 大文字入力（Shift押下）かどうか
     */
    override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
        if (text != null) {
            val currentOkr = context.okurigana
            if (currentOkr == null) {
                context.okurigana = text
                val consonant = initial.toString()
                context.setOkuriConsonant(consonant)
            } else {
                val nextOkr = currentOkr + text
                context.okurigana = nextOkr
            }
        }
    }

    /**
     * 送り仮名のローマ字かな変換が 1 文字分完了した際の処理です。
     * 送り仮名の特定が完了したとみなし、辞書検索（変換開始）をトリガーします。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun onFinishRomaji(context: SKKEngine) {
        context.conversionStart()
    }

    // --- 削除・キャンセル ---

    /**
     * バックスペースによる送り仮名の削除を処理します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 削除が行われた場合は true
     */
    override fun processBackspace(context: SKKEngine): Boolean {
        val okr = context.okurigana
        if (okr != null) {
            val len = okr.length
            if (len > 0) {
                val nextOkr = okr.substring(0, len - 1)
                context.okurigana = nextOkr
                return true
            }
        }
        return false
    }

    override fun beforeBackspace(context: SKKEngine) {
    }

    /**
     * 送り仮名が空になった場合、見出し語入力モード（[SKKStateHeadword]）へ戻ります。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun afterBackspace(context: SKKEngine) {
        val okr = context.okurigana
        val isEmpty = okr.isNullOrEmpty()
        if (isEmpty) {
            context.okurigana = null
            context.setOkuriConsonant(null)
            context.changeState(SKKStateHeadword.INSTANCE)
        }
    }

    /**
     * 送り仮名入力をキャンセルし、見出し語入力モード（[SKKStateHeadword]）へ戻ります。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に true
     */
    override fun handleCancel(context: SKKEngine): Boolean {
        context.okurigana = null
        context.setOkuriConsonant(null)
        context.changeState(SKKStateHeadword.INSTANCE)
        return true
    }

    // --- 確定・モード切替 ---

    /**
     * 現在の入力を強制的に確定させます。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 確定に成功した場合は true
     */
    override fun finish(context: SKKEngine): Boolean = SKKStateHeadword.INSTANCE.finish(context)

    /**
     * かなモードをトグルします。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun toggleKana(context: SKKEngine) {
        finish(context)
        context.changeState(SKKStateDirect.INSTANCE)
        SKKStateDirect.INSTANCE.toggleKana(context)
    }

    /**
     * エディタに表示する未確定文字列を生成します。
     * 「見出し語*送り仮名」の形式（例: ▽漢字*a）で構築されます。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 生成された CharSequence
     */
    override fun getComposingText(context: SKKEngine): CharSequence {
        val sb = StringBuilder()

        val headword = context.headword
        val convertedKey = context.convertText(headword)
        sb.append(convertedKey).append("*")

        val okr = context.okurigana
        if (okr != null) {
            val convertedOkr = context.convertText(okr)
            sb.append(convertedOkr)
        }

        return sb.toString()
    }
}
