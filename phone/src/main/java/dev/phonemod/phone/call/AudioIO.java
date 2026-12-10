package dev.phonemod.phone.call;

import dev.phonemod.phone.data.Settings;
import dev.phonemod.phone.voice.VoiceBridge;
import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusDecoder;
import io.github.jaredmdobson.concentus.OpusEncoder;
import io.github.jaredmdobson.concentus.OpusSignal;

import javax.sound.sampled.*;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.BiConsumer;

/**
 * Call audio, done properly: 48 kHz voice in 20 ms frames, compressed with Opus (about 40 kbit/s
 * instead of 384, so it gets through the relay quickly and steadily), numbered so the other side
 * plays them in order. Lost or late frames are rebuilt (Opus' forward error correction and
 * concealment) instead of leaving gaps, and a jitter buffer that adapts to the connection keeps it
 * smooth without much delay.
 *
 * The mic is never hard-gated (that's what used to cut words off): background noise is only turned
 * down, gently. When Simple Voice Chat is installed and connected its mic is used, so its
 * push-to-talk, mic choice and noise suppression apply.
 */
public final class AudioIO {
    public static final int RATE = 48000;
    /** samples in one 20 ms frame */
    public static final int FRAME = 960;
    private static final AudioFormat FORMAT = new AudioFormat(RATE, 16, 1, true, false);

    /** sends one encoded frame: (sequence number, Opus bytes) */
    private final BiConsumer<Integer, byte[]> sender;
    private volatile boolean running;
    private volatile boolean muted;
    private volatile float volume = 1f;
    private volatile String micProblem;
    private Thread micThread, playThread;

    // sending
    private OpusEncoder encoder;
    private int seq;
    private final short[] svcBuf = new short[FRAME];
    private int svcFill;
    private long lastSvc;

    // receiving
    private final ConcurrentSkipListMap<Integer, byte[]> jitter = new ConcurrentSkipListMap<>();
    private final java.util.concurrent.ArrayBlockingQueue<short[]> pcmIn = new java.util.concurrent.ArrayBlockingQueue<>(25);
    private volatile long lastArrival;

    public AudioIO(BiConsumer<Integer, byte[]> sender) { this.sender = sender; }

    public void setMuted(boolean m) { muted = m; }

    public void setVolume(float v) { volume = v; }

    public String micProblem() { return micProblem; }

    public void start() {
        if (running) return;
        running = true;
        try {
            encoder = new OpusEncoder(RATE, 1, OpusApplication.OPUS_APPLICATION_VOIP);
            encoder.setBitrate(40000);
            encoder.setSignalType(OpusSignal.OPUS_SIGNAL_VOICE);
            encoder.setComplexity(5);
            encoder.setUseInbandFEC(true);
            encoder.setPacketLossPercent(8);
        } catch (Exception e) {
            System.err.println("[phone] voice encoder: " + e);
        }
        VoiceBridge.setSink(this::fromVoiceChat);
        micThread = new Thread(this::micLoop, "phone-mic");
        micThread.setDaemon(true);
        micThread.setPriority(Thread.MAX_PRIORITY);
        micThread.start();
        playThread = new Thread(this::playLoop, "phone-speaker");
        playThread.setDaemon(true);
        playThread.setPriority(Thread.MAX_PRIORITY);
        playThread.start();
    }

    public void stop() {
        running = false;
        VoiceBridge.setSink(null);
        if (micThread != null) micThread.interrupt();
        if (playThread != null) playThread.interrupt();
        jitter.clear();
        pcmIn.clear();
    }

    // ------------------------------------------------------------ sending

    private synchronized void encodeAndSend(short[] frame) {
        if (encoder == null) return;
        try {
            byte[] out = new byte[1275];
            int n = encoder.encode(frame, 0, FRAME, out, 0, out.length);
            if (n <= 0) return;
            sender.accept(seq++, java.util.Arrays.copyOf(out, n));
        } catch (Exception e) {
            // a bad frame: skip it
        }
    }

    /** 48 kHz mono samples from Simple Voice Chat (usually 960 at a time) */
    private void fromVoiceChat(short[] pcm48) {
        if (!running || muted) return;
        lastSvc = System.currentTimeMillis();
        synchronized (svcBuf) {
            for (short s : pcm48) {
                svcBuf[svcFill++] = s;
                if (svcFill == FRAME) { encodeAndSend(svcBuf.clone()); svcFill = 0; }
            }
        }
    }

