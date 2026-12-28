/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.morphe.extension.shared.TestEnvironment;

public class SpeechReaderTest {

    @BeforeClass
    public static void bootstrap() {
        TestEnvironment.bootstrap();
    }

    private static final class FakeSource implements SpeechReader.Source {
        private final List<String> ids = new ArrayList<>();
        private final Map<String, String> markdown = new HashMap<>();

        FakeSource add(String id, String text) {
            ids.add(id);
            if (text != null) {
                markdown.put(id, text);
            }
            return this;
        }

        @Override
        public String next(String itemId) {
            if (itemId == null) {
                return ids.isEmpty() ? null : ids.get(0);
            }
            int index = ids.indexOf(itemId);
            return index >= 0 && index + 1 < ids.size() ? ids.get(index + 1) : null;
        }

        @Override
        public String previous(String itemId) {
            int index = ids.indexOf(itemId);
            return index > 0 ? ids.get(index - 1) : null;
        }

        @Override
        public String getMarkdown(String itemId) {
            return markdown.get(itemId);
        }
    }

    private static final class FakeEngine implements SpeechReader.Engine {
        final List<String> spoken = new ArrayList<>();
        final List<String> speakIds = new ArrayList<>();
        final List<String> delimiterIds = new ArrayList<>();
        final List<String> allIds = new ArrayList<>();
        int stopCount;

        @Override
        public void speak(String text, String utteranceId) {
            spoken.add(text);
            speakIds.add(utteranceId);
            allIds.add(utteranceId);
        }

        @Override
        public void playDelimiter(String utteranceId) {
            delimiterIds.add(utteranceId);
            allIds.add(utteranceId);
        }

        @Override
        public void stop() {
            stopCount++;
        }

        String lastSpeakId() {
            return speakIds.get(speakIds.size() - 1);
        }

        String lastDelimiterId() {
            return delimiterIds.get(delimiterIds.size() - 1);
        }
    }

    private static final class FakeListener implements SpeechReader.Listener {
        final List<SpeechReader.State> states = new ArrayList<>();
        final List<String> itemChanges = new ArrayList<>();
        final List<String> sentences = new ArrayList<>();

        @Override
        public void onStateChanged(SpeechReader.State state) {
            states.add(state);
        }

        @Override
        public void onItemChanged(String itemId) {
            itemChanges.add(itemId);
        }

        @Override
        public void onSentence(String itemId, int index, String sentence) {
            sentences.add(itemId + ":" + index + ":" + sentence);
        }
    }

    private static final class Fixture {
        final FakeSource source = new FakeSource();
        final FakeEngine engine = new FakeEngine();
        final FakeListener listener = new FakeListener();
        boolean delimiterEnabled;
        final SpeechReader reader;

        Fixture() {
            reader = new SpeechReader(source, engine, listener, () -> delimiterEnabled);
        }

        void done(String utteranceId) {
            reader.onUtteranceDone(utteranceId);
        }

        void doneLastSpeak() {
            done(engine.lastSpeakId());
        }
    }

    @Test
    public void startSpeaksFirstSentence() {
        Fixture f = new Fixture();
        f.source.add("a", "One. Two.");

        f.reader.start("a");

        assertEquals(SpeechReader.State.PLAYING, f.reader.getState());
        assertEquals("a", f.reader.getItemId());
        assertEquals(0, f.reader.getSentenceIndex());
        assertEquals("One.", f.reader.getSentence());
        assertEquals(Arrays.asList("One."), f.engine.spoken);
        assertEquals(1, f.listener.states.size());
        assertEquals(SpeechReader.State.PLAYING, f.listener.states.get(0));
        assertTrue(f.listener.itemChanges.isEmpty());
        assertEquals(Arrays.asList("a:0:One."), f.listener.sentences);
    }

    @Test
    public void isAnotherItemRule() {
        assertTrue(SpeechReader.isAnotherItem("a", "b"));
        assertTrue(SpeechReader.isAnotherItem(null, "a"));
        assertFalse(SpeechReader.isAnotherItem("a", "a"));
        assertFalse(SpeechReader.isAnotherItem(null, null));
    }

    @Test
    public void itemChangeNotifiesOnlyWhenAnotherItemBecomesCurrent() {
        Fixture f = new Fixture();
        f.source.add("a", "A1. A2.");
        f.source.add("empty", "");
        f.source.add("b", "B1. B2.");
        f.source.add("c", "C1.");
        f.reader.start("a");
        assertTrue(f.listener.itemChanges.isEmpty());

        f.reader.nextSentence();
        assertTrue(f.listener.itemChanges.isEmpty());

        f.reader.nextSentence();
        assertEquals(Arrays.asList("b"), f.listener.itemChanges);

        f.reader.previousSentence();
        assertEquals(Arrays.asList("b", "a"), f.listener.itemChanges);

        f.reader.nextItem();
        assertEquals(Arrays.asList("b", "a", "b"), f.listener.itemChanges);

        f.doneLastSpeak();
        assertTrue(f.listener.itemChanges.size() == 3);
        f.doneLastSpeak();
        assertEquals(Arrays.asList("b", "a", "b", "c"), f.listener.itemChanges);
    }

