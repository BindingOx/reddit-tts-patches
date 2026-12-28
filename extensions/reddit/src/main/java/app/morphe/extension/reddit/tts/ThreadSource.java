/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Reads the post and its comments of the post page whose icon started reading.
 */
public final class ThreadSource implements SpeechReader.Source {

    public interface CommentInfo {
        boolean isCollapsed();

        @Nullable
        String getBody();

        @Nullable
        String getPostId();

        @Nullable
        default String getAuthor() {
            return null;
        }
    }

    public interface PostInfo {
        @Nullable
        String getPostId();

        @Nullable
        String getTitle();

        @Nullable
        String getSelftext();
    }

    public interface CommentTreeAccess {
        @Nullable
        List<String> getVisibleCommentIds(Object tree);

        @Nullable
        CommentInfo getComment(Object tree, String id);
    }

    public interface PostPageAccess {
        @Nullable
        PostInfo getPost(Object page);
    }

    private static final class Session {
        final String postId;
        @Nullable
        final PostInfo post;
        @Nullable
        final Object page;
        @Nullable
        Object tree;
        @Nullable
        List<String> rememberedOrder;
        final boolean treeMayLoadLater;

        Session(@Nullable String postId, @Nullable PostInfo post, @Nullable Object page,
                @Nullable Object tree, boolean treeMayLoadLater) {
            this.postId = postId;
            this.post = post;
            this.page = page;
            this.tree = tree;
            this.treeMayLoadLater = treeMayLoadLater;
        }
    }

    private static final class ScrollRequesterEntry {
        final WeakReference<Object> tree;
        WeakReference<Object> requester;

        ScrollRequesterEntry(Object requester, Object tree) {
            this.tree = new WeakReference<>(tree);
            this.requester = new WeakReference<>(requester);
        }
    }

    private final CommentTreeAccess treeAccess;
    private final PostPageAccess postPageAccess;
    private final List<WeakReference<Object>> commentTrees = new ArrayList<>();
    private final List<WeakReference<Object>> postPages = new ArrayList<>();
    private final List<ScrollRequesterEntry> scrollRequesters = new ArrayList<>();

    @Nullable
    private Session session;

    public ThreadSource(CommentTreeAccess treeAccess, PostPageAccess postPageAccess) {
        this.treeAccess = treeAccess;
        this.postPageAccess = postPageAccess;
    }

    /**
     * Remembers a comment tree while it is alive.
     */
    public void addCommentTree(@Nullable Object tree) {
        addWeakReference(commentTrees, tree);
    }

    /**
     * Remembers a post page while it is alive.
     */
    public void addPostPage(@Nullable Object page) {
        addWeakReference(postPages, page);
    }

    /**
     * Remembers the scroll requester of a comment tree while both are alive.
     */
    public void addScrollRequester(@Nullable Object requester, @Nullable Object tree) {
        if (requester == null || tree == null) return;
        synchronized (scrollRequesters) {
            Iterator<ScrollRequesterEntry> iterator = scrollRequesters.iterator();
            while (iterator.hasNext()) {
                ScrollRequesterEntry entry = iterator.next();
                Object existingTree = entry.tree.get();
                Object existingRequester = entry.requester.get();
                if (existingTree == null || existingRequester == null) {
                    iterator.remove();
                } else if (existingTree == tree) {
                    entry.requester = new WeakReference<>(requester);
                    return;
                }
            }
            scrollRequesters.add(new ScrollRequesterEntry(requester, tree));
        }
    }

    /**
     * Finds the scroll requester of the comment tree being read.
     */
    @Nullable
    public Object getScrollRequester() {
        Session current = session;
        if (current == null) return null;
        resolveTree(current);
        Object tree = current.tree;
        if (tree == null) return null;

        synchronized (scrollRequesters) {
            Iterator<ScrollRequesterEntry> iterator = scrollRequesters.iterator();
            while (iterator.hasNext()) {
                ScrollRequesterEntry entry = iterator.next();
                Object existingTree = entry.tree.get();
                Object requester = entry.requester.get();
                if (existingTree == null || requester == null) {
                    iterator.remove();
                } else if (existingTree == tree) {
                    return requester;
                }
            }
        }
        return null;
    }

