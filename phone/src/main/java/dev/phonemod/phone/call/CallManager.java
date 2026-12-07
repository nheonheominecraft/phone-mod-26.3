package dev.phonemod.phone.call;

import com.google.gson.JsonObject;
import dev.phonemod.phone.Phone;
import dev.phonemod.phone.apps.CallApp;
import dev.phonemod.phone.data.PhoneData;
import dev.phonemod.phone.media.DynImage;
import dev.phonemod.phone.media.Images;
import dev.phonemod.phone.media.ViewCapture;
import dev.phonemod.phone.net.Frames;
import dev.phonemod.phone.net.RelayClient;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;

import java.util.UUID;

/** One phone/FaceTime call at a time. Game thread unless noted. */
public final class CallManager {
    public enum State { IDLE, OUTGOING, INCOMING, ACTIVE, ENDED }

    private static final CallManager INSTANCE = new CallManager();
    public static CallManager get() { return INSTANCE; }

    public static final int VIDEO_W = 144, VIDEO_H = 256;

    private State state = State.IDLE;
    private String callId, peer, peerName;
    private boolean video, incoming;
    private long started, stateSince;
    private String endText;

    // controls
    private boolean muted, speaker, camOn, front;
    private boolean peerCam, peerMuted;
    private CameraType savedCamera;

    // media
    private ViewCapture.Feed feed;
    private AudioIO audio;
    private final DynImage remote = new DynImage("call_remote");
    private final DynImage self = new DynImage("call_self");
    private volatile Images.Pixels pendingRemote, pendingSelf;
    private volatile long lastRemoteFrame;
    private int ringTicks;

    private CallManager() {
        RelayClient.get().setMediaSink(this::media);
    }

    // ---------- queries for the UI ----------

    public State state() { return state; }
    public boolean inCall() { return state == State.ACTIVE; }
    public boolean busy() { return state != State.IDLE; }
    public String peer() { return peer; }
    public String peerName() { return peerName; }
    public boolean video() { return video; }
    public boolean incoming() { return incoming; }
    public boolean muted() { return muted; }
    public boolean speaker() { return speaker; }
    public boolean camOn() { return camOn; }
    public boolean front() { return front; }
    public boolean peerCam() { return peerCam && System.currentTimeMillis() - lastRemoteFrame < 3000; }
    public boolean peerMuted() { return peerMuted; }
    public String endText() { return endText; }
    public String micProblem() { return audio == null ? null : audio.micProblem(); }

    public String durationText() {
        if (state != State.ACTIVE) return "";
        long s = (System.currentTimeMillis() - started) / 1000;
        return String.format("%d:%02d", s / 60, s % 60);
    }

    /** remote video texture, uploading any new frame first (render thread) */
    public DynImage remoteVideo() {
        Images.Pixels p = pendingRemote;
        if (p != null) { pendingRemote = null; remote.set(p.argb(), p.w(), p.h()); }
        return remote.ready() ? remote : null;
    }

    public DynImage selfVideo() {
        Images.Pixels p = pendingSelf;
        if (p != null) { pendingSelf = null; self.set(p.argb(), p.w(), p.h()); }
        return self.ready() && camOn ? self : null;
    }

    // ---------- actions ----------

    public void call(String uuid, String name, boolean withVideo) {
        if (state != State.IDLE && state != State.ENDED) return;
        reset();
        callId = UUID.randomUUID().toString();
        peer = uuid;
        peerName = name;
        video = withVideo;
        incoming = false;
        camOn = withVideo;
        setState(State.OUTGOING);
        JsonObject o = RelayClient.msg("call");
        o.addProperty("to", uuid);
        o.addProperty("callId", callId);
        o.addProperty("video", withVideo);
        showCallApp(true);
        if (!RelayClient.get().send(o, null)) end("No connection", false);
    }

    public void answer() {
        if (state != State.INCOMING) return;
        JsonObject o = RelayClient.msg("answer");
        o.addProperty("callId", callId);
        RelayClient.get().send(o, null);
        camOn = video;
        showCallApp(true);
    }

