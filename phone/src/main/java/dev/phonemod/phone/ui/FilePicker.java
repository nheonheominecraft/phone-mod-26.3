package dev.phonemod.phone.ui;

import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

/** The computer's own "open file" window (SDL's file dialog). */
public final class FilePicker {
    private static volatile boolean open;
    // SDL reads these until it calls back, so they live until the next dialog
    private static SDL_DialogFileFilter.Buffer filter;
    private static ByteBuffer name, pattern;
    private static SDL_DialogFileCallback callback;

    private FilePicker() {}

    public static boolean busy() { return open; }

    /**
     * @param patterns like "*.png"
     * @param done     gets the chosen file on the game thread (never called if you cancel)
     * @param failed   run (on the game thread) if no window could be shown at all
     */
    public static void open(String title, String[] patterns, String description, Consumer<Path> done, Runnable failed) {
        if (open) return;
        open = true;
        try {
            if (callback != null) {
                callback.free();
                filter.free();
                MemoryUtil.memFree(name);
                MemoryUtil.memFree(pattern);
            }
            // SDL wants bare extensions: "png;jpg"
            name = MemoryUtil.memUTF8(description);
            pattern = MemoryUtil.memUTF8(String.join(";", patterns).replace("*.", ""));
            filter = SDL_DialogFileFilter.calloc(1);
            filter.get(0).set(name, pattern);
            callback = SDL_DialogFileCallback.create((userdata, list, index) -> finished(list, done, failed));
            org.lwjgl.sdl.SDLDialog.SDL_ShowOpenFileDialog(callback, 0L, Minecraft.getInstance().getWindow().handle(), filter,
                System.getProperty("user.home") + java.io.File.separator, false);
        } catch (Throwable e) {
            open = false;
            System.err.println("[phone] file picker: " + e);
            if (failed != null) failed.run();
        }
    }

    /** list is a null-terminated array of paths, or 0 if SDL couldn't show a dialog */
    private static void finished(long list, Consumer<Path> done, Runnable failed) {
        long first = list == 0 ? 0 : MemoryUtil.memGetAddress(list);
        String chosen = first == 0 ? null : MemoryUtil.memUTF8(first);
        open = false;
        Minecraft.getInstance().execute(() -> {
            if (list == 0) { if (failed != null) failed.run(); return; }
            if (chosen == null) return;
            Path p = Path.of(chosen);
            if (Files.isRegularFile(p)) done.accept(p);
        });
    }

    /** shows a folder in the computer's file browser */
    public static void reveal(Path dir) {
        try { org.lwjgl.sdl.SDLMisc.SDL_OpenURL(dir.toUri().toString()); } catch (Throwable ignored) {}
    }
}
