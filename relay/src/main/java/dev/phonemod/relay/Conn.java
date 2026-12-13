package dev.phonemod.relay;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.*;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/** One connected phone. */
final class Conn {
    private static final SecureRandom RNG = new SecureRandom();

    private final RelayServer relay;
    private final Socket socket;
    private DataOutputStream out;
    private final Object writeLock = new Object();

    String uuid, name;
    volatile String status;
    /** hash of the Minecraft server this player is on, and whether their phone is out (0 no, 1 held, 2 in use) */
    volatile String srv;
    volatile int phone;
    volatile int caseColor = 0xFFD8202A;

    // media budget: bytes allowed per second, refilled continuously
    private double mediaBudget = 400_000;
    private long lastRefill = System.nanoTime();

    Conn(RelayServer relay, Socket socket) {
        this.relay = relay;
        this.socket = socket;
    }

    void close() { RelayServer.closeQuietly(socket); }

    private record Out(JsonObject json, byte[] data) {}
    private final java.util.concurrent.LinkedBlockingDeque<Out> urgent = new java.util.concurrent.LinkedBlockingDeque<>();
    private final java.util.concurrent.LinkedBlockingDeque<Out> video = new java.util.concurrent.LinkedBlockingDeque<>();
    private final java.util.concurrent.Semaphore pending = new java.util.concurrent.Semaphore(0);

    /** queues a frame; voice and control first, and only the newest video frame is kept */
    final java.util.Map<String, Media.Upload> uploads = new java.util.HashMap<>();

    void send(JsonObject json, byte[] data) {
        if (json.has("t") && json.get("t").getAsString().equals("v")) {
            video.offer(new Out(json, data));
            while (video.size() > 1) video.pollFirst();
        } else {
            String t = json.has("t") ? json.get("t").getAsString() : "";
            if (t.equals("pscreen") && urgent.size() > 40) return; // falling behind: skip phone-screen pictures
            if (urgent.size() > 2000) { close(); return; } // a client that stopped reading
            urgent.offer(new Out(json, data));
        }
        pending.release();
    }

    private void writerLoop() {
        try {
            while (!socket.isClosed()) {
                pending.acquire();
                Out o = urgent.poll();
                if (o == null) o = video.poll();
                if (o == null) continue;
                synchronized (writeLock) {
                    if (out == null) continue;
                    Frames.write(out, o.json(), o.data());
                }
            }
        } catch (Exception e) {
            close();
        }
    }

    static JsonObject msg(String type) {
        JsonObject o = new JsonObject();
        o.addProperty("t", type);
        return o;
    }

    void error(String text) {
        JsonObject o = msg("error");
        o.addProperty("text", text);
        send(o, null);
    }

    void run() {
        try (socket) {
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            synchronized (writeLock) {
                out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            }
            Thread.ofVirtual().start(this::writerLoop);
            if (!handshake(in)) return;
            loop(in);
        } catch (IOException ignored) {
        } catch (Exception e) {
            System.err.println("[relay] connection error: " + e);
        } finally {
            if (uuid != null) {
                if (relay.online.remove(uuid, this)) {
                    if (srv != null && phone != 0) relay.broadcastPhone(this, srv, 0);
                    RelayServer.Call c = relay.activeCallOf(uuid);
                    if (c != null) relay.endCall(c, "disconnected", uuid);
                    relay.broadcastPresence(uuid);
                    System.out.println("[relay] " + name + " disconnected");
                }
            }
        }
    }

