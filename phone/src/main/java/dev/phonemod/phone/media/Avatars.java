package dev.phonemod.phone.media;

import com.google.gson.JsonObject;
import dev.phonemod.phone.data.Json;
import dev.phonemod.phone.net.RelayClient;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Profile pictures, drawn round everywhere. A player's picture is the one they chose in
 * Contacts → My Card (kept by the relay), or else the face from their Minecraft skin.
 */
public final class Avatars {
    private static final int SIZE = 128;

    /** latest picture version the relay told us about, per player (0 = none, use the skin) */
    private static final Map<String, Long> VERSIONS = new ConcurrentHashMap<>();
    /** decoded custom pictures, per player */
    private static final Map<String, Pending> CUSTOM = new ConcurrentHashMap<>();
    private static final Map<String, Long> REQUESTED = new ConcurrentHashMap<>();
    private static final Map<UUID, Round> ROUND = new ConcurrentHashMap<>();

    private record Pending(long version, int[] px) {}

    private static final class Round {
        final DynImage img;
        String key = "";
        boolean busy;
        Round(UUID id) { this(id, "face_"); }
        Round(UUID id, String prefix) { img = new DynImage(prefix + id.toString().substring(0, 8), true); }
    }

    private static final Map<UUID, Round> SQUARE = new ConcurrentHashMap<>();

    private Avatars() {}

    // ---------- versions from the relay ----------

    public static void version(String uuid, long av) {
        if (uuid == null) return;
        Long old = VERSIONS.put(uuid, av);
        if (old == null || old != av) {
            if (av == 0) CUSTOM.remove(uuid);
            else load(uuid, av);
        }
    }

    public static long version(String uuid) { return VERSIONS.getOrDefault(uuid, 0L); }

    private static Path cacheFile(String uuid, long av) {
        return Json.dir("cache").resolve("avatar_" + uuid.replace("-", "") + "_" + av + ".img");
    }

    private static void load(String uuid, long av) {
        Path p = cacheFile(uuid, av);
        if (Files.exists(p)) {
            Images.WORKER.submit(() -> {
                try { decoded(uuid, av, Files.readAllBytes(p)); } catch (Exception ignored) {}
            });
            return;
        }
        Long asked = REQUESTED.get(uuid + av);
        if (asked != null && System.currentTimeMillis() - asked < 30_000) return;
        REQUESTED.put(uuid + av, System.currentTimeMillis());
        JsonObject o = RelayClient.msg("get_avatar");
        o.addProperty("uuid", uuid);
        RelayClient.get().send(o, null);
    }

    /** the relay sent a picture */
    public static void received(String uuid, long av, byte[] data) {
        VERSIONS.put(uuid, av);
        if (av == 0 || data.length == 0) { CUSTOM.remove(uuid); return; }
        Images.WORKER.submit(() -> {
            try {
                Files.write(cacheFile(uuid, av), data);
                decoded(uuid, av, data);
            } catch (Exception e) {
                System.err.println("[phone] bad picture for " + uuid + ": " + e);
            }
        });
    }

    private static void decoded(String uuid, long av, byte[] data) throws Exception {
        BufferedImage src = Images.decode(data);
        CUSTOM.put(uuid, new Pending(av, square(src, SIZE)));
    }

    /** centre square of an image, scaled to size x size */
    static int[] square(BufferedImage src, int size) { return square(src, size, 1f, 0.5f, 0.5f); }

