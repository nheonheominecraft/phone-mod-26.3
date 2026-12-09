package dev.phonemod.phone.apps;

import dev.phonemod.phone.Ids;
import dev.phonemod.phone.Phone;
import dev.phonemod.phone.Sounds;
import dev.phonemod.phone.api.App;
import dev.phonemod.phone.media.DynImage;
import dev.phonemod.phone.media.Images;
import dev.phonemod.phone.media.Photos;
import dev.phonemod.phone.net.GramClient;
import dev.phonemod.phone.net.GramClient.Post;
import dev.phonemod.phone.net.Net;
import dev.phonemod.phone.ui.G;
import dev.phonemod.phone.ui.TextField;
import dev.phonemod.phone.ui.Theme;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Gram: share photos like Instagram. A feed of the people you follow (or everyone), stories along
 * the top that last a day, likes (tap the heart or double-tap the photo), comments, profiles with a
 * grid of posts, following, and posting from your camera roll.
 */
public final class GramApp extends BaseApp {
    private enum View { FEED, SEARCH, PICK, CAPTION, PROFILE, POST }
    private static final int PINK = 0xFFE1306C, RED = 0xFFFF3040;
    private View view = View.FEED;
    private boolean everyoneTab;
    private String profileOf;
    private Post opened;
    private Path picked;
    private boolean asStory;
    private final TextField caption = new TextField("Write a caption...");
    private final TextField comment = new TextField("Add a comment...");
    private final TextField searchField = new TextField("Search");
    // story viewer
    private GramClient.StoryUser storyUser;
    private int storyIndex;
    private long storyAt;
    // double-tap heart
    private long lastTap, heartAt;
    private String heartPost;
    private final java.util.Set<String> seenStories = new java.util.HashSet<>();

    public GramApp() {
        super("gram", "Gram");
        comment.onSubmit = t -> { if (opened != null) { GramClient.comment(opened, t); comment.text = ""; } };
        searchField.onSubmit = GramClient::search;
    }

    @Override public String description() { return "Share photos with friends"; }

    @Override public boolean typing() { return caption.focused || comment.focused || searchField.focused; }

    @Override protected int pageDepth() {
        return switch (view) { case FEED, SEARCH -> 0; case PICK, PROFILE -> 1; case CAPTION, POST -> 2; };
    }

    @Override protected Object pageKey() { return view + ":" + profileOf + ":" + (opened == null ? "" : opened.id); }

    @Override
    public void onOpen() {
        if (System.currentTimeMillis() - GramClient.feedAt > 15_000) GramClient.refresh();
    }

    @Override
    public boolean back() {
        if (storyUser != null) { storyUser = null; return true; }
        switch (view) {
            case CAPTION -> { view = View.PICK; return true; }
            case PICK, SEARCH -> { view = View.FEED; return true; }
            case POST -> { view = profileOf != null ? View.PROFILE : View.FEED; opened = null; return true; }
            case PROFILE -> { view = View.FEED; profileOf = null; return true; }
            default -> { return false; }
        }
    }

    private static String me() { return Net.me(); }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void draw(G g, int mx, int my, float pt) {
        if (GramClient.justPosted) { GramClient.justPosted = false; view = View.FEED; scroll = scrollTarget = 0; }
        background(g);
        switch (view) {
            case FEED -> drawFeed(g);
            case SEARCH -> drawSearch(g);
            case PICK -> drawPick(g);
            case CAPTION -> drawCaption(g);
            case PROFILE -> drawProfile(g);
            case POST -> drawPost(g);
        }
        if (view == View.FEED || view == View.SEARCH || view == View.PROFILE) drawTabs(g);
        if (storyUser != null) drawStory(g);
    }

    private void drawTabs(G g) {
        int y = G.H - 30;
        g.fill(0, y, G.W, 30, Theme.bg());
        g.hline(0, y, G.W, Theme.line());
        String[] icons = {"home", "search", "plus_square", "person"};
        int w = G.W / 4;
        for (int i = 0; i < 4; i++) {
            boolean on = (i == 0 && view == View.FEED) || (i == 1 && view == View.SEARCH) || (i == 3 && view == View.PROFILE && me().equals(profileOf));
            int cx = i * w + w / 2;
            g.image(Ids.of("textures/ui/" + icons[i] + ".png"), cx - 6, y + 8, 12, 12, 64, 64, on ? Theme.text() : Theme.sub());
            final int idx = i;
            hit(i * w, y, w, 30, () -> {
                scroll = scrollTarget = 0;
                switch (idx) {
                    case 0 -> { if (view == View.FEED) GramClient.refresh(); view = View.FEED; }
                    case 1 -> view = View.SEARCH;
                    case 2 -> { view = View.PICK; asStory = false; }
                    default -> openProfile(me());
                }
            });
        }
    }

