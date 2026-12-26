package kr.jhrpg.plugin;

import kr.jhrpg.plugin.DungeonConfig.DungeonDef;

import java.util.ArrayList;
import java.util.List;

/**
 * 던전 한 곳의 설계도. 좌표는 모두 보스방 한가운데 바닥을 (0, 0, 0)으로 본 값이고, 사람은 y=1 에 선다.
 * 남쪽(+z) 끝에서 들어와 북쪽으로: 탐험 구역(A) → 문 → 싸움터(B) → 문 → 시련의 길(C) → 보스 문 → 보스방.
 * 그림은 청크가 처음 만들어질 때 한 번만 그린다. 기믹이 쓰는 자리(goals 등)는 그림 없이도 읽을 수 있다.
 */
abstract class DungeonSite {
    static final int TOP = 20, DEPTH = -12;
    /** 문 세 개의 자리(z)와 너비의 절반, 높이 */
    static final int GATE_HALF = 2, GATE_H = 5;

    final int r;
    /** c0~c1: 시련의 길, b0~b1: 싸움터, a0~a1: 탐험 구역 (z) */
    final int c0, c1, b0, b1, a0, a1;
    /** 첫 기믹의 물건 자리 {x, z}. 뜻은 던전마다 다르다 */
    final List<int[]> goals = new ArrayList<>();
    /** 숨은 상자 자리 {x, y, z} */
    final List<int[]> chests = new ArrayList<>();
    /** 문을 막는 블록 */
    String gate = "iron_bars";
    private final Kit wall, floor;
    private Canvas c;

    DungeonSite(DungeonDef def, String wall, String floor) {
        r = def.arenaRadius();
        c0 = r + 9; c1 = c0 + 44;
        b0 = c1 + 4; b1 = b0 + 30;
        a0 = b1 + 4; a1 = a0 + 56;
        this.wall = new Kit(wall);
        this.floor = new Kit(floor);
    }

    static DungeonSite of(DungeonDef def) {
        return switch (def.theme()) {
            case ASH -> new Ash(def);
            case FROST -> new Frost(def);
            case EMBER -> new Ember(def);
            case MOSS -> new Moss(def);
            case MOON -> new Moon(def);
            case TIDE -> new Tide(def);
            case SUN -> new Sun(def);
            case DRAGON -> new Dragon(def);
        };
    }

    /** 문 i (0: 탐험→싸움터, 1: 싸움터→시련, 2: 보스 문)의 z */
    int gateZ(int i) { return i == 0 ? b1 + 2 : i == 1 ? c1 + 2 : r + 5; }

    /** 단계마다 다시 시작하는 자리의 z */
    int checkpoint(int stage) { return stage == 0 ? a1 - 4 : stage == 1 ? a0 + 2 : stage == 2 ? b0 + 1 : c0 + 1; }

    abstract void art();

    final Canvas draw() {
        c = new Canvas();
        shell();
        art();
        for (int i = 0; i < 3; i++) doorway(gateZ(i), i == 2 ? 4 : 2);
        arena();
        for (int i = 0; i < 3; i++) seal(gateZ(i));
        c.connect();
        var done = c;
        c = null;
        return done;
    }

    /** 바위 덩어리. 여기서 방을 파낸다 */
    private void shell() {
        for (int z = r - 2; z <= a1 + 6; z++) {
            int half = z > a0 - 3 ? 35 : 21;
            for (int x = -half; x <= half; x++) for (int y = DEPTH; y <= top(x, z); y++) set(x, y, z, wall.at(x, y, z));
        }
    }

    /** 바위의 높이. 하늘이 열린 던전은 가장자리가 들쭉날쭉하다 */
    int top(int x, int z) { return open() ? 13 + (int) (noise(x, z, 9) * 9) : TOP; }

    boolean open() { return false; }

    private void doorway(int z, int deep) {
        for (int d = -deep; d <= deep; d++) for (int x = -GATE_HALF - 1; x <= GATE_HALF + 1; x++) {
            boolean side = Math.abs(x) > GATE_HALF;
            for (int y = 0; y <= GATE_H + 1; y++) set(x, y, z + d, side || y > GATE_H ? trim() : y == 0 ? floor.at(x, y, z + d) : "air");
        }
        for (int e : new int[]{-1, 1}) for (int s : new int[]{-1, 1}) set(e * (GATE_HALF + 1), 3, z + s * deep, light());
    }

    /** 문이 있는 면을 끝에서 끝까지 막는다. 벽을 타고 넘어가지 못하게 땅 위로는 보이지 않는 벽을 세운다 */
    private void seal(int z) {
        for (int x = -37; x <= 37; x++) for (int y = 1; y <= 40; y++) {
            if (Math.abs(x) <= GATE_HALF && y <= GATE_H) continue;
            var d = c.get(x, y, z);
            if (d == null || !d.getMaterial().isSolid()) set(x, y, z, !open() && y <= TOP ? wall.at(x, y, z) : "barrier");
        }
    }

    abstract String trim();

    abstract String light();

    // ── 보스방 ──

    /** 바닥 문양 재료: 가장자리, 고리, 안쪽 원, 바닥 둘, 기둥, 기둥 지붕 */
    abstract String[] arenaKit();

