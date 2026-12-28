/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import androidx.annotation.Nullable;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import app.morphe.extension.reddit.patches.ShowPostTextInFeedPatch;

/**
 * Converts the Markdown of a post to sentences for text to speech.
 */
final class SpeechText {
    private static final int MAX_UTTERANCE_LENGTH = 3000;

    private static final Pattern HORIZONTAL_RULE = Pattern.compile("\\s*(?:[-*_]\\s*){3,}");
    private static final Pattern HEADING = Pattern.compile("\\s{0,3}#{1,6}\\s+.*");
    private static final Pattern LIST_ITEM = Pattern.compile("\\s*(?:[-*+]|\\d+[.)])\\s+.*");
    private static final Pattern QUOTE_LINE = Pattern.compile(" {0,3}(?:>|&gt;)(?!!).*");
    private static final Pattern SPOILER = Pattern.compile(
            "(?:>|&gt;)!(.*?)!(?:&lt;|<)", Pattern.DOTALL);

    static final class Parsed {
        final List<String> allSentences;
        final List<String> spokenSentences;
        final int[] spokenIndices;

        Parsed(List<String> allSentences, List<String> spokenSentences, int[] spokenIndices) {
            this.allSentences = allSentences;
            this.spokenSentences = spokenSentences;
            this.spokenIndices = spokenIndices;
        }
    }

    private static final class Block {
        final String text;
        final boolean quoted;

        Block(String text, boolean quoted) {
            this.text = text;
            this.quoted = quoted;
        }
    }

    private SpeechText() {
    }

    static List<String> toSentences(@Nullable String markdown) {
        return parse(markdown).spokenSentences;
    }

    static Parsed parse(@Nullable String markdown) {
        List<String> allSentences = new ArrayList<>();
        List<String> spokenSentences = new ArrayList<>();
        List<Integer> spokenIndices = new ArrayList<>();
        if (markdown == null || markdown.isEmpty()) {
            return new Parsed(allSentences, spokenSentences, new int[0]);
        }

        List<Block> blocks = new ArrayList<>();
        StringBuilder block = new StringBuilder();
        boolean blockQuoted = false;
        for (String line : markdown.split("\n", -1)) {
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }

            if (line.trim().isEmpty() || HORIZONTAL_RULE.matcher(line).matches()) {
                flushBlock(blocks, block, blockQuoted);
                blockQuoted = false;
            } else if (HEADING.matcher(line).matches()) {
                flushBlock(blocks, block, blockQuoted);
                blockQuoted = false;
                blocks.add(new Block(line, false));
            } else if (LIST_ITEM.matcher(line).matches()) {
                flushBlock(blocks, block, blockQuoted);
                blockQuoted = false;
                block.append(line);
            } else if (QUOTE_LINE.matcher(line).matches()) {
                if (!blockQuoted) {
                    flushBlock(blocks, block, false);
                }
                if (block.length() > 0) {
                    block.append('\n');
                }
                block.append(line);
                blockQuoted = true;
            } else {
                // A line directly after a quote belongs to the quote, as Reddit shows it.
                if (block.length() > 0) {
                    block.append('\n');
                }
                block.append(line);
            }
        }
        flushBlock(blocks, block, blockQuoted);

        for (Block markdownBlock : blocks) {
            String unwrapped = SPOILER.matcher(markdownBlock.text).replaceAll("$1");
            String plainText = ShowPostTextInFeedPatch.toUncutPlainText(unwrapped);
            if (plainText.isEmpty()) continue;
            int firstSentence = allSentences.size();
            addSentences(allSentences, plainText);
            if (!markdownBlock.quoted) {
                for (int i = firstSentence; i < allSentences.size(); i++) {
                    spokenSentences.add(allSentences.get(i));
                    spokenIndices.add(i);
                }
            }
        }

        int[] indices = new int[spokenIndices.size()];
        for (int i = 0; i < indices.length; i++) {
            indices[i] = spokenIndices.get(i);
        }
        return new Parsed(allSentences, spokenSentences, indices);
    }

    private static void flushBlock(List<Block> blocks, StringBuilder block, boolean quoted) {
        if (block.length() > 0) {
            blocks.add(new Block(block.toString(), quoted));
            block.setLength(0);
        }
    }

    private static void addSentences(List<String> sentences, String text) {
        BreakIterator iterator = BreakIterator.getSentenceInstance(Locale.getDefault());
        iterator.setText(text);
        int start = iterator.first();
        for (int end = iterator.next(); end != BreakIterator.DONE; start = end, end = iterator.next()) {
            addSentence(sentences, text.substring(start, end));
        }
    }

    private static void addSentence(List<String> sentences, String rawSentence) {
        String sentence = rawSentence.trim();
        if (sentence.isEmpty() || !hasLetterOrDigit(sentence)) return;

        if (sentence.length() <= MAX_UTTERANCE_LENGTH) {
            sentences.add(sentence);
            return;
        }

        int start = 0;
        final int length = sentence.length();
        while (length - start > MAX_UTTERANCE_LENGTH) {
            int end = start + MAX_UTTERANCE_LENGTH;
            if (Character.isHighSurrogate(sentence.charAt(end - 1))
                    && Character.isLowSurrogate(sentence.charAt(end))) {
                end--;
            }

            int space = sentence.lastIndexOf(' ', end - 1);
            if (space >= start) {
                addPart(sentences, sentence.substring(start, space));
                start = space + 1;
            } else {
                addPart(sentences, sentence.substring(start, end));
                start = end;
            }
            while (start < length && sentence.charAt(start) == ' ') {
                start++;
            }
        }
        if (start < length) {
            addPart(sentences, sentence.substring(start));
        }
    }

    private static void addPart(List<String> sentences, String rawPart) {
        String part = rawPart.trim();
        if (!part.isEmpty()) {
            sentences.add(part);
        }
    }

    private static boolean hasLetterOrDigit(String text) {
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            if (Character.isLetterOrDigit(codePoint)) return true;
            i += Character.charCount(codePoint);
        }
        return false;
    }
}