    @Test
    public void startSkipsEmptyItemsAndStopsWhenNoneRemain() {
        Fixture f = new Fixture();
        f.source.add("empty", " ");
        f.source.add("rule", "---");
        f.source.add("a", "Hello.");
        f.source.add("lastEmpty", "");

        f.reader.start("empty");
        assertEquals("a", f.reader.getItemId());
        assertEquals("Hello.", f.reader.getSentence());
        assertEquals(Arrays.asList("Hello."), f.engine.spoken);

        f.doneLastSpeak();
        assertEquals(SpeechReader.State.STOPPED, f.reader.getState());
        assertNull(f.reader.getItemId());
        assertNull(f.reader.getSentence());
        assertEquals(-1, f.reader.getSentenceIndex());
        assertEquals(Arrays.asList(SpeechReader.State.PLAYING, SpeechReader.State.STOPPED),
                f.listener.states);
    }

    @Test
    public void quoteOnlyCommentIsSkippedLikeEmptyComment() {
        Fixture f = new Fixture();
        f.source.add("a", "A1.");
        f.source.add("quote", "> Quoted.");
        f.source.add("b", "B1.");

        f.reader.start("a");
        f.doneLastSpeak();
        assertEquals("b", f.reader.getItemId());
        assertEquals("B1.", f.reader.getSentence());
        assertEquals(Arrays.asList("A1.", "B1."), f.engine.spoken);

        Fixture g = new Fixture();
        g.source.add("a", "A1.");
        g.source.add("quote", "> Quoted.\n&gt; Nested.");
        g.source.add("b", "B1.");

        g.reader.start("quote");
        assertEquals("b", g.reader.getItemId());
        assertEquals("B1.", g.reader.getSentence());
        assertEquals(Arrays.asList("B1."), g.engine.spoken);
    }

    @Test
    public void startWithNoReadableItemStops() {
        Fixture f = new Fixture();
        f.source.add("empty", "");

        f.reader.start("empty");

        assertEquals(SpeechReader.State.STOPPED, f.reader.getState());
        assertTrue(f.engine.spoken.isEmpty());
        assertTrue(f.listener.states.isEmpty());
    }

    @Test
    public void utteranceDoneMovesThroughSentencesAndItems() {
        Fixture f = new Fixture();
        f.source.add("a", "A1. A2.");
        f.source.add("empty", "");
        f.source.add("b", "B1.");

        f.reader.start("a");
        f.doneLastSpeak();
        assertEquals("a", f.reader.getItemId());
        assertEquals(1, f.reader.getSentenceIndex());
        assertEquals("A2.", f.reader.getSentence());
        assertEquals(Arrays.asList("A1.", "A2."), f.engine.spoken);

        f.doneLastSpeak();
        assertEquals("b", f.reader.getItemId());
        assertEquals(0, f.reader.getSentenceIndex());
        assertEquals("B1.", f.reader.getSentence());
        assertEquals(Arrays.asList("A1.", "A2.", "B1."), f.engine.spoken);
        assertEquals(Arrays.asList("a:0:A1.", "a:1:A2.", "b:0:B1."), f.listener.sentences);
    }

    @Test
    public void staleAndDuplicateUtteranceIdsAreIgnored() {
        Fixture f = new Fixture();
        f.source.add("a", "One. Two.");

        f.reader.start("a");
        String firstId = f.engine.lastSpeakId();
        f.reader.nextSentence();
        String secondId = f.engine.lastSpeakId();
        assertEquals(2, f.engine.spoken.size());
        assertTrue(!firstId.equals(secondId));

        f.done(firstId);
        assertEquals("a", f.reader.getItemId());
        assertEquals(1, f.reader.getSentenceIndex());
        assertEquals(2, f.engine.spoken.size());

        f.done(secondId);
        assertEquals(SpeechReader.State.STOPPED, f.reader.getState());
        f.done(secondId);
        assertEquals(SpeechReader.State.STOPPED, f.reader.getState());
        assertEquals(2, f.engine.spoken.size());
    }

