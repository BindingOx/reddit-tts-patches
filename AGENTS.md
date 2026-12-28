# reddit-tts-patches

Unofficial fork of MorpheApp/morphe-patches: all of Morphe's patches plus one of our own, `Text to speech` for Reddit,
which reads posts and comments aloud. Only text to speech is ours; everything else comes from upstream merges.

Building, emulator tests and publishing live outside this repo, in `../morphe-tools` (read its `AGENTS.md`).

### Branches
- `tts-source`: work here. Published to the fork's `main`.
- `feat/reddit-tts`: only the feature commit, for a possible pull request to Morphe. Copy feature fixes there, but not
  this file, `CLAUDE.md` or the version commits.

### Text to speech: where things are
Extension code is in `extensions/reddit/src/main/java/app/morphe/extension/reddit/`.

| File | Job |
|---|---|
| `patches/TextToSpeechPatch.java` | Every method the patched app calls; connects the parts below |
| `tts/SpeechReader.java` | State machine: stopped, playing, paused, next, previous. No Android code |
| `tts/ThreadSource.java` | Which post or comment comes next. No Android code |
| `tts/AndroidSpeechEngine.java`, `UtteranceWatchdog.java` | Talks to Android's speech engine, restarts it if it dies |
| `tts/SpeechAudioFocus.java`, `tts/AndroidAudioFocus.java` | Pauses reading when other media or calls start |
| `tts/SpeechPlayerBar.java` | Player bar in the app |
| `tts/SpeechVoicePanel.java` | Speed, pitch, volume and voice controls opened from the bar |
| `tts/SpeechService.java` | Foreground service, notification buttons, wake lock |

The bytecode hooks are in `patches/src/main/kotlin/app/morphe/patches/reddit/layout/texttospeech/`.
Unit tests are in `extensions/reddit/src/test/java/app/morphe/extension/reddit/tts/`.

### Behavior the owner chose
The Joey for Reddit app is the model. Do not "fix" these:
- Leaving the post (Back, opening a profile) stops reading. Home, screen off, rotation and theme changes do not.
- Tapping a speaker icon always starts that item from its first sentence, then continues through the comments.
- Quotes, usernames and collapsed comments are not read. The title is read only if the post has no text.
- "Join the conversation" is hidden while the player bar is shown.
- Reading goes on in other apps. Other media pauses it for good, a call pauses it until the call ends, and notification
  sounds do not pause it.

### Traps (each one was a real bug)
- `Utils.getActivity()` is the last activity *created*, which may be closed: links open a second `MainActivity`. Use
  `RedditActivityHook.getFrontActivity()`.
- Android can kill the speech engine's process. No callback arrives, and from then on `speak()` returns `ERROR`. Treating
  that as "sentence done" skips the whole thread in silence.
- Reddit detaches the post page on Home, screen off and theme change too, not only when the post is left. On screen off
  this happens while the window still has focus.
- The comment being read can be collapsed or leave the list, so its position must be remembered.
- Click handlers passed to Reddit must be anonymous classes; a lambda throws `AbstractMethodError` when clicked.

### Tests
`./gradlew :extensions:reddit:testDebugUnitTest` needs `ANDROID_HOME` and JDK 25 in `JAVA_HOME`.
Unit tests do not cover the player bar, service or hooks. After changing those, or merging a new upstream version, run
the emulator test in `../morphe-tools`. A new bug gets a test that fails before the fix.