    private void openProfile(String uuid) {
        profileOf = uuid;
        view = View.PROFILE;
        scroll = scrollTarget = 0;
        GramClient.profile(uuid);
    }

    private void openPost(Post p) {
        opened = p;
        view = View.POST;
        scroll = scrollTarget = 0;
        GramClient.open(p);
    }

    // ---- feed

    private void drawFeed(G g) {
        int top = App.STATUS + 22;
        viewTop = top;
        viewBottom = G.H - 30;
        List<Post> list = everyoneTab ? GramClient.everyone : GramClient.following;
        int y = top - (int) scroll;
        g.clip(0, top, G.W, viewBottom - top);
        // stories
        y = drawStories(g, y);
        // Following / Everyone
        int sw = G.W - 24;
        g.round(12, y + 2, sw, 14, 7, Theme.field());
        g.round(everyoneTab ? 12 + sw / 2 : 13, y + 3, sw / 2 - 1, 12, 6, Theme.dark() ? 0xFF48484A : 0xFFFFFFFF);
        g.center("Following", 12 + sw / 4f, y + 6, Theme.text(), 0.5f);
        g.center("Everyone", 12 + sw * 3 / 4f, y + 6, Theme.text(), 0.5f);
        hit(12, Math.max(y + 2, top), sw / 2, 14, () -> everyoneTab = false);
        hit(12 + sw / 2, Math.max(y + 2, top), sw / 2, 14, () -> everyoneTab = true);
        y += 20;
        if (list.isEmpty()) {
            g.center(everyoneTab ? "Nothing posted yet" : "Follow people to see their posts", G.W / 2f, y + 40, Theme.sub(), 0.6f);
            if (!everyoneTab) button(g, "See everyone's posts", G.W / 2 - 50, y + 56, 100, 16, PINK, 0xFFFFFFFF, () -> everyoneTab = true);
        }
        for (Post p : list) y = drawPostCard(g, p, y, false);
        contentHeight = y + (int) scroll - top + 10;
        g.unclip();
        // header
        g.fill(0, 0, G.W, top, Theme.bg());
        g.text("Gram", 10, App.STATUS + 4, Theme.text(), 1.5f);
        g.image(Ids.of("textures/ui/heart_line.png"), G.W - 24, App.STATUS + 5, 12, 12, 64, 64, Theme.text());
        g.hline(0, top - 1, G.W, Theme.line());
    }

    private int drawStories(G g, int y) {
        int x = 8;
        // yours first: tap to add one
        storyBubble(g, x, y + 4, me(), "Your story", hasStory(me()), false);
        hit(x, Math.max(y + 4, viewTop), 34, 40, () -> {
            GramClient.StoryUser mine = storyOf(me());
            if (mine != null) openStory(mine); else { view = View.PICK; asStory = true; }
        });
        x += 40;
        for (GramClient.StoryUser s : GramClient.stories) {
            if (s.uuid.equals(me())) continue;
            storyBubble(g, x, y + 4, s.uuid, s.name, true, seenStories.contains(s.uuid));
            final GramClient.StoryUser fs = s;
            hit(x, Math.max(y + 4, viewTop), 34, 40, () -> openStory(fs));
            x += 40;
            if (x > G.W) break;
        }
        g.hline(0, y + 46, G.W, Theme.line());
        return y + 48;
    }

    private boolean hasStory(String uuid) { return storyOf(uuid) != null; }

    private GramClient.StoryUser storyOf(String uuid) {
        for (GramClient.StoryUser s : GramClient.stories) if (s.uuid.equals(uuid)) return s;
        return null;
    }

