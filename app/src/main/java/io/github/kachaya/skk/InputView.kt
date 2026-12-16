package io.github.kachaya.skk

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.preference.PreferenceManager
import com.google.android.flexbox.FlexboxLayout
import io.github.kachaya.skk.engine.Candidate
import io.github.kachaya.skk.keyboard.DefaultLayouts
import io.github.kachaya.skk.keyboard.EmojiKeyboardView
import io.github.kachaya.skk.keyboard.KeyConfig
import io.github.kachaya.skk.keyboard.KeyboardState
import io.github.kachaya.skk.keyboard.KeyboardView
import io.github.kachaya.skk.keyboard.LayoutManager
import io.github.kachaya.skk.keyboard.QwertyKeyboardView
import io.github.kachaya.skk.keyboard.StrokeKeyboardView
import io.github.kachaya.skk.keyboard.SymbolKeyboardView
import io.github.kachaya.skk.keyboard.TabletKeyboardView
import io.github.kachaya.skk.pref.PrefKeys
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * SKK の入力ビュー（キーボード UI）を管理するクラスです。
 *
 * 変換候補を表示するエリア（HorizontalScrollView）と、記号ボタン等を配置するキーボードエリアを統合して管理します。
 * システム構成（物理キーボードの有無）に応じたレイアウトの自動切り替えや、
 * ユーザー設定（1行表示モード、触覚フィードバック等）に基づく動的な UI 再構築を担当します。
 */
