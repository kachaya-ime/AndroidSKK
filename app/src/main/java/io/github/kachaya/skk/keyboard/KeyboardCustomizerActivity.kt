package io.github.kachaya.skk.keyboard

import android.content.ClipData
import android.content.ClipDescription
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.DragEvent
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import com.google.android.flexbox.FlexboxLayout
import com.google.android.material.tabs.TabLayout
import io.github.kachaya.skk.R
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

/**
 * キーボード配列のカスタマイズ（ドラッグ＆ドロップ編集）を行うためのアクティビティです。
 *
 * 画面上部に編集中のレイアウトプレビュー、中央に操作メニュー（保存・初期化）、
 * 下部にキーのパレットを表示します。パレットは「機能」「英数」「記号」をタブで切り替えて使用します。
 */
class KeyboardCustomizerActivity : AppCompatActivity() {

    private var mTargetPrefKey: String = "custom_qwerty_layout"

    private lateinit var mPreviewContainer: LinearLayout
    private lateinit var mDeleteZone: View
    private lateinit var mPaletteSpecial: FlexboxLayout
    private lateinit var mPaletteAlpha: FlexboxLayout
    private lateinit var mPaletteOther: FlexboxLayout
    private lateinit var mPaletteTabs: TabLayout

    private val mUsedChars = HashSet<String>()

    private enum class EditMode { NORMAL, SHIFT, SYMBOL }

    private var mEditMode = EditMode.NORMAL

    private val mLayoutBuffers = HashMap<EditMode, String?>()
    private var mHapticEnabled: Boolean = true
    private lateinit var mInsertionIndicator: View

