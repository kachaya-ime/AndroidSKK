package io.github.kachaya.skk

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.ViewFlipper
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.preference.PreferenceManager
import io.github.kachaya.skk.engine.Candidate
import io.github.kachaya.skk.engine.Dictionary
import io.github.kachaya.skk.engine.SKKEngine
import io.github.kachaya.skk.engine.SKKIcon
import io.github.kachaya.skk.engine.SKKModeFullHiragana
import io.github.kachaya.skk.keyboard.PhysicalKeyBinding
import io.github.kachaya.skk.pref.PrefKeys
import kotlin.math.max
import kotlin.math.min

/**
 * SKK 入力メソッドのメインサービス実装です。
 *
 * Android の [InputMethodService] を継承し、システムからの入力イベント処理、
 * エディタの状態監視、変換エンジンの制御、および UI の表示管理を統括します。
 * [SharedPreferences.OnSharedPreferenceChangeListener] を実装し、設定変更をリアルタイムに反映します。
 */
class InputService : InputMethodService(), SharedPreferences.OnSharedPreferenceChangeListener {

    /** ツールチップ消去用のタイマー制御ハンドラ。 */
    private val mHideHandler = Handler(Looper.getMainLooper())

    /** システムに転送中の Ctrl キーコードセット。 */
    private val mForwardedCtrlKeys = HashSet<Int>()

    /** 変換エンジン。状態遷移やローマ字かな変換のメインロジックを保持します。 */
    private var mEngine: SKKEngine? = null

    /** 辞書管理マネージャ。システム辞書およびユーザー辞書へのアクセスを提供します。 */
    private var mDictionary: Dictionary? = null

    /** ソフトウェアキーボードおよび変換候補を表示するビュー。 */
    private var mInputView: InputView? = null

    /** 共有設定の参照。リスナーがガベージコレクションされないよう強参照で保持します。 */
    private var mPrefs: SharedPreferences? = null

    // 設定項目
    /** URI 入力などの特定のフィールドで自動的に英字モードに切り替える設定。 */
    private var mAutoAsciiMode = false

    /** SandS (Space and Shift) 機能を有効にする設定。 */
    private var mSandS = false
    private var mKeyToggleEnJp: PhysicalKeyBinding? = null
    private var mKeyJapaneseMode: PhysicalKeyBinding? = null
    private var mKeyEnglishMode: PhysicalKeyBinding? = null

    /** モード切替時にカーソル付近にツールチップを表示する時間（ミリ秒）。0 の場合は非表示。 */
    private var mTooltipDuration = 1000

    /** ツールチップ表示位置（"top" または "bottom"）。 */
    private var mTooltipPosition = "top"

    /** 起動時の入力モード（"japanese" または "english"）。 */
    private var mStartupMode = "japanese"

    /** 現在のエディタが TYPE_NULL（入力を受け付けない）かどうか。 */
    private var mIsInputTypeNull = false

    /** カーソルが画面上で不可視状態かどうか（位置計算に使用）。 */
    private var mIsCursorInvisible = false

    /** ステータスバーにモードアイコンを表示するかどうか。 */
    private var mShowStatusBarIcon = true

    /**
     * onKeyDown() で Enter キーを消費したかどうかのフラグ。
     * システムへのイベント波及を制御するために使用します。
     */
    private var isEnterUsed = false

    /** SandS 用：現在スペースキーが物理的に押下されているかどうか。 */
    private var mSpacePressed = false

    /** SandS 用：スペースキーが他の文字入力と組み合わせて（Shiftとして）使用されたかどうか。 */
    private var mSandSUsed = false

    /** 現在 InputConnection 経由で Composing Text（未確定文字列）を設定中かどうか。 */
    private var mHasComposingText = false

    /** スクリーン座標系でのキャレットの X 座標。 */
    private var mCursorHorizontal = 0f

    /** スクリーン座標系でのキャレットの上端 Y 座標。 */
    private var mCursorTop = 0f

    /** スクリーン座標系でのキャレットの下端 Y 座標。 */
    private var mCursorBottom = 0f

    /** UI（ツールチップ）の更新リクエストがあるかどうか。 */
    private var mNeedsTooltipUpdate = false

    /** 単語登録セッション中かどうか。 */
    private var mIsRegistering = false

    /** ツールチップ表示用のポップアップ。 */
    private var mTooltipPopup: PopupWindow? = null

    /** ストローク入力ヘルプ表示用のポップアップ。 */
    private var mHelpPopup: PopupWindow? = null

    /** ツールチップを閉じる実行タスク。 */
    private val mHideRunnable = Runnable {
        if (!mIsRegistering && mTooltipPopup != null) {
            try {
                mTooltipPopup?.dismiss()
            } catch (_: Exception) {
            }
        }
    }

    /** ウィンドウ表示時のツールチップ表示遅延用タスク。 */
    private val mShowTooltipRunnable = Runnable { requestUIUpdate() }

    /**
     * デバッグビルド時のみログを出力する内部ユーティリティです。
     *
     * @param msg ログメッセージ
     */
    private fun logI(msg: String) {
        if (BuildConfig.DEBUG) {
            Log.i(javaClass.simpleName, msg)
        }
    }

    private fun logW(msg: String) {
        if (BuildConfig.DEBUG) {
            Log.w(javaClass.simpleName, msg)
        }
    }

    /**
     * システムの設定（画面の向きやダークモード状態等）が変更されたときに呼び出されます。
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        mEngine?.let {
            it.updateColors()
            requestUIUpdate()
        }
        mInputView = null
        setInputView(onCreateInputView())
        mTooltipPopup?.let { popup ->
            if (popup.isShowing) {
                try {
                    popup.dismiss()
                } catch (_: Exception) {
                }
                mTooltipPopup = null
            }
        }
    }

    /**
     * サービスの生成時に呼び出されます。
     * 初期設定の適用、変換エンジン、辞書の初期化、および設定変更リスナーの登録を行います。
     */
    override fun onCreate() {
        logI("onCreate()")
        super.onCreate()

        // 初期設定の一括適用
        setupDefaultPreferences(this)

        mPrefs = PreferenceManager.getDefaultSharedPreferences(this)
        val dictionary = Dictionary(this)
        mDictionary = dictionary
        mEngine = SKKEngine(this, dictionary)

        // 設定の初期読み込み
        readPrefs()
        // 設定変更をリアルタイムに検知するために登録
        mPrefs?.registerOnSharedPreferenceChangeListener(this)
    }