@SuppressLint("ViewConstructor")
class InputView(
    /** 親となる InputService への参照。キー入力や選択イベントの通知に使用します。 */
    private val mInputService: InputService?,
    themedContext: Context
) : LinearLayout(themedContext) {

    /** 候補ボタンを格納するコンテナレイアウト。 */
    private val mCandidatesLayout: LinearLayout?

    /** 候補バーの全体レイアウト。 */
    private val mCandidateBarLayout: View?

    /** 候補表示エリアのスクロール制御用ビュー。 */
    private val mCandidatesView: HorizontalScrollView?

    /** 記号ボタンセットを配置するコンテナレイアウト。 */
    private val mKeyboardLayout: LinearLayout

    /** 展開表示用のスクロールビュー。 */
    private val mCandidateExpandedScroll: ScrollView?

    /** 展開表示用のFlexboxレイアウト。 */
    private val mCandidateExpandedFlexbox: FlexboxLayout?

    /** 候補の展開・折りたたみボタン。 */
    private val mBtnExpandCandidates: Button?

    /** 候補が展開されているかどうかのフラグ。 */
    private var mIsExpanded = false

    private var mCurrentKeyboardView: KeyboardView? = null

    // キーボードの状態
    /** 触覚フィードバック（バイブレーション）の有効フラグ。 */
    private var mHapticEnabled = false

    /** 候補表示時の注釈（アノテーション）表示フラグ。 */
    private var mShowAnnotation = true

    /** 候補がない状態でも候補バーを表示し続けるフラグ。 */
    private var mKeepCandidateBarVisible = false

    /** 画面サイズに合わせて調整されたボタンの高さ。 */
    private var mAdjustedButtonHeight = 0

    /** 画面サイズに合わせて調整された候補ビューの高さ。 */
    private var mAdjustedCandidateHeight = 0

    /** 画面サイズに合わせて調整された候補のテキストサイズ（ピクセル）。 */
    private var mAdjustedCandidateTextSize = 0f

    /** キーボードの種類 ("symbols" または "qwerty" または "stroke")。 */
    private var mKeyboardType: String? = null

    /** ストロークキーボードの寄せ方向 ("left", "center", "right")。 */
    private var mStrokeAlign: String = "right"

    /** ストロークキーボードの幅の倍率。 */
    private var mStrokeWidthScale = 1.0f

    /** Tablet キーボードの寄せ方向 ("left", "center", "right")。 */
    private var mTabletAlign: String = "right"

    /** Tablet キーボードの幅の倍率。 */
    private var mTabletWidthScale = 1.0f

    /** QWERTY キーボードでの Shift 状態。 */
    private var mIsShifted = false

    /** QWERTY キーボードでの Shift ロック状態。 */
    private var mIsShiftLocked = false

    /** QWERTY キーボードでの Control 状態。 */
    private var mIsControl = false

    /** QWERTY キーボードでの 記号 状態。 */
    private var mIsSymbol = false

    /** QWERTY キーボードでの 記号 ロック状態。 */
    private var mIsSymbolLocked = false

    /** 現在のモードテキスト（「あ」「ア」等）。 */
    private var mModeText = ""

    /** 現在のモードアイコンのリソース ID。 */
    private var mModeIconResId = 0

    /** 現在画面に表示されている候補ボタンの配列。 */
    private var mCandidateButton: Array<Button>? = null

    /** 最後に受け取った EditorInfo。設定変更時の UI 再構築に使用します。 */
    private var mLastEditorInfo: EditorInfo? = null

    /** レイアウトの最終更新日時。キャッシュの無効化判定に使用します。 */
    private var mLayoutUpdatedAt: Long = 0

    /** キーボードの行数（レイアウトに基づく）。 */
    private var mRowCount = 4

    private var mCandidatePopup: PopupWindow? = null

    /**
     * InputView インスタンスを生成し、初期セットアップを行います。
     *
     * @param context コンテキスト
     */
    constructor(context: Context) : this(
        context as? InputService,
        InputService.getThemedContext(context)
    )

    init {
        val layout = LayoutInflater.from(themedContext).inflate(R.layout.input, this)
        mCandidateBarLayout = layout.findViewById(R.id.candidate_bar_layout)
        mCandidatesView = layout.findViewById(R.id.candidate_view)
        mCandidatesLayout = layout.findViewById(R.id.candidates_layout)
        mKeyboardLayout = layout.findViewById(R.id.keyboard_layout)
        mCandidateExpandedScroll = layout.findViewById(R.id.candidate_expanded_scroll)
        mCandidateExpandedFlexbox = layout.findViewById(R.id.candidate_expanded_flexbox)
        mBtnExpandCandidates = layout.findViewById(R.id.btn_expand_candidates)
        mBtnExpandCandidates?.setOnClickListener { toggleExpanded() }
        hideCandidatesView()

        readPrefs()

        // システムナビゲーションバー（3ボタンナビ等）との重なりを防止するためのインセット処理
        ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            // ナビゲーションバーの高さを底部のパディングとして設定し、
            // 左右のインセット（カメラパンチホール等）も考慮する
            v.setPadding(systemBars.left, v.paddingTop, systemBars.right, systemBars.bottom)

            // インセットが変わった場合（回転時など）、ボタンの高さを再計算する必要がある可能性がある
            readPrefs()
            insets
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (PrefKeys.KEYBOARD_TYPE_NONE == mKeyboardType) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(1, MeasureSpec.EXACTLY))
            return
        }
        // 小さい画面（Motorola Razrのアウトディスプレイ等）でIMEが画面を占領しすぎないよう、
        // 全体の高さを画面の半分までに制限します。
        // ただし、最小サイズを確保した結果それを超える場合は操作性を優先します。
        val screenHeight = resources.displayMetrics.heightPixels
        val screenWidth = resources.displayMetrics.widthPixels
        // ナビゲーションバーのパディング分を考慮して最大高さを計算する
        val expectedKeyboardHeight = when (mKeyboardType) {
            PrefKeys.KEYBOARD_TYPE_STROKE -> {
                val baseSize = min(screenWidth, screenHeight)
                (baseSize * mStrokeWidthScale).toInt() / 2
            }
            "emoji" -> mAdjustedButtonHeight * 5
            else -> mAdjustedButtonHeight * mRowCount
        }
        val candidateHeight = if (mCandidateBarLayout != null && mCandidateBarLayout.visibility != GONE) {
            if (mCandidateBarLayout.height > 0) mCandidateBarLayout.height else mAdjustedCandidateHeight
        } else {
            0
        }
        val maxHeight = max(screenHeight / 2, candidateHeight + expectedKeyboardHeight) + paddingBottom

        var heightMode = MeasureSpec.getMode(heightMeasureSpec)
        var heightSize = MeasureSpec.getSize(heightMeasureSpec)

        if (heightMode == MeasureSpec.EXACTLY || heightMode == MeasureSpec.AT_MOST) {
            heightSize = min(heightSize, maxHeight)
        } else {
            heightSize = maxHeight
            heightMode = MeasureSpec.AT_MOST
        }

        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(heightSize, heightMode))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // 画面の向きやサイズが変わった際に高さを再計算する
        readPrefs()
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
     * 最新の設定値を SharedPreferences から読み込み、内部状態を更新します。
     *
     * 設定値が存在しない場合は、ハードウェア構成（物理キーボードの有無）に基づいた
     * 動的なデフォルト値（symbols または qwerty）を選択して適用します。
     */
    fun readPrefs() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)

        val haptic = prefs.getBoolean(PrefKeys.HAPTIC_FEEDBACK, true)
        mShowAnnotation = prefs.getBoolean(PrefKeys.SHOW_ANNOTATION, true)
        mKeepCandidateBarVisible = prefs.getBoolean(PrefKeys.KEEP_CANDIDATE_BAR_VISIBLE, false)

        val config = context.resources.configuration
        val hasHardwareKeyboard = (config.keyboard != Configuration.KEYBOARD_NOKEYS &&
            config.keyboard != Configuration.KEYBOARD_UNDEFINED &&
            config.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES)

        val isPhysical = mInputService?.hasHardwareKeyboardConnected() ?: hasHardwareKeyboard
        val showSymbolBar = prefs.getBoolean(PrefKeys.PHYSICAL_KEYBOARD_SHOW_SYMBOL_BAR, true)
        var type = if (isPhysical) {
            if (showSymbolBar) PrefKeys.KEYBOARD_TYPE_SYMBOLS else PrefKeys.KEYBOARD_TYPE_NONE
        } else {
            var t = prefs.getString(PrefKeys.KEYBOARD_TYPE, PrefKeys.KEYBOARD_TYPE_QWERTY)
                ?: PrefKeys.KEYBOARD_TYPE_QWERTY
            if (PrefKeys.KEYBOARD_TYPE_SYMBOLS == t && !showSymbolBar) {
                t = PrefKeys.KEYBOARD_TYPE_NONE
            }
            t
        }

        val prevStrokeAlign = mStrokeAlign
        val prevTabletAlign = mTabletAlign
        val prevStrokeWidthScale = mStrokeWidthScale
        val prevTabletWidthScale = mTabletWidthScale

        mStrokeAlign = prefs.getString(PrefKeys.STROKE_ALIGN, "right") ?: "right"
        mTabletAlign = prefs.getString(PrefKeys.TABLET_ALIGN, "right") ?: "right"
        var strokeWidthScale = 1.0f
        try {
            strokeWidthScale = (prefs.getString(PrefKeys.STROKE_WIDTH_SCALE, "1.0") ?: "1.0").toFloat()
        } catch (_: Exception) {
        }
        mStrokeWidthScale = strokeWidthScale

        var tabletWidthScale = 1.0f
        try {
            tabletWidthScale = (prefs.getString(PrefKeys.TABLET_WIDTH_SCALE, "1.0") ?: "1.0").toFloat()
        } catch (_: Exception) {
        }
        mTabletWidthScale = tabletWidthScale

        var heightScale = 1.0f
        try {
            val heightPrefKey = "keyboard_height_scale_$type"
            val heightVal = prefs.getString(heightPrefKey, null)
                ?: prefs.getString(PrefKeys.KEYBOARD_HEIGHT_SCALE, "1.0")
                ?: "1.0"
            heightScale = heightVal.toFloat()
        } catch (_: Exception) {
        }
        var candidateHeightScale = 1.0f
        try {
            candidateHeightScale = (prefs.getString(PrefKeys.CANDIDATE_HEIGHT_SCALE, "1.0") ?: "1.0").toFloat()
        } catch (_: Exception) {
        }
        var candidateFontSizeSp = 24.0f
        try {
            candidateFontSizeSp = (prefs.getString(PrefKeys.CANDIDATE_FONT_SIZE, "24") ?: "24").toFloat()
        } catch (_: Exception) {
        }
        val updatedAt = prefs.getLong(LayoutManager.PREF_LAYOUT_UPDATED, 0)

        val newStrokeAlign = prefs.getString("stroke_align", "right") ?: "right"
        val newTabletAlign = prefs.getString("tablet_align", "right") ?: "right"

        // 以前の値と比較して、実際に変更があったかを確認する
        var changed = (mKeyboardType == null) || (
            type != mKeyboardType ||
                updatedAt != mLayoutUpdatedAt ||
                prevStrokeWidthScale != strokeWidthScale ||
                prevTabletWidthScale != tabletWidthScale ||
                prevStrokeAlign != newStrokeAlign ||
                prevTabletAlign != newTabletAlign
            )
        mStrokeAlign = newStrokeAlign
        mTabletAlign = newTabletAlign
        mStrokeWidthScale = strokeWidthScale
        mTabletWidthScale = tabletWidthScale

        mHapticEnabled = haptic
        mKeyboardType = type
        mLayoutUpdatedAt = updatedAt

        // 画面の高さに応じてボタンの高さを調整する（Motorola Razrのアウトディスプレイ等への対応）
        val screenHeight = resources.displayMetrics.heightPixels
        val density = resources.displayMetrics.density
        val defaultButtonHeight = (resources.getDimension(R.dimen.button_height) * heightScale).toInt()

        // レイアウトの行数を取得する（QWERTYは4行とは限らない。ストローク・なしはキーを持たない）
        mRowCount = when (type) {
            PrefKeys.KEYBOARD_TYPE_STROKE, PrefKeys.KEYBOARD_TYPE_NONE -> 0
            PrefKeys.KEYBOARD_TYPE_SYMBOLS -> 1
            "emoji" -> 5
            else -> {
                val baseKey = if (PrefKeys.KEYBOARD_TYPE_TABLET == type) {
                    "custom_tablet_layout"
                } else {
                    "custom_qwerty_layout"
                }
                val layoutStr = LayoutManager.loadLayout(
                    context,
                    "${baseKey}_normal",
                    DefaultLayouts.get(context, "${baseKey}_normal")
                )
                val layout = KeyConfig.layoutFromAnyString(layoutStr)
                max(1, layout.size)
            }
        }

        // ストローク・なしキーボードの場合はキーをタッチするわけではない（キー自体が存在しない）ので、
        // 最小高さの制限を設けない
        val minButtonHeight = if (PrefKeys.KEYBOARD_TYPE_STROKE == type || PrefKeys.KEYBOARD_TYPE_NONE == type) {
            0
        } else {
            (32 * density).toInt()
        }

        // 各キーボードの行数 + 候補（1行）の計が「使用可能な画面の半分」に収まるように制限
        // ナビゲーションバーのパディング（getPaddingBottom）を差し引いた高さを基準にする
        val availableHeight = max(0, screenHeight - paddingBottom)
        val totalRows = when (type) {
            PrefKeys.KEYBOARD_TYPE_STROKE -> 5
            PrefKeys.KEYBOARD_TYPE_NONE -> 1
            else -> mRowCount + 1
        }
        val maxAllowedHeight = (availableHeight / 2) / totalRows
        val newAdjustedButtonHeight = max(minButtonHeight, min(defaultButtonHeight, maxAllowedHeight))

        val newAdjustedCandidateTextSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            candidateFontSizeSp,
            resources.displayMetrics
        )
        val newAdjustedCandidateHeight = (resources.getDimension(R.dimen.candidate_height) *
            (candidateFontSizeSp / 24.0f) * candidateHeightScale).toInt()

        if (mAdjustedButtonHeight != newAdjustedButtonHeight ||
            mAdjustedCandidateHeight != newAdjustedCandidateHeight ||
            mAdjustedCandidateTextSize != newAdjustedCandidateTextSize
        ) {
            mAdjustedButtonHeight = newAdjustedButtonHeight
            mAdjustedCandidateHeight = newAdjustedCandidateHeight
            mAdjustedCandidateTextSize = newAdjustedCandidateTextSize
            changed = (mKeyboardType != null) // 高さが変わった場合も再描画が必要
        }

        mBtnExpandCandidates?.let { btn ->
            btn.setTextSize(TypedValue.COMPLEX_UNIT_PX, mAdjustedCandidateTextSize)
            if (mAdjustedCandidateHeight > 0) {
                btn.minHeight = mAdjustedCandidateHeight
            }
        }
        if (mCandidateBarLayout != null && mAdjustedCandidateHeight > 0) {
            mCandidateBarLayout.minimumHeight = mAdjustedCandidateHeight
        }

        mCurrentKeyboardView?.let { kv ->
            val rowHeight = if (kv is EmojiKeyboardView && mAdjustedCandidateHeight > 0) {
                mAdjustedCandidateHeight
            } else {
                mAdjustedButtonHeight
            }
            kv.setRowHeight(rowHeight)
            kv.readPrefs()
        }

        if (mCandidateButton == null || mCandidateButton!!.isEmpty()) {
            hideCandidatesView()
        }

        val lastEditorInfo = mLastEditorInfo
        if (changed && lastEditorInfo != null) {
            doStartInputView(lastEditorInfo, true)
        }
    }

    /**
     * 入力ビューが表示される際の再初期化処理を行います。
     * エディタの属性（EditorInfo）に応じた処理や、記号ボタンの動的生成・配置を行います。
     *
     * @param editorInfo エディタの情報
     * @param restarting 入力が再開された場合は true
     */
    fun doStartInputView(editorInfo: EditorInfo, restarting: Boolean) {
        logI("doStartInputView: editorInfo=$editorInfo, restarting=$restarting")
        mLastEditorInfo = editorInfo

        mKeyboardLayout.removeAllViews()
        mCurrentKeyboardView = null

        var height = LayoutParams.WRAP_CONTENT

        if (PrefKeys.KEYBOARD_TYPE_NONE == mKeyboardType) {
            setBackgroundColor(Color.TRANSPARENT)
            mCandidateBarLayout?.visibility = GONE
            mCandidateExpandedScroll?.visibility = GONE
            mKeyboardLayout.visibility = GONE
            height = 1
        } else {
            background = null
            mCandidateExpandedScroll?.visibility = GONE
            mKeyboardLayout.visibility = VISIBLE

            when (mKeyboardType) {
                PrefKeys.KEYBOARD_TYPE_TABLET -> {
                    val tv = TabletKeyboardView(context)
                    tv.setRowHeight(mAdjustedButtonHeight)
                    tv.setOnKeyActionListener(this::onClickKey)
                    mCurrentKeyboardView = tv
                }
                PrefKeys.KEYBOARD_TYPE_QWERTY -> {
                    val qv = QwertyKeyboardView(context)
                    qv.setRowHeight(mAdjustedButtonHeight)
                    qv.setOnKeyActionListener(this::onClickKey)
                    mCurrentKeyboardView = qv
                }
                PrefKeys.KEYBOARD_TYPE_STROKE -> {
                    val sv = StrokeKeyboardView(context)
                    sv.setOnKeyActionListener(this::onClickKey)
                    if (mInputService != null) {
                        sv.setOnHelpListener { mInputService.showStrokeHelp() }
                    }
                    mCurrentKeyboardView = sv
                    // ストロークエリアの高さは、幅（baseSize * scale）の半分として計算される
                    val baseSize = min(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
                    height = (baseSize * mStrokeWidthScale).toInt() / 2
                }
                "emoji" -> {
                    val ev = EmojiKeyboardView(context)
                    ev.setOnKeyActionListener(this::onClickKey)
                    ev.setRowHeight(if (mAdjustedCandidateHeight > 0) mAdjustedCandidateHeight else mAdjustedButtonHeight)
                    mCurrentKeyboardView = ev
                    height = mAdjustedButtonHeight * 5
                }
                else -> {
                    val syv = SymbolKeyboardView(context)
                    syv.setOnKeyActionListener(this::onClickKey)
                    mCurrentKeyboardView = syv
                    height = mAdjustedButtonHeight
                }
            }
        }

        mCurrentKeyboardView?.let { kv ->
            val lp = LayoutParams(LayoutParams.MATCH_PARENT, height)
            when (kv) {
                is StrokeKeyboardView -> {
                    val screenWidth = resources.displayMetrics.widthPixels
                    val screenHeight = resources.displayMetrics.heightPixels
                    val baseSize = min(screenWidth, screenHeight)
                    val targetWidth = (baseSize * mStrokeWidthScale).toInt()
                    lp.width = targetWidth
                    lp.height = targetWidth / 2
                    lp.gravity = if ("left" == mStrokeAlign) Gravity.START else Gravity.END
                }
                is TabletKeyboardView -> {
                    val screenWidth = resources.displayMetrics.widthPixels
                    val targetWidth = (screenWidth * mTabletWidthScale).toInt()
                    lp.width = if (mTabletWidthScale >= 1.0f) LayoutParams.MATCH_PARENT else targetWidth
                    lp.gravity = if ("left" == mTabletAlign) Gravity.START else Gravity.END
                }
            }
            mKeyboardLayout.addView(kv, lp)
        }
        updateKeys()
        if (!restarting) {
            hideCandidatesView()
        } else {
            mInputService?.requestUIUpdate()
        }
    }

    /**
     * 絵文字ピッカー（候補ビューイメージのキーボード領域表示）を表示します。
     */
    fun showEmojiPicker() {
        mKeyboardLayout.removeAllViews()
        val ev = EmojiKeyboardView(context)
        ev.setOnKeyActionListener(this::onClickKey)
        ev.setOnCloseListener { hideEmojiPicker() }
        ev.setRowHeight(if (mAdjustedCandidateHeight > 0) mAdjustedCandidateHeight else mAdjustedButtonHeight)
        mCurrentKeyboardView = ev
        val height = mAdjustedButtonHeight * 5
        val lp = LayoutParams(LayoutParams.MATCH_PARENT, height)
        mKeyboardLayout.addView(ev, lp)
        mKeyboardLayout.visibility = VISIBLE
    }

    /**
     * 絵文字ピッカーを閉じ、通常のキーボードビューに戻します。
     */
    fun hideEmojiPicker() {
        mLastEditorInfo?.let { doStartInputView(it, true) }
    }

    /**
     * 絵文字ピッカーが表示中かどうかを判定します。
     *
     * @return 表示中の場合は true
     */
    fun isEmojiPickerShowing(): Boolean = mCurrentKeyboardView is EmojiKeyboardView

    /**
     * キーボードのラベルを現在の状態に合わせて更新します。
     *
     * @param modeText      現在のモードテキスト
     * @param modeIconResId 現在のモードアイコンのリソース ID
     */
    fun updateKeys(modeText: String, modeIconResId: Int) {
        mModeText = modeText
        mModeIconResId = modeIconResId
        mCurrentKeyboardView?.updateState(
            KeyboardState(
                mIsShifted,
                mIsShiftLocked,
                mIsControl,
                mIsSymbol,
                mIsSymbolLocked,
                mModeText,
                mModeIconResId
            )
        )
    }

    /**
     * キーボードのラベルを現在の状態に合わせて更新します。
     *
     * @param modeText 現在のモードテキスト
     */
    @Deprecated("Use updateKeys(String, Int) instead.")
    fun updateKeys(modeText: String) {
        updateKeys(modeText, mModeIconResId)
    }

    /**
     * キーボードのラベルを現在の状態に合わせて更新します（内部保持しているモードテキストとアイコンを使用）。
     */
    fun updateKeys() {
        updateKeys(mModeText, mModeIconResId)
    }

    /**
     * 一時的な状態（Shift/Sym）を解除し、通常レイアウトに戻します。
     */
    private fun resetModifiers() {
        var changed = false
        if (!mIsShiftLocked && mIsShifted) {
            mIsShifted = false
            changed = true
        }
        if (!mIsSymbolLocked && mIsSymbol) {
            mIsSymbol = false
            changed = true
        }
        if (mIsControl) {
            mIsControl = false
            changed = true
        }
        if (changed) {
            updateKeys()
        }
    }

    /**
     * ソフトウェアキーボード上のキーがクリックされた際のメインハンドラです。
     *
     * Shift/Ctrl/Sym 等の修飾キーのトグル管理、および通常の文字・機能キーの
     * サービス（[InputService]）への通知を担当します。
     *
     * @param config クリックされたキーの構成情報
     */
    private fun onClickKey(config: KeyConfig) {
        logI("onClickKey: label=${config.label}, code=${config.code}, shift=$mIsShifted")
        if (config.code != KeyConfig.CODE_NONE) {
            when (config.code) {
                KeyConfig.CODE_SHIFT -> {
                    if (mIsShiftLocked) {
                        mIsShiftLocked = false
                        mIsShifted = false
                    } else if (mIsShifted) {
                        mIsShiftLocked = true
                    } else {
                        mIsShifted = true
                    }
                    mIsControl = false
                    mIsSymbol = false
                    mIsSymbolLocked = false
                    updateKeys()
                }
                KeyConfig.CODE_CTRL -> {
                    mIsControl = !mIsControl
                    mIsShifted = mIsShiftLocked && !mIsControl
                    mIsSymbol = false
                    mIsSymbolLocked = false
                    updateKeys()
                }
                KeyConfig.CODE_SYM -> {
                    if (mIsSymbolLocked) {
                        mIsSymbolLocked = false
                        mIsSymbol = false
                    } else if (mIsSymbol) {
                        mIsSymbolLocked = true
                    } else {
                        mIsSymbol = true
                    }
                    mIsShifted = mIsShiftLocked && !mIsSymbol
                    mIsControl = false
                    updateKeys()
                }
                KeyConfig.CODE_ABC -> {
                    mIsSymbol = false
                    mIsSymbolLocked = false
                    mIsControl = false
                    mIsShifted = mIsShiftLocked
                    updateKeys()
                }
                KeyConfig.CODE_TAB -> {
                    if (mIsControl) {
                        mInputService?.handleCtrlKey(KeyEvent.KEYCODE_TAB)
                    } else {
                        mInputService?.handleTab(mIsShifted)
                    }
                    resetModifiers()
                }
                KeyConfig.CODE_ESC -> {
                    mInputService?.handleEscape()
                    resetModifiers()
                }
                KeyConfig.CODE_LEFT -> {
                    mInputService?.handleDpad(KeyEvent.KEYCODE_DPAD_LEFT)
                    resetModifiers()
                }
                KeyConfig.CODE_RIGHT -> {
                    mInputService?.handleDpad(KeyEvent.KEYCODE_DPAD_RIGHT)
                    resetModifiers()
                }
                KeyConfig.CODE_UP -> {
                    mInputService?.handleDpad(KeyEvent.KEYCODE_DPAD_UP)
                    resetModifiers()
                }
                KeyConfig.CODE_DOWN -> {
                    mInputService?.handleDpad(KeyEvent.KEYCODE_DPAD_DOWN)
                    resetModifiers()
                }
                KeyConfig.CODE_BACKSPACE -> {
                    if (mIsControl) {
                        mInputService?.handleCtrlKey(KeyEvent.KEYCODE_DEL)
                    } else {
                        mInputService?.handleBackspace()
                    }
                    resetModifiers()
                }
                KeyConfig.CODE_ENTER -> {
                    if (mIsControl) {
                        mInputService?.handleCtrlKey(KeyEvent.KEYCODE_ENTER)
                    } else {
                        mInputService?.handleEnter()
                    }
                    resetModifiers()
                }
                KeyConfig.CODE_SPACE -> {
                    if (mIsControl) {
                        mInputService?.handleCtrlKey(KeyEvent.KEYCODE_SPACE)
                    } else {
                        mInputService?.processKey(' '.code)
                    }
                    resetModifiers()
                }
            }
        } else {
            val key = config.label
            if (!key.isNullOrEmpty()) {
                if (mCurrentKeyboardView is EmojiKeyboardView) {
                    mInputService?.commitText(key, 1)
                    resetModifiers()
                } else if (key.length == 1) {
                    if (mIsControl) {
                        val keyCode = getKeyCode(key[0])
                        if (keyCode != KeyEvent.KEYCODE_UNKNOWN) {
                            mInputService?.handleCtrlKey(keyCode)
                        }
                        mIsControl = false
                        mIsShifted = mIsShiftLocked
                        updateKeys()
                    } else {
                        var c = key[0]
                        if (mIsShifted) {
                            c = c.uppercaseChar()
                        }
                        mInputService?.processKey(c.code)
                        resetModifiers()
                    }
                } else {
                    mInputService?.commitText(key, 1)
                    resetModifiers()
                }
            }
        }
    }

    /**
     * 文字から KeyEvent のキーコードを取得します（Ctrl用）。
     */
    private fun getKeyCode(c: Char): Int {
        val lower = c.lowercaseChar()
        if (lower in 'a'..'z') {
            return KeyEvent.KEYCODE_A + (lower - 'a')
        }
        return when (lower) {
            '[' -> KeyEvent.KEYCODE_LEFT_BRACKET
            ']' -> KeyEvent.KEYCODE_RIGHT_BRACKET
            '\\' -> KeyEvent.KEYCODE_BACKSLASH
            '/' -> KeyEvent.KEYCODE_SLASH
            ',' -> KeyEvent.KEYCODE_COMMA
            '.' -> KeyEvent.KEYCODE_PERIOD
            else -> KeyEvent.KEYCODE_UNKNOWN
        }
    }

    /**
     * 候補ボタンがタップされた際の処理。
     * ボタンの Tag に格納されたインデックスを取得し、InputService へ通知します。
     *
     * @param v クリックされた候補 Button
     */
    private fun onClickCandidateButton(v: View) {
        if (mHapticEnabled) {
            v.isHapticFeedbackEnabled = true
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        val index = v.tag as Int
        mInputService?.pickCandidateViewManually(index)
    }

    private fun toggleExpanded() {
        mIsExpanded = !mIsExpanded
        updateExpansionState()
    }

    private fun updateExpansionState() {
        val screenHeight = resources.displayMetrics.heightPixels
        val screenWidth = resources.displayMetrics.widthPixels
        val expectedKeyboardHeight = if ("stroke" == mKeyboardType) {
            val baseSize = min(screenWidth, screenHeight)
            (baseSize * mStrokeWidthScale).toInt() / 2
        } else {
            mAdjustedButtonHeight * mRowCount
        }

        if (mIsExpanded) {
            mKeyboardLayout.visibility = GONE
            mCandidateExpandedScroll?.let { scroll ->
                val lp = scroll.layoutParams
                lp.height = expectedKeyboardHeight
                scroll.layoutParams = lp
                scroll.visibility = VISIBLE

                // 展開時に現在選択中の候補位置へあらかじめスクロールして先頭に表示
                scroll.post {
                    val buttons = mCandidateButton
                    val flexbox = mCandidateExpandedFlexbox
                    if (buttons != null && flexbox != null) {
                        var selectedIdx = 0
                        for (i in buttons.indices) {
                            if (buttons[i].isSelected) {
                                selectedIdx = i
                                break
                            }
                        }
                        val selectedChip = flexbox.getChildAt(selectedIdx)
                        if (selectedChip != null) {
                            val chipTop = selectedChip.top + flexbox.top
                            val density = resources.displayMetrics.density
                            scroll.scrollTo(0, max(0, chipTop - (8 * density).toInt()))
                        }
                    }
                }
            }
            mBtnExpandCandidates?.text = "▲"
        } else {
            mKeyboardLayout.visibility = if (PrefKeys.KEYBOARD_TYPE_NONE == mKeyboardType) GONE else VISIBLE
            mCandidateExpandedScroll?.visibility = GONE
            mBtnExpandCandidates?.text = "▼"
        }
        requestLayout()
    }

    /**
     * 候補表示エリアの内容を完全にクリアします。
     */
    private fun clearCandidates() {
        mCandidatesLayout?.removeAllViews()
        mCandidateExpandedFlexbox?.removeAllViews()
        mCandidateButton = null
    }

    /**
     * InputView 内の候補ボタン（1行表示およびフレックス表示共通）を生成します。
     *
     * @param parent 追加先のコンテナレイアウト
     * @param index 候補のインデックス
     * @param text 表示するラベルテキスト
     * @param isUserDict ユーザー辞書由来の候補かどうか
     * @return 生成された Button
     */
    private fun createCandidateButton(
        parent: ViewGroup,
        index: Int,
        text: String,
        isUserDict: Boolean
    ): Button {
        val b = LayoutInflater.from(context)
            .inflate(R.layout.candidate_inputview_chip_item, parent, false) as Button
        b.setTextSize(TypedValue.COMPLEX_UNIT_PX, mAdjustedCandidateTextSize)
        if (mAdjustedCandidateHeight > 0) {
            b.minHeight = mAdjustedCandidateHeight
        }
        b.text = text
        if (isUserDict) {
            b.setTextColor(ContextCompat.getColor(context, R.color.candidate_user_dict_fg))
        }
        b.setOnClickListener(this::onClickCandidateButton)
        b.tag = index
        return b
    }

    /**
     * 指定された候補リストに基づいて、候補表示エリアにボタンを生成・配置します。
     * 生成後、最初の候補を選択（ハイライト）状態にします。
     *
     * @param candidates 表示する候補文字列のリスト
     */
    fun setCandidates(candidates: List<String>?) {
        clearCandidates()
        if (candidates == null || mCandidatesLayout == null || mCandidateExpandedFlexbox == null) {
            return
        }

        val buttons = Array(candidates.size) { i ->
            val text = candidates[i]
            val b = createCandidateButton(mCandidatesLayout, i, text, false)
            mCandidatesLayout.addView(b)

            val chip = createCandidateButton(mCandidateExpandedFlexbox, i, text, false)
            mCandidateExpandedFlexbox.addView(chip)
            b
        }
        mCandidateButton = buttons
        selectCandidate(0)
    }

    /**
     * 詳細な候補情報（ユーザー辞書フラグ等を含む）を元にボタンを生成します。
     *
     * @param candidates 候補オブジェクトのリスト
     */
    fun setCandidateObjects(candidates: List<Candidate>?) {
        clearCandidates()
        if (candidates == null || mCandidatesLayout == null || mCandidateExpandedFlexbox == null) {
            return
        }

        val filtered = ArrayList<Candidate>()
        val seen = HashSet<String>()
        for (c in candidates) {
            var label = c.candidate
            if (mShowAnnotation && !c.annotation.isNullOrEmpty()) {
                label += ";${c.annotation}"
            }
            if (seen.add(label)) {
                filtered.add(c)
            }
        }

        val buttons = Array(filtered.size) { i ->
            val c = filtered[i]
            var label = c.candidate
            if (mShowAnnotation && !c.annotation.isNullOrEmpty()) {
                label += ";${c.annotation}"
            }

            val b = createCandidateButton(mCandidatesLayout, i, label, c.isUserDict)
            mCandidatesLayout.addView(b)

            val chip = createCandidateButton(mCandidateExpandedFlexbox, i, label, c.isUserDict)
            mCandidateExpandedFlexbox.addView(chip)
            b
        }
        mCandidateButton = buttons
        selectCandidate(0)
    }

    /**
     * 指定されたインデックスの候補を視覚的に選択状態（ハイライト）にします。
     * また、選択された候補が画面中央に来るようにスクロール位置を調整します。
     *
     * @param index 選択する候補のインデックス
     */
    fun selectCandidate(index: Int) {
        val buttons = mCandidateButton
        if (buttons == null || index < 0 || index >= buttons.size) {
            return
        }
        mCandidatesView?.post {
            val currentButtons = mCandidateButton ?: return@post
            if (index >= currentButtons.size) return@post
            for (button in currentButtons) {
                button.isSelected = false
            }
            val selectedButton = currentButtons[index]
            selectedButton.isSelected = true

            val buttonLeft = selectedButton.left
            val buttonWidth = selectedButton.width
            val viewWidth = mCandidatesView.width
            val scrollToX = buttonLeft + (buttonWidth / 2) - (viewWidth / 2)
            mCandidatesView.scrollTo(scrollToX, 0)

            val flexbox = mCandidateExpandedFlexbox
            val scroll = mCandidateExpandedScroll
            if (flexbox != null && scroll != null) {
                for (i in 0 until flexbox.childCount) {
                    flexbox.getChildAt(i).isSelected = (i == index)
                }
                val selectedChip = flexbox.getChildAt(index)
                if (selectedChip != null) {
                    val density = resources.displayMetrics.density
                    val padding = (8 * density).toInt()
                    val chipTop = selectedChip.top + flexbox.top
                    val chipBottom = chipTop + selectedChip.height

                    val scrollY = scroll.scrollY
                    val viewHeight = scroll.height

                    if (viewHeight > 0) {
                        if (chipTop < scrollY + padding) {
                            scroll.smoothScrollTo(0, max(0, chipTop - padding))
                        } else if (chipBottom > scrollY + viewHeight - padding) {
                            scroll.smoothScrollTo(0, chipBottom - viewHeight + padding)
                        }
                    }
                }
            }
        }
    }

    /**
     * 候補表示エリアを可視化します。
     * フローティング候補表示が有効な場合は候補エリアを非表示 (GONE) にします。
     */
    fun showCandidatesView() {
        if (mInputService != null && mInputService.isFloatingCandidateEnabled()) {
            mCandidateBarLayout?.visibility = GONE
            mCandidatesView?.visibility = GONE
            mBtnExpandCandidates?.visibility = GONE
            mCandidateExpandedScroll?.visibility = GONE
            mKeyboardLayout.visibility = if (PrefKeys.KEYBOARD_TYPE_NONE == mKeyboardType) GONE else VISIBLE
            return
        }
        mCandidateBarLayout?.visibility = VISIBLE
        mCandidatesView?.visibility = VISIBLE
        mBtnExpandCandidates?.visibility = VISIBLE
        updateExpansionState()
    }

    /**
     * 候補表示エリアを非表示にします。
     * 「候補バーを常に表示」が有効な場合、候補がない状態でも候補バーを表示状態 (VISIBLE) に保ちます。
     */
    fun hideCandidatesView() {
        mIsExpanded = false
        val showBarWhenEmpty = mKeepCandidateBarVisible &&
            "none" != mKeyboardType &&
            (mInputService == null || !mInputService.isFloatingCandidateEnabled())

        val barVisibility = if (showBarWhenEmpty) VISIBLE else GONE
        mCandidateBarLayout?.visibility = barVisibility
        mCandidatesView?.visibility = barVisibility
        mBtnExpandCandidates?.visibility = GONE
        mCandidateExpandedScroll?.visibility = GONE

        mKeyboardLayout.visibility = if (PrefKeys.KEYBOARD_TYPE_NONE == mKeyboardType) GONE else VISIBLE
        updateExpansionState()
    }

    fun hideFloatingCandidates() {
        hideFullWidthCandidatePopup()
    }

    fun hideFullWidthCandidatePopup() {
        val popup = mCandidatePopup
        if (popup != null && popup.isShowing) {
            try {
                popup.dismiss()
            } catch (_: Exception) {
            }
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        hideFullWidthCandidatePopup()
    }

    fun updateCandidatePopupPosition() {
        val popup = mCandidatePopup
        if (popup == null || !popup.isShowing) {
            return
        }
        if (mInputService != null && mInputService.isCursorInvisible()) {
            try {
                popup.dismiss()
            } catch (_: Exception) {
            }
            return
        }

        val coordsAndSize = calculateCandidatePopupScreenCoordinates(popup.contentView)
        showPopupAtScreenLocationWithSize(
            popup,
            coordsAndSize[0],
            coordsAndSize[1],
            resources.displayMetrics.widthPixels,
            coordsAndSize[2]
        )
    }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun getStatusBarHeight(): Int {
        val insets = ViewCompat.getRootWindowInsets(this)
        if (insets != null) {
            val statusBars = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            if (statusBars.top > 0) {
                return statusBars.top
            }
        }
        val resourceId = resources.getIdentifier("status_bar_height", "dimen", "android")
        if (resourceId > 0) {
            return resources.getDimensionPixelSize(resourceId)
        }
        return 0
    }

    private fun calculateTopMaxHeight(contentView: View): Int {
        val header = contentView.findViewById<View>(R.id.candidate_header)
        val headerHeight = if (header != null && header.visibility == VISIBLE) header.measuredHeight else 0

        val flexbox = contentView.findViewById<FlexboxLayout>(R.id.candidate_flexbox)
        var rowHeight = 0
        if (flexbox != null && flexbox.childCount > 0) {
            for (i in 0 until flexbox.childCount) {
                val child = flexbox.getChildAt(i)
                val h = child.measuredHeight
                if (h > rowHeight) {
                    rowHeight = h
                }
            }
            if (rowHeight == 0) {
                rowHeight = (40 * resources.displayMetrics.density).toInt()
            }
            val firstChild = flexbox.getChildAt(0)
            if (firstChild != null && firstChild.layoutParams is MarginLayoutParams) {
                val lp = firstChild.layoutParams as MarginLayoutParams
                rowHeight += lp.topMargin + lp.bottomMargin
            } else {
                rowHeight += (6 * resources.displayMetrics.density).toInt()
            }
        } else {
            rowHeight = (44 * resources.displayMetrics.density).toInt()
        }

        // 4 rows of chips + header + padding
        return headerHeight + (4 * rowHeight) + (16 * resources.displayMetrics.density).toInt()
    }

    private fun calculateCandidatePopupScreenCoordinates(contentView: View): IntArray {
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels
        val density = resources.displayMetrics.density
        val margin = (2 * density).toInt()

        var keyboardTop = screenHeight
        if (isShown) {
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            if (loc[1] > 0) {
                keyboardTop = loc[1]
            }
        }

        val cursorTop = mInputService?.getCursorTop() ?: 0f
        val cursorBottom = mInputService?.getCursorBottom() ?: 0f

        // カーソル座標が未取得（0,0 または NaN）の場合のフォールバック処理
        if ((cursorTop == 0f && cursorBottom == 0f) || cursorTop.isNaN() || cursorBottom.isNaN()) {
            contentView.measure(
                MeasureSpec.makeMeasureSpec(screenWidth, MeasureSpec.EXACTLY),
                MeasureSpec.UNSPECIFIED
            )
            val measuredContentHeight = contentView.measuredHeight
            val statusBarHeight = getStatusBarHeight()
            val maxAllowedHeight = max((40 * density).toInt(), keyboardTop - statusBarHeight - margin)
            val finalPopupHeight = min(measuredContentHeight, maxAllowedHeight)

            val targetX = 0
            val targetY = max(statusBarHeight, keyboardTop - finalPopupHeight - margin)
            return intArrayOf(targetX, targetY, finalPopupHeight)
        }

        val caretTop = min(cursorTop, cursorBottom)
        val caretBottom = max(cursorTop, cursorBottom)

        val statusBarHeight = getStatusBarHeight()
        val spaceTop = max(0, caretTop.toInt() - statusBarHeight - margin)
        val spaceBottom = max(0, keyboardTop - caretBottom.toInt() - margin)

        val useTop = spaceTop >= spaceBottom
        val chosenSpace = if (useTop) spaceTop else spaceBottom

        contentView.measure(
            MeasureSpec.makeMeasureSpec(screenWidth, MeasureSpec.EXACTLY),
            MeasureSpec.UNSPECIFIED
        )
        val measuredContentHeight = contentView.measuredHeight

        val allowedMaxHeight = if (useTop) {
            val max4LinesHeight = calculateTopMaxHeight(contentView)
            min(chosenSpace, max4LinesHeight)
        } else {
            max((40 * density).toInt(), chosenSpace)
        }

        val finalPopupHeight = min(measuredContentHeight, allowedMaxHeight)

        val targetX = 0
        var targetY = if (useTop) {
            caretTop.toInt() - finalPopupHeight - margin
        } else {
            caretBottom.toInt() + margin
        }

        targetY = max(statusBarHeight, min(targetY, max(statusBarHeight, keyboardTop - finalPopupHeight)))

        return intArrayOf(targetX, targetY, finalPopupHeight)
    }

    private fun showPopupAtScreenLocationWithSize(
        popup: PopupWindow?,
        screenX: Int,
        screenY: Int,
        width: Int,
        height: Int
    ) {
        val anchor = rootView ?: this

        if (anchor.windowToken == null || !anchor.isAttachedToWindow) {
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

        val x = screenX - loc[0]
        val y = screenY - loc[1]

        try {
            if (popup.isShowing) {
                popup.update(x, y, width, height)
            } else {
                popup.isClippingEnabled = false
                popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
                popup.update(x, y, width, height)
            }
        } catch (_: Exception) {
        }
    }

    fun navigateCandidateFlexbox2D(dRow: Int, dCol: Int) {
        val popup = mCandidatePopup
        if (popup == null || !popup.isShowing) {
            return
        }
        val popupView = popup.contentView ?: return
        val flexbox = popupView.findViewById<FlexboxLayout>(R.id.candidate_flexbox)
        if (flexbox == null || flexbox.childCount == 0) return

        val count = flexbox.childCount
        val currentIdx = mInputService?.getCurrentCandidateIndex() ?: 0

        if (dCol != 0) {
            val nextIdx = currentIdx + if (dCol > 0) 1 else -1
            if (nextIdx in 0 until count) {
                mInputService?.setCandidateIndex(nextIdx)
            }
            return
        }

        if (dRow != 0) {
            val currentChip = flexbox.getChildAt(currentIdx) ?: return

            val currX = currentChip.left + currentChip.width / 2
            val currY = currentChip.top + currentChip.height / 2
            val chipHeight = currentChip.height

            var bestIndex = -1
            var minDistance = Double.MAX_VALUE

            for (i in 0 until count) {
                if (i == currentIdx) continue
                val targetChip = flexbox.getChildAt(i) ?: continue

                val targetX = targetChip.left + targetChip.width / 2
                val targetY = targetChip.top + targetChip.height / 2

                val isCorrectVerticalDirection = if (dRow > 0) {
                    targetY >= currY + chipHeight * 0.4f
                } else {
                    targetY <= currY - chipHeight * 0.4f
                }

                if (isCorrectVerticalDirection) {
                    val dy = abs(targetY - currY)
                    val dx = abs(targetX - currX)
                    val distance = (dy * dy) + (dx * dx * 2.5)

                    if (distance < minDistance) {
                        minDistance = distance
                        bestIndex = i
                    }
                }
            }

            if (bestIndex != -1) {
                mInputService?.setCandidateIndex(bestIndex)
            } else {
                if (dRow > 0 && currentIdx < count - 1) {
                    mInputService?.setCandidateIndex(count - 1)
                } else if (dRow < 0 && currentIdx > 0) {
                    mInputService?.setCandidateIndex(0)
                }
            }
        }
    }

    fun showCandidateFlexboxPopup(header: String?, items: List<String>?, selectedIdx: Int) {
        val screenWidth = resources.displayMetrics.widthPixels

        var popupView: View? = null
        val existingPopup = mCandidatePopup
        if (existingPopup != null && existingPopup.isShowing) {
            val current = existingPopup.contentView
            if (current != null && current.findViewById<View>(R.id.candidate_flexbox) != null) {
                popupView = current
            }
        }

        if (popupView == null) {
            val inflater = LayoutInflater.from(context)
            popupView = inflater.inflate(R.layout.candidate_floating, null)

            if (mCandidatePopup != null && mCandidatePopup!!.isShowing) {
                mCandidatePopup!!.contentView = popupView
            } else {
                mCandidatePopup = PopupWindow(popupView, screenWidth, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    isFocusable = false
                    animationStyle = 0
                }
            }
        }

        val finalPopupView = popupView!!
        val headerView = finalPopupView.findViewById<TextView>(R.id.candidate_header)
        val flexbox = finalPopupView.findViewById<FlexboxLayout>(R.id.candidate_flexbox)

        if (headerView != null) {
            if (!header.isNullOrEmpty()) {
                headerView.visibility = VISIBLE
                headerView.text = header
            } else {
                headerView.visibility = GONE
            }
        }

        if (flexbox != null && items != null) {
            val sameSize = flexbox.childCount == items.size
            if (sameSize) {
                for (i in items.indices) {
                    val child = flexbox.getChildAt(i)
                    if (child is TextView) {
                        child.text = items[i]
                        child.isSelected = (i == selectedIdx)
                    }
                }
                scrollToSelectedChip(finalPopupView, flexbox, selectedIdx)
            } else {
                flexbox.removeAllViews()
                val inflater = LayoutInflater.from(context)
                for (i in items.indices) {
                    val chip = inflater.inflate(R.layout.candidate_floating_chip_item, flexbox, false) as TextView
                    chip.text = items[i]
                    val index = i
                    chip.setOnClickListener {
                        mInputService?.pickCandidateViewManually(index)
                    }
                    chip.isSelected = (i == selectedIdx)
                    flexbox.addView(chip)
                }

                flexbox.viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
                    override fun onGlobalLayout() {
                        flexbox.viewTreeObserver.removeOnGlobalLayoutListener(this)
                        scrollToSelectedChip(finalPopupView, flexbox, selectedIdx)
                    }
                })
            }
        }

        val coordsAndSize = calculateCandidatePopupScreenCoordinates(finalPopupView)
        showPopupAtScreenLocationWithSize(
            mCandidatePopup,
            coordsAndSize[0],
            coordsAndSize[1],
            screenWidth,
            coordsAndSize[2]
        )
    }

    private fun scrollToSelectedChip(popupView: View, flexbox: FlexboxLayout, selectedIdx: Int) {
        if (selectedIdx < 0 || selectedIdx >= flexbox.childCount) {
            return
        }
        val scroll = popupView.findViewById<ScrollView>(R.id.candidate_scroll)
        val selectedChip = flexbox.getChildAt(selectedIdx)
        if (scroll != null && selectedChip != null) {
            val density = resources.displayMetrics.density
            val padding = (8 * density).toInt()

            val chipTop = selectedChip.top + flexbox.top
            val chipBottom = chipTop + selectedChip.height

            val scrollY = scroll.scrollY
            val viewHeight = scroll.height

            if (viewHeight <= 0) {
                scroll.post { scrollToSelectedChip(popupView, flexbox, selectedIdx) }
                return
            }

            if (chipTop - padding < scrollY) {
                scroll.smoothScrollTo(0, max(0, chipTop - padding))
            } else if (chipBottom + padding > (scrollY + viewHeight)) {
                scroll.smoothScrollTo(0, chipBottom + padding - viewHeight)
            }
        }
    }
}
