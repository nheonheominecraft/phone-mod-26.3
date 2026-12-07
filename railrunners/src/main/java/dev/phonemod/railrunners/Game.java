package dev.phonemod.railrunners;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Rail Runners: three lanes, trains, barriers, diamonds, and a zombie on your heels.
 * Pure Java (no Minecraft classes) so it can be tested on its own.
 */
public final class Game {
    public enum State { READY, RUNNING, PAUSED, CRASHED, REVIVE, OVER }

    public interface Sounds {
        void coin();
        void jump();
        void crash();
        void stumble();
        void key();
    }

    public static final float LANE = 1.5f;
    static final float TRAIN_W = 1.3f, TRAIN_H = 2.4f;

    static final class Obstacle {
        int kind; // 0 train, 1 low barrier, 2 high barrier
        int lane;
        float z, len, vz;
        int color;
        int[] front;
        boolean hit;
    }

    static final class Pickup {
        int lane;
        float z, y;
        boolean key, taken;
    }

    // ---------- state ----------
    public State state = State.READY;
    public long score, best;
    public int coins, totalCoins, keys = 2;
    public int multiplier = 1;
    public float distance;
    public float stateTime;

    float speed = 10f;
    float x, y, vy, z;
    int lane, prevLane;
    float roll, stumbleTimer, invincible;
    float chaserDist = 2.2f; // how far behind the zombie is
    float runPhase;
    int revivesUsed;

    final List<Obstacle> obstacles = new ArrayList<>();
    final List<Pickup> pickups = new ArrayList<>();
    float genZ;
    final float[] laneBlockedUntil = new float[3];
    Random rng = new Random();

    // ---------- rendering ----------
    public final Raster r;
    public int[] skin;
    public boolean slim;
    final int[] zombie = Sprites.zombieSkin();
    private final int[][] trainFronts;
    private final int[] lowStripes = Sprites.stripes(0xFFE8E8E8, 0xFFD4202A);
    private final int[] highStripes = Sprites.stripes(0xFFFFC800, 0xFF1B1B1B);
    private static final int[] TRAIN_COLORS = {0xFF1F4FA8, 0xFFB03030, 0xFF8A8F98, 0xFF2A8C7A, 0xFFE0E0E0, 0xFF6A3FA0};
    private final Sounds sounds;

    public Game(int w, int h, Sounds sounds) {
        this.sounds = sounds;
        r = new Raster(w, h);
        r.focal = w * 0.92f;
        r.cy = h * 0.30f;
        trainFronts = new int[TRAIN_COLORS.length][];
        for (int i = 0; i < TRAIN_COLORS.length; i++) trainFronts[i] = Sprites.trainFront(TRAIN_COLORS[i]);
        reset();
    }

    public void reset() {
        obstacles.clear();
        pickups.clear();
        x = y = vy = z = 0;
        lane = prevLane = 0;
        roll = stumbleTimer = 0;
        invincible = 0;
        speed = 10f;
        distance = 0;
        score = 0;
        coins = 0;
        multiplier = 1;
        chaserDist = 2.2f;
        revivesUsed = 0;
        genZ = 25;
        java.util.Arrays.fill(laneBlockedUntil, 0);
        stateTime = 0;
        rng = new Random();
    }

    // ---------- input ----------

    public void left() { move(-1); }
    public void right() { move(1); }

    private void move(int d) {
        if (state == State.READY) { start(); }
        if (state != State.RUNNING) return;
        int target = lane + d;
        if (target < -1 || target > 1) { stumble(); return; }
        // is there a train beside us?
        for (Obstacle o : obstacles) {
            if (o.kind == 0 && o.lane == target && z + 0.3f > o.z && z - 0.3f < o.z + o.len && y < TRAIN_H - 0.2f) {
                stumble();
                return;
            }
        }
        prevLane = lane;
        lane = target;
    }

    public void up() {
        if (state == State.READY) { start(); return; }
        if (state != State.RUNNING) return;
        if (y <= 0.001f) {
            vy = 9f;
            roll = 0;
            sounds.jump();
        }
    }

    public void down() {
        if (state == State.READY) { start(); return; }
        if (state != State.RUNNING) return;
        if (y > 0.001f) vy = -16f;
        roll = 0.75f;
    }

    public void start() {
        if (state == State.READY || state == State.OVER) {
            reset();
            state = State.RUNNING;
            stateTime = 0;
        }
    }

    public void togglePause() {
        if (state == State.RUNNING) state = State.PAUSED;
        else if (state == State.PAUSED) state = State.RUNNING;
    }

