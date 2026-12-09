package dev.phonemod.phone.apps;

import dev.phonemod.phone.Ids;
import dev.phonemod.phone.Phone;
import dev.phonemod.phone.call.CallManager;
import dev.phonemod.phone.media.DynImage;
import dev.phonemod.phone.ui.G;
import dev.phonemod.phone.ui.Theme;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/** The in-call screen (voice and FaceTime). Not on the home screen. */
public final class CallApp extends BaseApp {
    public static final CallApp INSTANCE = new CallApp();

    private CallApp() { super("call", "Call"); }

    @Override public Identifier icon() { return Ids.of("textures/app/phone.png"); }
    // the status bar shows, except over their FaceTime picture
    @Override public boolean fullscreen() {
        CallManager cm = CallManager.get();
        return cm.state() == CallManager.State.ACTIVE && cm.peerCam();
    }
    @Override public boolean lightStatusBar() { return true; }

    @Override
    protected void draw(G g, int mx, int my, float pt) {
        CallManager cm = CallManager.get();
        if (cm.peer() == null) { g.fill(0, 0, G.W, G.H, 0xFF101012); return; }
        UUID peer = UUID.fromString(cm.peer());

        DynImage remote = cm.state() == CallManager.State.ACTIVE && cm.peerCam() ? cm.remoteVideo() : null;
        if (remote != null) {
            g.cover(remote.id, 0, 0, G.W, G.H, remote.width(), remote.height());
            g.fill(0, 0, G.W, 60, 0x55000000);
        } else {
            // dark, like the iPhone's call screen over a blurred lock screen
            for (int y = 0; y < G.H; y += 4) {
                float t = y / (float) G.H;
                g.fill(0, y, G.W, 4, lerp(0xFF2A2E37, 0xFF15171C, t));
            }
            // the picture breathes gently while it rings
            float pulse = cm.state() == CallManager.State.INCOMING || cm.state() == CallManager.State.OUTGOING
                ? 1f + 0.025f * (float) Math.sin(System.currentTimeMillis() / 260.0) : 1f;
            int sz = Math.round(76 * pulse);
            if (cm.state() == CallManager.State.ENDED) {
                // fades out a little as it closes
                float a = Math.min(1f, (System.currentTimeMillis() - cm.stateSince()) / 1800f);
                sz = Math.round(76 * (1f - 0.06f * a));
            }
            g.faceSquare(peer, cm.peerName(), G.W / 2 - sz / 2, 96 + (76 - sz) / 2, sz);
        }

        g.center(g.ellipsize(cm.peerName(), G.W - 40, 1.25f), G.W / 2f, 34, 0xFFFFFFFF, 1.25f);
        g.center(statusText(cm), G.W / 2f, 52, 0xDDFFFFFF, 0.7f);
        if (cm.peerMuted() && cm.state() == CallManager.State.ACTIVE) g.center("muted", G.W / 2f, 50, 0xFFFF9F0A, 0.6f);
        String mic = cm.micProblem();
        if (mic != null && cm.state() == CallManager.State.ACTIVE) g.center(mic, G.W / 2f, 58, 0xFFFF6B6B, 0.6f);

        DynImage self = cm.state() == CallManager.State.ACTIVE || cm.state() == CallManager.State.OUTGOING ? cm.selfVideo() : null;
        if (self != null) {
            g.round(G.W - 50, 22, 42, 74, 6, 0xFF000000);
            g.cover(self.id, G.W - 49, 23, 40, 72, self.width(), self.height());
        }

        if (cm.state() == CallManager.State.INCOMING) {
            circleButton(g, 42, G.H - 58, 23, Theme.RED, "decline", "Decline", cm::decline);
            circleButton(g, G.W - 42, G.H - 58, 23, Theme.GREEN, cm.video() ? "camera" : "accept", "Accept", cm::answer);
            return;
        }
        if (cm.state() == CallManager.State.ENDED) {
            return;
        }

        int y = G.H - 118;
        int[] xs = {22, 56, 90, 124, 158};
        toggle(g, xs[0], y, "mute", "mute", cm.muted(), cm::toggleMute);
        toggle(g, xs[1], y, "speaker", "speaker", cm.speaker(), cm::toggleSpeaker);
        toggle(g, xs[2], y, "camera", "camera", cm.camOn(), cm::toggleCamera);
        toggle(g, xs[3], y, "flip", "flip", cm.front(), cm::flip);
        toggle(g, xs[4], y, "message", "message", false, () -> {
            String p = cm.peer();
            Phone.get().open("messages");
            MessagesApp.INSTANCE.openThread(p);
        });
        circleButton(g, G.W / 2, G.H - 52, 18, Theme.RED, "end", "end", cm::hangUp);

        // volume: the small speaker by the end button opens a slider for their voice
        int vx = G.W / 2 + 40, vy = G.H - 52;
        g.circle(vx, vy, 10, volumeOpen ? 0xFFFFFFFF : 0x55FFFFFF);
        g.image(Ids.of("textures/ui/speaker.png"), vx - 6, vy - 6, 12, 12, 64, 64, volumeOpen ? 0xFF000000 : 0xFFFFFFFF);
        hit(vx - 12, vy - 12, 24, 24, () -> volumeOpen = !volumeOpen);
        if (volumeOpen) {
            int px = 18, pw = G.W - 36, py = G.H - 158;
            g.round(px, py, pw, 30, 12, 0xCC1C1C1E);
            g.text("Their voice", px + 10, py + 5, 0xFFFFFFFF, 0.55f);
            float v = dev.phonemod.phone.data.Settings.get().callVolume;
            g.right(Math.round(v * 100) + "%", px + pw - 10, py + 5, 0xCCFFFFFF, 0.55f);
            int tx = px + 10, tw = pw - 20, ty = py + 19;
            float f = (v - MIN_V) / (MAX_V - MIN_V);
            g.round(tx, ty - 2, tw, 4, 2, 0x55FFFFFF);
            g.round(tx, ty - 2, Math.max(4, Math.round(tw * f)), 4, 2, 0xFFFFFFFF);
            g.circle(tx + Math.round(tw * f), ty, 5, 0xFFFFFFFF);
            sliderX = tx; sliderW = tw; sliderY = ty;
            hit(px, py, pw, 30, () -> {});
        } else {
            sliderW = 0;
        }
    }