    /**
     * 画面の向きの変更など、UI 構成が変更された際に呼び出されます。
     */
    override fun onInitializeInterface() {
        logI("onInitializeInterface()")
        super.onInitializeInterface()
    }

    /**
     * 入力ビュー（キーボード UI）を生成します。
     * システムが UI を必要としたタイミングで呼び出されます。
     *
     * @return 生成された [InputView] インスタンス
     */
    override fun onCreateInputView(): View {
        logI("onCreateInputView()")
        var inputView = mInputView
        if (inputView == null) {
            inputView = InputView(this, getThemedContext(this))
            mInputView = inputView
        } else {
            // クラッシュ防止: 既に親がいる場合は古い親から切り離す
            (inputView.parent as? ViewGroup)?.removeView(inputView)
        }
        return inputView
    }

    /**
     * エディタへの入力が開始（または再開）される際に呼び出されます。
     * エディタの属性に応じた初期モードの設定や、カーソル監視のリクエスト、UI の初期状態設定を行います。
     *
     * @param attribute  エディタの属性情報
     * @param restarting 入力が再開された場合は true
     */
    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        logI("onStartInput: Cursor Start=${attribute.initialSelStart}, Cursor End=${attribute.initialSelEnd}")
        logI("onStartInput: restarting=$restarting")
        super.onStartInput(attribute, restarting)

        readPrefs()

        // 状態のリセット。新しいセッション開始時はカーソル位置不明として扱う
        resetCursorState()
        mNeedsTooltipUpdate = false

        // カーソル情報のリアルタイム監視をリクエスト (即時通知も含める)
        val ic = currentInputConnection
        if (ic != null) {
            ic.requestCursorUpdates(InputConnection.CURSOR_UPDATE_IMMEDIATE or InputConnection.CURSOR_UPDATE_MONITOR)
        } else {
            logW("InputConnection is null")
        }

        if (mSandS) {
            mSpacePressed = false
            mSandSUsed = false
        }