    private void storyBubble(G g, int x, int y, String uuid, String name, boolean ring, boolean seen) {
        int cx = x + 16, cy = y + 15;
        if (ring) {
            // the gradient ring (grey once seen)
            if (seen) g.circle(cx, cy, 15, Theme.line());
            else { g.circle(cx, cy, 15, 0xFFFCAF45); g.circle(cx + 1, cy - 1, 14, PINK); }
            g.circle(cx, cy, 13, Theme.bg());
        }
        face(g, uuid, name, cx - 12, cy - 12, 24);
        if (!ring && uuid.equals(me())) {
            g.circle(cx + 9, cy + 9, 5, Theme.bg());
            g.circle(cx + 9, cy + 9, 4, 0xFF0095F6);
            g.center("+", cx + 9, cy + 6, 0xFFFFFFFF, 0.5f);
        }
        g.center(g.ellipsize(name, 36, 0.4f), cx, y + 32, Theme.text(), 0.4f);
    }

    private static void face(G g, String uuid, String name, int x, int y, int size) {
        try { g.face(UUID.fromString(uuid), name, x, y, size); } catch (Exception e) { g.circle(x + size / 2, y + size / 2, size / 2, 0xFF8E8E93); }
    }

    /** one post: header, square photo, buttons, likes, caption, comments */
    private int drawPostCard(G g, Post p, int y, boolean full) {
        // header
        if (visible(y, 24)) {
            face(g, p.by, p.name, 8, y + 4, 16);
            g.text(p.name, 30, y + 6, Theme.text(), 0.65f);
            g.text(timeAgo(p.ts), 30, y + 14, Theme.sub(), 0.45f);
            hit(0, Math.max(y, viewTop), G.W / 2, 24, () -> openProfile(p.by));
            if (p.by.equals(me())) {
                g.right("•••", G.W - 10, y + 8, Theme.text(), 0.6f);
                hit(G.W - 30, Math.max(y, viewTop), 30, 24, () -> {
                    GramClient.delete(p);
                    Phone.get().notify("Gram", "Post deleted", null, "gram", null);
                    if (view == View.POST) back();
                });
            }
        }
        y += 24;
        // the photo
        int ph = G.W;
        if (visible(y, ph)) {
            DynImage img = GramClient.image(p.id);
            if (img != null) g.cover(img.id, 0, y, G.W, ph, img.width(), img.height());
            else g.fill(0, y, G.W, ph, Theme.bg2());
            if (p.id.equals(heartPost)) {
                // the big heart after a double tap: pops in, then fades
                float t = (System.currentTimeMillis() - heartAt) / 700f;
                if (t < 1f) {
                    float s = t < 0.25f ? t / 0.25f * 1.2f : t < 0.4f ? 1.2f - (t - 0.25f) / 0.15f * 0.2f : 1f;
                    int a = t > 0.7f ? Math.round((1 - (t - 0.7f) / 0.3f) * 255) : 255;
                    float sz = 50 * s;
                    g.image(Ids.of("textures/ui/heart.png"), G.W / 2f - sz / 2, y + ph / 2f - sz / 2, sz, sz, 64, 64, (a << 24) | 0xFFFFFF);
                }
            }
            final int iy = y;
            hit(0, Math.max(y, viewTop), G.W, ph, () -> {
                long now = System.currentTimeMillis();
                if (now - lastTap < 320) {
                    if (!p.liked) GramClient.like(p, true);
                    heartPost = p.id;
                    heartAt = now;
                    Sounds.play(Sounds.TAP, 1.5f, 0.4f);
                    lastTap = 0;
                } else lastTap = now;
            });
        }
        y += ph;
        // buttons
        if (visible(y, 22)) {
            g.image(Ids.of(p.liked ? "textures/ui/heart.png" : "textures/ui/heart_line.png"), 9, y + 5, 13, 13, 64, 64, p.liked ? RED : Theme.text());
            hit(4, Math.max(y, viewTop), 22, 22, () -> { GramClient.like(p, !p.liked); Sounds.play(Sounds.TAP, 1.3f, 0.3f); });
            g.image(Ids.of("textures/ui/comment.png"), 31, y + 5, 13, 13, 64, 64, Theme.text());
            hit(26, Math.max(y, viewTop), 22, 22, () -> openPost(p));
        }
        y += 22;
        if (visible(y, 10)) g.text(p.likes + (p.likes == 1 ? " like" : " likes"), 9, y, Theme.text(), 0.6f);
        y += 10;
        if (p.cap != null && !p.cap.isEmpty()) {
            List<String> lines = g.wrap(p.name + "  " + p.cap, G.W - 18, 0.6f);
            for (int i = 0; i < lines.size(); i++) {
                if (visible(y, 9)) {
                    String l = lines.get(i);
                    if (i == 0 && l.startsWith(p.name)) {
                        g.text(p.name, 9, y, Theme.text(), 0.6f);
                        g.text(l.substring(p.name.length()), 9 + Math.round(g.width(p.name, 0.6f, false)), y, Theme.text(), 0.6f);
                    } else g.text(l, 9, y, Theme.text(), 0.6f);
                }
                y += 9;
            }
        }
        if (!full) {
            if (p.comments > 2) {
                if (visible(y, 9)) g.text("View all " + p.comments + " comments", 9, y, Theme.sub(), 0.55f);
                hit(0, Math.max(y, viewTop), G.W, 9, () -> openPost(p));
                y += 9;
            }
            for (String[] c : p.last) {
                if (visible(y, 9)) g.text(g.ellipsize(c[0] + "  " + c[1], G.W - 18, 0.55f), 9, y, Theme.text(), 0.55f);
                y += 9;
            }
        }
        return y + 8;
    }

