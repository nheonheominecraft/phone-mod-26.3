package dev.phonemod.phone.apps;

import dev.phonemod.phone.Phone;
import dev.phonemod.phone.api.App;
import dev.phonemod.phone.data.PhoneData;
import dev.phonemod.phone.media.DynImage;
import dev.phonemod.phone.media.Images;
import dev.phonemod.phone.media.Photos;
import dev.phonemod.phone.net.Net;
import dev.phonemod.phone.net.RelayClient;
import dev.phonemod.phone.ui.G;
import dev.phonemod.phone.ui.TextField;
import dev.phonemod.phone.ui.Theme;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

public final class MessagesApp extends BaseApp {
    public static MessagesApp INSTANCE;

    private enum View { LIST, THREAD, NEW, PICKER, IMAGE }

    private View view = View.LIST;
    private String thread;
    private Path viewing;
    private final TextField input = new TextField("iMessage");
    private final TextField search = new TextField("Search");
    private int lastCount = -1;
    private float pickerScroll;

    public MessagesApp() {
        super("messages", "Messages");
        INSTANCE = this;
        input.onSubmit = text -> {
            if (thread != null) {
                Net.sendText(thread, text);
                input.text = "";
                scrollToEndNext = true;
            }
        };
    }

    private boolean scrollToEndNext;

    public boolean isReading(String uuid) {
        return Phone.get().mode() != Phone.Mode.AWAY && Phone.get().current() == this
            && (view == View.THREAD || view == View.PICKER) && uuid.equals(thread);
    }

    public void openThread(String uuid) {
        thread = uuid;
        view = View.THREAD;
        PhoneData.Thread t = PhoneData.get().thread(uuid, null);
        t.unread = 0;
        PhoneData.get().save();
        scroll = scrollTarget = 0;
        scrollToEndNext = true;
        lastCount = -1;
        input.focused = true;
    }

    @Override
    public void onOpen() {
        if (view == View.THREAD && thread != null) {
            PhoneData.get().thread(thread, null).unread = 0;
            scrollToEndNext = true;
        }
    }

    @Override
    public boolean typing() { return input.focused || search.focused; }

    @Override
    public boolean back() {
        input.focused = false;
        search.focused = false;
        switch (view) {
            case THREAD, NEW -> { view = View.LIST; scroll = scrollTarget = 0; return true; }
            case PICKER, IMAGE -> { view = View.THREAD; return true; }
            default -> { return false; }
        }
    }

    @Override
    protected void press(double x, double y) {
        if (view == View.THREAD) input.click(x, y);
        if (view == View.LIST) search.click(x, y);
    }

    @Override
    public boolean keyPressed(int key, int mods) {
        if (input.key(key, mods)) return true;
        return search.key(key, mods);
    }

    @Override
    public boolean charTyped(char c) {
        if (input.chr(c)) return true;
        return search.chr(c);
    }

    @Override
    protected void draw(G g, int mx, int my, float pt) {
        background(g);
        switch (view) {
            case LIST -> drawList(g);
            case NEW -> drawNew(g);
            case THREAD -> drawThread(g, mx, my);
            case PICKER -> { drawThread(g, mx, my); drawPicker(g); }
            case IMAGE -> drawImage(g);
        }
    }

    // ---------- conversation list ----------

