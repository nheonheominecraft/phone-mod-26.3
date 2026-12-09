package dev.phonemod.phone.call;

import dev.phonemod.phone.data.Settings;
import dev.phonemod.phone.voice.VoiceBridge;

import javax.sound.sampled.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Call audio. We send 24 kHz mono 16-bit PCM in 20 ms chunks (960 bytes); older phones sent 16 kHz,
 * which is converted on arrival.
 * The microphone comes from Simple Voice Chat when it's installed and connected (so its
 * push-to-talk, mic choice and noise suppression apply); otherwise we open the mic ourselves.
 */
public final class AudioIO {
    public static final int RATE = 24000;
    public static final int CHUNK = 960;
    private static final AudioFormat FORMAT = new AudioFormat(RATE, 16, 1, true, false);
    /** sound cards nearly always take 48 kHz; 24 kHz isn't supported everywhere */
    private static final AudioFormat HW = new AudioFormat(48000, 16, 1, true, false);

    private volatile boolean running;
    private volatile boolean muted;
    private volatile float volume = 1f;
    private Thread micThread, playThread;
    private final ArrayBlockingQueue<byte[]> playQueue = new ArrayBlockingQueue<>(40);
    private final Consumer<byte[]> sender;
    private volatile String micProblem;

    public AudioIO(Consumer<byte[]> sender) { this.sender = sender; }

    public void setMuted(boolean m) { muted = m; }
    public void setVolume(float v) { volume = v; }
    public String micProblem() { return micProblem; }

    public void start() {
        if (running) return;
        running = true;
        VoiceBridge.setSink(this::fromVoiceChat);
        micThread = new Thread(this::micLoop, "phone-mic");
        micThread.setDaemon(true);
        micThread.start();
        playThread = new Thread(this::playLoop, "phone-speaker");
        playThread.setDaemon(true);
        playThread.start();
    }

    public void stop() {
        running = false;
        VoiceBridge.setSink(null);
        if (micThread != null) micThread.interrupt();
        if (playThread != null) playThread.interrupt();
        playQueue.clear();
    }

    /** 48 kHz mono samples from Simple Voice Chat (20 ms = 960 samples) */
    private void fromVoiceChat(short[] pcm48) {
        if (!running || muted) return;
        // 48 kHz -> 24 kHz with a small low-pass (average of 3 around each kept sample)
        int n = pcm48.length / 2;
        byte[] out = new byte[n * 2];
        for (int i = 0; i < n; i++) {
            int c = i * 2;
            int a = pcm48[Math.max(0, c - 1)], b = pcm48[c], d = pcm48[Math.min(pcm48.length - 1, c + 1)];
            int s = (a + 2 * b + d) / 4;
            out[i * 2] = (byte) s;
            out[i * 2 + 1] = (byte) (s >> 8);
        }
        sender.accept(out);
    }

    private void micLoop() {
        TargetDataLine line = null;
        try {
            long gateUntil = 0;
            byte[] hw = new byte[CHUNK * 2];
            byte[] buf = new byte[CHUNK];
            byte[] prev = null; // one chunk of pre-roll so word starts aren't clipped
            while (running) {
                if (VoiceBridge.active()) {
                    // Simple Voice Chat is feeding us; release our own mic
                    if (line != null) { line.stop(); line.close(); line = null; }
                    Thread.sleep(100);
                    continue;
                }
                if (line == null) {
                    try {
                        line = AudioSystem.getTargetDataLine(HW);
                        line.open(HW, CHUNK * 16);
                        line.start();
                        micProblem = null;
                    } catch (Exception e) {
                        micProblem = "No microphone";
                        line = null;
                        Thread.sleep(2000);
                        continue;
                    }
                }
                int read = line.read(hw, 0, hw.length);
                if (read < hw.length || muted) continue;
                buf = halve(hw);
                // simple voice gate so we don't stream room noise
                long sum = 0;
                for (int i = 0; i < buf.length; i += 2) {
                    int s = (short) ((buf[i] & 255) | (buf[i + 1] << 8));
                    sum += (long) s * s;
                }
                double rms = Math.sqrt(sum / (buf.length / 2.0));
                long now = System.currentTimeMillis();
                boolean wasOpen = now < gateUntil;
                if (rms > 160) gateUntil = now + 800;
                if (now < gateUntil) {
                    if (!wasOpen && prev != null) sender.accept(prev);
                    sender.accept(buf.clone());
                }
                prev = buf.clone();
            }
        } catch (InterruptedException ignored) {
        } finally {
            if (line != null) { line.stop(); line.close(); }
        }
    }

    /** a chunk from the other side (any thread), at the sample rate they sent */
    public void play(byte[] pcm, int rate) {
        if (rate != RATE && rate > 0) pcm = resample(pcm, rate, RATE);
        play(pcm);
    }

