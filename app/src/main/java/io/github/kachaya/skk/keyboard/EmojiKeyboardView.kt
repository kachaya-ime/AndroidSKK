package io.github.kachaya.skk.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import io.github.kachaya.skk.R

/**
 * # group: ごとにカテゴリ分けされた絵文字を表示し、選択して入力できるキーボードビューです。
 * ViewPager2 を用いて指でのスムーズな左右スワイプ切り替えをサポートします。
 */
class EmojiKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : KeyboardView(context, attrs) {

    fun interface OnCloseListener {
        fun onClose()
    }

    var onCloseListener: OnCloseListener? = null

    override var rowHeight: Int = 0
        set(value) {
            if (field != value) {
                field = value
                pagerAdapter.rowHeight = value
            }
        }

    private var emojiGroups: Map<String, List<EmojiParser.EmojiItem>>
    private var groupKeys: List<String>
    private var currentGroup: String? = null
    private val categoryBarLayout: LinearLayout
    private val categoryScroll: HorizontalScrollView
    private val viewPager: ViewPager2
    private val pagerAdapter: EmojiPagerAdapter
    private val categoryButtons = mutableListOf<Button>()

    init {
        orientation = VERTICAL

        emojiGroups = EmojiParser.parse(context)
        groupKeys = emojiGroups.keys.toList()
        currentGroup = groupKeys.firstOrNull()

        // Top Header Bar: [ HorizontalScrollView (Categories) ] [ Close Button (Fixed Right) ]
        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(4, 4, 4, 4)
        }

        categoryScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        categoryBarLayout = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        categoryScroll.addView(
            categoryBarLayout,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        )

        topBar.addView(categoryScroll, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.0f))

        // Fixed Close Button on the right matching functional keys
        val closePadH = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 12f, resources.displayMetrics
        ).toInt()
        val closeMarginH = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 6f, resources.displayMetrics
        ).toInt()
        val closeBtn = Button(ContextThemeWrapper(context, R.style.FunctionalKeyButton), null, 0).apply {
            text = "閉じる"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setBackgroundResource(R.drawable.bg_function_button_selector)
            setPadding(closePadH, 0, closePadH, 0)
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                setMargins(closeMarginH, 4, closeMarginH, 4)
            }
            setOnClickListener { v ->
                performHapticFeedback(v)
                onCloseListener?.onClose()
            }
        }
        topBar.addView(closeBtn)

        addView(topBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // ViewPager2 for smooth horizontal paging
        pagerAdapter = EmojiPagerAdapter()
        viewPager = ViewPager2(context).apply {
            adapter = pagerAdapter
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    super.onPageSelected(position)
                    if (position in groupKeys.indices) {
                        currentGroup = groupKeys[position]
                        updateCategorySelection()
                    }
                }
            })
        }

        addView(viewPager, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.0f))

        initCategories()
    }

    override fun performHapticFeedback(v: View) {
        // 絵文字ピッカーでは振動フィードバックを行わない
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    @SuppressLint("NotifyDataSetChanged")
    override fun readPrefs() {
        super.readPrefs()
        emojiGroups = EmojiParser.parse(context)
        groupKeys = emojiGroups.keys.toList()
        if (currentGroup == null) {
            currentGroup = groupKeys.firstOrNull()
        }
        initCategories()
        pagerAdapter.notifyDataSetChanged()
        currentGroup?.let { current ->
            val index = groupKeys.indexOf(current)
            if (index >= 0) {
                viewPager.setCurrentItem(index, false)
            }
        }
    }

    override fun updateState(state: KeyboardState) {
        // 絵文字キーボードは修飾キーの状態に依存しません
    }

    private fun switchToGroup(groupName: String) {
        val index = groupKeys.indexOf(groupName)
        if (index in groupKeys.indices) {
            viewPager.setCurrentItem(index, true)
        }
    }

    private fun initCategories() {
        categoryBarLayout.removeAllViews()
        categoryButtons.clear()
        if (emojiGroups.isEmpty()) return

        val padH = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 12f, resources.displayMetrics
        ).toInt()
        val marginH = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 6f, resources.displayMetrics
        ).toInt()

        for (groupName in groupKeys) {
            val btn = Button(ContextThemeWrapper(context, R.style.CharacterButton), null, 0).apply {
                text = groupName
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setBackgroundResource(R.drawable.bg_emoji_category_button)
                setPadding(padH, 0, padH, 0)
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    setMargins(marginH, 4, marginH, 4)
                }
                setOnClickListener { v ->
                    performHapticFeedback(v)
                    switchToGroup(groupName)
                }
            }

            categoryBarLayout.addView(btn)
            categoryButtons.add(btn)
        }
        updateCategorySelection()
    }

    private fun updateCategorySelection() {
        groupKeys.forEachIndexed { index, groupName ->
            val btn = categoryButtons[index]
            val isSelected = groupName == currentGroup
            btn.isSelected = isSelected

            if (isSelected) {
                categoryScroll.post { categoryScroll.smoothScrollTo(btn.left - 50, 0) }
            }
        }
    }

    private inner class EmojiPagerAdapter : RecyclerView.Adapter<PageViewHolder>() {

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
                onEmojiClickListener = EmojiRecyclerViewAdapter.OnEmojiClickListener { item ->
                    onKeyActionListener?.onKey(KeyConfig(item.emoji))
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
            if (position in groupKeys.indices) {
                val group = groupKeys[position]
                holder.adapter.rowHeight = rowHeight
                holder.adapter.setItems(emojiGroups[group])
            }
        }

        override fun getItemCount(): Int = groupKeys.size
    }

    private class PageViewHolder(
        itemView: View,
        val adapter: EmojiRecyclerViewAdapter
    ) : RecyclerView.ViewHolder(itemView)
}