    private void drawList(G g) {
        viewTop = App.STATUS + 58;
        viewBottom = G.H - 10;
        PhoneData d = PhoneData.get();
        String q = search.text.trim().toLowerCase();
        List<PhoneData.Thread> threads = d.sortedThreads().stream()
            .filter(t -> q.isEmpty() || (t.name != null && t.name.toLowerCase().contains(q))).toList();

        int y = viewTop - (int) scroll;
        g.clip(0, viewTop, G.W, viewBottom - viewTop);
        if (threads.isEmpty()) {
            g.center(q.isEmpty() ? "No messages yet" : "No results", G.W / 2f, viewTop + 40, Theme.sub(), 0.8f);
            if (q.isEmpty()) g.center("Tap the pencil to text a contact", G.W / 2f, viewTop + 54, Theme.sub(), 0.6f);
        }
        for (PhoneData.Thread t : threads) {
            if (visible(y, 40)) {
                PhoneData.Person p = d.contacts.get(t.uuid);
                if (t.unread > 0) g.circle(6, y + 18, 3, Theme.BLUE);
                g.face(UUID.fromString(t.uuid), t.name, 12, y + 6, 26);
                if (p != null && p.online) g.circle(36, y + 30, 3, Theme.GREEN);
                g.text(g.ellipsize(t.name == null ? "?" : t.name, 90, 0.8f), 44, y + 7, Theme.text(), 0.8f);
                PhoneData.Message last = t.last();
                g.right(ago(last.ts) + " >", G.W - 8, y + 8, Theme.sub(), 0.6f);
                String preview = last.image != null && (last.text == null || last.text.isEmpty()) ? "Photo" : last.text;
                if (last.mine) preview = (last.state == 2 ? "Not delivered: " : "You: ") + preview;
                g.text(g.ellipsize(preview == null ? "" : preview, G.W - 56, 0.65f), 44, y + 20, Theme.sub(), 0.65f);
                g.hline(44, y + 39, G.W - 44, Theme.line());
                String id = t.uuid;
                hit(0, Math.max(y, viewTop), G.W, 40, () -> openThread(id));
            }
            y += 40;
        }
        g.unclip();
        contentHeight = threads.size() * 40;

        // header drawn last so the list scrolls under it
        g.fill(0, 0, G.W, viewTop, Theme.bg());
        g.text("Messages", 12, App.STATUS + 12, Theme.text(), 1.6f);
        // compose button
        g.round(G.W - 26, App.STATUS + 10, 16, 16, 4, Theme.BLUE);
        g.center("+", G.W - 18, App.STATUS + 14, 0xFFFFFFFF, 1f);
        hit(G.W - 30, App.STATUS + 6, 26, 24, () -> { view = View.NEW; scroll = scrollTarget = 0; });
        search.render(g, 10, App.STATUS + 36, G.W - 20, 16, 0.7f);
        if (!RelayClient.get().connected()) {
            g.center(RelayClient.get().stateText(), G.W / 2f, G.H - 20, Theme.RED, 0.6f);
        }
    }

    private void drawNew(G g) {
        bar(g, "New Message", "Back", () -> view = View.LIST);
        viewTop = App.STATUS + 24;
        int y = viewTop + 6 - (int) scroll;
        g.text("To:", 10, y + 2, Theme.sub(), 0.75f);
        y += 16;
        List<PhoneData.Person> people = PhoneData.get().sortedContacts();
        if (people.isEmpty()) {
            g.center("No contacts yet", G.W / 2f, y + 20, Theme.sub(), 0.8f);
            button(g, "Add contacts", G.W / 2 - 45, y + 38, 90, 18, Theme.BLUE, 0xFFFFFFFF, () -> Phone.get().open("contacts"));
        }
        for (PhoneData.Person p : people) {
            g.face(p.id(), p.name, 12, y + 4, 22);
            dot(g, 32, y + 24, p.online);
            g.text(p.name, 42, y + 10, Theme.text(), 0.8f);
            String id = p.uuid;
            hit(0, y, G.W, 30, () -> openThread(id));
            g.hline(42, y + 30, G.W - 42, Theme.line());
            y += 31;
        }
        contentHeight = 16 + people.size() * 31;
    }

    // ---------- a conversation ----------

    private record Laid(PhoneData.Message m, int y, int h, List<String> lines, int bw, int imgW, int imgH, DynImage img, boolean stamp) {}

