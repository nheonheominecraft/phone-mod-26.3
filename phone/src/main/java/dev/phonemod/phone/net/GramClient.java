package dev.phonemod.phone.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.phonemod.phone.Phone;
import dev.phonemod.phone.media.DynImage;
import dev.phonemod.phone.media.Images;
import net.minecraft.client.Minecraft;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** The phone's side of Gram (the photo-sharing app): talks to the relay and keeps what it sent. */
public final class GramClient {
    public static final class Post {
        public String id, by, name, cap;
        public long ts;
        public boolean story, liked;
        public int likes, comments;
        /** a video post: its media id and length */
        public String video;
        public long vms;
        public List<String[]> last = new ArrayList<>();     // name, text
        public List<String[]> all;                          // name, text, by (when opened)
    }

    public static final class Profile {
        public String uuid, name;
        public int followers, following;
        public boolean isFollowing, followsYou;
        public List<Post> posts = new ArrayList<>();
    }

    public static final class StoryUser {
        public String uuid, name;
        public List<Post> items = new ArrayList<>();
    }

    public static final List<Post> following = new ArrayList<>(), everyone = new ArrayList<>();
    public static final List<StoryUser> stories = new ArrayList<>();
    public static final Map<String, Profile> profiles = new HashMap<>();
    public static final Map<String, Post> posts = new HashMap<>();
    public static List<String[]> searchResults = new ArrayList<>(); // uuid, name
    public static long feedAt;
    /** a post was just made (the app goes back to the feed) */
    public static boolean justPosted;
    private static final Map<String, DynImage> IMAGES = new HashMap<>();
    private static final Set<String> asked = new HashSet<>();

    private GramClient() {}

    private static boolean send(JsonObject o, byte[] data) { return RelayClient.get().send(o, data); }

    public static void refresh() {
        JsonObject a = RelayClient.msg("g_feed"); a.addProperty("tab", "following"); send(a, null);
        JsonObject b = RelayClient.msg("g_feed"); b.addProperty("tab", "all"); send(b, null);
        send(RelayClient.msg("g_stories"), null);
        feedAt = System.currentTimeMillis();
    }

    /** when each profile was last asked for (to show "couldn't load" if no answer comes) */
    public static final Map<String, Long> profileAsked = new HashMap<>();

    public static void profile(String uuid) {
        profileAsked.put(uuid, System.currentTimeMillis());
        JsonObject o = RelayClient.msg("g_profile"); o.addProperty("uuid", uuid); send(o, null);
    }

    public static void follow(String uuid, boolean on) {
        Profile p = profiles.get(uuid);
        if (p != null) { p.isFollowing = on; p.followers += on ? 1 : -1; }
        JsonObject o = RelayClient.msg("g_follow"); o.addProperty("uuid", uuid); o.addProperty("on", on); send(o, null);
    }

    public static void like(Post p, boolean on) {
        if (p.liked != on) { p.liked = on; p.likes += on ? 1 : -1; }
        JsonObject o = RelayClient.msg("g_like"); o.addProperty("id", p.id); o.addProperty("on", on); send(o, null);
    }

    public static void comment(Post p, String text) {
        JsonObject o = RelayClient.msg("g_comment"); o.addProperty("id", p.id); o.addProperty("text", text); send(o, null);
    }

    public static void open(Post p) {
        JsonObject o = RelayClient.msg("g_post_get"); o.addProperty("id", p.id); send(o, null);
    }

    public static void delete(Post p) {
        JsonObject o = RelayClient.msg("g_delete"); o.addProperty("id", p.id); send(o, null);
        following.removeIf(x -> x.id.equals(p.id));
        everyone.removeIf(x -> x.id.equals(p.id));
        for (Profile pr : profiles.values()) pr.posts.removeIf(x -> x.id.equals(p.id));
    }

    public static void search(String q) {
        JsonObject o = RelayClient.msg("g_search"); o.addProperty("q", q); send(o, null);
    }

    /** uploading a video post: 0..1, or -1 when not */
    public static float uploading = -1;