        mIsInputTypeNull = (attribute.inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_NULL

        if (!restarting) {
            mHasComposingText = false
            mEngine?.resetOnStartInput()

            // 入力タイプに応じた初期モード判定
            when (attribute.inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_NUMBER,
                InputType.TYPE_CLASS_DATETIME,
                InputType.TYPE_CLASS_PHONE -> mEngine?.toASCIIMode()
                InputType.TYPE_CLASS_TEXT -> {
                    when (attribute.inputType and InputType.TYPE_MASK_VARIATION) {
                        InputType.TYPE_TEXT_VARIATION_PASSWORD,
                        InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                        InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                        InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                        InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                        InputType.TYPE_TEXT_VARIATION_FILTER -> mEngine?.toASCIIMode()
                        InputType.TYPE_TEXT_VARIATION_URI -> {
                            if (mAutoAsciiMode || "english" == mStartupMode) {
                                mEngine?.toASCIIMode()
                            } else {
                                mEngine?.changeMode(SKKModeFullHiragana.INSTANCE, false)
                            }
                        }
                        else -> {
                            if ("english" == mStartupMode) {
                                mEngine?.toASCIIMode()
                            } else {
                                mEngine?.changeMode(SKKModeFullHiragana.INSTANCE, false)
                            }
                        }
                    }
                }
                InputType.TYPE_NULL -> Unit
                else -> {
                    if ("english" == mStartupMode) {
                        mEngine?.toASCIIMode()
                    } else {
                        mEngine?.changeMode(SKKModeFullHiragana.INSTANCE, false)
                    }
                }
            }
        } else {
            logI("onStartInput: restarting session, preserving state.")
        }

        // 開始時に強制的に状態をチェックしてUIを更新（カーソル不可視ならアイコンを隠す）
        updateStatusIcon()

        // 画面キーボードの表示状態をシステムに要求
        updateInputViewShown()
        if (!mIsInputTypeNull) {
            // IME切り替え時などの消失防止のため明示的に表示要求
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                requestShowSelf(0)
            } else {
                @Suppress("DEPRECATION")
                showWindow(true)
            }
        } else {
            // 入力不可フィールドでは非表示を要求
            requestHideSelf(0)
        }
    }

    /**
     * 入力ビューが表示される直前に呼び出されます。
     *
     * @param editorInfo エディタの情報
     * @param restarting 再起動かどうか
     */
    override fun onStartInputView(editorInfo: EditorInfo, restarting: Boolean) {
        logI("onStartInputView: restarting=$restarting")
        super.onStartInputView(editorInfo, restarting)
        mInputView?.let { inputView ->
            // 表示される前に最新の設定（ファイルからのレイアウト等）を確実に読み込む
            inputView.readPrefs()
            inputView.doStartInputView(editorInfo, restarting)
            if (restarting) {
                requestUIUpdate()
            }
        }
    }

    /**
     * 入力ビューが閉じられる際に呼び出されます。
     *
     * @param finishingInput 入力を終了するかどうか
     */
    override fun onFinishInputView(finishingInput: Boolean) {
        logI("onFinishInputView: finishingInput=$finishingInput")
        // 入力ビューが閉じる際（アニメーション開始前）にステータスUIを隠し、
        // 予約済みの表示リクエストもキャンセルすることで、ツールチップがキーボードと一緒に流れるのを防ぎます。
        dismissStatusUI()
        super.onFinishInputView(finishingInput)
    }

    /**
     * 入力セッションが完全に終了する際に呼び出されます。
     * 候補ビューの非表示化などを行います。
     */
    override fun onFinishInput() {
        logI("onFinishInput()")
        super.onFinishInput()
        dismissStatusUI()
        hideCandidatesView()
        // セッション終了時はキーボードを隠す
        requestHideSelf(0)
    }

    /**
     * 入力ウィンドウが隠れた際に呼び出されます。
     */
    override fun onWindowHidden() {
        logI("onWindowHidden()")
        super.onWindowHidden()
        dismissStatusUI()
    }

    /**
     * 入力ウィンドウが表示された際に呼び出されます。
     * 設定画面から戻った際などの更新を確実にするために、設定を再読み込みします。
     */
    override fun onWindowShown() {
        logI("onWindowShown()")
        super.onWindowShown()
        readPrefs()

        // システムに最新のカーソル情報を要求
        currentInputConnection?.requestCursorUpdates(
            InputConnection.CURSOR_UPDATE_IMMEDIATE or InputConnection.CURSOR_UPDATE_MONITOR
        )

        // ウィンドウが表示された直後はアニメーション中の可能性があるため、
        // アニメーション完了を見越して遅延させてから UI 更新を行うことでツールチップの「流れ」を抑制します。
        mHideHandler.postDelayed(mShowTooltipRunnable, 1000)
    }

    /**
     * IME サービスが破棄される際に呼び出されます。
     * 辞書の変更を永続化し、リスナーを解除します。
     */
    override fun onDestroy() {
        logI("onDestroy()")
        mPrefs?.unregisterOnSharedPreferenceChangeListener(this)
        mDictionary?.close()
        super.onDestroy()
    }

    /**
     * カーソル位置やテキストの選択状態が変更された際に呼び出されます。
     *
     * SKK では通常、[onUpdateCursorAnchorInfo] で詳細な座標情報を取得するため、
     * このメソッドでは特別なリセット処理は行わず、キャレットの移動に追従した UI 更新の準備のみを行います。
     */
    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // 位置が変わっただけであれば resetCursorState() は行わず、
        // onUpdateCursorAnchorInfo での更新を待つ（ちらつき防止のため）
    }

    /**
     * エディタからカーソルやテキストの矩形情報（CursorAnchorInfo）が通知された際に呼び出されます。
     *
     * ステータス表示アイコンやツールチップをキャレット位置に正確に追従させるための座標計算を行います。
     * カーソルが不可視状態（画面外など）になった場合は、エンジンの状態をリセットし UI を非表示にします。
     *
     * @param cursorAnchorInfo エディタから渡される座標およびテキスト構造の情報
     */
    override fun onUpdateCursorAnchorInfo(cursorAnchorInfo: CursorAnchorInfo?) {
        super.onUpdateCursorAnchorInfo(cursorAnchorInfo)
        if (cursorAnchorInfo == null) {
            return
        }

        val flags = cursorAnchorInfo.insertionMarkerFlags
        val wasInvisible = mIsCursorInvisible
        // FLAG_HAS_INVISIBLE_REGION が明示的に設定され、かつ FLAG_HAS_VISIBLE_REGION が設定されていない場合のみ不可視と判定する。
        // flags == 0 のようにフラグが提供されないアプリ（UpNoteや一部のWebView等）で誤って不可視判定されるのを防止する。
        mIsCursorInvisible = (flags and CursorAnchorInfo.FLAG_HAS_INVISIBLE_REGION) != 0 &&
            (flags and CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION) == 0

        var horizontal = cursorAnchorInfo.insertionMarkerHorizontal
        var top = cursorAnchorInfo.insertionMarkerTop
        var bottom = cursorAnchorInfo.insertionMarkerBottom

        // InsertionMarker が NaN の場合、CharacterBounds からカーソル座標の取得を試みる
        if (horizontal.isNaN() || top.isNaN() || bottom.isNaN()) {
            val selStart = cursorAnchorInfo.selectionStart
            val compStart = cursorAnchorInfo.composingTextStart
            val charIndex = if (compStart >= 0) compStart else selStart
            if (charIndex >= 0) {
                val bounds = cursorAnchorInfo.getCharacterBounds(charIndex)
                if (bounds != null) {
                    horizontal = bounds.left
                    top = bounds.top
                    bottom = bounds.bottom
                }
            }
        }

        val matrix = cursorAnchorInfo.matrix
        if (matrix != null && !horizontal.isNaN() && !top.isNaN() && !bottom.isNaN()) {
            val points = floatArrayOf(horizontal, top, horizontal, bottom)
            matrix.mapPoints(points)
            if (!points[0].isNaN() && !points[1].isNaN() && !points[3].isNaN()) {
                mCursorHorizontal = points[0]
                mCursorTop = points[1]
                mCursorBottom = points[3]
            }
        }

        // 視認性が変わった場合はアイコンを更新
        if (wasInvisible != mIsCursorInvisible) {
            updateStatusIcon()
        }

        // すでに表示中のツールチップ・候補ポップアップがあれば位置を合わせる
        updateTooltipPosition()
        mInputView?.updateCandidatePopupPosition()

        // 座標が更新されたので、保留中のツールチップ表示リクエストがあれば実行する
        performTooltipUpdate()
    }

    /**
     * カーソルに関連する座標情報を初期状態に戻します。
     * 新しい入力セッションの開始時や、カーソル位置が不明になった際に呼び出されます。
     */
    private fun resetCursorState() {
        mCursorHorizontal = 0f
        mCursorTop = 0f
        mCursorBottom = 0f
        mIsCursorInvisible = false
    }

    /**
     * 表示中のツールチップの位置を最新のカーソル座標に合わせて更新します。
     *
     * エディタから取得したスクリーン絶対座標を IME ウィンドウの左上角を基準とした相対座標に変換して適用します。
     * これにより、キーボード（IME ウィンドウ）の表示範囲外であっても、キャレット（入力位置）の直下に正確に配置されます。
     * カーソルが不可視になった場合はツールチップを非表示にします。
     */
    private fun updateTooltipPosition() {
        val popup = mTooltipPopup
        if (popup == null || !popup.isShowing) {
            return
        }
        // カーソルが不可視になったらツールチップも消す
        if (mIsCursorInvisible) {
            try {
                popup.dismiss()
            } catch (_: Exception) {
            }
            return
        }

        val coords = calculateTooltipScreenCoordinates(popup.contentView)
        showPopupAtScreenLocation(popup, coords[0], coords[1])
    }

    /**
     * ポップアップコンテンツビュー内の TextView に対してテキストを設定します。
     */
    private fun setTooltipViewText(popupContentView: View?, text: String) {
        if (popupContentView == null) return
        val tv = popupContentView.findViewById<TextView>(R.id.tooltip_text)
        if (tv != null) {
            tv.text = text
        } else if (popupContentView is TextView) {
            popupContentView.text = text
        }
    }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun getStatusBarHeight(): Int {
        mInputView?.let { inputView ->
            val insets = ViewCompat.getRootWindowInsets(inputView)
            if (insets != null) {
                val statusBars = insets.getInsets(WindowInsetsCompat.Type.statusBars())
                if (statusBars.top > 0) {
                    return statusBars.top
                }
            }
        }
        val resourceId = resources.getIdentifier("status_bar_height", "dimen", "android")
        if (resourceId > 0) {
            return resources.getDimensionPixelSize(resourceId)
        }
        return 0
    }

    /**
     * ツールチップの表示位置（スクリーン絶対座標）を計算します。
     * 上下に十分なスペースがない場合は自動的に位置を反転（Flip）し、画面内に収まるよう調整します。
     *
     * @param contentView ツールチップのコンテンツビュー
     * @return {x, y} スクリーン絶対座標の配列
     */
    private fun calculateTooltipScreenCoordinates(contentView: View): IntArray {
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels
        contentView.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val density = resources.displayMetrics.density
        val popupWidth = contentView.measuredWidth
        val popupHeight = contentView.measuredHeight
        val margin = (2 * density).toInt()

        var keyboardTop = screenHeight
        mInputView?.let { inputView ->
            if (inputView.isShown) {
                val loc = IntArray(2)
                inputView.getLocationOnScreen(loc)
                if (loc[1] > 0) {
                    keyboardTop = loc[1]
                }
            }
        }

        if ((mCursorTop == 0f && mCursorBottom == 0f) || mCursorTop.isNaN() || mCursorBottom.isNaN()) {
            val statusBarHeight = getStatusBarHeight()
            val targetX = max(0, (screenWidth - popupWidth) / 2)
            val targetY = max(statusBarHeight, keyboardTop - popupHeight - margin)
            return intArrayOf(targetX, targetY)
        }

        var targetX = mCursorHorizontal.toInt() - (popupWidth / 2)
        // 左右が画面からはみ出さないようクランプ
        targetX = max(0, min(targetX, screenWidth - popupWidth))

        val caretTop = min(mCursorTop, mCursorBottom)
        val caretBottom = max(mCursorTop, mCursorBottom)

        val topY = caretTop.toInt() - popupHeight - margin
        val bottomY = caretBottom.toInt() + margin
        var targetY = if ("top" == mTooltipPosition) {
            if (topY < 0 && (bottomY + popupHeight) <= keyboardTop) bottomY else topY
        } else {
            if ((bottomY + popupHeight) > keyboardTop && topY >= 0) topY else bottomY
        }

        val statusBarHeight = getStatusBarHeight()
        val maxAllowedY = max(statusBarHeight, keyboardTop - popupHeight)
        targetY = max(statusBarHeight, min(targetY, maxAllowedY))

        return intArrayOf(targetX, targetY)
    }

    private fun getAnchorView(): View? {
        mInputView?.let { inputView ->
            if (inputView.windowToken != null && inputView.isAttachedToWindow) {
                return inputView.rootView
            }
        }
        try {
            val decorView = window?.window?.decorView
            if (decorView != null && decorView.windowToken != null && decorView.isAttachedToWindow) {
                return decorView
            }
        } catch (_: Exception) {
        }
        return null
    }

    /**
     * PopupWindow を指定されたスクリーン絶対座標に表示、または更新します。
     *
     * IME ウィンドウの左上角からの相対座標に内部で変換することで、
     * [PopupWindow.setClippingEnabled] が false の場合にウィンドウ外への描画を可能にします。
     *
     * @param popup 表示・更新する PopupWindow
     * @param screenX 表示したい場所のスクリーン X 座標
     * @param screenY 表示したい場所のスクリーン Y 座標
     */
    private fun showPopupAtScreenLocation(popup: PopupWindow?, screenX: Int, screenY: Int) {
        val anchor = getAnchorView()
        if (anchor == null || anchor.windowToken == null || !anchor.isAttachedToWindow) {
            if (popup != null && popup.isShowing) {
                try {
                    popup.dismiss()
                } catch (_: Exception) {
                }
            }
            return
        }

        if (popup == null) return

        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)

        // ウィンドウ相対座標への変換
        val x = screenX - loc[0]
        val y = screenY - loc[1]

        try {
            if (popup.isShowing) {
                popup.update(x, y, -1, -1)
            } else {
                // 表示前に共通の設定を適用
                popup.isClippingEnabled = false
                popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
            }
        } catch (e: Exception) {
            logI("Failed to show/update popup: ${e.message}")
        }
    }

    /**
     * 設定値が変更された際のコールバックです。
     *
     * @param sharedPreferences 共有設定インスタンス
     * @param key               変更された設定のキー
     */
    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        logI("onSharedPreferenceChanged: key=$key")
        if ("keyboard_theme" == key) {
            mInputView = null
            setInputView(onCreateInputView())
        }
        if ("keyboard_type" == key || "physical_keyboard_show_symbol_bar" == key) {
            updateInputViewShown()
        }
        readPrefs()
    }

    /**
     * 現在の入力状態（エディタの属性やカーソルの可視性）から、
     * SKK による処理を無効にすべきかどうかを判定します。
     *
     * @return 無効な場合は true
     */
    private fun isInputDisabled(): Boolean = mIsInputTypeNull || currentInputConnection == null

    /**
     * 最新の設定値を SharedPreferences から読み込みます。
     * InputView が存在する場合はその設定も一括して更新します。
     */
    private fun readPrefs() {
        val prefs = mPrefs ?: PreferenceManager.getDefaultSharedPreferences(this)
        mSandS = prefs.getBoolean(PrefKeys.S_AND_S, false)
        mKeyToggleEnJp = PhysicalKeyBinding.load(prefs, PhysicalKeyBinding.KEY_TOGGLE_EN_JP)
        mKeyJapaneseMode = PhysicalKeyBinding.load(prefs, PhysicalKeyBinding.KEY_JAPANESE_MODE)
        mKeyEnglishMode = PhysicalKeyBinding.load(prefs, PhysicalKeyBinding.KEY_ENGLISH_MODE)
        // 設定画面（秒）の値を内部用のミリ秒に変換
        mTooltipDuration = prefs.getInt(PrefKeys.TOOLTIP_DURATION_SEC, 1) * 1000
        mTooltipPosition = prefs.getString(PrefKeys.TOOLTIP_POSITION, "top") ?: "top"
        mAutoAsciiMode = prefs.getBoolean(PrefKeys.AUTO_ASCII_MODE, false)
        mStartupMode = prefs.getString(PrefKeys.STARTUP_MODE, "japanese") ?: "japanese"
        mShowStatusBarIcon = prefs.getBoolean(PrefKeys.SHOW_STATUS_BAR_ICON, true)

        updateStatusIcon()

        // 辞書データベースの再読み込み（設定画面や辞書ツールでの変更を反映）
        mDictionary?.let {
            it.reloadUserDictionary()
            it.reloadImportedDictionary()
        }

        // エンジン側の設定を更新
        mEngine?.readPrefs()

        // UI（InputView）側の設定もここで統合して更新
        mInputView?.readPrefs()
    }

    /**
     * システムがフル UI（ソフトキーボード）を表示すべきかどうかを判断します。
     *
     * @return 入力不可フィールド（TYPE_NULL）でない場合は true
     */
    @SuppressLint("MissingSuperCall")
    override fun onEvaluateInputViewShown(): Boolean = !mIsInputTypeNull

    /**
     * システムからの入力ビュー表示リクエストに応答します。
     * 物理キーボード接続時でも IME にキーイベントがディスパッチされるよう常に true を返します。
     *
     * @param flags        表示リクエストのフラグ
     * @param configChange 構成変更によるものかどうか
     * @return 入力不可フィールドでなければ true
     */
    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        logI("onShowInputRequested: flags=$flags, configChange=$configChange")
        return !mIsInputTypeNull
    }

    /**
     * フルスクリーンモードを使用するかどうかを判断します。
     *
     * @return 常に false
     */
    override fun onEvaluateFullscreenMode(): Boolean = false

    /**
     * キーが離された際のイベント処理です。
     * SandS のスペースキー処理や、Enter キーの重複発火防止を行います。
     *
     * @param keyCode キーコード
     * @param event   イベント情報
     * @return イベントを消費した場合は true
     */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (isInputDisabled()) {
            return super.onKeyUp(keyCode, event)
        }

        val engine = mEngine
        if (engine != null && engine.ignoresKeyEvent()) {
            return super.onKeyUp(keyCode, event)
        }

        when (keyCode) {
            KeyEvent.KEYCODE_SPACE -> {
                if (event.isCtrlPressed || (event.metaState and KeyEvent.META_CTRL_ON) != 0) {
                    return super.onKeyUp(keyCode, event)
                }
                if (mSandS) {
                    mSpacePressed = false
                    if (!mSandSUsed) {
                        processKey(' '.code)
                    }
                    mSandSUsed = false
                    return true
                }
            }
            KeyEvent.KEYCODE_ENTER -> {
                if (isEnterUsed) {
                    isEnterUsed = false
                    return true
                }
            }
        }

        if (event.isCtrlPressed && mForwardedCtrlKeys.contains(keyCode)) {
            mForwardedCtrlKeys.remove(keyCode)
            val ic = currentInputConnection
            if (ic != null) {
                ic.sendKeyEvent(event)
                return true
            }
        }

        return super.onKeyUp(keyCode, event)
    }

    /**
     * 複数のキーイベントが連続して発生した際の処理です。
     *
     * @param keyCode キーコード
     * @param count   カウント
     * @param event   キーイベント
     * @return イベントを消費した場合は true
     */
    override fun onKeyMultiple(keyCode: Int, count: Int, event: KeyEvent): Boolean {
        logI("onKeyMultiple: keyCode=$keyCode (${PhysicalKeyBinding.getSingleKeyLabel(keyCode)}), count=$count")
        return super.onKeyMultiple(keyCode, count, event)
    }

    /**
     * キーが押された際のイベント処理です。
     * Ctrl 組合せ文字、SandS、および SKK エンジンの各状態に応じた処理の振り分けを行います。
     *
     * @param keyCode キーコード
     * @param event   イベント情報
     * @return イベントを消費した場合は true
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        logI("onKeyDown: keyCode=$keyCode (${PhysicalKeyBinding.getSingleKeyLabel(keyCode)}), event=$event")
        if (isInputDisabled()) {
            // カーソル不可視等の場合は、物理キー操作をそのままシステムに渡す
            return super.onKeyDown(keyCode, event)
        }

        // 絵文字ピッカー呼び出し判定 (PROG_RED キー)
        if (keyCode == KeyEvent.KEYCODE_PROG_RED) {
            logI("Emoji key matched: keyCode=$keyCode (${PhysicalKeyBinding.getSingleKeyLabel(keyCode)})")
            toggleEmojiPicker()
            return true
        }

        val engine = mEngine

        // 物理キーボードによる日英・モード切替判定（KEY_LANGUAGE_SWITCH, Zenkaku/Hankaku, Fn + Q 等）
        if (keyCode == KeyEvent.KEYCODE_LANGUAGE_SWITCH || (mKeyToggleEnJp?.matches(event) == true)) {
            logI("Toggle En/Jp key matched: keyCode=$keyCode")
            if (engine != null) {
                engine.toggleEnglishJapanese()
                if (mSandS) {
                    mSandSUsed = true
                }
                return true
            }
        }

        if (mKeyEnglishMode?.matches(event) == true) {
            logI("mKeyEnglishMode matched: keyCode=$keyCode")
            if (engine != null) {
                engine.toASCIIMode()
                return true
            }
        }

        if (mKeyJapaneseMode?.matches(event) == true) {
            logI("mKeyJapaneseMode matched: keyCode=$keyCode")
            if (engine != null) {
                engine.handleKanaKey()
                return true
            }
        }

        if (event.isCtrlPressed || (event.metaState and KeyEvent.META_CTRL_ON) != 0) {
            if (engine != null && engine.processShortcutKey(keyCode)) {
                return true
            }
            if (keyCode == KeyEvent.KEYCODE_DEL) {
                if (engine == null || !engine.handleBackspace()) {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                }
                return true
            }
            if (keyCode == KeyEvent.KEYCODE_SPACE) {
                return super.onKeyDown(keyCode, event)
            }
            val ic = currentInputConnection
            if (ic != null) {
                mForwardedCtrlKeys.add(keyCode)
                ic.sendKeyEvent(event)
                return true
            }
        }

        if (!event.isCtrlPressed && ((event.metaState and KeyEvent.META_SHIFT_ON) != 0 || event.isShiftPressed)) {
            if (keyCode == KeyEvent.KEYCODE_SPACE ||
                keyCode == KeyEvent.KEYCODE_ENTER ||
                keyCode == KeyEvent.KEYCODE_TAB ||
                keyCode == KeyEvent.KEYCODE_DEL
            ) {
                if (engine != null && engine.processShortcutKey(keyCode, true)) {
                    return true
                }
            }
        }

        if (keyCode == KeyEvent.KEYCODE_TAB) {
            var isShifted = false
            if (mSandS) {
                if (mSpacePressed) {
                    isShifted = true
                    mSandSUsed = true
                }
            } else {
                if ((event.metaState and KeyEvent.META_SHIFT_ON) != 0) {
                    isShifted = true
                }
            }
            if (engine != null && engine.processTab(isShifted)) {
                return true
            }
        }

        if (engine != null && engine.ignoresKeyEvent()) {
            return super.onKeyDown(keyCode, event)
        }

        when (keyCode) {
            KeyEvent.KEYCODE_ESCAPE -> {
                if (engine != null && engine.handleCancel()) {
                    return true
                }
            }
            KeyEvent.KEYCODE_BACK -> {
                if (engine != null && engine.handleBackKey()) {
                    return true
                }
            }
            KeyEvent.KEYCODE_DEL -> {
                if (engine != null && engine.handleBackspace()) {
                    return true
                }
            }
            KeyEvent.KEYCODE_ENTER -> {
                if (engine != null && engine.handleEnter()) {
                    isEnterUsed = true
                    return true
                }
            }
            KeyEvent.KEYCODE_SPACE -> {
                if (mSandS) {
                    mSpacePressed = true
                } else {
                    processKey(' '.code)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (engine != null && engine.handleDpad(keyCode)) {
                    return true
                }
            }
            else -> {
                if (translateKeyDown(event)) {
                    return true
                }
            }
        }

        return super.onKeyDown(keyCode, event)
    }

    /**
     * 押下されたキーを Unicode 文字として解析し、SKK エンジンに渡します。
     * SandS 設定時はスペースキーの状態を Shift 状態として考慮します。
     *
     * @param event キーイベント
     * @return 文字として処理された場合は true
     */
    private fun translateKeyDown(event: KeyEvent): Boolean {
        var meta = event.metaState
        if (mSandS && mSpacePressed) {
            meta = meta or KeyEvent.META_SHIFT_ON
            mSandSUsed = true
        }
        val c = event.getUnicodeChar(meta)

        val ic = currentInputConnection
        if (c == 0 || ic == null) {
            return false
        }

        if (!Character.isLetter(c) && !Character.isDigit(c) &&
            c != '.'.code && c != ','.code && c != '/'.code && c != '>'.code && c != '<'.code &&
            c != '?'.code && c != '-'.code && c != '~'.code && c != '['.code && c != ']'.code
        ) {
            mEngine?.let { engine ->
                if (engine.hasComposing()) {
                    engine.converter.flush()
                }
            }
            commitText(c.toChar().toString(), 1)
            return true
        }

        processKey(c)
        return true
    }

    /**
     * 文字コード（または特殊コード）を変換 engine に渡して処理を継続します。
     *
     * @param code 文字コード
     */
    internal fun processKey(code: Int) {
        if (isInputDisabled()) {
            // カーソル不可視等の場合は、画面キーボードからの入力も受け付けない
            return
        }
        mEngine?.processKey(code)
    }

    /**
     * バックスペース処理を実行します。
     */
    internal fun handleBackspace() {
        if (isInputDisabled()) {
            return
        }
        if (mEngine?.handleBackspace() != true) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
    }

    /**
     * エンターキー処理を実行します。
     */
    internal fun handleEnter() {
        if (isInputDisabled()) {
            return
        }
        if (mEngine?.handleEnter() != true) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    /**
     * Ctrl キーとの組み合わせ入力を処理します。
     *
     * @param keyCode KeyEvent で定義されているキーコード
     */
    internal fun handleCtrlKey(keyCode: Int) {
        if (isInputDisabled()) {
            return
        }
        if (keyCode == KeyEvent.KEYCODE_SPACE) {
            mEngine?.let {
                it.toggleEnglishJapanese()
                return
            }
        }
        if (mEngine != null && !mEngine!!.processShortcutKey(keyCode)) {
            // エンジンで消費されなかった場合は、Ctrl キーとの組み合わせとしてシステムに送信
            val ic = currentInputConnection
            if (ic != null) {
                val now = SystemClock.uptimeMillis()
                ic.sendKeyEvent(
                    KeyEvent(
                        now, now, KeyEvent.ACTION_DOWN, keyCode, 0,
                        KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
                    )
                )
                ic.sendKeyEvent(
                    KeyEvent(
                        now, now, KeyEvent.ACTION_UP, keyCode, 0,
                        KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
                    )
                )
            }
        }
    }

    /**
     * Tab キー入力を処理します。
     *
     * @param isShifted Shift 状態かどうか
     */
    internal fun handleTab(isShifted: Boolean) {
        if (isInputDisabled()) {
            return
        }
        if (mEngine?.processTab(isShifted) != true) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_TAB)
        }
    }

    /**
     * Escape キー入力を処理します。
     */
    internal fun handleEscape() {
        if (isInputDisabled()) {
            return
        }
        if (mEngine?.handleCancel() != true) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ESCAPE)
        }
    }

    /**
     * D-Pad（カーソルキー）操作を処理します。
     *
     * @param keyCode KeyEvent で定義されているキーコード
     */
    internal fun handleDpad(keyCode: Int) {
        if (isInputDisabled()) {
            return
        }
        if (mEngine?.handleDpad(keyCode) != true) {
            sendDownUpKeyEvents(keyCode)
        }
    }

    /**
     * 物理キーボード（本体キーボード、内蔵キーボード、または外付けBluetooth/USBキーボード）が接続されているかどうかを判定します。
     *
     * @return 物理キーボードが接続されている場合は true
     */
    fun hasHardwareKeyboardConnected(): Boolean {
        val config = resources.configuration
        if (config.keyboard != Configuration.KEYBOARD_NOKEYS &&
            config.keyboard != Configuration.KEYBOARD_UNDEFINED &&
            config.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES
        ) {
            return true
        }

        // Configuration で検出されない外付け物理キーボード（Bluetooth/USB 等）もチェック
        val deviceIds = InputDevice.getDeviceIds()
        for (id in deviceIds) {
            val device = InputDevice.getDevice(id)
            if (device != null && !device.isVirtual) {
                if ((device.sources and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD &&
                    device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
                ) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * 現在のキーボードタイプ（および物理キーボードの接続状態）に応じたフローティング候補表示の設定状態を返します。
     *
     * @return フローティング表示を使用する場合は true
     */
    fun isFloatingCandidateEnabled(): Boolean {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val isPhysical = hasHardwareKeyboardConnected()
        val type = prefs.getString(PrefKeys.KEYBOARD_TYPE, PrefKeys.KEYBOARD_TYPE_QWERTY)
            ?: PrefKeys.KEYBOARD_TYPE_QWERTY
        val key = "floating_candidate_${if (isPhysical) "physical_" else ""}$type"

        val defaultVal = isPhysical ||
            PrefKeys.KEYBOARD_TYPE_STROKE == type ||
            PrefKeys.KEYBOARD_TYPE_SYMBOLS == type ||
            PrefKeys.KEYBOARD_TYPE_NONE == type

        return prefs.getBoolean(key, defaultVal)
    }

    /**
     * 候補リストを UI に設定し、候補表示エリアを可視化します。
     *
     * @param list 表示する候補文字列のリスト
     */
    fun setCandidates(list: List<String>?) {
        mInputView?.let { inputView ->
            if (list != null && !isFloatingCandidateEnabled()) {
                inputView.setCandidates(list)
                inputView.showCandidatesView()
            } else {
                inputView.hideCandidatesView()
            }
        }
    }

    /**
     * 絵文字ピッカーを開きます。
     */
    fun openEmojiPicker() {
        logI("openEmojiPicker called")
        setCandidatesViewShown(true)
        mInputView?.showEmojiPicker()
    }

    /**
     * 絵文字ピッカーの表示・非表示を切り替えます。
     */
    fun toggleEmojiPicker() {
        logI("toggleEmojiPicker called")
        setCandidatesViewShown(true)
        mInputView?.let { inputView ->
            if (inputView.isEmojiPickerShowing()) {
                inputView.hideEmojiPicker()
            } else {
                inputView.showEmojiPicker()
            }
        }
    }

    /**
     * 詳細な候補情報（ユーザー辞書フラグ等を含む）を元に UI に設定します。
     *
     * @param candidates 表示する候補オブジェクトのリスト
     */
    fun setCandidateObjects(candidates: List<Candidate>?) {
        mInputView?.let { inputView ->
            if (candidates != null && !isFloatingCandidateEnabled()) {
                inputView.setCandidateObjects(candidates)
                inputView.showCandidatesView()
            } else {
                inputView.hideCandidatesView()
            }
        }
    }

    /**
     * 候補表示エリアを非表示にします。
     */
    fun hideCandidatesView() {
        mInputView?.hideCandidatesView()
    }

    /**
     * 指定されたインデックスの候補を UI 上で選択状態にします。
     *
     * @param index 選択するインデックス
     */
    fun requestChooseCandidate(index: Int) {
        mInputView?.selectCandidate(index)
    }

    /**
     * 候補表示エリアが直接タップされた際の処理を行います。
     *
     * @param index タップされた候補のインデックス
     */
    fun pickCandidateViewManually(index: Int) {
        mEngine?.pickCandidateViewManually(index)
    }

    /**
     * 再変換の準備として、カーソル直前の指定文字列をエディタから削除します。
     *
     * エディタ側のテキストが指定された文字列と一致する場合のみ削除を実行し、
     * 変換エンジン側で再変換セッションを開始できる状態にします。
     *
     * @param candidate 再変換対象の文字列
     * @return 削除に成功した場合は true
     */
    fun prepareReConversion(candidate: String): Boolean {
        val ic = currentInputConnection ?: return false
        val textBeforeCursor = ic.getTextBeforeCursor(candidate.length, 0)?.toString()
        if (candidate == textBeforeCursor) {
            ic.deleteSurroundingText(candidate.length, 0)
            return true
        }
        return false
    }

    /**
     * エディタに対してテキストをコミット（確定入力）します。
     *
     * @param text              コミットするテキスト
     * @param newCursorPosition 文字列内での新しいカーソル相対位置
     */
    fun commitText(text: CharSequence, newCursorPosition: Int) {
        val ic = currentInputConnection
        if (ic != null) {
            ic.commitText(text, newCursorPosition)
            mHasComposingText = false
        }
    }

    /**
     * エディタに対して未確定文字列（Composing Text）を設定します。
     *
     * @param text              設定する未確定文字列
     * @param newCursorPosition 文字列内での新しいカーソル相対位置
     */
    fun setComposingText(text: CharSequence, newCursorPosition: Int) {
        val ic = currentInputConnection
        if (ic == null) {
            mHasComposingText = false
            return
        }
        if (!mHasComposingText && text.isEmpty()) {
            return
        }
        if (text.isEmpty()) {
            mHasComposingText = false
            ic.setComposingText("", newCursorPosition)
            ic.finishComposingText()
            return
        }
        mHasComposingText = true
        ic.setComposingText(text, newCursorPosition)
    }

    /**
     * ステータス UI（アイコンおよびツールチップ）の更新リクエストを登録します。
     *
     * 座標が必要なツールチップ等は、[onUpdateCursorAnchorInfo] により
     * 座標が確定したタイミングで表示されます。
     */
    fun requestUIUpdate() {
        // ステータスアイコンは座標に依存しないため、即座に更新する
        updateStatusIcon()

        // キーボードのモード表示等も更新する
        val engine = mEngine
        if (mInputView != null && engine != null) {
            mInputView?.updateKeys(engine.getCurrentTooltip() ?: "", getIconResourceId(engine.getCurrentIcon()))
        }

        // ツールチップは座標が必要なため、保留フラグを立てて実行を試みる
        mNeedsTooltipUpdate = true
        performTooltipUpdate()
    }

    /**
     * ステータスアイコンを最新の状態に更新します。
     */
    private fun updateStatusIcon() {
        if (isInputDisabled() || !mShowStatusBarIcon) {
            // 入力不可、接続がない、または設定で非表示の場合はアイコンを表示しない
            hideStatusIcon()
            return
        }
        val icon = mEngine?.getCurrentIcon()
        val iconRes = getIconResourceId(icon)
        if (iconRes != 0) {
            showStatusIcon(iconRes)
        } else {
            hideStatusIcon()
        }
    }

    /**
     * 指定された SKKIcon に対応する Android リソース ID を取得します。
     *
     * @param icon アイコンの種類
     * @return リソース ID、または 0
     */
    private fun getIconResourceId(icon: SKKIcon?): Int {
        return when (icon) {
            SKKIcon.FULL_HIRAGANA -> R.drawable.ic_mode_full_hiragana
            SKKIcon.FULL_KATAKANA -> R.drawable.ic_mode_full_katakana
            SKKIcon.FULL_LATIN -> R.drawable.ic_mode_full_latin
            SKKIcon.HALF_KATAKANA -> R.drawable.ic_mode_half_katakana
            SKKIcon.ABBREV -> R.drawable.ic_mode_abbrev
            else -> 0
        }
    }

    /**
     * ステータス表示（アイコン等）を完全に消去します。
     */
    fun dismissStatusUI() {
        mNeedsTooltipUpdate = false
        mIsRegistering = false
        hideStatusIcon()
        mHideHandler.removeCallbacks(mHideRunnable)
        mHideHandler.removeCallbacks(mShowTooltipRunnable)
        mTooltipPopup?.let {
            try {
                it.dismiss()
            } catch (_: Exception) {
            }
        }
        mInputView?.hideFloatingCandidates()
        mHelpPopup?.let {
            try {
                it.dismiss()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * 保留中のツールチップ更新があれば実行します。
     * 座標が取得できていない、またはカーソルが不可視の場合は表示を保留します。
     */
    private fun performTooltipUpdate() {
        if (!mNeedsTooltipUpdate || isInputDisabled()) {
            return
        }
        // カーソルが不可視の場合は表示を保留
        if (mIsCursorInvisible) {
            return
        }

        // 表示条件が整ったのでフラグを落とす
        mNeedsTooltipUpdate = false

        // ツールチップの表示・更新
        if (mTooltipDuration > 0) {
            val text = mEngine?.getCurrentTooltip()
            if (!text.isNullOrEmpty()) {
                showTooltipNow(text)
            }
        }
    }

    /**
     * 単語登録用ポップアップを非表示にします。
     */
    fun hideRegistrationPopup() {
        mIsRegistering = false
        hideFullWidthCandidatePopup()
    }

    /**
     * 変換候補用ポップアップを非表示にします。
     */
    fun hideFloatingCandidates() {
        if (!mIsRegistering) {
            mInputView?.hideFloatingCandidates()
        }
    }

    fun navigateCandidateFlexbox2D(dRow: Int, dCol: Int) {
        mInputView?.navigateCandidateFlexbox2D(dRow, dCol)
    }

    fun showCandidateFlexboxPopup(header: String?, items: List<String>?, selectedIdx: Int) {
        mInputView?.showCandidateFlexboxPopup(header, items, selectedIdx)
    }

    fun hideFullWidthCandidatePopup() {
        mInputView?.hideFullWidthCandidatePopup()
    }

    fun getCursorTop(): Float = mCursorTop

    fun getCursorBottom(): Float = mCursorBottom

    fun isCursorInvisible(): Boolean = mIsCursorInvisible

    fun getCurrentCandidateIndex(): Int = mEngine?.getCurrentCandidateIndex() ?: 0

    fun setCandidateIndex(index: Int) {
        mEngine?.setCandidateIndex(index)
    }

    /**
     * 指定されたテキストでツールチップを即座に表示、または更新します。
     *
     * Gboard 等の標準的な IME の挙動に合わせ、キャレットの直下付近に表示されるよう制御します。
     * PopupWindow を IME ウィンドウ（InputView）に紐付けつつ、相対座標を指定することで
     * システムによるウィンドウ外描画の制限を回避しています。
     *
     * @param text 表示するテキスト
     */
    private fun showTooltipNow(text: String) {
        mHideHandler.removeCallbacks(mHideRunnable)

        val existingPopup = mTooltipPopup
        if (existingPopup != null && existingPopup.isShowing) {
            setTooltipViewText(existingPopup.contentView, text)
            updateTooltipPosition()
        } else {
            val inflater = LayoutInflater.from(this)
            val view = inflater.inflate(R.layout.tooltip_view, null)
            setTooltipViewText(view, text)

            val popup = PopupWindow(view, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                isFocusable = false
                animationStyle = 0 // アニメーションを無効化
            }
            mTooltipPopup = popup

            val coords = calculateTooltipScreenCoordinates(view)
            showPopupAtScreenLocation(popup, coords[0], coords[1])
        }
        if (!mIsRegistering) {
            mHideHandler.postDelayed(mHideRunnable, mTooltipDuration.toLong())
        }
    }

    /**
     * ストローク入力のヘルプをポップアップで表示します。
     *
     * 内部で [ViewFlipper] を使用しており、「前へ」「次へ」ボタンで
     * 複数のヘルプページをループ表示します。
     */
    fun showStrokeHelp() {
        if (mHelpPopup != null && mHelpPopup!!.isShowing) {
            return
        }

        val inflater = LayoutInflater.from(this)
        val helpView = inflater.inflate(R.layout.stroke_help, null)
        val screenWidth = resources.displayMetrics.widthPixels

        // 表示前にサイズを計測して高さを確定させる
        helpView.measure(
            View.MeasureSpec.makeMeasureSpec(screenWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val helpHeight = helpView.measuredHeight

        val anchor = getAnchorView()
        if (anchor != null && anchor.windowToken != null && anchor.isAttachedToWindow) {
            val loc = IntArray(2)
            anchor.getLocationOnScreen(loc)

            // 幅を実数値で指定
            val popup = PopupWindow(helpView, screenWidth, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                isFocusable = true
                isOutsideTouchable = true
                isTouchable = true
                setBackgroundDrawable(ColorDrawable(0))
                animationStyle = 0
            }
            mHelpPopup = popup

            val flipper = helpView as ViewFlipper
            flipper.setOnClickListener { flipper.showNext() }

            // スクリーン絶対座標 (キーボードの上端 - 算出された高さ)
            val targetX = loc[0]
            var targetY = loc[1] - helpHeight

            val statusBarHeight = getStatusBarHeight()
            // 画面上端（ステータスバー領域）を超える場合はステータスバーの下に固定
            if (targetY < statusBarHeight) {
                targetY = statusBarHeight
            }
            showPopupAtScreenLocation(popup, targetX, targetY)
        }
    }

    companion object {
        /**
         * 初回起動時や設定未初期化時に、デフォルト値を一括適用します。
         * 物理キーボードの有無による動的な判定を XML のデフォルト値より優先させます。
         */
        @JvmStatic
        fun setupDefaultPreferences(context: Context?) {
            if (context == null) return
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)

            // 1. 動的なデフォルト判定（XMLの static な値より先に処理して優先させる）
            if (!prefs.contains(PrefKeys.KEYBOARD_TYPE)) {
                prefs.edit().putString(PrefKeys.KEYBOARD_TYPE, PrefKeys.KEYBOARD_TYPE_QWERTY).apply()
            }

            // 2. その他の静的なデフォルト値を XML から適用（既存の設定は壊さない）
            PreferenceManager.setDefaultValues(context, R.xml.root_preferences, false)
            PreferenceManager.setDefaultValues(context, R.xml.preferences_display, false)
            PreferenceManager.setDefaultValues(context, R.xml.preferences_physical_keyboard, false)
            PreferenceManager.setDefaultValues(context, R.xml.preferences_screen_keyboard, false)
        }

        /**
         * キーボードのテーマ設定（システム設定に従う/ダーク/ライト）に基づいて、
         * 適切な UIMode（Night Mode）を適用したコンテキストを生成して返します。
         *
         * @param context 元のコンテキスト
         * @return テーマが適用されたコンテキスト
         */
        @JvmStatic
        fun getThemedContext(context: Context): Context {
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            val themeMode = prefs.getString(PrefKeys.KEYBOARD_THEME, "auto")

            if ("auto" == themeMode) {
                return context
            }

            val config = Configuration(context.resources.configuration)
            if ("dark" == themeMode) {
                config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
            } else if ("light" == themeMode) {
                config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
            }
            return context.createConfigurationContext(config)
        }
    }
}
