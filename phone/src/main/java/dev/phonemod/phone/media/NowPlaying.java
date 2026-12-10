package dev.phonemod.phone.media;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.phonemod.phone.data.Json;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * What's playing on this computer (Spotify, or another music app), read from the computer itself:
 * Windows' media controls, Spotify / Music on a Mac (AppleScript), or MPRIS on Linux (playerctl).
 * No sign-in needed, and it works with free Spotify accounts. Also play / pause, skip and seeking.
 */
public final class NowPlaying {
    /** one track as last read */
    public record Track(String app, String title, String artist, String album, long posMs, long durMs,
                        long readAt, boolean playing, boolean canSeek) {
        /** the position now, moving along while it plays */
        public long position() {
            long p = playing ? posMs + (System.currentTimeMillis() - readAt) : posMs;
            return durMs > 0 ? Math.max(0, Math.min(durMs, p)) : Math.max(0, p);
        }

        public String appName() {
            String a = app == null ? "" : app.toLowerCase(Locale.ROOT);
            if (a.contains("spotify")) return "Spotify";
            if (a.contains("music")) return "Music";
            if (a.contains("chrome")) return "Chrome";
            if (a.contains("firefox")) return "Firefox";
            if (a.contains("edge")) return "Edge";
            return app == null || app.isBlank() ? "Your computer" : app.replaceAll("\\.exe$", "");
        }
    }