    public void revive() {
        if (state != State.REVIVE || keys < reviveCost()) return;
        keys -= reviveCost();
        revivesUsed++;
        obstacles.removeIf(o -> o.z < z + 18 && o.z + o.len > z - 2);
        java.util.Arrays.fill(laneBlockedUntil, z + 18);
        y = 0; vy = 0; roll = 0;
        invincible = 2f;
        chaserDist = 6f;
        state = State.RUNNING;
        stateTime = 0;
    }

    public int reviveCost() { return 1 << revivesUsed; }

    public void giveUp() {
        if (state == State.REVIVE || state == State.CRASHED) {
            state = State.OVER;
            stateTime = 0;
        }
    }

    // ---------- simulation ----------

    public void update(float dt) {
        stateTime += dt;
        if (state == State.READY) {
            runPhase += dt * 4;
            return;
        }
        if (state == State.PAUSED || state == State.OVER) return;
        if (state == State.CRASHED) {
            if (stateTime > 0.8f) { state = State.REVIVE; stateTime = 0; }
            return;
        }
        if (state == State.REVIVE) {
            if (stateTime > 5f) giveUp();
            return;
        }

        speed = Math.min(24f, 10f + distance * 0.008f);
        float dz = speed * dt;
        z += dz;
        distance += dz;
        score += Math.round(dz * multiplier * 3);
        runPhase += dt * speed * 1.1f;

        // sideways
        float tx = lane * LANE;
        x += (tx - x) * Math.min(1f, dt * 14f);
        // vertical
        if (y > 0 || vy > 0) {
            vy -= 28f * dt;
            y += vy * dt;
            if (y <= 0) { y = 0; vy = 0; }
        }
        if (roll > 0) roll -= dt;
        if (invincible > 0) invincible -= dt;
        if (stumbleTimer > 0) stumbleTimer -= dt;

        // the zombie falls back unless you keep tripping
        float targetChaser = stumbleTimer > 0 ? 1.8f : (stateTime < 2.5f ? 2.2f : 9f);
        chaserDist += (targetChaser - chaserDist) * Math.min(1f, dt * (stumbleTimer > 0 ? 4f : 0.5f));

        // moving trains
        for (Obstacle o : obstacles) if (o.vz != 0) o.z += o.vz * dt;

        collide();
        pickups(dt);
        generate();
        obstacles.removeIf(o -> o.z + o.len < z - 8);
        pickups.removeIf(p -> p.z < z - 4 || p.taken);
    }

    private void collide() {
        if (invincible > 0) return;
        float height = roll > 0 ? 0.9f : 1.75f;
        for (Obstacle o : obstacles) {
            if (o.hit) continue;
            if (Math.abs(o.lane * LANE - x) > 0.9f) continue;
            float front = o.z, back = o.z + (o.kind == 0 ? o.len : 0.25f);
            if (z + 0.25f < front || z - 0.25f > back) continue;
            boolean crash = switch (o.kind) {
                case 0 -> y < TRAIN_H - 0.1f;
                case 1 -> y < 0.55f;
                default -> y + height > 1.15f && y < 1.9f;
            };
            if (!crash) continue;
            // clipping the side of something while changing lanes is only a stumble
            if (Math.abs(o.lane * LANE - x) > 0.55f) {
                o.hit = true;
                lane = prevLane;
                stumble();
                continue;
            }
            o.hit = true;
            crash();
            return;
        }
    }

    private void stumble() {
        sounds.stumble();
        if (stumbleTimer > 0 && state == State.RUNNING) {
            crash(); // caught
            return;
        }
        stumbleTimer = 3f;
    }

    private void crash() {
        sounds.crash();
        state = State.CRASHED;
        stateTime = 0;
        best = Math.max(best, score);
    }

    private void pickups(float dt) {
        for (Pickup p : pickups) {
            if (p.taken) continue;
            if (Math.abs(p.lane * LANE - x) < 0.7f && Math.abs(p.z - z) < 0.6f && Math.abs(p.y - (y + 0.8f)) < 1.2f) {
                p.taken = true;
                if (p.key) { keys++; sounds.key(); }
                else { coins++; totalCoins++; sounds.coin(); }
            }
        }
    }

    // ---------- track generation ----------

    private void generate() {
        while (genZ < z + 75) {
            row(genZ);
            genZ += 9 + rng.nextFloat() * 7 - Math.min(4, distance / 600f);
        }
    }