    /**
     * @return If [itemId] is the post of the current reading session.
     */
    public boolean isPostItem(@Nullable String itemId) {
        Session current = session;
        return current != null && current.postId != null && current.postId.equals(itemId);
    }

    private static void addWeakReference(List<WeakReference<Object>> references,
                                         @Nullable Object item) {
        if (item == null) return;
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

    /**
     * Chooses the comment tree and post for the reading session started by [itemId].
     */
    public void start(@Nullable String itemId) {
        if (itemId == null) {
            session = null;
            return;
        }

        List<Object> trees = getAliveReferences(commentTrees);
        for (int i = trees.size() - 1; i >= 0; i--) {
            Object tree = trees.get(i);
            CommentInfo comment = treeAccess.getComment(tree, itemId);
            if (comment != null) {
                String postId = comment.getPostId();
                session = new Session(postId, findPost(postId), findPostPage(postId), tree, false);
                rememberOrder(session, itemId);
                return;
            }
        }

        session = new Session(itemId, findPost(itemId), findPostPage(itemId),
                findTreeForPost(itemId), true);
        rememberOrder(session, itemId);
    }

    /**
     * @return If [page] is the post page of the current reading session.
     */
    public boolean isCurrentPostPage(@Nullable Object page) {
        Session current = session;
        return current != null && page != null && current.page == page;
    }

    /**
     * Called by the speech reader listener. Keeps the selected tree and post
     * strongly referenced while reading, and drops them when reading stops.
     */
    public void onStateChanged(SpeechReader.State state) {
        if (state == SpeechReader.State.STOPPED) {
            session = null;
        }
    }

    @Override
    @Nullable
    public String next(@Nullable String itemId) {
        Session current = session;
        if (current == null) return null;
        resolveTree(current);

        List<String> order = getOrderIds(current);
        List<String> readable = getReadableIds(current);
        if (itemId == null) {
            return readable.isEmpty() ? null : readable.get(0);
        }

        int index = order.indexOf(itemId);
        if (index >= 0) {
            current.rememberedOrder = new ArrayList<>(order);
            for (int i = index + 1; i < order.size(); i++) {
                String id = order.get(i);
                if (readable.contains(id)) return id;
            }
            return null;
        }

        List<String> remembered = current.rememberedOrder;
        if (remembered == null) return null;
        int rememberedIndex = remembered.indexOf(itemId);
        if (rememberedIndex < 0) return null;
        for (int i = rememberedIndex + 1; i < remembered.size(); i++) {
            String id = remembered.get(i);
            if (readable.contains(id)) return id;
        }
        return null;
    }

    @Override
    @Nullable
    public String previous(String itemId) {
        Session current = session;
        if (current == null) return null;
        resolveTree(current);

        List<String> order = getOrderIds(current);
        List<String> readable = getReadableIds(current);
        int index = itemId != null ? order.indexOf(itemId) : -1;
        if (index >= 0) {
            current.rememberedOrder = new ArrayList<>(order);
            for (int i = index - 1; i >= 0; i--) {
                String id = order.get(i);
                if (readable.contains(id)) return id;
            }
            return null;
        }

        List<String> remembered = current.rememberedOrder;
        if (remembered == null || itemId == null) return null;
        int rememberedIndex = remembered.indexOf(itemId);
        if (rememberedIndex < 0) return null;
        for (int i = rememberedIndex - 1; i >= 0; i--) {
            String id = remembered.get(i);
            if (readable.contains(id)) return id;
        }
        return null;
    }

    @Override
    @Nullable
    public String getMarkdown(String itemId) {
        Session current = session;
        if (current == null || itemId == null) return null;
        resolveTree(current);

        if (itemId.equals(current.postId) && current.post != null) {
            String selftext = current.post.getSelftext();
            return selftext == null || selftext.isEmpty() ? current.post.getTitle() : selftext;
        }

        if (current.tree == null) return null;
        CommentInfo comment = treeAccess.getComment(current.tree, itemId);
        if (comment == null) return null;
        return comment.getBody();
    }

    @Nullable
    public String getItemAuthor(@Nullable String itemId) {
        Session current = session;
        if (current == null || itemId == null) return null;
        resolveTree(current);
        if (itemId.equals(current.postId) || current.tree == null) return null;
        CommentInfo comment = treeAccess.getComment(current.tree, itemId);
        return comment != null ? comment.getAuthor() : null;
    }

    private void resolveTree(Session current) {
        if (current.tree == null && current.treeMayLoadLater) {
            current.tree = findTreeForPost(current.postId);
        }
    }

    private void rememberOrder(Session current, @Nullable String itemId) {
        if (itemId == null) return;
        List<String> order = getOrderIds(current);
        if (order.contains(itemId)) {
            current.rememberedOrder = new ArrayList<>(order);
        }
    }

    private List<String> getOrderIds(Session current) {
        List<String> ids = new ArrayList<>();
        if (current.post != null && current.postId != null) {
            ids.add(current.postId);
        }

        if (current.tree != null) {
            List<String> visibleIds = treeAccess.getVisibleCommentIds(current.tree);
            if (visibleIds != null) {
                for (String id : visibleIds) {
                    if (id != null) {
                        ids.add(id);
                    }
                }
            }
        }
        return ids;
    }

    private List<String> getReadableIds(Session current) {
        List<String> ids = new ArrayList<>();
        if (current.post != null && current.postId != null) {
            ids.add(current.postId);
        }

        if (current.tree != null) {
            List<String> visibleIds = treeAccess.getVisibleCommentIds(current.tree);
            if (visibleIds != null) {
                for (String id : visibleIds) {
                    if (id == null) continue;
                    CommentInfo comment = treeAccess.getComment(current.tree, id);
                    if (comment != null && !comment.isCollapsed()) {
                        ids.add(id);
                    }
                }
            }
        }
        return ids;
    }

    @Nullable
    private PostInfo findPost(@Nullable String postId) {
        if (postId == null) return null;
        List<Object> pages = getAliveReferences(postPages);
        for (int i = pages.size() - 1; i >= 0; i--) {
            PostInfo post = postPageAccess.getPost(pages.get(i));
            if (post != null && postId.equals(post.getPostId())) {
                return post;
            }
        }
        return null;
    }

    @Nullable
    private Object findPostPage(@Nullable String postId) {
        if (postId == null) return null;
        List<Object> pages = getAliveReferences(postPages);
        for (int i = pages.size() - 1; i >= 0; i--) {
            Object page = pages.get(i);
            PostInfo post = postPageAccess.getPost(page);
            if (post != null && postId.equals(post.getPostId())) {
                return page;
            }
        }
        return null;
    }

    @Nullable
    private Object findTreeForPost(@Nullable String postId) {
        if (postId == null) return null;
        List<Object> trees = getAliveReferences(commentTrees);
        for (int i = trees.size() - 1; i >= 0; i--) {
            Object tree = trees.get(i);
            CommentInfo firstComment = getFirstComment(tree);
            if (firstComment != null && postId.equals(firstComment.getPostId())) {
                return tree;
            }
        }
        return null;
    }

    @Nullable
    private CommentInfo getFirstComment(Object tree) {
        List<String> visibleIds = treeAccess.getVisibleCommentIds(tree);
        if (visibleIds == null) return null;
        for (String id : visibleIds) {
            if (id == null) continue;
            CommentInfo comment = treeAccess.getComment(tree, id);
            if (comment != null) return comment;
        }
        return null;
    }

    private static List<Object> getAliveReferences(List<WeakReference<Object>> references) {
        List<Object> alive = new ArrayList<>();
        synchronized (references) {
            Iterator<WeakReference<Object>> iterator = references.iterator();
            while (iterator.hasNext()) {
                Object item = iterator.next().get();
                if (item == null) {
                    iterator.remove();
                } else {
                    alive.add(item);
                }
            }
        }
        return alive;
    }
}
