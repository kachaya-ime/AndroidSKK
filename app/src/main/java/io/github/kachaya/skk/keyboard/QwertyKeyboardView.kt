package io.github.kachaya.skk.keyboard

import android.content.Context
import android.util.AttributeSet

/**
 * QWERTY 配列のソフトウェアキーボードを表示・管理するビューです。
 *
 * 通常・シフト・記号の 3 つのレイアウトを保持し、修飾キーの状態に応じて動的に表示を切り替えます。
 * 削除キー等のリピート入力（長押し）機能も備えています。
 */
class QwertyKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : BaseLayoutKeyboardView(context, attrs, "custom_qwerty_layout")
