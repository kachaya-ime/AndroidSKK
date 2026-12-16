package io.github.kachaya.skk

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
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * キーボード配列のカスタマイズ（ドラッグ＆ドロップ編集）を行うためのアクティビティです。
 *
 * 画面上部に編集中のレイアウトプレビュー、中央に操作メニュー（保存・初期化）、
 * 下部にキーのパレットを表示します。パレットは「機能」「英数」「記号」をタブで切り替えて使用します。
 */
class KeyboardCustomizerActivity : AppCompatActivity() {

    private var targetPrefKey: String = "custom_qwerty_layout"

    private lateinit var previewContainer: LinearLayout
    private lateinit var deleteZone: View
    private lateinit var paletteSpecial: FlexboxLayout
    private lateinit var paletteAlpha: FlexboxLayout
    private lateinit var paletteOther: FlexboxLayout
    private lateinit var paletteTabs: TabLayout

    private val usedChars = mutableSetOf<String>()

    /**
     * キーボードカスタマイザーの編集対象レイアウトモード。
     */
    enum class EditMode {
        NORMAL,
        SHIFT,
        SYMBOL
    }

    private var editMode = EditMode.NORMAL

    private val layoutBuffers = mutableMapOf<EditMode, String?>()
    private var hapticEnabled: Boolean = true
    private lateinit var insertionIndicator: View

