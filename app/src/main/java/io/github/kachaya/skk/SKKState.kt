package io.github.kachaya.skk

import android.view.KeyEvent
import io.github.kachaya.keyboard.ShortcutAction
import java.util.ArrayDeque
import java.util.Deque

/**
 * SKK の「入力状態」の振る舞いを定義するインターフェースです。
 *
 * 直接入力（Direct）、見出し語入力中（▽）、変換中（▼）などの状態遷移と、
 * それぞれの状態におけるキーイベントの解釈を Strategy パターンで管理します。
 */
sealed interface SKKState {
    // --- 状態フラグ ---

    /**
     * この状態が一時的な入力状態（▽, ▼等）であり、最終的に確定操作（Enter等）が必要かどうか。
     */
    val isTransient: Boolean

    /**
     * 現在、候補リストから変換候補を選択中（▼）かどうか。
     */
    val isConverting: Boolean

    // --- メタ情報 ---

    /**
     * 現在の状態を示すシンボルテキスト（▽, ▼等）。表示しない場合は null。
     */
    val text: String?

    // --- キー入力処理 ---

    /**
     * 指定されたキーコードを現在の状態の規則に従って処理します。
     *
     * @param context SKK エンジンのコンテキスト
     * @param code 入力されたキーの Unicode コードポイント
     * @return イベントを消費した場合は true
     */
    fun processKey(context: SKKEngine, code: Int): Boolean

    /**
     * ショートカットキーアクション（CtrlやShift等）を、現在の状態に従って処理します。
     *
     * @param context SKK エンジンのコンテキスト
     * @param action  割り当てられている ShortcutAction
     * @return イベントを消費した場合は true
     */
    fun processShortcutAction(context: SKKEngine, action: ShortcutAction): Boolean

    /**
     * Tab キーの入力を処理します。主に変換候補の選択や補完に使用されます。
     *
     * @param context SKK エンジンのコンテキスト
     * @param isShifted Shift 押下中（逆順選択）かどうか
     * @return イベントを消費した場合は true
     */
    fun processTab(context: SKKEngine, isShifted: Boolean): Boolean

    /**
     * Enter キーの入力を処理します。現在の入力を確定させるために使用されます。
     *
     * @param context SKK エンジンのコンテキスト
     * @return イベントを消費した場合は true
     */
    fun processEnter(context: SKKEngine): Boolean

    /**
     * 方向（DPAD）キーの入力を処理します。
     *
     * @param context SKK エンジンのコンテキスト
     * @param keyCode KeyEvent で定義されているキーコード
     * @return イベントを消費した場合は true
     */
    fun processDpad(context: SKKEngine, keyCode: Int): Boolean

    /**
     * システムの「戻る」ボタン押下時のイベントを処理します。
     *
     * @param context SKK エンジンのコンテキスト
     * @return イベントを消費した場合は true
     */
    fun handleBackKey(context: SKKEngine): Boolean

    // --- ライフサイクル ---

    /**
     * この状態へ遷移した直後の初期化処理を行います。
     *
     * @param context SKK エンジンのコンテキスト
     */
    fun onEnterState(context: SKKEngine) {}

    /**
     * この状態から別の状態へ遷移する直前のクリーンアップ処理を行います。
     *
     * @param context SKK エンジンのコンテキスト
     */
    fun onExitState(context: SKKEngine) {}

    // --- テキスト入力処理 ---

    /**
     * ローマ字かな変換エンジンによる確定テキストに基づき、拡張コマンド（q, l, / 等）を処理します。
     *
     * @param context SKK エンジンのコンテキスト
     * @param text 変換確定したテキスト
     * @param isUpper 大文字入力（Shift 押下）されたかどうか
     * @return 拡張コマンドとして処理された場合は true
     */
    fun processRomajiExtension(context: SKKEngine, text: String?, isUpper: Boolean): Boolean = false

