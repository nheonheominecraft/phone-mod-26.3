package dev.phonemod.phone.media;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.phonemod.phone.data.Json;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.awt.image.BufferedImage;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Player skins fetched straight from Mojang by UUID, so faces work for players on other servers.
 * Cached on disk for a day.
 */
public final class Skins {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
        .followRedirects(HttpClient.Redirect.NORMAL).build();

    public static final class Skin {
        public final int[] pixels;   // 64x64 ARGB
        public final boolean slim;
        final DynImage tex;
        volatile boolean uploaded;
        Skin(int[] px, boolean slim, DynImage tex) { this.pixels = px; this.slim = slim; this.tex = tex; }
    }

    private static final Map<UUID, Skin> SKINS = new ConcurrentHashMap<>();
    private static final Map<UUID, Boolean> LOADING = new ConcurrentHashMap<>();

    private Skins() {}

    /** @return the skin texture, or null while it loads (or if the player has none) */
    public static Identifier texture(UUID uuid) {
        if (uuid == null) return null;
        Skin s = get(uuid);
        return s != null && s.uploaded ? s.tex.id : null;
    }

    /** @return skin pixels for software rendering, or null while loading */
    public static Skin get(UUID uuid) {
        if (uuid == null) return null;
        Skin s = SKINS.get(uuid);
        if (s != null) return s;
        if (LOADING.putIfAbsent(uuid, Boolean.TRUE) == null) Images.WORKER.submit(() -> load(uuid));
        return null;
    }

    private static void load(UUID uuid) {
        try {
            String id = uuid.toString().replace("-", "");
            Path cache = Json.dir("cache").resolve("skin_" + id + ".png");
            Path meta = Json.dir("cache").resolve("skin_" + id + ".slim");
            byte[] png;
            boolean slim;
            if (Files.exists(cache) && System.currentTimeMillis() - Files.getLastModifiedTime(cache).toMillis() < 86_400_000L) {
                png = Files.readAllBytes(cache);
                slim = Files.exists(meta);
            } else {
                var res = HTTP.send(HttpRequest.newBuilder(URI.create(
                        "https://sessionserver.mojang.com/session/minecraft/profile/" + id))
                    .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() != 200) { fallback(uuid); return; }
                JsonObject profile = JsonParser.parseString(res.body()).getAsJsonObject();
                String b64 = profile.getAsJsonArray("properties").get(0).getAsJsonObject().get("value").getAsString();
                JsonObject textures = JsonParser.parseString(new String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonObject("textures");
                if (textures == null || !textures.has("SKIN")) { fallback(uuid); return; }
                JsonObject skin = textures.getAsJsonObject("SKIN");
                String url = skin.get("url").getAsString().replace("http://", "https://");
                slim = skin.has("metadata") && skin.getAsJsonObject("metadata").has("model");
                var img = HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
                if (img.statusCode() != 200) { fallback(uuid); return; }
                png = img.body();
                Files.write(cache, png);
                if (slim) Files.writeString(meta, "1"); else Files.deleteIfExists(meta);
            }
            BufferedImage bi = Images.decode(png);
            int[] px = new int[64 * 64];
            int h = Math.min(64, bi.getHeight());
            for (int y = 0; y < h; y++) for (int x = 0; x < 64; x++) px[y * 64 + x] = bi.getRGB(x, y);
            if (bi.getHeight() == 32) legacy(px);
            notchHack(px);
            publish(uuid, px, slim);
        } catch (Exception e) {
            fallback(uuid);
        } finally {
            LOADING.remove(uuid);
        }
    }

    /** old 64x32 skins: mirror the right arm/leg into the new left slots */
    private static void legacy(int[] px) {
        for (int y = 16; y < 32; y++) for (int x = 0; x < 16; x++) px[(y + 32) * 64 + x + 16] = px[y * 64 + x];
        for (int y = 16; y < 32; y++) for (int x = 40; x < 56; x++) px[(y + 32) * 64 + x - 8] = px[y * 64 + x];
    }

    /**
     * Like Minecraft: if the hat layer has no transparent pixel at all, it's an old skin that
     * filled it with a solid colour, so hide it.
     */
    private static void notchHack(int[] px) {
        for (int y = 0; y < 16; y++) for (int x = 32; x < 64; x++) {
            if ((px[y * 64 + x] >>> 24) < 128) return;
        }
        for (int y = 0; y < 16; y++) for (int x = 32; x < 64; x++) px[y * 64 + x] = 0;
    }

    /** a plain Steve-ish skin so things still draw when the lookup fails */
    private static void fallback(UUID uuid) {
        int[] px = new int[64 * 64];
        java.util.Arrays.fill(px, 0);
        int skin = 0xFFC69680, shirt = 0xFF00A8A8, pants = 0xFF3B3B8F, hair = 0xFF3A2410, eye = 0xFF4A3AA8;
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
            int c = 0;
            if (y < 16 && x < 32) c = skin;
            if (y < 8 && x >= 8 && x < 24) c = hair;                // top of head
            if (y >= 8 && y < 10 && x < 32) c = hair;              // hair line
            if (y >= 16 && y < 32 && x >= 16 && x < 40) c = shirt; // body
            if (y >= 16 && y < 32 && x >= 40 && x < 56) c = y < 20 ? shirt : skin; // arm
            if (y >= 16 && y < 32 && x < 16) c = pants;            // leg
            if (y >= 48 && x >= 16 && x < 32) c = pants;           // left leg
            if (y >= 48 && x >= 32 && x < 48) c = y < 52 ? shirt : skin; // left arm
            if (c != 0) px[y * 64 + x] = c;
        }
        px[12 * 64 + 10] = px[12 * 64 + 9] = eye;
        px[12 * 64 + 13] = px[12 * 64 + 14] = eye;
        publish(uuid, px, false);
        LOADING.remove(uuid);
    }

    private static void publish(UUID uuid, int[] px, boolean slim) {
        Skin s = new Skin(px, slim, new DynImage("skin_" + uuid.toString().substring(0, 8)));
        SKINS.put(uuid, s);
        Minecraft.getInstance().execute(() -> { s.tex.set(px, 64, 64); s.uploaded = true; });
    }
}
