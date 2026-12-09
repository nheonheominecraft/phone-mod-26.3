package dev.phonemod.phone.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class Json {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    /** single background thread for all disk writes, so the game never stutters on save */
    public static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "phone-io");
        t.setDaemon(true);
        return t;
    });

    private Json() {}

    public static Path dir() {
        Path p = FabricLoader.getInstance().getGameDir().resolve("phone");
        try { Files.createDirectories(p); } catch (IOException ignored) {}
        return p;
    }

    public static Path dir(String sub) {
        Path p = dir().resolve(sub);
        try { Files.createDirectories(p); } catch (IOException ignored) {}
        return p;
    }

    public static <T> T read(Path file, Type type, T fallback) {
        try {
            if (!Files.exists(file)) return fallback;
            T t = GSON.fromJson(Files.readString(file), type);
            return t == null ? fallback : t;
        } catch (Exception e) {
            // keep the unreadable file instead of letting the next save write over it
            System.err.println("[phone] could not read " + file + ": " + e);
            try { Files.copy(file, file.resolveSibling(file.getFileName() + ".broken-" + System.currentTimeMillis())); } catch (Exception ignored) {}
            return fallback;
        }
    }

    public static void writeAsync(Path file, Object value) {
        String json = GSON.toJson(value);
        IO.submit(() -> {
            try {
                Files.createDirectories(file.getParent());
                Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.writeString(tmp, json);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                System.err.println("[phone] save failed " + file + ": " + e);
            }
        });
    }
}
