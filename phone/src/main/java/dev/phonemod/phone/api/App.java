package dev.phonemod.phone.api;

import dev.phonemod.phone.ui.G;
import net.minecraft.resources.Identifier;

/**
 * A phone app. Coordinates are phone units: the screen is {@link G#W} x {@link G#H},
 * and the top {@link #STATUS} units are covered by the status bar unless {@link #fullscreen()}.
 * Other mods (like Rail Runners) extend this and call {@link PhoneApi#registerApp}.
 */
public abstract class App {
    public static final int STATUS = 18;

    /** unique id, e.g. "railrunners" */
    public abstract String id();

    /** name under the icon */
    public abstract String name();

    /** 64x64 icon texture */
    public abstract Identifier icon();

    /** one-line pitch shown in the App Store */
    public String description() { return ""; }

    public String developer() { return "Phone"; }

    public void onOpen() {}

    public void onClose() {}

    /** called every client tick while the app is open (even when the phone is in the hand) */
    public void tick() {}

    /**
     * @param mx mouse x in phone units, or -1 when there is no cursor (phone held, not in use)
     */
    public abstract void render(G g, int mx, int my, float partialTick);

    public boolean mouseClicked(double x, double y, int button) { return false; }

    public boolean mouseDragged(double x, double y, double dx, double dy) { return false; }

    public boolean mouseReleased(double x, double y, int button) { return false; }

    public boolean mouseScrolled(double x, double y, double amount) { return false; }

    /** GLFW key code */
    public boolean keyPressed(int key, int modifiers) { return false; }

    public boolean charTyped(char c) { return false; }

    /** handle an in-app back step; return false to leave the app */
    public boolean back() { return false; }

    /** true if the status bar text should be white (dark app background) */
    public boolean lightStatusBar() { return dev.phonemod.phone.ui.Theme.dark(); }

    /** the plain colour the app's card shows while it zooms open or closed */
    public int splashColor() { return dev.phonemod.phone.ui.Theme.bg(); }

    /** true to draw over the status bar area too */
    public boolean fullscreen() { return false; }

    /** true if this app currently wants keyboard focus (typing), so phone shortcuts are ignored */
    public boolean typing() { return false; }

    /**
     * Apps that can be used sideways return true. While the landscape key is on and this app is
     * showing, the phone turns in your hand and the app gets a wide screen: {@link G#W} x {@link G#H}
     * become 380 x 180 (read them every frame instead of assuming 180 x 380).
     */
    public boolean supportsLandscape() { return false; }

    /**
     * Keys pressed while the phone is in the hand (not in use). Only games want this; return true
     * from {@link #wantsHeldKeys()} and you'll get arrow keys and space here.
     */
    public boolean wantsHeldKeys() { return false; }

    public void heldKey(int key) {}
}
