/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.patches;

import static app.morphe.extension.shared.StringRef.str;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Resources;
import android.os.PowerManager;
import android.view.KeyEvent;
import android.view.View;

import androidx.annotation.Nullable;

import com.reddit.domain.model.Comment;
import com.reddit.domain.model.IComment;
import com.reddit.domain.model.Link;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

import app.morphe.extension.reddit.settings.Settings;
import app.morphe.extension.reddit.tts.AndroidAudioFocus;
import app.morphe.extension.reddit.tts.AndroidSpeechEngine;
import app.morphe.extension.reddit.tts.SentenceLocator;
import app.morphe.extension.reddit.tts.SpeechAudioFocus;
import app.morphe.extension.reddit.tts.SpeechPlayerBar;
import app.morphe.extension.reddit.tts.SpeechService;
import app.morphe.extension.reddit.tts.SpeechReader;
import app.morphe.extension.reddit.tts.ThreadSource;
import app.morphe.extension.reddit.utils.ComposeUtils;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.preference.SettingsChangeListener;
import kotlin.jvm.functions.Function0;

/**
 * Adds buttons that read posts and comments aloud.
 */
@SuppressWarnings("unused")
public final class TextToSpeechPatch {

    /**
     * Added to the post detail view model during patching.
     */
    public interface PostPage {
        @Nullable
        Link patch_getTextToSpeechLink();
    }

    /**
     * Added to the scroll target requester during patching.
     */
    public interface ScrollRequester {
        void patch_scrollToComment(String commentId);

        void patch_scrollToTop();
    }

    /**
     * Added to the paragraph text content during patching.
     */
    public interface TextContent {
        @Nullable
        String patch_getRawText();
    }

    private static final int ICON_VOLUME_ON =
            ResourceUtils.getIdentifier(ResourceType.DRAWABLE, "icon_volume_on");

    private static final int MAX_CACHED_CLICKS = 100;
    private static final int MAX_REMEMBERED_POSTS = 50;
    private static final int MAX_REMEMBERED_COMMENTS = 2000;
    private static final int MAX_REMEMBERED_PARAGRAPHS = 50;
    private static final int MAX_WALK_DEPTH = 12;
    private static final int SCROLL_OFFSET_DIVISOR = 5;
    /** Distance in dp from the right screen edge to the start of the post icon. */
    private static final int POST_ICON_START_FROM_RIGHT = 80;

