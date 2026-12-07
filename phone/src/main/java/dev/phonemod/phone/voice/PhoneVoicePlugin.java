package dev.phonemod.phone.voice;

import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.ClientSoundEvent;
import de.maxhenkel.voicechat.api.events.ClientVoicechatConnectionEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;

/**
 * Simple Voice Chat plugin (loaded by SVC through the "voicechat" entrypoint, only if SVC is installed).
 * Hands your microphone audio to the phone while you're in a call.
 */
public final class PhoneVoicePlugin implements VoicechatPlugin {
    @Override
    public String getPluginId() { return "phone"; }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(ClientSoundEvent.class, e -> VoiceBridge.micAudio(e.getRawAudio()));
        registration.registerEvent(ClientVoicechatConnectionEvent.class, e -> VoiceBridge.setConnected(e.isConnected()));
    }
}