    @Test
    public void pauseResumeAndToggle() {
        Fixture f = new Fixture();
        f.source.add("a", "One. Two.");
        f.reader.start("a");
        String firstId = f.engine.lastSpeakId();

        f.reader.pause();
        assertEquals(SpeechReader.State.PAUSED, f.reader.getState());
        assertEquals("One.", f.reader.getSentence());
        assertEquals(1, f.engine.stopCount);

        f.reader.pause();
        assertEquals(1, f.engine.stopCount);
        assertEquals(Arrays.asList(SpeechReader.State.PLAYING, SpeechReader.State.PAUSED),
                f.listener.states);

        f.reader.resume();
        assertEquals(SpeechReader.State.PLAYING, f.reader.getState());
        assertEquals("One.", f.reader.getSentence());
        assertEquals(Arrays.asList("One.", "One."), f.engine.spoken);
        assertTrue(!firstId.equals(f.engine.lastSpeakId()));
        f.done(firstId);
        assertEquals("One.", f.reader.getSentence());

        f.reader.togglePlayPause();
        assertEquals(SpeechReader.State.PAUSED, f.reader.getState());
        f.reader.togglePlayPause();
        assertEquals(SpeechReader.State.PLAYING, f.reader.getState());
        assertEquals("One.", f.reader.getSentence());

        f.reader.stop();
        f.reader.togglePlayPause();
        assertEquals(SpeechReader.State.STOPPED, f.reader.getState());
    }

    @Test
    public void skipWhilePausedMovesWithoutSpeaking() {
        Fixture f = new Fixture();
        f.source.add("a", "A1. A2.");
        f.source.add("empty", "");
        f.source.add("b", "B1. B2.");
        f.reader.start("a");
        f.reader.pause();
        int spokenCount = f.engine.spoken.size();

        f.reader.nextSentence();
        assertEquals("a", f.reader.getItemId());
        assertEquals(1, f.reader.getSentenceIndex());
        assertEquals("A2.", f.reader.getSentence());
        assertEquals(spokenCount, f.engine.spoken.size());

        f.reader.nextSentence();
        assertEquals("b", f.reader.getItemId());
        assertEquals(0, f.reader.getSentenceIndex());
        assertEquals("B1.", f.reader.getSentence());
        assertEquals(spokenCount, f.engine.spoken.size());

        f.reader.previousSentence();
        assertEquals("a", f.reader.getItemId());
        assertEquals(1, f.reader.getSentenceIndex());
        assertEquals("A2.", f.reader.getSentence());
        assertEquals(spokenCount, f.engine.spoken.size());
        assertEquals(SpeechReader.State.PAUSED, f.reader.getState());
        assertEquals(Arrays.asList("a:0:A1.", "a:1:A2.", "b:0:B1.", "a:1:A2."),
                f.listener.sentences);
    }

    @Test
    public void previousSentenceStaysOnFirstIfNoPreviousItem() {
        Fixture f = new Fixture();
        f.source.add("a", "One. Two.");
        f.reader.start("a");
        f.reader.previousSentence();
        assertEquals("a", f.reader.getItemId());
        assertEquals(0, f.reader.getSentenceIndex());
        assertEquals(1, f.engine.spoken.size());
        assertEquals(Arrays.asList("a:0:One."), f.listener.sentences);

        f.doneLastSpeak();
        f.reader.previousSentence();
        assertEquals(0, f.reader.getSentenceIndex());
        assertEquals(Arrays.asList("One.", "Two.", "One."), f.engine.spoken);
        assertEquals(Arrays.asList("a:0:One.", "a:1:Two.", "a:0:One."), f.listener.sentences);
    }

    @Test
    public void manualSentenceNavigationWhilePlaying() {
        Fixture f = new Fixture();
        f.source.add("a", "A1. A2.");
        f.source.add("b", "B1.");
        f.reader.start("a");

        f.reader.nextSentence();
        assertEquals(1, f.reader.getSentenceIndex());
        assertEquals("A2.", f.reader.getSentence());
        assertEquals(1, f.engine.stopCount);
        assertEquals(2, f.engine.spoken.size());
        String previousUtterance = f.engine.lastSpeakId();

        f.reader.nextSentence();
        assertEquals("b", f.reader.getItemId());
        assertEquals("B1.", f.reader.getSentence());
        assertEquals(2, f.engine.stopCount);
        assertEquals(3, f.engine.spoken.size());

        f.done(previousUtterance);
        assertEquals("b", f.reader.getItemId());
        assertEquals(3, f.engine.spoken.size());

        f.reader.previousSentence();
        assertEquals("a", f.reader.getItemId());
        assertEquals(1, f.reader.getSentenceIndex());
        assertEquals("A2.", f.reader.getSentence());
    }

    @Test
    public void nextSentencePastLastStops() {
        Fixture f = new Fixture();
        f.source.add("a", "One.");
        f.reader.start("a");

        f.reader.nextSentence();
        assertEquals(SpeechReader.State.STOPPED, f.reader.getState());
        assertNull(f.reader.getItemId());
        assertNull(f.reader.getSentence());
        assertEquals(Arrays.asList(SpeechReader.State.PLAYING, SpeechReader.State.STOPPED),
                f.listener.states);
        assertEquals(1, f.engine.stopCount);
    }