    private void drawThread(G g, int mx, int my) {
        PhoneData d = PhoneData.get();
        PhoneData.Thread t = d.thread(thread, null);
        if (t.unread > 0 && Phone.get().mode() != Phone.Mode.AWAY) { t.unread = 0; d.save(); }
        UUID peer = UUID.fromString(thread);
        PhoneData.Person person = d.contacts.get(thread);

        int top = App.STATUS + 42;
        int bottom = G.H - 34;
        viewTop = top;
        viewBottom = bottom;

        // lay out
        List<PhoneData.Message> msgs = t.messages;
        int from = Math.max(0, msgs.size() - 200);
        java.util.ArrayList<Laid> laid = new java.util.ArrayList<>();
        int y = 6;
        long prevTs = 0;
        int maxW = 118;
        for (int i = from; i < msgs.size(); i++) {
            PhoneData.Message m = msgs.get(i);
            boolean stamp = m.ts - prevTs > 3600_000L;
            prevTs = m.ts;
            if (stamp) y += 14;
            int h = 0, bw = 0, iw = 0, ih = 0;
            List<String> lines = List.of();
            DynImage img = null;
            if (m.image != null) {
                img = Images.file(Photos.mediaDir().resolve(m.image), 320);
                if (img != null) {
                    iw = 90;
                    ih = Math.min(140, Math.round(90f * img.height() / img.width()));
                } else { iw = 90; ih = 90; }
                h += ih + 2;
            }
            if (m.text != null && !m.text.isEmpty()) {
                lines = g.wrap(m.text, maxW - 12, 0.75f);
                int tw = 0;
                for (String l : lines) tw = Math.max(tw, (int) Math.ceil(g.textWidth(l) * 0.75f));
                bw = tw + 13;
                h += lines.size() * 9 + 8;
            }
            laid.add(new Laid(m, y, h, lines, bw, iw, ih, img, stamp));
            y += h + 3;
        }
        PhoneData.Message lastMine = null;
        for (int i = msgs.size() - 1; i >= 0; i--) if (msgs.get(i).mine) { lastMine = msgs.get(i); break; }
        if (lastMine != null) y += 10;
        contentHeight = y + 4;
        if (scrollToEndNext || (lastCount >= 0 && msgs.size() != lastCount && scrollTarget >= contentHeight - (bottom - top) - 120)) {
            scrollToEnd();
            scroll = scrollTarget;
            scrollToEndNext = false;
        }
        lastCount = msgs.size();

        g.clip(0, top, G.W, bottom - top);
        int base = top - (int) scroll;
        for (Laid l : laid) {
            int by = base + l.y;
            if (l.stamp) g.center(dayStamp(l.m.ts), G.W / 2f, by - 11, Theme.sub(), 0.55f);
            if (!visible(by, l.h)) continue;
            boolean mine = l.m.mine;
            int cy = by;
            if (l.m.image != null) {
                int ix = mine ? G.W - 8 - l.imgW : 8;
                if (l.img != null) {
                    g.round(ix - 1, cy - 1, l.imgW + 2, l.imgH + 2, 6, Theme.line());
                    g.image(l.img.id, ix, cy, l.imgW, l.imgH, l.img.width(), l.img.height());
                    Path file = Photos.mediaDir().resolve(l.m.image);
                    hit(ix, Math.max(cy, top), l.imgW, l.imgH, () -> { viewing = file; view = View.IMAGE; });
                } else {
                    g.round(ix, cy, l.imgW, l.imgH, 6, Theme.bg2());
                    g.center("...", ix + l.imgW / 2f, cy + l.imgH / 2f - 3, Theme.sub(), 0.8f);
                }
                cy += l.imgH + 2;
            }
            if (!l.lines.isEmpty()) {
                int bh = l.lines.size() * 9 + 6;
                int bx = mine ? G.W - 8 - l.bw : 8;
                int bg = mine ? (l.m.state == 2 ? 0xFF8AB8F0 : Theme.BLUE) : Theme.bubbleOther();
                int fg = mine ? 0xFFFFFFFF : Theme.bubbleOtherText();
                g.round(bx, cy, l.bw, bh, Math.min(8, bh / 2), bg);
                int ly = cy + 4;
                for (String s : l.lines) { g.text(s, bx + 6, ly, fg, 0.75f); ly += 9; }
            }
            if (l.m == lastMine) {
                String st = switch (lastMine.state) {
                    case 0 -> "Sending...";
                    case 2 -> lastMine.error != null ? lastMine.error : "Not delivered";
                    default -> "Delivered";
                };
                int sy = by + l.h + 2;
                g.right(g.ellipsize(st, 150, 0.55f), G.W - 9, sy, lastMine.state == 2 ? Theme.RED : Theme.sub(), 0.55f);
                if (lastMine.state == 2) {
                    PhoneData.Message lm = lastMine;
                    hit(40, sy - 2, G.W - 40, 10, () -> Net.resend(thread, lm));
                }
            }
        }
        g.unclip();

        // header
        g.fill(0, 0, G.W, top, Theme.dark() ? 0xF2101010 : 0xF7F7F7F7);
        g.hline(0, top, G.W, Theme.line());
        backButton(g, "", App.STATUS + 8, () -> back());
        g.face(peer, t.name, G.W / 2 - 10, App.STATUS + 1, 20);
        String name = t.name == null ? "?" : t.name;
        g.center(g.ellipsize(name, 100, 0.6f) + " >", G.W / 2f, App.STATUS + 23, Theme.text(), 0.6f);
        if (person != null && person.status != null && person.online)
            g.center(g.ellipsize(person.status, 120, 0.45f), G.W / 2f, App.STATUS + 31, Theme.sub(), 0.45f);
        // call + facetime buttons
        g.image(dev.phonemod.phone.Ids.of("textures/ui/facetime_blue.png"), G.W - 42, App.STATUS + 6, 14, 14, 32, 32);
        g.image(dev.phonemod.phone.Ids.of("textures/ui/phone_blue.png"), G.W - 22, App.STATUS + 6, 14, 14, 32, 32);
        String tid = thread;
        hit(G.W - 44, App.STATUS + 2, 18, 22, () -> dev.phonemod.phone.call.CallManager.get().call(tid, name, true));
        hit(G.W - 24, App.STATUS + 2, 18, 22, () -> dev.phonemod.phone.call.CallManager.get().call(tid, name, false));
        hit(G.W / 2 - 40, App.STATUS, 80, 36, () -> {
            Phone.get().open("contacts");
            ContactsApp.INSTANCE.showPerson(tid);
        });

        // input row
        g.fill(0, bottom, G.W, G.H - bottom, Theme.bg());
        g.circle(16, bottom + 13, 9, Theme.field());
        g.center("+", 16, bottom + 9, Theme.sub(), 1f);
        hit(6, bottom + 3, 20, 20, () -> { view = View.PICKER; pickerScroll = 0; input.focused = false; });
        input.render(g, 30, bottom + 5, G.W - 58, 17, 0.75f);
        boolean canSend = !input.text.isBlank();
        g.circle(G.W - 16, bottom + 13, 8, canSend ? Theme.BLUE : Theme.line());
        g.center("^", G.W - 16, bottom + 10, 0xFFFFFFFF, 0.9f);
        if (canSend) hit(G.W - 26, bottom + 3, 20, 20, () -> input.onSubmit.accept(input.text.trim()));
    }

