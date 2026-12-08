package dev.phonemod.phone.apps;

import dev.phonemod.phone.Ids;
import dev.phonemod.phone.Phone;
import dev.phonemod.phone.media.DynImage;
import dev.phonemod.phone.media.Images;
import dev.phonemod.phone.media.Photos;
import dev.phonemod.phone.media.ViewCapture;
import dev.phonemod.phone.ui.G;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;

import java.nio.file.Path;
import java.util.List;

public final class CameraApp extends BaseApp {
    private ViewCapture.Feed feed;
    private final DynImage view = new DynImage("viewfinder");
    private volatile Images.Pixels pending;
    private boolean selfie;
    private CameraType saved;
    private long flashAt;
    private volatile boolean saving;

    public CameraApp() { super("camera", "Camera"); }

    @Override public boolean fullscreen() { return true; }
    @Override public boolean lightStatusBar() { return true; }

    @Override
    public void onOpen() {
        if (feed == null) feed = ViewCapture.open(180, 320, 15, px -> pending = px);
        applyView();
    }

    @Override
    public void onClose() {
        ViewCapture.close(feed);
        feed = null;
        restoreView();
    }

    private void applyView() {
        if (!selfie) { restoreView(); return; }
        Minecraft mc = Minecraft.getInstance();
        if (saved == null) saved = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
    }

    private void restoreView() {
        if (saved != null) {
            Minecraft.getInstance().options.setCameraType(saved);
            saved = null;
        }
    }

    @Override
    protected void draw(G g, int mx, int my, float pt) {
        g.fill(0, 0, G.W, G.H, 0xFF000000);
        Images.Pixels p = pending;
        if (p != null) { pending = null; view.set(p.argb(), p.w(), p.h()); }
        int vy = 34, vh = G.H - 34 - 86;
        if (view.ready()) g.cover(view.id, 0, vy, G.W, vh, view.width(), view.height());

        long since = System.currentTimeMillis() - flashAt;
        if (since < 180) g.fill(0, vy, G.W, vh, ((int) (255 * (1 - since / 180f)) << 24) | 0xFFFFFF);

        // top strip
        g.center("PHOTO", G.W / 2f, 22, 0xFFFFD60A, 0.6f);
        g.text("x", 12, 20, 0xFFFFFFFF, 0.9f);
        hit(0, 12, 30, 22, () -> Phone.get().back());

        // bottom controls
        int cy = G.H - 44;
        g.circle(G.W / 2, cy, 19, 0xFFFFFFFF);
        g.circle(G.W / 2, cy, 17, 0xFF000000);
        g.circle(G.W / 2, cy, 15, saving ? 0xFFAAAAAA : 0xFFFFFFFF);
        hit(G.W / 2 - 20, cy - 20, 40, 40, this::shoot);

        List<Path> photos = Photos.list();
        if (!photos.isEmpty()) {
            DynImage thumb = Images.file(photos.get(0), 96);
            if (thumb != null) g.cover(thumb.id, 22, cy - 13, 26, 26, thumb.width(), thumb.height());
            hit(20, cy - 15, 30, 30, () -> Phone.get().open("photos"));
        } else {
            g.round(22, cy - 13, 26, 26, 4, 0xFF333333);
        }

        g.circle(G.W - 35, cy, 14, 0x55FFFFFF);
        g.image(Ids.of("textures/ui/flip.png"), G.W - 43, cy - 8, 16, 16, 64, 64);
        hit(G.W - 50, cy - 15, 30, 30, () -> { selfie = !selfie; applyView(); });
    }

    private void shoot() {
        if (saving) return;
        saving = true;
        flashAt = System.currentTimeMillis();
        Phone.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 2.0f, 0.6f);
        ViewCapture.takePhoto(px -> {
            try {
                Photos.save(px);
            } catch (Exception e) {
                System.err.println("[phone] photo failed: " + e);
            } finally {
                saving = false;
            }
        });
    }

    @Override
    public boolean keyPressed(int key, int mods) {
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE || key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER) { shoot(); return true; }
        return false;
    }
}
