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
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(4);
            mc.options.simulationDistance().set(5);
        });
        try (TestSingleplayerContext sp = ctx.worldBuilder()
                .adjustSettings(s -> {
                    for (var e : s.getNormalPresetList()) {
                        if (e.preset() != null && e.preset().is(WorldPresets.FLAT)) s.setWorldType(e);
                    }
                    for (var e : s.getAltPresetList()) {
                        if (e.preset() != null && e.preset().is(WorldPresets.FLAT)) s.setWorldType(e);
                    }
                })
                .create()) {
            sp.getClientWorld().waitForChunksRender();
            ctx.runOnClient(mc -> {
                mc.options.hideGui = false;
                Settings.get().relay = "127.0.0.1:25590";
                Settings.get().save();
                RelayClient.get().reconnect();
            });
            ctx.waitFor(mc -> RelayClient.get().connected(), 600);
            log(ctx, "relay connected");

            // phone in the hand
            ctx.runOnClient(mc -> Phone.get().takeOut());
            ctx.waitTicks(20);
            shot(ctx, "01_held_lock");

            ctx.runOnClient(mc -> { Phone.get().focus(); Phone.get().unlock(); });
            ctx.waitTicks(20);
            shot(ctx, "02_home");

            // add Notch; the scripted player accepts and texts back
            ctx.runOnClient(mc -> Net.addContact("Notch"));
            ctx.waitFor(mc -> PhoneData.get().contacts.containsKey(BOB), 400);
            log(ctx, "contact added");
            ctx.runOnClient(mc -> Phone.get().open("contacts"));
            ctx.waitTicks(40); // faces download
            shot(ctx, "03_contacts");

            ctx.waitFor(mc -> PhoneData.get().thread(BOB, null).messages.size() >= 2, 400);
            ctx.runOnClient(mc -> {
                Phone.get().open("messages");
                MessagesApp.INSTANCE.openThread(BOB);
                Net.sendText(BOB, "yo it's me on the phone mod");
            });
            ctx.waitFor(mc -> PhoneData.get().thread(BOB, null).messages.size() >= 4, 400);
            ctx.waitTicks(30);
            shot(ctx, "04_messages");

            ctx.runOnClient(mc -> {
                Phone.get().open("contacts");
                ContactsApp.INSTANCE.showPerson(BOB);
            });
            ctx.waitTicks(10);
            shot(ctx, "05_contact_card");

            // Notch calls us
            ctx.runOnClient(mc -> Net.sendText(BOB, "call me"));
            ctx.waitFor(mc -> CallManager.get().state() == CallManager.State.INCOMING, 400);
            ctx.waitTicks(10);
            shot(ctx, "06_incoming_call");
            ctx.runOnClient(mc -> CallManager.get().answer());
            ctx.waitFor(mc -> CallManager.get().state() == CallManager.State.ACTIVE, 200);
            ctx.waitTicks(60);
            shot(ctx, "07_facetime_active");
            ctx.runOnClient(mc -> CallManager.get().toggleCamera());
            ctx.waitTicks(40);
            shot(ctx, "08_facetime_camera_on");
            ctx.runOnClient(mc -> { Phone.get().goHome(); });
            ctx.waitTicks(10);
            shot(ctx, "09_home_during_call");
            ctx.runOnClient(mc -> CallManager.get().hangUp());
            ctx.waitTicks(50);

            // camera + photos
            ctx.runOnClient(mc -> Phone.get().open("camera"));
            ctx.waitTicks(30);
            shot(ctx, "10_camera");
            ctx.runOnClient(mc -> Phone.get().current().keyPressed(GLFW.GLFW_KEY_SPACE, 0));
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> Phone.get().open("photos"));
            ctx.waitTicks(20);
            shot(ctx, "11_photos");
            ctx.runOnClient(mc -> Phone.get().open("phone"));
            ctx.waitTicks(10);
            shot(ctx, "12_recents");

            ctx.runOnClient(mc -> Phone.get().open("settings"));
            ctx.waitTicks(10);
            shot(ctx, "13_settings");

            // App Store + Rail Runners
            ctx.runOnClient(mc -> Phone.get().open("appstore"));
            ctx.waitTicks(10);
            shot(ctx, "14_appstore");
            ctx.runOnClient(mc -> {
                Settings.get().installed.add("railrunners");
                Phone.get().goHome();
            });
            ctx.waitTicks(10);
            shot(ctx, "15_home_with_game");
            ctx.runOnClient(mc -> Phone.get().open("railrunners"));
            ctx.waitTicks(20);
            shot(ctx, "16_railrunners_title");
            ctx.runOnClient(mc -> Phone.get().current().keyPressed(GLFW.GLFW_KEY_UP, 0));
            ctx.waitTicks(25);
            ctx.runOnClient(mc -> Phone.get().current().keyPressed(GLFW.GLFW_KEY_LEFT, 0));
            ctx.waitTicks(15);
            shot(ctx, "17_railrunners_playing");
            ctx.runOnClient(mc -> Phone.get().current().keyPressed(GLFW.GLFW_KEY_UP, 0));
            ctx.waitTicks(6);
            shot(ctx, "18_railrunners_jump");
            ctx.runOnClient(mc -> mc.setScreen(null));
            ctx.waitTicks(20);
            shot(ctx, "19_railrunners_held");
            ctx.waitTicks(200);
            shot(ctx, "20_railrunners_later");

            // put away, get a text: banner on the HUD
            ctx.runOnClient(mc -> { Phone.get().goHome(); Phone.get().putAway(); Net.sendText(BOB, "ping me"); });
            ctx.waitFor(mc -> !Phone.get().hudBanners().isEmpty(), 400);
            ctx.waitTicks(8);
            shot(ctx, "21_hud_banner");

            // dark mode
            ctx.runOnClient(mc -> {
                Settings.get().darkMode = true;
                Phone.get().focus();
                Phone.get().unlock();
                Phone.get().open("messages");
                MessagesApp.INSTANCE.openThread(BOB);
            });
            ctx.waitTicks(20);
            shot(ctx, "22_dark_messages");
            ctx.runOnClient(mc -> { MessagesApp.INSTANCE.back(); });
            ctx.waitTicks(5);
            shot(ctx, "23_dark_list");
            ctx.runOnClient(mc -> { Settings.get().darkMode = false; Settings.get().caseColor = 0xFF2F5BD3; Phone.get().lock(); });
            ctx.waitTicks(10);
            shot(ctx, "24_lock_blue_case");
            ctx.runOnClient(mc -> Phone.get().putAway());
            ctx.waitTicks(10);
        }
    }

    private static void shot(ClientGameTestContext ctx, String name) {
        ctx.takeScreenshot(name);
    }

    private static void log(ClientGameTestContext ctx, String s) {
        System.out.println("[phone-test] " + s);
    }

    @SuppressWarnings("unused")
    private static App none() { return null; }
}
