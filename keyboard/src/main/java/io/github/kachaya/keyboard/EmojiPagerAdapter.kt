package io.github.kachaya.keyboard

import android.annotation.SuppressLint
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

class EmojiPagerAdapter(
    private val groupKeysProvider: () -> List<String>,
    private val emojiGroupsProvider: () -> Map<String, List<EmojiParser.Item>>,
    private val onEmojiSelected: (String) -> Unit
) : RecyclerView.Adapter<EmojiPagerAdapter.PageViewHolder>() {

    class PageViewHolder(
        itemView: View,
        val adapter: EmojiRecyclerViewAdapter
    ) : RecyclerView.ViewHolder(itemView)

    var rowHeight: Int = 0
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
        val padBottom = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 24f, parent.context.resources.displayMetrics
        ).toInt()

        val adapter = EmojiRecyclerViewAdapter(parent.context).apply {
            rowHeight = this@EmojiPagerAdapter.rowHeight
            onEmojiClick = { item ->
                onEmojiSelected(item.emoji)
            }
        }

        val rv = RecyclerView(parent.context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            layoutManager = GridLayoutManager(parent.context, 10)
            itemAnimator = null
            setItemViewCacheSize(100)
            setHasFixedSize(true)
            clipToPadding = false
            setPadding(0, 0, 0, padBottom)
            this.adapter = adapter
        }

        return PageViewHolder(rv, adapter)
    }

    override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
        val groupKeys = groupKeysProvider()
        if (position in groupKeys.indices) {
            val group = groupKeys[position]
            holder.adapter.rowHeight = rowHeight
            holder.adapter.setItems(emojiGroupsProvider()[group])
        }
    }

    override fun getItemCount(): Int = groupKeysProvider().size
}