    public void decline() {
        if (state == State.INCOMING) {
            JsonObject o = RelayClient.msg("decline_call");
            o.addProperty("callId", callId);
            RelayClient.get().send(o, null);
            log(true, false, 0);
            end("Declined", true);
        } else {
            hangUp();
        }
    }

    public void hangUp() {
        if (state == State.IDLE || state == State.ENDED) return;
        JsonObject o = RelayClient.msg("hangup");
        o.addProperty("callId", callId);
        RelayClient.get().send(o, null);
        if (state == State.ACTIVE) log(incoming, false, (int) ((System.currentTimeMillis() - started) / 1000));
        else log(incoming, false, 0);
        end(state == State.ACTIVE ? "Call ended" : "Cancelled", true);
    }

    public void toggleMute() { muted = !muted; if (audio != null) audio.setMuted(muted); sendState(); }

    public void toggleSpeaker() { speaker = !speaker; if (audio != null) audio.setVolume(speaker ? 1.8f : 1f); }

    public void toggleCamera() {
        camOn = !camOn;
        if (state == State.ACTIVE) updateFeed();
        applyCameraView();
        sendState();
    }

    public void flip() {
        front = !front;
        applyCameraView();
    }

    // ---------- relay events ----------

    public void handle(Frames.Frame f) {
        String id = f.str("callId");
        switch (f.type()) {
            case "ring" -> {
                if (state != State.IDLE && state != State.ENDED) return; // relay already stops this
                reset();
                callId = id;
                peer = f.str("from");
                peerName = f.str("fromName");
                video = f.bool("video");
                incoming = true;
                setState(State.INCOMING);
                Phone p = Phone.get();
                if (p.mode() != Phone.Mode.AWAY) p.open(CallApp.INSTANCE);
            }
            case "ringing" -> {}
            case "answered" -> {
                if (!id.equals(callId)) return;
                setState(State.ACTIVE);
                started = System.currentTimeMillis();
                startMedia();
            }
            case "call_fail" -> {
                if (!id.equals(callId)) return;
                String r = f.str("reason");
                String text = switch (r == null ? "" : r) {
                    case "offline" -> peerName + " is offline";
                    case "busy" -> peerName + " is on another call";
                    case "not_contact" -> "Not in your contacts";
                    default -> "Call failed";
                };
                log(false, false, 0);
                end(text, true);
            }
            case "hangup" -> {
                if (!id.equals(callId)) return;
                String r = f.str("reason");
                if (state == State.INCOMING) log(true, true, 0);
                else if (state == State.ACTIVE) log(incoming, false, (int) ((System.currentTimeMillis() - started) / 1000));
                else log(incoming, false, 0);
                String text = switch (r == null ? "" : r) {
                    case "declined" -> "Declined";
                    case "missed" -> incoming ? "Missed call" : "No answer";
                    case "disconnected" -> "Call lost";
                    case "cancelled" -> "Missed call";
                    default -> "Call ended";
                };
                if (state == State.INCOMING && incoming) {
                    String who = peerName, from = peer;
                    Phone.get().notify(who, "Missed " + (video ? "FaceTime" : "call"), UUID.fromString(from), "phone",
                        () -> Phone.get().open("phone"));
                }
                end(text, false);
            }
            case "cstate" -> {
                if (!id.equals(callId)) return;
                peerCam = f.bool("cam");
                peerMuted = f.bool("mute");
            }
            default -> {}
        }
    }

    public void relayLost() {
        if (state == State.ACTIVE || state == State.OUTGOING || state == State.INCOMING) end("Call lost", false);
    }

    /** media frames, on the network thread */
    private void media(Frames.Frame f) {
        String id = f.str("callId");
        if (id == null || !id.equals(callId) || state != State.ACTIVE) return;
        if (f.type().equals("a")) {
            AudioIO a = audio;
            if (a != null) a.play(f.data());
        } else if (f.type().equals("v")) {
            byte[] jpg = f.data();
            Images.WORKER.submit(() -> {
                try {
                    pendingRemote = Images.pixels(Images.decode(jpg));
                    lastRemoteFrame = System.currentTimeMillis();
                } catch (Exception ignored) {}
            });
        }
    }

    // ---------- internals ----------