    private static String dayStamp(long ts) {
        java.time.LocalDate d = java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.systemDefault()).toLocalDate();
        String day = d.equals(java.time.LocalDate.now()) ? "Today" : ago(ts);
        return day + " " + clock(ts);
    }

    // ---------- photo picker ----------

    private void drawPicker(G g) {
        int top = G.H / 2 - 20;
        g.fill(0, 0, G.W, top, 0x66000000);
        hits.clear();
        hit(0, 0, G.W, top, () -> view = View.THREAD);
        g.round(0, top, G.W, G.H - top + 20, 14, Theme.bg2());
        g.text("Send a photo", 12, top + 10, Theme.text(), 0.85f);
        g.text("Take pictures with the Camera app", 12, top + 21, Theme.sub(), 0.55f);
        List<Path> photos = Photos.list();
        int cell = (G.W - 8) / 4;
        int gy = top + 34;
        int maxScroll = Math.max(0, ((photos.size() + 3) / 4) * cell - (G.H - gy - 10));
        pickerScroll = Math.max(0, Math.min(maxScroll, pickerScroll));
        g.clip(0, gy, G.W, G.H - gy - 10);
        if (photos.isEmpty()) g.center("No photos yet", G.W / 2f, gy + 30, Theme.sub(), 0.75f);
        for (int i = 0; i < photos.size(); i++) {
            int x = 4 + (i % 4) * cell, y = gy + (i / 4) * cell - (int) pickerScroll;
            if (y + cell < gy || y > G.H) continue;
            DynImage img = Images.file(photos.get(i), 128);
            if (img != null) g.cover(img.id, x + 1, y + 1, cell - 2, cell - 2, img.width(), img.height());
            else g.fill(x + 1, y + 1, cell - 2, cell - 2, Theme.line());
            Path p = photos.get(i);
            hit(x, Math.max(y, gy), cell, cell, () -> {
                Net.sendPhoto(thread, p);
                view = View.THREAD;
                scrollToEndNext = true;
            });
        }
        g.unclip();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double amount) {
        if (view == View.PICKER) { pickerScroll -= (float) amount * 20; return true; }
        return super.mouseScrolled(x, y, amount);
    }

    private void drawImage(G g) {
        g.fill(0, 0, G.W, G.H, 0xFF000000);
        DynImage img = viewing == null ? null : Images.file(viewing, 720);
        if (img != null) {
            float s = Math.min((float) G.W / img.width(), (float) (G.H - 60) / img.height());
            int w = Math.round(img.width() * s), h = Math.round(img.height() * s);
            g.image(img.id, (G.W - w) / 2f, (G.H - h) / 2f, w, h, img.width(), img.height());
        }
        g.text("< Done", 10, App.STATUS + 4, 0xFFFFFFFF, 0.8f);
        hit(0, 0, G.W, G.H, () -> view = View.THREAD);
        button(g, "Save to Photos", G.W / 2 - 45, G.H - 36, 90, 16, 0x44FFFFFF, 0xFFFFFFFF, () -> {
            Path src = viewing;
            Images.WORKER.submit(() -> {
                try {
                    Photos.save(Images.pixels(Images.decode(java.nio.file.Files.readAllBytes(src))));
                    net.minecraft.client.Minecraft.getInstance().execute(() ->
                        Phone.get().notify("Photos", "Saved to your library", null, "photos", null));
                } catch (Exception ignored) {}
            });
        });
    }

    @Override
    public boolean lightStatusBar() { return view == View.IMAGE || Theme.dark(); }
}
