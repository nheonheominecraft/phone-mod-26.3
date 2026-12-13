package dev.phonemod.phone.render;

import com.mojang.blaze3d.pipeline.RenderTarget;

/** The Camera app's separate back camera. Off until {@link SelfieCam#usable} is. */
public final class BackView {
    /** set by the Camera app while the back camera is showing */
    public static volatile boolean wanted;
    /** the lens' vertical field of view */
    public static volatile float fov = 70f;

    private BackView() {}

    public static boolean active() { return false; }

    public static boolean ready() { return false; }

    public static RenderTarget target() { return null; }
}
