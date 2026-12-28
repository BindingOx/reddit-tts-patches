/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Finds the text range of a sentence in the paragraphs of an item.
 * Matching ignores everything except letters and digits.
 */
public final class SentenceLocator {
    public static final class Range {
        public final int paragraphIndex;
        public final int start;
        public final int end;

        Range(int paragraphIndex, int start, int end) {
            this.paragraphIndex = paragraphIndex;
            this.start = start;
            this.end = end;
        }
    }

    private static final class MappedChar {
        final int paragraphIndex;
        final int rawStart;
        final int rawEnd;

        MappedChar(int paragraphIndex, int rawStart, int rawEnd) {
            this.paragraphIndex = paragraphIndex;
            this.rawStart = rawStart;
            this.rawEnd = rawEnd;
        }
    }

    private SentenceLocator() {
    }

    public static List<Range> locate(List<String> paragraphs, List<String> sentences,
                                     int targetSentenceIndex) {
        if (paragraphs == null || paragraphs.isEmpty()
                || sentences == null || targetSentenceIndex < 0
                || targetSentenceIndex >= sentences.size()) {
            return Collections.emptyList();
        }

        StringBuilder compact = new StringBuilder();
        List<MappedChar> mapped = new ArrayList<>();
        for (int paragraphIndex = 0; paragraphIndex < paragraphs.size(); paragraphIndex++) {
            String paragraph = paragraphs.get(paragraphIndex);
            if (paragraph == null || paragraph.isEmpty()) continue;
            for (int i = 0; i < paragraph.length(); ) {
                int codePoint = paragraph.codePointAt(i);
                int charCount = Character.charCount(codePoint);
                if (Character.isLetterOrDigit(codePoint)) {
                    compact.appendCodePoint(codePoint);
                    int rawStart = i;
                    int rawEnd = i + charCount;
                    for (int j = 0; j < charCount; j++) {
                        mapped.add(new MappedChar(paragraphIndex, rawStart, rawEnd));
                    }
                }
                i += charCount;
            }
        }
        if (compact.length() == 0) return Collections.emptyList();

        int cursor = 0;
        for (int sentenceIndex = 0; sentenceIndex <= targetSentenceIndex; sentenceIndex++) {
            String sentence = sentences.get(sentenceIndex);
            if (sentence == null || sentence.isEmpty()) continue;
            String needle = normalize(sentence);
            if (needle.isEmpty()) continue;

            int matchIndex = compact.indexOf(needle, cursor);
            if (matchIndex < 0) continue;
            if (sentenceIndex == targetSentenceIndex) {
                return buildRanges(paragraphs, mapped, matchIndex, matchIndex + needle.length());
            }
            cursor = matchIndex + needle.length();
        }
        return Collections.emptyList();
    }

    private static String normalize(String text) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            if (Character.isLetterOrDigit(codePoint)) {
                builder.appendCodePoint(codePoint);
            }
            i += Character.charCount(codePoint);
        }
        return builder.toString();
    }

    private static List<Range> buildRanges(List<String> paragraphs, List<MappedChar> mapped,
                                           int matchStart, int matchEnd) {
        List<Range> ranges = new ArrayList<>();
        int position = matchStart;
        while (position < matchEnd) {
            int paragraphIndex = mapped.get(position).paragraphIndex;
            int firstPosition = position;
            while (position < matchEnd && mapped.get(position).paragraphIndex == paragraphIndex) {
                position++;
            }
            Range range = buildRange(paragraphs.get(paragraphIndex), mapped, firstPosition, position);
            if (range != null) ranges.add(range);
        }
        return ranges;
    }

    private static Range buildRange(String paragraph, List<MappedChar> mapped,
                                    int firstPosition, int endPosition) {
        if (paragraph == null || firstPosition >= endPosition) return null;
        int start = mapped.get(firstPosition).rawStart;
        int end = mapped.get(endPosition - 1).rawEnd;
        if (start < 0 || end < start) return null;
        if (end > paragraph.length()) end = paragraph.length();

        while (end < paragraph.length()) {
            int codePoint = paragraph.codePointAt(end);
            if (!isEndPunctuation(codePoint)) break;
            end += Character.charCount(codePoint);
        }
        if (end <= start) return null;
        return new Range(mapped.get(firstPosition).paragraphIndex, start, end);
    }

    private static boolean isEndPunctuation(int codePoint) {
        if (Character.isLetterOrDigit(codePoint) || Character.isWhitespace(codePoint)
                || Character.isISOControl(codePoint)) {
            return false;
        }
        switch (Character.getType(codePoint)) {
            case Character.CONNECTOR_PUNCTUATION:
            case Character.DASH_PUNCTUATION:
            case Character.END_PUNCTUATION:
            case Character.FINAL_QUOTE_PUNCTUATION:
            case Character.INITIAL_QUOTE_PUNCTUATION:
            case Character.OTHER_PUNCTUATION:
            case Character.START_PUNCTUATION:
                return true;
            default:
                return false;
        }
    }
}
