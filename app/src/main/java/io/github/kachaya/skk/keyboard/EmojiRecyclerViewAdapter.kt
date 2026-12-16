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
    private val mContext: Context
) : RecyclerView.Adapter<EmojiRecyclerViewAdapter.EmojiViewHolder>() {

    fun interface OnEmojiClickListener {
        fun onEmojiClick(item: EmojiParser.EmojiItem)
    }

    private var mItems: List<EmojiParser.EmojiItem> = ArrayList()
    private var mListener: OnEmojiClickListener? = null
    private var mRowHeight: Int = 0

    @SuppressLint("NotifyDataSetChanged")
    fun setRowHeight(height: Int) {
        if (mRowHeight != height) {
            mRowHeight = height
            notifyDataSetChanged()
        }
    }

    fun setItems(items: List<EmojiParser.EmojiItem>?) {
        val newItems = items ?: ArrayList()
        val diffResult = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = mItems.size

            override fun getNewListSize(): Int = newItems.size

            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return mItems[oldItemPosition].emoji == newItems[newItemPosition].emoji
            }

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                val oldItem = mItems[oldItemPosition]
                val newItem = newItems[newItemPosition]
                return oldItem.emoji == newItem.emoji &&
                    oldItem.description == newItem.description &&
                    oldItem.group == newItem.group
            }
        })
        mItems = newItems
        diffResult.dispatchUpdatesTo(this)
    }

    fun setOnEmojiClickListener(listener: OnEmojiClickListener?) {
        mListener = listener
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EmojiViewHolder {
        @SuppressLint("AppCompatCustomView")
        val b = object : Button(ContextThemeWrapper(mContext, R.style.CharacterButton), null, 0) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                val width = measuredWidth
                val targetHeight = if (mRowHeight > 0) {
                    mRowHeight
                } else {
                    mContext.resources.getDimension(R.dimen.candidate_height).toInt()
                }
                val height = min(width, targetHeight)
                setMeasuredDimension(width, height)
            }
        }
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
        b.isAllCaps = false
        b.setPadding(0, 0, 0, 0)
        b.setBackgroundResource(R.drawable.bg_character_button_selector)

        val marginPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            2f,
            mContext.resources.displayMetrics
        ).toInt()
        val lp = RecyclerView.LayoutParams(
            RecyclerView.LayoutParams.MATCH_PARENT,
            RecyclerView.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(marginPx, marginPx, marginPx, marginPx)
        b.layoutParams = lp

        return EmojiViewHolder(b)
    }

    override fun onBindViewHolder(holder: EmojiViewHolder, position: Int) {
        val item = mItems[position]
        holder.button.text = item.emoji
        holder.button.tag = item
        holder.button.setOnClickListener { v ->
            val tagItem = v.tag as? EmojiParser.EmojiItem
            if (tagItem != null) {
                mListener?.onEmojiClick(tagItem)
            }
        }
    }

    override fun getItemCount(): Int = mItems.size

    class EmojiViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        @JvmField
        val button: Button = itemView as Button
    }
}
