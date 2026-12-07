package dev.phonemod.phone.api;

import dev.phonemod.phone.Phone;

import java.util.UUID;

/** What other mods use to put apps on the phone. */
public final class PhoneApi {
    private PhoneApi() {}

    /**
     * @param fromAppStore true: the app shows up in the App Store and must be installed with "Get";
     *                     false: it's on the home screen from the start
     */
    public static void registerApp(App app, boolean fromAppStore) {
        Phone.get().register(app, fromAppStore);
    }

    /** show a notification banner on the phone (and on screen if the phone is away) */
    public static void notify(String title, String body, UUID face, String appId, Runnable onClick) {
        Phone.get().notify(title, body, face, appId, onClick);
    }

    public static boolean isAppOpen(App app) { return Phone.get().isOpen(app); }

    public static boolean phoneInHand() { return Phone.get().mode() != Phone.Mode.AWAY; }

    public static boolean phoneInUse() { return Phone.get().mode() == Phone.Mode.FOCUS; }

    /** the signed-in player's UUID */
    public static UUID me() { return net.minecraft.client.Minecraft.getInstance().getUser().getProfileId(); }
}
