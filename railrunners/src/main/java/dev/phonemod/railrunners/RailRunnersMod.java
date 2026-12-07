package dev.phonemod.railrunners;

import dev.phonemod.phone.api.PhoneApi;
import net.fabricmc.api.ClientModInitializer;

/** Puts Rail Runners in the phone's App Store. */
public final class RailRunnersMod implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        PhoneApi.registerApp(new RailRunnersApp(), true);
    }
}
