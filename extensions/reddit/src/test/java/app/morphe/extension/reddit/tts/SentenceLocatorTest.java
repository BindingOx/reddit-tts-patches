/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class SentenceLocatorTest {
    private static void assertRange(SentenceLocator.Range range, int paragraphIndex,
                                    int start, int end) {
        assertEquals(paragraphIndex, range.paragraphIndex);
        assertEquals(start, range.start);
        assertEquals(end, range.end);
    }

    @Test
    public void repeatedIdenticalSentencesUseNextOccurrence() {
        List<String> paragraphs = Collections.singletonList("One. Two. Two. Three.");
        List<String> sentences = Arrays.asList("Two.", "Two.");

        List<SentenceLocator.Range> ranges = SentenceLocator.locate(paragraphs, sentences, 1);

        assertEquals(1, ranges.size());
        assertRange(ranges.get(0), 0, 10, 14);
    }

    @Test
    public void sentenceWithBoldAndLinkTextMatchesPlainRawText() {
        List<String> paragraphs = Collections.singletonList(
                "Read bold words and linked words. Next sentence.");
        List<String> sentences = Arrays.asList("bold words and linked words.", "Next sentence.");

        List<SentenceLocator.Range> ranges = SentenceLocator.locate(paragraphs, sentences, 0);

        assertEquals(1, ranges.size());
        assertRange(ranges.get(0), 0, 5, 33);
    }

    @Test
    public void bulletCharsAreNotPartOfRange() {
        List<String> paragraphs = Arrays.asList(
                "\u2022 First item. Second item.",
                "\u2022 Third item.");
        List<String> sentences = Arrays.asList("First item.", "Second item.", "Third item.");

        List<SentenceLocator.Range> ranges = SentenceLocator.locate(paragraphs, sentences, 2);

        assertEquals(1, ranges.size());
        assertRange(ranges.get(0), 1, 2, 13);
    }

    @Test
    public void missingSentenceLeavesCursorUnchanged() {
        List<String> paragraphs = Collections.singletonList("Second.");
        List<String> sentences = Arrays.asList("Missing sentence.", "Second.");

        assertTrue(SentenceLocator.locate(paragraphs, sentences, 0).isEmpty());

        List<SentenceLocator.Range> ranges = SentenceLocator.locate(paragraphs, sentences, 1);
        assertEquals(1, ranges.size());
        assertRange(ranges.get(0), 0, 0, 7);
    }

    @Test
    public void nonLatinTextMatches() {
        List<String> paragraphs = Collections.singletonList("ทดสอบ ภาษาไทย");
        List<String> sentences = Collections.singletonList("ทดสอบ ภาษาไทย");

        List<SentenceLocator.Range> ranges = SentenceLocator.locate(paragraphs, sentences, 0);

        assertEquals(1, ranges.size());
        assertRange(ranges.get(0), 0, 0, paragraphs.get(0).length());
    }

    @Test
    public void emojiSurrogatePairsPreserveRawOffsets() {
        List<String> paragraphs = Collections.singletonList("\uD83D\uDE00 Hello.");
        List<String> sentences = Collections.singletonList("Hello.");

        List<SentenceLocator.Range> ranges = SentenceLocator.locate(paragraphs, sentences, 0);

        assertEquals(1, ranges.size());
        assertRange(ranges.get(0), 0, 3, 9);
    }

    @Test
    public void sentenceSpanningParagraphsReturnsPartPerParagraph() {
        List<String> paragraphs = Arrays.asList("First part,", "second part!");
        List<String> sentences = Collections.singletonList("First part second part");

        List<SentenceLocator.Range> ranges = SentenceLocator.locate(paragraphs, sentences, 0);

        assertEquals(2, ranges.size());
        assertRange(ranges.get(0), 0, 0, 11);
        assertRange(ranges.get(1), 1, 0, 12);
    }

    @Test
    public void emptyItemReturnsNoRanges() {
        List<String> sentences = Collections.singletonList("Anything.");
        assertTrue(SentenceLocator.locate(Collections.emptyList(), sentences, 0).isEmpty());
        assertTrue(SentenceLocator.locate(Collections.singletonList(""), sentences, 0).isEmpty());
        assertTrue(SentenceLocator.locate(Collections.singletonList("Text"), Collections.emptyList(), 0)
                .isEmpty());
        assertTrue(SentenceLocator.locate(null, sentences, 0).isEmpty());
        assertTrue(SentenceLocator.locate(Collections.singletonList("Text"), sentences, -1).isEmpty());
        assertTrue(SentenceLocator.locate(Collections.singletonList("Text"), sentences, 5).isEmpty());
    }
}
