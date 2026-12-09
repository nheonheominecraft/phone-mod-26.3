package dev.phonemod.phone.data;

import com.google.gson.reflect.TypeToken;

import java.nio.file.Path;
import java.util.*;

/** Contacts, conversations and call history, saved per Minecraft account. */
public final class PhoneData {
    public static final class Person {
        public String uuid;
        public String name;
        public transient boolean online;
        public transient String status;
        public transient long av;

        public Person() {}
        public Person(String uuid, String name) { this.uuid = uuid; this.name = name; }
        public UUID id() { return UUID.fromString(uuid); }
    }

    public static final class Message {
        public String id;
        public boolean mine;
        public String text = "";
        public long ts;
        /** file name in .minecraft/phone/media, or null */
        public String image;
        /** voice message: file name in .minecraft/phone/media (16 kHz mu-law), and its length */
        public String voice;
        public int voiceMs;
        /** 0 sending, 1 sent, 2 failed (only for mine) */
        public int state = 1;
        public String error;
        /** in a group chat: who sent it (null for 1:1 chats and mine) */
        public String from, fromName;
        /** a video: its relay media id (the image is its first frame), and its length */
        public String video;
        public long videoMs;
        /** the message this one answers (its id), or null */
        public String replyTo;
        /** tapbacks: who (uuid, or "me") -> emoji */
        public Map<String, String> reactions;
    }

    public static final class Thread {
        public String uuid;
        public String name;
        public List<Message> messages = new ArrayList<>();
        public int unread;
        /** they've read my messages sent up to this time, at readAt */
        public long readUpTo, readAt;
        /** they're typing (shown until this time) */
        public transient long typingUntil;
        /** a group chat: the other people in it (uuids); null for a 1:1 chat */
        public List<String> members;
        public boolean group() { return members != null; }
        public Message last() { return messages.isEmpty() ? null : messages.get(messages.size() - 1); }
    }

    public static final class CallEntry {
        public String uuid, name;
        public long ts;
        public boolean incoming, video, missed;
        public int seconds;
    }

    private static final class Saved {
        List<Person> contacts = new ArrayList<>();
        List<Person> requests = new ArrayList<>();
        List<Person> outgoing = new ArrayList<>();
        Map<String, Thread> threads = new HashMap<>();
        List<CallEntry> calls = new ArrayList<>();
    }

    private static PhoneData instance;
    private static String loadedFor;

    public final LinkedHashMap<String, Person> contacts = new LinkedHashMap<>();
    public final LinkedHashMap<String, Person> requests = new LinkedHashMap<>();
    public final LinkedHashMap<String, Person> outgoing = new LinkedHashMap<>();
    public final Map<String, Thread> threads = new HashMap<>();
    public final List<CallEntry> calls = new ArrayList<>();
    private final Path file;

    private PhoneData(Path file) {
        this.file = file;
        Saved s = Json.read(file, new TypeToken<Saved>() {}.getType(), new Saved());
        if (s.contacts != null) for (Person p : s.contacts) contacts.put(p.uuid, p);
        if (s.requests != null) for (Person p : s.requests) requests.put(p.uuid, p);
        if (s.outgoing != null) for (Person p : s.outgoing) outgoing.put(p.uuid, p);
        if (s.threads != null) threads.putAll(s.threads);
        if (s.calls != null) calls.addAll(s.calls);
    }

    /** data for the Minecraft account currently signed in */
    public static PhoneData get() {
        String me = net.minecraft.client.Minecraft.getInstance().getUser().getProfileId().toString();
        if (instance == null || !me.equals(loadedFor)) {
            instance = new PhoneData(Json.dir("accounts").resolve(me + ".json"));
            loadedFor = me;
        }
        return instance;
    }

    public void save() {
        Saved s = new Saved();
        s.contacts = new ArrayList<>(contacts.values());
        s.requests = new ArrayList<>(requests.values());
        s.outgoing = new ArrayList<>(outgoing.values());
        s.threads = new HashMap<>(threads);
        s.calls = new ArrayList<>(calls);
        Json.writeAsync(file, s);
    }

    public Thread thread(String uuid, String name) {
        Thread t = threads.computeIfAbsent(uuid, k -> { Thread n = new Thread(); n.uuid = k; return n; });
        if (name != null) t.name = name;
        if (t.name == null) t.name = nameOf(uuid);
        return t;
    }

    public String nameOf(String uuid) {
        Person p = contacts.get(uuid);
        if (p != null) return p.name;
        Thread t = threads.get(uuid);
        if (t != null && t.name != null) return t.name;
        return "Unknown";
    }

    public List<Thread> sortedThreads() {
        List<Thread> l = new ArrayList<>();
        for (Thread t : threads.values()) if (!t.messages.isEmpty()) l.add(t);
        l.sort((a, b) -> Long.compare(b.last().ts, a.last().ts));
        return l;
    }

    public int totalUnread() {
        int n = 0;
        for (Thread t : threads.values()) n += t.unread;
        return n;
    }

    public List<Person> sortedContacts() {
        List<Person> l = new ArrayList<>(contacts.values());
        l.sort((a, b) -> {
            if (a.online != b.online) return a.online ? -1 : 1;
            return a.name.compareToIgnoreCase(b.name);
        });
        return l;
    }

    public void logCall(CallEntry e) {
        calls.add(0, e);
        while (calls.size() > 100) calls.remove(calls.size() - 1);
        save();
    }
}
