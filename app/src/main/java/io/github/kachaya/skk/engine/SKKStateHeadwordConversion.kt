package io.github.kachaya.skk.engine

import android.view.KeyEvent

/**
 * 漢字変換モード（▼）の状態を管理するクラスです。
 *
 * 提示された変換候補リスト（[Candidate]）の中から、ユーザーが目的の単語を選択しているフェーズです。
 */
enum class SKKStateHeadwordConversion : SKKState {
    /** シングルトンインスタンス。 */
    INSTANCE;

    // --- 状態フラグ ---

    /**
     * この状態が一時的な入力状態（▼）であることを示します。
     *
     * @return 常に true
     */
    override fun isTransient(): Boolean = true

    /**
     * 現在、候補リストから選択中（▼）であることを示します。
     *
     * @return 常に true
     */
    override fun isConverting(): Boolean = true

    // --- メタ情報 ---

    /**
     * 状態表示シンボルを取得します。
     *
     * @return "▼"
     */
    override fun getText(): String = "▼"

    /**
     * この状態ではアイコンを表示しません。
     *
     * @return [SKKIcon.NONE]
     */
    override fun getIcon(): SKKIcon = SKKIcon.NONE

    // --- キー入力処理 ---

    /**
     * 変換候補選択中のキー入力を処理します。
     * スペースでの次候補移動、xでの前候補移動、Xでの候補削除などを行います。
     *
     * @param context SKKエンジンのコンテキスト
     * @param code    Unicode コードポイント
     * @return 常に true (イベントを消費)
     */
    override fun processKey(context: SKKEngine, code: Int): Boolean {
        when (code) {
            ' '.code -> context.chooseAdjacentCandidate(true)
            '>'.code -> {
                // 現在の候補を確定し、即座に接尾語入力（>）を伴う見出し語入力を開始
                context.pickCurrentCandidate()
                context.changeState(SKKStateHeadword.INSTANCE)
                val headword = context.headword
                headword.append('>')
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

    /**
     * Ctrlキーと同時押しのキー入力を処理します。
     * 候補の選択移動や、Ctrl-J による確定などを共通処理として提供します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param action  割り当てられている CtrlAction
     * @return イベントを消費した場合は true
     */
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
    }

    /**
     * Tab キーの入力を処理します。
     *
     * @param context   SKKエンジンのコンテキスト
     * @param isShifted Shift押下中かどうか
     * @return 常に true
     */
    override fun processTab(context: SKKEngine, isShifted: Boolean): Boolean {
        context.chooseAdjacentCandidate(!isShifted)
        return true
    }

    /**
     * Enter キーの入力を処理します。現在の候補を確定します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に true
     */
    override fun processEnter(context: SKKEngine): Boolean {
        context.pickCurrentCandidate()
        return true
    }

    /**
     * 方向（DPAD）キーの入力を処理します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param keyCode KeyEvent で定義されているキーコード
     * @return 常に true
     */
    override fun processDpad(context: SKKEngine, keyCode: Int): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> context.chooseCandidate2D(-1, 0)
            KeyEvent.KEYCODE_DPAD_DOWN -> context.chooseCandidate2D(1, 0)
            KeyEvent.KEYCODE_DPAD_LEFT -> context.chooseCandidate2D(0, -1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> context.chooseCandidate2D(0, 1)
        }
        return true
    }

    /**
     * システムの「戻る」ボタン押下時のイベントを処理します。キャンセルとして扱います。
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

    override fun processRomajiExtension(context: SKKEngine, text: String?, isUpper: Boolean): Boolean {
        if (text == "q") {
            context.pickCurrentCandidateAsKatakana(isUpper)
            return true
        }
        return false
    }

    /**
     * 変換確定したテキスト（かな・記号等）を処理します。現在の候補を確定した上で次の入力を処理します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param text    入力されたテキスト
     * @param initial 入力に使われた最初の 1 文字
     * @param isUpper 大文字入力（Shift押下）されたかどうか
     */
    override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
        context.pickCurrentCandidate()
        SKKStateDirect.INSTANCE.processText(context, text, initial, isUpper)
    }

    override fun onFinishRomaji(context: SKKEngine) {
    }

    // --- 削除・キャンセル ---

    /**
     * バックスペースキーによる削除処理を行います。変換中は何もしません。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に false
     */
    override fun processBackspace(context: SKKEngine): Boolean = false

    /**
     * バックスペース処理が実行される直前の状態保存などを行います。
     * 送り仮名がある場合は見出し語バッファに戻し、変換前の状態を復元します。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun beforeBackspace(context: SKKEngine) {
        val okurigana = context.okurigana
        if (okurigana != null) {
            val headword = context.headword
            headword.append(okurigana)
            context.okurigana = null
            context.setOkuriConsonant(null)
        }
        context.restoreRemainingHeadword()
    }

    /**
     * バックスペース処理が実行された後の状態遷移などを制御します。
     * 見出し語の有無に応じて、見出し語入力状態（▽）または確定モードへ戻ります。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun afterBackspace(context: SKKEngine) {
        val headword = context.headword
        if (headword.isEmpty()) {
            context.changeState(SKKStateDirect.INSTANCE)
        } else {
            context.changeState(SKKStateHeadword.INSTANCE)
        }
    }

    /**
     * 現在の変換候補選択を中断し、見出し語入力状態（▽）に戻ります。
     * 状態遷移に伴い、候補一覧は自動的に消去されます。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に true
     */
    override fun handleCancel(context: SKKEngine): Boolean {
        context.changeState(SKKStateHeadword.INSTANCE)
        return true
    }

    // --- 確定・モード切替 ---

    /**
     * 現在の未確定入力を強制的に確定させます。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に true
     */
    override fun finish(context: SKKEngine): Boolean {
        context.pickCurrentCandidate()
        return true
    }

    /**
     * かなモード（ひらがな/カタカナ）をトグルします。
     * 候補を確定させてからモードを切り替えます。
     *
     * @param context SKKエンジンのコンテキスト
     */
    override fun toggleKana(context: SKKEngine) {
        context.pickCurrentCandidate()
        SKKStateDirect.INSTANCE.toggleKana(context)
    }

    /**
     * エディタに送信する未確定文字列（現在選択中の候補）を構築します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 候補文字列
     */
    override fun getComposingText(context: SKKEngine): CharSequence {
        val candidate = context.getCurrentCandidate()
        return context.convertText(candidate)
    }
}