    private static volatile Track track;
    private static final DynImage ART = new DynImage("nowplaying", true);
    private static volatile boolean hasArt;
    private static volatile String artKey = "";
    private static volatile Images.Pixels pendingArt;
    private static volatile String error;
    private static volatile boolean started;
    private static volatile long seekHoldUntil;
    private static volatile long seekTo = -1;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "phone-now-playing");
        t.setDaemon(true);
        return t;
    });
    private static Backend backend;

    private NowPlaying() {}

    /** the track, or null if nothing's playing (or this computer can't tell us) */
    public static Track track() { return track; }

    /** the album art (null if there's none yet) */
    public static DynImage art() {
        Images.Pixels a = pendingArt;
        if (a != null) {
            // into the texture on the game thread
            pendingArt = null;
            ART.set(a.argb(), a.w(), a.h());
            hasArt = true;
        }
        return track == null || !hasArt ? null : ART;
    }

    private static void artFrom(byte[] bytes) {
        try { pendingArt = Images.pixels(Images.fit(Images.decode(bytes), 300)); }
        catch (Throwable e) { System.err.println("[phone] album art couldn't be read: " + e); }
    }

    public static String error() { return error; }

    /** starts reading (once); called while the Music app or the lock screen is showing */
    public static void wake() {
        if (started) return;
        started = true;
        WORK.submit(NowPlaying::loop);
    }

    public static void toggle() {
        Track t = track;
        if (t != null) track = new Track(t.app, t.title, t.artist, t.album, t.position(), t.durMs, System.currentTimeMillis(), !t.playing, t.canSeek);
        command("toggle");
    }

    public static void next() { command("next"); }

    public static void previous() { command("prev"); }

    public static void seek(long ms) {
        Track t = track;
        if (t == null || !t.canSeek) return;
        track = new Track(t.app, t.title, t.artist, t.album, ms, t.durMs, System.currentTimeMillis(), t.playing, t.canSeek);
        seekHoldUntil = System.currentTimeMillis() + 1500; // don't jump back while the app catches up
        seekTo = ms;
    }

    private static final List<String> queue = new ArrayList<>();

    private static void command(String c) {
        synchronized (queue) { queue.add(c); }
    }

    private static void loop() {
        try {
            backend = Backend.forThisComputer();
        } catch (Throwable e) {
            error = "Can't read music on this computer";
            return;
        }
        if (backend == null) { error = "Can't read music on this computer"; return; }
        long lastPoll = 0;
        while (true) {
            try {
                if (fake) { Thread.sleep(500); continue; }
                List<String> todo;
                synchronized (queue) { todo = new ArrayList<>(queue); queue.clear(); }
                long st = seekTo;
                if (st >= 0) { seekTo = -1; todo.add("seek " + st); }
                for (String c : todo) backend.command(c);
                boolean acted = !todo.isEmpty();
                long now = System.currentTimeMillis();
                if (acted || now - lastPoll > 1000) {
                    if (acted) Thread.sleep(250); // let the app react first
                    Backend.Result r = backend.poll();
                    lastPoll = System.currentTimeMillis();
                    error = null;
                    if (r == null || r.track == null) { track = null; }
                    else {
                        Track t = r.track;
                        if (System.currentTimeMillis() < seekHoldUntil && track != null)
                            t = new Track(t.app, t.title, t.artist, t.album, track.position(), t.durMs, System.currentTimeMillis(), t.playing, t.canSeek);
                        track = t;
                        String key = t.app + "|" + t.title + "|" + t.artist;
                        if (!key.equals(artKey)) {
                            artKey = key;
                            hasArt = false;
                            byte[] a = r.art != null ? r.art : backend.artFor(r);
                            if (a != null) artFrom(a);
                        } else if (r.art != null && !hasArt) artFrom(r.art);
                    }
                }
                Thread.sleep(100);
            } catch (InterruptedException e) {
                return;
            } catch (java.io.IOException e) {
                // the helper program isn't there (playerctl on Linux, say)
                error = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux")
                    ? "Install playerctl to see what's playing" : "Can't read music on this computer";
                track = null;
                try { Thread.sleep(10000); } catch (InterruptedException ie) { return; }
            } catch (Throwable e) {
                error = e.getMessage();
                try { Thread.sleep(3000); } catch (InterruptedException ie) { return; }
            }
        }
    }

    // ------------------------------------------------------------ the computer's side

    private abstract static class Backend {
        static final class Result {
            Track track;
            byte[] art;
            String artUrl;
        }

        abstract Result poll() throws Exception;

        abstract void command(String c) throws Exception;

        byte[] artFor(Result r) {
            if (r.artUrl == null || r.artUrl.isBlank()) return null;
            try {
                if (r.artUrl.startsWith("file://")) return Files.readAllBytes(Path.of(java.net.URI.create(r.artUrl)));
                var client = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(5)).build();
                var req = java.net.http.HttpRequest.newBuilder(java.net.URI.create(r.artUrl)).timeout(java.time.Duration.ofSeconds(8)).build();
                var res = client.send(req, java.net.http.HttpResponse.BodyHandlers.ofByteArray());
                return res.statusCode() == 200 && res.body().length < 4_000_000 ? res.body() : null;
            } catch (Exception e) {
                return null;
            }
        }

        static Backend forThisComputer() throws Exception {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (os.contains("win")) return new Windows();
            if (os.contains("mac")) return new Mac();
            return new Linux();
        }

        static String run(long timeoutMs, String... cmd) throws Exception {
            Process p = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            // the answer is short: wait for it to finish (or give up), then read it
            if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) { p.destroyForcibly(); return null; }
            byte[] out = p.getInputStream().readAllBytes();
            return p.exitValue() == 0 ? new String(out, StandardCharsets.UTF_8).trim() : null;
        }
    }

    /** Windows: a PowerShell helper that stays open, talking to Windows' media controls */
    private static final class Windows extends Backend {
        private Process proc;
        private boolean loggedArt;
        private Writer in;
        private BufferedReader out;

        private void ensure() throws Exception {
            if (proc != null && proc.isAlive()) return;
            Path script = Json.dir("cache").resolve("nowplaying.ps1");
            try (var s = NowPlaying.class.getResourceAsStream("/assets/phone/nowplaying.ps1")) {
                if (s == null) throw new IllegalStateException("missing script");
                Files.write(script, s.readAllBytes());
            }
            proc = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-File", script.toString())
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            in = new OutputStreamWriter(proc.getOutputStream(), StandardCharsets.UTF_8);
            out = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8));
        }

        private String ask(String c) throws Exception {
            ensure();
            in.write(c + "\n");
            in.flush();
            String line = out.readLine();
            if (line == null) { proc.destroy(); proc = null; throw new IllegalStateException("helper stopped"); }
            // skip anything that isn't our JSON (PowerShell can print warnings)
            while (line != null && !line.startsWith("{")) line = out.readLine();
            return line;
        }

        @Override
        Result poll() throws Exception {
            String line = ask("poll");
            if (line == null) return null;
            JsonObject o = JsonParser.parseString(line).getAsJsonObject();
            if (o.has("err")) throw new IllegalStateException(o.get("err").getAsString());
            if (o.has("none") || !o.has("title") || o.get("title").getAsString().isBlank()) return null;
            Result r = new Result();
            long now = System.currentTimeMillis();
            boolean playing = o.get("playing").getAsBoolean();
            long pos = o.get("pos").getAsLong();
            // the position was last updated at "upd": catch it up to now (both on the same clock)
            if (playing && o.has("upd") && o.get("upd").getAsLong() > 0) {
                long ahead = o.get("now").getAsLong() - o.get("upd").getAsLong();
                if (ahead > 0 && ahead < 6 * 3600_000L) pos += ahead;
            }
            r.track = new Track(s(o, "app"), s(o, "title"), s(o, "artist"), s(o, "album"), pos, o.get("dur").getAsLong(), now, playing,
                o.has("seek") && o.get("seek").getAsBoolean());
            if (o.has("art") && !o.get("art").isJsonNull()) r.art = Base64.getDecoder().decode(o.get("art").getAsString());
            if (o.has("artErr") && !loggedArt) { loggedArt = true; System.err.println("[phone] album art: " + o.get("artErr").getAsString()); }
            return r;
        }

        @Override
        void command(String c) throws Exception { ask(c); }
    }

    /** a Mac: Spotify (or Apple Music) through AppleScript */
    private static final class Mac extends Backend {
        private String app = "Spotify";

        private static boolean running(String app) throws Exception {
            String r = run(3000, "osascript", "-e", "application \"" + app + "\" is running");
            return "true".equals(r);
        }

        @Override
        Result poll() throws Exception {
            app = running("Spotify") ? "Spotify" : running("Music") ? "Music" : null;
            if (app == null) return null;
            boolean spotify = app.equals("Spotify");
            String script = "tell application \"" + app + "\"\n"
                + "if player state is stopped then return \"\"\n"
                + "set t to current track\n"
                + "set d to duration of t\n"
                + "return (name of t) & \"\\t\" & (artist of t) & \"\\t\" & (album of t) & \"\\t\" & d & \"\\t\" & (player position) & \"\\t\" & (player state as string)"
                + (spotify ? " & \"\\t\" & (artwork url of t)" : "") + "\n"
                + "end tell";
            String r = run(4000, "osascript", "-e", script);
            if (r == null || r.isBlank()) return null;
            String[] p = r.split("\t", -1);
            if (p.length < 6) return null;
            double dur = num(p[3]);
            long durMs = spotify ? (long) dur : (long) (dur * 1000); // Spotify gives ms, Music gives seconds
            Result res = new Result();
            res.track = new Track(app, p[0], p[1], p[2], (long) (num(p[4]) * 1000), durMs, System.currentTimeMillis(),
                p[5].equalsIgnoreCase("playing"), true);
            if (p.length > 6) res.artUrl = p[6];
            return res;
        }

        @Override
        void command(String c) throws Exception {
            String what = switch (c.split(" ")[0]) {
                case "toggle" -> "playpause";
                case "next" -> "next track";
                case "prev" -> "previous track";
                case "seek" -> "set player position to " + (Long.parseLong(c.split(" ")[1]) / 1000.0);
                default -> null;
            };
            if (what != null) run(3000, "osascript", "-e", "tell application \"" + app + "\" to " + what);
        }
    }

    /** Linux: any MPRIS player through playerctl (Spotify first) */
    private static final class Linux extends Backend {
        private static final String[] PLAYERS = {"-p", "spotify,%any"};

        @Override
        Result poll() throws Exception {
            String r = run(3000, "playerctl", PLAYERS[0], PLAYERS[1], "metadata", "--format",
                "{{playerName}}\t{{title}}\t{{artist}}\t{{album}}\t{{mpris:length}}\t{{position}}\t{{status}}\t{{mpris:artUrl}}");
            if (r == null || r.isBlank()) return null;
            String[] p = r.split("\t", -1);
            if (p.length < 7 || p[1].isBlank()) return null;
            Result res = new Result();
            res.track = new Track(p[0], p[1], p[2], p[3], (long) (num(p[5]) / 1000), (long) (num(p[4]) / 1000), System.currentTimeMillis(),
                p[6].equalsIgnoreCase("Playing"), true);
            if (p.length > 7) res.artUrl = p[7];
            return res;
        }

        @Override
        void command(String c) throws Exception {
            String[] p = c.split(" ");
            switch (p[0]) {
                case "toggle" -> run(3000, "playerctl", PLAYERS[0], PLAYERS[1], "play-pause");
                case "next" -> run(3000, "playerctl", PLAYERS[0], PLAYERS[1], "next");
                case "prev" -> run(3000, "playerctl", PLAYERS[0], PLAYERS[1], "previous");
                case "seek" -> run(3000, "playerctl", PLAYERS[0], PLAYERS[1], "position", String.valueOf(Long.parseLong(p[1]) / 1000.0));
                default -> { }
            }
        }
    }

    /** test hook: pretend Spotify is playing something */
    private static volatile boolean fake;

    public static void testFake() {
        fake = true;
        started = true;
        track = new Track("Spotify.exe", "Blinding Lights", "The Weeknd", "After Hours", 83_000, 200_000, System.currentTimeMillis(), true, true);
        var img = new java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var gr = img.createGraphics();
        gr.setPaint(new java.awt.GradientPaint(0, 0, new java.awt.Color(0xE0245E), 64, 64, new java.awt.Color(0x1A1A40)));
        gr.fillRect(0, 0, 64, 64);
        gr.dispose();
        pendingArt = Images.pixels(img);
    }

    private static String s(JsonObject o, String k) { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : ""; }

    private static double num(String s) {
        try { return Double.parseDouble(s.trim().replace(',', '.')); } catch (Exception e) { return 0; }
    }
}
