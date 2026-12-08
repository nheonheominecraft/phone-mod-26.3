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

    // media budget: bytes allowed per second, refilled continuously
    private double mediaBudget = 400_000;
    private long lastRefill = System.nanoTime();

    Conn(RelayServer relay, Socket socket) {
        this.relay = relay;
        this.socket = socket;
    }

    void close() { RelayServer.closeQuietly(socket); }

    void send(JsonObject json, byte[] data) {
        synchronized (writeLock) {
            if (out == null) return;
            try {
                Frames.write(out, json, data);
            } catch (IOException e) {
                RelayServer.closeQuietly(socket);
            }
        }
    }

    private static JsonObject msg(String type) {
        JsonObject o = new JsonObject();
        o.addProperty("t", type);
        return o;
    }

    private void error(String text) {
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
            if (!handshake(in)) return;
            loop(in);
        } catch (IOException ignored) {
        } catch (Exception e) {
            System.err.println("[relay] connection error: " + e);
        } finally {
            if (uuid != null) {
                if (relay.online.remove(uuid, this)) {
                    RelayServer.Call c = relay.activeCallOf(uuid);
                    if (c != null) relay.endCall(c, "disconnected", uuid);
                    relay.broadcastPresence(uuid);
                    System.out.println("[relay] " + name + " disconnected");
                }
            }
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
            String[] who = relay.hasJoined(claimedName, serverId);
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
        mediaBudget = Math.min(400_000, mediaBudget + (now - lastRefill) / 1e9 * 250_000);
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
                case "add" -> onAdd(f);
                case "accept" -> onAccept(f);
                case "decline" -> { String from = f.str("uuid"); if (from != null) relay.store.clearRequest(from, uuid); }
                case "cancel" -> { String to = f.str("uuid"); if (to != null) relay.store.clearRequest(uuid, to); }
                case "remove" -> onRemove(f);
                case "msg" -> onMessage(f);
                case "call" -> onCall(f);
                case "answer" -> onAnswer(f);
                case "decline_call", "hangup" -> {
                    RelayServer.Call c = relay.calls.get(f.str("callId"));
                    if (c != null && (c.caller.equals(uuid) || c.callee.equals(uuid)))
                        relay.endCall(c, f.type().equals("hangup") ? (c.answered ? "ended" : "cancelled") : "declined", uuid);
                }
                case "cstate", "v", "a" -> onMedia(f);
                default -> {}
            }
        }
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
        if (!relay.store.areContacts(uuid, to)) {
            ack.addProperty("ok", false);
            ack.addProperty("text", "You can only text your contacts.");
            send(ack, null);
            return;
        }
        if (f.data().length > relay.maxImageBytes) {
            ack.addProperty("ok", false);
            ack.addProperty("text", "That photo is too big.");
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
        if (relay.online.containsKey(to)) relay.send(to, m, f.data());
        else relay.store.enqueue(to, m.toString(), f.data());
        ack.addProperty("ok", true);
        send(ack, null);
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
        if (!spendMedia(f.data().length + 64)) return; // over budget: drop the frame
        relay.send(c.other(uuid), f.json(), f.data());
    }
}