    public void tick() {
        if (state == State.INCOMING) {
            if (ringTicks++ % 40 == 0) ring(true);
        } else if (state == State.OUTGOING) {
            if (ringTicks++ % 60 == 0) ring(false);
        } else if (state == State.ENDED) {
            if (System.currentTimeMillis() - stateSince > 1800) {
                state = State.IDLE;
                if (Phone.get().current() == CallApp.INSTANCE) Phone.get().back();
            }
        }
        if (state == State.ACTIVE && camOn && front) {
            // keep the selfie view if something else switched it
            Minecraft mc = Minecraft.getInstance();
            if (mc.options.getCameraType() != CameraType.THIRD_PERSON_FRONT) mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
        }
    }

    private void ring(boolean in) {
        if (in) {
            Phone.playSound(SoundEvents.NOTE_BLOCK_BELL.value(), 1.0f, 0.8f);
            Phone.playSound(SoundEvents.NOTE_BLOCK_BELL.value(), 1.26f, 0.8f);
        } else {
            Phone.playSound(SoundEvents.NOTE_BLOCK_PLING.value(), 0.7f, 0.25f);
        }
    }

    private void setState(State s) {
        state = s;
        stateSince = System.currentTimeMillis();
        ringTicks = 0;
    }

    private void showCallApp(boolean focus) {
        Phone p = Phone.get();
        if (focus) p.focus();
        p.open(CallApp.INSTANCE);
    }

    private void startMedia() {
        audio = new AudioIO(pcm -> {
            JsonObject o = RelayClient.msg("a");
            o.addProperty("callId", callId);
            RelayClient.get().send(o, pcm);
        });
        audio.setMuted(muted);
        audio.setVolume(speaker ? 1.8f : 1f);
        audio.start();
        updateFeed();
        applyCameraView();
        sendState();
    }

    private void updateFeed() {
        if (camOn && feed == null) {
            final String id = callId;
            feed = ViewCapture.open(VIDEO_W, VIDEO_H, 6, px -> {
                pendingSelf = px;
                try {
                    byte[] jpg = Images.jpeg(Images.fromPixels(px.argb(), px.w(), px.h()), 0.55f);
                    JsonObject o = RelayClient.msg("v");
                    o.addProperty("callId", id);
                    RelayClient.get().send(o, jpg);
                } catch (Exception ignored) {}
            });
        } else if (!camOn && feed != null) {
            ViewCapture.close(feed);
            feed = null;
        }
    }

    private void applyCameraView() {
        Minecraft mc = Minecraft.getInstance();
        boolean wantSelfie = state == State.ACTIVE && camOn && front;
        if (wantSelfie) {
            if (savedCamera == null) savedCamera = mc.options.getCameraType();
            mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
        } else if (savedCamera != null) {
            mc.options.setCameraType(savedCamera);
            savedCamera = null;
        }
    }

    private void sendState() {
        if (state != State.ACTIVE) return;
        JsonObject o = RelayClient.msg("cstate");
        o.addProperty("callId", callId);
        o.addProperty("cam", camOn);
        o.addProperty("mute", muted);
        RelayClient.get().send(o, null);
    }

    private void end(String text, boolean local) {
        endText = text;
        ViewCapture.close(feed);
        feed = null;
        if (audio != null) { audio.stop(); audio = null; }
        State before = state;
        setState(State.ENDED);
        applyCameraView();
        if (before == State.INCOMING && !local && Phone.get().current() != CallApp.INSTANCE) state = State.IDLE;
    }

    private void reset() {
        muted = speaker = front = peerCam = peerMuted = false;
        camOn = false;
        endText = null;
        pendingRemote = pendingSelf = null;
        lastRemoteFrame = 0;
        remote.release();
        self.release();
    }

    private boolean logged;

    private void log(boolean wasIncoming, boolean missed, int seconds) {
        if (peer == null) return;
        PhoneData.CallEntry e = new PhoneData.CallEntry();
        e.uuid = peer;
        e.name = peerName;
        e.ts = System.currentTimeMillis();
        e.incoming = wasIncoming;
        e.video = video;
        e.missed = missed;
        e.seconds = seconds;
        PhoneData.get().logCall(e);
        logged = true;
    }
}