    @Test
    public void nextAndPreviousItemOnlyWorkWhilePlaying() {
        Fixture f = new Fixture();
        f.source.add("a", "A1. A2.");
        f.source.add("empty", "");
        f.source.add("b", "B1. B2.");
        f.reader.start("a");

        f.reader.nextItem();
        assertEquals("b", f.reader.getItemId());
        assertEquals(0, f.reader.getSentenceIndex());
        assertEquals("B1.", f.reader.getSentence());

        f.reader.previousItem();
        assertEquals("a", f.reader.getItemId());
        assertEquals(0, f.reader.getSentenceIndex());
        assertEquals("A1.", f.reader.getSentence());

        f.reader.pause();
        int spokenCount = f.engine.spoken.size();
        f.reader.nextItem();
        f.reader.previousItem();
        assertEquals("a", f.reader.getItemId());
        assertEquals(0, f.reader.getSentenceIndex());
        assertEquals(spokenCount, f.engine.spoken.size());

        f.reader.resume();
        f.reader.previousItem();
        assertEquals(SpeechReader.State.STOPPED, f.reader.getState());
        assertNull(f.reader.getItemId());
    }

    @Test
    public void delimiterOffGoesDirectlyToNextItem() {
        Fixture f = new Fixture();
        f.source.add("a", "A1.");
        f.source.add("b", "B1.");
        f.reader.start("a");
        f.doneLastSpeak();
        assertEquals("b", f.reader.getItemId());
        assertEquals("B1.", f.reader.getSentence());
        assertTrue(f.engine.delimiterIds.isEmpty());
        assertEquals(Arrays.asList("A1.", "B1."), f.engine.spoken);
    }

    @Test
    public void delimiterOnPlaysOnceThenMovesToNextItem() {
        Fixture f = new Fixture();
        f.delimiterEnabled = true;
        f.source.add("a", "A1. A2.");
        f.source.add("b", "B1.");
        f.reader.start("a");
        f.doneLastSpeak();

        f.doneLastSpeak();
        assertEquals(1, f.engine.delimiterIds.size());
        assertEquals("a", f.reader.getItemId());
        assertEquals(1, f.reader.getSentenceIndex());
        assertEquals("A2.", f.reader.getSentence());
        assertEquals(Arrays.asList("A1.", "A2."), f.engine.spoken);
        String delimiterId = f.engine.lastDelimiterId();

        f.done(delimiterId);
        assertEquals("b", f.reader.getItemId());
        assertEquals(0, f.reader.getSentenceIndex());
        assertEquals("B1.", f.reader.getSentence());
        assertEquals(Arrays.asList("A1.", "A2.", "B1."), f.engine.spoken);
        assertEquals(Arrays.asList("a:0:A1.", "a:1:A2.", "b:0:B1."), f.listener.sentences);

        f.doneLastSpeak();
        assertEquals(2, f.engine.delimiterIds.size());
        f.done(f.engine.lastDelimiterId());
        assertEquals(SpeechReader.State.STOPPED, f.reader.getState());
        assertEquals(2, f.engine.delimiterIds.size());
        assertEquals(Arrays.asList("A1.", "A2.", "B1."), f.engine.spoken);
    }

    @Test
    public void allUtteranceIdsAreUnique() {
        Fixture f = new Fixture();
        f.delimiterEnabled = true;
        f.source.add("a", "A1.");
        f.source.add("b", "B1.");
        f.reader.start("a");
        f.doneLastSpeak();
        f.done(f.engine.lastDelimiterId());
        f.reader.pause();
        f.reader.resume();
        f.reader.nextSentence();
        f.reader.stop();

        Set<String> unique = new HashSet<>(f.engine.allIds);
        assertEquals(f.engine.allIds.size(), unique.size());
    }

    @Test
    public void stopResetsAndPausedCallbacksAreIgnored() {
        Fixture f = new Fixture();
        f.source.add("a", "One.");
        f.reader.start("a");
        String firstId = f.engine.lastSpeakId();
        f.done(firstId);
        assertEquals(SpeechReader.State.STOPPED, f.reader.getState());
        assertNull(f.reader.getItemId());
        assertNull(f.reader.getSentence());
        assertEquals(-1, f.reader.getSentenceIndex());

        f.reader.start("a");
        String secondId = f.engine.lastSpeakId();
        f.reader.pause();
        f.done(secondId);
        assertEquals(SpeechReader.State.PAUSED, f.reader.getState());
        assertEquals(2, f.engine.spoken.size());
        assertEquals(Arrays.asList(SpeechReader.State.PLAYING, SpeechReader.State.STOPPED,
                SpeechReader.State.PLAYING, SpeechReader.State.PAUSED), f.listener.states);
    }
}
