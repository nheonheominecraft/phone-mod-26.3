package dev.phonemod.phone.test;

import dev.phonemod.phone.Phone;
import dev.phonemod.phone.api.App;
import dev.phonemod.phone.apps.ContactsApp;
import dev.phonemod.phone.apps.MessagesApp;
import dev.phonemod.phone.call.CallManager;
import dev.phonemod.phone.data.PhoneData;
import dev.phonemod.phone.data.Settings;
import dev.phonemod.phone.net.Net;
import dev.phonemod.phone.net.RelayClient;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.lwjgl.glfw.GLFW;

/**
 * Drives the phone in a real client against a local relay and a scripted second player
 * ("Notch", see ci/bob.py), taking screenshots along the way.
 */
public final class PhoneClientTest implements FabricClientGameTest {
    static final String BOB = "069a79f4-44e9-4726-a5be-fca90e38aaf5";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Boolean.getBoolean("phone.disable")) {
            // comparison run: does a world load at all on this machine without the phone mod running?
            // the test framework gives up on loading a world after 1200 ticks, which this slow machine
        // needs more than; keep waiting ourselves
        try {
            ctx.worldBuilder()
                .adjustSettings(st -> {
                    for (var e : st.getNormalPresetList())
                        if (e.preset() != null && e.preset().is(WorldPresets.FLAT)) st.setWorldType(e);
                    for (var e : st.getAltPresetList())
                        if (e.preset() != null && e.preset().is(WorldPresets.FLAT)) st.setWorldType(e);
                })
                .create();
        } catch (AssertionError e) {
            log("world still loading, waiting longer");
        }
        ctx.waitFor(mc -> mc.level != null && mc.player != null && mc.screen == null, 20 * 60 * 10);
        log("world loaded");
        ctx.waitTicks(100);
        ctx.runOnClient(mc -> {
            mc.options.hideGui = false;
            mc.player.setYRot(30);
            mc.player.setXRot(10);
            Settings.get().caseColor = 0xFFD8202A;
            Settings.get().wallpaper = "w:meadow";
        });
        ctx.waitTicks(20);
        shot(ctx, "30_world_no_phone");
        ctx.runOnClient(mc -> Phone.get().takeOut());
        ctx.waitTicks(30);
        shot(ctx, "31_held_lock");
        ctx.runOnClient(mc -> { Phone.get().unlock(); Phone.get().goHome(); });
        ctx.waitTicks(10);
        shot(ctx, "32_held_home");
        ctx.runOnClient(mc -> Phone.get().open("railrunners"));
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> Phone.get().current().keyPressed(GLFW.GLFW_KEY_UP, 0));
        ctx.waitTicks(30);
        shot(ctx, "33_held_railrunners");
        ctx.runOnClient(mc -> { Phone.get().goHome(); Phone.get().focus(); });
        ctx.waitTicks(4);
        shot(ctx, "34_raising");
        ctx.waitTicks(20);
        shot(ctx, "35_focus_home");
        ctx.runOnClient(mc -> { Phone.get().open("messages"); MessagesApp.INSTANCE.openThread(BOB); });
        ctx.waitTicks(20);
        shot(ctx, "36_focus_messages");
        ctx.runOnClient(mc -> { Phone.get().open("camera"); });
        ctx.waitTicks(30);
        shot(ctx, "37_focus_camera");
        ctx.runOnClient(mc -> { Phone.get().goHome(); mc.setScreen(null); Settings.get().caseColor = 0xFF2F5BD3; });
        ctx.waitTicks(20);
        shot(ctx, "38_held_blue");
        ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
        ctx.waitTicks(20);
        shot(ctx, "39_third_person");
        ctx.runOnClient(mc -> { mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON); Phone.get().putAway(); Net.sendText(BOB, "ping me"); });
        ctx.waitFor(mc -> !Phone.get().hudBanners().isEmpty(), 400);
        ctx.waitTicks(8);
        shot(ctx, "40_hud_banner");
    }

    private static void shot(ClientGameTestContext ctx, String name) {
        ctx.takeScreenshot(name);
    }

    private static void log(String s) {
        System.out.println("[phone-test] " + s);
    }

    @SuppressWarnings("unused")
    private static App none() { return null; }
}
