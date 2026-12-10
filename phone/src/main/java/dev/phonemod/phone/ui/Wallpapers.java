package dev.phonemod.phone.ui;

import dev.phonemod.phone.Ids;
import dev.phonemod.phone.media.DynImage;
import dev.phonemod.phone.media.Images;
import dev.phonemod.phone.media.Photos;

import java.util.List;

/** Built-in wallpapers (assets/phone/textures/wallpaper) and photo wallpapers. */
public final class Wallpapers {
    public static final int TEX_W = 540, TEX_H = 1140;
    public static final List<String> BUILT_IN = List.of("meadow", "aurora", "sunset", "ocean", "nether", "end", "cherry", "midnight");

    private Wallpapers() {}

    public static String label(String id) {
        return Character.toUpperCase(id.charAt(0)) + id.substring(1);
    }

    /** draws the wallpaper reference ("w:meadow" or "p:file.png") to fill the rect */
    /** your own wallpapers (imported pictures, already cropped to the phone's shape) */
    public static java.nio.file.Path dir() { return dev.phonemod.phone.data.Json.dir("wallpapers"); }

    public static List<java.nio.file.Path> custom() {
        List<java.nio.file.Path> out = new java.util.ArrayList<>();
        try (var s = java.nio.file.Files.list(dir())) {
            s.filter(p -> { String n = p.getFileName().toString().toLowerCase(); return n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg"); })
                .sorted(java.util.Comparator.reverseOrder()).forEach(out::add);
        } catch (Exception ignored) {}
        return out;
    }

    public static void draw(G g, String ref, int x, int y, int w, int h) {
        if (ref != null && (ref.startsWith("p:") || ref.startsWith("f:"))) {
            java.nio.file.Path file = ref.startsWith("f:") ? dir().resolve(ref.substring(2)) : Photos.photo(ref.substring(2));
            DynImage img = Images.file(file, ref.startsWith("f:") ? 2280 : 1140);
            if (img != null) {
                g.cover(img.id, x, y, w, h, img.width(), img.height());
                return;
            }
            g.fill(x, y, w, h, 0xFF202020);
            return;
        }
        String id = ref != null && ref.startsWith("w:") ? ref.substring(2) : "meadow";
        if (!BUILT_IN.contains(id)) id = "meadow";
        g.cover(Ids.of("textures/wallpaper/" + id + ".png"), x, y, w, h, TEX_W, TEX_H);
    }
}