    private void row(float at) {
        int[] kinds = new int[3];   // -1 empty, 0 train, 1 low, 2 high
        int trains = 0;
        for (int l = 0; l < 3; l++) {
            if (laneBlockedUntil[l] > at) { kinds[l] = -2; trains++; continue; }
            float roll = rng.nextFloat();
            kinds[l] = roll < 0.30f ? 0 : roll < 0.45f ? 1 : roll < 0.58f ? 2 : -1;
        }
        // never block every lane with trains
        for (int l = 0; l < 3; l++) if (kinds[l] == 0) trains++;
        while (trains >= 3) {
            int l = rng.nextInt(3);
            if (kinds[l] == 0) { kinds[l] = rng.nextBoolean() ? -1 : 1 + rng.nextInt(2); trains--; }
        }
        for (int l = 0; l < 3; l++) {
            int lane = l - 1;
            switch (kinds[l]) {
                case 0 -> {
                    Obstacle o = new Obstacle();
                    o.kind = 0;
                    o.lane = lane;
                    o.z = at;
                    o.len = 6 + rng.nextInt(3) * 4;
                    int ci = rng.nextInt(TRAIN_COLORS.length);
                    o.color = TRAIN_COLORS[ci];
                    o.front = trainFronts[ci];
                    if (distance > 150 && rng.nextFloat() < 0.25f) {
                        o.vz = -(4 + rng.nextFloat() * 3);
                        o.z += 25; // starts further out, drives toward you
                    }
                    obstacles.add(o);
                    laneBlockedUntil[l] = o.z + o.len + (o.vz != 0 ? 30 : 4);
                    if (rng.nextFloat() < 0.5f) coinLine(lane, at - 6, 4, 0);
                }
                case 1, 2 -> {
                    Obstacle o = new Obstacle();
                    o.kind = kinds[l];
                    o.lane = lane;
                    o.z = at;
                    obstacles.add(o);
                    if (kinds[l] == 1 && rng.nextFloat() < 0.6f) coinArc(lane, at);
                }
                case -1 -> {
                    if (rng.nextFloat() < 0.45f) coinLine(lane, at - 2, 5 + rng.nextInt(4), 0);
                    else if (rng.nextFloat() < 0.012f + Math.min(0.02f, distance / 50000f)) {
                        Pickup k = new Pickup();
                        k.lane = lane; k.z = at; k.y = 0.8f; k.key = true;
                        pickups.add(k);
                    }
                }
                default -> {}
            }
        }
    }

    private void coinLine(int lane, float from, int n, float y) {
        for (int i = 0; i < n; i++) {
            Pickup p = new Pickup();
            p.lane = lane;
            p.z = from + i * 1.3f;
            p.y = 0.7f + y;
            pickups.add(p);
        }
    }

    private void coinArc(int lane, float center) {
        for (int i = -3; i <= 3; i++) {
            Pickup p = new Pickup();
            p.lane = lane;
            p.z = center + i * 0.9f;
            float t = i / 3.5f;
            p.y = 0.7f + 1.3f * (1 - t * t);
            pickups.add(p);
        }
    }

    // ---------- drawing ----------

    private static int hash(int a, int b) {
        int h = a * 73856093 ^ b * 19349663;
        h ^= h >>> 13;
        h *= 0x5bd1e995;
        return h ^ (h >>> 15);
    }

    private int floorAt(float wx, float wz) {
        int px = (int) Math.floor(wx * 5), pz = (int) Math.floor(wz * 5);
        int n = hash(px, pz) & 15;
        float ax = Math.abs(wx);
        if (ax < 2.35f) {
            // which lane's tracks?
            float lc = Math.round(wx / LANE) * LANE;
            float d = wx - lc;
            float ad = Math.abs(d);
            if (Math.abs(ad - 0.42f) < 0.06f) return 0xFF9AA2AB - (n < 3 ? 0x101010 : 0);       // rails
            if (Math.abs(ad - 0.42f) < 0.1f) return 0xFF5A5F66;                                 // rail base
            float f = wz / 0.75f - (float) Math.floor(wz / 0.75f);
            if (ad < 0.62f && f < 0.32f) return n < 4 ? 0xFF5E4127 : 0xFF6E4C2E;                // sleepers
            return n < 5 ? 0xFF6F6A64 : n < 10 ? 0xFF7D7871 : 0xFF8A847C;                       // gravel
        }
        if (ax < 2.7f) return n < 8 ? 0xFFA8A49C : 0xFF9C988F;                                // concrete lip
        int g = hash(px / 2, pz / 2) & 7;
        return g < 3 ? 0xFF5E9E3E : g < 6 ? 0xFF67A843 : 0xFF71B24B;                          // grass
    }

