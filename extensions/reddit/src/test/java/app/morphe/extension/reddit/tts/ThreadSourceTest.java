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
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.shared.TestEnvironment;

public class ThreadSourceTest {

    @BeforeClass
    public static void bootstrap() {
        TestEnvironment.bootstrap();
    }

    private static final class FakeComment implements ThreadSource.CommentInfo {
        final String id;
        final String postId;
        final String body;
        boolean collapsed;

        FakeComment(String id, String postId, String body, boolean collapsed) {
            this.id = id;
            this.postId = postId;
            this.body = body;
            this.collapsed = collapsed;
        }

        @Override
        public boolean isCollapsed() {
            return collapsed;
        }

        @Override
        public String getBody() {
            return body;
        }

        @Override
        public String getPostId() {
            return postId;
        }
    }

    private static final class FakeTree {
        final List<String> visibleIds = new ArrayList<>();
        final Map<String, FakeComment> comments = new HashMap<>();

        FakeTree addComment(FakeComment comment) {
            visibleIds.add(comment.id);
            comments.put(comment.id, comment);
            return this;
        }

        FakeTree addVisibleId(String id) {
            visibleIds.add(id);
            return this;
        }
    }

    private static final class FakePost implements ThreadSource.PostInfo {
        final String id;
        final String selftext;

        FakePost(String id, String selftext) {
            this.id = id;
            this.selftext = selftext;
        }

        @Override
        public String getPostId() {
            return id;
        }

        @Override
        public String getTitle() {
            return "Title";
        }

        @Override
        public String getSelftext() {
            return selftext;
        }
    }

    private static final class FakePage {
        final ThreadSource.PostInfo post;

        FakePage(ThreadSource.PostInfo post) {
            this.post = post;
        }
    }

    private static final class Fixture {
        final ThreadSource source = new ThreadSource(
                new ThreadSource.CommentTreeAccess() {
                    @Override
                    public List<String> getVisibleCommentIds(Object tree) {
                        return ((FakeTree) tree).visibleIds;
                    }

                    @Override
                    public ThreadSource.CommentInfo getComment(Object tree, String id) {
                        return ((FakeTree) tree).comments.get(id);
                    }
                },
                new ThreadSource.PostPageAccess() {
                    @Override
                    public ThreadSource.PostInfo getPost(Object page) {
                        return ((FakePage) page).post;
                    }
                });
    }

    @Test
    public void orderPostThenComments() {
        Fixture f = new Fixture();
        f.source.addPostPage(new FakePage(new FakePost("t3_post", "Body")));
        f.source.addCommentTree(new FakeTree()
                .addComment(new FakeComment("t1_a", "t3_post", "Comment A", false))
                .addComment(new FakeComment("t1_b", "t3_post", "Comment B", false)));

        f.source.start("t3_post");

        assertEquals("Body", f.source.getMarkdown("t3_post"));
        assertEquals("t3_post", f.source.next(null));
        assertEquals("t1_a", f.source.next("t3_post"));
        assertEquals("Comment A", f.source.getMarkdown("t1_a"));
        assertEquals("t1_b", f.source.next("t1_a"));
        assertEquals("t1_a", f.source.previous("t1_b"));
        assertNull(f.source.next("t1_b"));
    }

    @Test
    public void collapsedAndNonCommentItemsAreSkipped() {
        Fixture f = new Fixture();
        f.source.addPostPage(new FakePage(new FakePost("t3_post", "")));
        f.source.addCommentTree(new FakeTree()
                .addComment(new FakeComment("t1_collapsed", "t3_post", "Hidden", true))
                .addVisibleId("t1_non_comment")
                .addComment(new FakeComment("t1_a", "t3_post", "Comment A", false))
                .addComment(new FakeComment("t1_b", "t3_post", "Comment B", false)));

        f.source.start("t3_post");

        assertEquals("t1_a", f.source.next("t3_post"));
        assertEquals("t1_b", f.source.next("t1_a"));
        assertEquals("t1_a", f.source.previous("t1_b"));
        assertEquals("Title", f.source.getMarkdown("t3_post"));
    }

    @Test
    public void commentInOlderTreeUsesThatTree() {
        Fixture f = new Fixture();
        f.source.addPostPage(new FakePage(new FakePost("t3_old", "Old")));

        FakeTree oldTree = new FakeTree()
                .addComment(new FakeComment("t1_old", "t3_old", "Old comment", false))
                .addComment(new FakeComment("t1_old2", "t3_old", "Old comment 2", false));
        f.source.addCommentTree(oldTree);
        f.source.addCommentTree(new FakeTree()
                .addComment(new FakeComment("t1_new", "t3_new", "New comment", false)));

        f.source.start("t1_old");

        assertEquals("Old comment", f.source.getMarkdown("t1_old"));
        assertEquals("t1_old2", f.source.next("t1_old"));
        assertEquals("Old", f.source.getMarkdown("t3_old"));
        assertNull(f.source.next("t1_old2"));
        assertNull(f.source.getMarkdown("t1_new"));
    }

    @Test
    public void postWithoutTreeGetsTreeLater() {
        Fixture f = new Fixture();
        f.source.addPostPage(new FakePage(new FakePost("t3_late", "")));
        f.source.start("t3_late");

        assertNull(f.source.next("t3_late"));

        f.source.addCommentTree(new FakeTree()
                .addComment(new FakeComment("t1_late", "t3_late", "Late comment", false)));

        assertEquals("t1_late", f.source.next("t3_late"));
        assertEquals("Late comment", f.source.getMarkdown("t1_late"));
        assertNull(f.source.next("t1_late"));
    }

