package dev.phonemod.phone.render;

/**
 * The real front camera: the world drawn a second time from where your phone is (in your hand, out in
 * front of you), looking back at you. You, the world behind you and other players all show up.
 */
public final class SelfieCam {
    /** vertical field of view of the lens */
    public static float FOV = 80f;
    /** where the phone is, from your eyes: forward, to the side of the phone hand, down */
    /** the phone is in your hand at arm's length: just in front of the shoulder of the phone arm */
    public static float FORWARD = 0.85f, SIDE = 0.20f, DOWN = 0.06f;
    /** the phone arm: stretched out level, passing just outside the lens */
    public static float ARM_DOWN = 0.45f, ARM_OUT = -0.10f;
    /** with the phone raised in front of your face */
    public static float FRONT_FORWARD = 0.95f, FRONT_DOWN = 0.04f, FRONT_ARM_OUT = -0.45f, FRONT_ARM_DOWN = 0.40f;

    /** 0 = phone just in your hand, 1 = raised to your face */
    public static float focusAmount() {
        float f = dev.phonemod.phone.Phone.get().focus;
        return Math.max(0f, Math.min(1f, f));
    }

    public static float armOut() { float f = focusAmount(); return ARM_OUT + (FRONT_ARM_OUT - ARM_OUT) * f; }

    public static float armDown() { float f = focusAmount(); return ARM_DOWN + (FRONT_ARM_DOWN - ARM_DOWN) * f; }
    /** how much longer the arm is with the wide lens */
    public static float WIDE_STRETCH = 1.6f;
    private SelfieCam() {}

    public static boolean inPass() { return pass; }

    /** field of view used by the pass being drawn */
    public static float passFov = 80f;

    // shortcut: 26.3 split level extraction from rendering, so drawing the world a second time is not ported;
    // the apps use their simpler screen-grab cameras. Port the second pass (extract + renderLevel) to bring it back.
    public static boolean inPass() { return false; }

    public static boolean usable() { return false; }
}