    /** must match RelayClient.loginId in the mod */
    private static String loginId(String nonce) {
        try {
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-1")
                .digest(("phone-relay:" + nonce).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private boolean handshake(DataInputStream in) throws IOException {
        Frames.Frame hello = Frames.read(in);
        if (!hello.type().equals("hello")) return false;
        String claimedName = hello.str("name");
        String claimedUuid = hello.str("uuid");
        if (claimedName == null || claimedUuid == null) return false;

        byte[] sid = new byte[16];
        RNG.nextBytes(sid);
        String serverId = HexFormat.of().formatHex(sid);
        JsonObject ch = msg("challenge");
        ch.addProperty("serverId", serverId);
        ch.addProperty("onlineMode", relay.onlineMode);
        ch.addProperty("protocol", RelayServer.PROTOCOL);
        send(ch, null);

        Frames.Frame login = Frames.read(in);
        if (!login.type().equals("login")) return false;

        if (relay.onlineMode) {
            String[] who = relay.hasJoined(claimedName, loginId(serverId));
            if (who == null) {
                error("Couldn't verify your Minecraft account with Mojang. Restart the game and try again.");
                return false;
            }
            uuid = who[0];
            name = who[1];
        } else {
            uuid = RelayServer.dashed(claimedUuid.replace("-", ""));
            name = claimedName;
        }
        status = hello.str("status");

        relay.store.seen(uuid, name);
        Conn old = relay.online.put(uuid, this);
        if (old != null) RelayServer.closeQuietly(old.socket);
        System.out.println("[relay] " + name + " connected");

        JsonObject w = msg("welcome");
        w.addProperty("uuid", uuid);
        w.addProperty("name", name);
        w.addProperty("relayVersion", RelayServer.VERSION);
        JsonArray contacts = new JsonArray();
        for (String c : relay.store.contacts(uuid)) contacts.add(relay.person(c));
        w.add("contacts", contacts);
        JsonArray incoming = new JsonArray();
        for (String c : relay.store.incomingRequests(uuid)) incoming.add(relay.person(c));
        w.add("requests", incoming);
        JsonArray outgoing = new JsonArray();
        for (String c : relay.store.outgoingRequests(uuid)) outgoing.add(relay.person(c));
        w.add("outgoing", outgoing);
        send(w, null);

        for (Store.Queued q : relay.store.drain(uuid)) {
            JsonObject j = JsonParser.parseString(q.json).getAsJsonObject();
            j.addProperty("queued", true);
            send(j, q.dataB64 == null ? null : Base64.getDecoder().decode(q.dataB64));
        }
        relay.broadcastPresence(uuid);
        return true;
    }

    private boolean spendMedia(int bytes) {
        long now = System.nanoTime();
        mediaBudget = Math.min(900_000, mediaBudget + (now - lastRefill) / 1e9 * 600_000);
        lastRefill = now;
        if (mediaBudget < bytes) return false;
        mediaBudget -= bytes;
        return true;
    }

    private void loop(DataInputStream in) throws IOException {
        while (true) {
            Frames.Frame f = Frames.read(in);
            switch (f.type()) {
                case "ping" -> send(msg("pong"), null);
                case "status" -> { status = f.str("status"); relay.broadcastPresence(uuid); }
                case "pstate" -> onPhoneState(f);
                case "pscreen", "psound", "psound_stop" -> onNearby(f);
                case "add" -> onAdd(f);
                case "accept" -> onAccept(f);
                case "decline" -> { String from = f.str("uuid"); if (from != null) relay.store.clearRequest(from, uuid); }
                case "cancel" -> { String to = f.str("uuid"); if (to != null) relay.store.clearRequest(uuid, to); }
                case "remove" -> onRemove(f);
                case "restore" -> onRestore(f);
                case "msg" -> onMessage(f);
                case "call" -> onCall(f);
                case "answer" -> onAnswer(f);
                case "decline_call", "hangup" -> {
                    RelayServer.Call c = relay.calls.get(f.str("callId"));
                    if (c != null && (c.caller.equals(uuid) || c.callee.equals(uuid)))
                        relay.endCall(c, f.type().equals("hangup") ? (c.answered ? "ended" : "cancelled") : "declined", uuid);
                }
                case "cstate", "v", "a" -> onMedia(f);
                case "typing" -> onTyping(f);
                case "read" -> onRead(f);
                case "set_avatar" -> onSetAvatar(f);
                case "get_avatar" -> onGetAvatar(f);
                case "up" -> relay.media.onUp(this, f);
                case "media_get" -> relay.media.onGet(this, f);
                case "g_post", "g_feed", "g_img", "g_like", "g_comment", "g_post_get", "g_delete", "g_follow", "g_profile",
                     "g_stories", "g_search" -> relay.gram.handle(this, f);
                default -> {}
            }
        }
    }

    private void onPhoneState(Frames.Frame f) {
        String newSrv = f.str("srv");
        int newState = f.json().has("s") ? f.json().get("s").getAsInt() : 0;
        if (f.json().has("case")) caseColor = f.json().get("case").getAsInt();
        String oldSrv = srv;
        if (oldSrv != null && !oldSrv.equals(newSrv) && phone != 0) relay.broadcastPhone(this, oldSrv, 0);
        srv = newSrv;
        phone = newState;
        if (newSrv == null) return;
        if (!newSrv.equals(oldSrv)) {
            // tell this player who on their new server already has a phone out
            JsonArray list = new JsonArray();
            for (Conn c : relay.online.values()) {
                if (c != this && newSrv.equals(c.srv) && c.phone != 0) {
                    JsonObject o = new JsonObject();
                    o.addProperty("uuid", c.uuid);
                    o.addProperty("s", c.phone);
                    o.addProperty("case", c.caseColor);
                    list.add(o);
                }
            }
            JsonObject snap = msg("pstates");
            snap.add("list", list);
            send(snap, null);
        }
        relay.broadcastPhone(this, newSrv, newState);
    }

    private void onAdd(Frames.Frame f) {
        String target = f.str("name");
        if (target == null || target.isBlank()) return;
        String[] who = relay.lookup(target.trim());
        JsonObject r = msg("add_result");
        r.addProperty("name", target);
        if (who == null) {
            r.addProperty("ok", false);
            r.addProperty("text", "No player called " + target + " has a phone yet.");
            send(r, null);
            return;
        }
        String to = who[0];
        relay.store.seen(to, who[1]);
        if (to.equals(uuid)) {
            r.addProperty("ok", false); r.addProperty("text", "That's you.");
            send(r, null); return;
        }
        if (relay.store.areContacts(uuid, to)) {
            r.addProperty("ok", false); r.addProperty("text", who[1] + " is already in your contacts.");
            send(r, null); return;
        }
        if (relay.store.hasRequest(to, uuid)) { // they already asked us: accept
            link(to);
            return;
        }
        relay.store.request(uuid, to);
        r.addProperty("ok", true);
        r.add("person", relay.person(to));
        send(r, null);
        JsonObject req = msg("request");
        req.add("from", relay.person(uuid));
        relay.send(to, req, null);
    }

    private void onAccept(Frames.Frame f) {
        String from = f.str("uuid");
        if (from == null || !relay.store.hasRequest(from, uuid)) return;
        link(from);
    }

    private void link(String other) {
        relay.store.link(uuid, other);
        JsonObject a = msg("contact_added");
        a.add("person", relay.person(other));
        send(a, null);
        JsonObject b = msg("contact_added");
        b.add("person", relay.person(uuid));
        relay.send(other, b, null);
    }

    /** the phone still has contacts the relay forgot: each pair is linked again once both phones say so */
    private void onRestore(Frames.Frame f) {
        if (!f.json().has("uuids") || !f.json().get("uuids").isJsonArray()) return;
        var arr = f.json().getAsJsonArray("uuids");
        if (arr.size() > 500) return;
        int n = 0;
        for (var e : arr) {
            String other = e.getAsString();
            if (other.length() > 40 || !other.matches("[0-9a-f-]+")) continue;
            if (relay.store.claim(uuid, other)) { link(other); n++; }
        }
        if (n > 0) System.out.println("[relay] restored " + n + " contacts for " + name);
    }

    private void onRemove(Frames.Frame f) {
        String other = f.str("uuid");
        if (other == null) return;
        relay.store.unlink(uuid, other);
        JsonObject o = msg("contact_removed");
        o.addProperty("uuid", uuid);
        relay.send(other, o, null);
    }

    private void onMessage(Frames.Frame f) {
        String to = f.str("to");
        String id = f.str("id");
        if (to == null || id == null) return;
        JsonObject ack = msg("sent");
        ack.addProperty("id", id);
        boolean group = f.json().has("group");
        if (group && !relay.store.areContacts(uuid, to) && !relay.store.shareContact(uuid, to)) {
            // a group member you have nothing to do with: they just don't get it from you
            ack.addProperty("ok", true);
            send(ack, null);
            return;
        }
        if (!group && !relay.store.areContacts(uuid, to)) {
            ack.addProperty("ok", false);
            ack.addProperty("text", "You can only text your contacts.");
            send(ack, null);
            return;
        }
        if (f.data().length > relay.maxImageBytes) {
            ack.addProperty("ok", false);
            ack.addProperty("text", f.json().has("voice") ? "That voice message is too long." : "That photo is too big.");
            send(ack, null);
            return;
        }
        String text = f.str("text");
        if (text != null && text.length() > 2000) text = text.substring(0, 2000);
        JsonObject m = msg("msg");
        m.addProperty("from", uuid);
        m.addProperty("fromName", name);
        m.addProperty("id", id);
        m.addProperty("text", text == null ? "" : text);
        m.addProperty("ts", System.currentTimeMillis());
        m.addProperty("img", f.data().length > 0);
        if (f.json().has("voice")) m.addProperty("voice", f.json().get("voice").getAsInt());
        // group chats, replies and tapbacks ride along
        if (f.str("video") != null && relay.media.exists(f.str("video"))) {
            m.addProperty("video", f.str("video"));
            if (f.json().has("vms")) m.addProperty("vms", f.json().get("vms").getAsLong());
        }
        for (String k : new String[]{"group", "gname", "reply", "react", "emoji"}) {
            String v = f.str(k);
            if (v != null && v.length() <= 200) m.addProperty(k, v);
        }
        if (f.json().has("members") && f.json().get("members").isJsonArray() && f.json().getAsJsonArray("members").size() <= 32)
            m.add("members", f.json().getAsJsonArray("members"));
        if (relay.online.containsKey(to)) relay.send(to, m, f.data());
        else relay.store.enqueue(to, m.toString(), f.data());
        ack.addProperty("ok", true);
        send(ack, null);
    }

    private long lastScreen;

    /** what's on your phone and the sounds it makes: passed to players on the same server (never stored) */
    private void onNearby(Frames.Frame f) {
        if (srv == null) return;
        if (f.type().equals("pscreen")) {
            long now = System.nanoTime();
            if (now - lastScreen < 150_000_000L || f.data().length > 24 * 1024) return; // a few small frames a second at most
            lastScreen = now;
        }
        JsonObject o = f.json().deepCopy();
        o.addProperty("uuid", uuid);
        relay.broadcastNearby(this, srv, o, f.type().equals("pscreen") ? f.data() : null);
    }

    /** "is typing…" bubbles: passed straight on, never stored */
    private void onTyping(Frames.Frame f) {
        String to = f.str("to");
        if (to == null || !relay.store.areContacts(uuid, to)) return;
        JsonObject o = msg("typing");
        o.addProperty("from", uuid);
        o.addProperty("on", f.bool("on"));
        relay.send(to, o, null);
    }

    /** read receipts: kept until the other person comes online */
    private void onRead(Frames.Frame f) {
        String to = f.str("to");
        if (to == null || !relay.store.areContacts(uuid, to)) return;
        JsonObject o = msg("read");
        o.addProperty("from", uuid);
        o.addProperty("ts", f.json().has("ts") ? f.json().get("ts").getAsLong() : System.currentTimeMillis());
        o.addProperty("at", System.currentTimeMillis());
        if (relay.online.containsKey(to)) relay.send(to, o, null);
        else relay.store.enqueue(to, o.toString(), null);
    }

    /** profile pictures: a small square image per player (empty = back to their skin) */
    private void onSetAvatar(Frames.Frame f) {
        byte[] img = f.data();
        if (img.length > 96 * 1024) { error("That picture is too big."); return; }
        relay.store.setAvatar(uuid, img);
        JsonObject ok = msg("avatar_ok");
        ok.addProperty("av", relay.store.avatarVersion(uuid));
        send(ok, null);
        relay.broadcastPresence(uuid);
    }

    private void onGetAvatar(Frames.Frame f) {
        String who = f.str("uuid");
        if (who == null) return;
        byte[] img = relay.store.avatar(who);
        JsonObject o = msg("avatar");
        o.addProperty("uuid", who);
        o.addProperty("av", relay.store.avatarVersion(who));
        send(o, img);
    }

    private void onCall(Frames.Frame f) {
        String to = f.str("to");
        String callId = f.str("callId");
        if (to == null || callId == null) return;
        JsonObject fail = msg("call_fail");
        fail.addProperty("callId", callId);
        if (!relay.store.areContacts(uuid, to)) { fail.addProperty("reason", "not_contact"); send(fail, null); return; }
        if (!relay.online.containsKey(to)) { fail.addProperty("reason", "offline"); send(fail, null); return; }
        if (relay.activeCallOf(to) != null) { fail.addProperty("reason", "busy"); send(fail, null); return; }
        RelayServer.Call mine = relay.activeCallOf(uuid);
        if (mine != null) relay.endCall(mine, "ended", uuid);
        try { UUID.fromString(callId); } catch (IllegalArgumentException e) { return; }
        RelayServer.Call c = new RelayServer.Call(callId, uuid, to);
        relay.calls.put(callId, c);
        JsonObject ring = msg("ring");
        ring.addProperty("callId", callId);
        ring.addProperty("from", uuid);
        ring.addProperty("fromName", name);
        ring.addProperty("video", f.bool("video"));
        relay.send(to, ring, null);
        JsonObject ok = msg("ringing");
        ok.addProperty("callId", callId);
        send(ok, null);
    }

    private void onAnswer(Frames.Frame f) {
        RelayServer.Call c = relay.calls.get(f.str("callId"));
        if (c == null || !c.callee.equals(uuid) || c.answered) return;
        c.answered = true;
        JsonObject o = msg("answered");
        o.addProperty("callId", c.id);
        relay.send(c.caller, o, null);
        send(o, null);
    }

    private void onMedia(Frames.Frame f) {
        RelayServer.Call c = relay.calls.get(f.str("callId"));
        if (c == null || !c.answered || !(c.caller.equals(uuid) || c.callee.equals(uuid))) return;
        // voice always goes through; only video is held to the budget (it's the big one)
        if (f.type().equals("v") && !spendMedia(f.data().length + 64)) return;
        relay.send(c.other(uuid), f.json(), f.data());
    }
}