    @Test
    public void currentCommentCollapsedAfterStart() {
        Fixture f = new Fixture();
        f.source.addPostPage(new FakePage(new FakePost("t3_post", "")));
        FakeTree tree = new FakeTree()
                .addComment(new FakeComment("t1_a", "t3_post", "Comment A", false))
                .addComment(new FakeComment("t1_b", "t3_post", "Comment B", false))
                .addComment(new FakeComment("t1_c", "t3_post", "Comment C", false));
        f.source.addCommentTree(tree);
        f.source.start("t1_b");

        tree.comments.get("t1_b").collapsed = true;

        assertEquals("t1_c", f.source.next("t1_b"));
        assertEquals("t1_a", f.source.previous("t1_b"));
    }

    @Test
    public void parentCollapsedWhileChildIsRead() {
        Fixture f = new Fixture();
        f.source.addPostPage(new FakePage(new FakePost("t3_post", "")));
        FakeTree tree = new FakeTree()
                .addComment(new FakeComment("t1_parent", "t3_post", "Parent", false))
                .addComment(new FakeComment("t1_child", "t3_post", "Child", false))
                .addComment(new FakeComment("t1_sibling", "t3_post", "Sibling", false))
                .addComment(new FakeComment("t1_next", "t3_post", "Next", false));
        f.source.addCommentTree(tree);
        f.source.start("t1_child");

        tree.comments.get("t1_parent").collapsed = true;
        tree.visibleIds.remove("t1_child");
        tree.visibleIds.remove("t1_sibling");

        assertEquals("t1_next", f.source.next("t1_child"));
        assertEquals("t3_post", f.source.previous("t1_child"));
    }

    @Test
    public void lastCommentCollapsed() {
        Fixture f = new Fixture();
        f.source.addPostPage(new FakePage(new FakePost("t3_post", "")));
        FakeTree tree = new FakeTree()
                .addComment(new FakeComment("t1_a", "t3_post", "Comment A", false))
                .addComment(new FakeComment("t1_b", "t3_post", "Comment B", false));
        f.source.addCommentTree(tree);
        f.source.start("t1_b");

        tree.comments.get("t1_b").collapsed = true;

        assertNull(f.source.next("t1_b"));
    }

    @Test
    public void disappearedItemNavigatesUsingRememberedOrder() {
        Fixture f = new Fixture();
        f.source.addPostPage(new FakePage(new FakePost("t3_post", "")));
        FakeTree tree = new FakeTree()
                .addComment(new FakeComment("t1_a", "t3_post", "Comment A", false))
                .addComment(new FakeComment("t1_b", "t3_post", "Comment B", false));
        f.source.addCommentTree(tree);
        f.source.start("t3_post");
        assertEquals("Comment A", f.source.getMarkdown("t1_a"));

        tree.visibleIds.remove("t1_a");
        tree.comments.remove("t1_a");

        assertNull(f.source.getMarkdown("t1_a"));
        assertEquals("t1_b", f.source.next("t1_a"));
        assertEquals("t3_post", f.source.previous("t1_a"));
    }

    @Test
    public void neverSeenItemReturnsNull() {
        Fixture f = new Fixture();
        f.source.addPostPage(new FakePage(new FakePost("t3_post", "")));
        f.source.addCommentTree(new FakeTree()
                .addComment(new FakeComment("t1_a", "t3_post", "Comment A", false)));
        f.source.start("t3_post");

        assertNull(f.source.next("t1_unknown"));
        assertNull(f.source.previous("t1_unknown"));
    }

    @Test
    public void scrollRequesterUsesTheTreeBeingRead() {
        Fixture f = new Fixture();
        FakeTree oldTree = new FakeTree()
                .addComment(new FakeComment("t1_old", "t3_old", "Old", false));
        FakeTree newTree = new FakeTree()
                .addComment(new FakeComment("t1_new", "t3_new", "New", false));
        f.source.addCommentTree(oldTree);
        f.source.addCommentTree(newTree);
        Object oldRequester = new Object();
        Object newRequester = new Object();
        f.source.addScrollRequester(oldRequester, oldTree);
        f.source.addScrollRequester(newRequester, newTree);

        f.source.start("t1_old");
        assertSame(oldRequester, f.source.getScrollRequester());

        f.source.start("t1_new");
        assertSame(newRequester, f.source.getScrollRequester());

        f.source.onStateChanged(SpeechReader.State.STOPPED);
        assertNull(f.source.getScrollRequester());
    }

    @Test
    public void scrollRequesterFindsTreeLoadedAfterPostStarts() {
        Fixture f = new Fixture();
        f.source.start("t3_late");
        assertNull(f.source.getScrollRequester());

        FakeTree tree = new FakeTree()
                .addComment(new FakeComment("t1_late", "t3_late", "Late", false));
        f.source.addCommentTree(tree);
        Object requester = new Object();
        f.source.addScrollRequester(requester, tree);

        assertSame(requester, f.source.getScrollRequester());
    }

    @Test
    public void identifiesPostItemOfCurrentSession() {
        Fixture f = new Fixture();
        f.source.addPostPage(new FakePage(new FakePost("t3_post", "")));
        FakeTree tree = new FakeTree()
                .addComment(new FakeComment("t1_a", "t3_post", "Comment A", false));
        f.source.addCommentTree(tree);
        f.source.start("t3_post");

        assertTrue(f.source.isPostItem("t3_post"));
        assertFalse(f.source.isPostItem("t1_a"));
        assertFalse(f.source.isPostItem(null));

        f.source.onStateChanged(SpeechReader.State.STOPPED);
        assertFalse(f.source.isPostItem("t3_post"));
    }
}
