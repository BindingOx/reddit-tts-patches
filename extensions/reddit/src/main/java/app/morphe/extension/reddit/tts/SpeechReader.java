/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Reads the sentences of items in order, with a text to speech engine.
 * All methods must be called on the same thread.
 */
public final class SpeechReader {
    public interface Source {
        @Nullable
        String next(@Nullable String itemId);

        @Nullable
        String previous(String itemId);

        @Nullable
        String getMarkdown(String itemId);
    }

    public interface Engine {
        void speak(String text, String utteranceId);

        void playDelimiter(String utteranceId);

        void stop();
    }

    public interface Listener {
        void onStateChanged(State state);

        void onItemChanged(String itemId);

        void onSentence(String itemId, int index, String sentence);
    }

    public enum State {
        STOPPED,
        PLAYING,
        PAUSED
    }

    private static final class Item {
        final String id;
        final SpeechText.Parsed parsed;
        final List<String> sentences;

        Item(String id, SpeechText.Parsed parsed) {
            this.id = id;
            this.parsed = parsed;
            this.sentences = parsed.spokenSentences;
        }
    }

    private final Source source;
    private final Engine engine;
    private final Listener listener;
    private final BooleanSupplier delimiterEnabled;

    private State state = State.STOPPED;
    @Nullable
    private String itemId;
    @Nullable
    private Item currentItem;
    private List<String> sentences = Collections.emptyList();
    private int sentenceIndex = -1;
    @Nullable
    private String currentUtteranceId;
    private boolean playingDelimiter;
    private long nextUtteranceNumber;

    public SpeechReader(Source source, Engine engine, Listener listener,
                        BooleanSupplier delimiterEnabled) {
        this.source = source;
        this.engine = engine;
        this.listener = listener;
        this.delimiterEnabled = delimiterEnabled;
    }

    public State getState() {
        return state;
    }

    @Nullable
    public String getItemId() {
        return itemId;
    }

    @Nullable
    public String getSentence() {
        if (itemId == null) return null;
        return sentences.get(sentenceIndex);
    }

    public int getSentenceIndex() {
        return sentenceIndex;
    }

    public List<String> getCurrentSentences() {
        return Collections.unmodifiableList(sentences);
    }

    public List<String> getAllSentences() {
        if (currentItem == null) return Collections.emptyList();
        return Collections.unmodifiableList(currentItem.parsed.allSentences);
    }

    public int getAllSentenceIndex() {
        if (currentItem == null || sentenceIndex < 0
                || sentenceIndex >= currentItem.parsed.spokenIndices.length) {
            return -1;
        }
        return currentItem.parsed.spokenIndices[sentenceIndex];
    }

    public void start(String itemId) {
        clearUtterance();
        if (state == State.PLAYING) {
            engine.stop();
        }

        Item item = findForward(itemId);
        if (item == null) {
            clearCurrent();
            changeState(State.STOPPED);
            return;
        }

        setCurrent(item, 0);
        changeState(State.PLAYING);
        notifySentence();
        speakCurrentSentence();
    }

    public void pause() {
        if (state != State.PLAYING) return;
        clearUtterance();
        engine.stop();
        changeState(State.PAUSED);
    }

    public void resume() {
        if (state != State.PAUSED || itemId == null) return;
        changeState(State.PLAYING);
        speakCurrentSentence();
    }

    public void togglePlayPause() {
        if (state == State.PLAYING) {
            pause();
        } else if (state == State.PAUSED) {
            resume();
        }
    }

    public void stop() {
        clearUtterance();
        engine.stop();
        clearCurrent();
        changeState(State.STOPPED);
    }

    public void nextSentence() {
        if (state == State.STOPPED || itemId == null) return;
        if (sentenceIndex + 1 < sentences.size()) {
            moveManually(currentItem, sentenceIndex + 1);
            return;
        }

        Item next = findNext(itemId);
        if (next == null) {
            stop();
            return;
        }
        moveManually(next, 0);
    }

    public void previousSentence() {
        if (state == State.STOPPED || itemId == null) return;
        if (sentenceIndex > 0) {
            moveManually(currentItem, sentenceIndex - 1);
            return;
        }

        Item previous = findPrevious(itemId);
        if (previous == null) return;
        moveManually(previous, previous.sentences.size() - 1);
    }

