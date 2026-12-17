package io.github.kachaya.keyboard

import android.content.Context
import androidx.core.content.ContextCompat

/**
 * 候補表示（CandidateRenderer, FloatingCandidateOverlay 等）で使用するテーマカラー。
 */
data class CandidateColors(
    val isDark: Boolean,
    val candidateBg: Int,
    val candidateText: Int,
    val candidateSelectedBg: Int,
    val candidateSelectedText: Int,
    val strokeBorderColor: Int
) {
    companion object {
        fun from(context: Context): CandidateColors {
            val themedContext = KeyboardThemeManager.getThemedContext(context)
            val isDark = KeyboardThemeManager.isDarkTheme(context)
            return CandidateColors(
                isDark = isDark,
                candidateBg = ContextCompat.getColor(themedContext, R.color.kb_candidate_bg),
                candidateText = ContextCompat.getColor(themedContext, R.color.kb_candidate_text),
                candidateSelectedBg = ContextCompat.getColor(themedContext, R.color.kb_candidate_selected_bg),
                candidateSelectedText = ContextCompat.getColor(themedContext, R.color.kb_candidate_selected_text),
                strokeBorderColor = ContextCompat.getColor(themedContext, R.color.kb_candidate_stroke_border)
            )
        }
    }
}