    private val backupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
        ::backupLayout
    )

    private val restoreLauncher = registerForActivityResult(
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

        targetPrefKey = intent.getStringExtra(EXTRA_PREF_KEY) ?: "custom_qwerty_layout"
        intent.getStringExtra(EXTRA_TITLE)?.let { title = it }

        previewContainer = findViewById(R.id.keyboard_preview_container)
        deleteZone = findViewById(R.id.delete_zone)
        paletteSpecial = findViewById(R.id.key_palette_special)
        paletteAlpha = findViewById(R.id.key_palette_alpha)
        paletteOther = findViewById(R.id.key_palette_other)
        paletteTabs = findViewById(R.id.palette_tabs)

        paletteTabs.apply {
            addTab(newTab().setText("機能"))
            addTab(newTab().setText("英字"))
            addTab(newTab().setText("数字・記号"))
            addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab) {
                    updatePaletteVisibility(tab.position)
                }

                override fun onTabUnselected(tab: TabLayout.Tab) {}

                override fun onTabReselected(tab: TabLayout.Tab) {}
            })
        }

        val modeSelector = findViewById<RadioGroup>(R.id.mode_selector)
        if (LayoutManager.isSymbolBar(targetPrefKey)) {
            modeSelector.visibility = View.GONE
        } else if (!LayoutManager.hasSymbolMode(targetPrefKey)) {
            findViewById<View>(R.id.radio_symbol).visibility = View.GONE
        }

        modeSelector.setOnCheckedChangeListener { _, checkedId ->
            // 現在のモードのレイアウトをバッファに保存
            layoutBuffers[editMode] = serializeLayout()

            editMode = when (checkedId) {
                R.id.radio_shift -> EditMode.SHIFT
                R.id.radio_symbol -> EditMode.SYMBOL
                else -> EditMode.NORMAL
            }

            // 新しいモードのレイアウトを表示
            renderKeyboard(layoutBuffers[editMode])
            updateUsedChars()
            setupPalette()
        }

        hapticEnabled = PreferenceManager.getDefaultSharedPreferences(this)
            .getBoolean("haptic_feedback", true)

        // 挿入位置を示すインジケーターの初期化
        insertionIndicator = View(this).apply {
            setBackgroundColor(0x6633B5E5) // 半透明の青色で挿入箇所を強調
        }

        deleteZone.setOnDragListener { _, event ->
            if (event.action == DragEvent.ACTION_DROP) {
                val draggedView = event.localState as? View
                (draggedView?.parent as? ViewGroup)?.let { parent ->
                    parent.removeView(draggedView)
                    refreshAllViews()
                }
            }
            true
        }

        loadLayout()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.keyboard_customizer_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> {
            finish()
            true
        }

        R.id.action_save -> {
            saveLayout()
            true
        }

        R.id.action_backup -> {
            val fileName = when (targetPrefKey) {
                "combined_symbols" -> "skk_symbol_layout.json"
                "custom_tablet_layout" -> "skk_tablet_layout.json"
                else -> "skk_qwerty_layout.json"
            }
            backupLauncher.launch(fileName)
            true
        }

        R.id.action_restore -> {
            restoreLauncher.launch(arrayOf("application/json", "text/plain"))
            true
        }

        R.id.action_reset -> {
            resetToDefault()
            true
        }

        else -> super.onOptionsItemSelected(item)
    }

    private fun refreshAllViews() {
        val current = serializeLayout()
        val bufferKey = if (targetPrefKey == "combined_symbols") EditMode.NORMAL else editMode
        layoutBuffers[bufferKey] = current
        renderKeyboard(current)
        updateUsedChars()
        setupPalette()
    }

    private fun updateUsedChars() {
        usedChars.clear()
        // layoutBuffers に保持されている全モードのレイアウトを走査して使用中の文字を特定する
        for (layoutStr in layoutBuffers.values) {
            if (layoutStr == null) continue
            for (row in KeyConfig.layoutFromAnyString(layoutStr)) {
                for (cfg in row) {
                    usedChars.add(cfg.label)
                }
            }
        }
    }

    private fun loadLayout() {
        previewContainer.removeAllViews()

        if (targetPrefKey == "combined_symbols") {
            val layoutStr = LayoutManager.loadLayout(
                this,
                "custom_symbols_layout",
                DEFAULT_LAYOUTS["combined_symbols"]
            )
            layoutBuffers[EditMode.NORMAL] = layoutStr
            renderKeyboard(layoutStr)
        } else {
            // 各モードのレイアウトを読み込む
            loadIndependentLayout(EditMode.NORMAL, "_normal")
            loadIndependentLayout(EditMode.SHIFT, "_shift")
            loadIndependentLayout(EditMode.SYMBOL, "_symbol")

            renderKeyboard(layoutBuffers[editMode])
        }
        updateUsedChars()
        setupPalette()
    }

    private fun loadIndependentLayout(mode: EditMode, suffix: String) {
        val key = targetPrefKey + suffix
        val defaultVal = DEFAULT_LAYOUTS[key] ?: ""
        layoutBuffers[mode] = LayoutManager.loadLayout(this, key, defaultVal)
    }

    private fun renderKeyboard(layoutStr: String?) {
        if (layoutStr == null) return
        renderKeyboard(KeyConfig.layoutFromAnyString(layoutStr))
    }

    private fun renderKeyboard(layout: Array<Array<KeyConfig>>?) {
        previewContainer.removeAllViews()
        // レイアウトが空の場合は、編集を可能にするため空の行を1つ作成する
        val effectiveLayout = if (layout.isNullOrEmpty()) arrayOf(emptyArray()) else layout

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
            previewContainer.addView(rowLayout)
        }
    }

    private fun createRowLayout(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            resources.getDimension(R.dimen.button_height).toInt()
        )
        setOnDragListener(RowDragListener())
    }

    private fun calculatePaletteItemWidth(): Int {
        val density = resources.displayMetrics.density
        val screenWidth = resources.displayMetrics.widthPixels
        val totalPadding = (24 * density).toInt()
        val scrollbarWidth = (4 * density).toInt()
        return (screenWidth - totalPadding - scrollbarWidth) / 10
    }

    private fun createKeyView(config: KeyConfig, isInKeyboard: Boolean): View {
        val paletteItemWidth = if (!isInKeyboard) calculatePaletteItemWidth() else 0
        val paletteMargin = 0
        val buttonHeight = resources.getDimension(R.dimen.button_height).toInt()

        val view: View = if (config.code == KeyConfig.CODE_GAP || config.label == "GAP") {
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
                    layoutParams = FlexboxLayout.LayoutParams(paletteItemWidth, buttonHeight).apply {
                        setMargins(paletteMargin, paletteMargin, paletteMargin, paletteMargin)
                    }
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
                    // すでにレイアウトにある文字は明るい白、未配置のキーはグレー
                    setTextColor(if (config.label in usedChars) Color.WHITE else Color.GRAY)
                    layoutParams = FlexboxLayout.LayoutParams(paletteItemWidth, buttonHeight).apply {
                        setMargins(paletteMargin, paletteMargin, paletteMargin, paletteMargin)
                    }
                }
            }
        }

        view.tag = config

        // タップで編集ダイアログを表示
        view.setOnClickListener { v ->
            if (hapticEnabled) {
                v.isHapticFeedbackEnabled = true
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
            if (isInKeyboard || config.code == KeyConfig.CODE_GAP || config.label == "GAP") {
                showKeyEditDialog(config)
            }
        }

        // ロングタップでドラッグ開始
        view.setOnLongClickListener { v ->
            if (hapticEnabled) {
                v.isHapticFeedbackEnabled = true
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
            val item = ClipData.Item(config.toString())
            val dragData = ClipData(
                config.toString(),
                arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN),
                item
            )
            v.startDragAndDrop(dragData, View.DragShadowBuilder(view), v, 0)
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

        val isGap = config.code == KeyConfig.CODE_GAP || config.label == "GAP"
        val isSymbolBar = targetPrefKey == "combined_symbols"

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
                    if (!isGap) {
                        configProvider?.applyTo(config)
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
        container.addView(
            TextView(this).apply {
                text = "入力文字 / 機能"
                textSize = 12f
                setPadding(0, 16, 0, 0)
            }
        )

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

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

        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, funcLabels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

        val etLabel = EditText(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f)
            hint = "表示ラベル"
            setText(config.label)
        }

        val selected = if (config.code != KeyConfig.CODE_NONE) {
            funcCodes.indexOf(config.code).coerceAtLeast(0)
        } else {
            0
        }

        val spinner = Spinner(this).apply {
            this.adapter = adapter
            setSelection(selected)
            // 機能が選択された時に、デフォルトのラベルをセットする
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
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
        }

        row.addView(spinner)
        row.addView(etLabel)
        container.addView(row)

        return KeyConfigProvider { cfg ->
            cfg.code = funcCodes[spinner.selectedItemPosition]
            cfg.label = etLabel.text.toString()
        }
    }

    private fun createField(container: LinearLayout, label: String, value: String): EditText {
        container.addView(
            TextView(this).apply {
                text = label
                textSize = 12f
            }
        )
        return EditText(this).apply {
            setText(value)
        }.also { container.addView(it) }
    }

    private fun updatePaletteVisibility(position: Int) {
        paletteSpecial.visibility = if (position == 0) View.VISIBLE else View.GONE
        paletteAlpha.visibility = if (position == 1) View.VISIBLE else View.GONE
        paletteOther.visibility = if (position == 2) View.VISIBLE else View.GONE
    }

    /**
     * パレット（キーのストック）を構築します。
     * 設定対象（QWERTY か記号バーか）に応じて、タブの表示やパレットの内容を動的に切り替えます。
     */
    private fun setupPalette() {
        paletteSpecial.removeAllViews()
        paletteAlpha.removeAllViews()
        paletteOther.removeAllViews()

        if (!LayoutManager.isSymbolBar(targetPrefKey)) {
            paletteTabs.visibility = View.VISIBLE
            populatePalette(paletteSpecial, LayoutManager.getSpecialKeysPalette(targetPrefKey))
            populatePalette(paletteAlpha, LayoutManager.getAlphaKeysPalette())
            populatePalette(paletteOther, LayoutManager.getSymbolKeysPalette(targetPrefKey))
            updatePaletteVisibility(paletteTabs.selectedTabPosition)
        } else {
            paletteTabs.visibility = View.GONE
            paletteSpecial.visibility = View.GONE
            paletteAlpha.visibility = View.GONE
            paletteOther.visibility = View.VISIBLE // 記号バー編集時は常に記号パレットを表示
            populatePalette(paletteOther, LayoutManager.getSymbolKeysPalette(targetPrefKey))
        }
    }

    private fun populatePalette(palette: FlexboxLayout, keys: List<KeyConfig>) {
        for (config in keys) {
            palette.addView(createKeyView(config, false))
        }
        fillPaletteDummies(palette, keys.size)
    }

    /**
     * パレットの各行が中途半端な数で終わった際、左寄せを維持するために不可視のダミービューを挿入します。
     *
     * @param palette 対象の FlexboxLayout
     * @param currentCount 現在の実体キーの数
     */
    private fun fillPaletteDummies(palette: FlexboxLayout, currentCount: Int) {
        val remainder = currentCount % 10
        if (remainder == 0) return

        val paletteItemWidth = calculatePaletteItemWidth()
        val buttonHeight = resources.getDimension(R.dimen.button_height).toInt()

        repeat(10 - remainder) {
            palette.addView(
                View(this).apply {
                    layoutParams = FlexboxLayout.LayoutParams(paletteItemWidth, buttonHeight)
                    visibility = View.INVISIBLE
                }
            )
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
        if (LayoutManager.isSymbolBar(targetPrefKey)) {
            LayoutManager.saveLayout(this, "custom_symbols_layout", serializeLayout())
        } else {
            // 現在の編集内容をバッファに反映
            layoutBuffers[editMode] = serializeLayout()

            // 全モード（通常・シフト・記号）を一括で保存
            LayoutManager.saveLayout(this, "${targetPrefKey}_normal", layoutBuffers[EditMode.NORMAL])
            LayoutManager.saveLayout(this, "${targetPrefKey}_shift", layoutBuffers[EditMode.SHIFT])
            if (LayoutManager.hasSymbolMode(targetPrefKey)) {
                LayoutManager.saveLayout(this, "${targetPrefKey}_symbol", layoutBuffers[EditMode.SYMBOL])
            }
        }

        // 変更を通知するために SharedPreferences を更新
        PreferenceManager.getDefaultSharedPreferences(this).edit()
            .putLong(LayoutManager.PREF_LAYOUT_UPDATED, System.currentTimeMillis())
            .apply()

        Toast.makeText(this, "配置を保存しました", Toast.LENGTH_SHORT).show()
    }

    private fun serializeLayoutToConfigs(): List<List<KeyConfig>> {
        val layout = mutableListOf<List<KeyConfig>>()
        for (idx in 0 until previewContainer.childCount) {
            val rowLayout = previewContainer.getChildAt(idx) as? LinearLayout ?: continue
            val rowConfigs = mutableListOf<KeyConfig>()
            for (j in 0 until rowLayout.childCount) {
                val v = rowLayout.getChildAt(j)
                if (v === insertionIndicator || v.tag == "placeholder") continue
                (v.tag as? KeyConfig)?.let { rowConfigs.add(it) }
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
                LayoutManager.clearLayout(this, targetPrefKey)

                if (LayoutManager.isSymbolBar(targetPrefKey)) {
                    val defaultSym = DEFAULT_LAYOUTS["combined_symbols"]
                    layoutBuffers[EditMode.NORMAL] = defaultSym
                    renderKeyboard(defaultSym)
                } else {
                    // 対象レイアウトの全モードをデフォルト値にリセット
                    layoutBuffers[EditMode.NORMAL] = DEFAULT_LAYOUTS["${targetPrefKey}_normal"]
                    layoutBuffers[EditMode.SHIFT] = DEFAULT_LAYOUTS["${targetPrefKey}_shift"]
                    if (LayoutManager.hasSymbolMode(targetPrefKey)) {
                        layoutBuffers[EditMode.SYMBOL] = DEFAULT_LAYOUTS["${targetPrefKey}_symbol"]
                    }
                    // 現在表示中のモードのレイアウトを再描画
                    renderKeyboard(layoutBuffers[editMode])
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
                val layouts = linkedMapOf<String, Array<Array<KeyConfig>>>()
                if (LayoutManager.isSymbolBar(targetPrefKey)) {
                    layouts["custom_symbols_layout"] = KeyConfig.layoutFromAnyString(serializeLayout())
                } else {
                    layoutBuffers[editMode] = serializeLayout()
                    layouts["${targetPrefKey}_normal"] = KeyConfig.layoutFromAnyString(layoutBuffers[EditMode.NORMAL])
                    layouts["${targetPrefKey}_shift"] = KeyConfig.layoutFromAnyString(layoutBuffers[EditMode.SHIFT])
                    if (LayoutManager.hasSymbolMode(targetPrefKey)) {
                        layouts["${targetPrefKey}_symbol"] = KeyConfig.layoutFromAnyString(layoutBuffers[EditMode.SYMBOL])
                    }
                }
                val jsonString = KeyConfig.backupToJsonString(layouts)
                os.write(jsonString.toByteArray(Charsets.UTF_8))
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
                BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).use { reader ->
                    val json = JSONObject(reader.readText())
                    if (targetPrefKey == "combined_symbols") {
                        if (json.has("custom_symbols_layout")) {
                            layoutBuffers[EditMode.NORMAL] = json.getJSONArray("custom_symbols_layout").toString()
                        }
                    } else {
                        val modeSuffixes = listOf(
                            EditMode.NORMAL to "_normal",
                            EditMode.SHIFT to "_shift",
                            EditMode.SYMBOL to "_symbol"
                        )
                        for ((mode, suffix) in modeSuffixes) {
                            val key = targetPrefKey + suffix
                            if (json.has(key)) {
                                layoutBuffers[mode] = json.getJSONArray(key).toString()
                            }
                        }
                    }
                    renderKeyboard(layoutBuffers[editMode])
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
                    if (dragged != null && dragged.width > 0) {
                        insertionIndicator.layoutParams = LinearLayout.LayoutParams(
                            dragged.width,
                            resources.getDimension(R.dimen.button_height).toInt()
                        )
                    }
                    return true
                }

                DragEvent.ACTION_DRAG_LOCATION -> {
                    // 挿入予定位置にインジケーターを移動
                    val index = calculateDropIndex(owner, event.x)
                    owner.findViewWithTag<View>("placeholder")?.visibility = View.GONE
                    if (insertionIndicator.parent !== owner || owner.indexOfChild(insertionIndicator) != index) {
                        (insertionIndicator.parent as? ViewGroup)?.removeView(insertionIndicator)
                        owner.addView(insertionIndicator, index)
                    }
                }

                DragEvent.ACTION_DRAG_EXITED -> {
                    if (insertionIndicator.parent === owner) {
                        owner.removeView(insertionIndicator)
                    }
                    owner.findViewWithTag<View>("placeholder")?.visibility = View.VISIBLE
                }

                DragEvent.ACTION_DROP -> {
                    (insertionIndicator.parent as? ViewGroup)?.removeView(insertionIndicator)
                    val draggedView = event.localState as? View
                    val keyData = event.clipData.getItemAt(0).text.toString()
                    val config = KeyConfig.fromString(keyData)

                    // キーボード内での移動かどうかを判定
                    val oldParent = draggedView?.parent as? ViewGroup
                    if (oldParent != null && oldParent.parent === previewContainer) {
                        oldParent.removeView(draggedView)
                    }

                    val newKey = createKeyView(config, true)
                    val dropIndex = calculateDropIndex(owner, event.x)
                    owner.addView(newKey, dropIndex)
                    newKey.visibility = View.VISIBLE

                    refreshAllViews()
                }

                DragEvent.ACTION_DRAG_ENDED -> {
                    if (insertionIndicator.parent === owner) {
                        owner.removeView(insertionIndicator)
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
            val configs = mutableListOf<KeyConfig>()
            for (i in 0 until container.childCount) {
                val child = container.getChildAt(i)
                if (child === insertionIndicator || child.tag == "placeholder") continue
                (child.tag as? KeyConfig)?.let { cfg ->
                    configs.add(cfg)
                    totalWeight += cfg.weight
                }
            }

            if (totalWeight <= 0f) return 0

            val containerWidth = container.width.toFloat()
            if (containerWidth <= 0f) return 0

            val indicatorWidth = insertionIndicator.layoutParams?.width ?: 0
            // インジケーターが表示されている場合、キーが占有できる幅はその分減少している
            val availableWidth = if (insertionIndicator.parent === container) {
                containerWidth - indicatorWidth
            } else {
                containerWidth
            }

            var accumulatedWeight = 0f
            configs.forEachIndexed { i, cfg ->
                // 各キーの境界（中央付近）を判定基準にする
                val thresholdX = ((accumulatedWeight + cfg.weight / 2f) / totalWeight) * availableWidth
                if (x < thresholdX) return i
                accumulatedWeight += cfg.weight
            }
            return configs.size
        }
    }

    companion object {
        const val EXTRA_PREF_KEY = "pref_key"
        const val EXTRA_TITLE = "title"

        private val DEFAULT_LAYOUTS = mutableMapOf<String, String?>()
    }
}