    public void nextItem() {
        if (state != State.PLAYING || itemId == null) return;
        Item next = findNext(itemId);
        if (next == null) {
            stop();
            return;
        }
        moveManually(next, 0);
    }

    public void previousItem() {
        if (state != State.PLAYING || itemId == null) return;
        Item previous = findPrevious(itemId);
        if (previous == null) {
            stop();
            return;
        }
        moveManually(previous, 0);
    }

    public void onUtteranceDone(String utteranceId) {
        if (state != State.PLAYING) return;
        if (currentUtteranceId == null || !currentUtteranceId.equals(utteranceId)) return;
        currentUtteranceId = null;

        if (playingDelimiter) {
            playingDelimiter = false;
            Item next = findNext(itemId);
            if (next == null) {
                stop();
                return;
            }
            advanceAutomatically(next, 0);
            return;
        }

        if (sentenceIndex + 1 < sentences.size()) {
            sentenceIndex++;
            notifySentence();
            speakCurrentSentence();
            return;
        }

        if (delimiterEnabled.getAsBoolean()) {
            playDelimiter();
            return;
        }

        Item next = findNext(itemId);
        if (next == null) {
            stop();
            return;
        }
        advanceAutomatically(next, 0);
    }

    private void advanceAutomatically(Item item, int index) {
        String previousItemId = itemId;
        setCurrent(item, index);
        if (isAnotherItem(previousItemId, item.id)) {
            listener.onItemChanged(item.id);
        }
        notifySentence();
        speakCurrentSentence();
    }

    private void moveManually(Item newItem, int newIndex) {
        final boolean wasPlaying = state == State.PLAYING;
        String previousItemId = itemId;
        clearUtterance();
        if (wasPlaying) {
            engine.stop();
        }
        setCurrent(newItem, newIndex);
        if (isAnotherItem(previousItemId, newItem.id)) {
            listener.onItemChanged(newItem.id);
        }
        notifySentence();
        if (wasPlaying) {
            speakCurrentSentence();
        }
    }

    static boolean isAnotherItem(@Nullable String previousItemId, @Nullable String newItemId) {
        return newItemId != null && !newItemId.equals(previousItemId);
    }

    private void setCurrent(Item item, int index) {
        currentItem = item;
        itemId = item.id;
        sentences = item.sentences;
        sentenceIndex = index;
    }

    private void clearCurrent() {
        currentItem = null;
        itemId = null;
        sentences = Collections.emptyList();
        sentenceIndex = -1;
    }

    private void notifySentence() {
        listener.onSentence(itemId, sentenceIndex, sentences.get(sentenceIndex));
    }

    private void speakCurrentSentence() {
        String utteranceId = newUtteranceId();
        currentUtteranceId = utteranceId;
        playingDelimiter = false;
        engine.speak(sentences.get(sentenceIndex), utteranceId);
    }

    private void playDelimiter() {
        String utteranceId = newUtteranceId();
        currentUtteranceId = utteranceId;
        playingDelimiter = true;
        engine.playDelimiter(utteranceId);
    }

    private void clearUtterance() {
        currentUtteranceId = null;
        playingDelimiter = false;
    }

    private String newUtteranceId() {
        return "utterance-" + ++nextUtteranceNumber;
    }

    @Nullable
    private Item findForward(@Nullable String fromItemId) {
        String currentId = fromItemId;
        while (currentId != null) {
            Item item = loadItem(currentId);
            if (item != null) return item;
            currentId = source.next(currentId);
        }
        return null;
    }

    @Nullable
    private Item findNext(String fromItemId) {
        return findForward(source.next(fromItemId));
    }

    @Nullable
    private Item findPrevious(String fromItemId) {
        String currentId = source.previous(fromItemId);
        while (currentId != null) {
            Item item = loadItem(currentId);
            if (item != null) return item;
            currentId = source.previous(currentId);
        }
        return null;
    }

    @Nullable
    private Item loadItem(String itemId) {
        SpeechText.Parsed parsed = SpeechText.parse(source.getMarkdown(itemId));
        return parsed.spokenSentences.isEmpty() ? null : new Item(itemId, parsed);
    }

    private void changeState(State newState) {
        if (state != newState) {
            state = newState;
            listener.onStateChanged(newState);
        }
    }
}
