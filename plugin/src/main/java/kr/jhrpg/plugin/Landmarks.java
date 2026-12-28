package kr.jhrpg.plugin;

import kr.jhrpg.plugin.Continent.Place;
import org.bukkit.block.data.BlockData;

import java.util.ArrayList;
import java.util.List;

/**
 * 대륙의 건물: 성벽 수도, 항구, 산마을, 광산, 등대, 정자, 던전 입구, 용뼈 마을.
 * 난수 대신 좌표로 뽑은 값만 쓰므로 언제 그려도 같다. 수도 한가운데(반지름 36)는 비워 두고 Village 가 짓는다.
 */
final class Landmarks {
    /** 던전 입구 안내인이 설 자리 */
    record Gate(String id, double x, int y, double z, float yaw, String name) {}

    /** 앞면 가운데가 (ox, oz) 이고 (fx, fz) 를 바라보는 자리. u = 앞에서 봐서 옆, v = 안쪽으로 */
    record Frame(int ox, int oz, int fx, int fz) {
        int x(int u, int v) { return ox - fx * v - fz * u; }
        int z(int u, int v) { return oz - fz * v + fx * u; }
        String front() { return name(fx, fz); }
        String back() { return name(-fx, -fz); }
        /** u 가 커지는 쪽 */
        String right() { return name(-fz, fx); }
        String left() { return name(fz, -fx); }
        private static String name(int x, int z) { return x > 0 ? "east" : x < 0 ? "west" : z > 0 ? "south" : "north"; }
    }

    /** 집 한 채의 재료 */
    record Look(String beam, String wall, String upper, String roof, String ridge, String base, String wood) {}

    private static final Look[] TOWN = {
            new Look("dark_oak_log", "stone_bricks", "calcite", "deepslate_tile_stairs", "deepslate_tiles", "cobblestone", "dark_oak"),
            new Look("spruce_log", "cobblestone", "smooth_sandstone", "brick_stairs", "bricks", "stone_bricks", "spruce"),
            new Look("dark_oak_log", "mud_bricks", "birch_planks", "dark_oak_stairs", "dark_oak_planks", "cobblestone", "dark_oak"),
            new Look("spruce_log", "stone_bricks", "calcite", "mangrove_stairs", "mangrove_planks", "cobblestone", "spruce"),
            new Look("dark_oak_log", "bricks", "smooth_sandstone", "deepslate_brick_stairs", "deepslate_bricks", "stone_bricks", "dark_oak")};
    static final Look HARBOR = new Look("spruce_log", "cobblestone", "birch_planks", "warped_stairs", "warped_planks", "stone_bricks", "spruce");
    static final Look TEA = new Look("stripped_cherry_log", "calcite", "cherry_planks", "deepslate_tile_stairs", "deepslate_tiles", "polished_andesite", "cherry");
    static final Look HILL = new Look("spruce_log", "cobblestone", "stripped_spruce_log", "spruce_stairs", "spruce_planks", "cobblestone", "spruce");

    private final Continent land;
    private final Canvas c = new Canvas();

    private Landmarks(Continent land) { this.land = land; }

    static Canvas draw(Continent land) {
        var l = new Landmarks(land);
        for (var p : land.places.values()) {
            switch (p.kind()) {
                case "capital" -> l.capital(p);
                case "port" -> l.port(p);
                case "village" -> l.hamlet(p);
                case "mine" -> l.mine(p);
                case "lighthouse" -> l.lighthouse(p);
                case "shrine" -> l.shrine(p);
                case "ash", "frost", "ember", "moss", "moon", "tide", "sun", "dragon" -> l.gate(p);
                default -> {}
            }
        }
        l.lamps();
        for (var s : signs(land)) l.c.take(s.x(), s.z());
        var details = new Details(land, l.c);
        for (var p : land.places.values()) {
            if (p.kind().equals("port")) details.village(p.x(), p.z(), 8, 60, true);
            else if (p.kind().equals("village")) details.village(p.x(), p.z(), 14, 44, false);
        }
        details.fields();
        details.roads();
        land.sites = new Wilds(land, l.c, l).build();
        for (var p : land.places.values()) if (p.kind().equals("bones")) l.bones(p);
        for (var p : land.places.values()) if (p.kind().equals("altar")) l.altar(p);
        for (var p : land.places.values()) if (p.kind().equals("range")) l.range(p);
        l.c.connect();
        return l.c;
    }

    // ── 붓 ──

    private void set(int x, int y, int z, String spec) { c.set(x, y, z, spec); }

    private void set(Frame f, int u, int v, int y, String spec) { c.set(f.x(u, v), y, f.z(u, v), spec); }

    private void box(Frame f, int u0, int u1, int v0, int v1, int y0, int y1, String spec) {
        for (int u = u0; u <= u1; u++) for (int v = v0; v <= v1; v++) for (int y = y0; y <= y1; y++) set(f, u, v, y, spec);
    }

    /** 땅에 닿을 때까지 밑을 받친다 */
    private void foot(int x, int y, int z, String spec) {
        for (int i = y; i > y - 14; i--) {
            set(x, i, z, spec);
            if (i <= land.top(x, z)) break;
        }
    }

    private static double rnd(int x, int y, int z) { return Continent.rand(x, y, z); }

    private static String brick(int x, int y, int z) {
        double r = rnd(x, y, z);
        return r < 0.62 ? "stone_bricks" : r < 0.74 ? "cracked_stone_bricks" : r < 0.84 ? "mossy_stone_bricks" : r < 0.93 ? "andesite" : "cobblestone";
    }

    private static String slate(int x, int y, int z) {
        double r = rnd(x, y, z);
        return r < 0.6 ? "deepslate_bricks" : r < 0.78 ? "cracked_deepslate_bricks" : r < 0.9 ? "deepslate_tiles" : "cobbled_deepslate";
    }

    private void lamp(int x, int y, int z, String post) {
        set(x, y, z, "stone_brick_wall");
        for (int i = 1; i <= 3; i++) set(x, y + i, z, post);
        set(x, y + 4, z, "lantern[hanging=false]");
        c.take(x, z);
    }

    /** 수도의 가로등: 두 팔에 등불을 늘어뜨린다 */
    private void streetLamp(int x, int y, int z, boolean alongX) {
        set(x, y, z, "polished_deepslate");
        set(x, y + 1, z, "deepslate_brick_wall");
        for (int i = 2; i <= 5; i++) set(x, y + i, z, "dark_oak_fence");
        for (int e : new int[]{-1, 1}) {
            set(x + (alongX ? e : 0), y + 5, z + (alongX ? 0 : e), "dark_oak_fence");
            set(x + (alongX ? e : 0), y + 4, z + (alongX ? 0 : e), "lantern[hanging=true]");
        }
        c.take(x, z);
    }

    // ── 집 ──

    private boolean free(Frame f, int half, int depth) {
        for (int u = -half - 1; u <= half + 1; u++) for (int v = -1; v <= depth; v++) if (c.taken(f.x(u, v), f.z(u, v))) return false;
        return true;
    }

    /** 앞에서 본 너비(홀수)·깊이·층수. y = 발 디디는 높이 */
    void house(Frame f, int width, int depth, int floors, int y, Look k, int seed) {
        int half = width / 2, back = depth - 1, eave = y + floors * 4;
        boolean gable = seed % 3 != 0; // 용마루가 앞뒤로 뻗는 집 / 길과 나란한 집
        for (int u = -half - 1; u <= half + 1; u++) for (int v = -1; v <= depth; v++) c.take(f.x(u, v), f.z(u, v));
        for (int u = -half; u <= half; u++) for (int v = 0; v <= back; v++) {
            foot(f.x(u, v), y - 1, f.z(u, v), k.base);
            boolean su = Math.abs(u) == half, sv = v == 0 || v == back;
            for (int s = 0; s < floors; s++) {
                int b = y + s * 4;
                set(f, u, v, b - 1, su || sv ? k.base : k.wood + "_planks");
                for (int i = 0; i < 4; i++) {
                    if (!su && !sv) { set(f, u, v, b + i, "air"); continue; }
                    boolean post = su && sv || sv && width > 7 && Math.abs(u) == half / 2 + 1 && s > 0 || su && depth > 8 && v == back / 2 && s > 0;
                    String wall = s == 0 ? k.wall : k.upper;
                    if (post) set(f, u, v, b + i, k.beam);
                    else if (i == 3) set(f, u, v, b + i, k.beam + "[axis=" + axis(su ? f.front() : f.right()) + "]");
                    else set(f, u, v, b + i, wall);
                    boolean window = !post && i > 0 && i < 3 && (su ? v % 3 == 1 : v == 0 && s == 0 ? Math.abs(u) == 2 || width > 9 && Math.abs(u) == 4 : Math.abs(u) % 2 == (s == 0 ? 1 : 0));
                    if (window) set(f, u, v, b + i, "glass_pane");
                }
            }
        }
        // 위층 창 밑 꽃상자
        if (floors > 1) for (int u = -half + 1; u < half; u++) if (Math.abs(u) % 2 == 0 && !(width > 7 && Math.abs(u) == half / 2 + 1)) set(f, u, -1, y + 4, k.wood + "_trapdoor[half=top,open=true,facing=" + f.front() + "]");
        for (int i = 0; i < 2; i++) set(f, 0, 0, y + i, k.wood + "_door[half=" + (i == 0 ? "lower" : "upper") + ",facing=" + f.back() + "]");
        for (int e : new int[]{-1, 1}) set(f, e, -1, y + 2, "wall_torch[facing=" + f.front() + "]");
        roof(f, half, -1, depth, eave, k, gable);
        dress(f, half, depth, floors, y, k, seed);
        // 세간: 층마다 등불 하나, 1층에 살림살이
        for (int s = 0; s < floors; s++) set(f, 0, back / 2, y + s * 4 + 3, "lantern[hanging=true]");
        String[] goods = {"barrel", "crafting_table", "bookshelf", "loom", "composter", "hay_block", "cauldron", "smoker"};
        for (int n = 0; n < 3; n++) set(f, (n - 1) * (half - 1), back - 1, y, goods[(seed + n * 3) % goods.length]);
        if (seed % 2 == 0) for (int i = y; i < eave + half + 2; i++) set(f, half - 1, back + (gable ? 0 : 1), i, "bricks"); // 굴뚝
        if (seed % 4 == 0) set(f, half - 1, back, eave + half + 2, "campfire[lit=true]");
    }

    /** 집 앞의 살림: 문 위 차양, 덧창, 창가 화분, 간판, 담쟁이, 짐 */
    private void dress(Frame f, int half, int depth, int floors, int y, Look k, int seed) {
        String shut = k.wood + "_trapdoor[open=true,facing=" + f.front() + "]";
        for (int u = -1; u <= 1; u++) set(f, u, -1, y + 3, k.roof + "[facing=" + f.back() + "]");
        for (int u : new int[]{3, 5}) for (int e : new int[]{-1, 1}) if (u <= half) for (int i = 1; i < 3; i++) set(f, e * u, -1, y + i, shut);
        if (floors > 1) for (int u = -half + 1; u < half; u++) { // 위층 창턱
            if (Math.abs(u) % 2 != 0 || half > 3 && Math.abs(u) == half / 2 + 1) continue;
            set(f, u, -1, y + 4, k.wood + "_slab[type=top]");
            set(f, u, -1, y + 5, "potted_" + POTS[(seed + Math.abs(u)) % POTS.length]);
        }
        for (int e : new int[]{-1, 1}) { // 문 양옆
            int what = (seed / 2 + (e > 0 ? 2 : 0)) % 5;
            if (what == 0) set(f, e * 2, -1, y, "flowering_azalea_leaves[persistent=true]");
            else if (what == 1) set(f, e * 2, -1, y, "barrel[facing=up]");
            else if (what == 2) set(f, e * 2, -1, y, "azalea_leaves[persistent=true]");
            else if (what == 3) set(f, e * 2, -1, y, "potted_" + POTS[seed % POTS.length]);
            if (what == 1 && half > 3) set(f, e * 3, -1, y, "composter[level=4]");
            if (what == 0 && half > 3) set(f, e * 3, -1, y, "azalea_leaves[persistent=true]");
        }
        if (seed % 3 == 1) set(f, half, -1, y + 3, k.wood + "_wall_hanging_sign[facing=" + f.right() + "]");
        else if (seed % 3 == 2) set(f, half, -1, y + 3, BANNERS[seed / 3 % BANNERS.length] + "_wall_banner[facing=" + f.front() + "]");
        if (seed % 4 == 1) for (int e : new int[]{-1, 1}) for (int v = 0; v < depth; v++) { // 옆벽을 덮은 담쟁이
            int wx = f.x(e * (half + 1), v), wz = f.z(e * (half + 1), v), grown = (int) (rnd(wx, 77, wz) * (floors * 4 + 1));
            for (int i = 0; i < grown && i < floors * 4 - 1; i++) set(wx, y + i, wz, "vine[" + (e > 0 ? f.left() : f.right()) + "=true]");
        }
    }

