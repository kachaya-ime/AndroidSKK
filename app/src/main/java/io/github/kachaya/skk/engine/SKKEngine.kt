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
    private val mDictionary: Dictionary?
) {

    /** 親となる入力サービスへの参照。 */
    private val mService: InputService? = context as? InputService

    /** ローマ字かな変換エンジン。 */
    val converter: RomajiConverter = RomajiConverter(this)

    /** Zenz AI かな漢字変換エンジン。 */
    private var mZenzEngine: ZenzEngine? = null
    private val mMainHandler = Handler(Looper.getMainLooper())

    /**
     * 漢字変換または Abbrev 変換の「見出し語（Headword）」バッファ。
     * 変換開始から確定まで内容が保持されます。
     */
    val headword: StringBuilder = StringBuilder()

    /** 見出し語バッファ（headword）内でのカーソルインデックス（0 ～ headword.length）。 */
    private var mHeadwordCursor: Int = 0

    /** ユーザーが明示的に見出し語内でカーソルを移動させたかどうかのフラグ。 */
    private var mIsCursorMovedInHeadword: Boolean = false

    /** カーソル位置での変換開始時に、変換対象から外れた後続の見出し語文字列。 */
    private var mRemainingHeadword: String? = null

    /**
     * 単語登録プロセスのコンテキストを保持するスタック。
     * 再帰的な登録（登録中に別の単語を登録する等）に対応するため、[Deque] を使用します。
     */
    val registrationStack: Deque<RegistrationInfo> = ArrayDeque()

    /** ▽（見出し語入力中）の背景色。 */
    private var mColorComposing: Int = 0

    /** ▼（変換中）の背景色。 */
    private var mColorConverting: Int = 0

    /** 全角入力が優先される記号（。、など）のマッピングテーブル。 */
    private val mFullWidthSeparatorMap: MutableMap<String, String> = HashMap()

    /** 現在の入力モード。初期値は全角ひらがな。 */
    var mode: SKKMode = SKKModeFullHiragana.INSTANCE
        private set

    /** 現在の入力状態。初期値は確定（Direct）モード。 */
    var state: SKKState = SKKStateDirect.INSTANCE
        private set

    /** 現在ユーザーに提示されている変換候補のリスト。 */
    private var mCandidateList: MutableList<Candidate> = mutableListOf()

    /** 現在の候補リストを取得します。 */
    val candidateList: List<Candidate>
        get() = mCandidateList

    /** 候補リスト内で現在選択されている項目のインデックス。 */
    private var mCurrentCandidateIndex: Int = 0

    /** 現在提示されている補完のリスト。 */
    var suggestionList: List<String> = emptyList()
        private set

    /** 補完リスト内で現在選択されている項目のインデックス。 */
    private var mCurrentSuggestionIndex: Int = 0

    /** 現在入力中の送り仮名。確定したかなのみが格納されます。 */
    var okurigana: String? = null

    /**
     * 送り仮名の先頭となるアルファベットの子音（送り子音）。
     * 辞書検索（送りありエントリの特定）に必須の情報です。
     */
    private var mOkuriConsonant: String? = null

    /** 状態表示（▼▽）の目印を表示するかどうか。 */
    private var mDisplayState: Boolean = true

    /** 半角カタカナを使用するかどうか。 */
    private var mUseJisx0201Kana: Boolean = false

    /** 設定により ユーザー辞書への学習機能を有効にするかどうか。 */
    private var mEnableLearning: Boolean = true

    /** 候補選択が最後に達したときに辞書登録するかどうか。 */
    private var mRegisterOnLastCandidate: Boolean = true

    /** 候補表示時の注釈（アノテーション）表示フラグ。 */
    private var mShowAnnotation: Boolean = true

    /** 直近の正常な確定情報（再変換用）。 */
    private var mLastConversion: ConversionInfo? = null

    /** ショートカットキーの割り当てマップ。 */
    private var mShortcutMap: Map<Int, ShortcutAction>? = null

    /** 後から変換（Ctrl-L / Ctrl-R）で抽出され、エディタから削除された元の文字列。キャンセル時に復元するために使用されます。 */
    private var mPostConversionOriginalText: String? = null

    /** 後から変換がカーソル後であったかどうか（trueの場合はカーソル後、falseの場合はカーソル前）。 */
    private var mPostConversionIsAfterCursor: Boolean = false

    init {
        mFullWidthSeparatorMap["."] = "。"
        RomajiConverter.setSeparator(".", "。")
        mFullWidthSeparatorMap[","] = "、"
        RomajiConverter.setSeparator(",", "、")
        if (context != null) {
            mZenzEngine = ZenzEngine(context)
            readPrefs()
            updateColors()
        } else {
            mColorComposing = 0
            mColorConverting = 0
        }
    }

    /**
     * 後から変換（Ctrl-L / Ctrl-R）がキャンセルされた際に、
     * エディタから削除された元の文字列を復元します。
     */
    fun restorePostConversion() {
        val originalText = mPostConversionOriginalText
        if (originalText != null) {
            val ic = mService?.currentInputConnection
            if (ic != null) {
                if (mPostConversionIsAfterCursor) {
                    ic.commitText(originalText, 0)
                } else {
                    ic.commitText(originalText, 1)
                }
            }
            mPostConversionOriginalText = null
        }
    }

    /**
     * 現在のリソース／テーマ設定に基づいて、入力・変換中の背景色を更新します。
     */
    fun updateColors() {
        val ctx = context ?: return
        val res = ctx.resources
        mColorComposing = res.getColor(R.color.composing_composing, ctx.theme)
        mColorConverting = res.getColor(R.color.composing_converting, ctx.theme)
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
        mFullWidthSeparatorMap["."] = kuten
        RomajiConverter.setSeparator(".", kuten)

        val useToutenJp = prefs.getBoolean("use_touten_jp", true)
        val touten = if (useToutenJp) "、" else "，"
        mFullWidthSeparatorMap[","] = touten
        RomajiConverter.setSeparator(",", touten)

        // 各種フラグの更新
        mDisplayState = prefs.getBoolean("display_state", true)
        mUseJisx0201Kana = prefs.getBoolean("use_jisx0201_kana", false)
        mEnableLearning = prefs.getBoolean("enable_learning", true)
        mRegisterOnLastCandidate = prefs.getBoolean("register_on_last_candidate", true)
        mShowAnnotation = prefs.getBoolean("show_annotation", true)

        mShortcutMap = KeyShortcutManager.loadMappings(prefs)

        mZenzEngine?.reloadPreferences(prefs)

        logI("readPrefs: useKutenJp =$useKutenJp")
        logI("readPrefs: useToutenJp =$useToutenJp")
        logI("readPrefs: useJisx0201Kana =$mUseJisx0201Kana")
        logI("readPrefs: enableLearning =$mEnableLearning")
        logI("readPrefs: displayState =$mDisplayState")
    }

    /**
     * 漢字変換、Abbrev 変換、または単語登録バッファのいずれかに未確定の内容があるか判定します。
     *
     * @return SKK 独自の入力バッファに編集中の内容がある場合は true
     */
    fun isComposing(): Boolean {
        val hasRegistration = registrationStack.isNotEmpty()
        val hasConverterComposing = converter.hasComposing()
        val hasHeadword = headword.isNotEmpty()
        return hasRegistration || hasConverterComposing || hasHeadword
    }

    /**
     * システム（IME）による標準的なカーソル移動を許可すべきかを判定します。
     *
     * @return 移動可能な状態（バッファが空）なら true
     */
    fun canMoveCursor(): Boolean = !isComposing()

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
        val consumed = state.processKey(this, code)
        if (!consumed) {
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
    @JvmOverloads
    fun processShortcutKey(keyCode: Int, isShift: Boolean = false): Boolean {
        var key = keyCode
        if (isShift) {
            key = key or KeyShortcutManager.SHIFT_MASK
        } else if (KeyShortcutManager.isSystemReserved(keyCode)) {
            return false
        }
        var action = mShortcutMap?.get(key)
        if (action == null) {
            action = KeyShortcutManager.getDefaultMappings()[key]
        }
        if (action == null || action == ShortcutAction.NONE) {
            return false
        }
        if (state.processShortcutAction(this, action)) {
            updateComposingText()
            return true
        }
        if (mode.processShortcutAction(this, action)) {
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
        mService?.sendDownUpKeyEvents(keyCode)
    }

    /**
     * Shift+Enter キーイベントをエディタに送信します（チャットアプリ等での送信なし改行用）。
     */
    fun sendShiftEnter() {
        val ic = mService?.currentInputConnection ?: return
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

    fun processRomajiExtension(text: String, isUpper: Boolean): Boolean {
        return state.processRomajiExtension(this, text, isUpper)
    }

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
        if (mode == SKKModeHalfLatin.INSTANCE || mode == SKKModeFullLatin.INSTANCE) {
            val committedText = if (text != null) mFullWidthSeparatorMap[text] ?: text else ""
            state.processText(this, committedText, initial, isUpper)
            return
        }

        if (text != null) {
            // 状態（State）側での特殊キー処理（q, l, /, >, . 等）を優先
            val handledByState = processRomajiExtension(text, isUpper)
            if (handledByState) {
                return
            }
        }

        // 句読点変換の適用 (Mapにない場合は元のtextをそのまま使用)
        val committedText = if (text != null) mFullWidthSeparatorMap[text] ?: text else ""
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
        changeState(SKKStateDirect.INSTANCE)
        if (mode != SKKModeFullHiragana.INSTANCE) {
            changeMode(SKKModeFullHiragana.INSTANCE, false)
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
        if (!currentState.isTransient()) {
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
        var result = false
        if (converter.reset()) {
            result = true
        }
        if (state.handleCancel(this)) {
            result = true
        }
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
        changeMode(SKKModeHalfLatin.INSTANCE, true)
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
        if (mode == SKKModeHalfLatin.INSTANCE || mode == SKKModeFullLatin.INSTANCE) {
            handleKanaKey()
        } else {
            converter.flush()
            state.finish(this)
            changeState(SKKStateDirect.INSTANCE)
            changeMode(SKKModeHalfLatin.INSTANCE, true)
            updateComposingText()
        }
    }

    /**
     * カーソル位置から行末までの文字列を削除します（Kill Line）。
     *
     * @return 処理が行われた場合は true
     */
    fun handleKillLine(): Boolean {
        val ic = mService?.currentInputConnection ?: return false
        val textAfter = ic.getTextAfterCursor(2000, 0)
        if (textAfter.isNullOrEmpty()) {
            return false
        }
        var newlineIdx = -1
        for (i in 0 until textAfter.length) {
            val c = textAfter[i]
            if (c == '\n' || c == '\r') {
                newlineIdx = i
                break
            }
        }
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
        val ic = mService?.currentInputConnection ?: return false
        val textBefore = ic.getTextBeforeCursor(2000, 0)
        if (textBefore.isNullOrEmpty()) {
            return false
        }
        var newlineIdx = -1
        for (i in textBefore.length - 1 downTo 0) {
            val c = textBefore[i]
            if (c == '\n' || c == '\r') {
                newlineIdx = i
                break
            }
        }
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
        val ic = mService?.currentInputConnection ?: return false
        val textBefore = ic.getTextBeforeCursor(200, 0)
        if (textBefore.isNullOrEmpty()) {
            return false
        }
        val s = textBefore.toString()
        var i = s.length - 1
        while (i >= 0 && Character.isWhitespace(s[i])) {
            i--
        }
        if (i < 0) {
            return ic.deleteSurroundingText(s.length, 0)
        }
        val charType = getCharType(s[i])
        while (i >= 0) {
            val c = s[i]
            if (Character.isWhitespace(c) || getCharType(c) != charType) {
                break
            }
            i--
        }
        var len = s.length - 1 - i
        if (len <= 0) {
            len = 1
        }
        return ic.deleteSurroundingText(len, 0)
    }

    private fun getCharType(c: Char): Int = when {
        Character.isWhitespace(c) -> 0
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
            val intent = Intent(ctx, SettingsActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        } catch (e: Exception) {
            Log.e("SKKEngine", "Failed to launch SettingsActivity", e)
        }
    }

    /**
     * 絵文字ピッカーを開きます。
     */
    fun openEmojiPicker() {
        (context as? InputService)?.openEmojiPicker()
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
        } else if (mService != null) {
            mService.commitText(text, newCursorPosition)
            mPostConversionOriginalText = null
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
        if (state.isTransient()) {
            changeState(SKKStateDirect.INSTANCE)
        }
        mService?.requestUIUpdate()
        updateComposingText()
    }

    /**
     * 現在選択されている補完候補を取得します。
     *
     * @return 補完候補文字列、または null
     */
    fun getCurrentSuggestion(): String? {
        if (suggestionList.isEmpty()) {
            return null
        }
        if (mCurrentSuggestionIndex < 0 || mCurrentSuggestionIndex >= suggestionList.size) {
            return null
        }
        return suggestionList[mCurrentSuggestionIndex]
    }

    /**
     * 補完リストの中から、前後の候補を選択します。
     *
     * @param isForward 次に進む（正順）なら true
     */
    fun chooseAdjacentSuggestion(isForward: Boolean) {
        if (suggestionList.isEmpty()) {
            return
        }
        var nextIndex = mCurrentSuggestionIndex
        if (isForward) {
            nextIndex++
        } else {
            nextIndex--
        }

        val listSize = suggestionList.size
        if (nextIndex > listSize - 1) {
            nextIndex = 0
        } else if (nextIndex < 0) {
            nextIndex = listSize - 1
        }

        mCurrentSuggestionIndex = nextIndex
        mService?.requestChooseCandidate(mCurrentSuggestionIndex)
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
        if (mCandidateList.isEmpty()) {
            return
        }
        var nextIndex = mCurrentCandidateIndex
        if (isForward) {
            nextIndex++
        } else {
            nextIndex--
        }

        val listSize = mCandidateList.size
        if (nextIndex > listSize - 1) {
            if (mEnableLearning && mRegisterOnLastCandidate) {
                val isAbbrevChoose = (state == SKKStateAbbrevConversion.INSTANCE)
                registerStart(isAbbrevChoose)
            } else {
                mCurrentCandidateIndex = 0
                mService?.requestChooseCandidate(mCurrentCandidateIndex)
                updateFloatingCandidates()
            }
            updateComposingText()
            return
        } else if (nextIndex < 0) {
            if (okurigana != null) {
                headword.append(okurigana)
                okurigana = null
                mOkuriConsonant = null
            }
            if (state == SKKStateHeadwordConversion.INSTANCE) {
                changeState(SKKStateHeadword.INSTANCE)
            } else {
                changeState(SKKStateAbbrev.INSTANCE)
            }
            updateSuggestions()
            updateComposingText()

            mCurrentCandidateIndex = 0
            return
        }
        mCurrentCandidateIndex = nextIndex
        mService?.requestChooseCandidate(mCurrentCandidateIndex)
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
        if (state.isConverting()) {
            pickCandidate(index)
            updateComposingText()
        } else {
            val isAbbrev = (state == SKKStateAbbrev.INSTANCE)
            val isHeadword = (state == SKKStateHeadword.INSTANCE)
            if (isAbbrev || isHeadword) {
                pickSuggestion(index)
                updateComposingText()
            }
        }
    }

    /**
     * 未確定のローマ字入力があるかどうかを判定します。
     *
     * @return 入力中なら true
     */
    fun hasComposing(): Boolean = converter.hasComposing()

    /**
     * 見出し語のカーソル位置を取得します。
     *
     * @return 0 から headword.length までのカーソル位置
     */
    fun getHeadwordCursor(): Int {
        if (!mIsCursorMovedInHeadword) {
            return headword.length
        }
        return mHeadwordCursor.coerceIn(0, headword.length)
    }

    /**
     * 見出し語のカーソル位置を設定します。
     *
     * @param cursor 新しいカーソル位置
     */
    fun setHeadwordCursor(cursor: Int) {
        mHeadwordCursor = cursor.coerceIn(0, headword.length)
        mIsCursorMovedInHeadword = true
        updateUI()
    }

    /**
     * 見出し語のカーソル位置を相対移動します。
     *
     * @param delta 移動量（正で右移動、負で左移動）
     */
    fun moveHeadwordCursor(delta: Int) {
        setHeadwordCursor(getHeadwordCursor() + delta)
    }

    /**
     * 見出し語バッファの指定したカーソル位置にテキストを挿入します。
     *
     * @param text 挿入するテキスト
     */
    fun insertHeadwordText(text: String?) {
        if (text.isNullOrEmpty()) {
            return
        }
        if (!mIsCursorMovedInHeadword) {
            headword.append(text)
            mHeadwordCursor = headword.length
        } else {
            val pos = getHeadwordCursor()
            headword.insert(pos, text)
            mHeadwordCursor = pos + text.length
        }
        updateUI()
    }

    /**
     * 見出し語バッファのカーソル直前の 1 文字を削除します（Backspace 相当）。
     *
     * @return 削除が実行された場合は true
     */
    fun deleteHeadwordCharBeforeCursor(): Boolean {
        val pos = getHeadwordCursor()
        if (pos > 0) {
            headword.delete(pos - 1, pos)
            mHeadwordCursor = pos - 1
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
        val pos = getHeadwordCursor()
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
        val pos = getHeadwordCursor()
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
        val pos = getHeadwordCursor()
        if (pos <= 0) {
            return false
        }
        val s = headword.substring(0, pos)
        var i = s.length - 1
        while (i >= 0 && Character.isWhitespace(s[i])) {
            i--
        }
        if (i < 0) {
            headword.delete(0, pos)
            mHeadwordCursor = 0
            updateUI()
            return true
        }
        val charType = getCharType(s[i])
        while (i >= 0) {
            val c = s[i]
            if (Character.isWhitespace(c) || getCharType(c) != charType) {
                break
            }
            i--
        }
        val start = i + 1
        headword.delete(start, pos)
        mHeadwordCursor = start
        updateUI()
        return true
    }

    /**
     * 見出し語バッファの先頭からカーソル位置までを削除します（Kill Line Backward 相当）。
     *
     * @return 削除が実行された場合は true
     */
    fun killHeadwordToLineStart(): Boolean {
        val pos = getHeadwordCursor()
        if (pos > 0) {
            headword.delete(0, pos)
            mHeadwordCursor = 0
            updateUI()
            return true
        }
        return false
    }

    /**
     * 見出し語バッファがクリア・再設定された際にカーソルを末尾にリセットします。
     */
    fun resetHeadwordCursor() {
        mHeadwordCursor = headword.length
        mIsCursorMovedInHeadword = false
    }

    /**
     * 後続の見出し語（mRemainingHeadword）が存在する場合、それを見出し語バッファへ戻します。
     */
    fun restoreRemainingHeadword() {
        val remaining = mRemainingHeadword
        if (remaining != null) {
            val currentHeadwordLen = headword.length
            headword.append(remaining)
            mRemainingHeadword = null
            mHeadwordCursor = currentHeadwordLen
            mIsCursorMovedInHeadword = true
        }
    }

    /**
     * 送り子音を設定します。
     *
     * @param c 送り子音
     */
    fun setOkuriConsonant(c: String?) {
        mOkuriConsonant = c
    }

    /**
     * 単語登録バッファスタックが空かどうかを判定します。
     *
     * @return 空なら true
     */
    fun isRegistrationStackEmpty(): Boolean = registrationStack.isEmpty()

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
                val header = "【辞書登録: ${regInfo.displayKey}】"
                ct.append(header)
                val headerEnd = ct.length
                ct.setSpan(BackgroundColorSpan(mColorConverting), headerStart, headerEnd, Spanned.SPAN_COMPOSING)

                val converterText = if (regInfo === registrationStack.peekFirst()) converter.getComposing() else null
                val fullEntryText = regInfo.entry.toString() + (converterText?.toString() ?: "")
                if (fullEntryText.isNotEmpty()) {
                    val bodyStart = ct.length
                    ct.append(" ")
                    ct.append(fullEntryText)
                    val bodyEnd = ct.length
                    ct.setSpan(BackgroundColorSpan(mColorComposing), bodyStart, bodyEnd, Spanned.SPAN_COMPOSING)
                }
            }
        }

        if (state.isConverting()) {
            val targetStart = ct.length
            if (mDisplayState) {
                ct.append("▼")
            }
            val stateText = state.getComposingText(this)
            if (stateText != null) {
                ct.append(stateText)
            }
            val converterText = converter.getComposing()
            ct.append(converterText)
            val targetEnd = ct.length

            ct.setSpan(BackgroundColorSpan(mColorConverting), targetStart, targetEnd, Spanned.SPAN_COMPOSING)

            val remaining = mRemainingHeadword
            if (remaining != null) {
                val remStart = ct.length
                if (mDisplayState) {
                    ct.append("▽")
                }
                ct.append(convertText(remaining))
                val remEnd = ct.length
                ct.setSpan(BackgroundColorSpan(mColorComposing), remStart, remEnd, Spanned.SPAN_COMPOSING)
            }
        } else if (state.isTransient()) {
            if (state == SKKStateHeadword.INSTANCE) {
                var cursor = getHeadwordCursor()
                val convertedHeadword = convertText(headword)
                val headwordStr = convertedHeadword.toString()
                cursor = cursor.coerceIn(0, headwordStr.length)

                val firstPart = headwordStr.substring(0, cursor)
                val secondPart = headwordStr.substring(cursor)
                val converterText = converter.getComposing()

                val isPartial = cursor < headwordStr.length

                val symStart = ct.length
                if (mDisplayState) {
                    ct.append("▽")
                }
                ct.append(firstPart)
                ct.append(converterText)
                val targetEnd = ct.length

                val nonTargetStart = ct.length
                ct.append(secondPart)
                val nonTargetEnd = ct.length

                if (isPartial) {
                    // 変換範囲変更時: 変換対象（firstPart）を変換用の背景色（mColorConverting）でハイライト
                    ct.setSpan(BackgroundColorSpan(mColorConverting), symStart, targetEnd, Spanned.SPAN_COMPOSING)
                    if (nonTargetStart < nonTargetEnd) {
                        ct.setSpan(BackgroundColorSpan(mColorComposing), nonTargetStart, nonTargetEnd, Spanned.SPAN_COMPOSING)
                    }
                } else {
                    // 通常の見出し語入力時: 全体を mColorComposing でハイライト
                    ct.setSpan(BackgroundColorSpan(mColorComposing), symStart, ct.length, Spanned.SPAN_COMPOSING)
                }
            } else {
                val bgStart = ct.length
                if (mDisplayState) {
                    ct.append("▽")
                }
                val stateText = state.getComposingText(this)
                if (stateText != null) {
                    ct.append(stateText)
                }
                val converterText = converter.getComposing()
                ct.append(converterText)
                val bgEnd = ct.length
                ct.setSpan(BackgroundColorSpan(mColorComposing), bgStart, bgEnd, Spanned.SPAN_COMPOSING)
            }
        } else {
            val converterText = converter.getComposing()
            if (converterText != null && converterText.isNotEmpty()) {
                val bgStart = ct.length
                ct.append(converterText)
                val bgEnd = ct.length
                ct.setSpan(BackgroundColorSpan(mColorComposing), bgStart, bgEnd, Spanned.SPAN_COMPOSING)
            }
        }

        val totalLen = ct.length
        if (totalLen != 0) {
            val underline = UnderlineSpan()
            ct.setSpan(underline, 0, totalLen, Spanned.SPAN_COMPOSING)
        }

        if (mService != null) {
            mService.setComposingText(ct, 1)
            updateFloatingCandidates()
        }
    }

    /**
     * 漢字変換の辞書検索（見出し語検索）を開始します。
     *
     * 候補が見つからない場合、設定（[mEnableLearning]）が有効であれば
     * 直ちに単語登録モードへ移行します。
     */
    fun registrationConversionStart(): Boolean {
        val regInfo = registrationStack.peekFirst() ?: return false
        val query = regInfo.key
        var list = if (mDictionary != null) {
            ArrayList(mDictionary.findCandidates(query, regInfo.okurigana))
        } else {
            ArrayList()
        }
        if (list.isEmpty()) {
            list.add(createDynamicCand(query))
        } else {
            val seen = HashSet<String>()
            val merged = ArrayList<Candidate>()
            for (c in list) {
                if (seen.add(getCandidateDisplayKey(c))) {
                    merged.add(c)
                }
            }
            list = merged
        }
        changeState(SKKStateHeadwordConversion.INSTANCE)
        mCandidateList = list
        mCurrentCandidateIndex = 0
        updateCandidates()
        return true
    }

    fun conversionStart() {
        if (mIsCursorMovedInHeadword) {
            val pos = getHeadwordCursor()
            val len = headword.length
            if (pos in 1 until len) {
                val targetHeadword = headword.substring(0, pos)
                val remaining = headword.substring(pos)
                headword.setLength(0)
                headword.append(targetHeadword)
                mRemainingHeadword = remaining
                resetHeadwordCursor()
            } else {
                mRemainingHeadword = null
            }
        } else {
            mRemainingHeadword = null
        }

        val success = conversionStartInternal(abbrev = false, lastCandidate = false)
        if (!success) {
            if (mEnableLearning) {
                registerStart(false)
            } else {
                // 学習無効時は登録に移行せず、そのまま確定
                val sb = StringBuilder(headword)
                if (okurigana != null) {
                    sb.append(okurigana)
                } else if (mOkuriConsonant != null) {
                    sb.append(mOkuriConsonant)
                }
                commitTextSKK(mode.convertText(sb), 1)
                reset()
                changeState(SKKStateDirect.INSTANCE)
            }
        }
    }

    /**
     * Abbrev モードでの辞書検索を開始します。
     */
    fun abbrevConversionStart() {
        val success = conversionStartInternal(abbrev = true, lastCandidate = false)
        if (!success) {
            if (mEnableLearning) {
                registerStart(true)
            } else {
                // Abbrev の場合もそのまま確定
                commitTextSKK(mode.convertText(headword), 1)
                reset()
                changeState(SKKStateDirect.INSTANCE)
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
        var query = headword.toString()
        if (mOkuriConsonant != null) {
            query += mOkuriConsonant
        }

        val dictList = if (mDictionary != null) {
            ArrayList(mDictionary.findCandidates(query, okurigana))
        } else {
            ArrayList()
        }
        val dynamicList = getDynamicCandidates(query)

        val seen = HashSet<String>()
        val merged = ArrayList<Candidate>()

        for (c in dictList) {
            if (seen.add(getCandidateDisplayKey(c))) {
                merged.add(c)
            }
        }

        if (dynamicList.isNotEmpty()) {
            for (c in dynamicList) {
                if (seen.add(getCandidateDisplayKey(c))) {
                    merged.add(c)
                }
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
            for (c in merged) {
                c.setDynamic(true)
            }
        }

        if (abbrev) {
            changeState(SKKStateAbbrevConversion.INSTANCE)
            val cap = getCapitalization(query)
            if (cap != Capitalization.LOWER) {
                for (c in merged) {
                    c.candidate = applyCapitalization(c.candidate, cap) ?: c.candidate
                }
            }
        } else {
            changeState(SKKStateHeadwordConversion.INSTANCE)
        }
        mCandidateList = merged
        val listSize = merged.size
        mCurrentCandidateIndex = if (lastCandidate) listSize - 1 else 0
        updateCandidates()
        if (mCurrentCandidateIndex != 0) {
            mService?.requestChooseCandidate(mCurrentCandidateIndex)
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
        val info = mLastConversion ?: return false

        val candidate = info.candidate
        if (mService?.prepareReConversion(candidate) == true) {
            mDictionary?.rollback()

            headword.setLength(0)
            headword.append(info.headword)
            okurigana = info.okurigana
            mOkuriConsonant = info.okuriConsonant
            mCandidateList = info.list
            mCurrentCandidateIndex = info.index
            mode = info.mode
            updateCandidates()

            if (info.abbrev) {
                changeState(SKKStateAbbrevConversion.INSTANCE)
            } else {
                changeState(SKKStateHeadwordConversion.INSTANCE)
            }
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
        val ic = mService?.currentInputConnection ?: return false

        // カーソル直前の文字列を取得（最大100文字）
        val textBefore = ic.getTextBeforeCursor(100, 0)
        if (textBefore.isNullOrEmpty()) {
            return false
        }

        // 末尾から連続するひらがなを抽出
        val hiraganaRev = StringBuilder()
        for (i in textBefore.length - 1 downTo 0) {
            val c = textBefore[i]
            if (c in '\u3041'..'\u309F') {
                hiraganaRev.append(c)
            } else {
                break
            }
        }

        if (hiraganaRev.isEmpty()) {
            return false
        }

        val fullHiragana = hiraganaRev.reverse().toString()
        val isZenzActive = mZenzEngine?.isEnabled == true

        if (isZenzActive) {
            // Zenz AI (後から変換): SKK候補は使わず、Zenzエンジン候補のみを使用
            val targetHeadword = fullHiragana
            val leftContext = if (textBefore.length > targetHeadword.length) {
                textBefore.subSequence(0, textBefore.length - targetHeadword.length).toString()
            } else {
                ""
            }

            ic.deleteSurroundingText(targetHeadword.length, 0)

            mPostConversionOriginalText = targetHeadword
            mPostConversionIsAfterCursor = false

            headword.setLength(0)
            headword.append(targetHeadword)
            okurigana = null
            mOkuriConsonant = null

            changeState(SKKStatePostConversion.INSTANCE)
            mCandidateList = ArrayList()
            mCurrentCandidateIndex = 0
            updateCandidates()

            startZenzConversion(targetHeadword, leftContext)
            updateComposingText()
            return true
        } else {
            // Zenz非使用時: SKK辞書から最長一致を検索
            var targetHeadword: String? = null
            for (start in 0 until fullHiragana.length) {
                val sub = fullHiragana.substring(start)
                val res = mDictionary?.findCandidates(sub, null)
                if (!res.isNullOrEmpty()) {
                    targetHeadword = sub
                    break
                }
            }
            if (targetHeadword == null) {
                targetHeadword = fullHiragana
            }

            ic.deleteSurroundingText(targetHeadword.length, 0)

            mPostConversionOriginalText = targetHeadword
            mPostConversionIsAfterCursor = false

            headword.setLength(0)
            headword.append(targetHeadword)
            okurigana = null
            mOkuriConsonant = null

            val success = conversionStartInternal(abbrev = false, lastCandidate = false)
            if (success) {
                changeState(SKKStatePostConversion.INSTANCE)
            } else {
                restorePostConversion()
                reset()
                changeState(SKKStateDirect.INSTANCE)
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
        val ic = mService?.currentInputConnection ?: return false

        // カーソル直後の文字列を取得（最大100文字）
        val textAfter = ic.getTextAfterCursor(100, 0)
        if (textAfter.isNullOrEmpty()) {
            return false
        }

        // 先頭から連続するひらがなを抽出
        val hiraganaBuf = StringBuilder()
        for (i in 0 until textAfter.length) {
            val c = textAfter[i]
            if (c in '\u3041'..'\u309F') {
                hiraganaBuf.append(c)
            } else {
                break
            }
        }

        if (hiraganaBuf.isEmpty()) {
            return false
        }

        val fullHiragana = hiraganaBuf.toString()
        val isZenzActive = mZenzEngine?.isEnabled == true

        if (isZenzActive) {
            // Zenz AI (後から変換): SKK候補は使わず、Zenzエンジン候補のみを使用
            val targetHeadword = fullHiragana
            val leftContext = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""

            ic.deleteSurroundingText(0, targetHeadword.length)

            mPostConversionOriginalText = targetHeadword
            mPostConversionIsAfterCursor = true

            headword.setLength(0)
            headword.append(targetHeadword)
            okurigana = null
            mOkuriConsonant = null

            changeState(SKKStatePostConversion.INSTANCE)
            mCandidateList = ArrayList()
            mCurrentCandidateIndex = 0
            updateCandidates()

            startZenzConversion(targetHeadword, leftContext)
            updateComposingText()
            return true
        } else {
            // Zenz非使用時: SKK辞書から最長一致を検索
            var targetHeadword: String? = null
            for (len in fullHiragana.length downTo 1) {
                val sub = fullHiragana.substring(0, len)
                val res = mDictionary?.findCandidates(sub, null)
                if (!res.isNullOrEmpty()) {
                    targetHeadword = sub
                    break
                }
            }
            if (targetHeadword == null) {
                targetHeadword = fullHiragana
            }

            ic.deleteSurroundingText(0, targetHeadword.length)

            mPostConversionOriginalText = targetHeadword
            mPostConversionIsAfterCursor = true

            headword.setLength(0)
            headword.append(targetHeadword)
            okurigana = null
            mOkuriConsonant = null

            val success = conversionStartInternal(abbrev = false, lastCandidate = false)
            if (success) {
                changeState(SKKStatePostConversion.INSTANCE)
            } else {
                restorePostConversion()
                reset()
                changeState(SKKStateDirect.INSTANCE)
            }

            updateComposingText()
            return true
        }
    }

    /**
     * Zenz AI かな漢字変換エンジンに非同期リクエストを送信し、結果を候補リストに逐次反映します。
     */
    private fun startZenzConversion(reading: String, leftContext: String) {
        val zenz = mZenzEngine
        if (zenz == null || !zenz.isEnabled) {
            return
        }

        zenz.convertAsync(reading, leftContext, object : ZenzListener {
            override fun onCandidateAvailable(candidate: ZenzCandidate) {
                val skkCand = Candidate(candidate.reading, candidate.surface, "Zenz AI")
                mMainHandler.post { addZenzCandidate(skkCand) }
            }

            override fun onConversionComplete() {
                mMainHandler.post { updateCandidates() }
            }
        })
    }

    /**
     * Zenz AI から生成された変換候補を1つずつ安全に候補リスト末尾へ追加し、リアルタイムに画面更新します。
     */
    @Synchronized
    private fun addZenzCandidate(candidate: Candidate) {
        val key = getCandidateDisplayKey(candidate)
        for (c in mCandidateList) {
            if (getCandidateDisplayKey(c) == key) {
                return
            }
        }

        mCandidateList.add(candidate)
        updateCandidates()
    }

    /**
     * 現在選択中の候補インデックスを取得します。
     *
     * @return 選択インデックス
     */
    fun getCurrentCandidateIndex(): Int {
        return when {
            state.isConverting() && mCandidateList.isNotEmpty() -> mCurrentCandidateIndex
            suggestionList.isNotEmpty() -> mCurrentSuggestionIndex
            else -> 0
        }
    }

    /**
     * 候補選択インデックスを直接指定し、UIおよび Composing Text を更新します。
     *
     * @param index 設定する新しいインデックス
     */
    fun setCandidateIndex(index: Int) {
        if (state.isConverting() && mCandidateList.isNotEmpty()) {
            if (index in 0 until mCandidateList.size) {
                mCurrentCandidateIndex = index
                mService?.requestChooseCandidate(mCurrentCandidateIndex)
                updateFloatingCandidates()
                updateComposingText()
            }
        } else if (suggestionList.isNotEmpty()) {
            if (index in 0 until suggestionList.size) {
                mCurrentSuggestionIndex = index
                mService?.requestChooseCandidate(mCurrentSuggestionIndex)
                updateFloatingCandidates()
                updateComposingText()
            }
        }
    }

    /**
     * 2次元（上下左右）方向へ候補選択インデックスを移動します。
     * DPAD または Ctrl+P,N,F,B 時に呼び出されます。
     *
     * @param dRow 行方向の移動量 (-1 = 上, +1 = 下)
     * @param dCol 列方向の移動量 (-1 = 左, +1 = 右)
     */
    fun chooseCandidate2D(dRow: Int, dCol: Int) {
        if (mCandidateList.isEmpty() && suggestionList.isEmpty()) {
            return
        }

        if (mService != null && mService.isFloatingCandidateEnabled()) {
            mService.navigateCandidateFlexbox2D(dRow, dCol)
        } else {
            if (dCol != 0 || dRow != 0) {
                chooseAdjacentCandidate(dCol > 0 || dRow > 0)
            }
        }
    }

    private fun getCandidateDisplayKey(c: Candidate): String {
        val annotation = c.annotation
        return if (mShowAnnotation && !annotation.isNullOrEmpty()) {
            "${c.candidate};$annotation"
        } else {
            c.candidate
        }
    }

    private fun getAllCandidateItems(list: List<Candidate>): List<String> {
        val items = ArrayList<String>()
        val seen = HashSet<String>()
        for (c in list) {
            val item = getCandidateDisplayKey(c)
            if (seen.add(item)) {
                items.add(item)
            }
        }
        return items
    }

    private fun getAllSuggestionItems(list: List<String>): List<String> = ArrayList(list)

    /**
     * FlexboxLayout（チップ折り返し）ポップアップ用表示を更新します。
     * すべての候補を一括配置し、スムーズにスクロール追従させます。
     */
    fun updateFloatingCandidates() {
        val service = mService ?: return

        if (!service.isFloatingCandidateEnabled()) {
            service.hideFloatingCandidates()
            service.hideRegistrationPopup()
            return
        }

        val regInfo = registrationStack.peekFirst()

        if (regInfo != null) {
            // 単語登録セッション中
            if (state.isConverting() && mCandidateList.isNotEmpty()) {
                val items = getAllCandidateItems(mCandidateList)
                service.showCandidateFlexboxPopup(null, items, mCurrentCandidateIndex)
            } else if (suggestionList.isNotEmpty()) {
                val items = getAllSuggestionItems(suggestionList)
                service.showCandidateFlexboxPopup(null, items, mCurrentSuggestionIndex)
            } else {
                service.hideRegistrationPopup()
            }
        } else {
            // 通常時
            if (state.isConverting() && mCandidateList.isNotEmpty()) {
                val items = getAllCandidateItems(mCandidateList)
                service.showCandidateFlexboxPopup(null, items, mCurrentCandidateIndex)
            } else if (suggestionList.isNotEmpty()) {
                val items = getAllSuggestionItems(suggestionList)
                service.showCandidateFlexboxPopup(null, items, mCurrentSuggestionIndex)
            } else {
                service.hideFloatingCandidates()
            }
        }
    }

    /**
     * 現在の候補リストを整形し、UI 側（InputService）へ送ります。
     */
    private fun updateCandidates() {
        if (mService != null) {
            mService.setCandidateObjects(mCandidateList)
            updateFloatingCandidates()
        }
    }

    /**
     * 入力途中の見出し語に基づき、動的補完（Suggestion）リストを更新します。
     */
    fun updateSuggestions() {
        if (headword.isEmpty()) {
            suggestionList = emptyList()
            mService?.hideCandidatesView()
            mService?.hideFloatingCandidates()
            return
        }

        var query = headword.toString()
        if (mOkuriConsonant != null) {
            query += mOkuriConsonant
        }

        val list = mDictionary?.findSuggestions(query) ?: emptyList()
        if (list.isNotEmpty()) {
            suggestionList = list
            mCurrentSuggestionIndex = 0
            // 漢字候補をクリアして補完リストを表示
            if (mService != null) {
                mService.setCandidateObjects(null)
                mService.setCandidates(list)
                updateFloatingCandidates()
            }
        } else {
            suggestionList = emptyList()
            mService?.hideCandidatesView()
            mService?.hideFloatingCandidates()
        }
    }

    /**
     * 日付の動的候補リストを生成します。
     */
    private fun generateDateCandidates(cal: Calendar): List<Candidate> {
        val list = ArrayList<Candidate>()
        val date = cal.time
        list.add(createDynamicCand(SimpleDateFormat("yyyy年M月d日", Locale.JAPANESE).format(date)))
        list.add(createDynamicCand(SimpleDateFormat("yyyy年M月d日(E)", Locale.JAPANESE).format(date)))
        list.add(createDynamicCand(SimpleDateFormat("yyyy/MM/dd", Locale.JAPANESE).format(date)))
        list.add(createDynamicCand(SimpleDateFormat("yyyy-MM-dd", Locale.JAPANESE).format(date)))
        list.add(createDynamicCand(SimpleDateFormat("yyyy.M.d", Locale.JAPANESE).format(date)))
        list.add(createDynamicCand(SimpleDateFormat("M月d日", Locale.JAPANESE).format(date)))

        try {
            val jaJpLocale = Locale("ja", "JP", "JP")
            list.add(createDynamicCand(SimpleDateFormat("Gy年M月d日", jaJpLocale).format(date)))
            list.add(createDynamicCand(SimpleDateFormat("Gy年M月d日(E)", jaJpLocale).format(date)))
            list.add(createDynamicCand(SimpleDateFormat("GGGGGy.M.d", jaJpLocale).format(date)))
        } catch (_: Exception) {
        }
        return list
    }

    /**
     * 時刻の動的候補リストを生成します。
     */
    private fun generateTimeCandidates(cal: Calendar): List<Candidate> {
        val list = ArrayList<Candidate>()
        val date = cal.time
        list.add(createDynamicCand(SimpleDateFormat("H:mm", Locale.JAPANESE).format(date)))
        list.add(createDynamicCand(SimpleDateFormat("HH:mm:ss", Locale.JAPANESE).format(date)))
        list.add(createDynamicCand(SimpleDateFormat("H時m分", Locale.JAPANESE).format(date)))
        list.add(createDynamicCand(SimpleDateFormat("H時m分s秒", Locale.JAPANESE).format(date)))
        list.add(createDynamicCand(SimpleDateFormat("a h時m分", Locale.JAPANESE).format(date)))
        list.add(createDynamicCand(SimpleDateFormat("a h:mm", Locale.JAPANESE).format(date)))
        list.add(createDynamicCand(SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.JAPANESE).format(date)))
        return list
    }

    /**
     * キーワード（"today", "date", "now", "time" 等）に対応する動的候補を取得します。
     *
     * @param key キーワード
     * @return 動的候補のリスト（該当なしの場合は空リスト）
     */
    fun getDynamicCandidates(key: String?): List<Candidate> {
        if (key == null) return emptyList()

        val list = ArrayList<Candidate>()
        val now = Calendar.getInstance()

        when {
            key.equals("today", ignoreCase = true) || key.equals("date", ignoreCase = true) -> {
                list.addAll(generateDateCandidates(now))
            }
            key.equals("tomorrow", ignoreCase = true) || key.equals("tdate", ignoreCase = true) -> {
                val cal = now.clone() as Calendar
                cal.add(Calendar.DAY_OF_MONTH, 1)
                list.addAll(generateDateCandidates(cal))
            }
            key.equals("yesterday", ignoreCase = true) || key.equals("ydate", ignoreCase = true) -> {
                val cal = now.clone() as Calendar
                cal.add(Calendar.DAY_OF_MONTH, -1)
                list.addAll(generateDateCandidates(cal))
            }
            key.equals("now", ignoreCase = true) || key.equals("time", ignoreCase = true) -> {
                list.addAll(generateTimeCandidates(now))
            }
            key.equals("year", ignoreCase = true) -> {
                val date = now.time
                list.add(createDynamicCand(SimpleDateFormat("yyyy年", Locale.JAPANESE).format(date)))
                list.add(createDynamicCand(SimpleDateFormat("yyyy", Locale.JAPANESE).format(date)))
                try {
                    val jaJpLocale = Locale("ja", "JP", "JP")
                    list.add(createDynamicCand(SimpleDateFormat("Gy年", jaJpLocale).format(date)))
                } catch (_: Exception) {
                }
            }
            key.equals("month", ignoreCase = true) -> {
                val date = now.time
                list.add(createDynamicCand(SimpleDateFormat("M月", Locale.JAPANESE).format(date)))
                list.add(createDynamicCand(SimpleDateFormat("MM月", Locale.JAPANESE).format(date)))
            }
            key.equals("day", ignoreCase = true) -> {
                val date = now.time
                list.add(createDynamicCand(SimpleDateFormat("d日", Locale.JAPANESE).format(date)))
                list.add(createDynamicCand(SimpleDateFormat("dd日", Locale.JAPANESE).format(date)))
            }
        }

        return list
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

        val list = ArrayList(getDynamicCandidates(key))

        val isAbbrev = (state == SKKStateAbbrev.INSTANCE || state == SKKStateAbbrevConversion.INSTANCE)
        if (isAbbrev && key.isNotEmpty()) {
            val cap = getCapitalization(key)
            val headwordSelf = applyCapitalization(key, cap) ?: key
            val exists = list.any { it.candidate.equals(headwordSelf, ignoreCase = true) }
            if (!exists) {
                list.add(createDynamicCand(headwordSelf))
            }
        }

        if (list.isEmpty()) {
            return false
        }

        if (isAbbrev) {
            changeState(SKKStateAbbrevConversion.INSTANCE)
            val cap = getCapitalization(key)
            if (cap != Capitalization.LOWER) {
                for (c in list) {
                    c.candidate = applyCapitalization(c.candidate, cap) ?: c.candidate
                }
            }
        } else {
            changeState(SKKStateHeadwordConversion.INSTANCE)
        }
        mCandidateList = list
        mCurrentCandidateIndex = 0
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
        return Candidate(text, text, null, null, false).setDynamic(true)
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
        val convertedKey = mode.convertText(headword)
        val displayKey = StringBuilder(convertedKey)
        val currentOkurigana = okurigana
        if (currentOkurigana != null) {
            val convertedOkr = mode.convertText(currentOkurigana)
            displayKey.append("*").append(convertedOkr)
        }

        val keyStr = headword.toString()
        val displayKeyStr = displayKey.toString()
        val regInfo = RegistrationInfo(
            keyStr,
            currentOkurigana,
            mOkuriConsonant,
            displayKeyStr,
            abbrev,
            mode
        )
        registrationStack.addFirst(regInfo)
        changeState(SKKStateDirect.INSTANCE)
    }

    /**
     * 単語登録を中断し、元の候補選択状態に戻ります。
     */
    fun cancelRegister() {
        val regInfo = registrationStack.peekFirst() ?: return
        registrationStack.removeFirst()
        if (registrationStack.isEmpty()) {
            mService?.hideRegistrationPopup()
        }
        headword.setLength(0)
        headword.append(regInfo.key)
        okurigana = regInfo.okurigana
        mOkuriConsonant = regInfo.okuriConsonant
        mode = regInfo.mode

        val success = conversionStartInternal(regInfo.abbrev, true)
        if (success) {
            return
        }

        if (okurigana != null) {
            headword.append(okurigana)
            okurigana = null
            mOkuriConsonant = null
        }
        if (regInfo.abbrev) {
            changeState(SKKStateAbbrev.INSTANCE)
        } else {
            changeState(SKKStateHeadword.INSTANCE)
        }
        updateSuggestions()
    }

    /**
     * 単語登録を完了し、現在の登録情報を辞書に保存します。
     */
    fun finishRegistration() {
        val regInfo = registrationStack.peekFirst() ?: return

        val entry = regInfo.entry.toString()
        if (entry.isNotEmpty()) {
            var key = regInfo.key
            if (regInfo.okuriConsonant != null) {
                key += regInfo.okuriConsonant
            }
            mDictionary?.addEntry(key, entry, regInfo.okurigana)
        }

        registrationStack.removeFirst()

        val parentRegInfo = registrationStack.peekFirst()
        if (parentRegInfo != null) {
            // 再帰登録時：親の単語登録バッファに完成した登録語を追加する
            if (entry.isNotEmpty()) {
                parentRegInfo.entry.append(entry)
            }
        } else {
            // 最外枠の単語登録完了時：確定した登録語をエディタにコミットする
            mService?.hideRegistrationPopup()
            if (entry.isNotEmpty()) {
                commitTextSKK(entry, 1)
            }
        }

        // 登録開始時のモードを復元する
        mode = regInfo.mode
        updateUI()
    }

    /**
     * 現在選択中の候補文字列（送り込み）を取得します。
     *
     * @return 確定用文字列
     */
    fun getCurrentCandidate(): String {
        if (mCandidateList.isEmpty()) {
            return headword.toString()
        }
        val c = mCandidateList[mCurrentCandidateIndex]
        val candidate = c.candidate
        val currentOkurigana = okurigana
        return if (currentOkurigana != null) {
            candidate + currentOkurigana
        } else {
            candidate
        }
    }

    /**
     * 現在選択されている変換候補を確定します。
     */
    fun pickCurrentCandidate() {
        pickCandidate(mCurrentCandidateIndex)
    }

    /**
     * 現在選択されている変換候補をカタカナ（全角または半角）に変換して確定します。
     *
     * @param halfWidth 半角カタカナへ変換する場合は true、全角カタカナの場合は false
     */
    fun pickCurrentCandidateAsKatakana(halfWidth: Boolean) {
        if (!state.isConverting() || mCurrentCandidateIndex < 0 || mCurrentCandidateIndex >= mCandidateList.size) {
            return
        }

        val c = mCandidateList[mCurrentCandidateIndex]
        var candidateStr = c.candidate
        if (okurigana != null) {
            candidateStr += okurigana
        }
        val converted = if (halfWidth) {
            RomajiConverter.toHalfKatakana(candidateStr)
        } else {
            RomajiConverter.toWideKatakana(candidateStr)
        }
        commitTextSKK(converted, 1)
        mPostConversionOriginalText = null
        val remaining = mRemainingHeadword
        if (remaining != null) {
            mRemainingHeadword = null
            headword.setLength(0)
            headword.append(remaining)
            okurigana = null
            mOkuriConsonant = null
            resetHeadwordCursor()
            changeState(SKKStateHeadword.INSTANCE)
        } else {
            changeState(SKKStateDirect.INSTANCE)
        }
    }

    /**
     * 指定されたインデックスの候補を確定し、学習情報を反映させます。
     *
     * @param index 候補のインデックス
     */
    fun pickCandidate(index: Int) {
        if (!state.isConverting()) {
            return
        }
        if (index < 0 || index >= mCandidateList.size) {
            if (mCandidateList.isEmpty()) {
                reset()
                changeState(SKKStateDirect.INSTANCE)
            }
            return
        }

        val c = mCandidateList[index]
        var candidateStr = c.candidate
        if (okurigana != null) {
            candidateStr += okurigana
        }
        val finalCandidate = mode.convertText(candidateStr)
        commitTextSKK(finalCandidate, 1)
        mPostConversionOriginalText = null

        var key = headword.toString()
        if (mOkuriConsonant != null) {
            key += mOkuriConsonant
        }

        // 動的に生成された候補（学習不要な候補）は辞書登録（学習）をスキップする
        if (mEnableLearning && !c.isDynamic && c.rawCandidate != null) {
            logI("Learning: key=$key, cand=${c.rawCandidate}")
            mDictionary?.addEntry(key, c.rawCandidate, okurigana)
        } else {
            logI("Skip learning: enable=$mEnableLearning, dynamic=${c.isDynamic}, raw=${c.rawCandidate != null}")
        }

        if (registrationStack.isEmpty()) {
            val isAbbrevChoose = (state == SKKStateAbbrevConversion.INSTANCE)
            mLastConversion = ConversionInfo(
                finalCandidate.toString(),
                mCandidateList,
                index,
                headword.toString(),
                okurigana,
                mOkuriConsonant,
                isAbbrevChoose,
                mode
            )
        }

        val remaining = mRemainingHeadword
        if (remaining != null) {
            mRemainingHeadword = null
            headword.setLength(0)
            headword.append(remaining)
            okurigana = null
            mOkuriConsonant = null
            resetHeadwordCursor()
            changeState(SKKStateHeadword.INSTANCE)
        } else {
            changeState(SKKStateDirect.INSTANCE)
        }
    }

    /**
     * 現在選択されている変換候補をユーザー辞書から削除し、候補リストを更新します。
     */
    fun purgeCurrentCandidate() {
        if (mCandidateList.isEmpty()) {
            return
        }

        val c = mCandidateList[mCurrentCandidateIndex]

        // ユーザー辞書由来でない場合は削除しない
        if (!c.isUserDict) {
            return
        }

        var key = headword.toString()
        if (mOkuriConsonant != null) {
            key += mOkuriConsonant
        }

        // 辞書から削除
        mDictionary?.removeEntry(key, c.rawCandidate, okurigana)

        // リストから削除して UI を更新
        mCandidateList.removeAt(mCurrentCandidateIndex)

        if (mCandidateList.isEmpty()) {
            // 全ての候補がなくなったら変換キャンセル扱い
            if (okurigana != null) {
                headword.append(okurigana)
                okurigana = null
                mOkuriConsonant = null
            }
            if (state == SKKStateHeadwordConversion.INSTANCE) {
                changeState(SKKStateHeadword.INSTANCE)
            } else {
                changeState(SKKStateAbbrev.INSTANCE)
            }
            updateSuggestions()
        } else {
            // インデックスを調整して再表示
            if (mCurrentCandidateIndex >= mCandidateList.size) {
                mCurrentCandidateIndex = mCandidateList.size - 1
            }
            updateCandidates()
            mService?.requestChooseCandidate(mCurrentCandidateIndex)
            updateFloatingCandidates()
        }
        updateComposingText()
    }

    /**
     * 現在選択中の補完候補（Suggestion）を確定し、変換中状態へ移行します。
     */
    fun pickCurrentSuggestion() {
        pickSuggestion(mCurrentSuggestionIndex)
    }

    /**
     * 指定されたインデックスの補完候補を確定します。
     *
     * @param index 補完リスト内のインデックス
     */
    fun pickSuggestion(index: Int) {
        if (index < 0 || index >= suggestionList.size) {
            return
        }
        val s = suggestionList[index]

        headword.setLength(0)
        headword.append(s)
        if (state == SKKStateAbbrev.INSTANCE) {
            abbrevConversionStart()
        } else if (state == SKKStateHeadword.INSTANCE) {
            val lastIndex = s.length - 1
            val lastCode = s.codePointAt(lastIndex)
            if (RomajiConverter.isAlphabet(lastCode)) {
                headword.deleteCharAt(lastIndex)
                val upperCode = Character.toUpperCase(lastCode)
                processKey(upperCode)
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
        mPostConversionOriginalText = null
        clearBuffers()
        registrationStack.clear()
        mService?.hideRegistrationPopup()
    }

    /**
     * 入力バッファや変換候補などの一時的な状態をクリアします。
     * 単語登録スタック（registrationStack）は維持されます。
     */
    fun clearBuffers() {
        converter.reset()
        headword.setLength(0)
        resetHeadwordCursor()
        mRemainingHeadword = null
        okurigana = null
        mOkuriConsonant = null
        clearCandidates()
    }

    /**
     * 漢字変換候補および補完候補のリストをクリアし、候補一覧ビューを非表示にします。
     * 状態遷移時や、入力をキャンセルしてクリーンアップが必要な際に呼び出されます。
     */
    fun clearCandidates() {
        mCandidateList = mutableListOf()
        suggestionList = emptyList()
        mCurrentCandidateIndex = 0
        mCurrentSuggestionIndex = 0
        mService?.hideCandidatesView()
        mService?.hideFloatingCandidates()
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
            changeState(SKKStateDirect.INSTANCE)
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
    @JvmOverloads
    fun changeState(state: SKKState, finish: Boolean = false) {
        if (finish) {
            this.state.finish(this)
        }
        if (state == SKKStateDirect.INSTANCE && this.state != SKKStateDirect.INSTANCE) {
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
    fun useJisx0201Kana(): Boolean = mUseJisx0201Kana

    /**
     * アイコンやツールチップなどのUI表示を更新します。
     */
    private fun updateUI() {
        mService?.requestUIUpdate()
    }

    /**
     * 現在の状態またはモードに応じたアイコンの種類を取得します。
     *
     * @return アイコンの種類
     */
    fun getCurrentIcon(): SKKIcon {
        var icon = state.getIcon()
        if (icon == SKKIcon.NONE) {
            icon = mode.getIcon()
        }
        return icon
    }

    /**
     * 現在の状態またはモードに応じたツールチップテキストを取得します。
     *
     * @return ツールチップテキスト
     */
    fun getCurrentTooltip(): String? {
        return state.getText() ?: mode.getText()
    }

    /**
     * 単語登録の際に必要な一時情報を保持する内部構造体クラスです。
     */
    class RegistrationInfo(
        /** 登録対象の見出し語（辞書キー）。 */
        @JvmField var key: String,
        /** 登録対象の送り仮名。 */
        @JvmField var okurigana: String?,
        /** 登録対象の送り子音（辞書検索用）。 */
        @JvmField var okuriConsonant: String?,
        /** 登録中の画面に表示されるプロンプト用の見出し語（例: "かな*s"）。 */
        @JvmField var displayKey: String,
        /** Abbrev 変換からの登録かどうか。 */
        @JvmField var abbrev: Boolean,
        /** 登録開始時点での入力モード（セッション終了時に復元するため）。 */
        @JvmField var mode: SKKMode
    ) {
        /** ユーザーが入力した登録単語本体（バリュー）。 */
        @JvmField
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
        @JvmStatic
        fun getCapitalization(headword: String?): Capitalization {
            if (headword.isNullOrEmpty()) {
                return Capitalization.LOWER
            }
            var hasUpper = false
            var hasLower = false
            for (i in headword.indices) {
                val c = headword[i]
                if (Character.isUpperCase(c)) {
                    hasUpper = true
                } else if (Character.isLowerCase(c)) {
                    hasLower = true
                }
            }
            if (hasUpper && !hasLower) {
                return Capitalization.UPPER
            }
            if (Character.isUpperCase(headword[0])) {
                return Capitalization.TITLE
            }
            return Capitalization.LOWER
        }

        /**
         * 指定されたスタイルに従って候補文字列の大文字・小文字を自動変換します。
         *
         * @param text 変換対象の文字列
         * @param cap  大文字スタイル
         * @return 変換後の文字列
         */
        @JvmStatic
        fun applyCapitalization(text: String?, cap: Capitalization): String? {
            if (text.isNullOrEmpty() || cap == Capitalization.LOWER) {
                return text
            }
            if (cap == Capitalization.UPPER) {
                return text.uppercase(Locale.ENGLISH)
            }
            if (cap == Capitalization.TITLE) {
                if (Character.isLowerCase(text[0])) {
                    return Character.toUpperCase(text[0]) + text.substring(1)
                }
            }
            return text
        }
    }
}
