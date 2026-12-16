package io.github.kachaya.skk

/**
 * 変換候補（Candidate）および補完候補（Suggestion）のリストとインデックス選択状態を管理するクラス。
 */
class CandidateManager {

    private val _candidateList = mutableListOf<Candidate>()

    /** 現在保持している変換候補リスト（不変ビュー）。 */
    val candidateList: List<Candidate>
        get() = _candidateList

    /** 変更可能な変換候補リストへの内部参照。 */
    val mutableCandidateList: MutableList<Candidate>
        get() = _candidateList

    /** 現在選択中の変換候補のインデックス。 */
    var currentCandidateIndex: Int = 0

    /** 入力補完候補リスト。 */
    var suggestionList: List<String> = emptyList()

    /** 現在選択中の補完候補のインデックス。 */
    var currentSuggestionIndex: Int = 0

    /**
     * 現在選択されている変換候補の文字列。
     */
    val currentCandidate: String
        get() {
            if (_candidateList.isEmpty()) return ""
            val index = currentCandidateIndex
            return if (index in _candidateList.indices) {
                _candidateList[index].candidate
            } else {
                _candidateList[0].candidate
            }
        }

    /**
     * 現在選択されている入力補完の候補文字列。
     */
    val currentSuggestion: String?
        get() {
            val index = currentSuggestionIndex
            return if (index in suggestionList.indices) suggestionList[index] else null
        }

    /**
     * 候補リストを新しいリストで置き換えます。
     *
     * @param list 新しい候補リスト
     * @param initialIndex 初期選択インデックス
     */
    fun setCandidates(list: List<Candidate>, initialIndex: Int = 0) {
        _candidateList.clear()
        _candidateList.addAll(list)
        currentCandidateIndex = if (_candidateList.isNotEmpty()) {
            initialIndex.coerceIn(0, _candidateList.size - 1)
        } else {
            0
        }
    }

    /**
     * 候補リスト末尾に新しい候補を追加します（重複チェックあり）。
     *
     * @param candidate 追加する候補
     * @param showAnnotation アノテーションを含めて重複判定するかどうか
     * @return 追加された場合は true
     */
    @Synchronized
    fun addCandidateIfAbsent(candidate: Candidate, showAnnotation: Boolean): Boolean {
        val key = getCandidateDisplayKey(candidate, showAnnotation)
        if (_candidateList.any { getCandidateDisplayKey(it, showAnnotation) == key }) {
            return false
        }
        _candidateList.add(candidate)
        return true
    }

    /**
     * 補完候補リストを設定します。
     */
    fun setSuggestions(list: List<String>) {
        suggestionList = list
        currentSuggestionIndex = 0
    }

    /**
     * 変換候補リストをクリアします。
     */
    fun clearCandidates() {
        _candidateList.clear()
        currentCandidateIndex = 0
    }

    /**
     * 補完候補リストをクリアします。
     */
    fun clearSuggestions() {
        suggestionList = emptyList()
        currentSuggestionIndex = 0
    }

    /**
     * すべての候補と補完をクリアします。
     */
    fun clearAll() {
        clearCandidates()
        clearSuggestions()
    }

    /**
     * 前または次の変換候補へインデックスを移動します。
     *
     * @param forward 次の候補へ進める場合は true、前へ戻す場合は false
     * @return 移動後のインデックス。移動不可（末尾で循環しない場合など）は -1
     */
    fun chooseAdjacentCandidate(forward: Boolean, registerOnLastCandidate: Boolean): Int {
        if (_candidateList.isEmpty()) return -1

        if (forward) {
            if (currentCandidateIndex < _candidateList.size - 1) {
                currentCandidateIndex++
                return currentCandidateIndex
            } else if (!registerOnLastCandidate) {
                // 末尾到達時、登録モードへ移行しない設定なら先頭へループ
                currentCandidateIndex = 0
                return currentCandidateIndex
            } else {
                // 登録モードへ移行すべき状態
                return -2
            }
        } else {
            if (currentCandidateIndex > 0) {
                currentCandidateIndex--
                return currentCandidateIndex
            } else {
                currentCandidateIndex = _candidateList.size - 1
                return currentCandidateIndex
            }
        }
    }

    /**
     * 前または次の補完候補へインデックスを移動します。
     *
     * @param forward 次の候補へ進める場合は true、前へ戻す場合は false
     * @return 移動後のインデックス。補完候補がない場合は -1
     */
    fun chooseAdjacentSuggestion(forward: Boolean): Int {
        if (suggestionList.isEmpty()) return -1
        currentSuggestionIndex = if (forward) {
            (currentSuggestionIndex + 1) % suggestionList.size
        } else {
            (currentSuggestionIndex - 1 + suggestionList.size) % suggestionList.size
        }
        return currentSuggestionIndex
    }

    /**
     * 候補の表示・重複判定用キーを生成します。
     */
    fun getCandidateDisplayKey(c: Candidate, showAnnotation: Boolean): String {
        val annotation = c.annotation
        return if (showAnnotation && !annotation.isNullOrEmpty()) {
            "${c.candidate};$annotation"
        } else {
            c.candidate
        }
    }

    /**
     * 重複を除外した表示用候補文字列のリストを取得します。
     */
    fun getAllCandidateItems(list: List<Candidate> = _candidateList, showAnnotation: Boolean): List<String> =
        list.map { getCandidateDisplayKey(it, showAnnotation) }.distinct()

    /**
     * 表示用補完候補リストを取得します。
     */
    fun getAllSuggestionItems(list: List<String> = suggestionList): List<String> = list.toList()
}