    /** a square crop: zoom >= 1, (fx, fy) = where its middle sits, 0..1 across the picture */
    static int[] square(BufferedImage src, int size, float zoom, float fx, float fy) {
        int w = src.getWidth(), h = src.getHeight();
        int s = Math.max(1, Math.round(Math.min(w, h) / Math.max(1f, zoom)));
        int sx = Math.max(0, Math.min(w - s, Math.round(fx * w - s / 2f)));
        int sy = Math.max(0, Math.min(h - s, Math.round(fy * h - s / 2f)));
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, size, size, sx, sy, sx + s, sy + s, null);
        g.dispose();
        return out.getRGB(0, 0, size, size, null, 0, size);
    }

    // ---------- setting your own ----------

    /** uploads a picture (any image file) as your profile picture; null resets to your skin */
    public static void setMine(Path photo) { setMine(photo, 1f, 0.5f, 0.5f); }

    /** the same, cropped: zoom in and centred on (fx, fy) */
    public static void setMine(Path photo, float zoom, float fx, float fy) {
        Images.WORKER.submit(() -> {
            try {
                byte[] jpg = new byte[0];
                if (photo != null) {
                    byte[] raw = Video.isVideo(photo) ? Video.poster(photo) : Files.readAllBytes(photo);
                    int[] px = square(Images.decode(raw), 256, zoom, fx, fy);
                    jpg = Images.jpeg(Images.fromPixels(px, 256, 256), 0.85f);
                }
                byte[] send = jpg;
                Minecraft.getInstance().execute(() -> RelayClient.get().send(RelayClient.msg("set_avatar"), send));
                String me = Minecraft.getInstance().getUser().getProfileId().toString();
                // show it straight away; the relay's answer brings the real version number
                long temp = photo == null ? 0 : -System.currentTimeMillis();
                if (photo == null) { VERSIONS.put(me, 0L); CUSTOM.remove(me); }
                else { VERSIONS.put(me, temp); CUSTOM.put(me, new Pending(temp, square(Images.decode(send), SIZE))); }
            } catch (Exception e) {
                System.err.println("[phone] couldn't set picture: " + e);
            }
        });
    }

    /** the relay stored our picture under this version */
    public static void mineSaved(long av) {
        String me = Minecraft.getInstance().getUser().getProfileId().toString();
        Pending p = CUSTOM.get(me);
        VERSIONS.put(me, av);
        if (p != null) CUSTOM.put(me, new Pending(av, p.px));
    }

    public static boolean hasCustom(String uuid) { return CUSTOM.containsKey(uuid); }

    // ---------- the round texture ----------

    /** a round picture for this player, or null while nothing is loaded yet */
    public static Identifier round(UUID id) { return pic(id, false); }

    /** the same picture as a rounded square (call screens) */
    public static Identifier square(UUID id) { return pic(id, true); }

    private static Identifier pic(UUID id, boolean square) {
        if (id == null) return null;
        Round r = square ? SQUARE.computeIfAbsent(id, u -> new Round(u, "sq_")) : ROUND.computeIfAbsent(id, Round::new);
        Pending custom = CUSTOM.get(id.toString());
        Skins.Skin skin = custom == null ? Skins.get(id) : null;
        String key = custom != null ? "c" + custom.version : skin != null ? "s" : "";
        if (!key.isEmpty() && !key.equals(r.key) && !r.busy) {
            r.busy = true;
            String k = key;
            int[] src = custom != null ? custom.px : null;
            int[] skinPx = skin != null ? skin.pixels : null;
            Images.WORKER.submit(() -> {
                int[] raw = src != null ? src : face(skinPx);
                int[] out = square ? roundedSquare(raw) : mask(raw);
                Minecraft.getInstance().execute(() -> {
                    r.img.set(out, SIZE, SIZE);
                    r.key = k;
                    r.busy = false;
                });
            });
        }
        return r.img.ready() ? r.img.id : null;
    }

    /** the skin's face (with hat layer), blown up to SIZE with hard pixel edges */
    private static int[] face(int[] skin) {
        int[] out = new int[SIZE * SIZE];
        int cell = SIZE / 8;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int sx = x / cell, sy = y / cell;
                int c = skin[(8 + sy) * 64 + 8 + sx] | 0xFF000000;
                int hat = skin[(8 + sy) * 64 + 40 + sx];
                if ((hat >>> 24) > 16) c = hat | 0xFF000000;
                out[y * SIZE + x] = c;
            }
        }
        return out;
    }

    /** rounds the corners of a square picture a little */
    private static int[] roundedSquare(int[] px) {
        int[] out = new int[SIZE * SIZE];
        float r = SIZE * 0.14f;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                float cx = Math.max(r, Math.min(SIZE - r, x + 0.5f)), cy = Math.max(r, Math.min(SIZE - r, y + 0.5f));
                float dx = x + 0.5f - cx, dy = y + 0.5f - cy;
                float a = Math.max(0, Math.min(1, r - (float) Math.sqrt(dx * dx + dy * dy) + 0.5f));
                int p = px[y * SIZE + x];
                out[y * SIZE + x] = ((int) (a * 255) << 24) | (p & 0xFFFFFF);
            }
        }
        return out;
    }

    /** cuts a smooth circle out of a square picture */
    private static int[] mask(int[] px) {
        int[] out = new int[SIZE * SIZE];
        float r = SIZE / 2f, c = SIZE / 2f;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                float dx = x + 0.5f - c, dy = y + 0.5f - c;
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                float a = Math.max(0, Math.min(1, r - d + 0.5f));
                int p = px[y * SIZE + x];
                out[y * SIZE + x] = ((int) (a * 255) << 24) | (p & 0xFFFFFF);
            }
        }
        return out;
    }
}
