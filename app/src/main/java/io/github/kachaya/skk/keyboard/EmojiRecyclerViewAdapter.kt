package io.github.kachaya.skk.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import io.github.kachaya.skk.R
import kotlin.math.min

/**
 * RecyclerView を用いて高速に絵文字グリッドを表示・再利用するためのアダプターです。
 */
class EmojiRecyclerViewAdapter(
    private val context: Context
) : RecyclerView.Adapter<EmojiRecyclerViewAdapter.EmojiViewHolder>() {

    fun interface OnEmojiClickListener {
        fun onEmojiClick(item: EmojiParser.EmojiItem)
    }

    private var items: List<EmojiParser.EmojiItem> = emptyList()

    var onEmojiClickListener: OnEmojiClickListener? = null

    var rowHeight: Int = 0
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    fun setItems(newItems: List<EmojiParser.EmojiItem>?) {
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

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EmojiViewHolder {
        val marginPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            2f,
            context.resources.displayMetrics
        ).toInt()

        @SuppressLint("AppCompatCustomView")
        val button = object : Button(ContextThemeWrapper(context, R.style.CharacterButton), null, 0) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                val width = measuredWidth
                val targetHeight = if (rowHeight > 0) {
                    rowHeight
                } else {
                    context.resources.getDimension(R.dimen.candidate_height).toInt()
                }
                setMeasuredDimension(width, min(width, targetHeight))
            }
        }.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            isAllCaps = false
            setPadding(0, 0, 0, 0)
            setBackgroundResource(R.drawable.bg_character_button_selector)
            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(marginPx, marginPx, marginPx, marginPx)
            }
        }

        return EmojiViewHolder(button)
    }

    override fun onBindViewHolder(holder: EmojiViewHolder, position: Int) {
        val item = items[position]
        holder.button.text = item.emoji
        holder.button.tag = item
        holder.button.setOnClickListener { v ->
            (v.tag as? EmojiParser.EmojiItem)?.let { onEmojiClickListener?.onEmojiClick(it) }
        }
    }

    override fun getItemCount(): Int = items.size

    class EmojiViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val button: Button = itemView as Button
    }
}
