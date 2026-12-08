package dev.phonemod.phone.apps;

import dev.phonemod.phone.Phone;
import dev.phonemod.phone.api.App;
import dev.phonemod.phone.data.PhoneData;
import dev.phonemod.phone.data.Settings;
import dev.phonemod.phone.media.DynImage;
import dev.phonemod.phone.media.Images;
import dev.phonemod.phone.media.Photos;
import dev.phonemod.phone.net.Net;
import dev.phonemod.phone.ui.G;
import dev.phonemod.phone.ui.Theme;

import java.nio.file.Path;
import java.util.List;

public final class PhotosApp extends BaseApp {
    private Path open;
    private boolean sharing, confirmDelete;

    public PhotosApp() { super("photos", "Photos"); }

    @Override
    protected int pageDepth() { return open == null ? 0 : sharing ? 2 : 1; }

    @Override
    protected Object pageKey() { return open + ":" + sharing; }

    @Override
    public boolean back() {
        if (sharing) { sharing = false; return true; }
        if (open != null) { open = null; confirmDelete = false; return true; }
        return false;
    }

    @Override
    public boolean lightStatusBar() { return open != null || Theme.dark(); }

    @Override
    protected void draw(G g, int mx, int my, float pt) {
        if (open != null) { drawPhoto(g); return; }
        background(g);
        List<Path> photos = Photos.list();
        viewTop = App.STATUS + 34;
        viewBottom = G.H - 6;
        int cell = (G.W - 4) / 3;
        g.clip(0, viewTop, G.W, viewBottom - viewTop);
        for (int i = 0; i < photos.size(); i++) {
            int x = 2 + (i % 3) * cell, y = viewTop + (i / 3) * cell - (int) scroll;
            if (!visible(y, cell)) continue;
            DynImage img = Images.file(photos.get(i), 128);
            if (img != null) g.cover(img.id, x + 1, y + 1, cell - 2, cell - 2, img.width(), img.height());
            else g.fill(x + 1, y + 1, cell - 2, cell - 2, Theme.bg2());
            Path p = photos.get(i);
            hit(x, Math.max(y, viewTop), cell, cell, () -> { open = p; confirmDelete = false; });
        }
        g.unclip();
        contentHeight = ((photos.size() + 2) / 3) * cell;
        g.fill(0, 0, G.W, viewTop, Theme.bg());
        g.text("Library", 12, App.STATUS + 8, Theme.text(), 1.6f);
        g.right(photos.size() + " photos", G.W - 10, App.STATUS + 14, Theme.sub(), 0.6f);
        if (photos.isEmpty()) {
            g.center("No photos yet", G.W / 2f, viewTop + 50, Theme.sub(), 0.8f);
            button(g, "Open Camera", G.W / 2 - 40, viewTop + 66, 80, 18, Theme.BLUE, 0xFFFFFFFF, () -> Phone.get().open("camera"));
        }
    }

    private void drawPhoto(G g) {
        g.fill(0, 0, G.W, G.H, 0xFF000000);
        DynImage img = Images.file(open, 720);
        if (img != null) {
            float s = Math.min((float) G.W / img.width(), (float) (G.H - 80) / img.height());
            int w = Math.round(img.width() * s), h = Math.round(img.height() * s);
            g.image(img.id, (G.W - w) / 2f, (G.H - h) / 2f - 6, w, h, img.width(), img.height());
        }
        g.text("< Library", 8, App.STATUS + 4, Theme.BLUE, 0.8f);
        hit(0, App.STATUS, 70, 18, () -> open = null);

        if (sharing) { drawShare(g); return; }

        int y = G.H - 34;
        g.fill(0, y - 6, G.W, 40, 0xCC111111);
        button(g, "Send", 8, y, 52, 18, 0xFF2C2C2E, 0xFFFFFFFF, () -> sharing = true);
        button(g, "Wallpaper", 64, y, 56, 18, 0xFF2C2C2E, 0xFFFFFFFF, () -> {
            Settings s = Settings.get();
            s.wallpaper = "p:" + open.getFileName();
            s.save();
            Phone.get().notify("Settings", "Wallpaper set", null, "settings", null);
        });
        if (!confirmDelete) {
            button(g, "Delete", 124, y, 48, 18, 0xFF2C2C2E, Theme.RED, () -> confirmDelete = true);
        } else {
            button(g, "Sure?", 124, y, 48, 18, Theme.RED, 0xFFFFFFFF, () -> {
                Photos.delete(open);
                open = null;
                confirmDelete = false;
            });
        }
    }

    private void drawShare(G g) {
        int top = G.H / 2;
        g.round(0, top, G.W, G.H - top + 20, 14, Theme.bg2());
        g.text("Send to", 12, top + 10, Theme.text(), 0.85f);
        int y = top + 26;
        List<PhoneData.Person> people = PhoneData.get().sortedContacts();
        if (people.isEmpty()) g.center("No contacts yet", G.W / 2f, y + 20, Theme.sub(), 0.7f);
        for (PhoneData.Person p : people) {
            if (y > G.H - 30) break;
            g.face(p.id(), p.name, 12, y, 18);
            g.text(p.name, 36, y + 5, Theme.text(), 0.75f);
            String id = p.uuid;
            Path photo = open;
            hit(0, y - 2, G.W, 22, () -> {
                Net.sendPhoto(id, photo);
                sharing = false;
                Phone.get().notify("Messages", "Photo sent to " + p.name, null, "messages", null);
            });
            y += 24;
        }
    }
}