    /**
     * 変換確定したテキスト（かな・記号等）を受け取り、バッファへの追加やエディタへの送信を行います。
     *
     * @param context SKK エンジンのコンテキスト
     * @param text 入力されたテキスト
     * @param initial 入力に使われた最初の 1 文字（ローマ字の先頭等）
     * @param isUpper 大文字入力（Shift 押下）されたかどうか
     */
    fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean)

    /**
     * ローマ字かな変換が 1 文字分（1 シーケンス分）完了した際の通知を受け取ります。
     *
     * @param context SKK エンジンのコンテキスト
     */
    fun onFinishRomaji(context: SKKEngine) {}

    // --- 削除・キャンセル ---

    /**
     * バックスペースキーによる削除処理を実行します。
     *
     * @param context SKK エンジンのコンテキスト
     * @return 削除イベントを消費した場合は true
     */
    fun processBackspace(context: SKKEngine): Boolean

    /**
     * バックスペース処理が実行される直前に呼び出されます。
     *
     * @param context SKK エンジンのコンテキスト
     */
    fun beforeBackspace(context: SKKEngine) {}

    /**
     * バックスペース処理が実行された直後に呼び出されます。状態の自動差し戻し等に使用します。
     *
     * @param context SKK エンジンのコンテキスト
     */
    fun afterBackspace(context: SKKEngine) {}

    /**
     * 現在の入力操作（変換中等）を中断し、前の状態に戻します。
     *
     * @param context SKK エンジンのコンテキスト
     * @return キャンセルが実行された場合は true
     */
    fun handleCancel(context: SKKEngine): Boolean

    // --- 確定・モード切替 ---

    /**
     * 現在の未確定入力を強制的に確定（エディタへ送信）させ、状態をリセットします。
     *
     * @param context SKK エンジンのコンテキスト
     * @return 確定処理が行われた場合は true
     */
    fun finish(context: SKKEngine): Boolean

    /**
     * かなモード（ひらがな/カタカナ）を交互に切り替えます。
     *
     * @param context SKK エンジンのコンテキスト
     */
    fun toggleKana(context: SKKEngine)

    /**
     * エディタにインライン表示する未確定文字列（Composing Text）を構築します。
     *
     * @param context SKK エンジンのコンテキスト
     * @return 表示する文字列。表示するものがない場合は null
     */
    fun getComposingText(context: SKKEngine): CharSequence?

    /**
     * 確定モード（通常の直接入力状態）を管理するオブジェクトです。
     *
     * SKK の基本となる状態であり、入力された文字はローマ字かな変換を経て直接エディタへコミットされます。
     * 大文字入力（Shift押下）による見出し語入力（[Headword]）への遷移や、
     * スラッシュ入力による Abbrev モード（[Abbrev]）への遷移の起点となります。
     * また、単語登録セッション中のスペースキー等の特殊な挙動もこのオブジェクトで制御されます。
     */
    data object Direct : SKKState {
        override val isTransient: Boolean = false
        override val isConverting: Boolean = false
        override val text: String? = null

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
                context.deleteForward()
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

        override fun onEnterState(context: SKKEngine) {
            context.clearBuffers()
        }

        override fun processRomajiExtension(context: SKKEngine, text: String?, isUpper: Boolean): Boolean {
            if (text == null) return false

            return when (text) {
                "q" -> {
                    if (isUpper) {
                        context.changeState(Headword)
                    } else {
                        toggleKana(context)
                    }
                    true
                }

                "l" -> {
                    context.changeMode(if (isUpper) SKKMode.FullLatin else SKKMode.HalfLatin, true)
                    true
                }

                "/" -> {
                    context.changeState(Abbrev, true)
                    true
                }

                ">", "<", "?" -> {
                    // DDSKK 仕様: 接頭辞・接尾辞トリガによる見出し語入力開始
                    context.changeState(Headword)
                    context.headword.append('>')
                    true
                }

                else -> false
            }
        }

        override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
            if (isUpper) {
                context.changeState(Headword)
                if (text != null) {
                    Headword.processText(context, text, initial, false)
                }
            } else if (text != null) {
                val converted = context.convertText(text)
                context.commitTextSKK(converted, 1)
            }
        }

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

        override fun finish(context: SKKEngine): Boolean = false

        override fun toggleKana(context: SKKEngine) {
            context.getToggledKanaMode()?.let { nextMode ->
                context.changeMode(nextMode, false)
            }
        }

        override fun getComposingText(context: SKKEngine): CharSequence? = null
    }

    /**
     * 見出し語入力モード（▽）の状態を管理するオブジェクトです。
     *
     * 漢字変換のキーとなる読み（見出し語）をバッファに蓄積します。
     * スペースキーにより漢字変換（[HeadwordConversion]）を開始し、
     * Tab キーまたは Ctrl-I により辞書からの補完候補（Suggestions）を表示します。
     */
    data object Headword : SKKState {
        override val isTransient: Boolean = true
        override val isConverting: Boolean = false
        override val text: String = "▽"

        override fun processKey(context: SKKEngine, code: Int): Boolean {
            if (code == ' '.code) {
                context.conversionStart()
                return true
            }
            return false
        }

        override fun processShortcutAction(context: SKKEngine, action: ShortcutAction): Boolean = when (action) {
            ShortcutAction.TOGGLE_KANA -> {
                context.toggleKana()
                true
            }

            ShortcutAction.DELETE_CHAR -> {
                context.handleBackspace()
            }

            ShortcutAction.KILL_LINE_BACKWARD -> context.killHeadwordToLineStart()
            ShortcutAction.KILL_WORD_BACKWARD -> context.killWordHeadwordBackward()
            ShortcutAction.COMPLETION -> {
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
            context.changeState(Direct)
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

        override fun onEnterState(context: SKKEngine) {
            context.clearCandidates()
            context.resetHeadwordCursor()
        }

        override fun processRomajiExtension(context: SKKEngine, text: String?, isUpper: Boolean): Boolean {
            if (text == null) return false

            if (text.endsWith(">") || text.endsWith("<") || text.endsWith("?")) {
                val headwordBuffer = context.headword

                if (text.length > 1) {
                    headwordBuffer.append(text.substring(0, text.length - 1))
                }

                val headwordStr = headwordBuffer.toString()
                if (context.showDynamicCandidates(headwordStr)) {
                    return true
                }
                headwordBuffer.append('>')
                context.conversionStart()
                return true
            }

            if (text == "q") {
                if (isUpper) {
                    context.setOkuriConsonant(null)
                    context.okurigana = null
                    context.changeState(Okurigana)
                } else {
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
                    context.changeState(Okurigana)
                    Okurigana.processText(context, text, initial, false)
                }
            } else if (text != null) {
                context.insertHeadwordText(text)
            }
        }

        override fun processBackspace(context: SKKEngine): Boolean =
            context.deleteHeadwordCharBeforeCursor()

        override fun afterBackspace(context: SKKEngine) {
            if (context.headword.isEmpty() && !context.isComposing) {
                context.changeState(Direct)
            }
        }

        override fun handleCancel(context: SKKEngine): Boolean {
            context.changeState(Direct)
            return true
        }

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
            context.changeState(Direct)
        }

        override fun getComposingText(context: SKKEngine): CharSequence =
            context.convertText(context.headword)
    }

    /**
     * 送り仮名入力中（▽）の状態を管理するオブジェクトです。
     *
     * 見出し語入力モード（[Headword]）に続き、動詞や形容詞等の「送り仮名」を入力するフェーズです。
     * 送り仮名の最初の文字が入力された時点でその子音（送り子音）を特定し、
     * ローマ字変換が完了したタイミングで辞書検索（変換）を開始します。
     */
    data object Okurigana : SKKState {
        override val isTransient: Boolean = true
        override val isConverting: Boolean = false
        override val text: String = "▽"

        override fun processKey(context: SKKEngine, code: Int): Boolean {
            if (code == ' '.code) {
                context.conversionStart()
                return true
            }
            return false
        }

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
            context.changeState(Direct)
            return true
        }

        override fun processDpad(context: SKKEngine, keyCode: Int): Boolean = true

        override fun handleBackKey(context: SKKEngine): Boolean = handleCancel(context)

        override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
            if (!text.isNullOrEmpty() && initial != '\u0000') {
                val currentOkr = context.okurigana
                if (currentOkr == null) {
                    context.okurigana = text
                    context.setOkuriConsonant(initial.toString())
                } else {
                    context.okurigana = currentOkr + text
                }
            }
        }

        override fun onFinishRomaji(context: SKKEngine) {
            context.conversionStart()
        }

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
                context.changeState(Headword)
            }
        }

        override fun handleCancel(context: SKKEngine): Boolean {
            context.okurigana = null
            context.setOkuriConsonant(null)
            context.changeState(Headword)
            return true
        }

        override fun finish(context: SKKEngine): Boolean = Headword.finish(context)

        override fun toggleKana(context: SKKEngine) {
            finish(context)
            context.changeState(Direct)
            Direct.toggleKana(context)
        }

        override fun getComposingText(context: SKKEngine): CharSequence = buildString {
            append(context.convertText(context.headword))
            append('*')
            context.okurigana?.let { okr ->
                append(context.convertText(okr))
            }
        }
    }

    /**
     * 漢字変換モード（▼）の状態を管理するオブジェクトです。
     *
     * 提示された変換候補リスト（[Candidate]）の中から、ユーザーが目的の単語を選択しているフェーズです。
     */
    data object HeadwordConversion : SKKState {
        override val isTransient: Boolean = true
        override val isConverting: Boolean = true
        override val text: String = "▼"

        override fun processKey(context: SKKEngine, code: Int): Boolean {
            when (code) {
                ' '.code -> context.chooseAdjacentCandidate(true)
                '>'.code -> {
                    context.pickCurrentCandidate()
                    context.changeState(Headword)
                    context.headword.append('>')
                }

                'x'.code -> context.chooseAdjacentCandidate(false)
                'X'.code -> {
                    context.purgeCurrentCandidate()
                }

                else -> {
                    context.pickCurrentCandidate()
                    context.processKey(code)
                }
            }
            return true
        }

        override fun processShortcutAction(context: SKKEngine, action: ShortcutAction): Boolean = when (action) {
            ShortcutAction.CURSOR_DOWN,
            ShortcutAction.NEXT_CANDIDATE -> {
                context.chooseCandidate2D(1, 0)
                true
            }

            ShortcutAction.CURSOR_UP,
            ShortcutAction.PREV_CANDIDATE -> {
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

        override fun processRomajiExtension(context: SKKEngine, text: String?, isUpper: Boolean): Boolean {
            if (text == "q") {
                context.pickCurrentCandidateAsKatakana(isUpper)
                return true
            }
            return false
        }

        override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
            context.pickCurrentCandidate()
            Direct.processText(context, text, initial, isUpper)
        }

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
            context.changeState(if (context.headword.isEmpty()) Direct else Headword)
        }

        override fun handleCancel(context: SKKEngine): Boolean {
            context.changeState(Headword)
            return true
        }

        override fun finish(context: SKKEngine): Boolean {
            context.pickCurrentCandidate()
            return true
        }

        override fun toggleKana(context: SKKEngine) {
            context.pickCurrentCandidate()
            Direct.toggleKana(context)
        }

        override fun getComposingText(context: SKKEngine): CharSequence =
            context.convertText(context.currentCandidate)
    }

    /**
     * Abbrev モードの見出し語入力状態（▽）を管理するオブジェクトです。
     *
     * ローマ字かな変換を行わず、入力されたアルファベットを直接見出し語（Headword）として蓄積します。
     * スペースキーにより、蓄積された英単語等をキーとした漢字変換（[AbbrevConversion]）を開始します。
     * Tab キーまたは Ctrl-I により辞書からの補完候補（Suggestions）を表示します。
     */
    data object Abbrev : SKKState {
        override val isTransient: Boolean = true
        override val isConverting: Boolean = false
        override val text: String = "Aｱ"

        override fun processKey(context: SKKEngine, code: Int): Boolean {
            val headword = context.headword
            when (code) {
                ' '.code -> {
                    if (headword.isNotEmpty()) {
                        context.abbrevConversionStart()
                    }
                }

                '>'.code -> {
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
                val headword = context.headword
                if (headword.isNotEmpty()) {
                    RomajiConverter.toWideLatin(headword)?.let { text ->
                        context.commitTextSKK(text, 1)
                    }
                }
                context.reset()
                context.changeState(Direct)
                true
            }

            ShortcutAction.COMPLETION -> {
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
                if (!context.handleBackspace()) {
                    context.sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                }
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
            context.changeState(Direct)
            return true
        }

        override fun processDpad(context: SKKEngine, keyCode: Int): Boolean = true

        override fun handleBackKey(context: SKKEngine): Boolean = handleCancel(context)

        override fun onEnterState(context: SKKEngine) {
            context.clearCandidates()
        }

        override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
            context.headword.append(text)
        }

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
                context.changeState(Direct)
            }
        }

        override fun handleCancel(context: SKKEngine): Boolean {
            context.changeState(Direct)
            return true
        }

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
            context.changeState(Direct)
            Direct.toggleKana(context)
        }

        override fun getComposingText(context: SKKEngine): CharSequence = context.headword
    }

    /**
     * Abbrev モードでの変換候補選択状態（▼）を管理するオブジェクトです。
     *
     * [Abbrev] で入力された見出し語に基づき、辞書から検索された候補リストの中から
     * ユーザーが目的の単語を選択しているフェーズです。
     */
    data object AbbrevConversion : SKKState {
        override val isTransient: Boolean = true
        override val isConverting: Boolean = true
        override val text: String = "▼"

        override fun processKey(context: SKKEngine, code: Int): Boolean {
            when (code) {
                ' '.code -> context.chooseAdjacentCandidate(true)
                '>'.code -> {
                    context.pickCurrentCandidate()
                    context.changeState(Headword)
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
            ShortcutAction.CURSOR_DOWN,
            ShortcutAction.NEXT_CANDIDATE -> {
                context.chooseCandidate2D(1, 0)
                true
            }

            ShortcutAction.CURSOR_UP,
            ShortcutAction.PREV_CANDIDATE -> {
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

        override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
            context.pickCurrentCandidate()
            Direct.processText(context, text, initial, isUpper)
        }

        override fun processBackspace(context: SKKEngine): Boolean = false

        override fun afterBackspace(context: SKKEngine) {
            context.changeState(Abbrev)
        }

        override fun handleCancel(context: SKKEngine): Boolean {
            context.changeState(Abbrev)
            return true
        }

        override fun finish(context: SKKEngine): Boolean {
            context.pickCurrentCandidate()
            return true
        }

        override fun toggleKana(context: SKKEngine) {
            context.pickCurrentCandidate()
            Direct.toggleKana(context)
        }

        override fun getComposingText(context: SKKEngine): CharSequence =
            context.convertText(context.currentCandidate)
    }

    /**
     * 後から変換（Ctrl-L / Ctrl-R）時の候補選択状態（▼）を管理するオブジェクトです。
     *
     * 通常の見出し語入力（▽）から開始された変換状態（[HeadwordConversion]）とは異なり、
     * キャンセルやバックスペース時に見出し語入力状態ではなく直接入力状態（[Direct]）へ戻り、
     * エディタ上の元の文字列を復元します。
     */
    data object PostConversion : SKKState {
        override val isTransient: Boolean = true
        override val isConverting: Boolean = true
        override val text: String = "▼"

        override fun processKey(context: SKKEngine, code: Int): Boolean {
            when (code) {
                ' '.code -> context.chooseAdjacentCandidate(true)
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
            ShortcutAction.CURSOR_DOWN,
            ShortcutAction.NEXT_CANDIDATE -> {
                context.chooseCandidate2D(1, 0)
                true
            }

            ShortcutAction.CURSOR_UP,
            ShortcutAction.PREV_CANDIDATE -> {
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

        override fun processRomajiExtension(context: SKKEngine, text: String?, isUpper: Boolean): Boolean {
            if (text == "q") {
                context.pickCurrentCandidateAsKatakana(isUpper)
                return true
            }
            return false
        }

        override fun processText(context: SKKEngine, text: String?, initial: Char, isUpper: Boolean) {
            context.pickCurrentCandidate()
            Direct.processText(context, text, initial, isUpper)
        }

        override fun processBackspace(context: SKKEngine): Boolean = handleCancel(context)

        override fun afterBackspace(context: SKKEngine) {
            context.restorePostConversion()
            context.reset()
            context.changeState(Direct)
        }

        override fun handleCancel(context: SKKEngine): Boolean {
            context.restorePostConversion()
            context.reset()
            context.changeState(Direct)
            return true
        }

        override fun finish(context: SKKEngine): Boolean {
            context.pickCurrentCandidate()
            return true
        }

        override fun toggleKana(context: SKKEngine) {
            context.pickCurrentCandidate()
            Direct.toggleKana(context)
        }

        override fun getComposingText(context: SKKEngine): CharSequence =
            context.convertText(context.currentCandidate)
    }
}

/**
 * SKKの単語登録セッション（再帰的な登録スタック管理）を担当するクラス。
 */
class RegistrationManager {

    /**
     * 単語登録の際に必要な一時情報を保持する構造体クラスです。
     */
    class Info(
        /** 登録対象の見出し語（辞書キー）。 */
        var key: String,
        /** 登録対象の送り仮名。 */
        var okurigana: String?,
        /** 登録対象の送り子音（辞書検索用）。 */
        var okuriConsonant: String?,
        /** 登録中の画面に表示されるプロンプト用の見出し語（例: "かな*s"）。 */
        var displayKey: String,
        /** Abbrev 変換からの登録かどうか。 */
        var abbrev: Boolean,
        /** 登録開始時点での入力モード（セッション終了時に復元するため）。 */
        var mode: SKKMode
    ) {
        /** ユーザーが入力した登録単語本体（バリュー）。 */
        var entry: StringBuilder = StringBuilder()
    }

    /** 単語登録セッションのスタック。 */
    val stack: Deque<Info> = ArrayDeque()

    /** 単語登録スタックが空かどうか。 */
    val isEmpty: Boolean
        get() = stack.isEmpty()

    /**
     * 新しい単語登録セッションをスタックに追加します。
     */
    fun push(info: Info) {
        stack.addFirst(info)
    }

    /**
     * 現在の単語登録セッションを取り出して終了します。
     */
    fun pop(): Info? = stack.pollFirst()

    /**
     * 現在アクティブな単語登録セッションを参照します（取り出しません）。
     */
    fun peek(): Info? = stack.peekFirst()

    /**
     * スタックをクリアします。
     */
    fun clear() {
        stack.clear()
    }
}