    private static final String[] POTS = {"poppy", "allium", "red_tulip", "cornflower", "oxeye_daisy", "pink_tulip", "azure_bluet", "fern"};
    private static final String[] BANNERS = {"red", "blue", "yellow", "green", "purple"};

    private static String axis(String side) { return side.equals("north") || side.equals("south") ? "z" : "x"; }

    /** 박공지붕. along: 용마루가 v 방향, 아니면 u 방향 */
    private void roof(Frame f, int half, int v0, int v1, int y, Look k, boolean along) {
        int a0 = along ? -half - 1 : v0, a1 = along ? half + 1 : v1, b0 = along ? v0 : -half - 1, b1 = along ? v1 : half + 1;
        for (int b = b0; b <= b1; b++) for (int a = a0; a <= a1; a++) {
            int i = Math.min(a - a0, a1 - a), h = y - 1 + i;
            int u = along ? a : b, v = along ? b : a;
            boolean mid = a - a0 == a1 - a;
            String up = along ? a - a0 < a1 - a ? f.right() : f.left() : a - a0 < a1 - a ? f.back() : f.front();
            set(f, u, v, h, mid ? k.ridge : k.roof + "[facing=" + up + "]");
            boolean wall = b == b0 + 1 || b == b1 - 1; // 박공벽
            if (wall && i > 0) for (int q = y; q < h; q++) set(f, u, v, q, (q - y) % 3 == 1 && mid ? "glass_pane" : k.upper);
            else if (b > b0 && b < b1 && i > 0) for (int q = y; q < h; q++) set(f, u, v, q, "air");
            if (mid) set(f, u, v, h + 1, k.ridge.replace("_planks", "").replace("bricks", "brick").replace("tiles", "tile") + "_slab");
        }
    }

    /** 둥근 탑과 고깔지붕 */
    private void tower(int x, int z, double r, int y, int height, boolean dark, String cone, String trim) {
        int e = (int) Math.ceil(r) + 1;
        for (int a = -e; a <= e; a++) for (int b = -e; b <= e; b++) {
            double d = Math.hypot(a, b);
            if (d > r + 1.2) continue;
            c.take(x + a, z + b);
            for (int i = -1; i < height; i++) {
                double rr = r + (i < 2 || i >= height - 3 ? 0.9 : 0);
                if (d > rr) continue;
                boolean shell = d > r - 1.1;
                String m = dark ? slate(x + a, y + i, z + b) : brick(x + a, y + i, z + b);
                if (i == height - 3 && d > r - 0.2) m = trim;
                boolean slit = shell && i % 7 == 4 && (a == 0 || b == 0);
                if (shell || i % 7 == 6 || i < 0) set(x + a, y + i, z + b, slit ? "glass_pane" : m);
                else set(x + a, y + i, z + b, i % 7 == 5 && a == 0 && b == 0 ? "lantern[hanging=true]" : "air");
            }
            foot(x + a, y - 2, z + b, dark ? "deepslate_bricks" : "stone_bricks");
        }
        if (cone == null) { // 흉벽
            for (int a = -e; a <= e; a++) for (int b = -e; b <= e; b++) {
                double d = Math.hypot(a, b);
                if (d <= r + 0.9 && d > r - 0.2 && Math.floorMod(a + b, 2) == 0) set(x + a, y + height, z + b, dark ? "deepslate_brick_wall" : "stone_brick_wall");
                else if (d <= r) set(x + a, y + height - 1, z + b, dark ? "deepslate_bricks" : "stone_bricks");
            }
            return;
        }
        double h = r * 2.5;
        for (int i = 0; i <= h; i++) {
            double q = (r + 1.5) * Math.pow(1 - i / h, 1.12);
            for (int a = -e - 1; a <= e + 1; a++) for (int b = -e - 1; b <= e + 1; b++) if (Math.hypot(a, b) <= q) set(x + a, y + height + i, z + b, cone);
        }
        int tip = y + height + (int) h;
        set(x, tip, z, cone);
        set(x, tip + 1, z, "lightning_rod[facing=up]");
    }

    // ── 수도 ──

    private static final int WX = 160, WZ = 110; // 성벽 안쪽 반너비

    private void capital(Place p) {
        int cx = p.x(), cz = p.z(), y = p.y() + 1;
        for (int dx = -36; dx <= 36; dx++) for (int dz = -36; dz <= 36; dz++) if (Math.hypot(dx, dz) <= 36) c.take(cx + dx, cz + dz);
        for (int dx = -10; dx <= 10; dx++) for (int dz = -36; dz <= -15; dz++) { // 광장 북쪽 연못 (Village 의 선착장이 뻗는 곳)
            if (Math.hypot(dx, (dz + 25.5) * 0.95) > 10.3) continue;
            set(cx + dx, 59, cz + dz, "gravel");
            for (int i = 60; i <= 64; i++) set(cx + dx, i, cz + dz, i <= 62 ? "water" : "air");
        }
        streets(cx, cz, y);
        walls(cx, cz, y);
        arcade(cx, cz, y);
        castle(cx - 106, cz - 60, y);
        cathedral(cx - 100, cz + 14, y);
        market(cx, cz, y);
        canal(cx, cz, y);
        for (int e : new int[]{-1, 1}) for (int t = 58; t < WX - 6; t += 12) for (int s : new int[]{-6, 6}) { // 큰길 가로등과 가로수
            if (t % 24 == 10) {
                lampIfFree(cx + e * t, y, cz + s, true);
                if (t < WZ - 6) lampIfFree(cx + s, y, cz + e * t, false);
            } else {
                int q = s + Integer.signum(s) * 2; // 길에서 두 칸 물러나야 둘레가 빈다
                treeIfFree(cx + e * t, y, cz + q);
                if (t < WZ - 6) treeIfFree(cx + q, y, cz + e * t);
            }
        }
        var details = new Details(land, c);
        details.avenue(cx, cz, y, WX, true);
        details.avenue(cx, cz, y, WZ, false);
        // 집: 가로 6칸 길 사이의 구획마다 앞뒤로 두 줄
        for (int sz : new int[]{-1, 1}) for (int row = 0; row < 3; row++) {
            int near = 14 + row * 33, far = near + 25;
            for (int sx : new int[]{-1, 1}) for (int col = 0; col < 3; col++) {
                int a = 14 + col * 48, b = Math.min(a + 41, WX - 7);
                block(cx, cz, y, sx > 0 ? a : -b, sx > 0 ? b : -a, sz > 0 ? near : -Math.min(far, WZ - 6), sz > 0 ? Math.min(far, WZ - 6) : -near);
            }
        }
    }

    private void lampIfFree(int x, int y, int z, boolean alongX) { if (!c.taken(x, z)) streetLamp(x, y, z, alongX); }

