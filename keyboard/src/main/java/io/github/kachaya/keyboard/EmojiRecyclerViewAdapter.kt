package io.github.kachaya.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.min

/**
 * RecyclerView を用いて高速に絵文字グリッドを表示・再利用するためのアダプターです。
 */
class EmojiRecyclerViewAdapter(
    private val context: Context
) : RecyclerView.Adapter<EmojiRecyclerViewAdapter.ViewHolder>() {

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val button: Button = itemView as Button
    }

    private var items: List<EmojiParser.Item> = emptyList()

    var onEmojiClick: ((EmojiParser.Item) -> Unit)? = null

    var rowHeight: Int = 0
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    fun setItems(newItems: List<EmojiParser.Item>?) {
        val updated = newItems ?: emptyList()
        val diffResult = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = items.size

            override fun getNewListSize(): Int = updated.size

            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                items[oldItemPosition].emoji == updated[newItemPosition].emoji

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                items[oldItemPosition] == updated[newItemPosition]
        })
        items = updated
        diffResult.dispatchUpdatesTo(this)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val marginPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            2f,
            context.resources.displayMetrics
        ).toInt()

        @SuppressLint("AppCompatCustomView")
        val button = object : Button(ContextThemeWrapper(context, R.style.KbCharacterButton), null, 0) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                val width = measuredWidth
                val targetHeight = if (rowHeight > 0) {
                    rowHeight
                } else {
                    context.resources.getDimension(R.dimen.kb_button_height).toInt()
                }
                setMeasuredDimension(width, min(width, targetHeight))
            }
        }.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            isAllCaps = false
            setPadding(0, 0, 0, 0)
            setBackgroundResource(R.drawable.kb_bg_character_button_selector)
            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(marginPx, marginPx, marginPx, marginPx)
            }
        }

        return ViewHolder(button)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        holder.button.text = item.emoji
        holder.button.tag = item
        holder.button.setOnClickListener { v ->
            (v.tag as? EmojiParser.Item)?.let { onEmojiClick?.invoke(it) }
        }
    }

    override fun getItemCount(): Int = items.size
}
