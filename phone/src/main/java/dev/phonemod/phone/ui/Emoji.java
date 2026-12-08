package dev.phonemod.phone.ui;

import dev.phonemod.phone.Ids;
import net.minecraft.resources.Identifier;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** The emoji set (Noto Color Emoji images in one atlas), loaded from assets/phone/emoji.txt. */
public final class Emoji {
    public static final Identifier ATLAS = Ids.of("textures/emoji/atlas.png");
    public record Entry(int codepoint, int index, String category, String name) {
        public String text() { return new String(Character.toChars(codepoint)); }
    }

    public static final List<String> CATEGORIES = List.of("recent", "smileys", "people", "hearts", "nature", "food", "activity");
    public static final Map<String, String> TITLES = Map.of(
        "recent", "FREQUENTLY USED", "smileys", "SMILEYS & EMOTION", "people", "PEOPLE & BODY",
        "hearts", "HEARTS & SYMBOLS", "nature", "ANIMALS & NATURE", "food", "FOOD & DRINK", "activity", "ACTIVITIES & OBJECTS");

    private static final Map<Integer, Entry> BY_CP = new HashMap<>();
    private static final Map<String, List<Entry>> BY_CAT = new LinkedHashMap<>();
    private static int cols = 16, size = 64, atlasW = 1024, atlasH = 64;

    static {
        try (InputStream in = Emoji.class.getResourceAsStream("/assets/phone/emoji.txt")) {
            if (in != null) {
                BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                String line;
                int count = 0;
                while ((line = r.readLine()) != null) {
                    if (line.startsWith("#") || line.isBlank()) continue;
                    String[] p = line.split(" ", 4);
                    if (p[0].equals("cols")) {
                        cols = Integer.parseInt(p[1]);
                        size = Integer.parseInt(p[3].split(" ")[0]);
                        count = Integer.parseInt(line.substring(line.lastIndexOf(' ') + 1));
                        continue;
                    }
                    Entry e = new Entry(Integer.parseInt(p[0], 16), Integer.parseInt(p[1]), p[2], p.length > 3 ? p[3] : "");
                    BY_CP.put(e.codepoint, e);
                    BY_CAT.computeIfAbsent(e.category, k -> new ArrayList<>()).add(e);
                }
                atlasW = cols * size;
                atlasH = ((count + cols - 1) / cols) * size;
            }
        } catch (Exception e) {
            System.err.println("[phone] emoji list failed: " + e);
        }
    }

    private Emoji() {}

    public static Entry get(int cp) { return BY_CP.get(cp); }

    public static boolean isJoiner(int cp) { return cp == 0xFE0F || cp == 0xFE0E || cp == 0x200D || (cp >= 0x1F3FB && cp <= 0x1F3FF); }

    public static List<Entry> category(String c) { return BY_CAT.getOrDefault(c, List.of()); }

    public static List<Entry> search(String q) {
        String s = q.toLowerCase(Locale.ROOT).trim();
        List<Entry> out = new ArrayList<>();
        for (List<Entry> l : BY_CAT.values()) for (Entry e : l) if (e.name.contains(s)) out.add(e);
        return out;
    }

    /** draws one emoji in a size x size box */
    public static void draw(G g, Entry e, float x, float y, float sz) {
        int u = (e.index % cols) * size, v = (e.index / cols) * size;
        g.region(ATLAS, x, y, sz, sz, u, v, size, size, atlasW, atlasH);
    }
}
