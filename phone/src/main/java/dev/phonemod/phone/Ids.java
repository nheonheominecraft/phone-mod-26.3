package dev.phonemod.phone;

import net.minecraft.resources.Identifier;

public final class Ids {
    public static final String MOD = "phone";

    private Ids() {}

    public static Identifier of(String path) {
        return Identifier.fromNamespaceAndPath(MOD, path);
    }

    public static Identifier of(String ns, String path) {
        return Identifier.fromNamespaceAndPath(ns, path);
    }
}
