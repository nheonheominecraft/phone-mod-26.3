package dev.phonemod.phone.apps;

import dev.phonemod.phone.Ids;
import dev.phonemod.phone.PhoneMod;
import dev.phonemod.phone.api.App;
import dev.phonemod.phone.data.Settings;
import dev.phonemod.phone.media.DynImage;
import dev.phonemod.phone.media.Images;
import dev.phonemod.phone.media.Photos;
import dev.phonemod.phone.net.RelayClient;
import dev.phonemod.phone.ui.G;
import dev.phonemod.phone.ui.TextField;
import dev.phonemod.phone.ui.Theme;
import dev.phonemod.phone.ui.Wallpapers;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class SettingsApp extends BaseApp {
    private enum Page { MAIN, RELAY, WALLPAPER, CASE, RINGTONE }

    public static final int[] CASE_COLORS = {
        0xFFD8202A, 0xFF1C1C1E, 0xFFF2F2F2, 0xFF2F5BD3, 0xFF7B3FE4, 0xFF2EA44F,
        0xFFFF7EB6, 0xFFFF9500, 0xFFFFD60A, 0xFF5AC8FA, 0xFF8E5B3B, 0xFF4B0F12
    };

    private Page page = Page.MAIN;
    private final TextField relayField = new TextField("play.example.net:25590");
    private boolean lockTarget;

    public SettingsApp() { super("settings", "Settings"); }

    @Override public boolean typing() { return relayField.focused; }

    @Override
    protected int pageDepth() { return page == Page.MAIN ? 0 : 1; }

    @Override
    protected Object pageKey() { return page; }

    @Override
    public boolean back() {
        relayField.focused = false;
        dev.phonemod.phone.Sounds.stop(preview);
        preview = null;
        if (page != Page.MAIN) { page = Page.MAIN; scroll = scrollTarget = 0; return true; }
        return false;
    }

    @Override
    protected void press(double x, double y) { if (page == Page.RELAY) relayField.click(x, y); }

    @Override public boolean keyPressed(int key, int mods) { return relayField.key(key, mods); }
    @Override public boolean charTyped(char c) { return relayField.chr(c); }

    @Override
    protected void draw(G g, int mx, int my, float pt) {
        g.fill(0, 0, G.W, G.H, Theme.bg2());
        switch (page) {
            case MAIN -> drawMain(g);
            case RELAY -> drawRelay(g);
            case WALLPAPER -> drawWallpaper(g);
            case CASE -> drawCase(g);
            case RINGTONE -> drawRingtone(g);
        }
    }

    // ---------- main list ----------

    private int y;

    private void group(G g, int rows) {
        g.round(10, y, G.W - 20, rows * 22, 8, Theme.card());
    }

    private void row(G g, int i, int rows, String icon, int iconBg, String label, String value, Runnable r) {
        int ry = y + i * 22;
        g.round(16, ry + 4, 14, 14, 3, iconBg);
        if (icon != null) g.image(Ids.of("textures/ui/" + icon + ".png"), 18, ry + 6, 10, 10, 64, 64);
        g.text(label, 36, ry + 7, Theme.text(), 0.7f);
        if (value != null) g.right(g.ellipsize(value, 60, 0.6f) + "  >", G.W - 16, ry + 8, Theme.sub(), 0.6f);
        if (i < rows - 1) g.hline(36, ry + 21, G.W - 46, Theme.line());
        if (r != null) hit(10, Math.max(ry, viewTop), G.W - 20, 22, r);
    }

    private final java.util.Map<String, Float> knobs = new java.util.HashMap<>();

    private void toggleRow(G g, int i, int rows, String icon, int iconBg, String label, Supplier<Boolean> get, Consumer<Boolean> set) {
        row(g, i, rows, icon, iconBg, label, null, () -> {
            set.accept(!get.get());
            Settings.get().save();
            dev.phonemod.phone.Sounds.play(dev.phonemod.phone.Sounds.TOGGLE);
        });
        int ry = y + i * 22;
        boolean on = get.get();
        // the knob slides and the track fades between grey and green
        float a = knobs.getOrDefault(label, on ? 1f : 0f);
        a += ((on ? 1f : 0f) - a) * 0.3f;
        if (Math.abs((on ? 1f : 0f) - a) < 0.01f) a = on ? 1f : 0f;
        knobs.put(label, a);
        g.round(G.W - 40, ry + 5, 24, 13, 7, Theme.line());
        if (a > 0) g.round(G.W - 40, ry + 5, 24, 13, 7, ((int) (a * 255) << 24) | (Theme.GREEN & 0xFFFFFF));
        g.circle(Math.round(G.W - 34 + 12 * a), ry + 11, 5, 0xFFFFFFFF);
    }

    private void stepRow(G g, int i, int rows, String icon, int iconBg, String label, String value, Runnable minus, Runnable plus) {
        row(g, i, rows, icon, iconBg, label, null, null);
        int ry = y + i * 22;
        g.round(G.W - 70, ry + 4, 14, 14, 4, Theme.field());
        g.center("-", G.W - 63, ry + 7, Theme.BLUE, 0.8f);
        g.center(value, G.W - 43, ry + 8, Theme.sub(), 0.6f);
        g.round(G.W - 30, ry + 4, 14, 14, 4, Theme.field());
        g.center("+", G.W - 23, ry + 7, Theme.BLUE, 0.8f);
        hit(G.W - 72, Math.max(ry, viewTop), 18, 22, () -> { minus.run(); Settings.get().save(); });
        hit(G.W - 32, Math.max(ry, viewTop), 18, 22, () -> { plus.run(); Settings.get().save(); });
    }

    private void drawMain(G g) {
        Settings s = Settings.get();
        viewTop = App.STATUS + 30;
        viewBottom = G.H - 6;
        y = viewTop + 6 - (int) scroll;
        g.clip(0, viewTop, G.W, viewBottom - viewTop);

        // profile card
        var user = net.minecraft.client.Minecraft.getInstance().getUser();
        g.round(10, y, G.W - 20, 38, 8, Theme.card());
        g.face(user.getProfileId(), user.getName(), 16, y + 5, 28);
        g.text(user.getName(), 50, y + 9, Theme.text(), 0.85f);
        RelayClient rc = RelayClient.get();
        g.text(g.ellipsize(rc.stateText(), G.W - 70, 0.55f), 50, y + 21, rc.connected() ? Theme.GREEN : Theme.RED, 0.55f);
        y += 46;

        group(g, 2);
        row(g, 0, 2, "wifi", Theme.BLUE, "Relay Server", s.relay.isEmpty() ? "Not set" : s.relay, () -> {
            page = Page.RELAY; relayField.text = Settings.get().relay; relayField.focused = true;
        });
        toggleRow(g, 1, 2, "globe", 0xFF34C759, "Share my server", () -> s.shareServer, v -> s.shareServer = v);
        y += 2 * 22 + 10;

        group(g, 4);
        row(g, 0, 4, "wallpaper", 0xFF32ADE6, "Wallpaper", null, () -> { page = Page.WALLPAPER; lockTarget = false; scroll = scrollTarget = 0; });
        row(g, 1, 4, "case", PhoneModCase(s), "Phone Case", null, () -> { page = Page.CASE; scroll = scrollTarget = 0; });
        toggleRow(g, 2, 4, "moon", 0xFF5856D6, "Dark Mode", () -> s.darkMode, v -> s.darkMode = v);
        toggleRow(g, 3, 4, "clock", 0xFF8E8E93, "24-Hour Time", () -> s.use24h, v -> s.use24h = v);
        y += 4 * 22 + 10;

        group(g, 3);
        toggleRow(g, 0, 3, "lock", 0xFF8E8E93, "Lock Screen", () -> s.lockScreen, v -> s.lockScreen = v);
        toggleRow(g, 1, 3, "hand", 0xFFFF9500, "Hold in right hand", () -> s.rightHand, v -> s.rightHand = v);
        stepRow(g, 2, 3, "size", 0xFFFF9500, "Size", Math.round(s.heldSize * 100) + "%",
            () -> s.heldSize = Math.max(0.6f, s.heldSize - 0.1f), () -> s.heldSize = Math.min(1.6f, s.heldSize + 0.1f));
        y += 3 * 22 + 10;

        group(g, 9);
        toggleRow(g, 0, 9, "bell", Theme.RED, "Notify when put away", () -> s.notifyWhenAway, v -> s.notifyWhenAway = v);
        toggleRow(g, 1, 9, "sound", 0xFFFF2D55, "Sounds", () -> s.sounds, v -> s.sounds = v);
        toggleRow(g, 3, 9, "sound", 0xFF8E8E93, "Keyboard Clicks", () -> s.keyClicks, v -> s.keyClicks = v);
        row(g, 4, 9, "bell", 0xFFFF2D55, "Ringtone", dev.phonemod.phone.Sounds.ringtoneName(s.ringtone), () -> { page = Page.RINGTONE; scroll = scrollTarget = 0; });
        row(g, 5, 9, "moon", 0xFF5E5CE6, "Do Not Disturb", switch (s.dnd) { case 1 -> "Muffled"; case 2 -> "Silent"; default -> "Off"; }, () -> {
            s.dnd = (s.dnd + 1) % 3; Settings.get().save(); dev.phonemod.phone.Sounds.play(dev.phonemod.phone.Sounds.TOGGLE);
        });
        toggleRow(g, 6, 9, "size", 0xFF34C759, "Performance Mode", () -> s.performance, v -> s.performance = v);
        toggleRow(g, 7, 9, "bell", 0xFFFF9500, "Put Away When Hit", () -> s.putAwayWhenHit, v -> s.putAwayWhenHit = v);
        stepRow(g, 2, 9, "speaker", 0xFF34C759, "Call Volume", Math.round(s.callVolume * 100) + "%",
            () -> s.callVolume = Math.max(0.2f, s.callVolume - 0.1f), () -> s.callVolume = Math.min(3f, s.callVolume + 0.1f));
        row(g, 8, 9, "camera", 0xFF8E8E93, "Camera Quality", s.performance ? "Low" : new String[]{"Low", "Medium", "High"}[s.camQ()], () -> {
            s.cameraQuality = (s.camQ() + 2) % 3; Settings.get().save(); dev.phonemod.phone.Sounds.play(dev.phonemod.phone.Sounds.TOGGLE);
        });
        y += 9 * 22 + 4;
        g.text("Performance Mode keeps the phone smooth on slower computers:", 16, y, Theme.sub(), 0.5f);
        g.text("lighter screen, camera and video updates.", 16, y + 8, Theme.sub(), 0.5f);
        y += 22;

        g.text("Take out / put away: " + PhoneMod.PHONE_KEY.getTranslatedKeyMessage().getString(), 16, y, Theme.sub(), 0.55f);
        g.text("Use phone (cursor): " + PhoneMod.USE_KEY.getTranslatedKeyMessage().getString(), 16, y + 9, Theme.sub(), 0.55f);
        g.text("Mouse without raising: " + PhoneMod.CURSOR_KEY.getTranslatedKeyMessage().getString(), 16, y + 18, Theme.sub(), 0.55f);
        g.text("Back: Backspace or right-click.  Home: H", 16, y + 27, Theme.sub(), 0.55f);
        g.text("Voice in calls: " + (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("voicechat")
            ? "Simple Voice Chat mic" : "your default mic"), 16, y + 36, Theme.sub(), 0.55f);
        y += 49;
        contentHeight = y + (int) scroll - viewTop;
        g.unclip();

        g.fill(0, 0, G.W, viewTop, Theme.bg2());
        g.text("Settings", 12, App.STATUS + 6, Theme.text(), 1.6f);
    }

    private net.minecraft.client.resources.sounds.SoundInstance preview;

    @Override
    public void onClose() { dev.phonemod.phone.Sounds.stop(preview); preview = null; }

    private void drawRingtone(G g) {
        bar(g, "Ringtone", "Settings", () -> { dev.phonemod.phone.Sounds.stop(preview); preview = null; page = Page.MAIN; scroll = scrollTarget = 0; });
        viewTop = App.STATUS + 24;
        viewBottom = G.H - 6;
        int yy = viewTop + 8 - (int) scroll;
        g.clip(0, viewTop, G.W, viewBottom - viewTop);
        g.text("TAP TO HEAR IT. MUSIC DISCS PLAY FROM THE START.", 16, yy, Theme.sub(), 0.45f);
        yy += 10;
        Settings s = Settings.get();
        String[][] list = dev.phonemod.phone.Sounds.RINGTONES;
        g.round(10, yy, G.W - 20, list.length * 20, 10, Theme.card());
        for (int i = 0; i < list.length; i++) {
            int ry = yy + i * 20;
            String id = list[i][0];
            boolean on = id.equals(s.ringtone);
            if (on) g.text("\u2713", 18, ry + 6, Theme.BLUE, 0.75f);
            g.text(list[i][1], 30, ry + 6, Theme.text(), 0.68f);
            if (i < list.length - 1) g.hline(30, ry + 19, G.W - 40, Theme.line());
            hit(10, Math.max(ry, viewTop), G.W - 20, 20, () -> {
                s.ringtone = id;
                s.save();
                dev.phonemod.phone.Sounds.stop(preview);
                preview = dev.phonemod.phone.Sounds.start(dev.phonemod.phone.Sounds.ringtone(id), 1f, 0.8f);
            });
        }
        g.unclip();
        contentHeight = 18 + list.length * 20;
    }

    private static int PhoneModCase(Settings s) { return s.caseColor | 0xFF000000; }

    // ---------- relay ----------

    private void drawRelay(G g) {
        bar(g, "Relay Server", "Settings", null);
        int y = App.STATUS + 34;
        g.text("ADDRESS", 16, y, Theme.sub(), 0.55f);
        relayField.render(g, 10, y + 9, G.W - 20, 18, 0.75f);
        button(g, "Save and connect", 10, y + 34, G.W - 20, 18, Theme.BLUE, 0xFFFFFFFF, () -> {
            Settings.get().relay = relayField.text.trim();
            Settings.get().save();
            relayField.focused = false;
            RelayClient.get().reconnect();
        });
        RelayClient rc = RelayClient.get();
        g.text("Status: " + rc.stateText(), 16, y + 60, rc.connected() ? Theme.GREEN : Theme.sub(), 0.6f);
        int ty = y + 76;
        for (String l : g.wrap("Everyone you want to text or call must use the same relay address. "
            + "It's the relay running on your server's VPS, e.g. play.yourserver.net:25590. "
            + "It works from any Minecraft server or singleplayer.", G.W - 32, 0.55f)) {
            g.text(l, 16, ty, Theme.sub(), 0.55f);
            ty += 8;
        }
    }

    // ---------- wallpaper ----------

    private void drawWallpaper(G g) {
        Settings s = Settings.get();
        viewTop = App.STATUS + 46;
        viewBottom = G.H - 6;
        int cw = (G.W - 20 - 8) / 3, ch = Math.round(cw * 2.1f);
        g.clip(0, viewTop, G.W, viewBottom - viewTop);
        int y = viewTop + 4 - (int) scroll;
        g.text("BUILT-IN", 12, y, Theme.sub(), 0.55f);
        y += 10;
        List<String> ids = Wallpapers.BUILT_IN;
        for (int i = 0; i < ids.size(); i++) {
            int x = 10 + (i % 3) * (cw + 4), yy = y + (i / 3) * (ch + 14);
            String ref = "w:" + ids.get(i);
            Wallpapers.draw(g, ref, x, yy, cw, ch);
            if (ref.equals(current(s))) g.round(x + cw - 12, yy + 4, 8, 8, 4, Theme.BLUE);
            g.center(Wallpapers.label(ids.get(i)), x + cw / 2f, yy + ch + 3, Theme.sub(), 0.55f);
            hit(x, Math.max(yy, viewTop), cw, ch, () -> set(s, ref));
        }
        y += ((ids.size() + 2) / 3) * (ch + 14) + 4;
        List<Path> photos = Photos.images();
        g.text("YOUR PHOTOS", 12, y, Theme.sub(), 0.55f);
        y += 10;
        if (photos.isEmpty()) { g.text("Take photos with the Camera app", 12, y, Theme.sub(), 0.55f); y += 12; }
        for (int i = 0; i < photos.size(); i++) {
            int x = 10 + (i % 3) * (cw + 4), yy = y + (i / 3) * (ch + 4);
            if (yy > viewBottom || yy + ch < viewTop) continue;
            DynImage img = Images.file(photos.get(i), 256);
            if (img != null) g.cover(img.id, x, yy, cw, ch, img.width(), img.height());
            else g.fill(x, yy, cw, ch, Theme.line());
            String ref = "p:" + photos.get(i).getFileName();
            if (ref.equals(current(s))) g.round(x + cw - 12, yy + 4, 8, 8, 4, Theme.BLUE);
            hit(x, Math.max(yy, viewTop), cw, ch, () -> set(s, ref));
        }
        y += ((photos.size() + 2) / 3) * (ch + 4);
        contentHeight = y + (int) scroll - viewTop + 10;
        g.unclip();

        bar(g, "Wallpaper", "Settings", null);
        g.fill(0, App.STATUS + 23, G.W, 22, Theme.bg2());
        String[] tabs = {"Home Screen", "Lock Screen"};
        for (int i = 0; i < 2; i++) {
            boolean sel = (i == 1) == lockTarget;
            int x = 10 + i * ((G.W - 20) / 2);
            g.round(x, App.STATUS + 27, (G.W - 20) / 2 - 2, 14, 5, sel ? Theme.card() : Theme.bg2());
            g.center(tabs[i], x + (G.W - 20) / 4f, App.STATUS + 30.5f, sel ? Theme.text() : Theme.sub(), 0.6f);
            final boolean lt = i == 1;
            hit(x, App.STATUS + 27, (G.W - 20) / 2, 14, () -> lockTarget = lt);
        }
    }

    private String current(Settings s) {
        if (!lockTarget) return s.wallpaper;
        return "same".equals(s.lockWallpaper) ? s.wallpaper : s.lockWallpaper;
    }

    private void set(Settings s, String ref) {
        if (lockTarget) s.lockWallpaper = ref; else s.wallpaper = ref;
        s.save();
    }

    // ---------- case ----------

    private void drawCase(G g) {
        bar(g, "Phone Case", "Settings", null);
        Settings s = Settings.get();
        int y = App.STATUS + 40;
        g.text("Pick a colour. Your phone updates right away.", 12, y, Theme.sub(), 0.55f);
        y += 14;
        int size = 30, gap = 12;
        for (int i = 0; i < CASE_COLORS.length; i++) {
            int x = 18 + (i % 4) * (size + gap), yy = y + (i / 4) * (size + gap);
            boolean sel = (s.caseColor | 0xFF000000) == CASE_COLORS[i];
            if (sel) g.circle(x + size / 2, yy + size / 2, size / 2 + 3, Theme.BLUE);
            g.circle(x + size / 2, yy + size / 2, size / 2, CASE_COLORS[i]);
            int c = CASE_COLORS[i];
            hit(x, yy, size, size, () -> { s.caseColor = c; s.save(); });
        }
    }
}