    private void micLoop() {
        TargetDataLine line = null;
        float hpPrevIn = 0, hpPrevOut = 0;
        float gain = 1f;
        float noise = 300f; // running estimate of the room's background level
        try {
            byte[] raw = new byte[FRAME * 2];
            short[] frame = new short[FRAME];
            while (running) {
                if (VoiceBridge.active()) {
                    // Simple Voice Chat is feeding us; let go of our own mic
                    if (line != null) { line.stop(); line.close(); line = null; }
                    Thread.sleep(100);
                    continue;
                }
                if (line == null) {
                    line = openMic();
                    if (line == null) { micProblem = "No microphone"; Thread.sleep(2000); continue; }
                    micProblem = null;
                }
                int got = 0;
                while (got < raw.length && running) {
                    int r = line.read(raw, got, raw.length - got);
                    if (r <= 0) break;
                    got += r;
                }
                if (got < raw.length) {
                    // the mic stopped answering: open it again
                    line.close();
                    line = null;
                    continue;
                }
                if (muted) continue;
                // remove rumble / DC (a gentle high-pass at ~80 Hz) and measure the level
                double sum = 0;
                for (int i = 0; i < FRAME; i++) {
                    float x = (short) ((raw[2 * i] & 255) | (raw[2 * i + 1] << 8));
                    float y = 0.9896f * (hpPrevOut + x - hpPrevIn);
                    hpPrevIn = x;
                    hpPrevOut = y;
                    frame[i] = (short) Math.max(-32768, Math.min(32767, Math.round(y)));
                    sum += y * y;
                }
                float rms = (float) Math.sqrt(sum / FRAME);
                // track the noise floor (slowly up, quickly down)
                noise = rms < noise ? noise * 0.9f + rms * 0.1f : noise * 0.998f + rms * 0.002f;
                noise = Math.max(60f, Math.min(2500f, noise));
                // speech: full volume at once; quiet room: eased down to a third, never cut
                float want = rms > noise * 2.2f ? 1f : 0.33f;
                float step = want > gain ? 0.6f : 0.04f; // fast to open, slow to close
                float g0 = gain;
                gain += (want - gain) * step;
                for (int i = 0; i < FRAME; i++) {
                    float g = g0 + (gain - g0) * (i / (float) FRAME);
                    frame[i] = (short) Math.round(frame[i] * g);
                }
                encodeAndSend(frame.clone());
            }
        } catch (InterruptedException ignored) {
        } finally {
            if (line != null) { line.stop(); line.close(); }
        }
    }