    private static byte[] resample(byte[] in, int from, int to) {
        int n = in.length / 2, m = (int) ((long) n * to / from);
        byte[] out = new byte[m * 2];
        for (int i = 0; i < m; i++) {
            double pos = (double) i * from / to;
            int i0 = (int) pos, i1 = Math.min(n - 1, i0 + 1);
            double f = pos - i0;
            int s0 = (short) ((in[i0 * 2] & 255) | (in[i0 * 2 + 1] << 8));
            int s1 = (short) ((in[i1 * 2] & 255) | (in[i1 * 2 + 1] << 8));
            int s = (int) Math.round(s0 + (s1 - s0) * f);
            out[i * 2] = (byte) s;
            out[i * 2 + 1] = (byte) (s >> 8);
        }
        return out;
    }

    public void play(byte[] pcm) {
        if (!running) return;
        if (!playQueue.offer(pcm)) {
            playQueue.poll();
            playQueue.offer(pcm);
        }
    }

    private void playLoop() {
        SourceDataLine line = null;
        try {
            line = AudioSystem.getSourceDataLine(HW);
            line.open(HW, CHUNK * 20);
            line.start();
            boolean primed = false;
            int missed = 0;
            byte[] last = null;
            while (running) {
                if (!primed) {
                    // wait until ~100 ms is buffered, so small network hiccups don't cause gaps
                    if (playQueue.size() < 4) { Thread.sleep(5); continue; }
                    primed = true;
                    missed = 0;
                }
                // keep latency bounded: if we fell far behind, skip ahead
                while (playQueue.size() > 12) playQueue.poll();
                byte[] chunk = playQueue.poll(30, TimeUnit.MILLISECONDS);
                if (chunk == null) {
                    // nothing arrived in time: fill with a faded copy of the last chunk instead of a hard gap
                    if (++missed > 8 || last == null) { primed = false; last = null; continue; }
                    chunk = fade(last, 1f - missed / 8f);
                } else {
                    missed = 0;
                    last = chunk;
                }
                // automatic gain: quiet voices are brought up (smoothly), loud ones left alone
                double rms = rms(chunk);
                if (rms > 180) {
                    float want = (float) Math.max(1.0, Math.min(3.5, 3200 / rms));
                    agc += (want - agc) * (want < agc ? 0.5f : 0.08f);
                }
                float v = volume * Settings.get().callVolume * agc;
                if (v != 1f) chunk = fade(chunk, v);
                byte[] out = doubled(chunk);
                line.write(out, 0, out.length);
            }
        } catch (InterruptedException ignored) {
        } catch (Exception e) {
            System.err.println("[phone] speaker failed: " + e);
        } finally {
            if (line != null) { line.drain(); line.close(); }
        }
    }

    private float agc = 1.5f;

    /** 48 kHz -> 24 kHz (average of each pair) */
    private static byte[] halve(byte[] in) {
        int n = in.length / 4;
        byte[] out = new byte[n * 2];
        for (int i = 0; i < n; i++) {
            int a = (short) ((in[i * 4] & 255) | (in[i * 4 + 1] << 8));
            int b = (short) ((in[i * 4 + 2] & 255) | (in[i * 4 + 3] << 8));
            int s = (a + b) / 2;
            out[i * 2] = (byte) s;
            out[i * 2 + 1] = (byte) (s >> 8);
        }
        return out;
    }

    private int lastSample;

    /** 24 kHz -> 48 kHz (each sample followed by the midpoint to the next) */
    private byte[] doubled(byte[] in) {
        int n = in.length / 2;
        byte[] out = new byte[n * 4];
        int prev = lastSample;
        for (int i = 0; i < n; i++) {
            int s = (short) ((in[i * 2] & 255) | (in[i * 2 + 1] << 8));
            int mid = (prev + s) / 2;
            out[i * 4] = (byte) mid;
            out[i * 4 + 1] = (byte) (mid >> 8);
            out[i * 4 + 2] = (byte) s;
            out[i * 4 + 3] = (byte) (s >> 8);
            prev = s;
        }
        lastSample = prev;
        return out;
    }

    private static double rms(byte[] in) {
        long sum = 0;
        int n = in.length / 2;
        for (int i = 0; i + 1 < in.length; i += 2) {
            int s = (short) ((in[i] & 255) | (in[i + 1] << 8));
            sum += (long) s * s;
        }
        return Math.sqrt(sum / Math.max(1.0, n));
    }

    private static byte[] fade(byte[] in, float v) {
        byte[] out = new byte[in.length];
        for (int i = 0; i + 1 < in.length; i += 2) {
            int s = (short) ((in[i] & 255) | (in[i + 1] << 8));
            s = Math.max(-32768, Math.min(32767, Math.round(s * v)));
            out[i] = (byte) s;
            out[i + 1] = (byte) (s >> 8);
        }
        return out;
    }
}