    private void treeIfFree(int x, int y, int z) {
        for (int a = -2; a <= 2; a++) for (int b = -2; b <= 2; b++) if (c.taken(x + a, z + b)) return;
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) set(x + a, y - 1, z + b, a == 0 && b == 0 ? "grass_block" : "moss_block");
        Continent.broad(this::soft, x, y, z, "oak", 5 + Continent.hash(x, 5, z) % 2, 2.7, Continent.hash(x, 9, z));
        c.take(x, z);
    }

    /** 이미 그린 것을 덮지 않고 놓는다 */
    private void soft(int x, int y, int z, BlockData d) {
        var was = c.get(x, y, z);
        if (was == null || was.getMaterial().isAir() || was.getMaterial().name().endsWith("_LEAVES")) c.set(x, y, z, d);
    }

    /** 집 두 줄이 등을 맞댄 구획. 가운데는 마당 */
    private void block(int cx, int cz, int y, int x0, int x1, int z0, int z1) {
        for (int side = 0; side < 2; side++) {
            int at = x0;
            while (at < x1 - 6) {
                int seed = Continent.hash(cx + at, 31 + side, cz + z0), width = 7 + seed % 3 * 2, depth = 8 + seed / 7 % 3;
                if (at + width > x1 + 1) break;
                int mid = cx + at + width / 2, line = cz + (side == 0 ? z0 : z1);
                var f = new Frame(mid, line, 0, side == 0 ? -1 : 1);
                double near = Math.hypot(at + width / 2.0, side == 0 ? z0 + 4 : z1 - 4);
                if (near > 60 && free(f, width / 2, depth)) {
                    house(f, width, depth, 1 + (seed / 11 % 5 < 3 ? 1 : seed / 13 % 2 * 2), y, TOWN[seed / 3 % TOWN.length], seed / 5);
                    at += width + 1 + seed / 17 % 2;
                } else at += 2;
            }
        }
        for (int x = x0; x <= x1; x++) for (int z = z0 + 1; z < z1; z++) { // 마당
            int wx = cx + x, wz = cz + z;
            if (c.taken(wx, wz) || Math.hypot(x, z) < 57) continue;
            double r = rnd(wx, 41, wz);
            set(wx, y - 1, wz, r < 0.75 ? "grass_block" : "coarse_dirt");
            if (r < 0.2) set(wx, y, wz, "short_grass");
            else if (r < 0.23) set(wx, y, wz, r < 0.215 ? "poppy" : "oxeye_daisy");
            else if (r > 0.985) treeIfFree(wx, y, wz);
        }
    }

    private void streets(int cx, int cz, int y) {
        for (int dx = -WX; dx <= WX; dx++) for (int dz = -WZ; dz <= WZ; dz++) {
            double d = Math.hypot(dx, dz);
            if (d <= 36) continue;
            int across = Math.min(Math.abs(dx), Math.abs(dz));
            if (d > 48 && d < 57 || d < 41 || across <= 5) {
                String m = across == 5 && d > 57 || d > 56 || d > 48 && d < 49 ? "polished_deepslate" : across == 0 ? "smooth_stone" : rnd(cx + dx, 50, cz + dz) < 0.5 ? "polished_andesite" : rnd(cx + dx, 51, cz + dz) < 0.6 ? "stone_bricks" : "smooth_stone";
                set(cx + dx, y - 1, cz + dz, m);
                c.take(cx + dx, cz + dz);
            }
        }
    }

    private void walls(int cx, int cz, int y) {
        for (int dx = -WX - 5; dx <= WX + 5; dx++) for (int dz = -WZ - 5; dz <= WZ + 5; dz++) {
            int out = Math.max(Math.abs(dx) - WX, Math.abs(dz) - WZ); // 1 = 안쪽 면, 5 = 바깥 면
            if (out < 1) continue;
            int x = cx + dx, z = cz + dz, line = Math.abs(dx) > WX ? dz : dx;
            c.take(x, z);
            foot(x, y - 1, z, "stone_bricks");
            boolean gate = Math.abs(line) <= 4 && !(dz < -WZ), buttress = out == 5 && Math.floorMod(line, 9) == 0;
            for (int i = 0; i < 13; i++) {
                if (gate && i < 8 && Math.hypot(line, Math.max(0, i - 4)) <= 4.3) {
                    set(x, y + i, z, i == 7 && out == 3 ? "iron_bars" : "air");
                    continue;
                }
                if (out == 1 && i >= 10) continue;
                set(x, y + i, z, i < 3 || buttress ? slate(x, y + i, z) : i == 10 && out == 5 ? "polished_deepslate" : i == 9 && out < 5 ? "stone_bricks" : i > 9 && out < 5 ? "air" : brick(x, y + i, z));
            }
            if (gate) set(x, y - 1, z, "polished_andesite");
            if (out == 5 && Math.floorMod(line, 3) != 0) set(x, y + 13, z, "stone_brick_wall");
            if (out == 2) set(x, y + 10, z, "stone_brick_wall");
            if (out == 3 && Math.floorMod(line, 18) == 9) set(x, y + 10, z, "lantern[hanging=false]");
            if (out == 5 && Math.floorMod(line, 36) == 18) { // 바깥으로 늘어뜨린 깃발
                int ox = Math.abs(dx) > WX ? Integer.signum(dx) : 0, oz = ox == 0 ? Integer.signum(dz) : 0;
                for (int i = 5; i < 10; i++) set(x + ox, y + i, z + oz, i == 5 || i == 7 ? "yellow_wool" : "blue_wool");
            }
        }
        for (int e : new int[]{-1, 1}) for (int g : new int[]{-1, 1}) tower(cx + e * (WX + 3), cz + g * (WZ + 3), 8, y, 24, false, "dark_prismarine", "polished_deepslate");
        for (int e : new int[]{-1, 1}) {
            for (int g : new int[]{-1, 1}) {
                for (int t : new int[]{54, 107}) tower(cx + e * t, cz + g * (WZ + 3), 5, y, 18, false, null, "polished_deepslate");
                tower(cx + e * (WX + 3), cz + g * 60, 5, y, 18, false, null, "polished_deepslate");
                tower(cx + e * (WX + 3), cz + g * 10, 5, y, 21, false, "dark_prismarine", "gold_block"); // 동서 성문
            }
            tower(cx + e * 10, cz + WZ + 3, 5, y, 21, false, "dark_prismarine", "gold_block"); // 남문
        }
    }

    /** 광장을 두르는 둥근 회랑. 지도에서 수도의 표식이 된다 */
    private void arcade(int cx, int cz, int y) {
        for (int dx = -50; dx <= 50; dx++) for (int dz = -50; dz <= 50; dz++) {
            double d = Math.hypot(dx, dz);
            if (d < 40.5 || d > 48.5 || Math.min(Math.abs(dx), Math.abs(dz)) <= 5) continue;
            int x = cx + dx, z = cz + dz;
            c.take(x, z);
            double turn = Math.atan2(dz, dx) * 44.5 / 4.2; // 기둥 사이 약 4칸
            double f = turn - Math.floor(turn);
            boolean face = d < 41.6 || d > 47.4, pillar = f < 0.32 || Math.min(Math.abs(dx), Math.abs(dz)) == 6;
            set(x, y - 1, z, "polished_andesite");
            for (int i = 0; i < 5; i++) set(x, y + i, z, face && (pillar || i == 4) ? i == 0 ? "polished_deepslate" : i == 4 ? "chiseled_stone_bricks" : "stone_bricks" : "air");
            set(x, y + 5, z, face ? "polished_deepslate" : "dark_oak_planks");
            if (!face && pillar && Math.abs(d - 44.5) < 0.6) set(x, y + 4, z, "lantern[hanging=true]");
            boolean wall = d < 42.4 || d > 46.6;
            for (int i = 6; i < 10; i++) set(x, y + i, z, !wall ? "air" : i < 9 && !pillar && i > 6 ? "glass_pane" : i == 9 ? "stripped_dark_oak_log" : "mud_bricks");
            int rise = Math.min(3, (int) Math.round(3.9 - Math.abs(d - 44.5) * 0.9));
            for (int i = 0; i <= rise; i++) set(x, y + 10 + i, z, i < rise && !wall ? "air" : Math.abs(d - 44.5) < 0.75 ? "gold_block" : pillar && f < 0.16 ? "dark_oak_planks" : ((int) d) % 2 == 0 ? "brown_terracotta" : "packed_mud");
        }
    }

    private void castle(int x, int z, int y) {
        int hx = 44, hz = 42; // 안뜰 반너비
        for (int dx = -hx - 2; dx <= hx + 2; dx++) for (int dz = -hz - 2; dz <= hz + 2; dz++) {
            int wx = x + dx, wz = z + dz, out = Math.max(Math.abs(dx) - hx, Math.abs(dz) - hz);
            c.take(wx, wz);
            if (out < 0) {
                boolean way = Math.abs(dx) <= 3 && dz > 0;
                double r = rnd(wx, 60, wz);
                set(wx, y - 1, wz, way ? r < 0.5 ? "smooth_stone" : "polished_diorite" : "grass_block");
                boolean hedge = !way && dz > 6 && dz < 36 && Math.abs(dx) > 5 && Math.abs(dx) < 36 && (Math.floorMod(dz, 9) == 0 || Math.floorMod(Math.abs(dx), 10) == 6);
                if (hedge) { set(wx, y, wz, "oak_leaves[persistent=true]"); if (Math.floorMod(dz, 9) == 0 && Math.floorMod(Math.abs(dx), 10) == 6) set(wx, y + 1, wz, "flowering_azalea_leaves[persistent=true]"); }
                else if (!way && r < 0.3 && dz > 6) set(wx, y, wz, r < 0.06 ? "white_tulip" : r < 0.12 ? "cornflower" : "short_grass");
                continue;
            }
            boolean gate = dz > hz - 1 && Math.abs(dx) <= 3;
            for (int i = -1; i < 10; i++) set(wx, y + i, wz, i < 0 ? "stone_bricks" : gate && i < 7 && Math.hypot(dx, Math.max(0, i - 3)) <= 3.4 ? "air" : i == 7 ? "polished_deepslate" : i < 2 ? slate(wx, y + i, wz) : brick(wx, y + i, wz));
            if (out != 1 && Math.floorMod(dx + dz, 2) == 0) set(wx, y + 10, wz, "stone_brick_wall");
        }
        for (int e : new int[]{-1, 1}) {
            tower(x + e * hx, z - hz, 6, y, 22, false, "dark_prismarine", "gold_block");
            tower(x + e * hx, z + hz, 6, y, 18, false, "dark_prismarine", "gold_block");
            tower(x + e * 7, z + hz + 1, 3, y, 15, false, "dark_prismarine", "gold_block");
        }
        // 본채: 넓은 홀 + 뒤의 높은 탑
        var f = new Frame(x, z + 2, 0, 1);
        hall(f, 17, 27, 17, y, "dark_prismarine");
        for (int e : new int[]{-1, 1}) {
            tower(x + e * 18, z + 1, 5, y, 30, false, "dark_prismarine", "gold_block");
            tower(x + e * 18, z - 26, 4, y, 24, false, "dark_prismarine", "gold_block");
            for (int i = 8; i < 15; i++) for (int u = 0; u < 3; u++) set(x + e * (8 + u), y + i, z + 3, i == 8 || u == 1 ? "yellow_wool" : "blue_wool");
        }
        tower(x, z - 29, 7, y, 44, false, "dark_prismarine", "gold_block");
        // 옆마당: 마구간과 병영, 훈련용 허수아비, 정원수
        house(new Frame(x - 33, z - 14, 1, 0), 11, 8, 1, y, TOWN[1], 12);
        house(new Frame(x + 33, z - 14, -1, 0), 11, 8, 2, y, TOWN[0], 21);
        for (int n = 0; n < 4; n++) {
            int tx = x + 27, tz = z - 30 + n * 4;
            set(tx, y, tz, "oak_fence");
            set(tx, y + 1, tz, n % 2 == 0 ? "hay_block" : "target");
            set(tx, y + 2, tz, "carved_pumpkin[facing=south]");
            set(x - 27, y, tz, "hay_block");
            if (n % 2 == 0) set(x - 27, y + 1, tz, "hay_block"); else set(x - 26, y, tz, "water_cauldron[level=3]");
        }
        for (int e : new int[]{-1, 1}) for (int[] t : new int[][]{{34, -32}, {38, 2}, {31, 13}, {21, 31}, {11, 13}}) {
            int tx = x + e * t[0], tz = z + t[1];
            Continent.broad(this::soft, tx, y, tz, t[1] > 5 ? "cherry" : "oak", 5, 2.6, Continent.hash(tx, 9, tz));
        }
        for (int e : new int[]{-1, 1}) for (int t = 10; t < 36; t += 8) streetLamp(x + e * 5, y, z + t, true);
        // 안뜰 분수
        for (int a = -5; a <= 5; a++) for (int b = -5; b <= 5; b++) {
            double d = Math.hypot(a, b);
            int wx = x + a, wz = z + 22 + b;
            if (d > 5.3) continue;
            set(wx, y - 1, wz, "polished_diorite");
            set(wx, y, wz, d > 4.3 ? "polished_diorite" : d < 1 ? "quartz_pillar" : "water");
            if (d < 1) { for (int i = 1; i < 4; i++) set(wx, y + i, wz, "quartz_pillar"); set(wx, y + 4, wz, "sea_lantern"); }
        }
    }

    /** 높은 창과 가파른 지붕의 큰 홀. 반너비 half, 깊이 depth, 처마 높이 tall */
    private void hall(Frame f, int half, int depth, int tall, int y, String roof) {
        for (int u = -half; u <= half; u++) for (int v = 0; v < depth; v++) {
            c.take(f.x(u, v), f.z(u, v));
            foot(f.x(u, v), y - 1, f.z(u, v), "stone_bricks");
            boolean su = Math.abs(u) == half, sv = v == 0 || v == depth - 1;
            set(f, u, v, y - 1, su || sv ? "stone_bricks" : Math.abs(u) <= 2 ? "red_wool" : (u + v) % 2 == 0 ? "polished_andesite" : "polished_diorite");
            for (int i = 0; i < tall; i++) {
                if (!su && !sv) { set(f, u, v, y + i, "air"); continue; }
                int s = su ? v : Math.abs(u);
                boolean rib = s % 4 == 0, pane = !rib && i > 3 && i < tall - 3 && i % 6 != 4;
                set(f, u, v, y + i, pane ? s % 4 == 2 ? "light_blue_stained_glass" : "glass" : i == tall - 1 ? "gold_block" : rib ? i % 6 == 4 ? "chiseled_stone_bricks" : "stone_bricks" : brick(f.x(u, v), y + i, f.z(u, v)));
                if (su && rib && i < tall - 4) set(f, u + Integer.signum(u), v, y + i, i == tall - 5 ? "stone_brick_stairs[facing=" + (u > 0 ? f.left() : f.right()) + "]" : "stone_bricks"); // 버팀벽
            }
            if (Math.abs(u) == half - 4 && v % 6 == 3) { for (int i = 0; i < tall; i++) set(f, u, v, y + i, i == 0 ? "polished_deepslate" : "quartz_pillar"); set(f, u - Integer.signum(u), v, y + 6, "lantern[hanging=false]"); set(f, u - Integer.signum(u), v, y + 5, "dark_oak_fence"); }
        }
        for (int u = -3; u <= 3; u++) for (int i = 0; i < 8; i++) { // 정문
            double d = Math.hypot(u, Math.max(0, i - 4));
            set(f, u, 0, y + i, d <= 2.4 ? "air" : d <= 3.5 ? "polished_deepslate" : "stone_bricks");
        }
        for (int v = -1; v <= depth; v++) for (int u = -half - 1; u <= half + 1; u++) {
            int top = (int) ((half + 1 - Math.abs(u)) * 1.25);
            boolean end = v == 0 || v == depth - 1;
            for (int i = 0; i <= top; i++) {
                boolean skin = i >= top - 1;
                if (skin) set(f, u, v, y + tall + i, u == 0 && i == top ? "gold_block" : roof);
                else if (end) set(f, u, v, y + tall + i, Math.hypot(u, i - half * 0.45) < half * 0.26 ? "light_blue_stained_glass" : brick(f.x(u, v), y + tall + i, f.z(u, v)));
                else if (v > 0 && v < depth - 1) set(f, u, v, y + tall + i, "air");
            }
        }
        set(f, 0, depth - 3, y, "gold_block"); // 옥좌
        set(f, 0, depth - 2, y, "polished_blackstone");
        set(f, 0, depth - 2, y + 1, "polished_blackstone");
    }

    private void cathedral(int x, int z, int y) {
        var f = new Frame(x, z + 9, 0, -1);
        for (int u = -15; u <= 15; u++) for (int v = -9; v <= 38; v++) c.take(f.x(u, v), f.z(u, v));
        for (int u = -14; u <= 14; u++) for (int v = -8; v < 0; v++) set(f, u, v, y - 1, (u + v) % 4 == 0 ? "polished_deepslate" : "smooth_stone");
        hall(f, 10, 34, 14, y, "deepslate_tiles");
        for (int e : new int[]{-1, 1}) tower(f.x(e * 12, 2), f.z(e * 12, 2), 4, y, 32, false, "deepslate_tiles", "gold_block");
        for (int u = -4; u <= 4; u++) for (int i = 0; i <= 8; i++) { // 장미창
            double d = Math.hypot(u, i - 4);
            if (d < 4.4) set(f, u, -1, y + 10 + i, d > 3.4 ? "polished_deepslate" : d < 1.2 ? "yellow_stained_glass" : Math.abs(u) == Math.abs(i - 4) || u == 0 || i == 4 ? "purple_stained_glass" : "magenta_stained_glass");
        }
    }

    /** 북동쪽 장터: 줄무늬 천막을 씌운 긴 상점가 네 채 */
    private void market(int cx, int cz, int y) {
        String[] cloth = {"orange_wool", "red_wool", "yellow_wool", "light_blue_wool"};
        for (int n = 0; n < 4; n++) {
            var f = new Frame(cx + 64 + n * 15 + (n > 2 ? 14 : 0), cz - 56, 0, 1);
            for (int u = -6; u <= 6; u++) for (int v = 0; v < 46; v++) {
                c.take(f.x(u, v), f.z(u, v));
                set(f, u, v, y - 1, Math.abs(u) > 4 ? "spruce_planks" : "smooth_stone");
                boolean post = Math.abs(u) == 5 && v % 6 == 3;
                for (int i = 0; i < 5; i++) set(f, u, v, y + i, post ? "stripped_spruce_log" : "air");
                int rise = (int) Math.round(Math.sqrt(Math.max(0, 42 - u * u)) * 0.62);
                set(f, u, v, y + 4 + rise, v % 6 < 3 ? "white_wool" : cloth[n]);
                if (v == 0 || v == 45) for (int i = 5; i < 4 + rise; i++) set(f, u, v, y + i, "spruce_planks");
                if (u == 0 && v % 6 == 3) set(f, u, v, y + 3 + rise, "lantern[hanging=true]");
                if (Math.abs(u) == 4 && v % 6 != 3 && v > 1 && v < 44) { // 좌판
                    String[] goods = {"barrel", "hay_block", "melon", "pumpkin", "composter", "brown_wool", "fletching_table", "bookshelf"};
                    if (v % 6 != 0) set(f, u, v, y, "spruce_planks");
                    if (v % 6 == 1 || v % 6 == 5) set(f, u, v, y, goods[Continent.hash(f.x(u, v), 3, f.z(u, v)) % goods.length]);
                    if (v % 6 == 2) set(f, u, v, y + 1, "potted_dandelion");
                }
            }
        }
    }

    /** 장터와 주택가 사이를 남북으로 지나는 물길. 큰길에는 돌다리가 놓인다 */
    private void canal(int cx, int cz, int y) {
        for (int dz = -WZ; dz <= WZ; dz++) for (int dx = 101; dx <= 113; dx++) {
            int x = cx + dx, z = cz + dz, a = Math.abs(dx - 107);
            boolean road = Math.abs(dz) <= 5, foot = Math.abs(Math.abs(dz) - 60) <= 1;
            c.take(x, z);
            if (a > 4) { // 둑길
                set(x, y - 1, z, a == 5 ? "polished_andesite" : "stone_bricks");
                for (int i = 56; i < y - 1; i++) set(x, i, z, "stone_bricks");
                if (a == 5 && !road && !foot) set(x, y, z, Math.floorMod(dz, 12) == 6 ? "stone_bricks" : "stone_brick_wall");
                if (a == 5 && Math.floorMod(dz, 12) == 6 && !road && !foot) set(x, y + 1, z, "lantern[hanging=false]");
                continue;
            }
            for (int i = 57; i < y; i++) set(x, i, z, i == 57 ? "gravel" : i <= 62 ? "water" : "air");
            if (road || foot) {
                set(x, y - 1, z, road ? "polished_andesite" : "spruce_planks");
                if (road && Math.abs(dz) == 5 || foot && Math.abs(Math.abs(dz) - 60) == 1) set(x, y, z, road ? "stone_brick_wall" : "spruce_fence");
            } else if (rnd(x, 70, z) < 0.03) set(x, 63, z, "lily_pad");
        }
    }

    // ── 항구 ──

    private void port(Place p) {
        int x = p.x(), z = p.z(), y = p.y() + 1, quay = z + 25;
        for (int dx = -44; dx <= 44; dx++) for (int dz = -4; dz <= 24; dz++) { // 부두 앞마당
            if (dz < 14 && Math.abs(dx) > 4 && Math.abs(dz) > 1) continue;
            foot(x + dx, y - 1, z + dz, dz > 22 ? "stone_bricks" : rnd(x + dx, 1, z + dz) < 0.6 ? "cobblestone" : "gravel");
            c.take(x + dx, z + dz);
        }
        for (int dx = -40; dx <= 40; dx++) for (int i = 54; i < y - 1; i++) set(x + dx, i, quay - 1, "stone_bricks");
        for (int n = -2; n <= 2; n++) { // 잔교와 배
            int px = x + n * 17;
            int length = n % 2 == 0 ? 40 : 30;
            for (int t = 0; t < length; t++) for (int u = -1; u <= 1; u++) {
                set(px + u, y - 1, quay + t, rnd(px + u, 2, quay + t) < 0.2 ? "stripped_spruce_log[axis=x]" : "spruce_planks");
                if (u != 0 && t % 8 == 5) {
                    for (int i = 50; i < y; i++) set(px + u, i, quay + t, "spruce_log");
                    set(px + u, y, quay + t, "spruce_fence");
                    if (t % 16 == 5) set(px + u, y + 1, quay + t, "lantern[hanging=false]");
                }
            }
        }
        ship(x - 8, quay + 20, "blue_wool");
        ship(x + 26, quay + 17, "red_wool");
        ship(x - 26, quay + 58, "white_wool");
        for (int n = 0; n < 9; n++) { // 짐
            int bx = x - 36 + n * 9, bz = z + 19 + Continent.hash(n, 1, 1) % 3;
            String[] g = {"barrel", "hay_block", "oak_planks", "dried_kelp_block"};
            for (int i = 0; i < 4; i++) if (i < 2 || n % 2 == 0) set(bx + i % 2, y + i / 3, bz + i / 2 % 2, g[(n + i) % 4]);
        }
        for (int n = -3; n <= 3; n++) if (n != 0) house(new Frame(x + n * 12, z + 11, 0, 1), 9, 10, n % 2 == 0 ? 2 : 1, y, HARBOR, 7 + n * 5 + 20);
        for (int n = -3; n <= 3; n++) if (n != 0) house(new Frame(x + n * 11, z - 6, 0, -1), 9, 8, 1 + Math.abs(n) % 2, y, n % 2 == 0 ? TOWN[1] : HARBOR, 31 + n * 3);
        for (int e : new int[]{-1, 1}) { lamp(x + e * 5, y, z + 13, "spruce_fence"); lamp(x + e * 5, y, z - 3, "spruce_fence"); lamp(x + e * 30, y, z + 17, "spruce_fence"); }
    }

    /** 돛단배. 뱃머리는 남쪽 */
    private void ship(int x, int z, String flag) {
        int half = 13;
        for (int t = -half; t <= half; t++) {
            double s = (t + half) / (2.0 * half), beam = 4.2 * Math.pow(Math.sin(Math.PI * Math.min(0.98, 0.22 + s * 0.76)), 0.7);
            int rail = 65 + (t < -half + 6 ? 3 : t > half - 5 ? 1 : 0);
            for (int u = -5; u <= 5; u++) for (int i = 60; i <= rail; i++) {
                double b = beam * Math.min(1, 0.55 + (i - 60) * 0.14);
                if (Math.abs(u) > b) continue;
                boolean skin = Math.abs(u) > b - 1 || i == 60 || t == -half || t == half;
                int deck = rail - 1;
                set(x + u, i, z + t, skin ? i == rail ? "dark_oak_fence" : i % 3 == 1 ? "stripped_dark_oak_log[axis=z]" : "dark_oak_planks" : i == deck ? "spruce_planks" : i < deck ? "spruce_planks" : "air");
            }
        }
        for (int i = 0; i < 4; i++) set(x, 65 + i / 2, z + half + i, "dark_oak_log[axis=z]");
        for (int m : new int[]{-5, 5}) {
            int tall = m < 0 ? 19 : 22;
            for (int i = 0; i < tall; i++) set(x, 65 + i, z + m, "spruce_log");
            for (int s = 0; s < 2; s++) {
                int bottom = 69 + s * 8, high = 6 - s, wide = 6 - s * 2;
                for (int u = -wide; u <= wide; u++) {
                    set(x + u, bottom + high, z + m, "stripped_spruce_log[axis=x]");
                    for (int i = 0; i < high; i++) set(x + u, bottom + i, z + m + 1 + (i > 0 && i < high - 1 && Math.abs(u) < wide ? 1 : 0), "white_wool");
                }
            }
            for (int u = 1; u <= 3; u++) set(x + u, 65 + tall - 1, z + m, flag);
        }
        lampPost(x, 69, z - half + 1);
    }

    private void lampPost(int x, int y, int z) {
        set(x, y - 1, z, "dark_oak_fence");
        set(x, y, z, "lantern[hanging=false]");
    }

    // ── 산마을 ──

    private void hamlet(Place p) {
        int x = p.x(), z = p.z(), y = p.y() + 1;
        for (int n = 0; n < 8; n++) {
            double a = n * Math.PI / 4 + 0.39;
            int hx = x + (int) Math.round(Math.cos(a) * 22), hz = z + (int) Math.round(Math.sin(a) * 22);
            boolean side = Math.abs(Math.cos(a)) > Math.abs(Math.sin(a));
            var f = side ? new Frame(hx, hz, -(int) Math.signum(Math.cos(a)), 0) : new Frame(hx, hz, 0, -(int) Math.signum(Math.sin(a)));
            house(f, n % 3 == 0 ? 11 : 9, 9, n % 3 == 1 ? 2 : 1, y, HILL, 6 + n * 7);
        }
        for (int dx = -13; dx <= 13; dx++) for (int dz = -13; dz <= 13; dz++) {
            double d = Math.hypot(dx, dz) + rnd(x + dx, 4, z + dz) * 3;
            if (d > 14) continue;
            c.take(x + dx, z + dz);
            set(x + dx, y - 1, z + dz, rnd(x + dx, 5, z + dz) < 0.5 ? "dirt_path" : "gravel");
        }
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) { // 우물
            boolean rim = Math.max(Math.abs(dx), Math.abs(dz)) == 2;
            for (int i = -5; i <= 0; i++) set(x + dx, y + i, z + dz, rim ? "mossy_cobblestone" : i < 0 ? "water" : "air");
            if (Math.abs(dx) == 2 && Math.abs(dz) == 2) for (int i = 1; i < 4; i++) set(x + dx, y + i, z + dz, "spruce_fence");
            set(x + dx, y + 4, z + dz, rim ? "spruce_slab" : "spruce_planks");
        }
        set(x, y + 3, z, "lantern[hanging=true]");
        for (int n = 0; n < 4; n++) lamp(x + (n < 2 ? 10 : -10), y, z + (n % 2 == 0 ? 10 : -10), "spruce_fence");
        for (int n = 0; n < 5; n++) for (int i = 0; i < 6; i++) set(x - 9 + i, y + n / 3, z + 6 + n % 3, "spruce_log[axis=x]"); // 장작더미
    }

    // ── 광산 ──

    private void mine(Place p) {
        int x = p.x(), z = p.z(), y = p.y() + 1;
        for (int dx = -31; dx <= 31; dx++) for (int dz = -31; dz <= 31; dz++) { // 층층이 파 내려간 노천광
            double d = Math.hypot(dx, dz) + rnd((x + dx) / 3, 6, (z + dz) / 3) * 2.4;
            if (d > 28) continue;
            int down = (int) Math.min(5, (28 - d) / 4.2) * 3, floor = y - 1 - down;
            c.take(x + dx, z + dz);
            for (int i = floor + 1; i < y + 6; i++) set(x + dx, i, z + dz, "air");
            for (int i = floor; i > floor - 4; i--) {
                double r = rnd(x + dx, i, z + dz);
                set(x + dx, i, z + dz, Continent.hash((x + dx) / 2, i / 2 + 7, (z + dz) / 2) % 100 < 26 && r < 0.75 ? Canvas.data(Continent.ore(rnd((x + dx) / 2, i / 2, (z + dz) / 2))).getAsString() : r < 0.6 ? "stone" : r < 0.8 ? "andesite" : r < 0.92 ? "gravel" : "cobblestone");
            }
        }
        for (int s = 0; s < 5; s++) for (int t = 0; t < 7; t++) for (int u = -1; u <= 1; u++) { // 북쪽에서 내려가는 나무 비탈길
            int from = 30 - s * 4, wz = z - from + t, step = y - 1 - s * 3 - Math.max(0, t - 3);
            if (t < 3 || step < y - 16) continue;
            for (int i = 1; i < 5; i++) set(x + u, step + i, wz, "air");
            set(x + u, step, wz, "spruce_stairs[facing=north]");
            foot(x + u, step - 1, wz, "spruce_log");
        }
        // 권양기
        for (int e : new int[]{-1, 1}) for (int g : new int[]{-1, 1}) for (int i = -15; i < 14; i++) set(x + e * 3, y + i, z + g * 3, i % 6 == 0 ? "stripped_dark_oak_log" : "dark_oak_log");
        for (int i : new int[]{-3, 4, 13}) for (int a = -3; a <= 3; a++) for (int g : new int[]{-3, 3}) { set(x + a, y + i, z + g, "dark_oak_log[axis=x]"); set(x + g, y + i, z + a, "dark_oak_log[axis=z]"); }
        for (int a = -2; a <= 2; a++) for (int b = -2; b <= 2; b++) set(x + a, y + 14, z + b, "dark_oak_slab");
        for (int i = -10; i < 13; i++) set(x, y + i, z, "iron_chain[axis=y]");
        set(x, y - 11, z, "barrel");
        for (int e : new int[]{-1, 1}) { // 예전 집터(산비탈과 길 위)는 원래 땅으로 되돌린다. 이미 지은 대륙에도 다시 그리기 때문이다
            for (int a = 32; a <= 47; a++) for (int b = -15; b <= -1; b++) {
                int px = x + a * e, pz = z + b, top = land.top(px, pz);
                var zone = land.zone(px, pz);
                c.take(px, pz);
                for (int i = p.y() - 2; i <= top; i++) c.set(px, i, pz, Canvas.data(i < top ? land.below(zone, px, i, pz) : land.surface(zone, px, i, pz)));
            }
        }
        for (int e : new int[]{-1, 1}) { // 비탈길 들머리의 양옆
            Wilds.flatten(land, c, x + e * 14, z - 40, 8, 3, p.y());
            house(new Frame(x + e * 14, z - 36, 0, 1), 9, 9, 1, y, HILL, e < 0 ? 12 : 13);
        }
        for (int n = 0; n < 4; n++) lamp(x + (n < 2 ? 27 : -27), y, z + (n % 2 == 0 ? 22 : -22), "spruce_fence");
    }

    // ── 등대와 정자 ──

    private void lighthouse(Place p) {
        int x = p.x(), z = p.z(), y = p.y() + 1;
        for (int a = -9; a <= 9; a++) for (int b = -9; b <= 9; b++) if (Math.hypot(a, b) < 9.4) { c.take(x + a, z + b); foot(x + a, y - 1, z + b, rnd(x + a, 1, z + b) < 0.5 ? "stone_bricks" : "cobblestone"); }
        int tall = 36;
        for (int i = 0; i < tall; i++) {
            double r = 5.2 - i * 0.055;
            for (int a = -6; a <= 6; a++) for (int b = -6; b <= 6; b++) {
                double d = Math.hypot(a, b);
                if (d > r) continue;
                boolean shell = d > r - 1.1;
                set(x + a, y + i, z + b, shell ? i % 9 == 5 && (a == 0 || b == 0) ? "glass" : i < 2 ? "stone_bricks" : i / 6 % 2 == 0 ? "white_concrete" : "red_concrete" : i % 9 == 8 ? "spruce_planks" : "air");
            }
            set(x + 1, y + i, z, "ladder[facing=west]"); // 꼭대기까지 오르는 사다리
            set(x + 2, y + i, z, "spruce_planks");
        }
        for (int i = 0; i < 2; i++) for (int b = 4; b <= 5; b++) set(x, y + i, z + b, "air");
        for (int a = -6; a <= 6; a++) for (int b = -6; b <= 6; b++) {
            double d = Math.hypot(a, b);
            if (d > 6.2) continue;
            if (!(a == 1 && b == 0)) set(x + a, y + tall, z + b, "polished_deepslate");
            if (d > 5.3) set(x + a, y + tall + 1, z + b, "stone_brick_wall");
            for (int i = 1; i < 6; i++) if (d < 3.6 && d > 2.6) set(x + a, y + tall + i, z + b, "glass");
            for (int i = 0; i < 5; i++) if (d < 4.6 - i) set(x + a, y + tall + 6 + i, z + b, "red_concrete");
        }
        for (int i = 2; i < 5; i++) set(x, y + tall + i, z, "sea_lantern");
        for (int i = 1; i < 3; i++) set(x, y + tall + i, z + 3, "air"); // 난간으로 나가는 문
        house(new Frame(x - 9, z + 2, 0, 1), 7, 8, 1, y, HARBOR, 9);
    }

    /** 벚꽃섬 연못 위의 정자 */
    private void shrine(Place p) {
        int x = p.x(), z = p.z() - 16, y = p.y() + 1;
        for (int a = -15; a <= 15; a++) for (int b = -13; b <= 13; b++) {
            double d = Math.hypot(a / 1.15, b) + rnd((x + a) / 2, 8, (z + b) / 2) * 1.6;
            if (d > 13) continue;
            c.take(x + a, z + b);
            for (int i = y; i < y + 4; i++) set(x + a, i, z + b, "air");
            if (d > 11.6) { set(x + a, y - 1, z + b, rnd(x + a, 9, z + b) < 0.5 ? "mossy_cobblestone" : "stone"); continue; }
            for (int i = 1; i <= 4; i++) set(x + a, y - i, z + b, i == 4 ? "sand" : i == 1 ? "water" : "water");
            if (rnd(x + a, 10, z + b) < 0.07) set(x + a, y, z + b, "lily_pad");
        }
        for (int a = -5; a <= 5; a++) for (int b = -5; b <= 5; b++) {
            boolean edge = Math.max(Math.abs(a), Math.abs(b)) == 5, post = Math.abs(a) == 4 && Math.abs(b) == 4 || Math.abs(a) == 4 && b == 0 || a == 0 && Math.abs(b) == 4;
            for (int i = -4; i < 0; i++) set(x + a, y + i, z + b, "stone_bricks");
            set(x + a, y, z + b, edge ? "polished_andesite" : "spruce_planks");
            for (int i = 1; i <= 4; i++) set(x + a, y + i, z + b, post ? "stripped_mangrove_log" : "air");
            if (Math.max(Math.abs(a), Math.abs(b)) == 4 && !post && !(b == 4 && Math.abs(a) <= 2)) set(x + a, y + 1, z + b, "mangrove_fence");
            set(x + a, y + 5, z + b, Math.max(Math.abs(a), Math.abs(b)) == 4 ? "cyan_terracotta" : "mangrove_planks");
        }
        for (int i = 0; i < 5; i++) { // 추녀가 들린 기와지붕
            int r = 7 - i * 3 / 2;
            for (int a = -r; a <= r; a++) for (int b = -r; b <= r; b++) {
                int m = Math.max(Math.abs(a), Math.abs(b)), n = Math.min(Math.abs(a), Math.abs(b));
                set(x + a, y + 6 + i + (i == 0 && m == 7 && n > 5 ? 1 : 0), z + b, m == n || m == r && i > 0 ? "deepslate_tiles" : "cobbled_deepslate");
            }
        }
        set(x, y + 11, z, "gold_block");
        set(x, y + 5, z, "lantern[hanging=true]");
        for (int t = 5; t < 15; t++) for (int u = -1; u <= 1; u++) { // 다리
            int up = t < 8 ? 0 : t < 12 ? 1 : 0;
            set(x + u, y + up, z + t, "spruce_planks");
            if (u != 0) set(x + u, y + up + 1, z + t, "mangrove_fence");
        }
        for (int e : new int[]{-1, 1}) for (int n = 0; n < 3; n++) { // 석등길
            int lx = x + e * 4, lz = z + 17 + n * 6;
            set(lx, y, lz, "stone_brick_wall"); set(lx, y + 1, lz, "chiseled_stone_bricks"); set(lx, y + 2, lz, "lantern[hanging=false]");
            c.take(lx, lz);
        }
    }

    // ── 던전 입구 ──

    /** 길에서 들어오는 쪽을 바라본다 */
    private static Frame facing(Place p) {
        return switch (p.kind()) {
            case "frost" -> new Frame(p.x(), p.z(), 0, 1);
            case "ember", "dragon" -> new Frame(p.x(), p.z(), -1, 0);
            default -> new Frame(p.x(), p.z(), 0, -1);
        };
    }

    static List<Gate> gates(Continent land) {
        var out = new ArrayList<Gate>();
        for (var p : land.places.values()) {
            if (p.level() == 0) continue;
            var f = facing(p);
            float yaw = f.fz > 0 ? 0 : f.fx < 0 ? 90 : 180;
            out.add(new Gate(p.id(), f.x(4, 1), p.y() + 1, f.z(4, 1), yaw, p.name() + " 안내인"));
        }
        return out;
    }

    private static String stone(String kind, int x, int y, int z) {
        double r = rnd(x, y, z);
        return switch (kind) {
            case "frost" -> r < 0.5 ? "packed_ice" : r < 0.66 ? "blue_ice" : r < 0.78 ? "snow_block" : "packed_ice";
            case "ember" -> r < 0.45 ? "polished_blackstone_bricks" : r < 0.62 ? "cracked_polished_blackstone_bricks" : r < 0.8 ? "blackstone" : r < 0.88 ? "red_nether_bricks" : "nether_bricks";
            case "moss" -> r < 0.35 ? "mossy_stone_bricks" : r < 0.55 ? "mossy_cobblestone" : r < 0.75 ? "stone_bricks" : r < 0.86 ? "moss_block" : "cracked_stone_bricks";
            case "moon" -> r < 0.36 ? "calcite" : r < 0.62 ? "polished_diorite" : r < 0.8 ? "quartz_bricks" : r < 0.92 ? "smooth_quartz" : "cherry_planks";
            case "tide" -> r < 0.3 ? "prismarine_bricks" : r < 0.55 ? "prismarine" : r < 0.75 ? "dark_prismarine" : r < 0.9 ? "mossy_cobblestone" : "gravel";
            case "dragon" -> r < 0.35 ? "blackstone" : r < 0.6 ? "obsidian" : r < 0.8 ? "smooth_basalt" : r < 0.93 ? "polished_blackstone_bricks" : "crying_obsidian";
            case "sun" -> r < 0.4 ? "cut_red_sandstone" : r < 0.7 ? "red_sandstone" : r < 0.84 ? "smooth_red_sandstone" : r < 0.93 ? "orange_terracotta" : "chiseled_red_sandstone";
            default -> slate(x, y, z);
        };
    }

    private void gate(Place p) {
        var f = facing(p);
        String k = p.kind();
        int y = p.y() + 1, r = p.flat() - 4;
        String core = switch (k) { case "frost" -> "light_blue_stained_glass"; case "ember" -> "orange_stained_glass"; case "moss" -> "lime_stained_glass"; case "moon" -> "pink_stained_glass"; case "tide" -> "cyan_stained_glass"; case "sun" -> "yellow_stained_glass"; case "dragon" -> "red_stained_glass"; default -> "gray_stained_glass"; };
        String glow = switch (k) { case "frost", "tide" -> "sea_lantern"; case "moon" -> "pearlescent_froglight"; case "ember", "dragon" -> "shroomlight"; case "moss" -> "verdant_froglight"; default -> "ochre_froglight"; };
        String fire = k.equals("frost") ? "soul_campfire[lit=true]" : k.equals("moss") ? "verdant_froglight" : k.equals("moon") ? "pearlescent_froglight" : k.equals("tide") ? "soul_lantern" : "campfire[lit=true]";
        for (int u = -r; u <= r; u++) for (int v = -r; v <= r; v++) {
            double d = Math.hypot(u, v) + rnd(f.x(u, v), 3, f.z(u, v)) * 2.5;
            if (d > r) continue;
            c.take(f.x(u, v), f.z(u, v));
            if (d < r - 5 || rnd(f.x(u, v), 7, f.z(u, v)) < 0.5) foot(f.x(u, v), y - 1, f.z(u, v), stone(k, f.x(u, v), 1, f.z(u, v)));
        }
        // 문루: 아치 셋이 겹친 두꺼운 벽, 위로 갈수록 좁아진다
        for (int u = -13; u <= 13; u++) for (int v = 6; v <= 14; v++) for (int i = 0; i < 24; i++) {
            int au = Math.abs(u);
            double hole = Math.hypot(u, Math.max(0, i - 6));
            int wide = i < 11 ? 13 : i < 16 ? 9 : i < 21 ? 6 : 3;
            if (au > wide || (k.equals("moss") || k.equals("tide")) && i > 14 || i > 13 && v < 8 || i > 20 && v < 10) continue;
            if (hole < 4.6 && v < 12) {
                set(f, u, v, y + i, v == 10 ? core : v == 11 ? glow : "air");
                continue;
            }
            boolean rim = hole < 5.8 && v == 6;
            boolean broken = i > 12 && rnd(f.x(u, v), i, f.z(u, v)) < (k.equals("ash") || k.equals("moss") ? 0.28 : 0.05);
            if (broken) continue;
            if (v == 6 && au < 11 && au > 6 && i > 2 && i < 9 && au != 8) { set(f, u, v, y + i, "air"); continue; } // 벽감
            set(f, u, v, y + i, rim ? k.equals("ember") || k.equals("dragon") ? "gilded_blackstone" : k.equals("sun") ? "gold_block" : k.equals("frost") ? "blue_ice" : k.equals("moon") ? "chiseled_quartz_block" : k.equals("tide") ? "dark_prismarine" : "chiseled_stone_bricks" : stone(k, f.x(u, v), y + i, f.z(u, v)));
        }
        for (int e : new int[]{-1, 1}) {
            for (int i = 0; i < 17; i++) for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) // 문루 양옆 기둥
                if (i < 15 || a == 0 || b == 0) set(f, e * 15 + a, 8 + b, y + i, stone(k, f.x(e * 15 + a, 8 + b), y + i, f.z(e * 15 + a, 8 + b)));
            set(f, e * 15, 8, y + 17, glow);
            for (int n = 0; n < 3; n++) { // 들머리 기둥과 화로
                int v = 2 - n * 7, tall = k.equals("ash") || k.equals("moss") ? 4 + Continent.hash(n, e + 2, p.x()) % 6 : 8;
                if (Math.hypot(8, v) > r) continue;
                for (int i = 0; i < tall; i++) for (int a = 0; a < 2; a++) for (int b = 0; b < 2; b++) set(f, e * 8 + a * e, v - b, y + i, stone(k, f.x(e * 8 + a, v - b), y + i, f.z(e * 8 + a, v - b)));
                if (tall >= 7) set(f, e * 8, v, y + tall, fire);
                else set(f, e * 6, v, y, fire);
            }
        }
        switch (k) {
            case "ember" -> { for (int e : new int[]{-1, 1}) for (int u = 9; u <= 11; u++) for (int i = 0; i < 11; i++) set(f, e * u, 5, y + i, i == 0 ? "magma_block" : u == 10 ? "shroomlight" : "red_nether_bricks"); horns(f, y + 21, "polished_blackstone"); }
            case "frost" -> { for (int n = 0; n < 11; n++) { int u = -15 + n * 3, tall = 5 + Continent.hash(n, 9, 9) % 9; for (int i = 0; i < tall; i++) set(f, u + i / 5 * Integer.signum(u), 13, y + 12 - Math.abs(u) / 3 + i, i % 3 == 0 ? "blue_ice" : "packed_ice"); } }
            case "moss" -> { colossus(f, y); }
            case "moon" -> moonTails(f, y);
            case "tide" -> shipwreck(f, y);
            case "sun" -> sunTemple(f, y);
            case "dragon" -> dragonSkull(f, y);
            default -> { for (int n = 0; n < 5; n++) for (int i = 0; i < 2 + n % 3; i++) set(f, -10 + n * 5, 16 + n % 2, y + i, "polished_basalt"); }
        }
    }

    /** 문루 꼭대기에서 휘어 오르는 뿔 */
    private void horns(Frame f, int y, String m) {
        for (int e : new int[]{-1, 1}) for (int t = 0; t < 12; t++) for (int a = 0; a < Math.max(1, 3 - t / 4); a++)
            set(f, e * (4 + (int) Math.round(Math.sin(t / 7.0) * 7)) + a, 12, y - 6 + t, m);
    }

    /** 문루 뒤에 뜬 보름달과 부채처럼 펼쳐진 아홉 꼬리, 들머리의 붉은 기둥문 */
    private void moonTails(Frame f, int y) {
        for (int u = -8; u <= 8; u++) for (int i = -8; i <= 8; i++) {
            double d = Math.hypot(u, i);
            if (d <= 8.3) for (int v = 15; v <= 16; v++) set(f, u, v, y + 28 + i, d > 7.2 ? "smooth_quartz" : rnd(u, 41, i) < 0.16 ? "calcite" : "pearlescent_froglight");
        }
        for (int n = 0; n < 9; n++) { // 꼬리: 아래에서 모여 부풀다가 끝이 가늘어진다
            double a = (n - 4) * 0.33;
            for (int t = 0; t < 30; t++) {
                double bend = a * (1 + t / 60.0), thick = 0.6 + 2.0 * Math.sin(Math.PI * Math.min(1, (t + 3) / 32.0));
                double cu = Math.sin(bend) * t, ci = 8 + Math.cos(bend) * t;
                for (int p = -3; p <= 3; p++) for (int q = -3; q <= 3; q++) if (Math.hypot(p, q) <= thick)
                    set(f, (int) Math.round(cu) + p, 18 + Math.abs(n - 4) % 2, y + (int) Math.round(ci) + q, t > 23 ? "pink_wool" : t > 19 ? "pink_concrete_powder" : rnd(n, t, p + q) < 0.25 ? "white_wool" : "snow_block");
            }
        }
        for (int e : new int[]{-1, 1}) for (int i = 0; i < 11; i++) set(f, e * 5, -9, y + i, i == 0 ? "polished_blackstone" : "stripped_mangrove_log");
        for (int u = -7; u <= 7; u++) {
            set(f, u, -9, y + 11 + (Math.abs(u) == 7 ? 1 : 0), "polished_blackstone");
            if (Math.abs(u) < 7) set(f, u, -9, y + 10, "red_terracotta");
            if (Math.abs(u) < 6) set(f, u, -9, y + 8, "stripped_mangrove_log");
        }
    }

    /** 문루 위로 떠밀려 와 기운 채 걸린 난파선. 돛대는 꺾이고 옆구리에 구멍이 뚫렸다 */
    private void shipwreck(Frame f, int y) {
        for (int u = -19; u <= 17; u++) {
            double bow = Math.max(0, (u - 6) / 11.0), wide = 5.2 * Math.sqrt(Math.max(0, 1 - bow * bow));
            int base = y + 14 + (int) Math.round((u + 19) * 0.1) + (u > 10 ? (u - 10) / 2 : 0);
            for (int i = 0; i < 7; i++) {
                double half = wide * (0.45 + 0.55 * Math.min(1, i / 3.0));
                for (int s = -6; s <= 6; s++) {
                    if (Math.abs(s) > half) continue;
                    boolean side = Math.abs(s) + 1 > half, deck = i == 4, floor = i == 0;
                    if (!side && !deck && !floor) continue;
                    if (rnd(u, i, s) < 0.09 || Math.hypot(u + 4, (i - 3) * 1.6) < 3.2 && s < 0) continue; // 썩은 널과 뚫린 구멍
                    if (i == 6 && Math.floorMod(u, 3) == 0) continue;
                    set(f, u, 10 + s, base + i, i == 5 ? "stripped_spruce_wood" : rnd(u, 50 + i, s) < 0.18 ? "mossy_cobblestone" : i < 2 ? "dark_oak_planks" : "spruce_planks");
                }
            }
            if (u < -13) for (int s = -4; s <= 4; s++) for (int i = 7; i < 10; i++) if (Math.abs(s) == 4 || u == -19 || i == 9) if (rnd(u, 60 + i, s) > 0.14) set(f, u, 10 + s, base + i, i == 8 && s % 2 == 0 ? "glass" : "dark_oak_planks"); // 선미 방
        }
        for (int i = 0; i < 17; i++) { // 기운 돛대와 찢긴 돛
            int u = -2 - i / 4, h = y + 20 + i;
            set(f, u, 10, h, "stripped_dark_oak_log");
            if (i > 5 && i < 15) for (int s = -6; s <= 6; s++) if (s != 0 && rnd(s, 70, i) > 0.22 + (15 - i) * 0.05) set(f, u + 1, 10 + s, h, "white_wool");
            if (i == 15) for (int s = -7; s <= 7; s++) set(f, u, 10 + s, h, "dark_oak_planks");
        }
        for (int e : new int[]{-1, 1}) for (int i = 0; i < 9; i++) set(f, e * (10 + i % 2), 5, y + 14 - i, i == 8 ? "soul_lantern[hanging=true]" : "iron_chain"); // 늘어진 닻줄
    }

    /** 문루 위에 얹힌 거대한 용 머리뼈와 휘어 오른 뿔, 문 양옆을 짚은 발톱 */
    private void dragonSkull(Frame f, int y) {
        for (int u = -9; u <= 9; u++) for (int v = -2; v <= 15; v++) for (int i = 0; i < 13; i++) {
            int au = Math.abs(u);
            boolean brain = v >= 6 && Math.pow(au / 8.5, 4) + Math.pow((i - 7) / 6.0, 4) + Math.pow((v - 10.5) / 5.4, 4) <= 1;
            boolean snout = v < 7 && au <= 4 + v / 3 && i >= 3 && i <= 6 + v / 3;
            boolean teeth = v < 6 && i < 3 && i >= (v == -1 || v == 0 ? 0 : 1) && au == 4 + v / 3 && Math.floorMod(v, 2) == 0;
            if (!brain && !snout && !teeth) continue;
            boolean eye = v >= 5 && v <= 7 && i >= 7 && i <= 9 && au >= 3 && au <= 6, nose = v == -2 && au == 2 && i == 6;
            if (eye) { if (v == 7) set(f, u, v, y + 15 + i, "shroomlight"); continue; }
            double r = rnd(f.x(u, v), i, f.z(u, v));
            set(f, u, v, y + 15 + i, nose ? "blackstone" : teeth ? "quartz_block" : r < 0.6 ? "bone_block" : r < 0.8 ? "smooth_sandstone" : "calcite");
        }
        for (int e : new int[]{-1, 1}) {
            for (int t = 0; t < 22; t++) { // 뒤로 뻗다 위로 휘는 뿔
                int thick = t < 8 ? 3 : t < 15 ? 2 : 1, u = 5 + (int) Math.round(t * 0.45), v = 13 + (int) Math.round(Math.sin(t / 14.0) * 8), i = 25 + (int) Math.round(t * t / 34.0);
                for (int a = 0; a < thick; a++) for (int b = 0; b < thick; b++) for (int c = 0; c < thick; c++) set(f, e * (u + a), v + b, y + i + c, t > 18 ? "shroomlight" : "bone_block");
            }
            for (int n = 0; n < 3; n++) for (int t = 0; t < 8; t++) { // 바닥을 짚은 발톱
                int u = 11 + n * 3, v = 4 - t;
                set(f, e * u, v, y + (t < 3 ? 3 : t < 6 ? 2 : 1), t < 6 ? "obsidian" : "bone_block");
                if (t < 6) set(f, e * u, v, y + (t < 3 ? 2 : 1), "obsidian");
                if (t > 5) set(f, e * u, v, y, "bone_block");
            }
        }
    }

    /** 문루 뒤의 계단 신전과 꼭대기의 해, 들머리를 지키는 두 뱀 석상 */
    private void sunTemple(Frame f, int y) {
        for (int n = 0; n < 7; n++) for (int u = -(15 - n * 2); u <= 15 - n * 2; u++) for (int v = 13 + n; v <= 24 - n / 2; v++) for (int i = 0; i < 3; i++)
            set(f, u, v, y + n * 3 + i, i == 2 && (Math.abs(u) == 15 - n * 2 || v == 13 + n) ? "chiseled_red_sandstone" : stone("sun", f.x(u, v), y + n * 3 + i, f.z(u, v)));
        for (int u = -10; u <= 10; u++) for (int i = -10; i <= 10; i++) { // 해 원반과 햇살
            double d = Math.hypot(u, i), a = Math.atan2(i, u) / (Math.PI / 6);
            boolean ray = d > 6.6 && d <= 9.8 && Math.abs(a - Math.rint(a)) < 0.17;
            if (d <= 6.4 || ray) for (int v = 15; v <= 16; v++) set(f, u, v, y + 29 + i, d < 3.4 ? "shroomlight" : d < 4.5 ? "orange_terracotta" : "gold_block");
        }
        for (int e : new int[]{-1, 1}) { // 뱀 석상: 똬리, 세운 목, 펼친 후드
            for (int a = -2; a <= 2; a++) for (int b = -2; b <= 2; b++) for (int i = 0; i < 2; i++) if (Math.abs(a) + Math.abs(b) < 4 - i) set(f, e * 12 + a, -4 + b, y + i, "red_terracotta");
            for (int i = 2; i < 10; i++) for (int a = -1; a <= 1; a++) set(f, e * 12 + a, -4 + (i > 3 ? 0 : 1), y + i, a == 0 ? "smooth_sandstone" : "red_terracotta");
            for (int i = 6; i < 10; i++) for (int s : new int[]{-1, 1}) set(f, e * 12 + s * 2, -4, y + i, i == 7 ? "gold_block" : "cyan_terracotta");
            for (int a = -1; a <= 1; a++) for (int b = -3; b <= 0; b++) set(f, e * 12 + a, -4 + b, y + 10, b == -2 && a != 0 ? "shroomlight" : "red_terracotta");
            for (int a = -1; a <= 1; a++) set(f, e * 12 + a, -4, y + 11, "gold_block");
        }
    }

    /** 문루 뒤에 반쯤 묻힌 거상의 머리와 두 손 */
    private void colossus(Frame f, int y) {
        for (int u = -9; u <= 9; u++) for (int v = 13; v <= 24; v++) for (int i = 8; i < 32; i++) {
            double q = Math.pow(Math.abs(u) / 9.4, 4) + Math.pow(Math.abs(i - 19) / 12.5, 4) + Math.pow(Math.abs(v - 19) / 6.2, 4);
            if (q > 1) continue;
            int au = Math.abs(u);
            boolean eye = v < 15 && i >= 21 && i <= 22 && au >= 3 && au <= 5, socket = v < 15 && i >= 20 && i <= 23 && au >= 2 && au <= 6;
            set(f, u, v, y + i, eye ? "verdant_froglight" : socket && v < 14 ? "air" : i > 28 ? "moss_block" : stone("moss", f.x(u, v), y + i, f.z(u, v)));
        }
        for (int u = -7; u <= 7; u++) for (int i = 24; i <= 26; i++) set(f, u, 12, y + i, "stone_bricks");
        for (int i = 16; i < 24; i++) for (int u = -1; u <= 1; u++) set(f, u, 12, y + i, "cracked_stone_bricks");
        for (int e : new int[]{-1, 1}) for (int n = 0; n < 4; n++) for (int t = 0; t < 7; t++) // 문루를 짚은 손가락
            set(f, e * (15 + n * 2), 4 + (t > 3 ? 0 : 3 - t), y + (t > 3 ? 6 - t + 3 : 6 + t / 2), stone("moss", f.x(e * (15 + n * 2), t), t, f.z(e, n)));
    }

    // ── 이정표 ──

    /** 갈림길 (x, z) 옆에 선 기둥. to 는 가리키는 지명 */
    record Sign(int x, int y, int z, List<Place> to) {}

    /** 길에서 두 칸 떨어진 가장 가까운 마른 땅에 세운다 */
    static List<Sign> signs(Continent land) {
        var out = new ArrayList<Sign>();
        for (var s : land.signs) {
            int bx = 0, bz = 0;
            double best = 1e9;
            for (int a = -16; a <= 16; a++) for (int b = -16; b <= 16; b++) {
                int x = s.x() + a, z = s.z() + b;
                double d = Math.hypot(a, b);
                if (d >= best || land.zone(x, z) == Continent.Zone.ROAD || land.top(x, z) <= Continent.SEA) continue;
                boolean near = false, touching = false;
                for (int i = -2; i <= 2; i++) for (int j = -2; j <= 2; j++) if (land.zone(x + i, z + j) == Continent.Zone.ROAD) {
                    near = true;
                    touching |= Math.max(Math.abs(i), Math.abs(j)) == 1;
                }
                if (!near || touching) continue;
                best = d;
                bx = x;
                bz = z;
            }
            if (best < 1e9) out.add(new Sign(bx, land.top(bx, bz) + 1, bz, s.to().stream().map(land.places::get).toList()));
        }
        return out;
    }

    // ── 용뼈 마을 ──

    private static final Look BONE_RED = new Look("dark_oak_log", "stone_bricks", "calcite", "mangrove_stairs", "mangrove_planks", "cobblestone", "dark_oak");
    private static final Look BONE_GREEN = new Look("spruce_log", "cobblestone", "smooth_sandstone", "dark_prismarine_stairs", "dark_prismarine", "stone_bricks", "spruce");

    private void bone(double x, double y, double z) {
        int a = (int) Math.round(x), b = (int) Math.round(y), d = (int) Math.round(z);
        double r = rnd(a, b, d);
        set(a, b, d, r < 0.7 ? "bone_block" : r < 0.86 ? "smooth_sandstone" : "calcite");
    }

    /** 두 점을 잇는 뼈. 굵기는 r0 에서 r1 로 바뀐다 */
    private void boneLine(double[] a, double[] b, double r0, double r1) {
        double len = Math.sqrt(Math.pow(b[0] - a[0], 2) + Math.pow(b[1] - a[1], 2) + Math.pow(b[2] - a[2], 2));
        for (double t = 0; t <= len; t += 0.5) {
            double k = t / len, r = r0 + (r1 - r0) * k, x = a[0] + (b[0] - a[0]) * k, y = a[1] + (b[1] - a[1]) * k, z = a[2] + (b[2] - a[2]) * k;
            int e = (int) Math.ceil(r);
            for (int i = -e; i <= e; i++) for (int j = -e; j <= e; j++) for (int n = -e; n <= e; n++) if (i * i + j * j + n * n <= r * r) bone(x + i, y + j, z + n);
        }
    }

    /** 필드 보스의 제단: 평평한 싸움터에 문양을 깔고 둘레에 선돌을 세운다. 안쪽 반지름 20 은 비워 둔다 */
    private void altar(Place p) {
        int x = p.x(), z = p.z(), y = p.y() + 1;
        // 바닥의 바탕 셋, 문양, 선돌, 선돌의 무늬, 불빛
        var look = switch (p.id()) {
            case "boar_altar" -> new String[]{"mossy_cobblestone", "coarse_dirt", "cobblestone", "polished_andesite", "mossy_stone_bricks", "chiseled_stone_bricks", "campfire[lit=true]"};
            case "elder_altar" -> new String[]{"moss_block", "rooted_dirt", "podzol", "cherry_planks", "stripped_cherry_log", "chiseled_quartz_block", "pearlescent_froglight"};
            default -> new String[]{"cobbled_deepslate", "polished_deepslate", "tuff", "oxidized_copper", "deepslate_bricks", "chiseled_deepslate", "soul_campfire[lit=true]"};
        };
        Wilds.flatten(land, c, x, z, p.flat(), 4, p.y());
        for (int a = -21; a <= 21; a++) for (int b = -21; b <= 21; b++) {
            double d = Math.hypot(a, b), r = rnd(x + a, 5, z + b), turn = Math.atan2(b, a);
            if (d > 21 || d > 18.5 && r < 0.45) continue;
            boolean mark = Math.abs(d - 5.5) < 0.6 || Math.abs(d - 17) < 0.6 || d < 1.6
                    || d > 6 && d < 16.5 && Math.abs(Math.sin(turn * 3 + (p.id().equals("elder_altar") ? d * 0.16 : 0))) * d < 1.3; // 여섯 갈래. 벚나무 제단은 휘어 돈다
            if (!mark && r > 0.72) continue;
            set(x + a, y - 1, z + b, mark ? look[3] : look[r < 0.36 ? 0 : r < 0.56 ? 1 : 2]);
        }
        for (int n = 0; n < 12; n++) {
            double a = Math.PI * n / 6 + 0.26;
            int px = x + (int) Math.round(Math.cos(a) * 22.5), pz = z + (int) Math.round(Math.sin(a) * 22.5), tall = n % 3 == 0 ? 8 : 3 + Continent.hash(px, 3, pz) % 4;
            for (int i = -1; i < tall; i++) for (int e = 0; e < 2; e++) for (int g = 0; g < 2; g++) if (i < tall - 1 || e + g < 2 && rnd(px + e, i, pz + g) < 0.7) set(px + e, y + i, pz + g, i == tall / 2 ? look[5] : look[4]);
            if (n % 3 == 0) set(px, y + tall, pz, look[6]);
        }
    }

    /** 바람 활터: 서쪽 마루에서 동쪽의 과녁 세 줄을 쏜다. 자리의 숫자는 Archery 와 맞춘다 */
    private void range(Place p) {
        int x = p.x(), z = p.z(), y = p.y() + 1;
        Wilds.flatten(land, c, x, z, p.flat(), 4, p.y());
        // 과녁 마당: 줄마다 결이 다른 흙
        for (int a = -13; a <= 19; a++) for (int b = -9; b <= 9; b++) {
            double r = rnd(x + a, 11, z + b);
            set(x + a, y - 1, z + b, a % 5 == 0 && r < 0.7 ? "dirt_path" : r < 0.16 ? "coarse_dirt" : r < 0.24 ? "moss_block" : "grass_block");
        }
        // 둘째, 셋째 줄의 턱
        for (int b = -8; b <= 8; b++) for (int a = 6; a <= 19; a++) {
            boolean edge = a == 6 || a == 16;
            set(x + a, y, z + b, edge ? "stripped_spruce_log[axis=z]" : "grass_block");
            if (a >= 16) set(x + a, y + 1, z + b, edge ? "stripped_spruce_log[axis=z]" : "grass_block");
        }
        // 화살을 받는 짚더미 벽
        for (int b = -9; b <= 9; b++) for (int i = 0; i < 6; i++) {
            boolean post = Math.abs(b) % 4 == 1;
            set(x + 20, y + i, z + b, post ? "spruce_log" : "hay_block[axis=x]");
            if (i == 5) set(x + 20, y + 6, z + b, "spruce_slab[type=bottom]");
        }
        // 옆 울타리와 깃대. 깃발은 Archery 가 단다
        for (int a = -13; a <= 19; a++) for (int e : new int[]{-1, 1}) set(x + a, y, z + e * 9, a % 4 == 0 ? "spruce_log" : "spruce_fence");
        for (int e : new int[]{-1, 1}) {
            for (int i = 1; i <= 5; i++) set(x - 4, y + i, z + e * 9, "spruce_fence");
            for (int a : new int[]{4, 12}) set(x + a, y + 1, z + e * 9, "lantern[hanging=false]");
        }
        // 마루: 앞에는 낮은 난간, 뒤는 트여 있다
        for (int a = -21; a <= -14; a++) for (int b = -8; b <= 8; b++) set(x + a, y - 1, z + b, a == -14 || a == -21 || Math.abs(b) == 8 ? "stripped_spruce_log[axis=" + (Math.abs(b) == 8 ? "x" : "z") + "]" : "spruce_planks");
        for (int b = -8; b <= 8; b++) set(x - 13, y, z + b, "spruce_fence");
        for (int a : new int[]{-21, -14}) for (int b : new int[]{-8, 0, 8}) {
            if (a == -14 && b == 0) continue; // 쏘는 앞은 기둥을 세우지 않는다
            for (int i = 0; i < 5; i++) set(x + a, y + i, z + b, "stripped_spruce_log[axis=y]");
        }
        for (int b = -9; b <= 9; b++) for (int a = -23; a <= -12; a++) { // 가운데가 높은 맞배지붕
            int rise = Math.min(a + 23, -12 - a) / 2;
            set(x + a, y + 5 + rise, z + b, Math.abs(b) == 9 ? "dark_oak_planks" : (a + 23) % 2 == 0 ^ a > -18 ? "dark_oak_slab[type=bottom]" : "dark_oak_slab[type=top]");
        }
        for (int b : new int[]{-5, 5}) set(x - 18, y + 6, z + b, "lantern[hanging=true]");
        for (int b : new int[]{-7, 7}) set(x - 20, y, z + b, b < 0 ? "hay_block[axis=y]" : "fletching_table");
    }

    /** 서쪽을 보고 엎드린 용의 뼈 속에 들어선 마을. 벌린 입이 들머리이고, 등뼈 위로 다리가 지난다 */
    private void bones(Place p) {
        int x = p.x(), z = p.z(), y = p.y() + 1, back = y + 17;
        Wilds.flatten(land, c, x, z, 30, 5, p.y());
        for (int a = -36; a <= 34; a++) for (int b = -12; b <= 12; b++) { // 입에서 꼬리까지 뻗은 길과 가운데 마당
            double edge = rnd(x + a, 6, z + b) * 1.4;
            if (Math.abs(b) > 2 + edge && Math.hypot(a - 4, b * 0.8) > 6 + edge) continue;
            double r = rnd(x + a, 7, z + b);
            if (land.zone(x + a, z + b) != Continent.Zone.ROAD && Math.abs(a) < 31) set(x + a, y - 1, z + b, r < 0.45 ? "dirt_path" : r < 0.75 ? "gravel" : "coarse_dirt");
        }
        // 갈비뼈 사이의 집. 길 양쪽으로 마주 본다
        int[] ribs = {-14, -1, 12, 25};
        for (int n = 0; n < 6; n++) {
            int side = n % 2 == 0 ? 1 : -1;
            house(new Frame(x - 7 + n / 2 * 13, z + side * 4, 0, -side), 9, 7, 1, y, (n + n / 2) % 2 == 0 ? BONE_RED : BONE_GREEN, 13 + n * 3);
        }
        for (int rib : ribs) for (int side : new int[]{-1, 1}) {
            for (double a = 0; a <= 1.12; a += 0.02) { // 등에서 바깥으로 벌어져 땅에 꽂힌다. 끝은 안으로 휜다
                double t = a * Math.PI / 2, out = Math.sin(t) * 14.5, up = Math.max(-2, Math.cos(t) * 17);
                for (int w = 0; w < 2; w++) for (int h = 0; h < 2; h++) if (a < 0.9 || w == 0) bone(x + rib + w, y + up - h, z + side * out);
            }
            set(x + rib, y + 9, z + side * 11, "iron_chain[axis=y]");
            set(x + rib, y + 8, z + side * 11, "lantern[hanging=true]");
        }
        // 등뼈: 목에서 솟아 갈비 위를 지나 꼬리로 내려간다
        boneLine(new double[]{x - 20, y + 11, z}, new double[]{x - 15, back - 1, z}, 1.7, 1.7);
        boneLine(new double[]{x - 15, back - 1, z}, new double[]{x + 26, back - 1, z}, 1.6, 1.6);
        boneLine(new double[]{x + 26, back - 1, z}, new double[]{x + 31, y + 8, z}, 1.6, 1.3);
        boneLine(new double[]{x + 31, y + 8, z}, new double[]{x + 34, y, z + 3}, 1.3, 0.9);
        for (int a = -12; a <= 28; a += 4) for (int e : new int[]{-1, 1}) for (int i = 0; i < 2; i++) bone(x + a, back - 1 - i, z + e * (2 + i)); // 옆돌기
        // 등뼈 위 다리
        for (int a = -15; a <= 26; a++) for (int b = -1; b <= 1; b++) set(x + a, back + 1, z + b, rnd(x + a, 8, z + b) < 0.8 ? "spruce_planks" : "stripped_spruce_log[axis=z]");
        for (int a = -15; a <= 26; a++) for (int e : new int[]{-2, 2}) {
            set(x + a, back + 1, z + e, "spruce_slab[type=top]");
            set(x + a, back + 2, z + e, "spruce_fence");
            if (Math.floorMod(a, 8) == 0) set(x + a, back + 3, z + e, "lantern[hanging=false]");
        }
        for (int e : new int[]{-15, 26}) for (int b = -1; b <= 1; b++) set(x + e, back + 2, z + b, "spruce_fence");
        // 망루: 남쪽 사다리로 올라 다리로 건너간다
        int tx = x + 5, tz = z + 21;
        tower(tx, tz, 3, y, 19, false, null, "smooth_sandstone");
        for (int i = 0; i < 19; i++) {
            set(tx, y + i, tz + 3, "stone_bricks");
            set(tx, y + i, tz + 4, "ladder[facing=south]");
        }
        set(tx, y + 19, tz, "campfire[lit=true]");
        for (int b = z + 2; b <= tz - 3; b++) for (int a = -2; a <= 2; a++) {
            if (Math.abs(a) < 2) set(tx + a, back + 1, b, "spruce_planks");
            else {
                if (b == z + 2) continue;
                set(tx + a, back + 1, b, "spruce_slab[type=top]");
                set(tx + a, back + 2, b, "spruce_fence");
            }
        }
        for (int a = -1; a <= 1; a++) { // 난간을 터서 잇는다
            set(tx + a, back + 2, z + 2, "air");
            set(tx + a, back + 3, z + 2, "air");
            set(tx + a, back + 2, tz - 3, "air");
        }
        // 날개뼈: 어깨에서 솟은 팔과 땅으로 늘어진 손가락
        for (int side : new int[]{-1, 1}) {
            double[] elbow = {x - 11, y + 26, z + side * 14};
            boneLine(new double[]{x - 9, back, z + side * 2}, elbow, 1.4, 1.1);
            for (int[] tip : new int[][]{{-22, 18}, {-14, 25}, {-3, 26}}) boneLine(elbow, new double[]{x + tip[0], y - 1, z + side * tip[1]}, 0.9, 0.6);
        }
        skull(x - 19, y, z);
        // 등에서 늘어뜨린 빛나는 심장
        for (int i = 0; i < 4; i++) set(x + 5, back - 3 - i, z, "iron_chain[axis=y]");
        String[] heart = {".##.##.", "#######", "#######", ".#####.", "..###..", "...#..."};
        for (int i = 0; i < heart.length; i++) for (int b = 0; b < 7; b++) for (int a = -1; a <= 1; a++) {
            if (heart[i].charAt(b) != '#') continue;
            boolean rim = i == 0 || b == 0 || b == 6 || i + 1 == heart.length || heart[i + 1].charAt(b) != '#';
            if (a != 0 && rim) continue;
            set(x + 5 + a, back - 7 - i, z + b - 3, a == 0 && !rim ? "shroomlight" : "red_stained_glass");
        }
        set(x + 5, back - 7, z, "iron_chain[axis=y]");
        // 마당의 좌판과 가로등
        for (int e : new int[]{-1, 1}) {
            for (int a = -1; a <= 1; a++) {
                set(x + 15 + a, y, z + e * 24, a == 0 ? "barrel[facing=up]" : "hay_block");
                set(x - 6 + a, y, z + e * 20, a == 0 ? "composter" : "barrel[facing=up]");
            }
            for (int a : new int[]{-16, 22}) if (!c.taken(x + a, z + e * 5) || c.get(x + a, y, z + e * 5) == null) lamp(x + a, y, z + e * 5, "dark_oak_fence");
        }
        for (int[] t : new int[][]{{20, -21}, {24, 17}, {6, -23}, {-20, 24}}) Continent.broad(this::soft, x + t[0], y, z + t[1], "cherry", 6, 3.4, Continent.hash(x + t[0], 9, z + t[1]));
        for (int a = -29; a <= 29; a++) for (int b = -29; b <= 29; b++) { // 남은 풀밭
            double r = rnd(x + a, 11, z + b);
            if (Math.hypot(a, b) > 29 || r > 0.22 || c.get(x + a, y, z + b) != null) continue;
            var under = c.get(x + a, y - 1, z + b);
            if (under == null || under.getMaterial().name().equals("GRASS_BLOCK")) if (land.zone(x + a, z + b) != Continent.Zone.ROAD) set(x + a, y, z + b, r < 0.16 ? "short_grass" : r < 0.19 ? "poppy" : "azure_bluet");
        }
    }

    /** 서쪽으로 입을 벌린 용의 머리뼈. (x, z) 는 뒤통수, 아래턱 사이로 걸어 들어간다 */
    private void skull(int x, int y, int z) {
        for (int t = 0; t <= 15; t++) { // t = 주둥이 끝에서 뒤로
            int px = x - 15 + t;
            double half = t < 9 ? 3.6 + t * 0.22 : 7.4 - Math.max(0, t - 13) * 0.8, roof = t < 9 ? 9 + t * 0.35 : 14 - Math.max(0, t - 13) * 0.8;
            for (int b = -8; b <= 8; b++) {
                double k = Math.abs(b) / half;
                if (k > 1.02) continue;
                for (int i = 6; i <= roof - k * k * 3; i++) {
                    boolean eye = t >= 9 && t <= 12 && i >= 8 && i <= 10 && Math.abs(b) >= 5, nose = t == 1 && Math.abs(b) == 2 && i >= 8;
                    if (eye) set(px, y + i, z + b, Math.abs(b) == 5 ? "shroomlight" : "air");
                    else if (nose) set(px, y + i, z + b, "black_concrete");
                    else bone(px, y + i, z + b);
                }
            }
            int e = (int) Math.round(Math.min(half, 6.4));
            for (int s : new int[]{-1, 1}) {
                for (int i = 0; i <= (t > 12 ? 6 : t > 9 ? 2 : 1); i++) bone(px, y + i, z + s * e); // 아래턱
                bone(px, y, z + s * (e + 1));
                if (t > 10 || t % 2 != 0) continue;
                int fang = t == 2 ? 3 : 2; // 윗니와 아랫니가 어긋나게
                for (int i = 1; i <= fang; i++) set(px, y + 6 - i, z + s * e, i == fang ? "pointed_dripstone[vertical_direction=down,thickness=tip]" : "quartz_block");
                if (t < 10) set(px + 1, y + 2, z + s * e, "quartz_block");
            }
        }
        for (int s : new int[]{-1, 1}) { // 뒤로 휘어 오르는 뿔
            boneLine(new double[]{x - 3, y + 12, z + s * 5}, new double[]{x + 3, y + 17, z + s * 9}, 1.6, 1.3);
            boneLine(new double[]{x + 3, y + 17, z + s * 9}, new double[]{x + 6, y + 24, z + s * 10}, 1.2, 0.6);
            boneLine(new double[]{x - 1, y + 8, z + s * 7}, new double[]{x + 4, y + 8, z + s * 11}, 1.1, 0.6);
        }
    }

    // ── 길가 등불 ──

    private void lamps() {
        for (var road : land.roads) for (int n = 1; n < road.size(); n++) {
            var a = road.get(n - 1);
            var b = road.get(n);
            double len = Math.hypot(b[0] - a[0], b[1] - a[1]);
            for (double t = 16; t < len; t += 34) for (int s = 4; s < 14; s++) { // 길은 조금 구불거리므로 길 바로 옆 칸을 찾는다
                int x = (int) Math.round(a[0] + (b[0] - a[0]) * t / len - (b[1] - a[1]) / len * s), z = (int) Math.round(a[1] + (b[1] - a[1]) * t / len + (b[0] - a[0]) / len * s);
                if (land.zone(x, z) == Continent.Zone.ROAD || land.zone(x, z) == Continent.Zone.CITY || c.taken(x, z)) continue;
                if (land.zone(x + 1, z) != Continent.Zone.ROAD && land.zone(x - 1, z) != Continent.Zone.ROAD && land.zone(x, z + 1) != Continent.Zone.ROAD && land.zone(x, z - 1) != Continent.Zone.ROAD) continue;
                if (land.top(x, z) > Continent.SEA) lamp(x, land.top(x, z) + 1, z, "spruce_fence");
                break;
            }
        }
    }
}