    private static TargetDataLine openMic() {
        try {
            TargetDataLine l = AudioSystem.getTargetDataLine(FORMAT);
            l.open(FORMAT, FRAME * 2 * 6);
            l.start();
            return l;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------ receiving

    /** an Opus frame from the other side (any thread) */
    public void playOpus(int seq, byte[] data) {
        if (!running || data == null) return;
        lastArrival = System.currentTimeMillis();
        jitter.put(seq, data);
        // never hold more than ~2 s
        while (jitter.size() > 100) jitter.pollFirstEntry();
    }

    /** raw 16-bit PCM from an older phone, at its rate */
    public void play(byte[] pcm, int rate) {
        if (!running || pcm == null) return;
        lastArrival = System.currentTimeMillis();
        short[] s = toShorts(pcm);
        if (rate != RATE && rate > 0) s = resample(s, rate, RATE);
        for (int i = 0; i + FRAME <= s.length; i += FRAME) {
            short[] f = java.util.Arrays.copyOfRange(s, i, i + FRAME);
            if (!pcmIn.offer(f)) { pcmIn.poll(); pcmIn.offer(f); }
        }
    }

    private void playLoop() {
        SourceDataLine line = null;
        OpusDecoder decoder;
        try {
            decoder = new OpusDecoder(RATE, 1);
        } catch (Exception e) {
            System.err.println("[phone] voice decoder: " + e);
            return;
        }
        short[] pcm = new short[FRAME * 6];
        byte[] out = new byte[FRAME * 2];
        Integer next = null;       // the next frame number to play
        int target = 3;            // frames to keep buffered (adapts: 2..8)
        int lateCount = 0, steadyFrames = 0, concealed = 0;
        float agc = 1f;
        try {
            line = AudioSystem.getSourceDataLine(FORMAT);
            // a small device buffer (80 ms): writes then pace this loop at real time
            line.open(FORMAT, FRAME * 2 * 4);
            line.start();
            while (running) {
                short[] frame = null;
                // older phones: plain PCM
                if (!pcmIn.isEmpty()) frame = pcmIn.poll();
                if (frame == null) {
                    if (next == null) {
                        // waiting to start: fill to the target first, so small hiccups don't gap
                        if (jitter.size() < target) {
                            writeSilence(line, out);
                            continue;
                        }
                        next = jitter.firstKey();
                    }
                    byte[] pkt = jitter.remove(next);
                    if (pkt != null) {
                        int n = decoder.decode(pkt, 0, pkt.length, pcm, 0, FRAME * 6, false);
                        frame = java.util.Arrays.copyOf(pcm, Math.max(0, n));
                        concealed = 0;
                    } else {
                        // missing: rebuild it from the next frame's backup copy (FEC), or conceal it
                        byte[] after = jitter.get(next + 1);
                        int n;
                        if (after != null) n = decoder.decode(after, 0, after.length, pcm, 0, FRAME, true);
                        else n = decoder.decode(null, 0, 0, pcm, 0, FRAME, false);
                        frame = java.util.Arrays.copyOf(pcm, Math.max(0, n));
                        concealed++;
                        lateCount++;
                    }
                    next++;
                    // drop frames that arrived too late to play
                    while (!jitter.isEmpty() && jitter.firstKey() < next) jitter.pollFirstEntry();
                    // adapt: a bumpy connection gets a bit more buffer, a steady one less
                    if (concealed > 0 && jitter.isEmpty() && System.currentTimeMillis() - lastArrival > 120) {
                        // nothing coming (they muted or the line dropped): fade out and wait for them
                        if (concealed > 3) {
                            next = null;
                            if (lateCount > 2) target = Math.min(8, target + 1);
                            lateCount = 0;
                            decoder.resetState();
                            writeSilence(line, out);
                            continue;
                        }
                    }
                    if (++steadyFrames > 250) { // every ~5 s
                        if (lateCount == 0 && target > 2) target--;
                        lateCount = 0;
                        steadyFrames = 0;
                    }
                    // too far behind (a burst arrived at once): catch up by skipping one
                    if (jitter.size() > target + 5) { jitter.pollFirstEntry(); next = jitter.isEmpty() ? null : jitter.firstKey(); }
                    if (concealed > 0) {
                        float f = Math.max(0f, 1f - concealed * 0.25f);
                        for (int i = 0; i < frame.length; i++) frame[i] = (short) (frame[i] * f);
                    }
                }
                // level: quiet voices brought up a little, loud ones never clipped
                double rms = 0;
                for (short s : frame) rms += s * (double) s;
                rms = Math.sqrt(rms / Math.max(1, frame.length));
                if (rms > 400) {
                    float want = (float) Math.max(1.0, Math.min(2.5, 3500 / rms));
                    agc += (want - agc) * (want < agc ? 0.3f : 0.03f);
                }
                float v = volume * Settings.get().callVolume * agc;
                int n = Math.min(frame.length, FRAME);
                for (int i = 0; i < n; i++) {
                    float x = frame[i] * v;
                    // soft limiter instead of hard clipping
                    if (x > 24000) x = 24000 + (x - 24000) * 0.25f;
                    if (x < -24000) x = -24000 + (x + 24000) * 0.25f;
                    int s = Math.max(-32768, Math.min(32767, Math.round(x)));
                    out[2 * i] = (byte) s;
                    out[2 * i + 1] = (byte) (s >> 8);
                }
                line.write(out, 0, n * 2);
            }
        } catch (InterruptedException ignored) {
        } catch (Exception e) {
            System.err.println("[phone] speaker failed: " + e);
        } finally {
            if (line != null) { line.flush(); line.close(); }
        }
    }

    private static void writeSilence(SourceDataLine line, byte[] buf) {
        java.util.Arrays.fill(buf, (byte) 0);
        line.write(buf, 0, buf.length);
    }

    private static short[] toShorts(byte[] b) {
        short[] s = new short[b.length / 2];
        for (int i = 0; i < s.length; i++) s[i] = (short) ((b[2 * i] & 255) | (b[2 * i + 1] << 8));
        return s;
    }

    private static short[] resample(short[] in, int from, int to) {
        int m = (int) ((long) in.length * to / from);
        short[] out = new short[m];
        for (int i = 0; i < m; i++) {
            double pos = (double) i * from / to;
            int i0 = (int) pos, i1 = Math.min(in.length - 1, i0 + 1);
            double f = pos - i0;
            out[i] = (short) Math.round(in[i0] + (in[i1] - in[i0]) * f);
        }
        return out;
    }
}