    private static String timeAgo(long ts) {
        long s = Math.max(0, (System.currentTimeMillis() - ts) / 1000);
        if (s < 60) return "now";
        if (s < 3600) return s / 60 + "m";
        if (s < 86400) return s / 3600 + "h";
        return s / 86400 + "d";
    }

    // ---- one post, with its comments

    private void drawPost(G g) {
        Post p = GramClient.posts.getOrDefault(opened.id, opened);
        opened = p;
        bar(g, "Post", "Back", this::back);
        int top = App.STATUS + 24;
        viewTop = top;
        viewBottom = G.H - 30;
        int y = top - (int) scroll;
        g.clip(0, top, G.W, viewBottom - top);
        y = drawPostCard(g, p, y, true);
        g.hline(0, y, G.W, Theme.line());
        y += 6;
        if (p.all == null) g.center("Loading comments...", G.W / 2f, y + 6, Theme.sub(), 0.55f);
        else if (p.all.isEmpty()) g.center("No comments yet", G.W / 2f, y + 6, Theme.sub(), 0.55f);
        else for (String[] c : p.all) {
            List<String> lines = g.wrap(c[1], G.W - 44, 0.55f);
            if (visible(y, 12 + lines.size() * 9)) {
                face(g, c[2], c[0], 8, y, 14);
                g.text(c[0], 28, y, Theme.text(), 0.55f);
                for (int i = 0; i < lines.size(); i++) g.text(lines.get(i), 28, y + 9 + i * 9, Theme.text(), 0.55f);
            }
            y += 14 + lines.size() * 9;
        }
        contentHeight = y + (int) scroll - top + 10;
        g.unclip();
        g.fill(0, G.H - 30, G.W, 30, Theme.bg());
        g.hline(0, G.H - 30, G.W, Theme.line());
        comment.render(g, 8, G.H - 25, G.W - 50, 18, 0.65f);
        g.right("Post", G.W - 10, G.H - 20, comment.text.isBlank() ? 0x880095F6 : 0xFF0095F6, 0.65f);
        hit(G.W - 40, G.H - 30, 40, 30, () -> comment.onSubmit.accept(comment.text.trim()));
    }

    // ---- profiles