    /** posts a photo or video from the camera roll (or a story) */
    public static void post(Path photo, String caption, boolean story) {
        if (dev.phonemod.phone.media.Video.isVideo(photo)) { postVideo(photo, caption, story); return; }
        Images.WORKER.submit(() -> {
            try {
                byte[] jpg = Images.jpeg(Images.fit(Images.decode(Files.readAllBytes(photo)), 720), 0.85f);
                Minecraft.getInstance().execute(() -> {
                    JsonObject o = RelayClient.msg("g_post");
                    o.addProperty("cap", caption == null ? "" : caption);
                    o.addProperty("story", story);
                    if (!send(o, jpg)) Phone.get().notify("Instacraft", "Not posted: no connection", null, "gram", null);
                });
            } catch (Exception e) {
                System.err.println("[phone] gram post failed: " + e);
            }
        });
    }

    private static void postVideo(Path video, String caption, boolean story) {
        uploading = 0.05f;
        Images.WORKER.submit(() -> {
            try {
                byte[] jpg = Images.jpeg(Images.fit(Images.decode(dev.phonemod.phone.media.Video.poster(video)), 720), 0.85f);
                long ms = dev.phonemod.phone.media.Video.readDuration(video);
                Minecraft.getInstance().execute(() -> MediaClient.upload(video, (id, err) -> {
                    uploading = -1;
                    if (id == null) { Phone.get().notify("Instacraft", "Not posted: " + (err == null ? "no connection" : err), null, "gram", null); return; }
                    JsonObject o = RelayClient.msg("g_post");
                    o.addProperty("cap", caption == null ? "" : caption);
                    o.addProperty("story", story);
                    o.addProperty("video", id);
                    o.addProperty("vms", ms);
                    send(o, jpg);
                }));
            } catch (Exception e) {
                uploading = -1;
                System.err.println("[phone] video post failed: " + e);
            }
        });
    }

    /** every video post anyone made (newest first), for Reels */
    public static List<Post> reels() {
        List<Post> out = new ArrayList<>();
        for (Post p : everyone) if (p.video != null) out.add(p);
        return out;
    }

    /** a post's picture (asks the relay for it the first time) */
    public static DynImage image(String id) {
        DynImage img = IMAGES.get(id);
        if (img != null && img.ready()) return img;
        if (asked.add(id)) {
            JsonObject o = RelayClient.msg("g_img"); o.addProperty("id", id); send(o, null);
        }
        return null;
    }

    // ---------- from the relay ----------