    public void render() {
        Raster r = this.r;
        r.camX = x * 0.55f;
        r.camY = 3.4f + y * 0.45f;
        r.camZ = z - 4.6f;
        r.pitch = 0.42f;
        r.fogColor = 0xFFB9DDF7;
        r.fogStart = 30;
        r.fogEnd = 62;
        r.begin();
        r.skyAndFloor(0xFF5FA8F0, 0xFFB9DDF7, 0, this::floorAt);

        scenery();
        for (Obstacle o : obstacles) drawObstacle(o);
        float spin = (float) Math.cos(stateTime * 5);
        for (Pickup p : pickups) {
            if (p.taken || p.z < r.camZ + 0.5f || p.z > r.camZ + 60) continue;
            r.sprite(p.lane * LANE, p.y, p.z, 0.55f, p.key ? Sprites.KEY : Sprites.DIAMOND, 10, p.key ? 1 : spin);
        }
        boolean blink = invincible > 0 && ((int) (invincible * 10) % 2 == 0);
        if (!blink && skin != null) drawHumanoid(skin, slim, x, y, z, runPhase, roll > 0, state == State.READY);
        if (state == State.READY) {
            drawHumanoid(zombie, false, x - 1.1f, 0, z - 1.6f, runPhase + 1.3f, false, true);
        } else if (chaserDist < 5f) {
            // runs a little off to the side so you can still see yourself
            float side = x <= 0 ? 0.95f : -0.95f;
            drawHumanoid(zombie, false, x + side, 0, z - chaserDist, runPhase * 0.95f + 1.3f, false, false);
        }
    }

    private void scenery() {
        int start = (int) Math.floor(r.camZ / 5f);
        for (int i = start; i < start + 13; i++) {
            float zz = i * 5f;
            for (int side = -1; side <= 1; side += 2) {
                int h = hash(i, side * 7 + 3);
                int kind = h & 3;
                float baseX = side * (3.4f + ((h >>> 4) & 3) * 0.4f);
                if (kind == 0) {
                    // tree
                    float tx = baseX + side * 0.5f;
                    r.box(tx - 0.2f, 0, zz, tx + 0.2f, 1.6f, zz + 0.4f, solid(0xFF6B4A2A));
                    r.box(tx - 1.0f, 1.4f, zz - 0.6f, tx + 1.0f, 3.2f, zz + 1.0f, solid(((h >>> 8) & 1) == 0 ? 0xFF3E8A2E : 0xFF4E9A36));
                } else if (kind == 1 || kind == 2) {
                    // house / station block
                    float bh = 2.5f + ((h >>> 6) & 3);
                    float bx0 = side < 0 ? baseX - 3.0f : baseX;
                    float bx1 = side < 0 ? baseX : baseX + 3.0f;
                    int col = switch ((h >>> 10) & 3) {
                        case 0 -> 0xFFB98E5C; case 1 -> 0xFF9A9A9A; case 2 -> 0xFFC8B48A; default -> 0xFF8C5A3C;
                    };
                    r.box(bx0, 0, zz, bx1, bh, zz + 3.5f, new int[]{0xFF6A4A3A, col, col, col, col, col});
                    // a window on the side facing the tracks
                    float wx = side < 0 ? bx1 + 0.01f : bx0 - 0.01f;
                    r.box(Math.min(wx, wx - side * 0.02f), bh * 0.45f, zz + 1.0f, Math.max(wx, wx - side * 0.02f), bh * 0.75f, zz + 2.4f,
                        solid(0xFF2C3E58));
                } else {
                    // lamp post
                    float lx = side * 2.85f;
                    r.box(lx - 0.07f, 0, zz, lx + 0.07f, 2.6f, zz + 0.14f, solid(0xFF3A3A3A));
                    r.box(lx - 0.18f, 2.6f, zz - 0.1f, lx + 0.18f, 2.8f, zz + 0.24f, solid(0xFFFFE9A8));
                }
            }
        }
    }

    private static int[] solid(int c) { return new int[]{c, c, c, c, c, c}; }