    private static final List<PostContentId> postContentIds = new ArrayList<>();
    private static final Map<String, List<?>> commentRichTexts =
            new LinkedHashMap<String, List<?>>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<?>> eldest) {
                    return size() > MAX_REMEMBERED_COMMENTS;
                }
            };
    private static final Map<String, ItemParagraphs> paragraphCache =
            new LinkedHashMap<String, ItemParagraphs>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, ItemParagraphs> eldest) {
                    return size() > MAX_REMEMBERED_PARAGRAPHS;
                }
            };
    private static final List<WeakReference<Object>> ownScrollTargets = new ArrayList<>();
    private static final List<WeakReference<Object>> ownScrollStates = new ArrayList<>();
    private static boolean pendingOwnScroll;
    @Nullable
    private static ComposeUtils.MutableState commentBoxHidden;
    @Nullable
    private static ComposeUtils.MutableState highlightState;

    private static final class PostContentId {
        final WeakReference<Object> content;
        final String postId;

        PostContentId(Object content, String postId) {
            this.content = new WeakReference<>(content);
            this.postId = postId;
        }
    }

    private static final class ItemParagraphs {
        final List<String> rawTexts;
        final List<WeakReference<Object>> contents;

        ItemParagraphs(List<String> rawTexts, List<WeakReference<Object>> contents) {
            this.rawTexts = rawTexts;
            this.contents = contents;
        }
    }

    private static final class HighlightState {
        final String itemId;
        final ItemParagraphs paragraphs;
        final List<SentenceLocator.Range> ranges;

        HighlightState(String itemId, ItemParagraphs paragraphs,
                       List<SentenceLocator.Range> ranges) {
            this.itemId = itemId;
            this.paragraphs = paragraphs;
            this.ranges = ranges;
        }
    }

    private static final Map<String, Function0<Object>> clicks =
            new LinkedHashMap<String, Function0<Object>>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Function0<Object>> eldest) {
                    return size() > MAX_CACHED_CLICKS;
                }
            };

    private static final BooleanSupplier DELIMITER_ENABLED =
            () -> Settings.TEXT_TO_SPEECH_DELIMITER_SOUND.get();

    private static int lastHeadsetKeyCode = KeyEvent.KEYCODE_UNKNOWN;
    private static long lastHeadsetDownTime = Long.MIN_VALUE;

    private static final ThreadSource.CommentTreeAccess COMMENT_TREE_ACCESS =
            new ThreadSource.CommentTreeAccess() {
                @Override
                @Nullable
                public List<String> getVisibleCommentIds(Object tree) {
                    return ((CollapseAllCommentsPatch.CommentTree) tree).patch_getVisibleCommentIds();
                }

                @Override
                @Nullable
                public ThreadSource.CommentInfo getComment(Object tree, String id) {
                    IComment comment =
                            ((CollapseAllCommentsPatch.CommentTree) tree).patch_getComment(id);
                    if (!(comment instanceof Comment)) return null;
                    return commentInfo((Comment) comment);
                }
            };

    private static final ThreadSource.PostPageAccess POST_PAGE_ACCESS =
            new ThreadSource.PostPageAccess() {
                @Override
                @Nullable
                public ThreadSource.PostInfo getPost(Object page) {
                    Link link = ((PostPage) page).patch_getTextToSpeechLink();
                    if (link == null) return null;
                    return postInfo(link);
                }
            };

    private static final ThreadSource THREAD_SOURCE =
            new ThreadSource(COMMENT_TREE_ACCESS, POST_PAGE_ACCESS);

    private static final SpeechReader.Listener LISTENER = new SpeechReader.Listener() {
        @Override
        public void onStateChanged(SpeechReader.State state) {
            try {
                THREAD_SOURCE.onStateChanged(state);
                SpeechService.onStateChanged(state, reader);
                SpeechAudioFocus audioFocus = speechAudioFocus;
                if (audioFocus != null) {
                    audioFocus.onStateChanged(state);
                }
                SpeechPlayerBar.onStateChanged(state, reader);
                final boolean shouldHide = state != SpeechReader.State.STOPPED;
                Utils.runOnMainThread(() -> {
                    try {
                        getCommentBoxState().patch_setValue(shouldHide);
                    } catch (Exception ex) {
                        Logger.printException(() -> "onStateChanged comment box failure", ex);
                    }
                });
                if (state == SpeechReader.State.STOPPED) {
                    postHighlightState(null);
                }
            } catch (Exception ex) {
                Logger.printException(() -> "onStateChanged failure", ex);
            }
        }

        @Override
        public void onItemChanged(String itemId) {
            try {
                postHighlightState(null);
                if (!Settings.TEXT_TO_SPEECH.get() || itemId == null) return;
                Object requester = THREAD_SOURCE.getScrollRequester();
                if (!(requester instanceof ScrollRequester)) return;
                if (THREAD_SOURCE.isPostItem(itemId)) {
                    ((ScrollRequester) requester).patch_scrollToTop();
                } else {
                    ((ScrollRequester) requester).patch_scrollToComment(itemId);
                }
            } catch (Exception ex) {
                Logger.printException(() -> "onItemChanged failure", ex);
            }
        }

        @Override
        public void onSentence(String itemId, int index, String sentence) {
            Logger.printDebug(() -> "Reading " + itemId + " #" + index + ": " + sentence);
            updateHighlight(itemId, index);
            SpeechService.onSentence();
        }
    };

    @Nullable
    private static SpeechReader reader;
    @Nullable
    private static AndroidSpeechEngine engine;
    @Nullable
    private static SpeechAudioFocus speechAudioFocus;
    private static boolean settingsChangeListenerRegistered;
    private static final SettingsChangeListener SETTINGS_CHANGE_LISTENER =
            new SettingsChangeListener(() -> {
                if (!Settings.TEXT_TO_SPEECH.get()) {
                    if (reader != null) {
                        reader.stop();
                    }
                    synchronized (postContentIds) {
                        postContentIds.clear();
                    }
                    synchronized (commentRichTexts) {
                        commentRichTexts.clear();
                    }
                    synchronized (paragraphCache) {
                        paragraphCache.clear();
                    }
                    postHighlightState(null);
                }
            });

    /**
     * @return If this patch was included during patching.
     */
    @SuppressWarnings("SameReturnValue")
    public static boolean isPatchIncluded() {
        return false; // Modified during patching.
    }

    /**
     * Injection point.
     *
     * @return The start padding in dp that puts the post icon in the column of the comment icons.
     */
    public static float getPostIconStart() {
        return Math.max(0, Utils.getContext().getResources().getConfiguration().screenWidthDp
                - POST_ICON_START_FROM_RIGHT);
    }

    /**
     * Injection point.
     */
    public static int getPostIcon() {
        return ICON_VOLUME_ON;
    }

    /**
     * Injection point.
     */
    public static String getPostDescription() {
        return str("morphe_text_to_speech_button");
    }

    /**
     * Injection point.
     */
    @Nullable
    public static Function0<Object> getClick(@Nullable String itemId) {
        try {
            if (!Settings.TEXT_TO_SPEECH.get() || itemId == null) return null;
            synchronized (clicks) {
                Function0<Object> click = clicks.get(itemId);
                if (click == null) {
                    click = createClick(itemId);
                    clicks.put(itemId, click);
                }
                return click;
            }
        } catch (Exception ex) {
            Logger.printException(() -> "getClick failure", ex);
            return null;
        }
    }

    /**
     * Injection point.
     * <p>
     * Called when a post state is created, to remember the id of its content.
     */
    public static void rememberPostContent(@Nullable Object content, @Nullable String postId) {
        try {
            if (!Settings.TEXT_TO_SPEECH.get() || content == null || postId == null) return;
            synchronized (postContentIds) {
                for (int i = postContentIds.size() - 1; i >= 0; i--) {
                    Object remembered = postContentIds.get(i).content.get();
                    if (remembered == null || remembered == content) {
                        postContentIds.remove(i);
                    }
                }
                postContentIds.add(0, new PostContentId(content, postId));
                while (postContentIds.size() > MAX_REMEMBERED_POSTS) {
                    postContentIds.remove(postContentIds.size() - 1);
                }
            }
            synchronized (paragraphCache) {
                paragraphCache.remove(postId);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "rememberPostContent failure", ex);
        }
    }

    /**
     * Injection point.
     * <p>
     * Called when the rich text body of a comment is built, to remember its paragraphs.
     */
    public static void rememberCommentParagraphs(@Nullable Comment comment,
                                                 @Nullable List<?> richTextElements) {
        try {
            if (!Settings.TEXT_TO_SPEECH.get() || comment == null || richTextElements == null) return;
            String itemId = comment.getKindWithId();
            if (itemId == null) return;
            synchronized (commentRichTexts) {
                commentRichTexts.put(itemId, richTextElements);
            }
            synchronized (paragraphCache) {
                paragraphCache.remove(itemId);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "rememberCommentParagraphs failure", ex);
        }
    }

    /**
     * Injection point.
     */
    @Nullable
    public static Function0<Object> getPostClick(@Nullable Object content) {
        try {
            if (!Settings.TEXT_TO_SPEECH.get()) return null;
            return getClick(findPostId(content));
        } catch (Exception ex) {
            Logger.printException(() -> "getPostClick failure", ex);
            return null;
        }
    }

    @Nullable
    private static String findPostId(@Nullable Object content) {
        if (content == null) return null;
        synchronized (postContentIds) {
            for (int i = 0; i < postContentIds.size(); ) {
                PostContentId entry = postContentIds.get(i);
                Object remembered = entry.content.get();
                if (remembered == null) {
                    postContentIds.remove(i);
                } else if (remembered == content) {
                    return entry.postId;
                } else {
                    i++;
                }
            }
        }
        return null;
    }

    private static Function0<Object> createClick(final String itemId) {
        // Must use anonymous declaration.
        // Using a lambda creates a different bytecode that throws AbstractMethodError when clicked.
        // noinspection Convert2Lambda
        return new Function0<Object>() {
            @Override
            public Object invoke() {
                onItemClick(itemId);
                return null;
            }
        };
    }

    /**
     * Injection point.
     *
     * @return If the icon is shown in the header of the comment.
     */
    public static boolean showCommentIcon(@Nullable String commentIdWithKind, boolean collapsed) {
        try {
            if (!Settings.TEXT_TO_SPEECH.get()) return false;
            return !collapsed && commentIdWithKind != null;
        } catch (Exception ex) {
            Logger.printException(() -> "showCommentIcon failure", ex);
            return false;
        }
    }

    /**
     * Injection point.
     *
     * @return If the icon is shown in the row above the post text.
     */
    public static boolean showPostIcon(@Nullable Object content) {
        try {
            if (!Settings.TEXT_TO_SPEECH.get()) return false;
            return findPostId(content) != null;
        } catch (Exception ex) {
            Logger.printException(() -> "showPostIcon failure", ex);
            return false;
        }
    }

    /**
     * Injection point.
     * <p>
     * Called before the comment tree applies an operation.
     */
    public static void setCommentTree(CollapseAllCommentsPatch.CommentTree tree) {
        try {
            if (!Settings.TEXT_TO_SPEECH.get() || tree == null) return;
            THREAD_SOURCE.addCommentTree(tree);
        } catch (Exception ex) {
            Logger.printException(() -> "setCommentTree failure", ex);
        }
    }

    /**
     * Injection point.
     * <p>
     * Called when a post page is created.
     */
    public static void setPostPage(@Nullable PostPage page) {
        try {
            if (!Settings.TEXT_TO_SPEECH.get() || page == null) return;
            THREAD_SOURCE.addPostPage(page);
        } catch (Exception ex) {
            Logger.printException(() -> "setPostPage failure", ex);
        }
    }

    /**
     * Injection point.
     * <p>
     * Called when a scroll target requester is created for a comment tree.
     */
    public static void setScrollRequester(@Nullable ScrollRequester requester, @Nullable Object tree) {
        try {
            if (!Settings.TEXT_TO_SPEECH.get() || requester == null || tree == null) return;
            THREAD_SOURCE.addScrollRequester(requester, tree);
        } catch (Exception ex) {
            Logger.printException(() -> "setScrollRequester failure", ex);
        }
    }

    private static ComposeUtils.MutableState getCommentBoxState() {
        if (commentBoxHidden == null) {
            commentBoxHidden = (ComposeUtils.MutableState) ComposeUtils.newMutableState(Boolean.FALSE);
        }
        return commentBoxHidden;
    }

    /**
     * Injection point.
     *
     * @return If the comment composer box should not be drawn.
     */
    public static boolean hideCommentBox() {
        try {
            return Boolean.TRUE.equals(getCommentBoxState().patch_getValue());
        } catch (Exception ex) {
            Logger.printException(() -> "hideCommentBox failure", ex);
            return false;
        }
    }

    private static void addWeakReference(List<WeakReference<Object>> references, Object item) {
        synchronized (references) {
            Iterator<WeakReference<Object>> iterator = references.iterator();
            while (iterator.hasNext()) {
                Object existing = iterator.next().get();
                if (existing == null) {
                    iterator.remove();
                } else if (existing == item) {
                    return;
                }
            }
            references.add(new WeakReference<>(item));
        }
    }

    private static boolean containsWeakReference(List<WeakReference<Object>> references, Object item) {
        synchronized (references) {
            Iterator<WeakReference<Object>> iterator = references.iterator();
            while (iterator.hasNext()) {
                Object existing = iterator.next().get();
                if (existing == null) {
                    iterator.remove();
                } else if (existing == item) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean removeWeakReference(List<WeakReference<Object>> references, Object item) {
        boolean found = false;
        synchronized (references) {
            Iterator<WeakReference<Object>> iterator = references.iterator();
            while (iterator.hasNext()) {
                Object existing = iterator.next().get();
                if (existing == null) {
                    iterator.remove();
                } else if (existing == item) {
                    found = true;
                    iterator.remove();
                }
            }
        }
        return found;
    }

    /**
     * Injection point.
     * <p>
     * Called when a scroll target state is created from a scroll request.
     */
    public static void markScrollTarget(@Nullable Object target, boolean animate) {
        try {
            if (target == null || animate) return;
            addWeakReference(ownScrollTargets, target);
        } catch (Exception ex) {
            Logger.printException(() -> "markScrollTarget failure", ex);
        }
    }

    /**
     * Injection point.
     * <p>
     * Called when the scroll target state is read to create the view state.
     */
    public static void onScrollTargetRead(@Nullable Object target) {
        try {
            pendingOwnScroll = target != null && containsWeakReference(ownScrollTargets, target);
        } catch (Exception ex) {
            pendingOwnScroll = false;
            Logger.printException(() -> "onScrollTargetRead failure", ex);
        }
    }

    /**
     * Injection point.
     * <p>
     * Called when the scroll view state is created.
     */
    public static void onScrollViewStateCreated(@Nullable Object state) {
        try {
            if (pendingOwnScroll && state != null) {
                addWeakReference(ownScrollStates, state);
            }
            pendingOwnScroll = false;
        } catch (Exception ex) {
            pendingOwnScroll = false;
            Logger.printException(() -> "onScrollViewStateCreated failure", ex);
        }
    }

    /**
     * Injection point.
     * <p>
     * Called before scrolling a list to an item.
     */
    public static int getScrollOffset(int offset, @Nullable Object state) {
        try {
            if (state == null || !removeWeakReference(ownScrollStates, state)) {
                return offset;
            }
            int heightPixels = Resources.getSystem().getDisplayMetrics().heightPixels;
            return -Math.max(1, heightPixels / SCROLL_OFFSET_DIVISOR);
        } catch (Exception ex) {
            Logger.printException(() -> "getScrollOffset failure", ex);
            return offset;
        }
    }

    private static ComposeUtils.MutableState getHighlightState() {
        if (highlightState == null) {
            highlightState = (ComposeUtils.MutableState) ComposeUtils.newMutableState(null);
        }
        return highlightState;
    }

    private static void postHighlightState(@Nullable final HighlightState state) {
        try {
            Utils.runOnMainThread(() -> {
                try {
                    getHighlightState().patch_setValue(state);
                } catch (Exception ex) {
                    Logger.printException(() -> "update highlight failure", ex);
                }
            });
        } catch (Exception ex) {
            Logger.printException(() -> "postHighlightState failure", ex);
        }
    }

    private static void updateHighlight(@Nullable String itemId, int sentenceIndex) {
        try {
            if (!Settings.TEXT_TO_SPEECH.get() || itemId == null) {
                postHighlightState(null);
                return;
            }
            SpeechReader currentReader = reader;
            if (currentReader == null) {
                postHighlightState(null);
                return;
            }
            List<String> sentences = currentReader.getCurrentSentences();
            if (sentences.isEmpty()) {
                postHighlightState(null);
                return;
            }
            List<String> allSentences = currentReader.getAllSentences();
            int allSentenceIndex = currentReader.getAllSentenceIndex();
            if (allSentenceIndex < 0 || allSentenceIndex >= allSentences.size()) {
                postHighlightState(null);
                return;
            }
            ItemParagraphs paragraphs = getItemParagraphs(itemId);
            if (paragraphs == null || paragraphs.rawTexts.isEmpty()) {
                postHighlightState(null);
                return;
            }
            List<SentenceLocator.Range> ranges =
                    SentenceLocator.locate(paragraphs.rawTexts, allSentences, allSentenceIndex);
            postHighlightState(ranges.isEmpty() ? null
                    : new HighlightState(itemId, paragraphs, ranges));
        } catch (Exception ex) {
            Logger.printException(() -> "updateHighlight failure", ex);
            postHighlightState(null);
        }
    }

    @Nullable
    private static Object findPostContent(String postId) {
        synchronized (postContentIds) {
            for (int i = 0; i < postContentIds.size(); ) {
                PostContentId entry = postContentIds.get(i);
                Object remembered = entry.content.get();
                if (remembered == null) {
                    postContentIds.remove(i);
                } else if (postId.equals(entry.postId)) {
                    return remembered;
                } else {
                    i++;
                }
            }
        }
        return null;
    }

    @Nullable
    private static ItemParagraphs getItemParagraphs(String itemId) {
        synchronized (paragraphCache) {
            ItemParagraphs cached = paragraphCache.get(itemId);
            if (cached != null) return cached;
        }

        Object source = findPostContent(itemId);
        if (source == null) {
            synchronized (commentRichTexts) {
                source = commentRichTexts.get(itemId);
            }
        }
        if (source == null) return null;

        List<Object> collected = new ArrayList<>();
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        collectTextContents(source, collected, visited, 0);

        List<String> rawTexts = new ArrayList<>(collected.size());
        List<WeakReference<Object>> contents = new ArrayList<>(collected.size());
        for (Object object : collected) {
            if (!(object instanceof TextContent)) continue;
            String rawText = ((TextContent) object).patch_getRawText();
            if (rawText == null) continue;
            rawTexts.add(rawText);
            contents.add(new WeakReference<>(object));
        }
        ItemParagraphs paragraphs = new ItemParagraphs(rawTexts, contents);
        synchronized (paragraphCache) {
            paragraphCache.put(itemId, paragraphs);
        }
        return paragraphs;
    }

    private static void collectTextContents(@Nullable Object object, List<Object> collected,
                                            Set<Object> visited, int depth) {
        if (object == null || depth > MAX_WALK_DEPTH) return;
        if (object instanceof TextContent) {
            collected.add(object);
            return;
        }
        if (object instanceof CharSequence || object instanceof Number
                || object instanceof Boolean || object instanceof Character
                || object instanceof Enum || object instanceof Class) {
            return;
        }
        if (!visited.add(object)) return;
        if (object instanceof Iterable) {
            for (Object item : (Iterable<?>) object) {
                collectTextContents(item, collected, visited, depth + 1);
            }
            return;
        }

        Class<?> clazz = object.getClass();
        for (Class<?> current = clazz; current != null && current != Object.class;
             current = current.getSuperclass()) {
            String className = current.getName();
            if (className.startsWith("java.") || className.startsWith("javax.")
                    || className.startsWith("android.") || className.startsWith("androidx.")
                    || className.startsWith("kotlin.") || className.startsWith("kotlinx.")) {
                return;
            }
            for (Field field : current.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                try {
                    field.setAccessible(true);
                    collectTextContents(field.get(object), collected, visited, depth + 1);
                } catch (Exception ignored) {
                    // Ignore inaccessible fields and keep collecting the rest.
                }
            }
        }
    }

    private static boolean isKnownInAnotherItem(String itemId, Object object) {
        synchronized (paragraphCache) {
            for (Map.Entry<String, ItemParagraphs> entry : paragraphCache.entrySet()) {
                if (itemId.equals(entry.getKey())) continue;
                for (WeakReference<Object> reference : entry.getValue().contents) {
                    if (reference.get() == object) return true;
                }
            }
        }
        return false;
    }

    /**
     * Injection point.
     * <p>
     * Called when a paragraph is drawn, to find the range of the sentence being read.
     *
     * @return -1 if there is no highlight, otherwise the start and end offsets packed as
     * (start &lt;&lt; 32) | end.
     */
    public static long getHighlight(@Nullable Object textContent, @Nullable String rawText) {
        try {
            Object value = getHighlightState().patch_getValue();
            if (!Settings.TEXT_TO_SPEECH.get() || !(textContent instanceof TextContent)
                    || rawText == null || !(value instanceof HighlightState)) {
                return -1;
            }
            HighlightState state = (HighlightState) value;
            ItemParagraphs paragraphs = state.paragraphs;
            if (paragraphs.rawTexts.size() != paragraphs.contents.size()) return -1;

            int paragraphIndex = -1;
            for (int i = 0; i < paragraphs.contents.size(); i++) {
                if (paragraphs.contents.get(i).get() == textContent) {
                    paragraphIndex = i;
                    break;
                }
            }
            if (paragraphIndex < 0) {
                if (isKnownInAnotherItem(state.itemId, textContent)) return -1;
                for (int i = 0; i < paragraphs.rawTexts.size(); i++) {
                    if (rawText.equals(paragraphs.rawTexts.get(i))) {
                        paragraphIndex = i;
                        break;
                    }
                }
            }
            if (paragraphIndex < 0 || !rawText.equals(paragraphs.rawTexts.get(paragraphIndex))) {
                return -1;
            }
            for (SentenceLocator.Range range : state.ranges) {
                if (range.paragraphIndex != paragraphIndex) continue;
                if (range.start < 0 || range.end <= range.start
                        || range.end > rawText.length()) {
                    return -1;
                }
                return (((long) range.start) << 32) | (range.end & 0xffffffffL);
            }
            return -1;
        } catch (Exception ex) {
            Logger.printException(() -> "getHighlight failure", ex);
            return -1;
        }
    }

    /**
     * Injection point.
     * <p>
     * Called when a post detail screen is detached.
     */
    public static void onPostPageDetached(@Nullable Object page, View view) {
        try {
            SpeechReader currentReader = reader;
            if (currentReader == null || page == null
                    || currentReader.getState() == SpeechReader.State.STOPPED) {
                return;
            }
            // The page is also detached when the app goes to the background, where reading continues.
            Context context = view.getContext();
            while (context instanceof ContextWrapper && !(context instanceof Activity)) {
                context = ((ContextWrapper) context).getBaseContext();
            }
            if (context instanceof Activity) {
                Activity activity = (Activity) context;
                // The activity is recreated on a configuration change and the page comes back.
                if (activity.isChangingConfigurations()) return;
                // If the screen turns off, the page is detached before the window loses focus.
                final boolean inBackground = !activity.hasWindowFocus()
                        || !activity.getSystemService(PowerManager.class).isInteractive();
                if (inBackground && !activity.isFinishing()) return;
            }
            if (THREAD_SOURCE.isCurrentPostPage(page)) {
                currentReader.stop();
            }
        } catch (Exception ex) {
            Logger.printException(() -> "onPostPageDetached failure", ex);
        }
    }

    private static ThreadSource.CommentInfo commentInfo(final Comment comment) {
        return new ThreadSource.CommentInfo() {
            @Override
            public boolean isCollapsed() {
                return comment.getCollapsed();
            }

            @Override
            @Nullable
            public String getBody() {
                return comment.getBody();
            }

            @Override
            @Nullable
            public String getPostId() {
                return comment.getLinkKindWithId();
            }

            @Override
            @Nullable
            public String getAuthor() {
                return comment.getAuthor();
            }
        };
    }

    private static ThreadSource.PostInfo postInfo(final Link link) {
        return new ThreadSource.PostInfo() {
            @Override
            @Nullable
            public String getPostId() {
                return link.getKindWithId();
            }

            @Override
            @Nullable
            public String getTitle() {
                return link.getTitle();
            }

            @Override
            @Nullable
            public String getSelftext() {
                return link.getSelftext();
            }
        };
    }

    private static void onItemClick(String itemId) {
        try {
            if (!Settings.TEXT_TO_SPEECH.get()) return;
            SpeechReader currentReader = getReader();
            THREAD_SOURCE.start(itemId);
            currentReader.start(itemId);
            if (currentReader.getState() == SpeechReader.State.STOPPED) {
                THREAD_SOURCE.onStateChanged(SpeechReader.State.STOPPED);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "onItemClick failure", ex);
        }
    }

    /**
     * @return The reader if reading was started, otherwise null.
     */
    @Nullable
    public static SpeechReader getCurrentReader() {
        return reader;
    }

    /**
     * @return The author of the comment being read, or null for a post or unknown item.
     */
    @Nullable
    public static String getItemAuthor(@Nullable String itemId) {
        try {
            return THREAD_SOURCE.getItemAuthor(itemId);
        } catch (Exception ex) {
            Logger.printException(() -> "getItemAuthor failure", ex);
            return null;
        }
    }

    private static SpeechReader getReader() {
        if (reader == null) {
            AndroidSpeechEngine newEngine = new AndroidSpeechEngine();
            AndroidAudioFocus audioFocus = new AndroidAudioFocus();
            SpeechReader newReader = new SpeechReader(
                    THREAD_SOURCE, newEngine, LISTENER, DELIMITER_ENABLED);
            newEngine.setReader(newReader);
            SpeechAudioFocus newAudioFocus =
                    new SpeechAudioFocus(audioFocus, newReader::pause, newReader::resume);
            audioFocus.setSpeechAudioFocus(newAudioFocus);
            engine = newEngine;
            speechAudioFocus = newAudioFocus;
            reader = newReader;
            if (!settingsChangeListenerRegistered) {
                SETTINGS_CHANGE_LISTENER.register();
                settingsChangeListenerRegistered = true;
            }
        }
        return reader;
    }

    /**
     * Drops the current TextToSpeech instance, so the next speak uses the current system voice.
     */
    public static void shutdownSpeechEngine() {
        if (engine != null) {
            engine.shutdown();
        }
    }

    /**
     * Injection point.
     * <p>
     * Called when the main activity resumes, to attach the player bar to the current activity.
     */
    public static void onMainActivityResumed(Activity activity) {
        try {
            if (!isPatchIncluded() || !Settings.TEXT_TO_SPEECH.get()) return;
            SpeechReader currentReader = reader;
            if (currentReader == null) return;
            SpeechReader.State state = currentReader.getState();
            if (state == SpeechReader.State.STOPPED) return;
            SpeechPlayerBar.onMainActivityResumed(activity, currentReader, state);
        } catch (Exception ex) {
            Logger.printException(() -> "onMainActivityResumed failure", ex);
        }
    }

    /**
     * @return If the headset button event was already handled by the activity or the media session.
     */
    public static boolean isDuplicateHeadsetButton(@Nullable KeyEvent event) {
        try {
            return event != null
                    && event.getKeyCode() == lastHeadsetKeyCode
                    && event.getDownTime() == lastHeadsetDownTime;
        } catch (Exception ex) {
            Logger.printException(() -> "isDuplicateHeadsetButton failure", ex);
            return false;
        }
    }

    /**
     * Remembers a headset button event so it is not handled again by the other entry point.
     */
    public static void markHeadsetButtonHandled(@Nullable KeyEvent event) {
        try {
            if (event != null) {
                lastHeadsetKeyCode = event.getKeyCode();
                lastHeadsetDownTime = event.getDownTime();
            }
        } catch (Exception ex) {
            Logger.printException(() -> "markHeadsetButtonHandled failure", ex);
        }
    }

    /**
     * Injection point.
     *
     * @return If the key event was consumed.
     */
    public static boolean dispatchKeyEvent(Activity activity, KeyEvent event) {
        try {
            if (!Settings.TEXT_TO_SPEECH.get()
                    || !Settings.TEXT_TO_SPEECH_HEADSET_BUTTON.get()) {
                return false;
            }
            SpeechReader currentReader = reader;
            if (currentReader == null
                    || currentReader.getState() == SpeechReader.State.STOPPED) {
                return false;
            }
            final int keyCode = event.getKeyCode();
            if (keyCode != KeyEvent.KEYCODE_HEADSETHOOK
                    && keyCode != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                return false;
            }
            final int action = event.getAction();
            if (action == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0 && !isDuplicateHeadsetButton(event)) {
                    markHeadsetButtonHandled(event);
                    currentReader.togglePlayPause();
                }
                return true;
            }
            return action == KeyEvent.ACTION_UP;
        } catch (Exception ex) {
            Logger.printException(() -> "dispatchKeyEvent failure", ex);
            return false;
        }
    }
}
