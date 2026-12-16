package io.github.kachaya.skk.keyboard

import android.content.Context
import android.util.AttributeSet

/**
 * Tablet 配列のソフトウェアキーボードを表示・管理するビューです。
 *
 * 通常・シフトの 2 つのレイアウトを保持し、修飾キーの状態に応じて動的に表示を切り替えます。
 * 削除キー等のリピート入力（長押し）機能も備えています。
 */
class TabletKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : BaseLayoutKeyboardView(context, attrs, "custom_tablet_layout")
