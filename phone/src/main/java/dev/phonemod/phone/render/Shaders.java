package dev.phonemod.phone.render;

import net.fabricmc.loader.api.FabricLoader;

import java.lang.reflect.Method;

/** Whether an Iris shader pack is on. Shaders draw the hand inside the world, so a few things change. */
public final class Shaders {
    private static Object api;
    private static Method inUse;
    private static boolean tried;

    private Shaders() {}

    /** for the automatic test: act as if a shader pack were on */
    public static boolean fake;

    public static boolean active() {
        if (fake) return true;
        if (!tried) {
            tried = true;
            if (FabricLoader.getInstance().isModLoaded("iris")) {
                try {
                    Class<?> c = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                    api = c.getMethod("getInstance").invoke(null);
                    inUse = c.getMethod("isShaderPackInUse");
                } catch (Throwable t) {
                    api = null;
                }
            }
        }
        if (api == null) return false;
        try {
            return (Boolean) inUse.invoke(api);
        } catch (Throwable t) {
            return false;
        }
    }
}
