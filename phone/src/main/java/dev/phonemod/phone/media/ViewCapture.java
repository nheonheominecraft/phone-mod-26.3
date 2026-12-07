package dev.phonemod.phone.media;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Grabs what the player is looking at (the world, without any GUI) for the camera viewfinder,
 * photos and video calls. {@link #frame()} must be called while the GUI is being built,
 * because at that point the screen only holds the world.
 */
public final class ViewCapture {
    /** a live feed: called on a worker thread with portrait frames */
    public static final class Feed {
        public final int width, height;
        public final long intervalMs;
        final Consumer<Images.Pixels> sink;
        long last;
        public volatile boolean active = true;

        public Feed(int width, int height, int fps, Consumer<Images.Pixels> sink) {
            this.width = width;
            this.height = height;
            this.intervalMs = 1000L / fps;
            this.sink = sink;
        }
    }

    private static final List<Feed> FEEDS = new CopyOnWriteArrayList<>();
    private static volatile Consumer<Images.Pixels> photoRequest;
    private static volatile boolean busy;
    private static long lastFrameNanos;

    private ViewCapture() {}

    public static Feed open(int width, int height, int fps, Consumer<Images.Pixels> sink) {
        Feed f = new Feed(width, height, fps, sink);
        FEEDS.add(f);
        return f;
    }

    public static void close(Feed f) {
        if (f == null) return;
        f.active = false;
        FEEDS.remove(f);
    }

    /** full-resolution portrait photo, delivered on a worker thread */
    public static void takePhoto(Consumer<Images.Pixels> sink) {
        photoRequest = sink;
    }

    /** call once per frame from GUI rendering */
    public static void frame() {
        long nanos = System.nanoTime();
        if (nanos - lastFrameNanos < 2_000_000L) return; // already handled this frame
        lastFrameNanos = nanos;
        if (busy) return;
        long now = System.currentTimeMillis();
        Consumer<Images.Pixels> photo = photoRequest;
        boolean due = photo != null;
        for (Feed f : FEEDS) if (f.active && now - f.last >= f.intervalMs) due = true;
        if (!due) return;

        busy = true;
        photoRequest = null;
        List<Feed> feeds = FEEDS.stream().filter(f -> f.active && now - f.last >= f.intervalMs).toList();
        for (Feed f : feeds) f.last = now;
        Minecraft mc = Minecraft.getInstance();
        try {
            Screenshot.takeScreenshot(mc.getMainRenderTarget(), image -> Images.WORKER.submit(() -> {
                try {
                    for (Feed f : feeds) if (f.active) f.sink.accept(sample(image, f.width, f.height));
                    if (photo != null) {
                        int h = image.getHeight();
                        int w = Math.min(image.getWidth(), Math.round(h * 9f / 16f));
                        photo.accept(sample(image, w, h));
                    }
                } catch (Throwable t) {
                    System.err.println("[phone] capture failed: " + t);
                } finally {
                    image.close();
                    busy = false;
                }
            }));
        } catch (Throwable t) {
            busy = false;
        }
    }

    /** portrait (9:16) centre crop of the screen, box-filtered down to w x h */
    static Images.Pixels sample(NativeImage img, int w, int h) {
        int iw = img.getWidth(), ih = img.getHeight();
        float aspect = (float) w / h;
        int cw = Math.min(iw, Math.round(ih * aspect));
        int ch = Math.min(ih, Math.round(cw / aspect));
        int x0 = (iw - cw) / 2, y0 = (ih - ch) / 2;
        int[] out = new int[w * h];
        float sx = (float) cw / w, sy = (float) ch / h;
        boolean box = sx >= 2 && sy >= 2;
        for (int y = 0; y < h; y++) {
            int py = y0 + (int) (y * sy);
            for (int x = 0; x < w; x++) {
                int px = x0 + (int) (x * sx);
                int c;
                if (box) {
                    int a = img.getPixel(px, py), b = img.getPixel(px + 1, py);
                    int d = img.getPixel(px, py + 1), e = img.getPixel(px + 1, py + 1);
                    int r = ((a >> 16 & 255) + (b >> 16 & 255) + (d >> 16 & 255) + (e >> 16 & 255)) >> 2;
                    int gg = ((a >> 8 & 255) + (b >> 8 & 255) + (d >> 8 & 255) + (e >> 8 & 255)) >> 2;
                    int bb = ((a & 255) + (b & 255) + (d & 255) + (e & 255)) >> 2;
                    c = 0xFF000000 | r << 16 | gg << 8 | bb;
                } else {
                    c = 0xFF000000 | img.getPixel(px, py);
                }
                out[y * w + x] = c;
            }
        }
        return new Images.Pixels(out, w, h);
    }
}