    private void drawProfile(G g) {
        GramClient.Profile pr = GramClient.profiles.get(profileOf);
        boolean mine = me().equals(profileOf);
        int top = App.STATUS + 22;
        viewTop = top;
        viewBottom = G.H - 30;
        g.fill(0, 0, G.W, top, Theme.bg());
        if (!mine) { g.text("<", 8, App.STATUS + 4, Theme.text(), 1.1f); hit(0, App.STATUS, 30, 20, this::back); }
        g.center(pr == null ? "" : pr.name, G.W / 2f, App.STATUS + 6, Theme.text(), 0.8f);
        if (pr == null) { g.center("Loading...", G.W / 2f, top + 40, Theme.sub(), 0.6f); return; }
        int y = top + 6 - (int) scroll;
        g.clip(0, top, G.W, viewBottom - top);
        face(g, pr.uuid, pr.name, 12, y, 44);
        int sx = 70, cw = (G.W - 76) / 3;
        stat(g, sx, y + 10, cw, pr.posts.size(), "posts");
        stat(g, sx + cw, y + 10, cw, pr.followers, "followers");
        stat(g, sx + cw * 2, y + 10, cw, pr.following, "following");
        y += 50;
        g.text(pr.name, 12, y, Theme.text(), 0.65f);
        if (pr.followsYou && !mine) g.text("Follows you", 12 + Math.round(g.width(pr.name, 0.65f, false)) + 6, y + 1, Theme.sub(), 0.5f);
        y += 12;
        if (!mine) {
            boolean f = pr.isFollowing;
            button(g, f ? "Following" : "Follow", 12, y, G.W - 24, 16, f ? Theme.field() : 0xFF0095F6, f ? Theme.text() : 0xFFFFFFFF, () -> {
                GramClient.follow(pr.uuid, !pr.isFollowing);
                Sounds.play(Sounds.TAP, 1.2f, 0.3f);
            });
            y += 22;
        } else y += 4;
        g.hline(0, y, G.W, Theme.line());
        g.image(Ids.of("textures/ui/grid.png"), G.W / 2f - 5, y + 4, 10, 10, 64, 64, Theme.text());
        y += 18;
        int cell = (G.W - 2) / 3;
        for (int i = 0; i < pr.posts.size(); i++) {
            Post p = pr.posts.get(i);
            int x = (i % 3) * (cell + 1), cy = y + (i / 3) * (cell + 1);
            if (visible(cy, cell)) {
                DynImage img = GramClient.image(p.id);
                if (img != null) g.cover(img.id, x, cy, cell, cell, img.width(), img.height());
                else g.fill(x, cy, cell, cell, Theme.bg2());
                hit(x, Math.max(cy, viewTop), cell, cell, () -> openPost(p));
            }
        }
        if (pr.posts.isEmpty()) g.center("No posts yet", G.W / 2f, y + 20, Theme.sub(), 0.6f);
        y += ((pr.posts.size() + 2) / 3) * (cell + 1);
        contentHeight = y + (int) scroll - top + 10;
        g.unclip();
    }

    private static void stat(G g, int x, int y, int w, int n, String label) {
        g.center(String.valueOf(n), x + w / 2f, y, Theme.text(), 0.8f);
        g.center(label, x + w / 2f, y + 10, Theme.text(), 0.45f);
    }

    // ---- search

    private void drawSearch(G g) {
        int top = App.STATUS + 28;
        searchField.render(g, 10, App.STATUS + 4, G.W - 20, 18, 0.7f);
        viewTop = top;
        viewBottom = G.H - 30;
        int y = top + 4;
        if (GramClient.searchResults.isEmpty())
            g.center(searchField.text.isBlank() ? "Find people by name" : "Press Enter to search", G.W / 2f, y + 30, Theme.sub(), 0.6f);
        for (String[] u : GramClient.searchResults) {
            face(g, u[0], u[1], 12, y, 22);
            g.text(u[1], 42, y + 7, Theme.text(), 0.75f);
            hit(0, y - 2, G.W, 26, () -> openProfile(u[0]));
            y += 28;
        }
    }

    // ---- posting

    private void drawPick(G g) {
        bar(g, asStory ? "Add to Story" : "New Post", "Cancel", () -> view = View.FEED);
        List<Path> photos = Photos.images();
        int top = App.STATUS + 24;
        viewTop = top;
        viewBottom = G.H;
        if (photos.isEmpty()) {
            g.center("No photos yet", G.W / 2f, top + 40, Theme.sub(), 0.7f);
            button(g, "Open Camera", G.W / 2 - 40, top + 56, 80, 18, 0xFF0095F6, 0xFFFFFFFF, () -> Phone.get().open("camera"));
            return;
        }
        int cell = (G.W - 2) / 3;
        int y = top - (int) scroll;
        g.clip(0, top, G.W, G.H - top);
        for (int i = 0; i < photos.size(); i++) {
            Path p = photos.get(i);
            int x = (i % 3) * (cell + 1), cy = y + (i / 3) * (cell + 1);
            if (!visible(cy, cell)) continue;
            DynImage img = Images.file(p, 128);
            if (img != null) g.cover(img.id, x, cy, cell, cell, img.width(), img.height());
            else g.fill(x, cy, cell, cell, Theme.bg2());
            hit(x, Math.max(cy, top), cell, cell, () -> { picked = p; caption.text = ""; view = View.CAPTION; });
        }
        contentHeight = ((photos.size() + 2) / 3) * (cell + 1) + 10;
        g.unclip();
    }