    private static final float MIN_V = 0.2f, MAX_V = 3f;
    private boolean volumeOpen, dragging;
    private int sliderX, sliderW, sliderY;

    private void setVolumeAt(double x) {
        if (sliderW <= 0) return;
        float f = (float) Math.max(0, Math.min(1, (x - sliderX) / sliderW));
        dev.phonemod.phone.data.Settings.get().callVolume = Math.round((MIN_V + f * (MAX_V - MIN_V)) * 20) / 20f;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (volumeOpen && sliderW > 0 && Math.abs(y - sliderY) < 9 && x > sliderX - 6 && x < sliderX + sliderW + 6) {
            dragging = true;
            setVolumeAt(x);
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, double dx, double dy) {
        if (dragging) { setVolumeAt(x); return true; }
        return super.mouseDragged(x, y, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (dragging) {
            dragging = false;
            dev.phonemod.phone.data.Settings.get().save();
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    private String statusText(CallManager cm) {
        return switch (cm.state()) {
            case OUTGOING -> cm.video() ? "FaceTime Video..." : "calling...";
            case INCOMING -> cm.video() ? "FaceTime Video" : "Phone Call";
            case ACTIVE -> cm.durationText();
            case ENDED -> cm.endText() == null || cm.endText().equals("Call ended") ? "Call Ended" : cm.endText();
            default -> "";
        };
    }

    private void toggle(G g, int cx, int cy, String icon, String label, boolean on, Runnable r) {
        // frosted circles like FaceTime; white with a dark icon when switched on
        g.circle(cx, cy, 13, on ? 0xFFFFFFFF : 0x4DFFFFFF);
        g.image(Ids.of("textures/ui/" + icon + ".png"), cx - 7, cy - 7, 14, 14, 64, 64, on ? 0xFF1C1C1E : 0xFFFFFFFF);
        g.center(label, cx, cy + 16, 0xDDFFFFFF, 0.5f);
        hit(cx - 14, cy - 14, 28, 34, r);
    }

    private void circleButton(G g, int cx, int cy, int r, int color, String icon, String label, Runnable run) {
        g.circle(cx, cy, r, color);
        g.image(Ids.of("textures/ui/" + icon + ".png"), cx - r * 0.6f, cy - r * 0.6f, r * 1.2f, r * 1.2f, 64, 64);
        g.center(label, cx, cy + r + 3, 0xDDFFFFFF, 0.55f);
        hit(cx - r, cy - r, r * 2, r * 2 + 10, run);
    }

    private static int lerp(int a, int b, float t) {
        int ar = a >> 16 & 255, ag = a >> 8 & 255, ab = a & 255;
        int br = b >> 16 & 255, bg = b >> 8 & 255, bb = b & 255;
        return 0xFF000000 | (int) (ar + (br - ar) * t) << 16 | (int) (ag + (bg - ag) * t) << 8 | (int) (ab + (bb - ab) * t);
    }

    @Override
    public boolean back() {
        // leaving the call screen keeps the call going (island shows the timer)
        return false;
    }
}