    private val mBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
        ::backupLayout
    )

    private val mRestoreLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
        ::restoreLayout
    )

    private fun loadDefaultLayouts() {
        DEFAULT_LAYOUTS.clear()
        DEFAULT_LAYOUTS["custom_qwerty_layout_normal"] = DefaultLayouts.get(this, "custom_qwerty_layout_normal")
        DEFAULT_LAYOUTS["custom_qwerty_layout_shift"] = DefaultLayouts.get(this, "custom_qwerty_layout_shift")
        DEFAULT_LAYOUTS["custom_qwerty_layout_symbol"] = DefaultLayouts.get(this, "custom_qwerty_layout_symbol")
        DEFAULT_LAYOUTS["custom_tablet_layout_normal"] = DefaultLayouts.get(this, "custom_tablet_layout_normal")
        DEFAULT_LAYOUTS["custom_tablet_layout_shift"] = DefaultLayouts.get(this, "custom_tablet_layout_shift")
        DEFAULT_LAYOUTS["combined_symbols"] = DefaultLayouts.get(this, "combined_symbols")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadDefaultLayouts()
        setContentView(R.layout.activity_keyboard_customizer)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        mTargetPrefKey = intent.getStringExtra(EXTRA_PREF_KEY) ?: "custom_qwerty_layout"

        intent.getStringExtra(EXTRA_TITLE)?.let { setTitle(it) }

        mPreviewContainer = findViewById(R.id.keyboard_preview_container)
        mDeleteZone = findViewById(R.id.delete_zone)
        mPaletteSpecial = findViewById(R.id.key_palette_special)
        mPaletteAlpha = findViewById(R.id.key_palette_alpha)
        mPaletteOther = findViewById(R.id.key_palette_other)
        mPaletteTabs = findViewById(R.id.palette_tabs)

        mPaletteTabs.addTab(mPaletteTabs.newTab().setText("機能"))
        mPaletteTabs.addTab(mPaletteTabs.newTab().setText("英字"))
        mPaletteTabs.addTab(mPaletteTabs.newTab().setText("数字・記号"))

        mPaletteTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                updatePaletteVisibility(tab.position)
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}

            override fun onTabReselected(tab: TabLayout.Tab) {}
        })

        val modeSelector = findViewById<RadioGroup>(R.id.mode_selector)
        if (LayoutManager.isSymbolBar(mTargetPrefKey)) {
            modeSelector.visibility = View.GONE
        } else if (!LayoutManager.hasSymbolMode(mTargetPrefKey)) {
            findViewById<View>(R.id.radio_symbol).visibility = View.GONE
        }

        modeSelector.setOnCheckedChangeListener { _, checkedId ->
            // 現在のモードのレイアウトをバッファに保存
            mLayoutBuffers[mEditMode] = serializeLayout()

            when (checkedId) {
                R.id.radio_normal -> mEditMode = EditMode.NORMAL
                R.id.radio_shift -> mEditMode = EditMode.SHIFT
                R.id.radio_symbol -> mEditMode = EditMode.SYMBOL
            }

            // 新しいモードのレイアウトを表示
            renderKeyboard(mLayoutBuffers[mEditMode])
            updateUsedChars()
            setupPalette()
        }

        mHapticEnabled = PreferenceManager.getDefaultSharedPreferences(this)
            .getBoolean("haptic_feedback", true)

        // 挿入位置を示すインジケーターの初期化
        mInsertionIndicator = View(this).apply {
            setBackgroundColor(0x6633B5E5) // 半透明の青色で挿入箇所を強調
        }

        mDeleteZone.setOnDragListener { _, event ->
            if (event.action == DragEvent.ACTION_DROP) {
                val draggedView = event.localState as? View
                val parent = draggedView?.parent as? ViewGroup
                if (parent != null) {
                    parent.removeView(draggedView)
                    refreshAllViews()
                }
                return@setOnDragListener true
            }
            true
        }

        loadLayout()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.keyboard_customizer_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            R.id.action_save -> {
                saveLayout()
                true
            }
            R.id.action_backup -> {
                val fileName = when (mTargetPrefKey) {
                    "combined_symbols" -> "skk_symbol_layout.json"
                    "custom_tablet_layout" -> "skk_tablet_layout.json"
                    else -> "skk_qwerty_layout.json"
                }
                mBackupLauncher.launch(fileName)
                true
            }
            R.id.action_restore -> {
                mRestoreLauncher.launch(arrayOf("application/json", "text/plain"))
                true
            }
            R.id.action_reset -> {
                resetToDefault()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun refreshAllViews() {
        val current = serializeLayout()
        if ("combined_symbols" == mTargetPrefKey) {
            mLayoutBuffers[EditMode.NORMAL] = current
            renderKeyboard(current)
        } else {
            mLayoutBuffers[mEditMode] = current
            renderKeyboard(current)
        }
        updateUsedChars()
        setupPalette()
    }

    private fun updateUsedChars() {
        mUsedChars.clear()
        // mLayoutBuffers に保持されている全モードのレイアウトを走査して使用中の文字を特定する
        for (layoutStr in mLayoutBuffers.values) {
            if (layoutStr == null) continue
            val layout = KeyConfig.layoutFromAnyString(layoutStr)
            for (row in layout) {
                for (cfg in row) {
                    mUsedChars.add(cfg.label)
                }
            }
        }
    }

    private fun loadLayout() {
        mPreviewContainer.removeAllViews()

        if ("combined_symbols" == mTargetPrefKey) {
            val layoutStr = LayoutManager.loadLayout(
                this,
                "custom_symbols_layout",
                DEFAULT_LAYOUTS["combined_symbols"]
            )
            mLayoutBuffers[EditMode.NORMAL] = layoutStr
            renderKeyboard(layoutStr)
        } else {
            // 各モードのレイアウトを読み込む
            loadIndependentLayout(EditMode.NORMAL, "_normal")
            loadIndependentLayout(EditMode.SHIFT, "_shift")
            loadIndependentLayout(EditMode.SYMBOL, "_symbol")

            renderKeyboard(mLayoutBuffers[mEditMode])
        }
        updateUsedChars()
        setupPalette()
    }

    private fun loadIndependentLayout(mode: EditMode, suffix: String) {
        val key = mTargetPrefKey + suffix
        val defaultVal = DEFAULT_LAYOUTS[key] ?: ""

        val saved = LayoutManager.loadLayout(this, key, defaultVal)
        mLayoutBuffers[mode] = saved
    }

    private fun renderKeyboard(layoutStr: String?) {
        if (layoutStr == null) {
            return
        }
        renderKeyboard(KeyConfig.layoutFromAnyString(layoutStr))
    }

    private fun renderKeyboard(layout: Array<Array<KeyConfig>>?) {
        mPreviewContainer.removeAllViews()
        // レイアウトが空の場合は、編集を可能にするため空の行を1つ作成する
        val effectiveLayout = if (layout.isNullOrEmpty()) {
            arrayOf(emptyArray())
        } else {
            layout
        }

        for (rowConfigs in effectiveLayout) {
            val rowLayout = createRowLayout()
            if (rowConfigs.isEmpty()) {
                val tv = TextView(this).apply {
                    text = "ここへキーをドラッグして追加"
                    setTextColor(Color.LTGRAY)
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    tag = "placeholder"
                }
                rowLayout.addView(tv)
            } else {
                for (config in rowConfigs) {
                    rowLayout.addView(createKeyView(config, true))
                }
            }
            mPreviewContainer.addView(rowLayout)
        }
    }

    private fun createRowLayout(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                resources.getDimension(R.dimen.button_height).toInt()
            )
            setOnDragListener(RowDragListener())
        }
    }

    private fun createKeyView(config: KeyConfig, isInKeyboard: Boolean): View {
        val density = resources.displayMetrics.density

        // パレット用の10等分幅計算
        var paletteItemWidth = 0
        val paletteMargin = 0
        if (!isInKeyboard) {
            val screenWidth = resources.displayMetrics.widthPixels
            val totalPadding = (24 * density).toInt()
            val scrollbarWidth = (4 * density).toInt()
            val availableWidth = screenWidth - totalPadding - scrollbarWidth
            paletteItemWidth = availableWidth / 10
        }

        val view: View = if (config.code == KeyConfig.CODE_GAP || "GAP" == config.label) {
            // GAPキーの表示（編集画面用）
            TextView(this).apply {
                text = "Gap"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)

                if (isInKeyboard) {
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, config.weight
                    )
                    setBackgroundColor(Color.LTGRAY)
                    setTextColor(Color.GRAY)
                    alpha = 0.6f
                } else {
                    val lp = FlexboxLayout.LayoutParams(
                        paletteItemWidth,
                        resources.getDimension(R.dimen.button_height).toInt()
                    )
                    lp.setMargins(paletteMargin, paletteMargin, paletteMargin, paletteMargin)
                    layoutParams = lp
                    setBackgroundColor(Color.DKGRAY)
                    setTextColor(Color.WHITE)
                }
            }
        } else {
            // 共通ファクトリを使用してボタンを生成
            KeyViewFactory.createKeyButton(this, config).apply {
                if (isInKeyboard) {
                    minWidth = 0
                    minimumWidth = 0
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, config.weight
                    )
                } else {
                    alpha = 1.0f
                    if (mUsedChars.contains(config.label)) {
                        // すでにレイアウトにある文字は、明るい白
                        setTextColor(Color.WHITE)
                    } else {
                        // 未配置のキーは、グレー
                        setTextColor(Color.GRAY)
                    }

                    val lp = FlexboxLayout.LayoutParams(
                        paletteItemWidth,
                        resources.getDimension(R.dimen.button_height).toInt()
                    )
                    lp.setMargins(paletteMargin, paletteMargin, paletteMargin, paletteMargin)
                    layoutParams = lp
                }
            }
        }

        view.tag = config

        // タップで編集ダイアログを表示
        view.setOnClickListener { v ->
            if (mHapticEnabled) {
                v.isHapticFeedbackEnabled = true
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
            if (isInKeyboard || config.code == KeyConfig.CODE_GAP || "GAP" == config.label) {
                showKeyEditDialog(config)
            }
        }

        // ロングタップでドラッグ開始
        view.setOnLongClickListener { v ->
            if (mHapticEnabled) {
                v.isHapticFeedbackEnabled = true
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
            val item = ClipData.Item(config.toString())
            val dragData = ClipData(
                config.toString(),
                arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN),
                item
            )
            val shadow = View.DragShadowBuilder(view)
            v.startDragAndDrop(dragData, shadow, v, 0)
            if (isInKeyboard) {
                v.visibility = View.INVISIBLE
            }
            true
        }

        // キー本体のOnDragListenerは削除（行単位のRowDragListenerで一括制御し、挿入位置の視覚的フィードバックを実現するため）

        return view
    }

    private fun showKeyEditDialog(config: KeyConfig) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 20)
        }

        val isGap = config.code == KeyConfig.CODE_GAP || "GAP" == config.label
        val isSymbolBar = "combined_symbols" == mTargetPrefKey

        // 記号バー編集時は機能変更を許可しない
        val configProvider = if (!isGap && !isSymbolBar) {
            createFunctionalField(layout, config)
        } else {
            null
        }

        val editWeight = createField(layout, "ウェイト (1.0標準)", config.weight.toString()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }

        AlertDialog.Builder(this)
            .setTitle(if (isGap) "GAPの調整" else "キーの編集")
            .setView(layout)
            .setPositiveButton("OK") { _, _ ->
                try {
                    if (!isGap && configProvider != null) {
                        configProvider.applyTo(config)
                    }
                    val weight = editWeight.text.toString().toFloat()
                    if (weight > 0) {
                        config.weight = weight
                    }

                    refreshAllViews()
                } catch (_: NumberFormatException) {
                    // ignore
                }
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun interface KeyConfigProvider {
        fun applyTo(config: KeyConfig)
    }

    private fun createFunctionalField(container: LinearLayout, config: KeyConfig): KeyConfigProvider {
        val tv = TextView(this).apply {
            text = "入力文字 / 機能"
            textSize = 12f
            setPadding(0, 16, 0, 0)
        }
        container.addView(tv)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val spinner = Spinner(this)
        val funcLabels = arrayOf(
            "(文字入力)", "Shift", "Enter", "Backspace", "Space", "@!?",
            "Ctrl", "Tab", "Esc", "左移動", "右移動", "上移動", "下移動", "abc"
        )
        val funcCodes = intArrayOf(
            KeyConfig.CODE_NONE, KeyConfig.CODE_SHIFT, KeyConfig.CODE_ENTER,
            KeyConfig.CODE_BACKSPACE, KeyConfig.CODE_SPACE, KeyConfig.CODE_SYM,
            KeyConfig.CODE_CTRL, KeyConfig.CODE_TAB, KeyConfig.CODE_ESC,
            KeyConfig.CODE_LEFT, KeyConfig.CODE_RIGHT, KeyConfig.CODE_UP,
            KeyConfig.CODE_DOWN, KeyConfig.CODE_ABC
        )

        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, funcLabels)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter

        val etLabel = EditText(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f)
            hint = "表示ラベル"
            setText(config.label)
        }

        var selected = 0
        if (config.code != KeyConfig.CODE_NONE) {
            for (i in 1 until funcCodes.size) {
                if (funcCodes[i] == config.code) {
                    selected = i
                    break
                }
            }
        }
        spinner.setSelection(selected)

        // 機能が選択された時に、デフォルトのラベルをセットする
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            private var isInitial = true

            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (isInitial) {
                    isInitial = false
                    return
                }
                val code = funcCodes[position]
                if (code != KeyConfig.CODE_NONE) {
                    val defaultLabel = KeyConfig.getDefaultLabel(code)
                    if (defaultLabel.isNotEmpty()) {
                        etLabel.setText(defaultLabel)
                    }
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        row.addView(spinner)
        row.addView(etLabel)
        container.addView(row)

        return KeyConfigProvider { cfg ->
            val pos = spinner.selectedItemPosition
            cfg.code = funcCodes[pos]
            cfg.label = etLabel.text.toString()
        }
    }

    private fun createField(container: LinearLayout, label: String, value: String): EditText {
        val tv = TextView(this).apply {
            text = label
            textSize = 12f
        }
        container.addView(tv)
        val et = EditText(this).apply {
            setText(value)
        }
        container.addView(et)
        return et
    }

    private fun updatePaletteVisibility(position: Int) {
        when (position) {
            0 -> {
                mPaletteSpecial.visibility = View.VISIBLE
                mPaletteAlpha.visibility = View.GONE
                mPaletteOther.visibility = View.GONE
            }
            1 -> {
                mPaletteSpecial.visibility = View.GONE
                mPaletteAlpha.visibility = View.VISIBLE
                mPaletteOther.visibility = View.GONE
            }
            2 -> {
                mPaletteSpecial.visibility = View.GONE
                mPaletteAlpha.visibility = View.GONE
                mPaletteOther.visibility = View.VISIBLE
            }
        }
    }

    /**
     * パレット（キーのストック）を構築します。
     * 設定対象（QWERTY か記号バーか）に応じて、タブの表示やパレットの内容を動的に切り替えます。
     */
    private fun setupPalette() {
        mPaletteSpecial.removeAllViews()
        mPaletteAlpha.removeAllViews()
        mPaletteOther.removeAllViews()

        if (!LayoutManager.isSymbolBar(mTargetPrefKey)) {
            mPaletteTabs.visibility = View.VISIBLE
            val specialKeys = LayoutManager.getSpecialKeysPalette(mTargetPrefKey)
            for (config in specialKeys) {
                mPaletteSpecial.addView(createKeyView(config, false))
            }
            fillPaletteDummies(mPaletteSpecial, specialKeys.size)

            val alphaKeys = LayoutManager.getAlphaKeysPalette()
            for (config in alphaKeys) {
                mPaletteAlpha.addView(createKeyView(config, false))
            }
            fillPaletteDummies(mPaletteAlpha, alphaKeys.size)

            val symbolKeys = LayoutManager.getSymbolKeysPalette(mTargetPrefKey)
            for (config in symbolKeys) {
                mPaletteOther.addView(createKeyView(config, false))
            }
            fillPaletteDummies(mPaletteOther, symbolKeys.size)

            updatePaletteVisibility(mPaletteTabs.selectedTabPosition)
        } else {
            mPaletteTabs.visibility = View.GONE
            mPaletteSpecial.visibility = View.GONE
            mPaletteAlpha.visibility = View.GONE
            mPaletteOther.visibility = View.VISIBLE // 記号バー編集時は常に記号パレットを表示

            val symbolBarKeys = LayoutManager.getSymbolKeysPalette(mTargetPrefKey)
            for (config in symbolBarKeys) {
                mPaletteOther.addView(createKeyView(config, false))
            }
            fillPaletteDummies(mPaletteOther, symbolBarKeys.size)
        }
    }

    /**
     * パレットの各行が中途半端な数で終わった際、左寄せを維持するために不可視のダミービューを挿入します。
     *
     * @param palette 対象の FlexboxLayout
     * @param currentCount 現在の実体キーの数
     */
    private fun fillPaletteDummies(palette: FlexboxLayout, currentCount: Int) {
        val remainder = currentCount % 10
        if (remainder == 0) {
            return
        }
        val dummiesNeeded = 10 - remainder

        val density = resources.displayMetrics.density
        val screenWidth = resources.displayMetrics.widthPixels
        val totalPadding = (24 * density).toInt()
        val scrollbarWidth = (4 * density).toInt()
        val availableWidth = screenWidth - totalPadding - scrollbarWidth
        val paletteItemWidth = availableWidth / 10

        for (i in 0 until dummiesNeeded) {
            val dummy = View(this).apply {
                layoutParams = FlexboxLayout.LayoutParams(
                    paletteItemWidth,
                    resources.getDimension(R.dimen.button_height).toInt()
                )
                visibility = View.INVISIBLE
            }
            palette.addView(dummy)
        }
    }

    /**
     * 現在プレビューコンテナに配置されているキー構成を JSON 文字列にシリアライズします。
     *
     * @return レイアウトを表す JSON 文字列
     */
    private fun serializeLayout(): String {
        val layout = serializeLayoutToConfigs()
        val arr = Array(layout.size) { i -> layout[i].toTypedArray() }
        return KeyConfig.layoutToJsonString(arr)
    }

    /**
     * 編集したキーボードレイアウトを内部ストレージへ保存します。
     *
     * 通常モード、シフトモード、記号モードのすべてのバッファを永続化し、
     * 更新日時を SharedPreferences に記録することで IME 本体へ変更を通知します。
     */
    private fun saveLayout() {
        if (LayoutManager.isSymbolBar(mTargetPrefKey)) {
            LayoutManager.saveLayout(this, "custom_symbols_layout", serializeLayout())
        } else {
            // 現在の編集内容をバッファに反映
            mLayoutBuffers[mEditMode] = serializeLayout()

            // 全モード（通常・シフト・記号）を一括で保存
            LayoutManager.saveLayout(this, "${mTargetPrefKey}_normal", mLayoutBuffers[EditMode.NORMAL])
            LayoutManager.saveLayout(this, "${mTargetPrefKey}_shift", mLayoutBuffers[EditMode.SHIFT])
            if (LayoutManager.hasSymbolMode(mTargetPrefKey)) {
                LayoutManager.saveLayout(this, "${mTargetPrefKey}_symbol", mLayoutBuffers[EditMode.SYMBOL])
            }
        }

        // 変更を通知するために SharedPreferences を更新
        PreferenceManager.getDefaultSharedPreferences(this).edit()
            .putLong(LayoutManager.PREF_LAYOUT_UPDATED, System.currentTimeMillis())
            .apply()

        Toast.makeText(this, "配置を保存しました", Toast.LENGTH_SHORT).show()
    }

    private fun serializeLayoutToConfigs(): List<List<KeyConfig>> {
        val layout = ArrayList<List<KeyConfig>>()
        for (idx in 0 until mPreviewContainer.childCount) {
            val rowLayout = mPreviewContainer.getChildAt(idx) as? LinearLayout ?: continue
            val rowConfigs = ArrayList<KeyConfig>()
            for (j in 0 until rowLayout.childCount) {
                val v = rowLayout.getChildAt(j)
                if (v === mInsertionIndicator || "placeholder" == v.tag) continue
                val config = v.tag as? KeyConfig
                if (config != null) {
                    rowConfigs.add(config)
                }
            }
            layout.add(rowConfigs)
        }
        return layout
    }

    /**
     * レイアウトを標準のデフォルト状態にリセットします。
     */
    private fun resetToDefault() {
        AlertDialog.Builder(this)
            .setTitle("レイアウトの初期化")
            .setMessage("このキーボードレイアウトの配置を初期状態に戻しますか？")
            .setPositiveButton("初期化") { _, _ ->
                // 対象レイアウトの保存済みカスタムファイルを削除
                LayoutManager.clearLayout(this, mTargetPrefKey)

                if (LayoutManager.isSymbolBar(mTargetPrefKey)) {
                    val defaultSym = DEFAULT_LAYOUTS["combined_symbols"]
                    mLayoutBuffers[EditMode.NORMAL] = defaultSym
                    renderKeyboard(defaultSym)
                } else {
                    // 対象レイアウトの全モードをデフォルト値にリセット
                    mLayoutBuffers[EditMode.NORMAL] = DEFAULT_LAYOUTS["${mTargetPrefKey}_normal"]
                    mLayoutBuffers[EditMode.SHIFT] = DEFAULT_LAYOUTS["${mTargetPrefKey}_shift"]
                    if (LayoutManager.hasSymbolMode(mTargetPrefKey)) {
                        mLayoutBuffers[EditMode.SYMBOL] = DEFAULT_LAYOUTS["${mTargetPrefKey}_symbol"]
                    }
                    // 現在表示中のモードのレイアウトを再描画
                    renderKeyboard(mLayoutBuffers[mEditMode])
                }
                updateUsedChars()
                setupPalette()

                // IME 本体へ変更を通知
                PreferenceManager.getDefaultSharedPreferences(this).edit()
                    .putLong(LayoutManager.PREF_LAYOUT_UPDATED, System.currentTimeMillis())
                    .apply()

                Toast.makeText(this, "レイアウトを初期化しました", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    /**
     * キーボードレイアウトを JSON ファイルにバックアップします。
     *
     * @param uri 保存先の URI
     */
    private fun backupLayout(uri: Uri?) {
        if (uri == null) return
        try {
            contentResolver.openOutputStream(uri, "wt")?.use { os ->
                val layouts = LinkedHashMap<String, Array<Array<KeyConfig>>>()
                if (LayoutManager.isSymbolBar(mTargetPrefKey)) {
                    layouts["custom_symbols_layout"] = KeyConfig.layoutFromAnyString(serializeLayout())
                } else {
                    mLayoutBuffers[mEditMode] = serializeLayout()
                    layouts["${mTargetPrefKey}_normal"] = KeyConfig.layoutFromAnyString(mLayoutBuffers[EditMode.NORMAL])
                    layouts["${mTargetPrefKey}_shift"] = KeyConfig.layoutFromAnyString(mLayoutBuffers[EditMode.SHIFT])
                    if (LayoutManager.hasSymbolMode(mTargetPrefKey)) {
                        layouts["${mTargetPrefKey}_symbol"] = KeyConfig.layoutFromAnyString(mLayoutBuffers[EditMode.SYMBOL])
                    }
                }
                val jsonString = KeyConfig.backupToJsonString(layouts)
                os.write(jsonString.toByteArray(StandardCharsets.UTF_8))
                Toast.makeText(this, "配置をバックアップしました", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "バックアップに失敗しました: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * JSON ファイルからキーボードレイアウトを復元します。
     *
     * @param uri 読み込み元の URI
     */
    private fun restoreLayout(uri: Uri?) {
        if (uri == null) return
        try {
            contentResolver.openInputStream(uri)?.use { inputStream ->
                BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8)).use { reader ->
                    val sb = StringBuilder()
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        sb.append(line)
                    }

                    val json = JSONObject(sb.toString())
                    if ("combined_symbols" == mTargetPrefKey) {
                        if (json.has("custom_symbols_layout")) {
                            mLayoutBuffers[EditMode.NORMAL] = json.getJSONArray("custom_symbols_layout").toString()
                        }
                    } else {
                        val suffixes = arrayOf("_normal", "_shift", "_symbol")
                        val modes = arrayOf(EditMode.NORMAL, EditMode.SHIFT, EditMode.SYMBOL)
                        for (i in suffixes.indices) {
                            val key = mTargetPrefKey + suffixes[i]
                            if (json.has(key)) {
                                mLayoutBuffers[modes[i]] = json.getJSONArray(key).toString()
                            }
                        }
                    }
                    renderKeyboard(mLayoutBuffers[mEditMode])
                    updateUsedChars()
                    setupPalette()
                    Toast.makeText(this, "配置を復元しました（保存ボタンで確定してください）", Toast.LENGTH_LONG).show()
                }
            }
        } catch (e: Exception) {
            Toast.makeText(this, "復元に失敗しました: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * ドラッグ＆ドロップによるキー配置変更・挿入位置のリアルタイムプレビューを制御するリスナーです。
     */
    private inner class RowDragListener : View.OnDragListener {
        override fun onDrag(v: View, event: DragEvent): Boolean {
            val owner = v as ViewGroup
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> {
                    // ドラッグ中のキーの幅をインジケーターに反映させる（左右に分かれるエフェクト）
                    val dragged = event.localState as? View
                    if (dragged != null) {
                        val w = dragged.width
                        if (w > 0) {
                            mInsertionIndicator.layoutParams = LinearLayout.LayoutParams(
                                w,
                                resources.getDimension(R.dimen.button_height).toInt()
                            )
                        }
                    }
                    return true
                }

                DragEvent.ACTION_DRAG_LOCATION -> {
                    // 挿入予定位置にインジケーターを移動
                    val index = calculateDropIndex(owner, event.x)
                    owner.findViewWithTag<View>("placeholder")?.visibility = View.GONE
                    if (mInsertionIndicator.parent !== owner || owner.indexOfChild(mInsertionIndicator) != index) {
                        (mInsertionIndicator.parent as? ViewGroup)?.removeView(mInsertionIndicator)
                        owner.addView(mInsertionIndicator, index)
                    }
                }

                DragEvent.ACTION_DRAG_EXITED -> {
                    if (mInsertionIndicator.parent === owner) {
                        owner.removeView(mInsertionIndicator)
                    }
                    owner.findViewWithTag<View>("placeholder")?.visibility = View.VISIBLE
                }

                DragEvent.ACTION_DROP -> {
                    (mInsertionIndicator.parent as? ViewGroup)?.removeView(mInsertionIndicator)
                    val draggedView = event.localState as? View
                    val keyData = event.clipData.getItemAt(0).text.toString()
                    val config = KeyConfig.fromString(keyData)

                    // キーボード内での移動かどうかを判定
                    val oldParent = draggedView?.parent as? ViewGroup
                    val isFromLayout = oldParent != null && oldParent.parent === mPreviewContainer

                    if (isFromLayout) {
                        oldParent.removeView(draggedView)
                    }

                    val newKey = createKeyView(config, true)
                    val dropIndex = calculateDropIndex(owner, event.x)
                    owner.addView(newKey, dropIndex)
                    newKey.visibility = View.VISIBLE

                    refreshAllViews()
                }

                DragEvent.ACTION_DRAG_ENDED -> {
                    if (mInsertionIndicator.parent === owner) {
                        owner.removeView(mInsertionIndicator)
                    }
                    owner.findViewWithTag<View>("placeholder")?.visibility = View.VISIBLE
                    (event.localState as? View)?.visibility = View.VISIBLE
                }
            }
            return true
        }

        private fun calculateDropIndex(container: ViewGroup, x: Float): Int {
            // ウェイトに基づいた安定した位置計算を行い、レイアウト変更によるチャタリング（小刻みな揺れ）を防ぐ
            var totalWeight = 0f
            val childCount = container.childCount
            val configs = ArrayList<KeyConfig>()
            for (i in 0 until childCount) {
                val child = container.getChildAt(i)
                if (child === mInsertionIndicator || "placeholder" == child.tag) {
                    continue
                }
                val cfg = child.tag as? KeyConfig
                if (cfg != null) {
                    configs.add(cfg)
                    totalWeight += cfg.weight
                }
            }

            if (totalWeight <= 0f) {
                return 0
            }

            val containerWidth = container.width.toFloat()
            if (containerWidth <= 0f) {
                return 0
            }

            val indicatorWidth = mInsertionIndicator.layoutParams?.width ?: 0
            // インジケーターが表示されている場合、キーが占有できる幅はその分減少している
            var availableWidth = containerWidth
            if (mInsertionIndicator.parent === container) {
                availableWidth -= indicatorWidth
            }

            var accumulatedWeight = 0f
            for (i in configs.indices) {
                val w = configs[i].weight
                // 各キーの境界（中央付近）を判定基準にする
                val thresholdX = ((accumulatedWeight + w / 2f) / totalWeight) * availableWidth
                if (x < thresholdX) {
                    return i
                }
                accumulatedWeight += w
            }
            return configs.size
        }
    }

    companion object {
        const val EXTRA_PREF_KEY = "pref_key"
        const val EXTRA_TITLE = "title"

        private val DEFAULT_LAYOUTS = HashMap<String, String?>()
    }
}
