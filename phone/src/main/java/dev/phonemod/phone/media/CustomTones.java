package dev.phonemod.phone.media;

import dev.phonemod.phone.data.Json;
import dev.phonemod.phone.data.Settings;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/**
 * Your own ringtones: sound files in .minecraft/phone/ringtones (MP4 / M4A, MP3, WAV or OGG). They're
 * decoded to plain sound once (the first 40 seconds), then played through the computer's speakers.
 */
public final class CustomTones {
    public static final String PREFIX = "custom:";
    private static final String[] EXT = {".mp4", ".m4a", ".mp3", ".wav", ".ogg"};
    private static final int MAX_SECONDS = 40;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "phone-ringtone-decode");
        t.setDaemon(true);
        return t;
    });

    /** decoded sound: interleaved 16-bit samples */
    public record Pcm(short[] samples, int rate, int channels) {
        public long ms() { return samples.length * 1000L / Math.max(1, rate * channels); }
    }

    private static final Map<String, Pcm> CACHE = new ConcurrentHashMap<>();
    private static final Map<String, String> FAILED = new ConcurrentHashMap<>();
    private static volatile Thread player;
    private static volatile boolean stopFlag;

    private CustomTones() {}

    public static Path dir() { return Json.dir("ringtones"); }

    public static boolean supported(Path p) {
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        for (String e : EXT) if (n.endsWith(e)) return true;
        return false;
    }

    public static List<Path> list() {
        List<Path> out = new ArrayList<>();
        try (Stream<Path> s = Files.list(dir())) {
            s.filter(p -> Files.isRegularFile(p) && supported(p)).sorted().forEach(out::add);
        } catch (Exception ignored) {}
        return out;
    }

    public static String id(Path p) { return PREFIX + p.getFileName(); }

    public static boolean isCustom(String id) { return id != null && id.startsWith(PREFIX); }

    public static Path file(String id) { return dir().resolve(id.substring(PREFIX.length())); }

    /** "My Song" for "custom:My Song.mp4" */
    public static String name(String id) {
        String n = id.startsWith(PREFIX) ? id.substring(PREFIX.length()) : id;
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    /** why a file couldn't be played (null if it's fine or not tried yet) */
    public static String error(String id) { return FAILED.get(id); }

    // ------------------------------------------------------------ playing

    /** starts the ringtone (decoding it first if needed); plays once, call again to repeat */
    public static void play(String id, float volume) {
        stop();
        Path f = file(id);
        if (!Files.exists(f)) { FAILED.put(id, "File not found"); return; }
        stopFlag = false;
        Thread t = new Thread(() -> {
            try {
                Pcm pcm = CACHE.get(id);
                if (pcm == null) {
                    pcm = decode(f);
                    CACHE.put(id, pcm);
                }
                FAILED.remove(id);
                if (stopFlag) return;
                out(pcm, volume);
            } catch (Throwable e) {
                FAILED.put(id, "Can't play this file");
                System.err.println("[phone] ringtone " + f + ": " + e);
            }
        }, "phone-ringtone");
        t.setDaemon(true);
        player = t;
        t.start();
    }

    public static boolean playing() { Thread t = player; return t != null && t.isAlive(); }

    public static void stop() {
        stopFlag = true;
        Thread t = player;
        player = null;
        if (t != null) t.interrupt();
    }

    /** decodes in the background so the first ring starts straight away */
    public static void warm(String id) {
        if (!isCustom(id) || CACHE.containsKey(id)) return;
        WORK.submit(() -> {
            try { CACHE.put(id, decode(file(id))); } catch (Throwable e) { FAILED.put(id, "Can't play this file"); }
        });
    }

    private static void out(Pcm pcm, float volume) throws Exception {
        AudioFormat fmt = new AudioFormat(pcm.rate(), 16, pcm.channels(), true, false);
        SourceDataLine line = AudioSystem.getSourceDataLine(fmt);
        line.open(fmt, pcm.rate() * pcm.channels() / 5 * 2);
        line.start();
        try {
            float vol = Math.max(0f, Math.min(1f, volume * Settings.get().volume));
            short[] s = pcm.samples();
            int ch = pcm.channels();
            int fade = pcm.rate() / 10 * ch; // a short fade in, so it doesn't click
            byte[] buf = new byte[4096];
            int i = 0;
            while (i < s.length && !stopFlag) {
                int n = 0;
                while (n < buf.length && i < s.length) {
                    float g = vol * Math.min(1f, i / (float) Math.max(1, fade));
                    int v = Math.round(s[i++] * g);
                    buf[n++] = (byte) v;
                    buf[n++] = (byte) (v >> 8);
                }
                line.write(buf, 0, n);
            }
            if (!stopFlag) line.drain();
        } finally {
            line.stop();
            line.close();
        }
    }

    // ------------------------------------------------------------ decoding

    public static Pcm decode(Path f) throws Exception {
        String n = f.getFileName().toString().toLowerCase(Locale.ROOT);
        if (n.endsWith(".mp4") || n.endsWith(".m4a")) return mp4(f);
        if (n.endsWith(".mp3")) return mp3(f);
        if (n.endsWith(".ogg")) return ogg(f);
        return wav(f);
    }

    /** AAC sound out of an MP4 / M4A file (JAAD) */
    private static Pcm mp4(Path f) throws Exception {
        try (var raf = new java.io.RandomAccessFile(f.toFile(), "r")) {
            var container = new net.sourceforge.jaad.mp4.MP4Container(raf);
            var tracks = container.getMovie().getTracks(net.sourceforge.jaad.mp4.api.AudioTrack.AudioCodec.AAC);
            if (tracks.isEmpty()) throw new IllegalArgumentException("no AAC sound in this file");
            var track = (net.sourceforge.jaad.mp4.api.AudioTrack) tracks.get(0);
            var dec = new net.sourceforge.jaad.aac.Decoder(track.getDecoderSpecificInfo());
            var buf = new net.sourceforge.jaad.aac.SampleBuffer();
            buf.setBigEndian(false);
            ShortCollector out = new ShortCollector();
            int rate = 0, ch = 0;
            while (track.hasMoreFrames()) {
                var frame = track.readNextFrame();
                try { dec.decodeFrame(frame.getData(), buf); } catch (Exception e) { continue; }
                rate = buf.getSampleRate();
                ch = buf.getChannels();
                byte[] b = buf.getData();
                for (int i = 0; i + 1 < b.length; i += 2) out.add((short) ((b[i] & 0xFF) | (b[i + 1] << 8)));
                if (rate > 0 && out.size() > MAX_SECONDS * rate * ch) break;
            }
            if (rate == 0) throw new IllegalArgumentException("no sound decoded");
            return new Pcm(out.toArray(), rate, ch);
        }
    }

    private static Pcm mp3(Path f) throws Exception {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(f))) {
            var bs = new javazoom.jl.decoder.Bitstream(in);
            var dec = new javazoom.jl.decoder.Decoder();
            ShortCollector out = new ShortCollector();
            int rate = 0, ch = 0;
            javazoom.jl.decoder.Header h;
            while ((h = bs.readFrame()) != null) {
                var sb = (javazoom.jl.decoder.SampleBuffer) dec.decodeFrame(h, bs);
                rate = sb.getSampleFrequency();
                ch = sb.getChannelCount();
                short[] s = sb.getBuffer();
                for (int i = 0; i < sb.getBufferLength(); i++) out.add(s[i]);
                bs.closeFrame();
                if (out.size() > MAX_SECONDS * rate * ch) break;
            }
            if (rate == 0) throw new IllegalArgumentException("no sound decoded");
            return new Pcm(out.toArray(), rate, ch);
        }
    }

    /** OGG Vorbis, with the stb_vorbis decoder that comes with Minecraft */
    private static Pcm ogg(Path f) throws Exception {
        byte[] bytes = Files.readAllBytes(f);
        ByteBuffer data = org.lwjgl.system.MemoryUtil.memAlloc(bytes.length);
        try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
            data.put(bytes).flip();
            IntBuffer ch = stack.mallocInt(1), rate = stack.mallocInt(1);
            ShortBuffer pcm = org.lwjgl.stb.STBVorbis.stb_vorbis_decode_memory(data, ch, rate);
            if (pcm == null) throw new IllegalArgumentException("not an OGG Vorbis file");
            try {
                int max = Math.min(pcm.remaining(), MAX_SECONDS * rate.get(0) * ch.get(0));
                short[] s = new short[max];
                pcm.get(s, 0, max);
                return new Pcm(s, rate.get(0), ch.get(0));
            } finally {
                org.lwjgl.system.libc.LibCStdlib.free(pcm);
            }
        } finally {
            org.lwjgl.system.MemoryUtil.memFree(data);
        }
    }

    private static Pcm wav(Path f) throws Exception {
        try (AudioInputStream src = AudioSystem.getAudioInputStream(new BufferedInputStream(Files.newInputStream(f)))) {
            AudioFormat sf = src.getFormat();
            int ch = Math.max(1, sf.getChannels());
            AudioFormat target = new AudioFormat(sf.getSampleRate(), 16, ch, true, false);
            try (AudioInputStream in = AudioSystem.getAudioInputStream(target, src)) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int r, limit = (int) (MAX_SECONDS * sf.getSampleRate() * ch * 2);
                while ((r = in.read(b)) > 0 && bo.size() < limit) bo.write(b, 0, r);
                byte[] all = bo.toByteArray();
                short[] s = new short[all.length / 2];
                for (int i = 0; i < s.length; i++) s[i] = (short) ((all[2 * i] & 0xFF) | (all[2 * i + 1] << 8));
                return new Pcm(s, Math.round(sf.getSampleRate()), ch);
            }
        }
    }

    private static final class ShortCollector {
        private short[] a = new short[1 << 16];
        private int n;

        void add(short v) {
            if (n == a.length) a = java.util.Arrays.copyOf(a, a.length * 2);
            a[n++] = v;
        }

        int size() { return n; }

        short[] toArray() { return java.util.Arrays.copyOf(a, n); }
    }
}