    private void drawObstacle(Obstacle o) {
        if (o.z > r.camZ + 65 || o.z + Math.max(o.len, 0.3f) < r.camZ) return;
        float cx = o.lane * LANE;
        switch (o.kind) {
            case 0 -> {
                float x0 = cx - TRAIN_W / 2, x1 = cx + TRAIN_W / 2;
                int body = o.color;
                int roof = Raster.shade(body, 0.8f);
                r.box(x0, 0.15f, o.z, x1, TRAIN_H, o.z + o.len, new int[]{roof, 0xFF222222, body, body, body, body});
                r.texFace(x0, 0.15f, x1, TRAIN_H, o.z - 0.01f, o.front, 20, 28, 1f);
                // window strip along the sides
                for (float wz = o.z + 0.8f; wz < o.z + o.len - 0.8f; wz += 1.6f) {
                    r.box(x0 - 0.02f, 1.3f, wz, x0, 1.9f, wz + 1.0f, solid(0xFF26354A));
                    r.box(x1, 1.3f, wz, x1 + 0.02f, 1.9f, wz + 1.0f, solid(0xFF26354A));
                }
                // wheels
                r.box(x0 + 0.1f, 0, o.z + 0.4f, x1 - 0.1f, 0.2f, o.z + o.len - 0.4f, solid(0xFF1A1A1A));
            }
            case 1 -> {
                float x0 = cx - 0.65f, x1 = cx + 0.65f;
                r.box(x0, 0, o.z, x0 + 0.1f, 0.6f, o.z + 0.12f, solid(0xFF555555));
                r.box(x1 - 0.1f, 0, o.z, x1, 0.6f, o.z + 0.12f, solid(0xFF555555));
                r.box(x0, 0.25f, o.z - 0.02f, x1, 0.55f, o.z + 0.1f, solid(0xFFD4202A));
                r.texFace(x0, 0.25f, x1, 0.55f, o.z - 0.03f, lowStripes, 16, 6, 1f);
            }
            default -> {
                float x0 = cx - 0.7f, x1 = cx + 0.7f;
                r.box(x0, 0, o.z, x0 + 0.12f, 1.95f, o.z + 0.12f, solid(0xFF444444));
                r.box(x1 - 0.12f, 0, o.z, x1, 1.95f, o.z + 0.12f, solid(0xFF444444));
                r.box(x0, 1.2f, o.z - 0.02f, x1, 1.9f, o.z + 0.1f, solid(0xFFFFC800));
                r.texFace(x0, 1.2f, x1, 1.9f, o.z - 0.03f, highStripes, 16, 6, 1f);
            }
        }
    }

    /** a Minecraft-shaped player made of six boxes, textured with a 64x64 skin */
    private void drawHumanoid(int[] tex, boolean slimArms, float px, float py, float pz, float phase, boolean rolling, boolean idle) {
        final float s = 1.75f / 32f; // one skin pixel
        float swing = idle ? (float) Math.sin(phase * 0.5f) * 0.1f : (float) Math.sin(phase) * 1.0f;
        float lift = idle ? 0 : (float) Math.abs(Math.sin(phase)) * 0.06f;
        float by = py + lift;
        float yScale = rolling ? 0.5f : 1f;
        int armW = slimArms ? 3 : 4;

        // legs: 12 px tall, pivot at hip
        float hip = by + 12 * s * yScale;
        float legTop = hip;
        float[] rotL = {hip, pz, swing};
        float[] rotR = {hip, pz, -swing};
        r.box(px - 4 * s, by, pz - 2 * s, px, legTop, pz + 2 * s, null, tex, 64, new int[]{16, 48, 4, 12, 4}, rolling ? null : rotL);
        r.box(px, by, pz - 2 * s, px + 4 * s, legTop, pz + 2 * s, null, tex, 64, new int[]{0, 16, 4, 12, 4}, rolling ? null : rotR);
        // body
        float bodyTop = hip + 12 * s * yScale;
        r.box(px - 4 * s, hip, pz - 2 * s, px + 4 * s, bodyTop, pz + 2 * s, null, tex, 64, new int[]{16, 16, 8, 12, 4}, null);
        // arms, swing opposite to legs
        float shoulder = bodyTop;
        float armBottom = shoulder - 12 * s * yScale;
        float[] armRotL = {shoulder, pz, -swing * 0.9f};
        float[] armRotR = {shoulder, pz, swing * 0.9f};
        r.box(px - (4 + armW) * s, armBottom, pz - 2 * s, px - 4 * s, shoulder, pz + 2 * s, null, tex, 64,
            new int[]{32, 48, armW, 12, 4}, armRotL);
        r.box(px + 4 * s, armBottom, pz - 2 * s, px + (4 + armW) * s, shoulder, pz + 2 * s, null, tex, 64,
            new int[]{40, 16, armW, 12, 4}, armRotR);
        // head + hat layer
        float headTop = bodyTop + 8 * s;
        r.box(px - 4 * s, bodyTop, pz - 4 * s, px + 4 * s, headTop, pz + 4 * s, null, tex, 64, new int[]{0, 0, 8, 8, 8}, null);
        float o = 0.5f * s;
        r.box(px - 4 * s - o, bodyTop - o, pz - 4 * s - o, px + 4 * s + o, headTop + o, pz + 4 * s + o, null, tex, 64,
            new int[]{32, 0, 8, 8, 8}, null);
    }
}
