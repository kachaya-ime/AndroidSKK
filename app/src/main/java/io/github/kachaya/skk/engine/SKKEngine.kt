package io.github.kachaya.skk.engine

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.UnderlineSpan
import android.util.Log
import android.view.KeyEvent
import androidx.preference.PreferenceManager
import io.github.kachaya.ime.zenz.ZenzCandidate
import io.github.kachaya.ime.zenz.ZenzEngine
import io.github.kachaya.ime.zenz.ZenzListener
import io.github.kachaya.skk.BuildConfig
import io.github.kachaya.skk.InputService
import io.github.kachaya.skk.R
import io.github.kachaya.skk.SettingsActivity
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Calendar
import java.util.Deque
import java.util.Locale

/**
 * SKK の入力・変換ロジックを統括する engine クラスです。
 *
 * ユーザーのキー入力を受け取り、現在の状態（[SKKState]）やモード（[SKKMode]）に応じて、
 * ローマ字変換、辞書検索（漢字変換）、単語登録、補完（Suggestion）などのアクションを制御します。
 * 入力サービス（[InputService]）と辞書（[Dictionary]）の仲介役として動作します。
 */
class SKKEngine(
    /** 各種リソースアクセスのためのコンテキスト。 */
    val context: Context?,
    /** 使用する辞書管理インスタンス。 */
    private val dictionary: Dictionary?
) {

    /** 親となる入力サービスへの参照。 */
    private val service: InputService? = context as? InputService

    /** ローマ字かな変換エンジン。 */
    val converter: RomajiConverter = RomajiConverter(this)

    /** Zenz AI かな漢字変換エンジン。 */
    private var zenzEngine: ZenzEngine? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 漢字変換または Abbrev 変換の「見出し語（Headword）」バッファ。
     * 変換開始から確定まで内容が保持されます。
     */
    val headword: StringBuilder = StringBuilder()

    /** 見出し語バッファ（headword）内でのカーソルインデックス（0 ～ headword.length）。 */
    private var headwordCursorPos: Int = 0

    /** ユーザーが明示的に見出し語内でカーソルを移動させたかどうかのフラグ。 */
    private var isCursorMovedInHeadword: Boolean = false

    /** カーソル位置での変換開始時に、変換対象から外れた後続の見出し語文字列。 */
    private var remainingHeadword: String? = null

    /**
     * 単語登録プロセスのコンテキストを保持するスタック。
     * 再帰的な登録（登録中に別の単語を登録する等）に対応するため、[Deque] を使用します。
     */
    val registrationStack: Deque<RegistrationInfo> = ArrayDeque()

    /** ▽（見出し語入力中）の背景色。 */
    private var colorComposing: Int = 0

    /** ▼（変換中）の背景色。 */
    private var colorConverting: Int = 0

    /** 全角入力が優先される記号（。、など）のマッピングテーブル。 */
    private val fullWidthSeparatorMap: MutableMap<String, String> = mutableMapOf()

    /** 現在の入力モード。初期値は全角ひらがな。 */
    var mode: SKKMode = SKKModeFullHiragana
        private set

    /** 現在の入力状態。初期値は確定（Direct）モード。 */
    var state: SKKState = SKKStateDirect
        private set

    /** 現在ユーザーに提示されている変換候補のリスト。 */
    private var _candidateList: MutableList<Candidate> = mutableListOf()

    /** 現在の候補リストを取得します。 */
    val candidateList: List<Candidate>
        get() = _candidateList

    /** 候補リスト内で現在選択されている項目のインデックス。 */
    private var currentCandidateIndex: Int = 0

    /** 現在提示されている補完のリスト。 */
    var suggestionList: List<String> = emptyList()
        private set

    /** 補完リスト内で現在選択されている項目のインデックス。 */
    private var currentSuggestionIndex: Int = 0

    /** 現在入力中の送り仮名。確定したかなのみが格納されます。 */
    var okurigana: String? = null

    /**
     * 送り仮名の先頭となるアルファベットの子音（送り子音）。
     * 辞書検索（送りありエントリの特定）に必須の情報です。
     */
    private var okuriConsonant: String? = null

    /** 状態表示（▼▽）の目印を表示するかどうか。 */
    private var displayState: Boolean = true

    /** 半角カタカナを使用するかどうか。 */
    private var isJisx0201KanaEnabled: Boolean = false

    /** 設定により ユーザー辞書への学習機能を有効にするかどうか。 */
    private var enableLearning: Boolean = true

    /** 候補選択が最後に達したときに辞書登録するかどうか。 */
    private var registerOnLastCandidate: Boolean = true

    /** 候補表示時の注釈（アノテーション）表示フラグ。 */
    private var showAnnotation: Boolean = true

    /** 直近の正常な確定情報（再変換用）。 */
    private var lastConversion: ConversionInfo? = null

    /** ショートカットキーの割り当てマップ。 */
    private var shortcutMap: Map<Int, ShortcutAction>? = null

    /** 後から変換（Ctrl-L / Ctrl-R）で抽出され、エディタから削除された元の文字列。キャンセル時に復元するために使用されます。 */
    private var postConversionOriginalText: String? = null

    /** 後から変換がカーソル後であったかどうか（trueの場合はカーソル後、falseの場合はカーソル前）。 */
    private var postConversionIsAfterCursor: Boolean = false

    /**
     * 漢字変換、Abbrev 変換、または単語登録バッファのいずれかに未確定の内容があるか判定します。
     */
    val isComposing: Boolean
        get() = registrationStack.isNotEmpty() || converter.composing.isNotEmpty() || headword.isNotEmpty()

    /**
     * 単語登録バッファスタックが空かどうかを判定します。
     */
    val isRegistrationStackEmpty: Boolean
        get() = registrationStack.isEmpty()

    /**
     * 見出し語のカーソル位置（0 から headword.length まで）。
     */
    var headwordCursor: Int
        get() = if (!isCursorMovedInHeadword) headword.length else headwordCursorPos.coerceIn(0, headword.length)
        set(value) {
            headwordCursorPos = value.coerceIn(0, headword.length)
            isCursorMovedInHeadword = true
            updateUI()
        }

    /**
     * 現在選択中の候補インデックス。
     * 設定時は UI および Composing Text を更新します。
     */
    var candidateIndex: Int
        get() = when {
            state.isConverting && _candidateList.isNotEmpty() -> currentCandidateIndex
            suggestionList.isNotEmpty() -> currentSuggestionIndex
            else -> 0
        }
        set(index) {
            if (state.isConverting && _candidateList.isNotEmpty()) {
                if (index in _candidateList.indices) {
                    currentCandidateIndex = index
                    service?.requestChooseCandidate(currentCandidateIndex)
                    updateFloatingCandidates()
                    updateComposingText()
                }
            } else if (suggestionList.isNotEmpty()) {
                if (index in suggestionList.indices) {
                    currentSuggestionIndex = index
                    service?.requestChooseCandidate(currentSuggestionIndex)
                    updateFloatingCandidates()
                    updateComposingText()
                }
            }
        }

    /**
     * 現在選択中の候補文字列（送り込み）。
     */
    val currentCandidate: String
        get() {
            if (_candidateList.isEmpty()) {
                return headword.toString()
            }
            val candidate = _candidateList[currentCandidateIndex].candidate
            return okurigana?.let { candidate + it } ?: candidate
        }

    /**
     * 現在選択されている補完候補。
     */
    val currentSuggestion: String?
        get() = suggestionList.getOrNull(currentSuggestionIndex)

    /**
     * 現在の状態またはモードに応じたアイコンの種類。
     */
    val currentIcon: SKKIcon
        get() = state.icon.takeIf { it != SKKIcon.NONE } ?: mode.icon

    /**
     * 現在の状態またはモードに応じたツールチップテキスト。
     */
    val currentTooltip: String?
        get() = state.text ?: mode.text

    init {
        fullWidthSeparatorMap["."] = "。"
        RomajiConverter.setSeparator(".", "。")
        fullWidthSeparatorMap[","] = "、"
        RomajiConverter.setSeparator(",", "、")
        if (context != null) {
            zenzEngine = ZenzEngine(context)
            readPrefs()
            updateColors()
        } else {
            colorComposing = 0
            colorConverting = 0
        }
    }

    /**
     * 後から変換（Ctrl-L / Ctrl-R）がキャンセルされた際に、
     * エディタから削除された元の文字列を復元します。
     */
    fun restorePostConversion() {
        val originalText = postConversionOriginalText ?: return
        service?.currentInputConnection?.commitText(
            originalText,
            if (postConversionIsAfterCursor) 0 else 1
        )
        postConversionOriginalText = null
    }

    /**
     * 現在のリソース／テーマ設定に基づいて、入力・変換中の背景色を更新します。
     */
    fun updateColors() {
        val ctx = context ?: return
        val res = ctx.resources
        colorComposing = res.getColor(R.color.composing_composing, ctx.theme)
        colorConverting = res.getColor(R.color.composing_converting, ctx.theme)
    }

    /**
     * デバッグビルド時のみログを出力します。
     *
     * @param msg ログメッセージ
     */
    private fun logI(msg: String) {
        if (BuildConfig.DEBUG) {
            Log.i(javaClass.simpleName, msg)
        }
    }

    /**
     * 共有設定（SharedPreferences）から最新の設定を読み込み、エンジンへ反映します。
     *
     * 句読点の種類（。、 vs ．，）、状態表示シンボルの有無、
     * 半角カタカナの使用設定を更新します。
     */
    fun readPrefs() {
        val ctx = context ?: return

        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)

        // 句読点の設定を直接マップに反映
        val useKutenJp = prefs.getBoolean("use_kuten_jp", true)
        val kuten = if (useKutenJp) "。" else "．"
        fullWidthSeparatorMap["."] = kuten
        RomajiConverter.setSeparator(".", kuten)

        val useToutenJp = prefs.getBoolean("use_touten_jp", true)
        val touten = if (useToutenJp) "、" else "，"
        fullWidthSeparatorMap[","] = touten
        RomajiConverter.setSeparator(",", touten)

        // 各種フラグの更新
        displayState = prefs.getBoolean("display_state", true)
        isJisx0201KanaEnabled = prefs.getBoolean("use_jisx0201_kana", false)
        enableLearning = prefs.getBoolean("enable_learning", true)
        registerOnLastCandidate = prefs.getBoolean("register_on_last_candidate", true)
        showAnnotation = prefs.getBoolean("show_annotation", true)

        shortcutMap = KeyShortcutManager.loadMappings(prefs)

        zenzEngine?.reloadPreferences(prefs)

        logI("readPrefs: useKutenJp =$useKutenJp")
        logI("readPrefs: useToutenJp =$useToutenJp")
        logI("readPrefs: useJisx0201Kana =$isJisx0201KanaEnabled")
        logI("readPrefs: enableLearning =$enableLearning")
        logI("readPrefs: displayState =$displayState")
    }

    /**
     * システム（IME）による標準的なカーソル移動を許可すべきかを判定します。
     *
     * @return 移動可能な状態（バッファが空）なら true
     */
    fun canMoveCursor(): Boolean = !isComposing

    /**
     * 現在の入力モードに基づいて、システムへのキーイベント波及を無視すべきか判定します。
     *
     * 以前は直接入力（Direct Input）モードで true を返していましたが、
     * 現在は全角英数変換や Ctrl-J 処理などのために、常に SKK 側で入力を処理します。
     *
     * @return 常に false (SKK がキーイベントをハンドルする)
     */
    fun ignoresKeyEvent(): Boolean = false

    /**
     * 現在の入力状態（State）およびモード（Mode）に基づいてキー入力を処理します。
     *
     * 1. 現在の [SKKState] に対してキー処理を試みます。
     * 2. 状態側で処理されなかった場合、現在の [SKKMode] に対してキー処理を委譲します。
     * 処理完了後、エディタ上のインライン表示（Composing Text）を最新状態に更新します。
     *
     * @param code 入力された Unicode コードポイント
     */
    fun processKey(code: Int) {
        if (!state.processKey(this, code)) {
            mode.processKey(this, code)
        }
        updateComposingText()
    }

    /**
     * ショートカットキー（Ctrl または Shift + 特殊キー）入力を処理します。
     *
     * 状態（State）およびモード（Mode）に処理を委譲します。
     * 共通のデフォルト処理（カーソル移動等）は行わず、各状態・モードの責務とします。
     *
     * @param keyCode KeyEventで定義されているキーコード
     * @param isShift Shift修飾キーが付加されているか
     * @return イベントを消費した場合は true
     */
    fun processShortcutKey(keyCode: Int, isShift: Boolean = false): Boolean {
        val key = if (isShift) {
            keyCode or KeyShortcutManager.SHIFT_MASK
        } else {
            if (KeyShortcutManager.isSystemReserved(keyCode)) return false
            keyCode
        }
        val action = shortcutMap?.get(key) ?: KeyShortcutManager.getDefaultMappings()[key]
        if (action == null || action == ShortcutAction.NONE) {
            return false
        }
        if (state.processShortcutAction(this, action) || mode.processShortcutAction(this, action)) {
            updateComposingText()
            return true
        }
        return false
    }

    /**
     * Tabキー入力を処理します。
     *
     * @param isShifted Shiftキーが押されている（逆順選択）かどうか
     * @return イベントを消費した場合は true
     */
    fun processTab(isShifted: Boolean): Boolean {
        if (state.processTab(this, isShifted)) {
            updateComposingText()
            return true
        }
        return false
    }

    /**
     * 方向（DPAD）キー入力を処理します。
     *
     * @param keyCode KeyEvent で定義されているキーコード
     * @return イベントを消費した場合は true
     */
    fun handleDpad(keyCode: Int): Boolean {
        if (state.processDpad(this, keyCode)) {
            updateComposingText()
            return true
        }
        return false
    }

    /**
     * システム（エディタ）に対してキーイベント送信をリクエストします。
     *
     * @param keyCode KeyEvent で定義されているキーコード
     */
    fun sendDownUpKeyEvents(keyCode: Int) {
        service?.sendDownUpKeyEvents(keyCode)
    }

    /**
     * Shift+Enter キーイベントをエディタに送信します（チャットアプリ等での送信なし改行用）。
     */
    fun sendShiftEnter() {
        val ic = service?.currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0, KeyEvent.META_SHIFT_ON)
        val up = KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0, KeyEvent.META_SHIFT_ON)
        ic.sendKeyEvent(down)
        ic.sendKeyEvent(up)
    }

    /**
     * キーコードをローマ字かな変換エンジンへ渡し、変換を継続します。
     *
     * @param code キーコード
     */
    fun processRomaji(code: Int) {
        converter.processKey(code)
    }

    fun processRomajiExtension(text: String, isUpper: Boolean): Boolean =
        state.processRomajiExtension(this, text, isUpper)

    /**
     * ローマ字かな変換エンジンから確定テキスト（または記号）を受け取り、処理します。
     *
     * まず、現在の状態（State）に対して "q" や "/" といった特殊な制御文字としての処理機会を与えます。
     * 消費されなかった場合、設定に基づいた句読点変換を試みた後、最終的なかな入力を確定させます。
     *
     * @param text    確定したかな文字列
     * @param initial 変換元となった入力の最初の 1 文字
     * @param isUpper シフトキーが押されていたかどうか
     */
    fun commitRomajiText(text: String?, initial: Char, isUpper: Boolean) {
        if (mode == SKKModeHalfLatin || mode == SKKModeFullLatin) {
            val committedText = text?.let { fullWidthSeparatorMap[it] ?: it }.orEmpty()
            state.processText(this, committedText, initial, isUpper)
            return
        }

        if (text != null) {
            // 状態（State）側での特殊キー処理（q, l, /, >, . 等）を優先
            if (processRomajiExtension(text, isUpper)) {
                return
            }
        }

        // 句読点変換の適用 (Mapにない場合は元のtextをそのまま使用)
        val committedText = text?.let { fullWidthSeparatorMap[it] ?: it }.orEmpty()
        state.processText(this, committedText, initial, isUpper)
    }

    /**
     * 1 つの「かな」としての区切りが完了した際（Leafノード到達時）のコールバックです。
     */
    fun onFinishRomaji() {
        state.onFinishRomaji(this)
    }

    /**
     * かなキー（Ctrl-J）入力を処理し、確定モード・ひらがなモードへ戻します。
     * 進行中のローマ字変換や漢字変換を強制終了し、バッファをリセットして初期状態に復帰します。
     */
    fun handleKanaKey() {
        converter.flush()
        state.finish(this)
        // 状態を強制的に確定モードへ戻し、バッファをリセットする
        changeState(SKKStateDirect)
        if (mode != SKKModeFullHiragana) {
            changeMode(SKKModeFullHiragana, false)
        }
        updateComposingText()
    }

    /**
     * 戻る（Back）キー入力を処理します。
     *
     * @return SKK 側でイベントを消費した場合は true
     */
    fun handleBackKey(): Boolean {
        if (state.handleBackKey(this)) {
            updateComposingText()
            return true
        }
        return false
    }

    /**
     * エンターキー入力を処理し、現在の入力を確定させます。
     *
     * @return SKK 内部の確定処理として消費した場合は true
     */
    fun handleEnter(): Boolean {
        if (state.processEnter(this)) {
            updateComposingText()
            return true
        }
        return false
    }

    /**
     * バックスペースキー入力を処理します。
     *
     * 優先順位に基づき、以下の順で削除を試みます：
     * 1. ローマ字かな変換エンジンの未確定バッファ
     * 2. 現在の状態（State）による個別処理（見出し語の末尾削除や変換キャンセル等）
     *
     * @return 何らかの削除処理を実行し、イベントを消費した場合は true
     */
    fun handleBackspace(): Boolean {
        val currentState = state
        currentState.beforeBackspace(this)

        // 1. ローマ字変換エンジンの未確定バッファ ('k' まで打った状態など) を優先して消す
        if (converter.handleBackspace()) {
            currentState.afterBackspace(this)
            updateComposingText()
            return true
        }

        // 2. 状態（State）側での削除処理（見出し語（Headword）の末尾削除、変換キャンセルなど）
        if (currentState.processBackspace(this)) {
            currentState.afterBackspace(this)
            updateComposingText()
            return true
        }

        // 3. 一時的な状態（▽モード等）が空になった場合の自動差し戻し判定
        if (!currentState.isTransient) {
            return false
        }
        currentState.afterBackspace(this)

        updateComposingText()
        return true
    }

    /**
     * キャンセル操作（Ctrl-G 等）を処理します。
     *
     * @return 何らかのキャンセル処理が実行された場合は true
     */
    fun handleCancel(): Boolean {
        val converterReset = converter.reset()
        val stateCancelled = state.handleCancel(this)
        val result = converterReset || stateCancelled
        if (result) {
            updateComposingText()
        }
        return result
    }

    /**
     * 状態を強制的に英数（ASCII）モードへ切り替えます。
     */
    fun toASCIIMode() {
        converter.flush()
        changeMode(SKKModeHalfLatin, true)
        updateComposingText()
    }

    /**
     * かな（ひらがな/カタカナ）を交互に切り替えます。
     */
    fun toggleKana() {
        converter.flush()
        state.toggleKana(this)
        updateComposingText()
    }

    /**
     * 英語モード（半角英数）と日本語モード（ひらがな）を交互に切り替えます。
     */
    fun toggleEnglishJapanese() {
        if (mode == SKKModeHalfLatin || mode == SKKModeFullLatin) {
            handleKanaKey()
        } else {
            converter.flush()
            state.finish(this)
            changeState(SKKStateDirect)
            changeMode(SKKModeHalfLatin, true)
            updateComposingText()
        }
    }

    /**
     * カーソル位置から行末までの文字列を削除します（Kill Line）。
     *
     * @return 処理が行われた場合は true
     */
    fun handleKillLine(): Boolean {
        val ic = service?.currentInputConnection ?: return false
        val textAfter = ic.getTextAfterCursor(2000, 0)
        if (textAfter.isNullOrEmpty()) return false

        val newlineIdx = textAfter.indexOfFirst { it == '\n' || it == '\r' }
        val len = when {
            newlineIdx == 0 -> 1
            newlineIdx > 0 -> newlineIdx
            else -> textAfter.length
        }
        return ic.deleteSurroundingText(0, len)
    }

    /**
     * カーソル位置から行頭までの文字列を削除します（Kill Line Backward 相当）。
     *
     * @return 処理が行われた場合は true
     */
    fun handleKillLineBackward(): Boolean {
        val ic = service?.currentInputConnection ?: return false
        val textBefore = ic.getTextBeforeCursor(2000, 0)
        if (textBefore.isNullOrEmpty()) return false

        val newlineIdx = textBefore.indexOfLast { it == '\n' || it == '\r' }
        val len = when {
            newlineIdx == textBefore.length - 1 -> 1
            newlineIdx >= 0 -> textBefore.length - 1 - newlineIdx
            else -> textBefore.length
        }
        return ic.deleteSurroundingText(len, 0)
    }

    /**
     * カーソル位置から前方へ単語単位で削除します（Backward Kill Word 相当）。
     *
     * @return 処理が行われた場合は true
     */
    fun handleKillWordBackward(): Boolean {
        val ic = service?.currentInputConnection ?: return false
        val textBefore = ic.getTextBeforeCursor(200, 0)
        if (textBefore.isNullOrEmpty()) return false

        val s = textBefore.toString()
        var i = s.length - 1
        while (i >= 0 && s[i].isWhitespace()) {
            i--
        }
        if (i < 0) {
            return ic.deleteSurroundingText(s.length, 0)
        }
        val charType = getCharType(s[i])
        while (i >= 0 && !s[i].isWhitespace() && getCharType(s[i]) == charType) {
            i--
        }
        val len = (s.length - 1 - i).coerceAtLeast(1)
        return ic.deleteSurroundingText(len, 0)
    }

    private fun getCharType(c: Char): Int = when {
        c.isWhitespace() -> 0
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' -> 1
        c in '\u3040'..'\u309F' -> 2
        c in '\u30A0'..'\u30FF' -> 3
        c in '\u4E00'..'\u9FAF' -> 4
        else -> 5
    }

    /**
     * 設定画面（SettingsActivity）を起動します。
     */
    fun launchSettings() {
        val ctx = context ?: return
        try {
            val intent = Intent(ctx, SettingsActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        } catch (e: Exception) {
            Log.e("SKKEngine", "Failed to launch SettingsActivity", e)
        }
    }

    /**
     * 絵文字ピッカーを開きます。
     */
    fun openEmojiPicker() {
        service?.openEmojiPicker()
    }

    /**
     * 現在のモードに基づき、トグルした際になるべき次の「かな」モードを取得します。
     *
     * @return 次の [SKKMode]
     */
    fun getToggledKanaMode(): SKKMode? = mode.getToggledKanaMode(this)

    /**
     * 与えられたテキストを、現在のモードの規則に従って最終変換（半角化など）します。
     *
     * @param text 変換対象のテキスト
     * @return 変換後のテキスト
     */
    fun convertText(text: CharSequence): CharSequence = mode.convertText(text)

    /**
     * 指定されたテキストをエディタにコミットします。
     *
     * 単語登録セッション中の場合は、エディタへの直接出力ではなく登録バッファ（[RegistrationInfo.entry]）に蓄積します。
     *
     * @param text               コミットするテキスト
     * @param newCursorPosition コミット後の新しいカーソル位置
     */
    fun commitTextSKK(text: CharSequence, newCursorPosition: Int) {
        val regInfo = registrationStack.peekFirst()
        if (regInfo != null) {
            regInfo.entry.append(text)
        } else {
            service?.let {
                it.commitText(text, newCursorPosition)
                postConversionOriginalText = null
            }
        }
    }

    /**
     * 新しい入力セッションの開始時に、エンジンの内部状態およびバッファを初期化します。
     *
     * 以前のセッションの見出し語や未確定文字列が残らないよう、バッファをクリアし、
     * エディタ上の表示も最新の状態（空）に更新します。
     */
    fun resetOnStartInput() {
        reset()
        if (state.isTransient) {
            changeState(SKKStateDirect)
        }
        service?.requestUIUpdate()
        updateComposingText()
    }

    /**
     * 補完リストの中から、前後の候補を選択します。
     *
     * @param isForward 次に進む（正順）なら true
     */
    fun chooseAdjacentSuggestion(isForward: Boolean) {
        if (suggestionList.isEmpty()) return

        val listSize = suggestionList.size
        val nextIndex = if (isForward) {
            if (currentSuggestionIndex + 1 >= listSize) 0 else currentSuggestionIndex + 1
        } else {
            if (currentSuggestionIndex - 1 < 0) listSize - 1 else currentSuggestionIndex - 1
        }

        currentSuggestionIndex = nextIndex
        service?.requestChooseCandidate(currentSuggestionIndex)
        updateFloatingCandidates()
    }

    /**
     * 変換候補リストの中から、前後の候補を選択します。
     *
     * リストの末尾を超えた場合は単語登録（Register）へ、先頭を超えた場合は変換キャンセル（見出し語入力状態へ復帰）となります。
     *
     * @param isForward 次に進む（正順）なら true
     */
    fun chooseAdjacentCandidate(isForward: Boolean) {
        if (_candidateList.isEmpty()) return

        val nextIndex = if (isForward) currentCandidateIndex + 1 else currentCandidateIndex - 1
        val listSize = _candidateList.size

        if (nextIndex > listSize - 1) {
            if (enableLearning && registerOnLastCandidate) {
                registerStart(state == SKKStateAbbrevConversion)
            } else {
                currentCandidateIndex = 0
                service?.requestChooseCandidate(currentCandidateIndex)
                updateFloatingCandidates()
            }
            updateComposingText()
            return
        } else if (nextIndex < 0) {
            okurigana?.let {
                headword.append(it)
                okurigana = null
                okuriConsonant = null
            }
            changeState(
                if (state == SKKStateHeadwordConversion) SKKStateHeadword else SKKStateAbbrev
            )
            updateSuggestions()
            updateComposingText()

            currentCandidateIndex = 0
            return
        }
        currentCandidateIndex = nextIndex
        service?.requestChooseCandidate(currentCandidateIndex)
        updateFloatingCandidates()
        updateComposingText()
    }

    /**
     * 候補一覧ビューから特定の候補が手動で選択（タップ）された際の処理を行います。
     * 現在の状態が変換中（▼）であれば漢字候補を、入力中（▽）であれば補完候補を選択します。
     *
     * @param index 選択された項目のインデックス
     */
    fun pickCandidateViewManually(index: Int) {
        if (state.isConverting) {
            pickCandidate(index)
            updateComposingText()
        } else if (state == SKKStateAbbrev || state == SKKStateHeadword) {
            pickSuggestion(index)
            updateComposingText()
        }
    }

    /**
     * 未確定のローマ字入力があるかどうかを判定します。
     *
     * @return 入力中なら true
     */
    fun hasComposing(): Boolean = converter.composing.isNotEmpty()

    /**
     * 見出し語のカーソル位置を相対移動します。
     *
     * @param delta 移動量（正で右移動、負で左移動）
     */
    fun moveHeadwordCursor(delta: Int) {
        headwordCursor += delta
    }

    /**
     * 見出し語バッファの指定したカーソル位置にテキストを挿入します。
     *
     * @param text 挿入するテキスト
     */
    fun insertHeadwordText(text: String?) {
        if (text.isNullOrEmpty()) return

        if (!isCursorMovedInHeadword) {
            headword.append(text)
            headwordCursorPos = headword.length
        } else {
            val pos = headwordCursor
            headword.insert(pos, text)
            headwordCursorPos = pos + text.length
        }
        updateUI()
    }

    /**
     * 見出し語バッファのカーソル直前の 1 文字を削除します（Backspace 相当）。
     *
     * @return 削除が実行された場合は true
     */
    fun deleteHeadwordCharBeforeCursor(): Boolean {
        val pos = headwordCursor
        if (pos > 0) {
            headword.delete(pos - 1, pos)
            headwordCursorPos = pos - 1
            updateUI()
            return true
        }
        return false
    }

    /**
     * 見出し語バッファのカーソル直後の 1 文字を削除します（Forward Delete 相当）。
     *
     * @return 削除が実行された場合は true
     */
    fun deleteHeadwordCharAfterCursor(): Boolean {
        val pos = headwordCursor
        if (pos < headword.length) {
            headword.delete(pos, pos + 1)
            updateUI()
            return true
        }
        return false
    }

    /**
     * 見出し語バッファのカーソル位置から末尾までを削除します（Kill Line 相当）。
     *
     * @return 削除が実行された場合は true
     */
    fun killHeadwordToLineEnd(): Boolean {
        val pos = headwordCursor
        if (pos < headword.length) {
            headword.delete(pos, headword.length)
            updateUI()
            return true
        }
        return false
    }

    /**
     * 見出し語バッファのカーソル位置から前方へ単語単位で削除します。
     *
     * @return 削除が実行された場合は true
     */
    fun killWordHeadwordBackward(): Boolean {
        val pos = headwordCursor
        if (pos <= 0) return false

        val s = headword.substring(0, pos)
        var i = s.length - 1
        while (i >= 0 && s[i].isWhitespace()) {
            i--
        }
        if (i < 0) {
            headword.delete(0, pos)
            headwordCursorPos = 0
            updateUI()
            return true
        }
        val charType = getCharType(s[i])
        while (i >= 0 && !s[i].isWhitespace() && getCharType(s[i]) == charType) {
            i--
        }
        val start = i + 1
        headword.delete(start, pos)
        headwordCursorPos = start
        updateUI()
        return true
    }

    /**
     * 見出し語バッファの先頭からカーソル位置までを削除します（Kill Line Backward 相当）。
     *
     * @return 削除が実行された場合は true
     */
    fun killHeadwordToLineStart(): Boolean {
        val pos = headwordCursor
        if (pos > 0) {
            headword.delete(0, pos)
            headwordCursorPos = 0
            updateUI()
            return true
        }
        return false
    }

    /**
     * 見出し語バッファがクリア・再設定された際にカーソルを末尾にリセットします。
     */
    fun resetHeadwordCursor() {
        headwordCursorPos = headword.length
        isCursorMovedInHeadword = false
    }

    /**
     * 後続の見出し語（remainingHeadword）が存在する場合、それを見出し語バッファへ戻します。
     */
    fun restoreRemainingHeadword() {
        val remaining = remainingHeadword ?: return
        val currentHeadwordLen = headword.length
        headword.append(remaining)
        remainingHeadword = null
        headwordCursorPos = currentHeadwordLen
        isCursorMovedInHeadword = true
    }

    /**
     * 送り子音を設定します。
     *
     * @param c 送り子音
     */
    fun setOkuriConsonant(c: String?) {
        okuriConsonant = c
    }

    /**
     * 現在の（スタック最上層の）単語登録情報を取得します。
     *
     * @return RegistrationInfo インスタンス、または null
     */
    fun peekRegistrationInfo(): RegistrationInfo? = registrationStack.peekFirst()

    /**
     * エディタ上の未確定文字列（Composing Text）の表示を構築・更新します。
     *
     * 単語登録スタックの内容、現在の状態シンボル（▽▼）、および見出し語・ローマ字バッファの内容を連結し、
     * 適切な背景色（[BackgroundColorSpan]）と下線を付与してエディタに送信します。
     */
    fun updateComposingText() {
        val ct = SpannableStringBuilder()

        if (registrationStack.isNotEmpty()) {
            val iterator = registrationStack.descendingIterator()
            while (iterator.hasNext()) {
                val regInfo = iterator.next()
                val headerStart = ct.length
                ct.append("【辞書登録: ${regInfo.displayKey}】")
                ct.setSpan(BackgroundColorSpan(colorConverting), headerStart, ct.length, Spanned.SPAN_COMPOSING)

                val converterText = if (regInfo === registrationStack.peekFirst()) converter.composing else null
                val fullEntryText = regInfo.entry.toString() + converterText?.toString().orEmpty()
                if (fullEntryText.isNotEmpty()) {
                    val bodyStart = ct.length
                    ct.append(" ")
                    ct.append(fullEntryText)
                    ct.setSpan(BackgroundColorSpan(colorComposing), bodyStart, ct.length, Spanned.SPAN_COMPOSING)
                }
            }
        }

        if (state.isConverting) {
            val targetStart = ct.length
            if (displayState) {
                ct.append("▼")
            }
            state.getComposingText(this)?.let { ct.append(it) }
            ct.append(converter.composing)
            ct.setSpan(BackgroundColorSpan(colorConverting), targetStart, ct.length, Spanned.SPAN_COMPOSING)

            remainingHeadword?.let { remaining ->
                val remStart = ct.length
                if (displayState) {
                    ct.append("▽")
                }
                ct.append(convertText(remaining))
                ct.setSpan(BackgroundColorSpan(colorComposing), remStart, ct.length, Spanned.SPAN_COMPOSING)
            }
        } else if (state.isTransient) {
            if (state == SKKStateHeadword) {
                val headwordStr = convertText(headword).toString()
                val cursor = headwordCursor.coerceIn(0, headwordStr.length)

                val firstPart = headwordStr.substring(0, cursor)
                val secondPart = headwordStr.substring(cursor)
                val isPartial = cursor < headwordStr.length

                val symStart = ct.length
                if (displayState) {
                    ct.append("▽")
                }
                ct.append(firstPart)
                ct.append(converter.composing)
                val targetEnd = ct.length

                val nonTargetStart = ct.length
                ct.append(secondPart)
                val nonTargetEnd = ct.length

                if (isPartial) {
                    // 変換範囲変更時: 変換対象（firstPart）を変換用の背景色（colorConverting）でハイライト
                    ct.setSpan(BackgroundColorSpan(colorConverting), symStart, targetEnd, Spanned.SPAN_COMPOSING)
                    if (nonTargetStart < nonTargetEnd) {
                        ct.setSpan(BackgroundColorSpan(colorComposing), nonTargetStart, nonTargetEnd, Spanned.SPAN_COMPOSING)
                    }
                } else {
                    // 通常の見出し語入力時: 全体を colorComposing でハイライト
                    ct.setSpan(BackgroundColorSpan(colorComposing), symStart, ct.length, Spanned.SPAN_COMPOSING)
                }
            } else {
                val bgStart = ct.length
                if (displayState) {
                    ct.append("▽")
                }
                state.getComposingText(this)?.let { ct.append(it) }
                ct.append(converter.composing)
                ct.setSpan(BackgroundColorSpan(colorComposing), bgStart, ct.length, Spanned.SPAN_COMPOSING)
            }
        } else {
            val converterText = converter.composing
            if (converterText.isNotEmpty()) {
                val bgStart = ct.length
                ct.append(converterText)
                ct.setSpan(BackgroundColorSpan(colorComposing), bgStart, ct.length, Spanned.SPAN_COMPOSING)
            }
        }

        if (ct.isNotEmpty()) {
            ct.setSpan(UnderlineSpan(), 0, ct.length, Spanned.SPAN_COMPOSING)
        }

        service?.let {
            it.setComposingText(ct, 1)
            updateFloatingCandidates()
        }
    }

    /**
     * 漢字変換の辞書検索（見出し語検索）を開始します。
     *
     * 候補が見つからない場合、設定（[enableLearning]）が有効であれば
     * 直ちに単語登録モードへ移行します。
     */
    fun registrationConversionStart(): Boolean {
        val regInfo = registrationStack.peekFirst() ?: return false
        val query = regInfo.key
        val rawList = dictionary?.findCandidates(query, regInfo.okurigana).orEmpty()
        val list = if (rawList.isEmpty()) {
            mutableListOf(createDynamicCand(query))
        } else {
            rawList.distinctBy { getCandidateDisplayKey(it) }.toMutableList()
        }
        changeState(SKKStateHeadwordConversion)
        _candidateList = list
        currentCandidateIndex = 0
        updateCandidates()
        return true
    }

    fun conversionStart() {
        if (isCursorMovedInHeadword) {
            val pos = headwordCursor
            val len = headword.length
            if (pos in 1 until len) {
                val targetHeadword = headword.substring(0, pos)
                val remaining = headword.substring(pos)
                headword.setLength(0)
                headword.append(targetHeadword)
                remainingHeadword = remaining
                resetHeadwordCursor()
            } else {
                remainingHeadword = null
            }
        } else {
            remainingHeadword = null
        }

        val success = conversionStartInternal(abbrev = false, lastCandidate = false)
        if (!success) {
            if (enableLearning) {
                registerStart(false)
            } else {
                // 学習無効時は登録に移行せず、そのまま確定
                val text = buildString {
                    append(headword)
                    okurigana?.let { append(it) } ?: okuriConsonant?.let { append(it) }
                }
                commitTextSKK(mode.convertText(text), 1)
                reset()
                changeState(SKKStateDirect)
            }
        }
    }

    /**
     * Abbrev モードでの辞書検索を開始します。
     */
    fun abbrevConversionStart() {
        val success = conversionStartInternal(abbrev = true, lastCandidate = false)
        if (!success) {
            if (enableLearning) {
                registerStart(true)
            } else {
                // Abbrev の場合もそのまま確定
                commitTextSKK(mode.convertText(headword), 1)
                reset()
                changeState(SKKStateDirect)
            }
        }
    }

    /**
     * 辞書検索プロセスの共通実装です。
     *
     * @param abbrev        Abbrev モードかどうか
     * @param lastCandidate リストの末尾の候補を最初から選択するかどうか
     * @return 1 つ以上の候補が見つかった場合は true
     */
    private fun conversionStartInternal(abbrev: Boolean, lastCandidate: Boolean): Boolean {
        val query = headword.toString() + okuriConsonant.orEmpty()

        val dictList = dictionary?.findCandidates(query, okurigana).orEmpty()
        val dynamicList = getDynamicCandidates(query)

        val seen = mutableSetOf<String>()
        val merged = mutableListOf<Candidate>()

        for (c in dictList) {
            if (seen.add(getCandidateDisplayKey(c))) {
                merged.add(c)
            }
        }

        for (c in dynamicList) {
            if (seen.add(getCandidateDisplayKey(c))) {
                merged.add(c)
            }
        }

        if (abbrev && query.isNotEmpty()) {
            val cap = getCapitalization(query)
            val headwordSelf = applyCapitalization(query, cap) ?: query
            if (seen.add(headwordSelf)) {
                merged.add(createDynamicCand(headwordSelf))
            }
        }

        if (merged.isEmpty()) {
            return false
        }

        // キーワード '@' 由来のエントリなどを動的としてマーク
        if (query == "@") {
            merged.forEach { it.isDynamic = true }
        }

        if (abbrev) {
            changeState(SKKStateAbbrevConversion)
            val cap = getCapitalization(query)
            if (cap != Capitalization.LOWER) {
                merged.forEach { c ->
                    c.candidate = applyCapitalization(c.candidate, cap) ?: c.candidate
                }
            }
        } else {
            changeState(SKKStateHeadwordConversion)
        }
        _candidateList = merged
        currentCandidateIndex = if (lastCandidate) merged.size - 1 else 0
        updateCandidates()
        if (currentCandidateIndex != 0) {
            service?.requestChooseCandidate(currentCandidateIndex)
            updateFloatingCandidates()
        }
        return true
    }

    /**
     * 直近の正常な確定情報の再変換（DDSKKの確定取り消し）を行います。
     *
     * @return 再変換が正常に開始された場合は true
     */
    fun reConversion(): Boolean {
        val info = lastConversion ?: return false

        if (service?.prepareReConversion(info.candidate) == true) {
            dictionary?.rollback()

            headword.setLength(0)
            headword.append(info.headword)
            okurigana = info.okurigana
            okuriConsonant = info.okuriConsonant
            _candidateList = info.list
            currentCandidateIndex = info.index
            mode = info.mode
            updateCandidates()

            changeState(
                if (info.abbrev) SKKStateAbbrevConversion else SKKStateHeadwordConversion
            )
            return true
        }
        return false
    }

    /**
     * カーソル位置より前のひらがなを取得し、SKKの見出し語として変換を開始します。
     *
     * @return 変換が正常に開始された場合は true
     */
    fun convertTextBeforeCursor(): Boolean {
        val ic = service?.currentInputConnection ?: return false

        // カーソル直前の文字列を取得（最大100文字）
        val textBefore = ic.getTextBeforeCursor(100, 0)
        if (textBefore.isNullOrEmpty()) return false

        // 末尾から連続するひらがなを抽出
        val fullHiragana = textBefore.takeLastWhile { it in '\u3041'..'\u309F' }.toString()
        if (fullHiragana.isEmpty()) return false

        val isZenzActive = zenzEngine?.isEnabled == true

        if (isZenzActive) {
            // Zenz AI (後から変換): SKK候補は使わず、Zenzエンジン候補のみを使用
            val targetHeadword = fullHiragana
            val leftContext = if (textBefore.length > targetHeadword.length) {
                textBefore.subSequence(0, textBefore.length - targetHeadword.length).toString()
            } else {
                ""
            }

            ic.deleteSurroundingText(targetHeadword.length, 0)

            postConversionOriginalText = targetHeadword
            postConversionIsAfterCursor = false

            headword.setLength(0)
            headword.append(targetHeadword)
            okurigana = null
            okuriConsonant = null

            changeState(SKKStatePostConversion)
            _candidateList = mutableListOf()
            currentCandidateIndex = 0
            updateCandidates()

            startZenzConversion(targetHeadword, leftContext)
            updateComposingText()
            return true
        } else {
            // Zenz非使用時: SKK辞書から最長一致を検索
            val targetHeadword = fullHiragana.indices
                .asSequence()
                .map { fullHiragana.substring(it) }
                .firstOrNull { !dictionary?.findCandidates(it, null).isNullOrEmpty() }
                ?: fullHiragana

            ic.deleteSurroundingText(targetHeadword.length, 0)

            postConversionOriginalText = targetHeadword
            postConversionIsAfterCursor = false

            headword.setLength(0)
            headword.append(targetHeadword)
            okurigana = null
            okuriConsonant = null

            val success = conversionStartInternal(abbrev = false, lastCandidate = false)
            if (success) {
                changeState(SKKStatePostConversion)
            } else {
                restorePostConversion()
                reset()
                changeState(SKKStateDirect)
            }

            updateComposingText()
            return true
        }
    }

    /**
     * カーソル位置以降のひらがなを取得し、SKKの見出し語として変換を開始します。
     *
     * @return 変換が正常に開始された場合は true
     */
    fun convertTextAfterCursor(): Boolean {
        val ic = service?.currentInputConnection ?: return false

        // カーソル直後の文字列を取得（最大100文字）
        val textAfter = ic.getTextAfterCursor(100, 0)
        if (textAfter.isNullOrEmpty()) return false

        // 先頭から連続するひらがなを抽出
        val fullHiragana = textAfter.takeWhile { it in '\u3041'..'\u309F' }.toString()
        if (fullHiragana.isEmpty()) return false

        val isZenzActive = zenzEngine?.isEnabled == true

        if (isZenzActive) {
            // Zenz AI (後から変換): SKK候補は使わず、Zenzエンジン候補のみを使用
            val targetHeadword = fullHiragana
            val leftContext = ic.getTextBeforeCursor(100, 0)?.toString().orEmpty()

            ic.deleteSurroundingText(0, targetHeadword.length)

            postConversionOriginalText = targetHeadword
            postConversionIsAfterCursor = true

            headword.setLength(0)
            headword.append(targetHeadword)
            okurigana = null
            okuriConsonant = null

            changeState(SKKStatePostConversion)
            _candidateList = mutableListOf()
            currentCandidateIndex = 0
            updateCandidates()

            startZenzConversion(targetHeadword, leftContext)
            updateComposingText()
            return true
        } else {
            // Zenz非使用時: SKK辞書から最長一致を検索
            val targetHeadword = (fullHiragana.length downTo 1)
                .asSequence()
                .map { fullHiragana.substring(0, it) }
                .firstOrNull { !dictionary?.findCandidates(it, null).isNullOrEmpty() }
                ?: fullHiragana

            ic.deleteSurroundingText(0, targetHeadword.length)

            postConversionOriginalText = targetHeadword
            postConversionIsAfterCursor = true

            headword.setLength(0)
            headword.append(targetHeadword)
            okurigana = null
            okuriConsonant = null

            val success = conversionStartInternal(abbrev = false, lastCandidate = false)
            if (success) {
                changeState(SKKStatePostConversion)
            } else {
                restorePostConversion()
                reset()
                changeState(SKKStateDirect)
            }

            updateComposingText()
            return true
        }
    }

    /**
     * Zenz AI かな漢字変換エンジンに非同期リクエストを送信し、結果を候補リストに逐次反映します。
     */
    private fun startZenzConversion(reading: String, leftContext: String) {
        val zenz = zenzEngine
        if (zenz == null || !zenz.isEnabled) return

        zenz.convertAsync(reading, leftContext, object : ZenzListener {
            override fun onCandidateAvailable(candidate: ZenzCandidate) {
                val skkCand = Candidate(candidate.reading, candidate.surface, "Zenz AI")
                mainHandler.post { addZenzCandidate(skkCand) }
            }

            override fun onConversionComplete() {
                mainHandler.post { updateCandidates() }
            }
        })
    }

    /**
     * Zenz AI から生成された変換候補を1つずつ安全に候補リスト末尾へ追加し、リアルタイムに画面更新します。
     */
    @Synchronized
    private fun addZenzCandidate(candidate: Candidate) {
        val key = getCandidateDisplayKey(candidate)
        if (_candidateList.any { getCandidateDisplayKey(it) == key }) return

        _candidateList.add(candidate)
        updateCandidates()
    }

    /**
     * 2次元（上下左右）方向へ候補選択インデックスを移動します。
     * DPAD または Ctrl+P,N,F,B 時に呼び出されます。
     *
     * @param dRow 行方向の移動量 (-1 = 上, +1 = 下)
     * @param dCol 列方向の移動量 (-1 = 左, +1 = 右)
     */
    fun chooseCandidate2D(dRow: Int, dCol: Int) {
        if (_candidateList.isEmpty() && suggestionList.isEmpty()) return

        val currentService = service
        if (currentService != null && currentService.isFloatingCandidateEnabled) {
            currentService.navigateCandidateFlexbox2D(dRow, dCol)
        } else if (dCol != 0 || dRow != 0) {
            chooseAdjacentCandidate(dCol > 0 || dRow > 0)
        }
    }

    private fun getCandidateDisplayKey(c: Candidate): String {
        val annotation = c.annotation
        return if (showAnnotation && !annotation.isNullOrEmpty()) {
            "${c.candidate};$annotation"
        } else {
            c.candidate
        }
    }

    private fun getAllCandidateItems(list: List<Candidate>): List<String> =
        list.map { getCandidateDisplayKey(it) }.distinct()

    private fun getAllSuggestionItems(list: List<String>): List<String> = list.toList()

    /**
     * FlexboxLayout（チップ折り返し）ポップアップ用表示を更新します。
     * すべての候補を一括配置し、スムーズにスクロール追従させます。
     */
    fun updateFloatingCandidates() {
        val currentService = service ?: return

        if (!currentService.isFloatingCandidateEnabled) {
            currentService.hideFloatingCandidates()
            currentService.hideRegistrationPopup()
            return
        }

        when {
            state.isConverting && _candidateList.isNotEmpty() -> {
                val items = getAllCandidateItems(_candidateList)
                currentService.showCandidateFlexboxPopup(null, items, currentCandidateIndex)
            }
            suggestionList.isNotEmpty() -> {
                val items = getAllSuggestionItems(suggestionList)
                currentService.showCandidateFlexboxPopup(null, items, currentSuggestionIndex)
            }
            registrationStack.peekFirst() != null -> {
                // 単語登録セッション中
                currentService.hideRegistrationPopup()
            }
            else -> {
                // 通常時
                currentService.hideFloatingCandidates()
            }
        }
    }

    /**
     * 現在の候補リストを整形し、UI 側（InputService）へ送ります。
     */
    private fun updateCandidates() {
        service?.let {
            it.setCandidateObjects(_candidateList)
            updateFloatingCandidates()
        }
    }

    /**
     * 入力途中の見出し語に基づき、動的補完（Suggestion）リストを更新します。
     */
    fun updateSuggestions() {
        if (headword.isEmpty()) {
            suggestionList = emptyList()
            service?.hideCandidatesView()
            service?.hideFloatingCandidates()
            return
        }

        val query = headword.toString() + okuriConsonant.orEmpty()
        val list = dictionary?.findSuggestions(query).orEmpty()
        if (list.isNotEmpty()) {
            suggestionList = list
            currentSuggestionIndex = 0
            // 漢字候補をクリアして補完リストを表示
            service?.let {
                it.setCandidateObjects(null)
                it.setCandidates(list)
                updateFloatingCandidates()
            }
        } else {
            suggestionList = emptyList()
            service?.hideCandidatesView()
            service?.hideFloatingCandidates()
        }
    }

    /**
     * 日付の動的候補リストを生成します。
     */
    private fun generateDateCandidates(cal: Calendar): List<Candidate> = buildList {
        val date = cal.time
        val formats = listOf(
            "yyyy年M月d日",
            "yyyy年M月d日(E)",
            "yyyy/MM/dd",
            "yyyy-MM-dd",
            "yyyy.M.d",
            "M月d日"
        )
        formats.forEach { add(createDynamicCand(SimpleDateFormat(it, Locale.JAPANESE).format(date))) }

        try {
            val jaJpLocale = Locale("ja", "JP", "JP")
            listOf("Gy年M月d日", "Gy年M月d日(E)", "GGGGGy.M.d").forEach {
                add(createDynamicCand(SimpleDateFormat(it, jaJpLocale).format(date)))
            }
        } catch (_: Exception) {
        }
    }

    /**
     * 時刻の動的候補リストを生成します。
     */
    private fun generateTimeCandidates(cal: Calendar): List<Candidate> {
        val date = cal.time
        return listOf(
            "H:mm",
            "HH:mm:ss",
            "H時m分",
            "H時m分s秒",
            "a h時m分",
            "a h:mm",
            "yyyy/MM/dd HH:mm"
        ).map { createDynamicCand(SimpleDateFormat(it, Locale.JAPANESE).format(date)) }
    }

    /**
     * キーワード（"today", "date", "now", "time" 等）に対応する動的候補を取得します。
     *
     * @param key キーワード
     * @return 動的候補のリスト（該当なしの場合は空リスト）
     */
    fun getDynamicCandidates(key: String?): List<Candidate> {
        if (key == null) return emptyList()

        val now = Calendar.getInstance()
        return when (key.lowercase(Locale.ENGLISH)) {
            "today", "date" -> generateDateCandidates(now)
            "tomorrow", "tdate" -> {
                val cal = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 1) }
                generateDateCandidates(cal)
            }
            "yesterday", "ydate" -> {
                val cal = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -1) }
                generateDateCandidates(cal)
            }
            "now", "time" -> generateTimeCandidates(now)
            "year" -> buildList {
                val date = now.time
                add(createDynamicCand(SimpleDateFormat("yyyy年", Locale.JAPANESE).format(date)))
                add(createDynamicCand(SimpleDateFormat("yyyy", Locale.JAPANESE).format(date)))
                try {
                    val jaJpLocale = Locale("ja", "JP", "JP")
                    add(createDynamicCand(SimpleDateFormat("Gy年", jaJpLocale).format(date)))
                } catch (_: Exception) {
                }
            }
            "month" -> {
                val date = now.time
                listOf("M月", "MM月").map {
                    createDynamicCand(SimpleDateFormat(it, Locale.JAPANESE).format(date))
                }
            }
            "day" -> {
                val date = now.time
                listOf("d日", "dd日").map {
                    createDynamicCand(SimpleDateFormat(it, Locale.JAPANESE).format(date))
                }
            }
            else -> emptyList()
        }
    }

    /**
     * Abbrev モードでの大文字・小文字のスタイルタイプ。
     */
    enum class Capitalization {
        LOWER,
        TITLE,
        UPPER
    }

    /**
     * キーワードに基づいて、現在日時等の動的な候補リストを提示します。
     *
     * @param key "today", "date", "now", "time" 等のキーワード
     * @return 候補が見つかり提示を開始した場合は true
     */
    fun showDynamicCandidates(key: String?): Boolean {
        if (key == null) return false

        val list = getDynamicCandidates(key).toMutableList()
        val isAbbrev = state == SKKStateAbbrev || state == SKKStateAbbrevConversion

        if (isAbbrev && key.isNotEmpty()) {
            val cap = getCapitalization(key)
            val headwordSelf = applyCapitalization(key, cap) ?: key
            if (list.none { it.candidate.equals(headwordSelf, ignoreCase = true) }) {
                list.add(createDynamicCand(headwordSelf))
            }
        }

        if (list.isEmpty()) return false

        if (isAbbrev) {
            changeState(SKKStateAbbrevConversion)
            val cap = getCapitalization(key)
            if (cap != Capitalization.LOWER) {
                list.forEach { c ->
                    c.candidate = applyCapitalization(c.candidate, cap) ?: c.candidate
                }
            }
        } else {
            changeState(SKKStateHeadwordConversion)
        }
        _candidateList = list
        currentCandidateIndex = 0
        updateCandidates()
        updateComposingText()
        return true
    }

    /**
     * 動的に生成される候補オブジェクトを作成します。
     *
     * @param text 候補テキスト
     * @return 生成された Candidate インスタンス
     */
    private fun createDynamicCand(text: String): Candidate {
        // 動的生成候補はシステム辞書扱い（削除不可）とし、動的フラグを立てる
        return Candidate(text, text, null, null, false).apply { isDynamic = true }
    }

    /**
     * 単語登録セッションを開始します。
     *
     * 現在の見出し語（および送り仮名）を保持したまま、新しい登録レイヤーをスタックに積み、
     * ユーザーが登録語本体を入力できる確定（Normal）状態へ移行します。
     *
     * @param abbrev Abbrev モードからの移行かどうか
     */
    private fun registerStart(abbrev: Boolean) {
        val currentOkurigana = okurigana
        val displayKeyStr = buildString {
            append(mode.convertText(headword))
            currentOkurigana?.let {
                append("*")
                append(mode.convertText(it))
            }
        }

        val regInfo = RegistrationInfo(
            key = headword.toString(),
            okurigana = currentOkurigana,
            okuriConsonant = okuriConsonant,
            displayKey = displayKeyStr,
            abbrev = abbrev,
            mode = mode
        )
        registrationStack.addFirst(regInfo)
        changeState(SKKStateDirect)
    }

    /**
     * 単語登録を中断し、元の候補選択状態に戻ります。
     */
    fun cancelRegister() {
        val regInfo = registrationStack.pollFirst() ?: return
        if (registrationStack.isEmpty()) {
            service?.hideRegistrationPopup()
        }
        headword.setLength(0)
        headword.append(regInfo.key)
        okurigana = regInfo.okurigana
        okuriConsonant = regInfo.okuriConsonant
        mode = regInfo.mode

        if (conversionStartInternal(regInfo.abbrev, true)) {
            return
        }

        okurigana?.let {
            headword.append(it)
            okurigana = null
            okuriConsonant = null
        }
        changeState(if (regInfo.abbrev) SKKStateAbbrev else SKKStateHeadword)
        updateSuggestions()
    }

    /**
     * 単語登録を完了し、現在の登録情報を辞書に保存します。
     */
    fun finishRegistration() {
        val regInfo = registrationStack.pollFirst() ?: return

        val entry = regInfo.entry.toString()
        if (entry.isNotEmpty()) {
            val key = regInfo.key + regInfo.okuriConsonant.orEmpty()
            dictionary?.addEntry(key, entry, regInfo.okurigana)
        }

        val parentRegInfo = registrationStack.peekFirst()
        if (parentRegInfo != null) {
            // 再帰登録時：親の単語登録バッファに完成した登録語を追加する
            if (entry.isNotEmpty()) {
                parentRegInfo.entry.append(entry)
            }
        } else {
            // 最外枠の単語登録完了時：確定した登録語をエディタにコミットする
            service?.hideRegistrationPopup()
            if (entry.isNotEmpty()) {
                commitTextSKK(entry, 1)
            }
        }

        // 登録開始時のモードを復元する
        mode = regInfo.mode
        updateUI()
    }

    /**
     * 現在選択されている変換候補を確定します。
     */
    fun pickCurrentCandidate() {
        pickCandidate(currentCandidateIndex)
    }

    /**
     * 現在選択されている変換候補をカタカナ（全角または半角）に変換して確定します。
     *
     * @param halfWidth 半角カタカナへ変換する場合は true、全角カタカナの場合は false
     */
    fun pickCurrentCandidateAsKatakana(halfWidth: Boolean) {
        if (!state.isConverting || currentCandidateIndex !in _candidateList.indices) return

        val candidateStr = _candidateList[currentCandidateIndex].candidate + okurigana.orEmpty()
        val converted = if (halfWidth) {
            RomajiConverter.toHalfKatakana(candidateStr)
        } else {
            RomajiConverter.toWideKatakana(candidateStr)
        }
        commitTextSKK(converted, 1)
        postConversionOriginalText = null

        val remaining = remainingHeadword
        if (remaining != null) {
            remainingHeadword = null
            headword.setLength(0)
            headword.append(remaining)
            okurigana = null
            okuriConsonant = null
            resetHeadwordCursor()
            changeState(SKKStateHeadword)
        } else {
            changeState(SKKStateDirect)
        }
    }

    /**
     * 指定されたインデックスの候補を確定し、学習情報を反映させます。
     *
     * @param index 候補のインデックス
     */
    fun pickCandidate(index: Int) {
        if (!state.isConverting) return
        if (index !in _candidateList.indices) {
            if (_candidateList.isEmpty()) {
                reset()
                changeState(SKKStateDirect)
            }
            return
        }

        val c = _candidateList[index]
        val candidateStr = c.candidate + okurigana.orEmpty()
        val finalCandidate = mode.convertText(candidateStr)
        commitTextSKK(finalCandidate, 1)
        postConversionOriginalText = null

        val key = headword.toString() + okuriConsonant.orEmpty()

        // 動的に生成された候補（学習不要な候補）は辞書登録（学習）をスキップする
        if (enableLearning && !c.isDynamic) {
            logI("Learning: key=$key, cand=${c.rawCandidate}")
            dictionary?.addEntry(key, c.rawCandidate, okurigana)
        } else {
            logI("Skip learning: enable=$enableLearning, dynamic=${c.isDynamic}")
        }

        if (registrationStack.isEmpty()) {
            lastConversion = ConversionInfo(
                candidate = finalCandidate.toString(),
                list = _candidateList,
                index = index,
                headword = headword.toString(),
                okurigana = okurigana,
                okuriConsonant = okuriConsonant,
                abbrev = state == SKKStateAbbrevConversion,
                mode = mode
            )
        }

        val remaining = remainingHeadword
        if (remaining != null) {
            remainingHeadword = null
            headword.setLength(0)
            headword.append(remaining)
            okurigana = null
            okuriConsonant = null
            resetHeadwordCursor()
            changeState(SKKStateHeadword)
        } else {
            changeState(SKKStateDirect)
        }
    }

    /**
     * 現在選択されている変換候補をユーザー辞書から削除し、候補リストを更新します。
     */
    fun purgeCurrentCandidate() {
        if (_candidateList.isEmpty()) return

        val c = _candidateList[currentCandidateIndex]

        // ユーザー辞書由来でない場合は削除しない
        if (!c.isUserDict) return

        val key = headword.toString() + okuriConsonant.orEmpty()

        // 辞書から削除
        dictionary?.removeEntry(key, c.rawCandidate, okurigana)

        // リストから削除して UI を更新
        _candidateList.removeAt(currentCandidateIndex)

        if (_candidateList.isEmpty()) {
            // 全ての候補がなくなったら変換キャンセル扱い
            okurigana?.let {
                headword.append(it)
                okurigana = null
                okuriConsonant = null
            }
            changeState(
                if (state == SKKStateHeadwordConversion) SKKStateHeadword else SKKStateAbbrev
            )
            updateSuggestions()
        } else {
            // インデックスを調整して再表示
            currentCandidateIndex = currentCandidateIndex.coerceAtMost(_candidateList.size - 1)
            updateCandidates()
            service?.requestChooseCandidate(currentCandidateIndex)
            updateFloatingCandidates()
        }
        updateComposingText()
    }

    /**
     * 現在選択中の補完候補（Suggestion）を確定し、変換中状態へ移行します。
     */
    fun pickCurrentSuggestion() {
        pickSuggestion(currentSuggestionIndex)
    }

    /**
     * 指定されたインデックスの補完候補を確定します。
     *
     * @param index 補完リスト内のインデックス
     */
    fun pickSuggestion(index: Int) {
        val s = suggestionList.getOrNull(index) ?: return

        headword.setLength(0)
        headword.append(s)
        if (state == SKKStateAbbrev) {
            abbrevConversionStart()
        } else if (state == SKKStateHeadword) {
            val lastIndex = s.length - 1
            val lastCode = s.codePointAt(lastIndex)
            if (RomajiConverter.isAlphabet(lastCode)) {
                headword.deleteCharAt(lastIndex)
                processKey(Character.toUpperCase(lastCode))
            } else {
                conversionStart()
            }
        }
    }

    /**
     * エンジンの内部状態（バッファ、変換候補、登録スタック等）をすべて初期化します。
     * 辞書以外の実行時キャッシュをクリアし、初期の確定モード（Direct）へ戻る準備を整えます。
     */
    fun reset() {
        postConversionOriginalText = null
        clearBuffers()
        registrationStack.clear()
        service?.hideRegistrationPopup()
    }

    /**
     * 入力バッファや変換候補などの一時的な状態をクリアします。
     * 単語登録スタック（registrationStack）は維持されます。
     */
    fun clearBuffers() {
        converter.reset()
        headword.setLength(0)
        resetHeadwordCursor()
        remainingHeadword = null
        okurigana = null
        okuriConsonant = null
        clearCandidates()
    }

    /**
     * 漢字変換候補および補完候補のリストをクリアし、候補一覧ビューを非表示にします。
     * 状態遷移時や、入力をキャンセルしてクリーンアップが必要な際に呼び出されます。
     */
    fun clearCandidates() {
        _candidateList = mutableListOf()
        suggestionList = emptyList()
        currentCandidateIndex = 0
        currentSuggestionIndex = 0
        service?.hideCandidatesView()
        service?.hideFloatingCandidates()
    }

    /**
     * 入力モードを変更します。
     *
     * @param mode   新しいモード
     * @param finish 現在の状態を強制確定させてリセットする場合は true
     */
    fun changeMode(mode: SKKMode, finish: Boolean) {
        if (finish) {
            state.finish(this)
            changeState(SKKStateDirect)
        }
        this.mode = mode
        updateUI()
    }

    /**
     * 入力状態を変更します。
     *
     * @param state  新しい状態
     * @param finish 現在の状態を強制確定させる場合は true
     */
    fun changeState(state: SKKState, finish: Boolean = false) {
        if (finish) {
            this.state.finish(this)
        }
        if (state == SKKStateDirect && this.state != SKKStateDirect) {
            restorePostConversion()
        }
        this.state.onExitState(this)
        this.state = state
        this.state.onEnterState(this)
        updateUI()
    }

    /**
     * 半角カタカナを使用するかどうかを取得します。
     *
     * @return 使用する場合は true
     */
    fun useJisx0201Kana(): Boolean = isJisx0201KanaEnabled

    /**
     * アイコンやツールチップなどのUI表示を更新します。
     */
    private fun updateUI() {
        service?.requestUIUpdate()
    }

    /**
     * 単語登録の際に必要な一時情報を保持する内部構造体クラスです。
     */
    class RegistrationInfo(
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

    /**
     * 再変換（変換のやり直し）を可能にするための直近の変換情報を保持する内部クラスです。
     */
    private class ConversionInfo(
        /** 確定された候補文字列。 */
        val candidate: String,
        /** 確定時に使用していた候補リスト全体。 */
        val list: MutableList<Candidate>,
        /** 選択された項目のインデックス。 */
        val index: Int,
        /** 使用された見出し語（Headword）。 */
        val headword: String,
        /** 使用された送り仮名。 */
        val okurigana: String?,
        /** 使用された送り子音。 */
        val okuriConsonant: String?,
        /** Abbrev モードであったかどうか。 */
        val abbrev: Boolean,
        /** 確定時の入力モード。 */
        val mode: SKKMode
    )

    companion object {
        /**
         * 見出し語（Headword）の大文字・小文字スタイルを判定します。
         *
         * @param headword 入力された見出し語
         * @return [Capitalization] の値
         */
        fun getCapitalization(headword: String?): Capitalization {
            if (headword.isNullOrEmpty()) return Capitalization.LOWER
            val hasUpper = headword.any { it.isUpperCase() }
            val hasLower = headword.any { it.isLowerCase() }
            return when {
                hasUpper && !hasLower -> Capitalization.UPPER
                headword[0].isUpperCase() -> Capitalization.TITLE
                else -> Capitalization.LOWER
            }
        }

        /**
         * 指定されたスタイルに従って候補文字列の大文字・小文字を自動変換します。
         *
         * @param text 変換対象の文字列
         * @param cap  大文字スタイル
         * @return 変換後の文字列
         */
        fun applyCapitalization(text: String?, cap: Capitalization): String? {
            if (text.isNullOrEmpty()) return text
            return when (cap) {
                Capitalization.LOWER -> text
                Capitalization.UPPER -> text.uppercase(Locale.ENGLISH)
                Capitalization.TITLE -> if (text[0].isLowerCase()) text[0].uppercaseChar() + text.substring(1) else text
            }
        }
    }
}
