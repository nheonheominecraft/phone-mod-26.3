package dev.phonemod.phone.media;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Finds the AAC sound in an MP4 / M4A / MOV file: where each frame is and the decoder's setup bytes.
 * Only reads the few boxes it needs and skips everything else, so odd files still work.
 */
public record Mp4Audio(byte[] config, long[] offsets, int[] sizes) {

    public static Mp4Audio read(Path file) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(file.toFile(), "r")) {
            Track best = null;
            long[] moov = find(f, 0, f.length(), "moov");
            if (moov == null) throw new IOException("no movie box (is this an MP4?)");
            for (long[] trak : all(f, moov[0], moov[1], "trak")) {
                Track t = track(f, trak);
                if (t != null && best == null) best = t;
            }
            if (best == null) throw new IOException("no AAC sound track");
            return best.layout();
        }
    }

    private static final class Track {
        byte[] config;
        int[] sizes;
        int fixedSize;
        long sampleCount;
        long[] chunkOffsets;
        long[][] stsc; // first chunk, samples per chunk

        Mp4Audio layout() throws IOException {
            int n = (int) (sizes != null ? sizes.length : sampleCount);
            long[] off = new long[n];
            int[] sz = new int[n];
            int s = 0;
            for (int c = 0; c < chunkOffsets.length && s < n; c++) {
                int per = 0;
                for (long[] e : stsc) if (e[0] <= c + 1) per = (int) e[1];
                long o = chunkOffsets[c];
                for (int k = 0; k < per && s < n; k++, s++) {
                    int size = sizes != null ? sizes[s] : fixedSize;
                    off[s] = o;
                    sz[s] = size;
                    o += size;
                }
            }
            if (s < n) { off = java.util.Arrays.copyOf(off, s); sz = java.util.Arrays.copyOf(sz, s); }
            return new Mp4Audio(config, off, sz);
        }
    }

    private static Track track(RandomAccessFile f, long[] trak) throws IOException {
        long[] mdia = find(f, trak[0], trak[1], "mdia");
        if (mdia == null) return null;
        long[] hdlr = find(f, mdia[0], mdia[1], "hdlr");
        if (hdlr == null) return null;
        f.seek(hdlr[0] + 8);
        byte[] type = new byte[4];
        f.readFully(type);
        if (!new String(type, java.nio.charset.StandardCharsets.ISO_8859_1).equals("soun")) return null;
        long[] minf = find(f, mdia[0], mdia[1], "minf");
        long[] stbl = minf == null ? null : find(f, minf[0], minf[1], "stbl");
        if (stbl == null) return null;
        Track t = new Track();
        // the sample description: mp4a -> esds -> decoder setup
        long[] stsd = find(f, stbl[0], stbl[1], "stsd");
        if (stsd == null) return null;
        long[] mp4a = find(f, stsd[0] + 8, stsd[1], "mp4a");
        if (mp4a == null) return null;
        f.seek(mp4a[0] + 8);
        int version = f.readUnsignedShort();
        long entries = mp4a[0] + 28 + (version == 1 ? 16 : version == 2 ? 36 : 0);
        long[] esds = find(f, entries, mp4a[1], "esds");
        if (esds == null) esds = deepFind(f, mp4a[0] + 28, mp4a[1], "esds");
        if (esds == null) return null;
        t.config = decoderConfig(f, esds);
        if (t.config == null) return null;
        // sizes
        long[] stsz = find(f, stbl[0], stbl[1], "stsz");
        if (stsz == null) return null;
        f.seek(stsz[0] + 4);
        int fixed = f.readInt();
        int count = f.readInt();
        t.sampleCount = count;
        if (fixed == 0) {
            t.sizes = new int[count];
            for (int i = 0; i < count; i++) t.sizes[i] = f.readInt();
        } else t.fixedSize = fixed;
        // chunks
        long[] stco = find(f, stbl[0], stbl[1], "stco");
        boolean big = false;
        if (stco == null) { stco = find(f, stbl[0], stbl[1], "co64"); big = true; }
        if (stco == null) return null;
        f.seek(stco[0] + 4);
        int nc = f.readInt();
        t.chunkOffsets = new long[nc];
        for (int i = 0; i < nc; i++) t.chunkOffsets[i] = big ? f.readLong() : (f.readInt() & 0xFFFFFFFFL);
        long[] stsc = find(f, stbl[0], stbl[1], "stsc");
        if (stsc == null) return null;
        f.seek(stsc[0] + 4);
        int ne = f.readInt();
        t.stsc = new long[ne][];
        for (int i = 0; i < ne; i++) {
            long first = f.readInt() & 0xFFFFFFFFL, per = f.readInt() & 0xFFFFFFFFL;
            f.readInt();
            t.stsc[i] = new long[]{first, per};
        }
        return t;
    }

    /** the AudioSpecificConfig bytes inside an esds box's descriptors */
    private static byte[] decoderConfig(RandomAccessFile f, long[] esds) throws IOException {
        f.seek(esds[0] + 4); // version + flags
        long end = esds[1];
        while (f.getFilePointer() < end) {
            int tag = f.readUnsignedByte();
            int len = 0;
            for (int i = 0; i < 4; i++) {
                int b = f.readUnsignedByte();
                len = (len << 7) | (b & 0x7F);
                if ((b & 0x80) == 0) break;
            }
            switch (tag) {
                case 0x03 -> { // ES descriptor
                    f.readUnsignedShort();
                    int flags = f.readUnsignedByte();
                    if ((flags & 0x80) != 0) f.readUnsignedShort();
                    if ((flags & 0x40) != 0) f.skipBytes(f.readUnsignedByte());
                    if ((flags & 0x20) != 0) f.readUnsignedShort();
                }
                case 0x04 -> f.skipBytes(13); // decoder config: its children follow
                case 0x05 -> {
                    byte[] b = new byte[len];
                    f.readFully(b);
                    return b;
                }
                default -> f.skipBytes(len);
            }
        }
        return null;
    }

    // ---- boxes: each found as {content start, end}

    private static long[] find(RandomAccessFile f, long from, long to, String type) throws IOException {
        List<long[]> l = boxes(f, from, to, type, true);
        return l.isEmpty() ? null : l.get(0);
    }

    private static List<long[]> all(RandomAccessFile f, long from, long to, String type) throws IOException {
        return boxes(f, from, to, type, false);
    }

    private static List<long[]> boxes(RandomAccessFile f, long from, long to, String type, boolean first) throws IOException {
        List<long[]> out = new ArrayList<>();
        long p = from;
        byte[] t = new byte[4];
        while (p + 8 <= to) {
            f.seek(p);
            long size = f.readInt() & 0xFFFFFFFFL;
            f.readFully(t);
            int head = 8;
            if (size == 1) { size = f.readLong(); head = 16; }
            else if (size == 0) size = to - p;
            if (size < head || p + size > to + 8) break;
            if (new String(t, java.nio.charset.StandardCharsets.ISO_8859_1).equals(type)) {
                out.add(new long[]{p + head, Math.min(to, p + size)});
                if (first) break;
            }
            p += size;
        }
        return out;
    }

    /** looks for a box anywhere inside a range, byte by byte (for sample entries with odd layouts) */
    private static long[] deepFind(RandomAccessFile f, long from, long to, String type) throws IOException {
        byte[] want = type.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        for (long p = from; p + 8 <= to; p++) {
            f.seek(p + 4);
            byte[] t = new byte[4];
            f.readFully(t);
            if (java.util.Arrays.equals(t, want)) {
                f.seek(p);
                long size = f.readInt() & 0xFFFFFFFFL;
                if (size >= 8 && p + size <= to) return new long[]{p + 8, p + size};
            }
        }
        return null;
    }
}