    private void arena() {
        var k = arenaKit();
        int ring = r / 2, out = r + 7;
        for (int x = -out; x <= out; x++) for (int z = -out; z <= out; z++) {
            double d = Math.hypot(x, z);
            if (d > out) continue;
            if (d > r + 0.5) {
                if (z > r - 2 && Math.abs(x) <= GATE_HALF + 1 && z <= r + 9) continue; // 보스 문 길
                int h = open() ? 11 + (int) (noise(x, z, 7) * 9) : 15 + (int) (noise(x, z, 6) * 4);
                for (int y = DEPTH / 2; y <= h; y++) set(x, y, z, wall.at(x, y, z));
                continue;
            }
            var f = d > r - 0.5 ? k[0] : Math.abs(d - ring) < 0.5 ? k[1] : Math.abs(d - 3) < 0.5 ? k[2] : ((int) d) % 2 == 0 ? k[3] : k[4];
            set(x, 0, z, f);
            for (int y = -3; y < 0; y++) set(x, y, z, wall.at(x, y, z));
            for (int y = 1; y <= TOP + 4; y++) set(x, y, z, "air");
            if (!open()) { // 가운데가 뚫린 둥근 천장
                int y = 13 + (int) (6 * Math.sqrt(Math.max(0, 1 - d * d / (r * r + 1.0))));
                if (d > r * 0.42) for (int i = 0; i < 2; i++) set(x, y + i, z, wall.at(x, y, z));
            }
        }
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            set((int) Math.round(Math.cos(a) * ring), 0, (int) Math.round(Math.sin(a) * ring), light());
            a += Math.PI / 8;
            int px = (int) Math.round(Math.cos(a) * (r - 1)), pz = (int) Math.round(Math.sin(a) * (r - 1));
            for (int y = 1; y <= 9; y++) set(px, y, pz, y % 4 == 0 ? trim() : k[5]);
            set(px, 10, pz, light());
            set(px, 11, pz, k[6]);
        }
        set(0, 0, 0, k[2]);
        wallDecor();
    }

    /** 보스방 벽을 따라 놓을 장식 */
    void wallDecor() {}

    /** 벽 바로 안쪽을 도는 자리마다. 문 앞은 비운다 */
    final void around(int count, double inset, Spot spot) {
        for (int i = 0; i < count; i++) {
            double a = Math.PI * 2 * i / count + 0.2;
            int x = (int) Math.round(Math.cos(a) * (r - inset)), z = (int) Math.round(Math.sin(a) * (r - inset));
            if (z > 0 && Math.abs(x) < 5) continue;
            spot.at(x, z, i);
        }
    }

    interface Spot { void at(int x, int z, int i); }

    // ── 그리기 도구 ──

    /** "재료 비중 재료 비중 …" 을 자리마다 정해진 난수로 섞는다 */
    static final class Kit {
        private final List<String> names = new ArrayList<>();

        Kit(String spec) {
            var p = spec.split(" ");
            for (int i = 0; i < p.length; i += 2) for (int n = Integer.parseInt(p[i + 1]); n > 0; n--) names.add(p[i]);
        }

        /** 이웃한 칸끼리 비슷한 재료가 모이게 한다. 완전히 제멋대로면 바둑판처럼 어지럽다 */
        String at(int x, int y, int z) {
            double v = 0.72 * noise(x + y * 0.9 + 40, z - y * 0.9 - 40, 3.6) + 0.28 * rnd(x, y, z);
            return names.get((int) (Math.clamp((v - 0.5) * 1.7 + 0.5, 0, 0.9999) * names.size()));
        }
    }

    static double rnd(int x, int y, int z) {
        long h = x * 73428767L ^ y * 912931L ^ z * 42317861L;
        h = (h ^ h >>> 13) * 0x9E3779B97F4A7C15L;
        h ^= h >>> 32;
        h = h * 0xD6E8FEB86659FD93L;
        return (h >>> 40) / (double) (1 << 24);
    }

    /** 부드러운 잡음 0~1 */
    static double noise(double x, double z, double size) {
        x /= size; z /= size;
        int ix = (int) Math.floor(x), iz = (int) Math.floor(z);
        double fx = x - ix, fz = z - iz;
        fx = fx * fx * (3 - 2 * fx); fz = fz * fz * (3 - 2 * fz);
        double a = rnd(ix, 7, iz) * (1 - fx) + rnd(ix + 1, 7, iz) * fx, b = rnd(ix, 7, iz + 1) * (1 - fx) + rnd(ix + 1, 7, iz + 1) * fx;
        return a * (1 - fz) + b * fz;
    }

    final void set(int x, int y, int z, String spec) { c.set(x, y, z, spec); }

    final String get(int x, int y, int z) {
        var d = c.get(x, y, z);
        return d == null ? "air" : d.getMaterial().getKey().getKey();
    }

    final boolean solid(int x, int y, int z) {
        var d = c.get(x, y, z);
        return d != null && d.getMaterial().isOccluding();
    }

    final void box(int x0, int y0, int z0, int x1, int y1, int z1, String spec) {
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++) for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) set(x, y, z, spec);
    }

    final void ball(double cx, double cy, double cz, double rx, double ry, double rz, String spec) {
        for (int x = (int) (cx - rx); x <= cx + rx; x++) for (int y = (int) (cy - ry); y <= cy + ry; y++) for (int z = (int) (cz - rz); z <= cz + rz; z++) {
            double dx = (x - cx) / rx, dy = (y - cy) / ry, dz = (z - cz) / rz;
            if (dx * dx + dy * dy + dz * dz <= 1.02) set(x, y, z, spec);
        }
    }

    /** 굵기가 변하는 줄기. bend 만큼 위로 휜다 */
    final void limb(double x0, double y0, double z0, double x1, double y1, double z1, double w0, double w1, double bend, String spec) {
        int n = (int) (Math.max(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)), Math.abs(z1 - z0)) * 1.5) + 1;
        for (int i = 0; i <= n; i++) {
            double t = i / (double) n, w = w0 + (w1 - w0) * t;
            ball(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t + Math.sin(Math.PI * t) * bend, z0 + (z1 - z0) * t, w, w, w, spec);
        }
    }

    private void column(int x, int z, int h) {
        set(x, 0, z, floor.at(x, 0, z));
        for (int y = 1; y <= h; y++) set(x, y, z, "air");
    }

    /** 네모난 방. vault: 가장자리 천장이 가운데보다 낮은 정도 */
    final void hall(int x0, int z0, int x1, int z1, int h, int vault) {
        double mid = (x0 + x1) / 2.0, half = (x1 - x0) / 2.0 + 0.01;
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            double u = Math.abs(x - mid) / half;
            column(x, z, h - (int) Math.round(vault * u * u));
        }
    }

    /** 울퉁불퉁한 굴. 하늘이 열린 던전에서는 위까지 뚫린다 */
    final void cave(double cx, double cz, double rx, double rz, int h) {
        for (int x = (int) (cx - rx * 1.2); x <= cx + rx * 1.2; x++) for (int z = (int) (cz - rz * 1.2); z <= cz + rz * 1.2; z++) {
            double d = Math.hypot((x - cx) / rx, (z - cz) / rz) + (noise(x, z, 5) - 0.5) * 0.36;
            if (d < 1) column(x, z, open() ? TOP + 12 : 3 + (int) ((h - 3) * Math.sqrt(1 - d * d * 0.9)));
        }
    }

    /** 굴과 굴을 잇는 길 */
    final void path(int x0, int z0, int x1, int z1, double w, int h) {
        int n = (int) Math.hypot(x1 - x0, z1 - z0) + 1;
        for (int i = 0; i <= n; i++) cave(x0 + (x1 - x0) * (double) i / n, z0 + (z1 - z0) * (double) i / n, w, w, h);
    }

    /** 바닥을 깊은 구덩이로 */
    final void pit(int x0, int z0, int x1, int z1, String bottom) {
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            for (int y = DEPTH + 2; y <= 0; y++) set(x, y, z, "air");
            set(x, DEPTH + 1, z, bottom);
        }
    }

    /** 벽에 붙은 등불. step 칸마다 */
    final void lamps(int z0, int z1, int step, int y) {
        for (int z = z0 + step / 2; z <= z1; z += step) for (int s : new int[]{-1, 1})
            for (int x = 0; Math.abs(x) < 34; x += s) if (solid(x, y, z)) { set(x, y, z, light()); break; }
    }

    /** 바닥에 흩뿌린 것. 빈 칸에만 놓는다 */
    final void scatter(int x0, int z0, int x1, int z1, double chance, String kit) {
        var k = new Kit(kit);
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++)
            if (rnd(x, 91, z) < chance && solid(x, 0, z) && get(x, 1, z).equals("air") && clear(x, z)) set(x, 1, z, k.at(x, 5, z));
    }

    /** 기믹 자리와 가운데 길은 비워 둔다 */
    private boolean clear(int x, int z) {
        if (Math.abs(x) < 2) return false;
        for (var g : goals) if (Math.hypot(x - g[0], z - g[1]) < 3) return false;
        for (var g : chests) if (Math.hypot(x - g[0], z - g[2]) < 2) return false;
        return true;
    }

    final void pillar(int x, int z, int h, int w, String kit) {
        var k = new Kit(kit);
        for (int i = -w; i <= w; i++) for (int j = -w; j <= w; j++) for (int y = 1; y <= h; y++) set(x + i, y, z + j, k.at(x + i, y, z + j));
    }

    /** 천장에서 늘어진 등불 */
    final void hang(int x, int z, int y, String lamp) {
        set(x, y, z, lamp);
        for (int i = y + 1; i < TOP + 3 && get(x, i, z).equals("air"); i++) set(x, i, z, "iron_chain");
    }

    // ── 1. 잿빛 회랑: 재에 덮인 수도원 ──

    private static final class Ash extends DungeonSite {
        Ash(DungeonDef d) {
            super(d, "deepslate_bricks 6 cracked_deepslate_bricks 2 deepslate_tiles 2 tuff_bricks 2", "tuff_bricks 4 polished_tuff 3 light_gray_concrete 2 deepslate_tiles 2");
            for (int s : new int[]{-1, 1}) for (int z : new int[]{a0 + 13, a0 + 42}) goals.add(new int[]{s * 20, z});
            chests.add(new int[]{-20, 1, a0 + 28});
            chests.add(new int[]{12, 1, b0 + 27});
        }

        String trim() { return "polished_deepslate"; }
        String light() { return "shroomlight"; }
        String[] arenaKit() { return new String[]{"polished_blackstone_bricks", "chiseled_deepslate", "polished_blackstone", "deepslate_tiles", "polished_deepslate", "polished_blackstone", "polished_blackstone_slab"}; }

        void art() {
            hall(-6, a0, 6, a1, 12, 4);                                                            // 가운데 회랑
            for (int z = a0 + 4; z < a1 - 2; z += 6) for (int s : new int[]{-1, 1}) {
                boolean broken = rnd(z, 3, s) < 0.35;
                pillar(s * 5, z, broken ? 4 : 9, 0, "polished_deepslate 3 chiseled_deepslate 1");
                if (!broken) for (int i = 0; i < 4; i++) set(s * (4 - i), 9 + i / 2, z, "deepslate_brick_slab[type=double]");
                else set(s * 5, 5, z, "deepslate_brick_slab");
            }
            for (int s : new int[]{-1, 1}) for (int k = 0; k < 2; k++) {                            // 기도실 넷
                int z = k == 0 ? a0 + 13 : a0 + 42;
                hall(s < 0 ? -28 : 13, z - 7, s < 0 ? -13 : 28, z + 7, 9, 3);
                hall(s < 0 ? -13 : 6, z - 1, s < 0 ? -6 : 13, z + 1, 4, 0);
                chapel(s, z, k * 2 + (s > 0 ? 1 : 0));
            }
            hall(-24, a0 + 19, -22, a0 + 36, 3, 0);                                                // 숨은 샛길: 서쪽 두 기도실 사이
            hall(-22, a0 + 26, -18, a0 + 30, 4, 0);
            set(-23, 1, a0 + 21, "cobweb"); set(-23, 2, a0 + 21, "cobweb"); set(-23, 1, a0 + 35, "cobweb"); set(-22, 2, a0 + 35, "cobweb");
            hang(0, a0 + 10, 7, "lantern[hanging=true]"); hang(0, a0 + 28, 7, "lantern[hanging=true]"); hang(0, a0 + 46, 7, "lantern[hanging=true]");

            hall(-14, b0, 14, b1, 13, 5);                                                          // 큰 예배당
            for (int z = b0 + 6; z < b1 - 5; z += 3) for (int s : new int[]{-1, 1}) for (int x = 5; x <= 10; x++)
                if (rnd(x * s, 4, z) > 0.25) set(s * x, 1, z, "dark_oak_stairs[facing=south]");
            for (int s : new int[]{-1, 1}) for (int z = b0 + 4; z < b1; z += 8) {
                pillar(s * 12, z, 9, 0, "polished_deepslate 1");
                for (int y = 3; y <= 7; y++) for (int i = 1; i <= 3; i++) set(s * 15, y, z + i + 1, (y + i) % 3 == 0 ? "orange_stained_glass" : (y + i) % 3 == 1 ? "gray_stained_glass" : "red_stained_glass");
                box(s * 16, 3, z + 2, s * 16, 7, z + 4, "shroomlight");
            }

            hall(-10, c0, 10, c1, 14, 5);                                                          // 무너지는 다리
            pit(-10, c0 + 6, 10, c1 - 5, "magma_block");
            for (int z = c0 + 6; z <= c1 - 5; z++) for (int x = -1; x <= 1; x++) set(x, 0, z, "cracked_deepslate_bricks");
            for (int k = 0; k < 2; k++) box(-3, 0, c0 + 16 + k * 12, 3, 0, c0 + 18 + k * 12, "polished_deepslate"); // 쉬어 갈 수 있는 디딤터
            for (int k = 0; k < 2; k++) for (int s : new int[]{-1, 1}) { box(s * 3, DEPTH + 2, c0 + 17 + k * 12, s * 3, 3, c0 + 17 + k * 12, "polished_deepslate"); set(s * 3, 4, c0 + 17 + k * 12, "soul_lantern"); }

            lamps(a0, a1, 9, 5); lamps(b0, b1, 10, 4); lamps(c0, c1, 8, 5);
            scatter(-28, a0, 28, a1, 0.16, "light_gray_carpet 6 gray_carpet 3 cobweb 1 deepslate_brick_slab 1");
            scatter(-14, b0, 14, b1, 0.12, "light_gray_carpet 5 gray_carpet 2 candle[candles=3,lit=true] 1");
        }

        private void chapel(int s, int z, int kind) {
            int back = s * 27;
            for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) set(s * 20 + i, 0, z + j, "polished_blackstone_bricks");
            switch (kind) {
                case 0 -> { for (int i = -5; i <= 5; i++) for (int y = 1; y <= 4; y++) if (rnd(i, y, z) > 0.2) set(back, y, z + i, rnd(i, y, 9) < 0.2 ? "chiseled_bookshelf[facing=east]" : "bookshelf"); } // 서고
                case 1 -> { for (int i = -4; i <= 4; i += 4) { box(back, 1, z + i, back - 1, 1, z + i, "smooth_stone"); set(back, 2, z + i, "skeleton_skull"); set(back - 1, 2, z + i, "candle[candles=2,lit=true]"); } } // 납골당
                case 2 -> { for (int i = -4; i <= 4; i += 2) { set(s * 24, 1, z + i, "dark_oak_slab"); set(s * 16, 1, z + i, "dark_oak_slab"); } box(back, 1, z - 2, back, 1, z + 2, "barrel"); } // 식당
                default -> { box(back, 1, z - 1, back, 6, z + 1, "polished_blackstone"); set(back - 1, 1, z, "gray_wool"); for (int y = 2; y <= 5; y++) set(back - 1, y, z, y == 5 ? "chiseled_deepslate" : "polished_tuff"); set(back - 1, 4, z - 1, "polished_tuff"); set(back - 1, 4, z + 1, "polished_tuff"); } // 부서진 성상
            }
            set(s * 14, 4, z - 5, "shroomlight"); set(s * 14, 4, z + 5, "shroomlight");
        }

        void wallDecor() { around(10, -1, (x, z, i) -> { for (int y = 4; y <= 9; y++) set(x, y, z, y % 2 == 0 ? "orange_stained_glass" : "gray_stained_glass"); }); }
    }

    // ── 2. 서리 묘소: 얼어붙은 지하 무덤 ──

    private static final class Frost extends DungeonSite {
        Frost(DungeonDef d) {
            super(d, "packed_ice 5 snow_block 3 calcite 2 blue_ice 1", "snow_block 4 packed_ice 3 calcite 2");
            for (int s : new int[]{-1, 1}) for (int z : new int[]{a0 + 14, a0 + 44}) goals.add(new int[]{s * 23, z}); // 촛불이 놓인 무덤 넷
            for (int i = 0; i < 4; i++) goals.add(new int[]{-6 + i * 4, a0 + 9});                                       // 종 넷
            chests.add(new int[]{-27, 1, a0 + 30});
            chests.add(new int[]{-10, 1, b0 + 25});
        }

        String trim() { return "polished_diorite"; }
        String light() { return "sea_lantern"; }
        String[] arenaKit() { return new String[]{"polished_diorite", "blue_ice", "chiseled_quartz_block", "packed_ice", "snow_block", "quartz_pillar", "quartz_slab"}; }

        void art() {
            cave(0, a0 + 30, 17, 25, 16);
            cave(0, a1 - 6, 8, 7, 8);
            cave(0, a0 + 8, 12, 9, 12);
            for (int i = 0; i < 4; i++) {
                int x = goals.get(i)[0], z = goals.get(i)[1], s = Integer.signum(x);
                path(s * 10, z + (i % 2 == 0 ? 4 : -4), x, z, 3, 5);
                cave(x, z, 6, 6, 8);
                tomb(x, z, s);
            }
            path(-14, a0 + 30, -26, a0 + 30, 2, 4);
            for (int x = -9; x <= 9; x++) for (int z = a0 + 20; z <= a0 + 42; z++)                   // 얼어붙은 호수
                if (Math.hypot(x / 9.0, (z - a0 - 31) / 11.0) + noise(x, z, 4) * 0.3 < 1) { set(x, 0, z, rnd(x, 2, z) < 0.15 ? "blue_ice" : "ice"); set(x, -1, z, "blue_ice"); set(x, -2, z, "sea_lantern"); }
            for (int i = 0; i < 26; i++) spike((int) ((rnd(i, 1, 1) - 0.5) * 34), a0 + 8 + (int) (rnd(i, 2, 2) * 44));
            for (int i = 0; i < 4; i++) { int x = goals.get(4 + i)[0]; box(x - 1, 0, a0 + 8, x + 1, 0, a0 + 10, "polished_diorite"); }

            hall(-14, b0, 14, b1, 13, 6);                                                          // 얼어붙은 근위병의 홀
            for (int s : new int[]{-1, 1}) for (int z = b0 + 4; z < b1; z += 6) {
                box(s * 12 - 1, 1, z - 1, s * 12 + 1, 1, z + 1, "polished_diorite");
                box(s * 12, 2, z, s * 12, 3, z, "blue_ice"); set(s * 12, 4, z, "carved_pumpkin[facing=" + (s < 0 ? "east" : "west") + "]"); set(s * 12, 2, z - 1, "ice"); set(s * 12, 3, z - 1, "ice"); set(s * 12, 5, z, "ice"); // 얼음에 갇힌 병사
            }
            for (int i = 0; i < 12; i++) spike((int) ((rnd(i, 5, 1) - 0.5) * 24), b0 + 3 + (int) (rnd(i, 6, 2) * 25));

            for (int k = 0; k <= 11; k++) cave(Math.sin(k * 0.9) * 3, c0 + k * 4, 8, 5, 13);       // 고드름 굴
            for (int z = c0; z <= c1; z++) for (int x = -13; x <= 13; x++) if (solid(x, 0, z) && !solid(x, 1, z) && noise(x + 50, z, 4) > 0.55) set(x, 0, z, "blue_ice");
            for (int i = 0; i < 40; i++) { int x = (int) ((rnd(i, 8, 1) - 0.5) * 18), z = c0 + (int) (rnd(i, 9, 2) * 44); for (int y = 5; y < 16; y++) if (solid(x, y, z)) { for (int j = 1; j <= 1 + (int) (rnd(i, 3, 3) * 3); j++) set(x, y - j, z, "packed_ice"); break; } }

            lamps(a0, a1, 8, 3); lamps(b0, b1, 8, 5); lamps(c0, c1, 7, 3);
            scatter(-28, a0, 28, a1, 0.12, "snow[layers=2] 5 snow[layers=4] 2 powder_snow 0 ice 1");
            scatter(-14, b0, 14, b1, 0.1, "snow[layers=2] 5 snow[layers=3] 2");
        }

        private void spike(int x, int z) { // 천장에서 자란 큰 고드름
            if (solid(x, 1, z)) return;
            for (int y = 6; y < 18; y++) if (solid(x, y, z)) {
                int n = 2 + (int) (rnd(x, 8, z) * 4);
                for (int j = 1; j <= n && y - j > 4; j++) { set(x, y - j, z, "packed_ice"); if (j < n / 2 + 1) { set(x + 1, y - j, z, "ice"); set(x, y - j, z + 1, "ice"); } }
                return;
            }
        }

        private void tomb(int x, int z, int s) {
            box(x + s * 2, 1, z - 1, x + s * 3, 1, z + 1, "quartz_bricks"); box(x + s * 2, 2, z - 1, x + s * 3, 2, z + 1, "smooth_quartz_slab");
            box(x + s * 4, 1, z, x + s * 4, 3, z, "chiseled_quartz_block"); set(x + s * 4, 4, z, "skeleton_skull");
            set(x, 0, z, "chiseled_quartz_block");
        }

        void wallDecor() { around(16, -1, (x, z, i) -> { for (int y = 1; y <= 4 + i % 3 * 2; y++) set(x, y, z, y < 3 ? "blue_ice" : "packed_ice"); }); }
    }

    // ── 3. 잿불 왕좌: 꺼지지 않는 대장간 ──

    private static final class Ember extends DungeonSite {
        Ember(DungeonDef d) {
            super(d, "polished_blackstone_bricks 5 cracked_polished_blackstone_bricks 2 nether_bricks 3 blackstone 2", "polished_blackstone 3 polished_blackstone_bricks 3 gilded_blackstone 0 nether_bricks 1");
            goals.add(new int[]{-24, a0 + 50}); goals.add(new int[]{24, a0 + 46}); goals.add(new int[]{-22, a0 + 27});
            chests.add(new int[]{25, 1, a0 + 28});
            chests.add(new int[]{24, 1, a0 + 5});
            gate = "polished_blackstone_bricks";
        }

        String trim() { return "chiseled_polished_blackstone"; }
        String light() { return "shroomlight"; }
        String[] arenaKit() { return new String[]{"polished_blackstone_bricks", "gilded_blackstone", "chiseled_nether_bricks", "polished_blackstone", "nether_bricks", "polished_blackstone_bricks", "nether_brick_slab"}; }

        void art() {
            hall(-28, a0, 28, a1, 15, 3);
            pit(-28, a0 + 12, 28, a0 + 20, "magma_block");                                         // 쇳물 강
            for (int x = -28; x <= 28; x++) for (int z = a0 + 12; z <= a0 + 20; z++) for (int y = -5; y <= -2; y++) set(x, y, z, "lava");
            for (int x = -28; x <= 28; x += 8) if (Math.abs(x) > 4) for (int z : new int[]{a0 + 11, a0 + 21}) { set(x, 1, z, "polished_blackstone_brick_wall"); set(x, 2, z, "lantern"); }
            for (int s : new int[]{-1, 1}) for (int z = a0 + 25; z < a1; z += 9) pillar(s * 10, z, 14, 1, "polished_blackstone_bricks 4 nether_bricks 2 chiseled_polished_blackstone 1");
            crucible(-17, a0 + 38); crucible(17, a0 + 36);
            for (int k = 0; k < 4; k++) {                                                          // 모루와 화덕이 놓인 작업대
                int x = k % 2 == 0 ? -4 : 4, z = a0 + 29 + k * 6;
                set(x, 1, z, "anvil[facing=west]"); set(x + Integer.signum(x), 1, z + 1, "blast_furnace[lit=true,facing=" + (x < 0 ? "east" : "west") + "]"); set(x + Integer.signum(x), 1, z, "water_cauldron[level=3]"); set(x + Integer.signum(x), 1, z - 1, "smithing_table");
            }
            for (int i = 0; i < 3; i++) { int x = goals.get(i)[0], z = goals.get(i)[1]; box(x - 1, 0, z - 1, x + 1, 0, z + 1, "chiseled_polished_blackstone"); }
            box(-28, 1, a0 + 33, -18, 5, a0 + 33, "nether_bricks"); box(-20, 1, a0 + 33, -19, 3, a0 + 33, "air"); // 밸브 하나는 담 너머
            box(20, 1, a0 + 32, 28, 5, a0 + 32, "nether_bricks"); box(27, 1, a0 + 32, 27, 2, a0 + 32, "air");
            for (int k = 0; k < 6; k++) hang(-20 + k * 8, a0 + 40 - k % 2 * 14, 9, "lantern[hanging=true]");

            hall(-15, b0, 15, b1, 12, 2);                                                          // 무기고
            for (int s : new int[]{-1, 1}) for (int z = b0 + 3; z < b1; z += 5) {
                box(s * 15, 1, z - 1, s * 15, 1, z + 1, "smithing_table"); set(s * 15, 2, z, "chiseled_polished_blackstone"); set(s * 15, 3, z, "iron_bars"); set(s * 15, 4, z, "iron_bars");
                if (z % 2 == 0) set(s * 14, 1, z, "grindstone[face=floor]");
            }
            for (int s : new int[]{-1, 1}) for (int z : new int[]{b0 + 9, b0 + 21}) { pillar(s * 7, z, 9, 0, "polished_blackstone_bricks 1"); set(s * 7, 4, z - 1, "red_wall_banner[facing=north]"); set(s * 7, 4, z + 1, "red_wall_banner[facing=south]"); }

            hall(-9, c0, 9, c1, 9, 2);                                                             // 불길이 솟는 복도
            for (int k = 0; k < 9; k++) for (int x = -9; x <= 9; x++) { set(x, 0, c0 + 5 + k * 4, x % 2 == 0 ? "magma_block" : "nether_brick_fence"); set(x, -1, c0 + 5 + k * 4, "lava"); set(x, 0, c0 + 5 + k * 4, "magma_block"); }
            for (int z = c0 + 3; z < c1; z += 8) for (int s : new int[]{-1, 1}) { box(s * 10, 1, z, s * 10, 5, z + 1, "lava"); box(s * 9, 1, z, s * 9, 5, z + 1, "red_stained_glass"); }

            lamps(a0, a1, 7, 5); lamps(b0, b1, 7, 6); lamps(c0, c1, 8, 6);
            scatter(-28, a0, 28, a1, 0.05, "coal_block 2 raw_iron_block 1 raw_gold_block 1 polished_blackstone_slab 2 barrel 1");
        }

        private void crucible(int x, int z) { // 쇳물이 끓는 도가니
            for (int i = -4; i <= 4; i++) for (int j = -4; j <= 4; j++) { double d = Math.hypot(i, j); if (d > 4.3) continue; for (int y = 1; y <= 5; y++) set(x + i, y, z + j, d > 3.2 ? y == 5 ? "cut_copper" : "polished_basalt" : y < 5 ? "lava" : "air"); }
            for (int[] e : new int[][]{{-4, 0}, {4, 0}, {0, -4}, {0, 4}}) for (int y = 6; y < 18 && get(x + e[0], y, z + e[1]).equals("air"); y++) set(x + e[0], y, z + e[1], "iron_chain");
        }

        void wallDecor() { around(12, -1, (x, z, i) -> { for (int y = 1; y <= 9; y++) set(x, y, z, i % 2 == 0 ? y < 8 ? "lava" : "nether_bricks" : "red_nether_bricks"); if (i % 2 == 0) { int ix = x - Integer.signum(x), iz = z - Integer.signum(z); if (Math.hypot(ix, iz) > r - 1.6) for (int y = 1; y <= 7; y++) set(ix, y, iz, "red_stained_glass"); } }); }
    }

    // ── 4. 잠든 거상의 뜰: 숲이 삼킨 골짜기 ──

    private static final class Moss extends DungeonSite {
        Moss(DungeonDef d) {
            super(d, "mossy_cobblestone 4 stone 3 moss_block 3 mossy_stone_bricks 1 andesite 1", "moss_block 6 grass_block 3 rooted_dirt 1 mossy_cobblestone 1");
            goals.add(new int[]{-20, a0 + 44}); goals.add(new int[]{21, a0 + 40}); goals.add(new int[]{-22, a0 + 15}); goals.add(new int[]{19, a0 + 12});
            chests.add(new int[]{0, 1, a0 + 34});
            chests.add(new int[]{13, 1, b0 + 5});
            gate = "mangrove_roots";
        }

        boolean open() { return true; }
        String trim() { return "mossy_stone_bricks"; }
        String light() { return "verdant_froglight"; }
        String[] arenaKit() { return new String[]{"mossy_stone_bricks", "chiseled_stone_bricks", "mossy_stone_bricks", "moss_block", "mossy_cobblestone", "mossy_stone_bricks", "mossy_stone_brick_slab"}; }

        void art() {
            cave(0, a0 + 28, 25, 28, 0);
            for (var g : goals) cave(g[0], g[1], 7, 7, 0);
            cave(0, a1 - 5, 7, 6, 0); cave(0, a0 + 4, 7, 6, 0);
            for (int x = -30; x <= 30; x++) for (int z = a0; z <= a1; z++) {                        // 굽이도는 개울
                double w = Math.abs(z - a0 - 25 - Math.sin(x * 0.16) * 5);
                if (w < 2.4 && Math.abs(x) > 3 && !solid(x, 1, z) && solid(x, 0, z)) { set(x, 0, z, "water"); set(x, -1, z, "clay"); if (rnd(x, 1, z) < 0.14) set(x, 1, z, "lily_pad"); }
            }
            hand();
            for (int i = 0; i < 7; i++) limb(-33 + i * 2, 9 - i % 3 * 2, a0 + 5 + i * 8, 30 - i * 3, 13 - i % 2 * 5, a0 + 10 + i * 6, 1.3, 0.7, 5, "mangrove_wood"); // 하늘을 가로지르는 뿌리
            mushroom(-9, a0 + 46, 7, 4, "red_mushroom_block"); mushroom(11, a0 + 50, 5, 3, "brown_mushroom_block"); mushroom(9, a0 + 17, 8, 4, "brown_mushroom_block"); mushroom(-10, a0 + 10, 5, 3, "red_mushroom_block");
            for (var g : goals) { for (int k = 0; k < 5; k++) { double a = k * 1.26; limb(g[0], 1, g[1], g[0] + Math.cos(a) * 6, 0, g[1] + Math.sin(a) * 6, 0.7, 0.5, 1.2, "mangrove_roots"); } box(g[0] - 1, 1, g[1] - 1, g[0] + 1, 4, g[1] + 1, "air"); }

            cave(0, b0 + 15, 15, 17, 0); cave(0, b0 + 1, 6, 4, 0); cave(0, b1 - 1, 6, 4, 0);        // 무너진 원형 극장
            for (int x = -17; x <= 17; x++) for (int z = b0; z <= b1; z++) { double d = Math.hypot(x, z - b0 - 15); int step = (int) ((d - 10) / 2); if (step > 0 && step < 3 && Math.abs(x) > 5 && !solid(x, 1, z)) for (int y = 1; y <= step; y++) set(x, y, z, rnd(x, y, z) < 0.4 ? "mossy_stone_bricks" : "stone_bricks"); }
            for (int k = 0; k < 8; k++) { double a = k * Math.PI / 4 + 0.4; int x = (int) (Math.cos(a) * 13), z = b0 + 15 + (int) (Math.sin(a) * 13); pillar(x, z, 3 + (int) (rnd(k, 1, 1) * 7), 0, "stone_bricks 2 mossy_stone_bricks 3 cracked_stone_bricks 1"); }

            for (int k = 0; k <= 11; k++) cave(Math.sin(k * 0.7) * 4, c0 + k * 4, 8, 5, 0);        // 잠든 거인의 등줄기
            for (int k = 0; k < 6; k++) { int z = c0 + 5 + k * 7; for (int s : new int[]{-1, 1}) limb(s * 13, 0, z, s * 2, 11, z + 1, 1.7, 0.9, 3, "stone_bricks"); limb(-4, 11.5, z, 4, 11.5, z, 0.9, 0.9, 1.5, "mossy_stone_bricks"); } // 돌 갈비뼈
            lamps(a0, a1, 8, 4); lamps(b0, b1, 8, 4); lamps(c0, c1, 7, 3);
            scatter(-30, a0, 30, a1, 0.3, "short_grass 8 fern 4 moss_carpet 4 azalea 1 flowering_azalea 1 red_mushroom 1 brown_mushroom 1");
            scatter(-16, b0, 16, b1, 0.2, "short_grass 6 fern 3 moss_carpet 3 flowering_azalea 1");
            scatter(-13, c0, 13, c1, 0.2, "short_grass 6 moss_carpet 5 fern 3");
        }

        private void hand() { // 땅에서 솟은 거인의 손. 손바닥에 상자가 있다
            int z = a0 + 34;
            for (int x = -6; x <= 6; x++) for (int j = -5; j <= 5; j++) if (Math.hypot(x / 6.5, j / 5.5) < 1) set(x, 0, z + j, "mossy_stone_bricks");
            double[][] f = {{-6, -3, 9}, {-3, -6, 11}, {1, -6.5, 12}, {5, -5, 10}, {7, 2, 7}};
            for (var q : f) { limb(q[0], 0, z + q[1], q[0] * 1.15, q[2] * 0.6, z + q[1] * 1.2, 1.7, 1.5, 0, "stone_bricks"); limb(q[0] * 1.15, q[2] * 0.6, z + q[1] * 1.2, q[0] * 0.7, q[2], z + q[1] * 0.5, 1.5, 1.1, 0, "mossy_stone_bricks"); }
        }

        private void mushroom(int x, int z, int h, int w, String cap) {
            for (int y = 1; y <= h; y++) set(x, y, z, "mushroom_stem");
            for (int i = -w; i <= w; i++) for (int j = -w; j <= w; j++) { double d = Math.hypot(i, j); if (d <= w + 0.3) set(x + i, h + (d > w - 0.8 ? 0 : d > w / 2.0 ? 1 : 2), z + j, cap); }
            set(x + 1, h, z, "shroomlight");
        }

        void wallDecor() { around(14, -2, (x, z, i) -> { limb(x, 0, z, x * 0.98, 9 + i % 4, z * 0.98, 1.6, 0.9, 0, i % 3 == 0 ? "mangrove_wood" : "moss_block"); }); }
    }

    // ── 5. 달그림자 사당: 여우가 길을 숨긴 정원 ──

    private static final class Moon extends DungeonSite {
        Moon(DungeonDef d) {
            super(d, "calcite 4 smooth_quartz 2 diorite 2 cherry_wood 1", "moss_block 0 calcite 2 smooth_stone 2 gravel 0 polished_diorite 1");
            for (int k = 2; k >= 0; k--) for (int x : new int[]{-16, 0, 16}) goals.add(new int[]{x, a0 + 10 + k * 14}); // 문 아홉 (남쪽 줄부터)
            chests.add(new int[]{-25, 1, a0 + 45});
            chests.add(new int[]{12, 1, b0 + 4});
            gate = "cherry_fence";
        }

        boolean open() { return true; }
        String trim() { return "stripped_cherry_log"; }
        String light() { return "pearlescent_froglight"; }
        String[] arenaKit() { return new String[]{"stripped_cherry_wood", "chiseled_quartz_block", "purpur_block", "calcite", "smooth_quartz", "cherry_log", "cherry_slab"}; }

        void art() {
            hall(-28, a0, 28, a1, TOP + 6, 0);
            for (int x = -28; x <= 28; x++) for (int z = a0; z <= a1; z++) {                        // 이끼 정원과 흰 자갈길
                boolean road = Math.abs(x) < 3 || Math.floorMod(z - a0 - 10, 14) < 3 || Math.floorMod(z - a0 - 10, 14) > 11;
                set(x, 0, z, road ? rnd(x, 1, z) < 0.5 ? "smooth_stone" : "calcite" : rnd(x, 2, z) < 0.12 ? "moss_block" : "grass_block");
            }
            for (int k = 0; k < 3; k++) row(a0 + 10 + k * 14);
            pond(-13, a0 + 17); pond(14, a0 + 31); pond(-12, a0 + 45);
            for (int[] t : new int[][]{{-22, a0 + 18}, {22, a0 + 18}, {-8, a0 + 31}, {-23, a0 + 31}, {8, a0 + 46}, {23, a0 + 45}, {-8, a0 + 4}, {20, a0 + 4}, {-20, a0 + 52}, {18, a0 + 53}}) cherry(t[0], t[1]);
            for (int z = a0 + 3; z < a1; z += 5) for (int s : new int[]{-1, 1}) if (Math.floorMod(z - a0 - 10, 14) > 1) toro(s * 4, z);

            hall(-15, b0, 15, b1, TOP + 6, 0);                                                     // 사당 앞마당
            for (int x = -15; x <= 15; x++) for (int z = b0; z <= b1; z++) set(x, 0, z, (x + z) % 6 == 0 || (x - z) % 6 == 0 ? "polished_diorite" : "smooth_quartz");
            for (int k = 0; k < 4; k++) torii(b0 + 3 + k * 8, 5, 8);
            for (int s : new int[]{-1, 1}) { cherry(s * 12, b0 + 9); cherry(s * 12, b0 + 24); fox(s * 9, b0 + 16, s); }

            hall(-9, c0, 9, c1, TOP + 6, 0);                                                       // 기억의 다리: 디딤판은 기믹이 놓는다
            pit(-9, c0 + 5, 9, c1 - 4, "pink_petals[flower_amount=4]");
            for (int x = -9; x <= 9; x++) for (int z = c0 + 4; z <= c1 - 4; z++) { set(x, DEPTH, z, "pearlescent_froglight"); set(x, DEPTH + 1, z, "pink_stained_glass"); }
            torii(c1 - 1, 5, 8); torii(c0 + 1, 5, 8);
            lamps(a0, a1, 8, 4); lamps(b0, b1, 8, 4); lamps(c0, c1, 6, 3);
            scatter(-28, a0, 28, a1, 0.28, "pink_petals[flower_amount=4] 5 pink_petals[flower_amount=2] 3 short_grass 3 allium 1 azalea 1");
            scatter(-15, b0, 15, b1, 0.18, "pink_petals[flower_amount=3] 4 pink_petals[flower_amount=1] 2");
        }

        private void row(int z) { // 문 셋이 난 흰 담
            for (int x = -28; x <= 28; x++) {
                int g = x < -8 ? -16 : x > 8 ? 16 : 0, d = Math.abs(x - g);
                for (int y = 1; y <= 10; y++) if (d > 2 || y > 5) set(x, y, z, y == 10 ? "dark_prismarine" : y == 1 || d == 3 ? "stripped_cherry_log" : "white_concrete");
                set(x, 11, z, "dark_prismarine_slab"); set(x, 10, z - 1, "dark_prismarine_slab"); set(x, 10, z + 1, "dark_prismarine_slab");
                set(x, 0, z, "polished_diorite");
            }
            for (int g : new int[]{-16, 0, 16}) for (int e : new int[]{-1, 1}) box(g + e * 3, 1, z - 1, g + e * 3, 6, z + 1, "stripped_mangrove_log");
        }

        private void pond(int x, int z) {
            for (int i = -6; i <= 6; i++) for (int j = -3; j <= 3; j++) { double d = Math.hypot(i / 6.0, j / 3.2); if (d < 0.8) { set(x + i, 0, z + j, "water"); set(x + i, -1, z + j, "sea_lantern"); if (rnd(i, x, j) < 0.2) set(x + i, 1, z + j, "lily_pad"); } else if (d < 1.05) set(x + i, 0, z + j, "stone"); }
        }

        private void cherry(int x, int z) {
            int h = 5 + (int) (rnd(x, 1, z) * 3);
            for (int y = 0; y <= h; y++) set(x, y, z, "cherry_log");
            for (int k = 0; k < 3; k++) { double a = k * 2.1 + x; int bx = x + (int) Math.round(Math.cos(a) * 2.4), bz = z + (int) Math.round(Math.sin(a) * 2.4); set((x + bx) / 2, h, (z + bz) / 2, "cherry_wood"); leaf(bx, h + 1, bz, 3); }
            leaf(x, h + 2, z, 3);
        }

        private void leaf(int x, int y, int z, int w) { for (int i = -w; i <= w; i++) for (int j = -2; j <= 2; j++) for (int k = -w; k <= w; k++) if (Math.hypot(Math.hypot(i, k), j * 1.5) < w + 0.2 - rnd(x + i, y + j, z + k) * 0.7 && get(x + i, y + j, z + k).equals("air")) set(x + i, y + j, z + k, "cherry_leaves[persistent=true]"); }

        private void toro(int x, int z) { set(x, 1, z, "diorite_wall"); set(x, 2, z, "pearlescent_froglight"); set(x, 3, z, "polished_diorite_slab"); }

        private void torii(int z, int w, int h) {
            for (int e : new int[]{-1, 1}) for (int y = 1; y < h; y++) set(e * w, y, z, y == 1 ? "polished_blackstone" : "stripped_mangrove_log");
            for (int x = -w - 2; x <= w + 2; x++) { set(x, h, z, "polished_blackstone"); if (Math.abs(x) <= w + 1) set(x, h - 1, z, "red_terracotta"); if (Math.abs(x) <= w) set(x, h - 3, z, "stripped_mangrove_log"); }
        }

        private void fox(int x, int z, int s) { // 여우 석상
            box(x - 1, 1, z - 1, x + 1, 2, z + 1, "polished_diorite"); box(x, 3, z, x, 5, z, "snow_block"); box(x, 6, z - 1, x, 6, z, "snow_block"); set(x - 1, 6, z, "snow_block"); set(x + 1, 6, z, "snow_block"); set(x - 1, 7, z, "pink_terracotta"); set(x + 1, 7, z, "pink_terracotta"); limb(x, 3, z + 1, x + s * 2, 6, z + 3, 0.7, 0.9, 1, "snow_block");
        }

        void wallDecor() { around(9, 2, (x, z, i) -> { for (int y = 1; y <= 7; y++) set(x, y, z, "cherry_log"); leaf(x, 9, z, 4); }); }
    }

    // ── 6. 난파선의 만: 배들의 무덤 ──

    private static final class Tide extends DungeonSite {
        Tide(DungeonDef d) {
            super(d, "stone 3 prismarine 3 dark_prismarine 2 mossy_cobblestone 2 tuff 2", "sand 6 sandstone 2 gravel 1");
            goals.add(new int[]{-22, a0 + 47}); goals.add(new int[]{0, a0 + 31}); goals.add(new int[]{22, a0 + 24}); goals.add(new int[]{6, a0 + 9}); // 화약통 셋, 대포
            chests.add(new int[]{25, 1, a0 + 44});
            chests.add(new int[]{-12, 1, b0 + 26});
            gate = "dark_oak_planks";
        }

        boolean open() { return true; }
        String trim() { return "dark_prismarine"; }
        String light() { return "sea_lantern"; }
        String[] arenaKit() { return new String[]{"dark_prismarine", "prismarine_bricks", "dark_prismarine", "smooth_sandstone", "sandstone", "stripped_dark_oak_log", "dark_oak_slab"}; }

        void art() {
            cave(0, a0 + 29, 26, 29, 0);
            for (var g : goals) cave(g[0], g[1], 6, 6, 0);
            path(-10, a0 + 40, -22, a0 + 47, 3.4, 0);
            cave(25, a0 + 44, 4, 4, 0); cave(0, a0 + 4, 8, 6, 0); cave(0, a1 - 4, 7, 5, 0);
            for (int x = -32; x <= 32; x++) for (int z = a0; z <= a1; z++) if (noise(x + 9, z, 8) > 0.62 && Math.abs(x) > 3 && !solid(x, 1, z)) { boolean near = false; for (var g : goals) near |= Math.hypot(x - g[0], z - g[1]) < 4; if (!near) { set(x, 0, z, "water"); set(x, -1, z, "sand"); if (rnd(x, 4, z) < 0.12) set(x, -1, z, "sea_lantern"); } }
            ship(0, a0 + 31, 17, 6.5, 0, 0, true); ship(-20, a0 + 20, 9, 4, 1, 1, false); ship(20, a0 + 51, 8, 3.6, 0, 2, false);
            box(-19, 0, a0 + 46, -13, 0, a0 + 47, "spruce_planks"); // 화약통이 놓인 모래섬으로 가는 다리
            for (int[] k : new int[][]{{-14, a0 + 44}, {13, a0 + 14}, {-25, a0 + 34}, {26, a0 + 32}, {-10, a0 + 7}}) coral(k[0], k[1]);
            box(goals.get(3)[0] - 1, 0, a0 + 7, goals.get(3)[0] + 1, 0, a0 + 12, "dark_oak_planks");

            hall(-15, b0, 15, b1, TOP + 6, 0);                                                     // 큰 배의 갑판
            for (int x = -15; x <= 15; x++) for (int z = b0; z <= b1; z++) set(x, 0, z, Math.floorMod(x, 4) == 0 ? "stripped_dark_oak_log[axis=z]" : rnd(x, 1, z) < 0.1 ? "stripped_spruce_wood" : "spruce_planks");
            for (int z = b0; z <= b1; z++) for (int s : new int[]{-1, 1}) { set(s * 15, 1, z, "dark_oak_planks"); set(s * 15, 2, z, z % 4 == 0 ? "dark_oak_planks" : "dark_oak_fence"); }
            mast(0, b0 + 15, 17, 8);
            for (int s : new int[]{-1, 1}) for (int z = b0 + 5; z < b1; z += 7) { set(s * 13, 1, z, "barrel[facing=up]"); if (z % 2 == 0) set(s * 13, 2, z, "barrel[facing=up]"); else cannon(s * 13, z + 2, s); }

            hall(-7, c0, 7, c1, TOP + 6, 0);                                                       // 파도가 덮치는 물길
            for (int z = c0; z <= c1; z++) for (int x = -7; x <= 7; x++) set(x, 0, z, rnd(x, 1, z) < 0.3 ? "wet_sponge" : rnd(x, 2, z) < 0.4 ? "prismarine_bricks" : "sand");
            for (int k = 0; k < 4; k++) { int s = k % 2 == 0 ? -1 : 1, z = c0 + 8 + k * 10; hall(s < 0 ? -12 : 7, z - 2, s < 0 ? -7 : 12, z + 2, 5, 0); set(s * 12, 3, z, "sea_lantern"); // 피할 바위틈
                box(-s * 5, 1, z + 4, -s * 3, 1, z + 5, "dark_oak_planks"); box(-s * 6, 1, z + 4, -s * 5, 2, z + 6, "barrel"); box(-s * 6, 3, z + 4, -s * 5, 3, z + 6, "air"); } // 올라설 짐짝

            lamps(a0, a1, 8, 4); lamps(b0, b1, 8, 5); lamps(c0, c1, 7, 4);
            scatter(-32, a0, 32, a1, 0.07, "dead_bush 2 gravel 1 dark_oak_slab 2 tube_coral_block 1 brain_coral_block 1 dark_oak_fence 1");
        }

        private void mast(int x, int z, int h, int w) {
            for (int y = 1; y <= h; y++) set(x, y, z, "stripped_dark_oak_log");
            for (int i = -w; i <= w; i++) { set(x + i, h - 2, z, "dark_oak_log[axis=x]"); for (int y = h - 9; y < h - 2; y++) if (rnd(x + i, y, z) > 0.12 + (h - y) * 0.05) set(x + i, y, z, "white_wool"); }
        }

        /** 난파선. axis 0: 배가 남북으로 눕는다. hole: 가운데 옆구리가 뚫려 안으로 들어갈 수 있다 */
        private void ship(int cx, int cz, int len, double w, int axis, int salt, boolean hole) {
            for (int u = -len; u <= len; u++) {
                double k = u < 0 ? 1 - Math.pow(-u / (len + 0.5), 4) : 1 - Math.pow(u / (len + 0.5), 2), half = w * Math.sqrt(Math.max(0, k));
                for (int y = 0; y <= 7; y++) {
                    double hw = half * (0.6 + 0.4 * Math.min(1, y / 4.0));
                    for (int v = (int) -Math.ceil(hw); v <= Math.ceil(hw); v++) {
                        if (Math.abs(v) > hw) continue;
                        boolean side = Math.abs(v) + 1 > hw, deck = y == 6;
                        int x = axis == 0 ? cx + v : cx + u, z = axis == 0 ? cz + u : cz + v;
                        if (y == 0) { set(x, 0, z, "dark_oak_planks"); continue; }
                        boolean gone = rnd(x, y + salt, z) < 0.07 || hole && side && Math.abs(Math.abs(u) - 7) < 3 && y < 5 || hole && Math.abs(v) < 2 && y < 5 && Math.abs(u) > len - 3;
                        if (side && !gone) set(x, y, z, y == 5 ? "stripped_spruce_wood" : y < 3 ? "dark_oak_planks" : "spruce_planks");
                        else if (deck && rnd(x, 40 + salt, z) > 0.3 && !hole) set(x, y, z, "spruce_planks");
                        else if (deck && hole && Math.abs(u) > 4 && rnd(x, 40, z) > 0.2) set(x, y, z, "spruce_planks");
                        else set(x, y, z, "air");
                    }
                }
            }
            if (hole) { for (int y = 1; y <= 15; y++) set(cx, y, cz - 6, "stripped_dark_oak_log"); for (int v = -6; v <= 6; v++) { set(cx + v, 13, cz - 6, "dark_oak_log[axis=x]"); for (int y = 8; y < 13; y++) if (rnd(v, y, 5) > 0.35) set(cx + v, y, cz - 6, "light_gray_wool"); } set(cx - 3, 4, cz, "lantern"); set(cx + 3, 4, cz + 2, "lantern"); }
        }

        private void cannon(int x, int z, int s) { set(x, 1, z, "polished_blackstone"); set(x + s, 1, z, "blackstone"); set(x, 1, z + 1, "dark_oak_fence"); }

        private void coral(int x, int z) {
            var k = new Kit("brain_coral_block 2 bubble_coral_block 2 fire_coral_block 2 horn_coral_block 1 tube_coral_block 2");
            for (int i = 0; i < 6; i++) { double a = i * 1.05; int h = 2 + (int) (rnd(x, i, z) * 5); for (int y = 1; y <= h; y++) set(x + (int) Math.round(Math.cos(a) * (1 + y * 0.4)), y, z + (int) Math.round(Math.sin(a) * (1 + y * 0.4)), k.at(x, i, z)); }
        }

        void wallDecor() { around(7, -1, (x, z, i) -> { for (int y = 1; y <= 12; y++) { set(x, y, z, "dark_oak_planks"); if (y % 3 == 0) for (int e : new int[]{-1, 1}) set(Math.abs(x) > Math.abs(z) ? x : x + e, y, Math.abs(x) > Math.abs(z) ? z + e : z, "stripped_spruce_wood"); } }); }
    }

    // ── 7. 해무덤 신전: 햇빛을 가둔 왕릉 ──

    private static final class Sun extends DungeonSite {
        Sun(DungeonDef d) {
            super(d, "red_sandstone 3 smooth_red_sandstone 4 cut_red_sandstone 3 orange_terracotta 1", "smooth_red_sandstone 5 cut_red_sandstone 2 orange_terracotta 2 red_sand 0");
            goals.add(new int[]{-21, a0 + 50});                                                    // 빛이 들어오는 곳
            goals.add(new int[]{-21, a0 + 32}); goals.add(new int[]{15, a0 + 32}); goals.add(new int[]{15, a0 + 14}); goals.add(new int[]{-9, a0 + 14}); // 거울 넷
            goals.add(new int[]{-9, a0 + 3});                                                      // 해의 눈
            chests.add(new int[]{25, 1, a0 + 48});
            chests.add(new int[]{-26, 1, a0 + 8});
            gate = "chiseled_red_sandstone";
        }

        int top(int x, int z) { return z >= c0 && z <= c1 ? 9 : TOP; }
        String trim() { return "chiseled_red_sandstone"; }
        String light() { return "ochre_froglight"; }
        String[] arenaKit() { return new String[]{"cut_red_sandstone", "gold_block", "chiseled_red_sandstone", "smooth_red_sandstone", "orange_terracotta", "chiseled_red_sandstone", "cut_red_sandstone_slab"}; }

        void art() {
            hall(-28, a0, 28, a1, 15, 0);
            for (int x = -24; x <= 24; x += 8) for (int z = a0 + 6; z < a1 - 2; z += 9) {           // 줄지어 선 기둥. 빛이 지나는 길은 비운다
                if (Math.abs(x) < 4 || lane(x, z)) continue;
                pillar(x, z, 15, 1, "smooth_red_sandstone 4 cut_red_sandstone 1");
                for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) { set(x + i, 5, z + j, "gold_block"); set(x + i, 1, z + j, "chiseled_red_sandstone"); set(x + i, 12, z + j, "blue_terracotta"); set(x + i, 13, z + j, "gold_block"); }
            }
            for (int i = 0; i < 6; i++) { int x = goals.get(i)[0], z = goals.get(i)[1]; for (int j = -1; j <= 1; j++) for (int k = -1; k <= 1; k++) set(x + j, 0, z + k, "gold_block"); }
            int sx = goals.get(0)[0], sz = goals.get(0)[1];
            for (int y = 5; y <= TOP; y++) for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) set(sx + i, y, sz + j, y > 15 ? y == TOP ? "ochre_froglight" : "yellow_stained_glass" : "air");
            box(-28, 1, a0, -10, 8, a0 + 1, "red_sandstone"); box(-8, 1, a0, -3, 8, a0 + 1, "red_sandstone"); // 문 옆의 해 문양 벽
            for (int x = -13; x <= -5; x++) for (int y = 1; y <= 9; y++) { double d = Math.hypot(x + 9, y - 3); if (d < 4.5 && y > 0) set(x, y, a0 + 1, d < 1.6 ? "gold_block" : d < 3 ? "orange_glazed_terracotta" : "gold_block"); }
            box(20, 1, a0 + 43, 28, 6, a0 + 43, "cut_red_sandstone"); box(20, 1, a0 + 43, 20, 6, a0 + 53, "cut_red_sandstone"); box(20, 1, a0 + 51, 20, 2, a0 + 52, "air"); // 왕의 관이 놓인 방
            box(23, 1, a0 + 46, 24, 1, a0 + 50, "gold_block"); box(23, 2, a0 + 46, 24, 2, a0 + 50, "blue_terracotta");
            for (int s : new int[]{-1, 1}) statue(s * 7, a1 - 6, s);

            hall(-15, b0, 15, b1, 14, 0);                                                          // 황금 가면의 홀
            for (int s : new int[]{-1, 1}) for (int z = b0 + 4; z < b1; z += 7) { mask(s * 15, z, s); set(s * 13, 1, z + 3, "gold_block"); set(s * 13, 2, z + 3, "campfire[lit=true]"); }
            for (int x = -15; x <= 15; x++) for (int z = b0; z <= b1; z++) { double d = Math.hypot(x, z - b0 - 15); if (Math.abs(d - 9) < 0.6) set(x, 0, z, "gold_block"); else if (d < 9 && ((int) (Math.atan2(z - b0 - 15, x) * 8 / Math.PI + 16)) % 2 == 0) set(x, 0, z, "orange_terracotta"); }

            for (int x = -9; x <= 9; x++) for (int z = c0; z <= c1; z++) { set(x, 0, z, rnd(x, 1, z) < 0.35 ? "red_sand" : "smooth_red_sandstone"); set(x, -1, z, "red_sandstone"); for (int y = 1; y <= TOP + 6; y++) set(x, y, z, "air"); } // 해가 내리쬐는 길
            for (int k = 0; k < 5; k++) shade(k % 2 == 0 ? -5 : 5, c0 + 4 + k * 9);
            lamps(a0, a1, 7, 5); lamps(b0, b1, 7, 9); lamps(a0, a1, 9, 11);
            scatter(-28, a0, 28, a1, 0.07, "red_sandstone_slab 3 decorated_pot 2 dead_bush 2 candle[candles=2,lit=true] 1");
        }

        private boolean lane(int x, int z) { return Math.abs(x + 21) < 3 || Math.abs(x - 15) < 3 || Math.abs(x + 9) < 3 || Math.abs(z - a0 - 32) < 3 || Math.abs(z - a0 - 14) < 3; }

        /** 그늘막: 기믹(그늘 찾기)이 머리 위 지붕을 보고 판정한다 */
        private void shade(int x, int z) { for (int i = -3; i <= 3; i++) for (int j = -2; j <= 2; j++) { set(x + i, 5, z + j, (i + 9) % 2 == 0 ? "orange_wool" : "yellow_wool"); if (Math.abs(i) == 3 && Math.abs(j) == 2) for (int y = 1; y < 5; y++) set(x + i, y, z + j, "stripped_acacia_log"); set(x + i, 0, z + j, "cut_red_sandstone"); } }

        private void statue(int x, int z, int s) { // 앉은 왕의 상
            box(x - 1, 1, z - 1, x + 1, 2, z + 1, "chiseled_red_sandstone"); box(x - 1, 3, z, x + 1, 6, z + 1, "smooth_red_sandstone"); box(x - 1, 3, z - 1, x + 1, 3, z - 1, "smooth_red_sandstone"); box(x, 7, z, x, 8, z, "gold_block"); set(x - 1, 7, z, "blue_terracotta"); set(x + 1, 7, z, "blue_terracotta"); set(x, 9, z, "gold_block");
        }

        private void mask(int x, int z, int s) { for (int i = -2; i <= 2; i++) for (int y = 3; y <= 9; y++) { double d = Math.hypot(i / 2.4, (y - 6) / 3.4); if (d < 1) set(x + s, y, z + i, Math.abs(i) == 1 && y == 7 ? "black_concrete" : y == 4 && Math.abs(i) < 2 ? "black_concrete" : "gold_block"); set(x, y, z + i, "air"); } }

        void wallDecor() { around(12, -1, (x, z, i) -> { for (int y = 1; y <= 10; y++) set(x, y, z, y % 5 == 0 ? "blue_terracotta" : i % 2 == 0 ? "gold_block" : "chiseled_red_sandstone"); }); }
    }

    // ── 8. 화산룡의 둥지: 용의 뼈가 묻힌 협곡 ──

    private static final class Dragon extends DungeonSite {
        Dragon(DungeonDef d) {
            super(d, "basalt 3 blackstone 4 smooth_basalt 3 magma_block 1 deepslate 1", "smooth_basalt 4 blackstone 3 polished_basalt 0 deepslate 1");
            goals.add(new int[]{-22, a0 + 38}); goals.add(new int[]{22, a0 + 34}); goals.add(new int[]{-19, a0 + 12});
            chests.add(new int[]{24, 1, a0 + 12});
            chests.add(new int[]{-13, 1, b0 + 7});
            gate = "crying_obsidian";
        }

        boolean open() { return true; }
        String trim() { return "polished_blackstone_bricks"; }
        String light() { return "shroomlight"; }
        String[] arenaKit() { return new String[]{"polished_blackstone_bricks", "gilded_blackstone", "crying_obsidian", "smooth_basalt", "blackstone", "obsidian", "nether_brick_slab"}; }

        void art() {
            cave(0, a0 + 28, 24, 29, 0);
            for (var g : goals) cave(g[0], g[1], 7, 7, 0);
            cave(24, a0 + 12, 4, 4, 0); path(12, a0 + 14, 24, a0 + 12, 3, 0); cave(0, a0 + 4, 7, 6, 0); cave(0, a1 - 4, 7, 5, 0);
            for (int x = -32; x <= 32; x++) for (int z = a0; z <= a1; z++) {                        // 용암 웅덩이
                if (solid(x, 1, z) || Math.abs(x) < 4) continue;
                boolean near = false; for (var g : goals) near |= Math.hypot(x - g[0], z - g[1]) < 5; for (var g : chests) near |= Math.hypot(x - g[0], z - g[2]) < 3;
                double n = noise(x + 31, z, 7);
                if (!near && n > 0.7) { set(x, 0, z, "lava"); set(x, -1, z, "magma_block"); } else if (n > 0.62) set(x, 0, z, "magma_block");
            }
            skeleton();
            for (int[] k : new int[][]{{-12, a0 + 47}, {14, a0 + 46}, {-26, a0 + 25}, {12, a0 + 22}, {-9, a0 + 20}, {26, a0 + 22}}) for (int i = 0; i < 3; i++) limb(k[0] + i, 0, k[1] + i, k[0] + i * 3 - 2, 6 + i * 2, k[1] - i, 1.4, 0.4, 0, i == 1 ? "crying_obsidian" : "obsidian");
            for (var g : goals) { box(g[0] - 2, 0, g[1] - 2, g[0] + 2, 0, g[1] + 2, "polished_blackstone_bricks"); for (int s : new int[]{-1, 1}) for (int e : new int[]{-1, 1}) { box(g[0] + s * 3, 0, g[1] + e * 3, g[0] + s * 3, 7, g[1] + e * 3, "obsidian"); set(g[0] + s * 3, 8, g[1] + e * 3, "crying_obsidian"); for (int i = 1; i < 3; i++) set(g[0] + s * (3 - i), 7 - i, g[1] + e * (3 - i), "iron_chain"); } }

            cave(0, b0 + 15, 16, 17, 0); cave(0, b0 + 1, 6, 4, 0); cave(0, b1 - 1, 6, 4, 0);        // 알이 있는 둥지
            for (int k = 0; k < 5; k++) { double a = k * 1.256 + 0.7; int x = (int) (Math.cos(a) * 11), z = b0 + 15 + (int) (Math.sin(a) * 11); for (int i = -3; i <= 3; i++) for (int j = -3; j <= 3; j++) { double q = Math.hypot(i, j); if (q < 3.4 && q > 2) set(x + i, 1, z + j, "polished_basalt"); } ball(x, 2, z, 1.5, 2.3, 1.5, k % 2 == 0 ? "black_concrete" : "purple_concrete"); set(x, 3, z - 1, "shroomlight"); }

            hall(-10, c0, 10, c1, TOP + 8, 0);                                                     // 용암 위의 다리
            pit(-10, c0 + 3, 10, c1 - 3, "magma_block");
            for (int x = -10; x <= 10; x++) for (int z = c0 + 3; z <= c1 - 3; z++) { for (int y = DEPTH + 2; y <= -6; y++) set(x, y, z, "lava"); if (Math.abs(x + Math.sin(z * 0.2) * 1.5) < 6 + noise(x, z, 4) * 1.5) { set(x, 0, z, rnd(x, 1, z) < 0.2 ? "magma_block" : "blackstone"); set(x, -1, z, "basalt"); } }
            for (int k = 0; k < 6; k++) { int x = k % 2 == 0 ? -3 : 3; box(x - 1, 1, c0 + 5 + k * 6, x + 1, 4, c0 + 5 + k * 6, "obsidian"); box(x, 5, c0 + 5 + k * 6, x, 6, c0 + 5 + k * 6, "crying_obsidian"); } // 숨을 돌기둥
            lamps(a0, a1, 7, 3); lamps(b0, b1, 7, 3); lamps(c0, c1, 7, 4);
            scatter(-32, a0, 32, a1, 0.05, "bone_block 2 blackstone_slab 2 fire 0 polished_basalt 1");
        }

        private void skeleton() { // 협곡을 가로질러 누운 옛 용의 뼈
            for (int k = 0; k < 9; k++) { int z = a0 + 16 + k * 4; double h = 9 - Math.abs(k - 4) * 0.8, w = 8 - Math.abs(k - 4) * 0.8; ball(0, h, z, 1.4, 1.1, 2.2, "bone_block"); if (k > 0 && k < 8) for (int s : new int[]{-1, 1}) { limb(s, h, z, s * w, h * 0.6, z + 1, 0.8, 0.7, 1.5, "bone_block"); limb(s * w, h * 0.6, z + 1, s * (w - 2), 0, z + 2, 0.7, 0.5, 0, "bone_block"); } }
            ball(0, 8, a0 + 10, 3, 2.2, 4, "bone_block"); for (int s : new int[]{-1, 1}) { set(s * 2, 9, a0 + 7, "air"); set(s * 3, 9, a0 + 8, "shroomlight"); limb(s * 2, 10, a0 + 12, s * 5, 13, a0 + 17, 0.8, 0.4, 0, "bone_block"); }
        }

        void wallDecor() { around(12, -2, (x, z, i) -> limb(x, 0, z, x * 0.93, 10 + i % 3 * 3, z * 0.93, 1.6, 0.4, 0, i % 3 == 0 ? "crying_obsidian" : i % 3 == 1 ? "obsidian" : "bone_block")); }
    }
}
