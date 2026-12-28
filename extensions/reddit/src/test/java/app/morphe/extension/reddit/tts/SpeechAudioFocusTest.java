/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SpeechAudioFocusTest {

    private static final class FakeAccess implements SpeechAudioFocus.Access {
        boolean granted = true;
        int requestCount;
        int abandonCount;

        @Override
        public boolean request() {
            requestCount++;
            return granted;
        }

        @Override
        public void abandon() {
            abandonCount++;
        }
    }

    private static final class FakeReader {
        SpeechAudioFocus focus;
        SpeechReader.State state = SpeechReader.State.STOPPED;
        int pauseCount;
        int resumeCount;

        void play() {
            setState(SpeechReader.State.PLAYING);
        }

        void pause() {
            if (state != SpeechReader.State.PLAYING) return;
            pauseCount++;
            setState(SpeechReader.State.PAUSED);
        }

        void resume() {
            if (state != SpeechReader.State.PAUSED) return;
            resumeCount++;
            setState(SpeechReader.State.PLAYING);
        }

        void stop() {
            setState(SpeechReader.State.STOPPED);
        }

        private void setState(SpeechReader.State newState) {
            if (state == newState) return;
            state = newState;
            focus.onStateChanged(newState);
        }
    }

    private static final class Fixture {
        final FakeAccess access = new FakeAccess();
        final FakeReader reader = new FakeReader();
        final SpeechAudioFocus focus =
                new SpeechAudioFocus(access, reader::pause, reader::resume);

        Fixture() {
            reader.focus = focus;
        }
    }

    @Test
    public void requestsFocusOnceWhilePlaying() {
        Fixture f = new Fixture();
        f.reader.play();
        assertEquals(1, f.access.requestCount);

        f.focus.onStateChanged(SpeechReader.State.PLAYING);
        assertEquals(1, f.access.requestCount);
        assertEquals(0, f.access.abandonCount);
    }

    @Test
    public void userPauseAbandons() {
        Fixture f = new Fixture();
        f.reader.play();
        f.reader.pause();
        assertEquals(1, f.reader.pauseCount);
        assertEquals(SpeechReader.State.PAUSED, f.reader.state);
        assertEquals(1, f.access.abandonCount);
    }

    @Test
    public void stopAbandons() {
        Fixture f = new Fixture();
        f.reader.play();
        f.reader.stop();
        assertEquals(SpeechReader.State.STOPPED, f.reader.state);
        assertEquals(1, f.access.abandonCount);
    }

    @Test
    public void permanentLossPausesAbandonsAndGainDoesNotResume() {
        Fixture f = new Fixture();
        f.reader.play();
        f.focus.onLoss();
        assertEquals(1, f.reader.pauseCount);
        assertEquals(SpeechReader.State.PAUSED, f.reader.state);
        assertEquals(1, f.access.abandonCount);

        f.focus.onGain();
        assertEquals(0, f.reader.resumeCount);
        assertEquals(SpeechReader.State.PAUSED, f.reader.state);
    }

    @Test
    public void transientLossPausesKeepsFocusAndGainResumesOnce() {
        Fixture f = new Fixture();
        f.reader.play();
        f.focus.onTransientLoss();
        assertEquals(1, f.reader.pauseCount);
        assertEquals(SpeechReader.State.PAUSED, f.reader.state);
        assertEquals(1, f.access.requestCount);
        assertEquals(0, f.access.abandonCount);

        f.focus.onGain();
        assertEquals(1, f.reader.resumeCount);
        assertEquals(SpeechReader.State.PLAYING, f.reader.state);
        assertEquals(1, f.access.requestCount);

        f.focus.onGain();
        assertEquals(1, f.reader.resumeCount);
    }

    @Test
    public void userPauseBeforeTransientLossIsNotResumedByGain() {
        Fixture f = new Fixture();
        f.reader.play();
        f.reader.pause();
        f.focus.onTransientLoss();
        assertEquals(1, f.reader.pauseCount);
        assertEquals(SpeechReader.State.PAUSED, f.reader.state);

        f.focus.onGain();
        assertEquals(0, f.reader.resumeCount);
        assertEquals(SpeechReader.State.PAUSED, f.reader.state);
    }

    @Test
    public void userResumeDuringTransientLossThenGainDoesNothing() {
        Fixture f = new Fixture();
        f.reader.play();
        f.focus.onTransientLoss();
        f.reader.resume();
        assertEquals(1, f.reader.resumeCount);
        assertEquals(SpeechReader.State.PLAYING, f.reader.state);

        f.focus.onGain();
        assertEquals(1, f.reader.resumeCount);
        assertEquals(SpeechReader.State.PLAYING, f.reader.state);
    }

    @Test
    public void stopDuringTransientLossThenGainDoesNothing() {
        Fixture f = new Fixture();
        f.reader.play();
        f.focus.onTransientLoss();
        f.reader.stop();
        assertEquals(SpeechReader.State.STOPPED, f.reader.state);
        assertEquals(1, f.access.abandonCount);

        f.focus.onGain();
        assertEquals(0, f.reader.resumeCount);
        assertEquals(SpeechReader.State.STOPPED, f.reader.state);
    }

    @Test
    public void resumeAfterPermanentLossRequestsAgain() {
        Fixture f = new Fixture();
        f.reader.play();
        f.focus.onLoss();
        f.reader.resume();
        assertEquals(2, f.access.requestCount);
        assertEquals(SpeechReader.State.PLAYING, f.reader.state);
    }

    @Test
    public void failedRequestKeepsReading() {
        Fixture f = new Fixture();
        f.access.granted = false;
        f.reader.play();
        assertEquals(1, f.access.requestCount);
        assertEquals(0, f.access.abandonCount);
        assertEquals(0, f.reader.pauseCount);
        assertEquals(SpeechReader.State.PLAYING, f.reader.state);
    }
}
