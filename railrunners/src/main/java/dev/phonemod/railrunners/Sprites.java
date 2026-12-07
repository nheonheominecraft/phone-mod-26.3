package dev.phonemod.railrunners;

/** Pixel-art textures made in code, so the game has no image files to load. */
public final class Sprites {
    private Sprites() {}

    private static int[] fromRows(String[] rows, java.util.Map<Character, Integer> pal) {
        int n = rows.length;
        int[] px = new int[n * n];
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            Integer c = pal.get(rows[y].charAt(x));
            px[y * n + x] = c == null ? 0 : c;
        }
        return px;
    }

    /** 10x10 diamond (the item) */
    public static final int[] DIAMOND = fromRows(new String[]{
        "..........",
        "...bbbb...",
        "..bwllcb..",
        ".bwlllccb.",
        "bllllcccdb",
        ".bllcccdb.",
        "..bccddb..",
        "...bcdb...",
        "....bb....",
        "..........",
    }, java.util.Map.of('b', 0xFF0E3F3A, 'w', 0xFFFFFFFF, 'l', 0xFF8CF4E2, 'c', 0xFF2BC7AC, 'd', 0xFF1A8A79));

    /** 10x10 key */
    public static final int[] KEY = fromRows(new String[]{
        "..........",
        "..yyy.....",
        ".y...y....",
        ".y...y....",
        "..yyyyyyy.",
        "......y.y.",
        "......y.y.",
        "..........",
        "..........",
        "..........",
    }, java.util.Map.of('y', 0xFF3D8BFF));

    /** a zombie skin (64x64) for the chaser */
    public static int[] zombieSkin() {
        int[] px = new int[64 * 64];
        int skin = 0xFF4F8A3A, dark = 0xFF3A6B2A, shirt = 0xFF2E8B9A, pants = 0xFF3C3F99, eye = 0xFF111111;
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
            int c = 0;
            if (y < 16 && x < 32) c = ((x + y) % 5 == 0) ? dark : skin;
            if (y >= 16 && y < 32 && x >= 16 && x < 40) c = shirt;
            if (y >= 16 && y < 32 && x >= 40 && x < 56) c = y < 22 ? shirt : skin;
            if (y >= 16 && y < 32 && x < 16) c = pants;
            if (y >= 48 && x >= 16 && x < 32) c = pants;
            if (y >= 48 && x >= 32 && x < 48) c = y < 54 ? shirt : skin;
            if (c != 0) px[y * 64 + x] = c;
        }
        px[12 * 64 + 9] = px[12 * 64 + 10] = eye;
        px[12 * 64 + 13] = px[12 * 64 + 14] = eye;
        return px;
    }

    /** train front: 20 wide x 28 tall */
    public static int[] trainFront(int body) {
        int w = 20, h = 28;
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int c = body;
            if (y >= 3 && y < 12 && x >= 2 && x < 18) c = 0xFF1B2533;                     // windshield
            if (y >= 4 && y < 6 && x >= 3 && x < 9) c = 0xFF51657D;                       // glare
            if (y >= 14 && y < 16 && (x < 4 || x >= 16)) c = 0xFFFFF3B0;                   // lights
            if (y >= 18 && y < 25) c = ((x + y) / 3 % 2 == 0) ? 0xFFFFC800 : 0xFF151515;    // chevrons
            if (y >= 25) c = 0xFF222222;
            if (x == 0 || x == w - 1) c = Raster.shade(body, 0.7f);
            px[y * w + x] = c;
        }
        return px;
    }

    /** barrier panel: 16 x 6 red/white stripes */
    public static int[] stripes(int a, int b) {
        int w = 16, h = 6;
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++)
            px[y * w + x] = ((x + y) / 3 % 2 == 0) ? a : b;
        return px;
    }
}
