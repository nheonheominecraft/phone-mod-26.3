package dev.phonemod.phone.voice;

import java.util.function.Consumer;

/**
 * The only class the rest of the mod touches for voice. It has no Simple Voice Chat imports,
 * so the phone works without that mod; {@link PhoneVoicePlugin} feeds it when SVC is present.
 */
public final class VoiceBridge {
    private static volatile Consumer<short[]> sink;
    private static volatile long lastAudio;
    private static volatile boolean connected;

    private VoiceBridge() {}

    public static void setSink(Consumer<short[]> s) { sink = s; }

    /** Simple Voice Chat is installed and connected to a voice server */
    public static boolean active() {
        return connected || System.currentTimeMillis() - lastAudio < 1500;
    }

    public static void setConnected(boolean c) { connected = c; }

    /** called by the plugin with 48 kHz mic audio while you're talking */
    public static void micAudio(short[] pcm) {
        lastAudio = System.currentTimeMillis();
        Consumer<short[]> s = sink;
        if (s != null) s.accept(pcm);
    }
}
