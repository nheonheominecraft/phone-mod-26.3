package dev.phonemod.phone;

import dev.phonemod.phone.render.PhoneHand;

import com.mojang.blaze3d.platform.InputConstants;
import dev.phonemod.phone.api.App;
import dev.phonemod.phone.apps.*;
import dev.phonemod.phone.call.CallManager;
import dev.phonemod.phone.data.Settings;
import dev.phonemod.phone.media.ViewCapture;
import dev.phonemod.phone.net.Net;
import dev.phonemod.phone.net.RelayClient;
import dev.phonemod.phone.ui.G;
import dev.phonemod.phone.ui.PhoneRenderer;
import dev.phonemod.phone.ui.PhoneScreen;
import dev.phonemod.phone.ui.Theme;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import dev.phonemod.phone.net.PhoneSeen;
import dev.phonemod.phone.render.PhoneLayer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

import java.util.UUID;

public final class PhoneMod implements ClientModInitializer {
    public static KeyMapping PHONE_KEY, USE_KEY, CURSOR_KEY, POINTER_KEY;
    private static final int[] HELD_KEYS = {GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN};
    private static final boolean[] heldDown = new boolean[HELD_KEYS.length];
    private static int statusTimer;

    @Override
    public void onInitializeClient() {
        if (Boolean.getBoolean("phone.disable")) return; // only used by the CI comparison run
        KeyMapping.Category cat = KeyMapping.Category.register(Ids.of("phone"));
        PHONE_KEY = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.phone.toggle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, cat));
        USE_KEY = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.phone.use", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, cat));
        CURSOR_KEY = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.phone.cursor", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT, cat));
        POINTER_KEY = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.phone.pointer", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, cat));

        Phone p = Phone.get();
        p.register(new PhoneApp(false), false);
        p.register(new MessagesApp(), false);
        p.register(new CameraApp(), false);
        p.register(new SettingsApp(), false);
        p.register(new PhoneApp(true), false);
        p.register(new ContactsApp(), false);
        p.register(new PhotosApp(), false);
        p.register(new AppStoreApp(), false);
        p.register(new dev.phonemod.phone.apps.ClockApp(), false);
        p.register(new dev.phonemod.phone.apps.WeatherApp(), false);
        p.register(new dev.phonemod.phone.apps.NotesApp(), false);

        RelayClient.get().setListener(f -> { PhoneSeen.handle(f); dev.phonemod.phone.net.Nearby.handle(f); Net.handle(f); });
        ClientLifecycleEvents.CLIENT_STARTED.register(mc -> RelayClient.get().start());
        ClientTickEvents.END_CLIENT_TICK.register(PhoneMod::tick);

        HudElementRegistry.addLast(Ids.of("phone"), PhoneMod::renderHud);
        // no crosshair over the phone while you're using it with the mouse
        HudElementRegistry.replaceElement(net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements.CROSSHAIR, old -> (g, d) -> {
            if (!(Minecraft.getInstance().screen instanceof dev.phonemod.phone.ui.PhoneScreen)) old.render(g, d);
        });
        AutoTest.init();

        // a phone in the hand of every player who has theirs out
        LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
            if (renderer instanceof AvatarRenderer<?> avatar) registerLayer(helper, avatar);
        });
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void registerLayer(LivingEntityFeatureRendererRegistrationCallback.RegistrationHelper helper, AvatarRenderer<?> avatar) {
        helper.register(new PhoneLayer((RenderLayerParent) avatar));
    }

    private static int lastHurt;

    private static void tick(Minecraft mc) {
        Phone phone = Phone.get();
        dev.phonemod.phone.apps.ClockApp.globalTick();
        dev.phonemod.phone.render.Flashlight.tick();
        // getting hit makes you drop the phone back in your pocket (can be turned off in Settings)
        if (mc.player != null) {
            int hurt = mc.player.hurtTime;
            if (hurt > lastHurt && phone.mode() != Phone.Mode.AWAY && dev.phonemod.phone.data.Settings.get().putAwayWhenHit) phone.putAway();
            lastHurt = hurt;
        }
        while (PHONE_KEY.consumeClick()) {
            if (phone.mode() == Phone.Mode.AWAY) phone.takeOut(); else phone.putAway();
        }
        while (POINTER_KEY.consumeClick()) {
            var st = dev.phonemod.phone.data.Settings.get();
            st.secondCursor = !st.secondCursor;
            st.save();
        }
        while (CURSOR_KEY.consumeClick()) {
            if (phone.mode() != Phone.Mode.AWAY) phone.cursor();
        }
        while (USE_KEY.consumeClick()) {
            if (CallManager.get().state() == CallManager.State.INCOMING) {
                CallManager.get().answer();
            } else {
                phone.focus();
            }
        }

        // arrow keys for games while the phone is just in your hand
        if (phone.mode() == Phone.Mode.HELD && mc.screen == null) {
            App app = phone.current();
            for (int i = 0; i < HELD_KEYS.length; i++) {
                boolean down = InputConstants.isKeyDown(mc.getWindow(), HELD_KEYS[i]);
                if (down && !heldDown[i] && app.wantsHeldKeys()) app.heldKey(HELD_KEYS[i]);
                heldDown[i] = down;
            }
        }

        CallManager.get().tick();
        phone.tick();
        PhoneSeen.tick();

        if (++statusTimer >= 100) {
            statusTimer = 0;
            String status = null;
            if (Settings.get().shareServer) {
                if (mc.getCurrentServer() != null) status = "Playing on " + mc.getCurrentServer().ip;
                else if (mc.hasSingleplayerServer()) status = "Playing singleplayer";
                else status = "In the menus";
            }
            RelayClient.get().setStatus(status);
        }
    }

    private static void renderHud(GuiGraphics g, DeltaTracker delta) {
        Phone phone = Phone.get();
        // looking at yourself in third person with your phone out: the view darkens around the edges
        net.minecraft.client.Minecraft mcv = net.minecraft.client.Minecraft.getInstance();
        if (phone.mode() != Phone.Mode.AWAY && !mcv.options.getCameraType().isFirstPerson()) {
            g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, Ids.of("textures/ui/vignette.png"), 0, 0, 0, 0,
                g.guiWidth(), g.guiHeight(), 256, 256, 256, 256);
        }
        if (PhoneHand.overlay()) PhoneHand.renderFlat(g, delta.getGameTimeDeltaPartialTick(false));
        if (phone.mode() == Phone.Mode.AWAY) PhoneRenderer.renderHudBanners(g);
        incomingCallHud(g, g.guiWidth());
    }

    private static void incomingCallHud(GuiGraphics gg, int w) {
        CallManager cm = CallManager.get();
        if (cm.state() != CallManager.State.INCOMING || Phone.get().mode() == Phone.Mode.FOCUS) return;
        var pose = gg.pose();
        pose.pushMatrix();
        pose.translate(w / 2f - 90, 6);
        G g = new G(gg, 1f);
        g.round(0, 0, 180, 34, 12, 0xF0101012);
        g.face(UUID.fromString(cm.peer()), cm.peerName(), 7, 6, 22);
        g.text(g.ellipsize(cm.peerName(), 110, 0.85f), 35, 7, 0xFFFFFFFF, 0.85f);
        g.text((cm.video() ? "FaceTime" : "Call") + " - press " + USE_KEY.getTranslatedKeyMessage().getString() + " to answer",
            35, 19, Theme.GREEN, 0.6f);
        pose.popMatrix();
    }
}