    private void drawCaption(G g) {
        bar(g, asStory ? "Your Story" : "New Post", "Back", () -> view = View.PICK);
        int top = App.STATUS + 28;
        DynImage img = picked == null ? null : Images.file(picked, 720);
        int size = 70;
        if (img != null) g.cover(img.id, 10, top, size, size, img.width(), img.height());
        if (!asStory) caption.render(g, 88, top, G.W - 98, 18, 0.65f);
        else g.text("Shows for 24 hours", 88, top + 4, Theme.sub(), 0.6f);
        // post / story switch
        int sy = top + size + 12;
        g.text("Post to your story instead", 10, sy + 3, Theme.text(), 0.65f);
        g.round(G.W - 36, sy, 26, 14, 7, asStory ? 0xFF34C759 : Theme.line());
        g.circle(asStory ? G.W - 17 : G.W - 29, sy + 7, 6, 0xFFFFFFFF);
        hit(0, sy - 4, G.W, 22, () -> asStory = !asStory);
        button(g, "Share", 10, G.H - 40, G.W - 20, 22, 0xFF0095F6, 0xFFFFFFFF, () -> {
            if (picked == null) return;
            GramClient.post(picked, caption.text.trim(), asStory);
            caption.focused = false;
            view = View.FEED;
            scroll = scrollTarget = 0;
        });
    }

    // ---- stories

    private void openStory(GramClient.StoryUser s) {
        if (s.items.isEmpty()) return;
        storyUser = s;
        storyIndex = 0;
        storyAt = System.currentTimeMillis();
        seenStories.add(s.uuid);
    }

    private void drawStory(G g) {
        hits.clear();
        GramClient.StoryUser s = storyUser;
        long now = System.currentTimeMillis();
        float t = (now - storyAt) / 5000f;
        if (t >= 1f) {
            storyIndex++;
            storyAt = now;
            t = 0;
            if (storyIndex >= s.items.size()) { storyUser = null; return; }
        }
        Post p = s.items.get(storyIndex);
        g.fill(0, 0, G.W, G.H, 0xFF000000);
        DynImage img = GramClient.image(p.id);
        if (img != null) {
            float k = Math.min((float) G.W / img.width(), (float) G.H / img.height());
            float w = img.width() * k, h = img.height() * k;
            // a slow zoom while it shows
            float z = 1f + 0.04f * t;
            g.image(img.id, (G.W - w * z) / 2, (G.H - h * z) / 2, w * z, h * z, img.width(), img.height());
        }
        // progress bars
        int n = s.items.size(), gap = 2, bw = (G.W - 16 - gap * (n - 1)) / n;
        for (int i = 0; i < n; i++) {
            int x = 8 + i * (bw + gap);
            g.round(x, App.STATUS + 2, bw, 2, 1, 0x66FFFFFF);
            float f = i < storyIndex ? 1 : i == storyIndex ? t : 0;
            if (f > 0) g.round(x, App.STATUS + 2, Math.max(1, Math.round(bw * f)), 2, 1, 0xFFFFFFFF);
        }
        face(g, s.uuid, s.name, 8, App.STATUS + 8, 16);
        g.text(s.name + "  " + timeAgo(p.ts), 28, App.STATUS + 13, 0xFFFFFFFF, 0.6f);
        g.right("×", G.W - 10, App.STATUS + 9, 0xFFFFFFFF, 1.1f);
        hit(G.W - 26, App.STATUS + 4, 26, 22, () -> storyUser = null);
        // tap the left third to go back, anywhere else to go on
        hit(0, App.STATUS + 26, G.W / 3, G.H, () -> { storyIndex = Math.max(0, storyIndex - 1); storyAt = System.currentTimeMillis(); });
        hit(G.W / 3, App.STATUS + 26, G.W - G.W / 3, G.H, () -> {
            storyIndex++;
            storyAt = System.currentTimeMillis();
            if (storyIndex >= s.items.size()) storyUser = null;
        });
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (view == View.POST) comment.click(x, y);
        if (view == View.CAPTION && !asStory) caption.click(x, y);
        if (view == View.SEARCH) searchField.click(x, y);
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean keyPressed(int key, int mods) {
        if (comment.key(key, mods) || caption.key(key, mods)) return true;
        if (searchField.key(key, mods)) return true;
        return false;
    }

    @Override
    public boolean charTyped(char c) {
        return comment.chr(c) || caption.chr(c) || searchField.chr(c);
    }

    // test hooks
    public void testFeed() { view = View.FEED; storyUser = null; }

    public void testProfile(String uuid) { openProfile(uuid); }

    public void testStory() { if (!GramClient.stories.isEmpty()) openStory(GramClient.stories.get(0)); }

    public void testPost(Post p) { opened = p; view = View.POST; }
}
