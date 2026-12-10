package dev.phonemod.phone.ui;

import dev.phonemod.phone.Ids;
import dev.phonemod.phone.apps.ClockApp;
import dev.phonemod.phone.apps.MusicApp;
import dev.phonemod.phone.apps.WeatherApp;
import dev.phonemod.phone.data.Battery;
import dev.phonemod.phone.media.DynImage;
import dev.phonemod.phone.media.Images;
import dev.phonemod.phone.media.MusicPlayer;
import dev.phonemod.phone.media.Photos;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;

/**
 * Widgets for the home screen (small 2x2 and medium 4x2 cards) and the lock screen (small round ones
 * under the clock), drawn from the phone's own data: clock, weather, music, photos, battery, calendar.
 */
public final class Widgets {
    /** home screen widget types, in the order the gallery shows them */
    public static final String[] HOME = {"clock", "weather", "music", "photos", "battery", "calendar"};
    public static final String[] HOME_NAMES = {"Clock", "Weather", "Music", "Photos", "Batteries", "Calendar"};
    /** lock screen widget types */
    public static final String[] LOCK = {"weather", "battery", "alarm", "date", "music"};
    public static final String[] LOCK_NAMES = {"Weather", "Battery", "Next Alarm", "Date", "Now Playing"};

    private Widgets() {}

    public static String name(String type) {
        for (int i = 0; i < HOME.length; i++) if (HOME[i].equals(type)) return HOME_NAMES[i];
        for (int i = 0; i < LOCK.length; i++) if (LOCK[i].equals(type)) return LOCK_NAMES[i];
        return type;
    }

    /** the app a widget opens when tapped */
    public static String app(String type) {
        return switch (type) {
            case "clock", "alarm" -> "clock";
            case "weather" -> "weather";
            case "music" -> "music";
            case "photos" -> "photos";
            case "battery" -> "settings";
            default -> "clock";
        };
    }

    // ------------------------------------------------------------ home screen

    /** a home screen widget filling (x, y, w, h); medium = the wide one */
    public static void home(G g, String type, int x, int y, int w, int h, boolean medium) {
        switch (type) {
            case "clock" -> clock(g, x, y, w, h, medium);
            case "weather" -> weather(g, x, y, w, h, medium);
            case "music" -> music(g, x, y, w, h, medium);
            case "photos" -> photos(g, x, y, w, h, medium);
            case "battery" -> battery(g, x, y, w, h, medium);
            default -> calendar(g, x, y, w, h, medium);
        }
    }

    private static final int R = 14;

