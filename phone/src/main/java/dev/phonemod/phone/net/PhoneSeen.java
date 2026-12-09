package dev.phonemod.phone.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.phonemod.phone.Phone;
import dev.phonemod.phone.data.Settings;
import net.minecraft.client.Minecraft;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Who around you has their phone out. Phones tell the relay when they're taken out; the relay
 * passes it on to players on the same Minecraft server, and we draw a phone in their hand.
 */
public final class PhoneSeen {
    /** state: 1 = in the hand, 2 = in use (held up). caseColor: their phone case */
    public record Holding(int state, int caseColor, UUID uuid) {}

    private static final Map<UUID, Holding> OTHERS = new ConcurrentHashMap<>();
    /** entity id -> what to draw, filled while render states are extracted */
    private static final Map<Integer, Holding> BY_ENTITY = new ConcurrentHashMap<>();
    private static int sentState = -1, sentCase;
    private static String sentSrv = "";
    private static long sentAt;

    private PhoneSeen() {}

    public static void handle(Frames.Frame f) {
        if (f.type().equals("pstates")) {
            OTHERS.clear();
            for (JsonElement e : f.json().getAsJsonArray("list")) put(e.getAsJsonObject());
        } else if (f.type().equals("pstate")) {
            put(f.json());
        } else if (f.type().equals("disconnected") || f.type().equals("welcome")) {
            OTHERS.clear();
            sentState = -1;
        }
    }

    private static void put(JsonObject o) {
        UUID u = UUID.fromString(o.get("uuid").getAsString());
        int s = o.has("s") ? o.get("s").getAsInt() : 0;
        int c = o.has("case") ? o.get("case").getAsInt() : 0xFFD8202A;
        if (s == 0) OTHERS.remove(u); else OTHERS.put(u, new Holding(s, c, u));
    }

    /** our own state, for the relay and for our model in third person */
    public static int myState() {
        return switch (Phone.get().mode()) {
            case AWAY -> 0;
            case HELD -> 1;
            case FOCUS -> 2;
        };
    }

    public static Holding of(UUID uuid) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.getUUID().equals(uuid)) {
            int s = myState();
            return s == 0 ? null : new Holding(s, Settings.get().caseColor, uuid);
        }
        return OTHERS.get(uuid);
    }

    public static void rememberEntity(int id, Holding h) {
        if (h == null) BY_ENTITY.remove(id); else BY_ENTITY.put(id, h);
    }

    public static Holding forEntity(int id) { return BY_ENTITY.get(id); }

    /** call every tick: tells the relay when our phone state or server changes */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        String srv = null;
        if (mc.getCurrentServer() != null && mc.level != null) srv = hash(mc.getCurrentServer().ip.toLowerCase());
        int state = srv == null ? 0 : myState();
        int caseColor = Settings.get().caseColor;
        long now = System.currentTimeMillis();
        boolean changed = state != sentState || caseColor != sentCase || !java.util.Objects.equals(srv, sentSrv);
        if (!changed && now - sentAt < 60_000) return;
        JsonObject o = RelayClient.msg("pstate");
        o.addProperty("s", state);
        o.addProperty("case", caseColor);
        if (srv != null) o.addProperty("srv", srv);
        if (RelayClient.get().send(o, null)) {
            sentState = state;
            sentCase = caseColor;
            sentSrv = srv;
            sentAt = now;
        }
        if (mc.level == null) BY_ENTITY.clear();
    }

    private static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(("phone:" + s).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d, 0, 12);
        } catch (Exception e) {
            return s;
        }
    }
}
