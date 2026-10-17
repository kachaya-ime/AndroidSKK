package io.github.kachaya.ime.zenz;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Zenz かな漢字変換エンジンが出力する変換候補データモデルです。
 */
public class ZenzCandidate {
    private final String reading;
    private final String surface;
    private final List<AlignmentPair> alignments;

    /**
     * 読みと表記の文節/ブロックごとの対応関係（アライメント）を表すクラスです。
     */
    public static class AlignmentPair {
        public final String reading;
        public final String surface;

        public AlignmentPair(String reading, String surface) {
            this.reading = reading;
            this.surface = surface;
        }

        public String getReading() {
            return reading;
        }

        public String getSurface() {
            return surface;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            AlignmentPair pair = (AlignmentPair) o;
            return Objects.equals(reading, pair.reading) &&
                   Objects.equals(surface, pair.surface);
        }

        @Override
        public int hashCode() {
            return Objects.hash(reading, surface);
        }

        @Override
        public String toString() {
            return reading + "|" + surface;
        }
    }

    /**
     * 新しい変換候補インスタンスを自動アライメント解析を行って構築します。
     *
     * @param reading 読み文字列（ひらがな）
     * @param surface 変換後の表記文字列
     * @return 自動アライメントが解析・設定された ZenzCandidate オブジェクト
     */
    public static ZenzCandidate create(String reading, String surface) {
        return new ZenzCandidate(reading, surface);
    }

    /**
     * 新しい変換候補インスタンスを構築します。
     *
     * @param reading    読み文字列（ひらがな）
     * @param surface    変換後の表記文字列
     * @param alignments ブロックごとの読みと表記のアライメントリスト
     */
    public ZenzCandidate(String reading, String surface, List<AlignmentPair> alignments) {
        this.reading = reading;
        this.surface = surface;
        this.alignments = alignments != null && !alignments.isEmpty()
                ? Collections.unmodifiableList(new ArrayList<>(alignments))
                : Collections.singletonList(new AlignmentPair(reading, surface));
    }

    /**
     * 新しい変換候補インスタンスを構築します（自動アライメント解析付き）。
     *
     * @param reading 読み文字列（ひらがな）
     * @param surface 変換後の表記文字列
     */
    public ZenzCandidate(String reading, String surface) {
        this(reading, surface, alignReadingAndSurface(reading, surface));
    }

    /**
     * @return 読み文字列
     */
    public String getReading() {
        return reading;
    }

    /**
     * @return 変換後の表記文字列
     */
    public String getSurface() {
        return surface;
    }

    /**
     * @return 各ブロックの読みと表記のアライメントリスト
     */
    public List<AlignmentPair> getAlignments() {
        return alignments;
    }

    // --- 内部アライメント自動抽出ロジック ---

    /**
     * 入力された読みと表記から自動アライメントを解析・抽出します。
     */
    public static List<AlignmentPair> alignReadingAndSurface(String reading, String surface) {
        List<AlignmentPair> alignments = new ArrayList<>();
        if (reading == null || reading.isEmpty() || surface == null || surface.isEmpty()) {
            return alignments;
        }

        String normReading = toWideKatakana(reading);
        List<String> segments = segmentSurface(surface);

        int readingIdx = 0;
        int nReading = normReading.length();

        for (int i = 0; i < segments.size(); i++) {
            String seg = segments.get(i);
            boolean isKanji = isKanjiBlock(seg);

            if (!isKanji) {
                String normSeg = toWideKatakana(seg);
                int matchPos = normReading.indexOf(normSeg, readingIdx);

                if (matchPos == readingIdx) {
                    String origReading = reading.substring(readingIdx, Math.min(reading.length(), readingIdx + seg.length()));
                    alignments.add(new AlignmentPair(origReading, seg));
                    readingIdx += normSeg.length();
                } else if (matchPos != -1 && matchPos - readingIdx < 8) {
                    String matchedReading = reading.substring(readingIdx, Math.min(reading.length(), matchPos));
                    alignments.add(new AlignmentPair(matchedReading, seg));
                    readingIdx = matchPos + normSeg.length();
                } else {
                    alignments.add(new AlignmentPair(seg, seg));
                }
            } else {
                String nextAnchor = null;
                if (i + 1 < segments.size()) {
                    nextAnchor = toWideKatakana(segments.get(i + 1));
                }

                int endIdx = nReading;
                if (nextAnchor != null && !nextAnchor.isEmpty()) {
                    int anchorPos = normReading.indexOf(nextAnchor, readingIdx + 1);
                    if (anchorPos != -1) {
                        endIdx = anchorPos;
                    }
                }

                if (readingIdx < endIdx) {
                    String matchedReading = reading.substring(readingIdx, Math.min(reading.length(), endIdx));
                    alignments.add(new AlignmentPair(matchedReading, seg));
                    readingIdx = endIdx;
                } else {
                    alignments.add(new AlignmentPair("", seg));
                }
            }
        }

        if (readingIdx < reading.length() && !alignments.isEmpty()) {
            AlignmentPair last = alignments.get(alignments.size() - 1);
            String extraReading = reading.substring(readingIdx);
            alignments.set(alignments.size() - 1, new AlignmentPair(last.reading + extraReading, last.surface));
        }

        return alignments;
    }

    private static boolean isKanjiBlock(String str) {
        if (str == null || str.isEmpty()) {
            return false;
        }
        int codePoint = str.codePointAt(0);
        return Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN ||
                (codePoint >= 0x4E00 && codePoint <= 0x9FFF) ||
                (codePoint >= 0x3400 && codePoint <= 0x4DBF) ||
                codePoint == 0x3005; // 々
    }

    private static List<String> segmentSurface(String surface) {
        List<String> segments = new ArrayList<>();
        if (surface == null || surface.isEmpty()) {
            return segments;
        }

        StringBuilder sb = new StringBuilder();
        boolean currentIsKanji = isKanjiBlock(String.valueOf(surface.charAt(0)));

        for (int i = 0; i < surface.length(); i++) {
            char c = surface.charAt(i);
            boolean isK = isKanjiBlock(String.valueOf(c));
            if (isK == currentIsKanji) {
                sb.append(c);
            } else {
                if (sb.length() > 0) {
                    segments.add(sb.toString());
                    sb.setLength(0);
                }
                sb.append(c);
                currentIsKanji = isK;
            }
        }
        if (sb.length() > 0) {
            segments.add(sb.toString());
        }
        return segments;
    }

    private static String toWideKatakana(String input) {
        if (input == null) return null;
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c >= 'ぁ' && c <= 'ゖ') {
                sb.append((char) (c + 0x60));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ZenzCandidate candidate = (ZenzCandidate) o;
        return Objects.equals(reading, candidate.reading) &&
               Objects.equals(surface, candidate.surface) &&
               Objects.equals(alignments, candidate.alignments);
    }

    @Override
    public int hashCode() {
        return Objects.hash(reading, surface, alignments);
    }

    @Override
    public String toString() {
        return "ZenzCandidate{" +
               "reading='" + reading + '\'' +
               ", surface='" + surface + '\'' +
               ", alignments=" + alignments +
               '}';
    }
}
