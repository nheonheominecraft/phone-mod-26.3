package dev.phonemod.phone.media;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Videos from the Camera app: frames as small JPEGs plus the microphone, saved in the camera roll as
 * one ".pvid" file (a zip: info.json, f00000.jpg..., audio.ulaw), and played back in Photos.
 */
public final class Video {
    public static final int FPS = 15, MAX_MS = VoiceNotes.MAX_MS, SIZE = 480;
    private static final Gson GSON = new Gson();
    private static final ExecutorService ENCODER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "phone-video");
        t.setDaemon(true);
        return t;
    });

    private Video() {}

    public static boolean isVideo(Path p) { return p.getFileName().toString().toLowerCase().endsWith(".pvid"); }

    // ---------------------------------------------------------------- recording

    private static volatile boolean recording;
    private static long startedAt, lastFrame;
    private static final List<byte[]> frames = new ArrayList<>();
    private static final List<Long> times = new ArrayList<>();
    private static int width, height;

    public static boolean recording() { return recording; }

    public static long recordedMs() { return recording ? System.currentTimeMillis() - startedAt : 0; }

    public static void start() {
        synchronized (frames) { frames.clear(); times.clear(); }
        startedAt = System.currentTimeMillis();
        lastFrame = 0;
        recording = true;
        VoiceNotes.start(); // the sound (a video without it if there's no microphone)
    }

    /** a camera frame while recording (any thread) */
    public static void frame(Images.Pixels px) {
        if (!recording) return;
        long now = System.currentTimeMillis();
        if (now - lastFrame < 1000 / FPS - 4) return;
        lastFrame = now;
        long t = now - startedAt;
        ENCODER.submit(() -> {
            try {
                var img = Images.fit(Images.fromPixels(px.argb(), px.w(), px.h()), SIZE);
                byte[] jpg = Images.jpeg(img, 0.75f);
                synchronized (frames) {
                    frames.add(jpg);
                    times.add(t);
                    width = img.getWidth();
                    height = img.getHeight();
                }
            } catch (Exception ignored) {}
        });
    }

    /** stops and saves to the camera roll; calls back (on the game thread) with the file, or null */
    public static void stop(java.util.function.Consumer<Path> done) {
        if (!recording) return;
        recording = false;
        long dur = System.currentTimeMillis() - startedAt;
        byte[] audio = VoiceNotes.stop();
        ENCODER.submit(() -> {
            Path out = null;
            try {
                List<byte[]> fs;
                List<Long> ts;
                synchronized (frames) { fs = new ArrayList<>(frames); ts = new ArrayList<>(times); }
                if (fs.isEmpty()) throw new IllegalStateException("no frames");
                String base = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
                out = Photos.dir().resolve(base + ".pvid");
                JsonObject info = new JsonObject();
                info.addProperty("w", width);
                info.addProperty("h", height);
                info.addProperty("ms", dur);
                info.addProperty("audio", audio != null);
                info.add("t", GSON.toJsonTree(ts));
                try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(out))) {
                    z.setLevel(0); // JPEGs don't squeeze further
                    put(z, "info.json", GSON.toJson(info).getBytes());
                    for (int i = 0; i < fs.size(); i++) put(z, String.format("f%05d.jpg", i), fs.get(i));
                    if (audio != null) put(z, "audio.ulaw", audio);
                }
                Photos.refresh();
            } catch (Exception e) {
                System.err.println("[phone] video not saved: " + e);
                out = null;
            }
            final Path res = out;
            Minecraft.getInstance().execute(() -> done.accept(res));
        });
    }

    private static void put(ZipOutputStream z, String name, byte[] b) throws java.io.IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(b);
        z.closeEntry();
    }

    /** the first frame (for the camera roll's thumbnail) */
    public static byte[] poster(Path p) throws java.io.IOException {
        try (ZipInputStream z = new ZipInputStream(Files.newInputStream(p))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) if (e.getName().startsWith("f")) return z.readAllBytes();
        }
        throw new java.io.IOException("no frames");
    }

    /** the length, read from a video's info (0 if unreadable) */
    public static long durationMs(Path p) {
        Long c = DURATIONS.get(p.toString());
        if (c != null) return c;
        DURATIONS.put(p.toString(), 0L);
        Images.WORKER.submit(() -> {
            try (ZipInputStream z = new ZipInputStream(Files.newInputStream(p))) {
                ZipEntry e;
                while ((e = z.getNextEntry()) != null) if (e.getName().equals("info.json")) {
                    JsonObject o = GSON.fromJson(new String(z.readAllBytes()), JsonObject.class);
                    DURATIONS.put(p.toString(), o.get("ms").getAsLong());
                    return;
                }
            } catch (Exception ignored) {}
        });
        return 0;
    }

    private static final java.util.Map<String, Long> DURATIONS = new java.util.concurrent.ConcurrentHashMap<>();

    // ---------------------------------------------------------------- playing

    /** one video being watched */
    public static final class Player {
        public final Path path;
        private final String id;
        private volatile List<byte[]> fs;
        private volatile long[] ts;
        private volatile long ms;
        private Path audioFile;
        private boolean hasAudio;
        private boolean playing;
        private long playStart, pos;
        private int shown = -1;
        private volatile boolean decoding;
        public final DynImage image;
        public volatile boolean ready, failed;

        public Player(Path path) {
            this.path = path;
            this.id = "vid:" + path.getFileName();
            this.image = new DynImage("video_" + Integer.toHexString(path.toString().hashCode()), true);
            Images.WORKER.submit(this::load);
        }

        private void load() {
            try (ZipInputStream z = new ZipInputStream(Files.newInputStream(path))) {
                List<byte[]> list = new ArrayList<>();
                JsonObject info = null;
                byte[] audio = null;
                ZipEntry e;
                while ((e = z.getNextEntry()) != null) {
                    byte[] b = z.readAllBytes();
                    if (e.getName().equals("info.json")) info = GSON.fromJson(new String(b), JsonObject.class);
                    else if (e.getName().equals("audio.ulaw")) audio = b;
                    else if (e.getName().startsWith("f")) list.add(b);
                }
                if (info == null || list.isEmpty()) throw new IllegalStateException("broken video");
                long[] t = new long[list.size()];
                var arr = info.getAsJsonArray("t");
                for (int i = 0; i < t.length; i++) t[i] = arr != null && i < arr.size() ? arr.get(i).getAsLong() : i * 1000L / FPS;
                if (audio != null) {
                    audioFile = Photos.mediaDir().resolve("video_audio.ulaw");
                    Files.write(audioFile, audio);
                    hasAudio = true;
                }
                ms = info.get("ms").getAsLong();
                ts = t;
                fs = list;
                ready = true;
                Minecraft.getInstance().execute(() -> { show(0); play(); });
            } catch (Exception ex) {
                failed = true;
                System.err.println("[phone] can't play video: " + ex);
            }
        }

        public long durationMs() { return ms; }

        public boolean playing() { return playing; }

        public long position() {
            long p = playing ? System.currentTimeMillis() - playStart : pos;
            return Math.max(0, Math.min(ms, p));
        }

        public void play() {
            if (!ready || playing) return;
            if (pos >= ms - 50) pos = 0;
            playing = true;
            playStart = System.currentTimeMillis() - pos;
            if (hasAudio) VoiceNotes.playFrom(id, audioFile, pos);
        }

        public void pause() {
            if (!playing) return;
            pos = position();
            playing = false;
            if (hasAudio) VoiceNotes.stopPlaying();
        }

        public void toggle() { if (playing) pause(); else play(); }

        public void seek(float f) {
            boolean was = playing;
            pause();
            pos = (long) (Math.max(0, Math.min(1, f)) * ms);
            show(frameAt(pos));
            if (was) play();
        }

        public void close() { pause(); image.release(); }

        private int frameAt(long t) {
            long[] a = ts;
            if (a == null) return 0;
            int i = 0;
            while (i + 1 < a.length && a[i + 1] <= t) i++;
            return i;
        }

        /** call every frame: shows the right picture, stops at the end */
        public void update() {
            if (!ready) return;
            long p = position();
            if (playing && p >= ms) { pause(); pos = ms; }
            show(frameAt(p));
        }

        private void show(int i) {
            if (i == shown || decoding || fs == null) return;
            shown = i;
            decoding = true;
            byte[] b = fs.get(i);
            Images.WORKER.submit(() -> {
                try {
                    Images.Pixels px = Images.pixels(Images.decode(b));
                    Minecraft.getInstance().execute(() -> { image.set(px.argb(), px.w(), px.h()); decoding = false; });
                } catch (Exception e) { decoding = false; }
            });
        }
    }

    @SuppressWarnings("unused")
    private static void copy(InputStream in, OutputStream out) throws java.io.IOException { in.transferTo(out); }

    @SuppressWarnings("unused")
    private static byte[] read(InputStream in) throws java.io.IOException { ByteArrayOutputStream b = new ByteArrayOutputStream(); in.transferTo(b); return b.toByteArray(); }
}
