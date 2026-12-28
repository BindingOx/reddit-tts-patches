/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import static org.junit.Assert.assertEquals;

import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import app.morphe.extension.shared.TestEnvironment;

public class SpeechTextTest {

    @BeforeClass
    public static void bootstrap() {
        TestEnvironment.bootstrap();
    }

    private static void assertSentences(String markdown, String... expected) {
        assertEquals(Arrays.asList(expected), SpeechText.toSentences(markdown));
    }

    @Test
    public void emptyAndPunctuationOnlyTextIsDropped() {
        assertSentences(null);
        assertSentences("");
        assertSentences(" \n\t ");
        assertSentences("...");
        assertSentences("***");
        assertSentences("***\n---\n___");
        assertSentences("\uD83D\uDE00\uD83D\uDE00");
    }

    @Test
    public void paragraphsAreSeparatedByRulesAndBlankLines() {
        assertSentences("First sentence.\n---\nSecond sentence.",
                "First sentence.", "Second sentence.");
        assertSentences("First.\n***\nSecond.\n___\nThird.",
                "First.", "Second.", "Third.");
        assertSentences("First.\n\n- - -\nSecond.",
                "First.", "Second.");
        assertSentences("Line one\nline two\n\nLine three  \n\tline four",
                "Line one line two", "Line three line four");
    }

    @Test
    public void headingsAndListItemsStartBlocks() {
        assertSentences("# Title\nBody text.",
                "Title", "Body text.");
        assertSentences("- one\n- two\n1. three\n2) four",
                "one", "two", "three", "four");
        assertSentences("Intro.\n- item one\n- item two\n\nOutro.",
                "Intro.", "item one", "item two", "Outro.");
    }

    @Test
    public void quotesListsAndLinksAreConverted() {
        assertSentences("> First.\n&gt; Second.");
        assertSentences("a &gt; b &lt; c.", "a > b < c.");
        assertSentences("See [this page](https://example.com/a_(b)) now.",
                "See this page now.");
        assertSentences("- *bold* ~~gone~~ [link](https://example.com)",
                "bold gone link");
    }

    @Test
    public void quoteThenBlankLineThenReply() {
        assertSentences("> Quoted.\n\nReply.", "Reply.");
    }

    @Test
    public void unmarkedLineDirectlyAfterQuoteBelongsToQuote() {
        assertSentences("> Quoted.\nStill quoted.\n\nReply.", "Reply.");
    }

    @Test
    public void encodedQuoteLine() {
        assertSentences("&gt; Quoted.\n\nReply.", "Reply.");
        assertSentences("&gt; Only quoted.");
    }

    @Test
    public void nestedQuotes() {
        assertSentences(">> Quoted.\n\nReply.", "Reply.");
        assertSentences("> > Quoted.\n\nReply.", "Reply.");
    }

    @Test
    public void replyQuoteReplyKeepsOrder() {
        assertSentences("Before.\n> Quoted.\n\nAfter.", "Before.", "After.");
    }

    @Test
    public void spoilerIsStillRead() {
        assertSentences(">!text!<", "text");
        assertSentences("Before >!hidden!< after.", "Before hidden after.");
    }

    @Test
    public void onlyQuoteGivesNoSentences() {
        assertSentences("> Only quoted.");
        assertSentences("> First.\n> Second.");
    }

    @Test
    public void quotedSentenceIsSkippedWhenLocatingHighlight() {
        SpeechText.Parsed parsed = SpeechText.parse("> I know that.\n\nNo.");
        assertEquals(Arrays.asList("I know that.", "No."), parsed.allSentences);
        assertEquals(Collections.singletonList("No."), parsed.spokenSentences);
        assertEquals(1, parsed.spokenIndices.length);
        assertEquals(1, parsed.spokenIndices[0]);

        List<String> paragraphs = Arrays.asList("I know that.", "No.");
        List<SentenceLocator.Range> ranges = SentenceLocator.locate(
                paragraphs, parsed.allSentences, parsed.spokenIndices[0]);
        assertEquals(1, ranges.size());
        assertEquals(1, ranges.get(0).paragraphIndex);
        assertEquals(0, ranges.get(0).start);
        assertEquals(3, ranges.get(0).end);
    }

    @Test
    public void doubleSpacesAndAbbreviationsDoNotLoseText() {
        assertSentences("First sentence.  Second sentence.",
                "First sentence.", "Second sentence.");
        assertSentences("First sentence.\n  Second sentence.",
                "First sentence.", "Second sentence.");

        List<String> sentences = SpeechText.toSentences("Dr. Smith went home. He slept.");
        assertEquals("Dr. Smith went home. He slept.", String.join(" ", sentences));
    }

    @Test
    public void veryLongSentencesAreCutWithoutLosingText() {
        String noSpaces = "a".repeat(5000);
        List<String> noSpaceSentences = SpeechText.toSentences(noSpaces);
        assertEquals(2, noSpaceSentences.size());
        assertEquals(3000, noSpaceSentences.get(0).length());
        assertEquals(2000, noSpaceSentences.get(1).length());
        assertEquals(noSpaces, String.join("", noSpaceSentences));

        String words = "word ".repeat(1000).trim();
        List<String> wordSentences = SpeechText.toSentences(words);
        for (String part : wordSentences) {
            assertEquals(true, part.length() <= 3000);
        }
        assertEquals(words, String.join(" ", wordSentences));
    }

    @Test
    public void longSentencesNeverSplitSurrogatePairs() {
        String text = "a" + "\uD83D\uDE00".repeat(1500);
        List<String> sentences = SpeechText.toSentences(text);
        assertEquals(text, String.join("", sentences));
        for (String part : sentences) {
            for (int i = 0; i < part.length(); i++) {
                char c = part.charAt(i);
                if (Character.isHighSurrogate(c)) {
                    assertEquals(true, i + 1 < part.length()
                            && Character.isLowSurrogate(part.charAt(i + 1)));
                    i++;
                } else {
                    assertEquals(false, Character.isLowSurrogate(c));
                }
            }
        }
    }

    @Test
    public void japaneseTextIsSplit() {
        Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.JAPAN);
        try {
            assertSentences("これは文です。次の文です。",
                    "これは文です。", "次の文です。");
            String longJapanese = "あ".repeat(3500);
            List<String> sentences = SpeechText.toSentences(longJapanese);
            assertEquals(longJapanese, String.join("", sentences));
            assertEquals(true, sentences.get(0).length() <= 3000);
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    public void lettersInOtherScriptsAreKept() {
        String supplementaryLetter = new String(Character.toChars(0x10400));
        assertSentences(supplementaryLetter + ".", supplementaryLetter + ".");
    }
}