    public static void handle(com.google.gson.JsonObject j, byte[] data, String type) {
        switch (type) {
            case "g_feed" -> {
                List<Post> list = "all".equals(str(j, "tab")) ? everyone : following;
                list.clear();
                for (JsonElement e : j.getAsJsonArray("posts")) list.add(post(e.getAsJsonObject()));
            }
            case "g_stories" -> {
                stories.clear();
                for (JsonElement e : j.getAsJsonArray("users")) {
                    JsonObject u = e.getAsJsonObject();
                    StoryUser s = new StoryUser();
                    s.uuid = str(u, "uuid");
                    s.name = str(u, "name");
                    for (JsonElement it : u.getAsJsonArray("items")) s.items.add(post(it.getAsJsonObject()));
                    stories.add(s);
                }
            }
            case "g_profile" -> {
                Profile p = new Profile();
                p.uuid = str(j, "uuid");
                p.name = str(j, "name");
                p.followers = j.get("followers").getAsInt();
                p.following = j.get("following").getAsInt();
                p.isFollowing = j.get("isFollowing").getAsBoolean();
                p.followsYou = j.get("followsYou").getAsBoolean();
                for (JsonElement e : j.getAsJsonArray("posts")) p.posts.add(post(e.getAsJsonObject()));
                profiles.put(p.uuid, p);
            }
            case "g_post" -> {
                Post p = post(j.getAsJsonObject("post"));
                JsonObject o = j.getAsJsonObject("post");
                if (o.has("allComments")) {
                    p.all = new ArrayList<>();
                    for (JsonElement e : o.getAsJsonArray("allComments")) {
                        JsonObject c = e.getAsJsonObject();
                        p.all.add(new String[]{str(c, "name"), str(c, "text"), str(c, "by")});
                    }
                }
                // update the copies in the lists too
                for (List<Post> l : List.of(following, everyone)) for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(p.id)) l.set(i, p);
                for (Profile pr : profiles.values()) for (int i = 0; i < pr.posts.size(); i++) if (pr.posts.get(i).id.equals(p.id)) pr.posts.set(i, p);
            }
            case "g_posted" -> {
                Post p = post(j.getAsJsonObject("post"));
                justPosted = true;
                Phone.get().notify("Instacraft", p.story ? "Added to your story" : "Your post is up", null, "gram", null);
                refresh();
            }
            case "g_img" -> {
                String id = str(j, "id");
                Images.WORKER.submit(() -> {
                    try {
                        Images.Pixels px = Images.pixels(Images.decode(data));
                        Minecraft.getInstance().execute(() -> {
                            DynImage img = IMAGES.computeIfAbsent(id, k -> new DynImage("gram_" + k.substring(0, 8), true));
                            img.set(px.argb(), px.w(), px.h());
                        });
                    } catch (Exception ignored) {}
                });
            }
            case "g_search" -> {
                List<String[]> r = new ArrayList<>();
                for (JsonElement e : j.getAsJsonArray("users")) {
                    JsonObject u = e.getAsJsonObject();
                    r.add(new String[]{str(u, "uuid"), str(u, "name")});
                }
                searchResults = r;
            }
            case "g_note" -> {
                String name = str(j, "name");
                String body = switch (String.valueOf(str(j, "kind"))) {
                    case "like" -> name + " liked your post.";
                    case "comment" -> name + " commented on your post.";
                    default -> name + " started following you.";
                };
                UUID u = null;
                try { u = UUID.fromString(str(j, "from")); } catch (Exception ignored) {}
                Phone.get().notify("Instacraft", body, u, "gram", () -> Phone.get().open("gram"));
            }
            default -> {}
        }
    }

    private static Post post(JsonObject o) {
        Post p = new Post();
        p.id = str(o, "id");
        p.by = str(o, "by");
        p.name = str(o, "name");
        p.cap = str(o, "cap");
        p.ts = o.get("ts").getAsLong();
        p.story = o.get("story").getAsBoolean();
        p.likes = o.get("likes").getAsInt();
        p.liked = o.get("liked").getAsBoolean();
        p.comments = o.get("comments").getAsInt();
        p.video = str(o, "video");
        p.vms = o.has("vms") ? o.get("vms").getAsLong() : 0;
        if (o.has("last")) for (JsonElement e : o.getAsJsonArray("last")) {
            JsonObject c = e.getAsJsonObject();
            p.last.add(new String[]{str(c, "name"), str(c, "text")});
        }
        Post old = posts.get(p.id);
        if (old != null && p.all == null) p.all = old.all;
        posts.put(p.id, p);
        return p;
    }

    private static String str(JsonObject o, String k) { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : null; }

    // test hook: some posts without a relay
    public static void demo(String me, String myName, String other, String otherName) {
        following.clear();
        String[][] d = {{other, otherName, "sunset over the base 🌅"}, {me, myName, "first post!"}};
        long t = System.currentTimeMillis();
        for (int i = 0; i < d.length; i++) {
            Post p = new Post();
            p.id = "demo" + i + "-0000-0000"; p.by = d[i][0]; p.name = d[i][1]; p.cap = d[i][2]; p.ts = t - i * 3_600_000L;
            p.likes = 12 - i * 9; p.liked = i == 0; p.comments = 3 - i;
            p.last.add(new String[]{"Steve", "so good"});
            following.add(p);
            posts.put(p.id, p);
        }
        StoryUser s = new StoryUser(); s.uuid = other; s.name = otherName; s.items.add(following.get(0)); stories.clear(); stories.add(s);
        Profile pr = new Profile(); pr.uuid = me; pr.name = myName; pr.followers = 4; pr.following = 2; pr.posts.add(following.get(1));
        profiles.put(me, pr);
    }

    /** test hook: a picture for a demo post from a file */
    public static void demoImage(String id, Path file) {
        try {
            Images.Pixels px = Images.pixels(Images.decode(Files.readAllBytes(file)));
            DynImage img = IMAGES.computeIfAbsent(id, k -> new DynImage("gram_" + k.substring(0, 8), true));
            img.set(px.argb(), px.w(), px.h());
            asked.add(id);
        } catch (Exception ignored) {}
    }
}
