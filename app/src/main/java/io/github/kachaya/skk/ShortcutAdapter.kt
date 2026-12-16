package io.github.kachaya.skk

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView

/**
 * ショートカットキー項目を ListView に表示するためのカスタムアダプターです。
 */
class ShortcutAdapter(
    context: Context,
    items: List<ShortcutItem>
) : ArrayAdapter<ShortcutItem>(context, R.layout.item_shortcut, items) {

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView ?: LayoutInflater.from(context).inflate(R.layout.item_shortcut, parent, false)
        val titleView = view.findViewById<TextView>(R.id.key_title)
        val summaryView = view.findViewById<TextView>(R.id.action_summary)

        getItem(position)?.let { item ->
            titleView.text = item.title
            summaryView.text = item.summary

            val alpha = if (item.isReserved || item.isSkkStandard) 0.5f else 1.0f
            titleView.alpha = alpha
            summaryView.alpha = alpha
        }
        return view
    }
}