    private static void clock(G g, int x, int y, int w, int h, boolean medium) {
        boolean dark = Theme.dark();
        g.round(x, y, w, h, R, dark ? 0xFF1C1C1E : 0xFFFFFFFF);
        LocalTime t = LocalTime.now();
        double sec = t.getSecond() + t.getNano() / 1e9;
        int size = Math.min(h, medium ? h : w) - 12;
        int cx = medium ? x + 6 + size / 2 : x + w / 2, cy = y + h / 2;
        analog(g, cx, cy, size / 2, t.getHour(), t.getMinute(), sec, dark);
        if (medium) {
            int tx = x + size + 18;
            g.text(LocalDate.now().getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.getDefault()).toUpperCase(), tx, y + 12, 0xFFFF3B30, 0.5f);
            g.text(PhoneRenderer.time(), tx, y + 20, dark ? 0xFFFFFFFF : 0xFF000000, 1.6f);
            String al = ClockApp.nextAlarm();
            g.text(al == null ? "No alarms" : "Alarm " + al, tx, y + h - 18, Theme.sub(), 0.55f);
        }
    }

    /** an analog clock face: ticks, hour and minute hands, a smooth red second hand */
    public static void analog(G g, int cx, int cy, int r, int hour, int minute, double sec, boolean dark) {
        int fg = dark ? 0xFFFFFFFF : 0xFF000000;
        for (int i = 0; i < 12; i++) {
            boolean major = i % 3 == 0;
            hand(g, cx, cy, i * 30, r - (major ? 5 : 4), r - 1, major ? 1.4f : 0.8f, (fg & 0xFFFFFF) | (major ? 0xFF000000 : 0x99000000));
        }
        if (r > 22) for (int i = 1; i <= 12; i++) {
            double a = Math.toRadians(i * 30);
            g.center(String.valueOf(i), (float) (cx + Math.sin(a) * (r - 10)), (float) (cy - Math.cos(a) * (r - 10)) - 2.6f, fg, 0.45f);
        }
        float mAng = (float) ((minute + sec / 60) * 6);
        float hAng = (float) (((hour % 12) + minute / 60.0) * 30);
        hand(g, cx, cy, hAng, -2, r * 0.5f, 2.2f, fg);
        hand(g, cx, cy, mAng, -2, r * 0.78f, 1.6f, fg);
        hand(g, cx, cy, (float) (sec * 6), -5, r * 0.86f, 0.7f, 0xFFFF9500);
        g.circle(cx, cy, 2, 0xFFFF9500);
        g.circle(cx, cy, 1, dark ? 0xFF1C1C1E : 0xFFFFFFFF);
    }

    /** a line from the middle outward at an angle (degrees, clockwise from 12), from r0 to r1 */
    private static void hand(G g, int cx, int cy, float deg, float r0, float r1, float width, int c) {
        var pose = g.g.pose();
        pose.pushMatrix();
        pose.translate(cx, cy);
        pose.rotate((float) Math.toRadians(deg));
        pose.scale(width / 10f, 1f);
        g.fill(-5, Math.round(-r1), 10, Math.max(1, Math.round(r1 - r0)), c);
        pose.popMatrix();
    }

    private static void gradient(G g, int x, int y, int w, int h, int top, int bottom) {
        g.round(x, y, w, h, R, bottom);
        // the top half fades from the top colour into the bottom one
        int steps = 12;
        for (int i = 0; i < steps; i++) {
            float f = i / (float) steps;
            int c = mix(top, bottom, f);
            int yy = y + Math.round(h * 0.7f * f);
            int hh = Math.round(h * 0.7f / steps) + 1;
            if (i == 0) g.round(x, yy, w, Math.max(hh, R * 2), R, c);
            else g.fill(x, yy + R, w, hh, c);
        }
        g.fill(x, y + R, w, Math.max(0, Math.round(h * 0.06f)), top);
    }

    static int mix(int a, int b, float t) {
        int ar = a >> 16 & 255, ag = a >> 8 & 255, ab = a & 255, br = b >> 16 & 255, bg = b >> 8 & 255, bb = b & 255;
        return 0xFF000000 | Math.round(ar + (br - ar) * t) << 16 | Math.round(ag + (bg - ag) * t) << 8 | Math.round(ab + (bb - ab) * t);
    }

    private static void weather(G g, int x, int y, int w, int h, boolean medium) {
        WeatherApp.Now n = WeatherApp.now();
        boolean day = n.hour() >= 6 && n.hour() < 18.5;
        int top = n.rain() || n.snow() ? 0xFF56677A : day ? 0xFF2F80ED : 0xFF16213E;
        int bot = n.rain() || n.snow() ? 0xFF7D8DA0 : day ? 0xFF6BB3F7 : 0xFF2E3A66;
        gradient(g, x, y, w, h, top, bot);
        g.text(g.ellipsize(n.place(), (medium ? w / 2 : w) - 14, 0.6f), x + 9, y + 8, 0xFFFFFFFF, 0.6f);
        g.text(n.temp() + "°", x + 8, y + 16, 0xFFFFFFFF, 2.2f);
        WeatherApp.weatherIcon(g, x + 14, y + h - 22, n, n.hour());
        g.text(n.cond(), x + 9, y + h - 15, 0xFFFFFFFF, 0.5f);
        g.text("H:" + (n.temp() + 6) + "° L:" + (n.temp() - 9) + "°", x + 9, y + h - 9, 0xDDFFFFFF, 0.48f);
        if (medium) {
            // the next few hours
            int cols = 5, cw = (w / 2 - 6) / cols;
            for (int i = 0; i < cols; i++) {
                int cx = x + w / 2 + cw * i + cw / 2;
                double hr = (n.hour() + i + 1) % 24;
                int hh = (int) hr;
                String label = (hh % 12 == 0 ? 12 : hh % 12) + (hh < 12 ? "AM" : "PM");
                g.center(label, cx, y + 24, 0xDDFFFFFF, 0.42f);
                WeatherApp.weatherIcon(g, cx, y + 38, n, hr);
                int temp = n.temp() + (int) Math.round(4 * Math.sin((hr - 9) / 24 * Math.PI * 2));
                g.center(temp + "°", cx, y + 48, 0xFFFFFFFF, 0.5f);
            }
        }
    }

    private static void music(G g, int x, int y, int w, int h, boolean medium) {
        // a disc on the phone, or what's playing on your computer (Spotify)
        boolean live = dev.phonemod.phone.media.Playing.active();
        MusicPlayer.Song s = MusicPlayer.current();
        if (!live && !MusicPlayer.owned().isEmpty()) s = MusicPlayer.owned().get(0);
        int bg = s != null ? mix(s.color() | 0xFF000000, 0xFF000000, 0.45f) : live ? 0xFF1E2A22 : 0xFF2C2C2E;
        g.round(x, y, w, h, R, bg);
        if (!live && s == null) {
            g.center("No music yet", x + w / 2f, y + h / 2f - 3, 0xAAFFFFFF, 0.55f);
            return;
        }
        int art = medium ? h - 16 : Math.min(w, h) / 2;
        if (live) dev.phonemod.phone.media.Playing.art(g, x + 8, y + 8, art);
        else MusicApp.art(g, s, x + 8, y + 8, art);
        String title = live ? dev.phonemod.phone.media.Playing.title() : s.title();
        String artist = live ? dev.phonemod.phone.media.Playing.artist() : s.artist();
        boolean playing = live && dev.phonemod.phone.media.Playing.playing();
        int tx = medium ? x + art + 16 : x + 9, ty = medium ? y + 10 : y + art + 13;
        int tw = medium ? w - art - 24 : w - 16;
        g.text(g.ellipsize(title, tw, 0.6f), tx, ty, 0xFFFFFFFF, 0.6f);
        g.text(g.ellipsize(artist, tw, 0.5f), tx, ty + 9, 0xAAFFFFFF, 0.5f);
        if (!medium) {
            if (playing) MusicApp.bars(g, x + w - 16, y + 12, 0xFFFFFFFF);
        } else {
            float f = live ? dev.phonemod.phone.media.Playing.progress() : 0;
            g.round(tx, y + h - 26, tw, 2, 1, 0x44FFFFFF);
            g.round(tx, y + h - 26, Math.max(2, Math.round(tw * f)), 2, 1, 0xDDFFFFFF);
            int cy = y + h - 13;
            MusicApp.prevIcon(g, tx + tw / 2 - 22, cy, 3, 0xFFFFFFFF);
            MusicApp.playIcon(g, tx + tw / 2, cy, 4, 0xFFFFFFFF, !playing);
            MusicApp.nextIcon(g, tx + tw / 2 + 22, cy, 3, 0xFFFFFFFF);
        }
    }

    /** the music widget's buttons: which one (if any) is at (mx, my) — -1 prev, 0 play, 1 next */
    public static Integer musicButton(int x, int y, int w, int h, double mx, double my) {
        int art = h - 16, tx = x + art + 16, tw = w - art - 24, cy = y + h - 13;
        if (my < cy - 8 || my > cy + 8) return null;
        if (Math.abs(mx - (tx + tw / 2 - 22)) < 9) return -1;
        if (Math.abs(mx - (tx + tw / 2)) < 9) return 0;
        if (Math.abs(mx - (tx + tw / 2 + 22)) < 9) return 1;
        return null;
    }

    private static void photos(G g, int x, int y, int w, int h, boolean medium) {
        List<Path> ph = Photos.images();
        if (ph.isEmpty()) {
            gradient(g, x, y, w, h, 0xFFFF9500, 0xFFFF2D55);
            g.center("No photos yet", x + w / 2f, y + h / 2f - 3, 0xFFFFFFFF, 0.55f);
            return;
        }
        // a slow slideshow: a new photo every 8 seconds, crossfading
        long now = System.currentTimeMillis();
        int i = (int) ((now / 8000) % ph.size());
        float fade = Math.min(1f, (now % 8000) / 700f);
        DynImage prev = Images.file(ph.get((i + ph.size() - 1) % ph.size()), 320);
        DynImage cur = Images.file(ph.get(i), 320);
        g.round(x, y, w, h, R, 0xFF2C2C2E);
        if (prev != null && fade < 1f) g.roundCover(prev.id, x, y, w, h, prev.width(), prev.height(), R, 0xFFFFFFFF);
        if (cur != null) g.roundCover(cur.id, x, y, w, h, cur.width(), cur.height(), R, ((int) (fade * 255) << 24) | 0xFFFFFF);
        for (int k = 0; k < 5; k++) g.fill(x + R / 2, y + h - 24 + k * 4, w - R, 4, (k * 16) << 24);
        String date = LocalDate.now().getMonth().getDisplayName(TextStyle.SHORT, Locale.getDefault()).toUpperCase() + " " + LocalDate.now().getDayOfMonth();
        g.text("FOR YOU", x + 8, y + h - 18, 0xDDFFFFFF, 0.42f);
        g.text(date, x + 8, y + h - 12, 0xFFFFFFFF, 0.6f);
    }

    private static void battery(G g, int x, int y, int w, int h, boolean medium) {
        boolean dark = Theme.dark();
        g.round(x, y, w, h, R, dark ? 0xFF1C1C1E : 0xFFFFFFFF);
        int lvl = Battery.level();
        int col = Battery.color();
        int fg = dark ? 0xFFFFFFFF : 0xFF000000;
        if (!medium) {
            ring(g, x + w / 2, y + h / 2 - 6, Math.min(w, h) / 2 - 14, lvl / 100f, col, dark ? 0xFF3A3A3C : 0xFFE5E5EA);
            phoneGlyph(g, x + w / 2, y + h / 2 - 6, fg);
            g.center(lvl + "%", x + w / 2f, y + h - 16, fg, 0.9f);
        } else {
            phoneGlyph(g, x + 18, y + h / 2, fg);
            g.text("Phone", x + 30, y + h / 2f - 10, Theme.sub(), 0.55f);
            g.text(lvl + "%", x + 30, y + h / 2f - 2, fg, 1.1f);
            int bx = x + w / 2 - 4, bw = w / 2 - 6;
            g.round(bx, y + h / 2 - 3, bw, 6, 3, dark ? 0xFF3A3A3C : 0xFFE5E5EA);
            g.round(bx, y + h / 2 - 3, Math.max(6, Math.round(bw * lvl / 100f)), 6, 3, col);
            g.text(Battery.charging() ? "Charging" : Settings().lowPower ? "Low Power Mode" : "Not Charging", bx, y + h / 2f + 7, Theme.sub(), 0.45f);
        }
        if (Battery.charging()) bolt(g, medium ? x + w - 14 : x + w - 12, y + 12, col);
    }

    private static dev.phonemod.phone.data.Settings Settings() { return dev.phonemod.phone.data.Settings.get(); }

    private static void phoneGlyph(G g, int cx, int cy, int c) {
        g.round(cx - 4, cy - 7, 8, 14, 2, c);
        g.round(cx - 3, cy - 6, 6, 12, 1, Theme.dark() ? 0xFF1C1C1E : 0xFFFFFFFF);
    }

    private static void bolt(G g, int cx, int cy, int c) {
        g.fill(cx, cy - 4, 2, 4, c);
        g.fill(cx - 1, cy - 1, 4, 1, c);
        g.fill(cx - 1, cy, 2, 4, c);
    }

    /** a progress ring made of short dashes around a circle */
    public static void ring(G g, int cx, int cy, int r, float f, int on, int off) {
        int n = Math.max(24, r * 3);
        for (int i = 0; i < n; i++) {
            float t = i / (float) n;
            double a = t * Math.PI * 2;
            int c = t < f ? on : off;
            hand(g, cx, cy, (float) Math.toDegrees(a), r - 2.4f, r, 2.2f, c);
        }
    }

    private static void calendar(G g, int x, int y, int w, int h, boolean medium) {
        boolean dark = Theme.dark();
        g.round(x, y, w, h, R, dark ? 0xFF1C1C1E : 0xFFFFFFFF);
        LocalDate d = LocalDate.now();
        int fg = dark ? 0xFFFFFFFF : 0xFF000000;
        g.text(d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.getDefault()).toUpperCase(), x + 9, y + 9, 0xFFFF3B30, 0.5f);
        g.text(String.valueOf(d.getDayOfMonth()), x + 8, y + 16, fg, 2.6f);
        String al = ClockApp.nextAlarm();
        if (!medium) {
            g.text(al == null ? "No events today" : "Alarm " + al, x + 9, y + h - 14, Theme.sub(), 0.48f);
        } else {
            // the month, with today circled
            int gx = x + w / 2 - 4, cw = (w / 2 - 4) / 7;
            String[] wd = {"M", "T", "W", "T", "F", "S", "S"};
            for (int i = 0; i < 7; i++) g.center(wd[i], gx + cw * i + cw / 2f, y + 8, Theme.sub(), 0.4f);
            LocalDate first = d.withDayOfMonth(1);
            int off = first.getDayOfWeek().getValue() - 1;
            for (int day = 1; day <= d.lengthOfMonth(); day++) {
                int idx = off + day - 1, col = idx % 7, row = idx / 7;
                float cx = gx + cw * col + cw / 2f, cy = y + 17 + row * 7.5f;
                if (day == d.getDayOfMonth()) g.circle(Math.round(cx), Math.round(cy + 2), 4, 0xFFFF3B30);
                g.center(String.valueOf(day), cx, cy, day == d.getDayOfMonth() ? 0xFFFFFFFF : fg, 0.38f);
            }
            g.text(al == null ? "No events today" : "Alarm " + al, x + 9, y + h - 12, Theme.sub(), 0.48f);
        }
    }

    // ------------------------------------------------------------ lock screen

    /** a small round lock screen widget (radius r), in the clock's colour */
    public static void lock(G g, String type, int cx, int cy, int r, int color) {
        int c = color | 0xFF000000;
        int faint = (c & 0xFFFFFF) | 0x44000000;
        g.circle(cx, cy, r, 0x33FFFFFF);
        switch (type) {
            case "battery" -> {
                ring(g, cx, cy, r - 3, Battery.level() / 100f, c, faint);
                g.center(Battery.level() + "", cx, cy - 3.5f, c, 0.7f);
                if (Battery.charging()) bolt(g, cx, cy + 8, c);
            }
            case "weather" -> {
                WeatherApp.Now n = WeatherApp.now();
                g.center(n.temp() + "°", cx + 1, cy - 1, c, 0.8f);
                g.center(shortCond(n), cx, cy - 10, c, 0.36f);
            }
            case "alarm" -> {
                String al = ClockApp.nextAlarm();
                g.image(Ids.of("textures/ui/bell.png"), cx - 4, cy - 11, 8, 8, 64, 64, c);
                g.center(al == null ? "Off" : al.replace(" AM", "").replace(" PM", ""), cx, cy - 1, c, 0.55f);
                if (al != null) g.center(al.endsWith("AM") ? "AM" : al.endsWith("PM") ? "PM" : "", cx, cy + 6, c, 0.38f);
            }
            case "date" -> {
                LocalDate d = LocalDate.now();
                g.center(d.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.getDefault()).toUpperCase(), cx, cy - 9, c, 0.42f);
                g.center(String.valueOf(d.getDayOfMonth()), cx, cy - 3, c, 1.0f);
            }
            default -> {
                if (dev.phonemod.phone.media.Playing.playing()) {
                    // little bouncing bars
                    long t = System.currentTimeMillis();
                    for (int i = 0; i < 4; i++) {
                        int bh = 3 + (int) (5 * (0.5 + 0.5 * Math.sin(t / 140.0 + i * 1.7)));
                        g.round(cx - 7 + i * 4, cy + 4 - bh, 2, bh, 1, c);
                    }
                } else MusicApp.playIcon(g, cx + 1, cy, 5, c, true);
            }
        }
    }

    private static String shortCond(WeatherApp.Now n) {
        if (n.thunder()) return "STORM";
        if (n.snow()) return "SNOW";
        if (n.rain()) return "RAIN";
        boolean day = n.hour() >= 6 && n.hour() < 18.5;
        return day ? "SUNNY" : "CLEAR";
    }
}
