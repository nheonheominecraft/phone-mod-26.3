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
    public static void draw(G g, String ref, int x, int y, int w, int h) {
        if (ref != null && ref.startsWith("p:")) {
            DynImage img = Images.file(Photos.photo(ref.substring(2)), 768);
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
