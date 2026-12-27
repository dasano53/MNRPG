package kr.jhrpg.plugin;

import kr.jhrpg.plugin.Continent.Zone;
import kr.jhrpg.plugin.Landmarks.Frame;
import org.bukkit.block.data.BlockData;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;

/**
 * 길과 마을 사이 빈 들판의 볼거리: 풍차, 망루, 무너진 탑, 연못, 거대한 뼈처럼 멀리서도 보이는 중간 크기 구조물.
 * 다른 것을 다 그린 뒤 72칸 격자마다 빈자리를 찾아 하나씩 놓는다. 비탈이면 터를 고르고 둘레를 완만하게 잇는다.
 */
final class Wilds {
    /** 들어서면 이름을 띄우는 자리 */
    record Site(String name, int x, int y, int z, int r) {}

    private interface Work { void draw(Frame f, int y, int seed, Zone zone); }

    private record Kind(String name, int r, Work work) {}

    private static final int GRID = 72, SLOPE = 4;

    private final Continent land;
    private final Canvas c;
    private final Landmarks marks;
    private final List<Site> sites = new ArrayList<>();

    Wilds(Continent land, Canvas c, Landmarks marks) {
        this.land = land;
        this.c = c;
        this.marks = marks;
    }

    private Kind[] kinds(Zone zone) {
        var tower = new Kind("무너진 탑", 6, this::ruinedTower);
        var circle = new Kind("선돌 터", 6, this::stoneCircle);
        var sword = new Kind("거인의 검", 4, this::giantSword);
        var bones = new Kind("거수의 뼈", 8, this::skeleton);
        var watch = new Kind("망루", 4, this::watchtower);
        var arch = new Kind("바위 문", 7, this::arch);
        var obelisk = new Kind("사슬 비석", 5, this::obelisk);
        return switch (zone) {
            case PLAINS -> new Kind[]{new Kind("언덕 풍차", 7, this::windmill), new Kind("외딴 농가", 8, this::farmstead), new Kind("물새 연못", 8, this::pond), watch, circle, new Kind("천년 참나무", 5, this::giantTree), sword, tower};
            case FOREST -> new Kind[]{new Kind("사냥꾼 오두막", 7, this::lodge), new Kind("숲속 연못", 8, this::pond), new Kind("옛 묘지", 6, this::graveyard), new Kind("숲의 어른나무", 5, this::giantTree), tower, circle};
            case PINE -> new Kind[]{new Kind("벌목장", 7, this::lumberCamp), watch, new Kind("산지기 오두막", 7, this::lodge), circle, new Kind("고원 연못", 8, this::pond), tower};
            case SNOW, CRYSTAL -> new Kind[]{new Kind("얼음집", 5, this::igloo), new Kind("얼어붙은 못", 8, this::pond), bones, obelisk, new Kind("얼음 문", 7, this::arch), tower};
            case ROCK, GRAVEL -> new Kind[]{new Kind("버려진 갱도", 6, this::adit), watch, arch};
            case ASH, MAGMA -> new Kind[]{obelisk, new Kind("용암 웅덩이", 8, this::pond), sword, bones, tower, arch};
            case CANYON -> new Kind[]{arch, new Kind("오아시스", 8, this::pond), new Kind("모래 신전 터", 7, this::temple), bones, obelisk};
            case CHERRY -> new Kind[]{new Kind("붉은 문 사당", 7, this::torii), new Kind("달빛 연못", 8, this::pond), new Kind("찻집", 7, this::lodge), new Kind("신목 벚나무", 5, this::giantTree)};
            case MOSS -> new Kind[]{new Kind("버섯 고리", 7, this::mushroomRing), new Kind("잠든 석상", 5, this::stoneHead), new Kind("이끼 신전 터", 7, this::temple), new Kind("늪가 연못", 8, this::pond), tower};
            case BEACH -> new Kind[]{new Kind("난파선", 8, this::shipwreck), new Kind("어부의 오두막", 7, this::lodge)};
            default -> new Kind[0];
        };
    }

    List<Site> build() {
        var used = new HashMap<String, Integer>();
        for (int gx = -14; gx < 14; gx++) for (int gz = -8; gz < 8; gz++) {
            for (int n = 0; n < 14; n++) {
                int x = gx * GRID + 8 + hash(gx, 200 + n, gz) % (GRID - 16), z = gz * GRID + 8 + hash(gx, 230 + n, gz) % (GRID - 16);
                var kinds = kinds(land.zone(x, z));
                if (kinds.length == 0) continue;
                Arrays.sort(kinds, Comparator.comparingInt(q -> used.getOrDefault(q.name, 0))); // 덜 지은 것부터
                var k = kinds[n / 3 % kinds.length];
                int y = level(x, z, k.r);
                if (y < 0) continue;
                int side = hash(gx, 260, gz) % 4;
                k.work.draw(new Frame(x, z, side == 0 ? 1 : side == 1 ? -1 : 0, side == 2 ? 1 : side == 3 ? -1 : 0), y, hash(gx, 261, gz), land.zone(x, z));
                tufts(x, z, k.r + SLOPE, y);
                used.merge(k.name, 1, Integer::sum);
                sites.add(new Site(k.name, x, y, z, k.r));
                break;
            }
        }
        return sites;
    }

    // ── 터 ──

    /** 반지름 r 자리를 평평하게 고르고 발 디디는 높이를 돌려준다. 자리가 없으면 -1 */
    private int level(int x, int z, int r) {
        int far = r + SLOPE, low = 999, high = 0, sum = 0, count = 0;
        var here = land.zone(x, z);
        int floor = here == Zone.BEACH ? Continent.SEA - 4 : Continent.SEA, steep = here == Zone.ROCK || here == Zone.GRAVEL ? 9 : 6; // 바닷가는 물에 걸쳐도 된다
        for (var p : land.places.values()) if (!p.kind().equals("bones") && Math.hypot(x - p.x(), z - p.z()) < p.flat() + far + 10) return -1;
        for (var s : land.fields()) if (Math.hypot(x - s[0], z - s[1]) < s[2] + far + 8) return -1;
        for (var q : land.ferries.values()) if (Math.hypot(x - q.x(), z - q.z()) < far + 12) return -1;
        for (int a = -far; a <= far; a++) for (int b = -far; b <= far; b++) {
            if (Math.hypot(a, b) > far) continue;
            var zone = land.zone(x + a, z + b);
            int top = land.top(x + a, z + b);
            if (zone == Zone.ROAD || zone == Zone.FARM || zone == Zone.CITY || zone == Zone.MAGMA || top < floor || c.taken(x + a, z + b)) return -1;
            low = Math.min(low, top);
            high = Math.max(high, top);
            sum += top;
            count++;
        }
        if (high - low > steep) return -1;
        int flat = Math.max(Continent.SEA, Math.round(sum / (float) count));
        flatten(land, c, x, z, r, SLOPE, flat);
        return flat + 1;
    }

    /** 반지름 r 까지 높이 flat 으로 고르고, 거기서 slope 칸에 걸쳐 둘레 땅과 잇는다. 길은 건드리지 않는다 */
    static void flatten(Continent land, Canvas c, int x, int z, int r, int slope, int flat) {
        int far = r + slope;
        for (int a = -far; a <= far; a++) for (int b = -far; b <= far; b++) {
            double d = Math.hypot(a, b);
            if (d > far) continue;
            int px = x + a, pz = z + b, top = land.top(px, pz), to = d <= r ? flat : (int) Math.round(flat + (top - flat) * (d - r) / (slope + 1));
            var zone = land.zone(px, pz);
            if (zone == Zone.ROAD) continue;
            c.take(px, pz);
            for (int i = top; i < to; i++) c.set(px, i, pz, Canvas.data(land.below(zone, px, i, pz)));
            for (int i = to + 1; i <= top; i++) c.set(px, i, pz, i <= Continent.SEA ? "water" : "air");
            if (to != top) c.set(px, to, pz, Canvas.data(land.surface(zone, px, to, pz)));
        }
    }

    /** 고른 터에는 나무와 풀이 자라지 않으니, 남은 풀밭에 풀을 다시 심는다 */
    private void tufts(int x, int z, int far, int y) {
        for (int a = -far; a <= far; a++) for (int b = -far; b <= far; b++) {
            int px = x + a, pz = z + b, r = hash(px, 262, pz) % 100;
            if (Math.hypot(a, b) > far || r > 34) continue;
            for (int i = y - 5; i <= y + 5; i++) { // 땅을 고쳐 그리지 않은 칸은 원래 땅을 본다
                var there = ground(px, i, pz);
                if (there == null || !there.getMaterial().name().equals("GRASS_BLOCK")) continue;
                var over = c.get(px, i + 1, pz);
                if (over == null && i >= land.top(px, pz) || over != null && over.getMaterial().isAir()) set(px, i + 1, pz, r < 26 ? "short_grass" : r < 30 ? "fern" : r < 32 ? "bush" : "oxeye_daisy");
                break;
            }
        }
    }

    private BlockData ground(int x, int y, int z) {
        var drawn = c.get(x, y, z);
        return drawn != null || y != land.top(x, z) ? drawn : Canvas.data(land.surface(land.zone(x, z), x, y, z));
    }

    // ── 붓 ──

    private static int hash(int x, int y, int z) { return Continent.hash(x, y, z); }

    private void set(int x, int y, int z, String spec) { c.set(x, y, z, spec); }

    private void set(Frame f, int u, int v, int y, String spec) { c.set(f.x(u, v), y, f.z(u, v), spec); }

    private static String of(int seed, String... from) { return from[Math.floorMod(seed, from.length)]; }

    private static String along(Frame f) { return f.fx() == 0 ? "z" : "x"; }

    private static String across(Frame f) { return f.fx() == 0 ? "x" : "z"; }

    /** 그 땅의 돌 */
    private static String rock(Zone zone, int h) {
        return switch (zone) {
            case SNOW, CRYSTAL -> of(h, "packed_ice", "packed_ice", "blue_ice", "snow_block");
            case ASH, MAGMA -> of(h, "blackstone", "basalt", "smooth_basalt", "deepslate");
            case CANYON -> of(h, "red_sandstone", "smooth_red_sandstone", "terracotta", "orange_terracotta");
            case MOSS, FOREST, PINE -> of(h, "mossy_cobblestone", "cobblestone", "stone", "moss_block");
            default -> of(h, "stone", "andesite", "cobblestone", "stone");
        };
    }

    /** 그 땅의 벽돌. 끝에 _stairs, _slab, _wall 을 붙일 수 있는 이름 */
    private static String brick(Zone zone) {
        return switch (zone) {
            case ASH, MAGMA -> "polished_blackstone_brick";
            case CANYON -> "red_sandstone";
            case SNOW, CRYSTAL -> "deepslate_brick";
            case MOSS, FOREST, PINE -> "mossy_stone_brick";
            default -> "stone_brick";
        };
    }

    private static String masonry(Zone zone, int h) {
        return switch (zone) {
            case ASH, MAGMA -> of(h, "polished_blackstone_bricks", "polished_blackstone_bricks", "cracked_polished_blackstone_bricks", "blackstone");
            case CANYON -> of(h, "cut_red_sandstone", "red_sandstone", "red_sandstone", "smooth_red_sandstone");
            case SNOW, CRYSTAL -> of(h, "deepslate_bricks", "cracked_deepslate_bricks", "deepslate_tiles", "packed_ice");
            case MOSS, FOREST, PINE -> of(h, "mossy_stone_bricks", "stone_bricks", "cracked_stone_bricks", "mossy_cobblestone");
            default -> of(h, "stone_bricks", "stone_bricks", "cracked_stone_bricks", "mossy_stone_bricks");
        };
    }

    // ── 사람이 살거나 일하는 곳 ──

    private void windmill(Frame f, int y, int seed, Zone zone) {
        for (int i = -1; i < 13; i++) {
            double r = 3.9 - Math.max(0, i) * 0.11;
            for (int u = -4; u <= 4; u++) for (int v = -4; v <= 4; v++) {
                double d = Math.hypot(u, v);
                if (d > r) continue;
                boolean shell = d > r - 1.15;
                set(f, u, v, y + i, i < 0 ? "cobblestone" : !shell ? i == 6 ? "spruce_planks" : i == 5 && u == 0 && v == 0 ? "lantern[hanging=true]" : "air"
                        : i < 3 ? hash(u, i, v) % 3 == 0 ? "stone" : "cobblestone" : i % 5 == 4 ? "stripped_spruce_log[axis=y]" : (i == 5 || i == 10) && (u == 0 || v == 0) ? "glass_pane" : "calcite");
            }
        }
        for (int i = 0; i < 5; i++) for (int u = -4; u <= 4; u++) for (int v = -4; v <= 4; v++) if (Math.hypot(u, v) <= 3.7 - i * 0.85) set(f, u, v, y + 13 + i, "dark_oak_planks");
        for (int i = 0; i < 2; i++) set(f, 0, -4, y + i, "air");
        for (int i = 0; i < 2; i++) set(f, 0, -3, y + i, "spruce_door[half=" + (i == 0 ? "lower" : "upper") + ",facing=" + f.back() + "]");
        for (int v = -5; v <= -2; v++) set(f, 0, v, y + 11, "dark_oak_log[axis=" + along(f) + "]");
        for (int[] d : new int[][]{{1, 1}, {-1, 1}, {-1, -1}, {1, -1}}) for (int t = 1; t <= 7; t++) { // 날개 네 장
            set(f, d[0] * t, -5, y + 11 + d[1] * t, "spruce_fence");
            if (t < 2) continue;
            for (int w = 1; w <= 2; w++) set(f, d[0] * t - d[1] * w, -5, y + 11 + d[1] * t + d[0] * w, w == 2 && t % 2 == 0 ? "spruce_fence" : "white_wool");
        }
        for (int[] q : new int[][]{{5, 0, 0}, {5, 1, 0}, {5, 0, 1}, {-5, 1, 0}, {-5, 2, 0}}) set(f, q[0], q[1], y + q[2], q[0] > 0 ? "hay_block" : "barrel[facing=up]");
    }

    private void farmstead(Frame f, int y, int seed, Zone zone) {
        marks.house(new Frame(f.x(0, 0), f.z(0, 0), f.fx(), f.fz()), 9, 7, 1, y, Landmarks.HILL, seed / 4 * 4);
        String crop = of(seed, "wheat[age=7]", "carrots[age=7]", "potatoes[age=7]");
        for (int e : new int[]{-1, 1}) for (int u = 1; u <= 6; u++) for (int v = -6; v <= -2; v++) {
            if (Math.hypot(u, v) > 8.4) continue;
            boolean rim = u == 1 || u == 6 || v == -6 || v == -2;
            if (rim) { if (u > 1 && v == -6 || u == 6) set(f, e * u, v, y, "oak_fence"); continue; }
            boolean wet = v == -4 && u == 3;
            set(f, e * u, v, y - 1, wet ? "water" : "farmland[moisture=7]");
            if (!wet) set(f, e * u, v, y, crop);
        }
        for (int v = -8; v < 0; v++) set(f, 0, v, y - 1, "dirt_path");
        set(f, 6, 2, y, "hay_block");
        set(f, 6, 3, y, "hay_block");
        set(f, 6, 3, y + 1, "hay_block");
        set(f, -6, 2, y, "composter[level=6]");
    }

    /** 숲·고원·벚꽃·바닷가마다 재료가 다른 외딴집 */
    private void lodge(Frame f, int y, int seed, Zone zone) {
        var look = zone == Zone.BEACH ? Landmarks.HARBOR : zone == Zone.CHERRY ? Landmarks.TEA : Landmarks.HILL;
        marks.house(new Frame(f.x(1, -1), f.z(1, -1), f.fx(), f.fz()), 7, 7, 1, y, look, seed / 4 * 4);
        for (int v = -6; v < -1; v++) set(f, 1, v, y - 1, zone == Zone.BEACH ? "spruce_planks" : "gravel");
        if (zone == Zone.CHERRY) { // 평상과 석등
            for (int u = -5; u <= -4; u++) for (int v = -3; v <= -1; v++) set(f, u, v, y, v == -2 ? "red_carpet" : "cherry_slab");
            for (int u = -5; u <= -4; u++) set(f, u, -2, y, "cherry_slab");
            for (int e : new int[]{-1, 3}) { set(f, e, -6, y, "stone_brick_wall"); set(f, e, -6, y + 1, "chiseled_stone_bricks"); set(f, e, -6, y + 2, "lantern[hanging=false]"); }
            return;
        }
        if (zone == Zone.BEACH) { // 뒤집어 둔 조각배와 그물
            for (int v = -4; v <= 0; v++) { set(f, -5, v, y, v == -4 || v == 0 ? "spruce_slab" : "spruce_planks"); if (v > -4 && v < 0) set(f, -4, v, y, "spruce_stairs[facing=" + f.left() + "]"); }
            for (int v : new int[]{2, 5}) for (int i = 0; i < 3; i++) set(f, -5, v, y + i, "spruce_fence");
            for (int v = 3; v < 5; v++) { set(f, -5, v, y + 2, "spruce_fence"); set(f, -5, v, y + 1, "cobweb"); }
            return;
        }
        set(f, -4, -4, y, "campfire[lit=true]");
        for (int e : new int[]{-1, 1}) set(f, -4 + e * 2, -4, y, "stripped_spruce_log[axis=" + along(f) + "]");
        for (int v = 1; v <= 5; v += 4) for (int i = 0; i < 3; i++) set(f, -5, v, y + i, "spruce_fence"); // 가죽 말리는 틀
        for (int v = 2; v <= 4; v++) { set(f, -5, v, y + 2, "spruce_fence"); if (v != 3) set(f, -5, v, y + 1, "brown_wool"); }
        for (int n = 0; n < 6; n++) set(f, 6, n % 3, y + n / 3, "spruce_log[axis=" + across(f) + "]");
    }

    private void watchtower(Frame f, int y, int seed, Zone zone) {
        int tall = 9;
        for (int e : new int[]{-2, 2}) for (int g : new int[]{-2, 2}) {
            set(f, e, g, y - 1, "cobblestone");
            for (int i = 0; i < tall + 4; i++) set(f, e, g, y + i, i < tall ? "stripped_spruce_log" : "spruce_fence");
        }
        for (int i : new int[]{3, 6}) for (int t = -1; t <= 1; t++) for (int g : new int[]{-2, 2}) {
            set(f, t, g, y + i, "spruce_log[axis=" + across(f) + "]");
            set(f, g, t, y + i, "spruce_log[axis=" + along(f) + "]");
        }
        for (int u = -3; u <= 3; u++) for (int v = -3; v <= 3; v++) {
            int m = Math.max(Math.abs(u), Math.abs(v));
            if (!(u == 0 && v == 1)) set(f, u, v, y + tall, m == 3 ? "spruce_slab[type=top]" : "spruce_planks");
            if (m == 3) set(f, u, v, y + tall + 1, "spruce_fence");
            for (int k = 0; k < 3; k++) if (m == 3 - k || k == 2 && m == 0) set(f, u, v, y + tall + 4 + k, k == 2 ? "dark_oak_planks" : "dark_oak_slab[type=" + (k == 0 ? "top" : "bottom") + "]");
        }
        for (int i = 0; i <= tall; i++) { // 뒷기둥을 타고 오르는 사다리
            set(f, 0, 2, y + i, "stripped_spruce_log");
            set(f, 0, 1, y + i, "ladder[facing=" + f.front() + "]");
        }
        set(f, 0, 0, y + tall + 3, "spruce_fence");
        set(f, 0, 0, y + tall + 2, "lantern[hanging=true]");
        set(f, 1, -1, y + tall + 1, "barrel[facing=up]");
        for (int i = 0; i < 2; i++) set(f, -1, -4, y + tall - 1 - i, "red_wool");
        set(f, 3, 0, y, "hay_block");
        set(f, 3, 1, y, "barrel[facing=up]");
        set(f, -3, -3, y, "campfire[lit=true]");
    }

    private void lumberCamp(Frame f, int y, int seed, Zone zone) {
        for (int pile = 0; pile < 2; pile++) for (int row = 0; row < 3; row++) for (int n = 0; n < 4 - row; n++) for (int t = 0; t < 5; t++) set(f, (pile == 0 ? -6 : 2) + t, 2 + n + row / 2, y + row, (pile == 0 ? "spruce_log" : "stripped_spruce_log") + "[axis=" + across(f) + "]");
        for (int u = -3; u <= 3; u += 6) for (int v = -4; v <= -1; v += 3) for (int i = 0; i < 3; i++) set(f, u, v, y + i, "spruce_fence"); // 지붕 달린 톱질터
        for (int u = -4; u <= 4; u++) for (int v = -5; v <= 0; v++) set(f, u, v, y + 3 + (v == -3 || v == -2 ? 1 : 0), "spruce_slab" + (v == -4 || v == -1 ? "[type=top]" : ""));
        for (int u = -2; u <= 2; u++) set(f, u, -2, y, u == 0 ? "stonecutter[facing=" + f.front() + "]" : "stripped_spruce_log[axis=" + across(f) + "]");
        set(f, 0, -3, y + 3, "lantern[hanging=true]");
        for (int[] q : new int[][]{{5, -3}, {-5, -2}, {6, 0}, {-6, 0}}) set(f, q[0], q[1], y, "spruce_log");
        for (int u = -4; u <= 4; u++) for (int v = -5; v <= 1; v++) if (hash(f.x(u, v), 263, f.z(u, v)) % 3 == 0) set(f, u, v, y - 1, "coarse_dirt");
        set(f, 3, -5, y, "crafting_table");
    }

    /** 바위 둔덕 속으로 뚫린 갱도. 안쪽 벽에 광석이 박혀 있다 */
    private void adit(Frame f, int y, int seed, Zone zone) {
        for (int u = -6; u <= 6; u++) for (int v = -5; v <= 6; v++) for (int i = 0; i < 8; i++) {
            int h = hash(f.x(u, v), i, f.z(u, v));
            double d = Math.sqrt(u * u + (v - 1) * (v - 1) * 1.1 + i * i * 0.8) + h % 100 / 110.0;
            if (d > 6.3) continue;
            boolean hall = Math.abs(u) <= 1 && v < 4 && i < 3, wall = Math.abs(u) <= 2 && v < 5 && i < 4;
            set(f, u, v, y + i, hall ? "air" : wall && h % 100 < 34 ? of(h, "coal_ore", "iron_ore", "copper_ore", "iron_ore", "gold_ore") : rock(Zone.ROCK, h / 7));
        }
        for (int v = -7; v < 4; v++) {
            set(f, 0, v, y - 1, "gravel");
            set(f, 0, v, y, "rail[shape=" + (f.fx() == 0 ? "north_south" : "east_west") + "]");
        }
        for (int v = -5; v < 4; v += 3) { // 버팀목
            for (int e : new int[]{-1, 1}) for (int i = 0; i < 3; i++) set(f, e * 2, v, y + i, "spruce_log");
            for (int u = -2; u <= 2; u++) set(f, u, v, y + 3, "spruce_log[axis=" + across(f) + "]");
            if (v > -5) set(f, 1, v, y + 2, "lantern[hanging=true]");
        }
        set(f, 3, -6, y, "barrel[facing=up]");
        set(f, 4, -5, y, "cobblestone");
        set(f, -3, -6, y, "raw_iron_block");
        set(f, -3, -5, y, "coal_block");
    }

    // ── 오래된 자취 ──

    private void ruinedTower(Frame f, int y, int seed, Zone zone) {
        String brick = brick(zone);
        for (int u = -5; u <= 5; u++) for (int v = -5; v <= 5; v++) {
            double d = Math.hypot(u, v), a = Math.atan2(v, u);
            if (d > 4.7) continue;
            int x = f.x(u, v), z = f.z(u, v), h = hash(x, 264, z);
            set(x, y - 1, z, masonry(zone, h));
            if (d < 3.5) continue;
            int tall = (int) (7 + 5 * Math.sin(a + seed % 6) + h % 3); // 한쪽으로 허물어져 내린다
            for (int i = 0; i < tall; i++) {
                boolean door = v < 0 && Math.abs(u) <= 1 && i < 3, slit = i % 5 == 3 && (u == 0 || v == 0);
                if (!door) set(x, y + i, z, slit ? "iron_bars" : masonry(zone, hash(x, y + i, z)));
            }
            if (tall > 3 && h % 2 == 0) set(x, y + tall, z, brick + "_slab");
        }
        for (int n = 0; n < 9; n++) { // 떨어진 돌
            int u = hash(seed, n, 1) % 13 - 6, v = hash(seed, n, 2) % 13 - 6;
            if (Math.hypot(u, v) < 5 || Math.hypot(u, v) > 7) continue;
            set(f, u, v, y, n % 3 == 0 ? brick + "_slab" : masonry(zone, n));
        }
        for (int i = 0; i < 6; i++) { // 부서진 나선 계단
            int[] q = new int[][]{{2, 0}, {2, 1}, {1, 2}, {0, 2}, {-1, 2}, {-2, 1}}[i];
            set(f, q[0], q[1], y + i, brick + "_slab[type=top]");
        }
        set(f, -2, -1, y, "barrel[facing=up]");
        set(f, -2, 0, y, "cobweb");
        set(f, 0, 0, y, zone == Zone.ASH || zone == Zone.SNOW || zone == Zone.CRYSTAL ? "soul_campfire[lit=true]" : "campfire[lit=false]");
    }

    private void stoneCircle(Frame f, int y, int seed, Zone zone) {
        for (int n = 0; n < 8; n++) {
            double a = n * Math.PI / 4;
            int u = (int) Math.round(Math.cos(a) * 5), v = (int) Math.round(Math.sin(a) * 5), tall = 3 + hash(seed, n, 3) % 2;
            if (hash(seed, n, 4) % 6 == 0) { // 쓰러진 돌
                for (int t = 0; t < 3; t++) set(f, u + (u > 0 ? -t : t), v, y, "mossy_cobblestone");
                continue;
            }
            for (int i = -1; i < tall; i++) for (int w = 0; w < 2; w++) set(f, u + (Math.abs(v) > 3 ? w : 0), v + (Math.abs(v) > 3 ? 0 : w), y + i, of(hash(u + w, i, v), "stone", "andesite", "mossy_cobblestone", "tuff"));
        }
        for (int u = -2; u <= 2; u++) for (int v = -2; v <= 2; v++) if (Math.abs(u) + Math.abs(v) < 4) set(f, u, v, y - 1, hash(u, 265, v) % 2 == 0 ? "mossy_cobblestone" : "moss_block");
        for (int u = -1; u <= 1; u++) set(f, u, 0, y, u == 0 ? "chiseled_stone_bricks" : "stone_brick_stairs[facing=" + (u > 0 ? f.left() : f.right()) + "]");
        set(f, 0, 0, y + 1, "soul_lantern[hanging=false]");
        for (int[] q : new int[][]{{-1, -2}, {1, -2}, {0, 2}}) set(f, q[0], q[1], y, "candle[candles=3,lit=true]");
    }

    private void graveyard(Frame f, int y, int seed, Zone zone) {
        for (int u = -6; u <= 6; u++) for (int v = -6; v <= 6; v++) {
            if (Math.hypot(u, v) > 8) continue;
            int m = Math.max(Math.abs(u), Math.abs(v)), h = hash(f.x(u, v), 266, f.z(u, v));
            if (m == 6) { if (!(v < 0 && Math.abs(u) < 2) && h % 6 != 0) set(f, u, v, y, Math.abs(u) == 6 && Math.abs(v) == 6 || Math.floorMod(u + v, 4) == 0 ? "cobblestone_wall" : "iron_bars"); continue; }
            set(f, u, v, y - 1, Math.abs(u) < 1 ? "gravel" : h % 3 == 0 ? "podzol" : h % 3 == 1 ? "coarse_dirt" : "grass_block");
        }
        for (int u : new int[]{-4, -2, 2, 4}) for (int v : new int[]{-3, 0}) {
            int h = hash(seed + u, 267, v);
            set(f, u, v, y, h % 3 == 0 ? "mossy_cobblestone_wall" : h % 3 == 1 ? "chiseled_stone_bricks" : "stone_brick_wall");
            if (h % 3 == 1) set(f, u, v, y + 1, "stone_brick_slab");
            set(f, u, v - 1, y - 1, "coarse_dirt");
            if (h % 2 == 0) set(f, u, v - 1, y, of(h / 3, "wither_rose", "poppy", "candle[candles=2,lit=true]"));
        }
        for (int u = -2; u <= 2; u++) for (int v = 3; v <= 5; v++) { // 작은 사당
            boolean side = Math.abs(u) == 2 || v == 5;
            for (int i = 0; i < 3; i++) set(f, u, v, y + i, side ? masonry(Zone.FOREST, hash(u, i, v)) : i == 2 && u == 0 && v == 4 ? "soul_lantern[hanging=true]" : "air");
            set(f, u, v, y + 3, Math.abs(u) == 2 ? "mossy_stone_brick_stairs[facing=" + (u > 0 ? f.left() : f.right()) + "]" : "mossy_stone_bricks");
            if (Math.abs(u) < 2) set(f, u, v, y + 4, "mossy_stone_brick_slab");
        }
        set(f, 0, 4, y, "chiseled_stone_bricks");
    }

    private void giantSword(Frame f, int y, int seed, Zone zone) {
        String glow = zone == Zone.ASH ? "magma_block" : "moss_block";
        for (int u = -3; u <= 3; u++) for (int v = -3; v <= 3; v++) { // 갈라진 땅
            double d = Math.hypot(u, v) + hash(f.x(u, v), 268, f.z(u, v)) % 100 / 80.0;
            if (d < 3.4) set(f, u, v, y - 1, d < 2.2 ? glow : rock(zone, (int) (d * 10)));
            if (d > 1.8 && d < 3 && hash(u, seed, v) % 3 == 0) set(f, u, v, y, rock(zone, u + v));
        }
        for (int i = 0; i < 11; i++) for (int u = -1; u <= 1; u++) if (u == 0 || i > 0) set(f, u, 0, y + i, u == 0 ? i % 4 == 3 ? "chiseled_deepslate" : "polished_deepslate" : hash(u, i, seed) % 6 == 0 ? "cobblestone" : "smooth_stone");
        for (int u = -3; u <= 3; u++) set(f, u, 0, y + 11, u == 0 ? "gold_block" : Math.abs(u) == 3 ? "chiseled_copper" : "cut_copper");
        for (int e : new int[]{-1, 1}) set(f, e * 3, 0, y + 12, "cut_copper_slab");
        for (int i = 12; i < 16; i++) set(f, 0, 0, y + i, i == 15 ? "gold_block" : "dark_oak_log");
        if (zone != Zone.ASH) for (int i = 6; i < 11; i++) set(f, i % 2 == 0 ? 1 : 0, -1, y + i, "vine[" + f.back() + "=true]");
    }

    private void obelisk(Frame f, int y, int seed, Zone zone) {
        String wall = brick(zone) + "_wall", tip = zone == Zone.CANYON ? "gold_block" : zone == Zone.ASH ? "crying_obsidian" : "sea_lantern";
        for (int u = -3; u <= 3; u++) for (int v = -3; v <= 3; v++) {
            int m = Math.max(Math.abs(u), Math.abs(v));
            set(f, u, v, y - 1, masonry(zone, hash(u, 269, v)));
            if (m == 2) set(f, u, v, y, brick(zone) + "_slab");
            if (m < 2) for (int i = 0; i < 12; i++) if (i < 3 || m == 0 || i < 9 && Math.abs(u) + Math.abs(v) < 2) set(f, u, v, y + i, i % 4 == 2 && m == 0 ? tip : masonry(zone, hash(u, i, v)));
        }
        set(f, 0, 0, y + 12, tip);
        set(f, 0, 0, y + 13, "lightning_rod[facing=up]");
        for (int e : new int[]{-1, 1}) { // 기둥 둘과 이어진 사슬
            for (int i = 0; i < 5; i++) set(f, e * 5, 0, y + i, i == 4 ? masonry(zone, i) : wall);
            for (int t = 2; t < 5; t++) set(f, e * t, 0, y + 4, "iron_chain[axis=" + across(f) + "]");
            set(f, e * 3, 0, y + 3, "soul_lantern[hanging=true]");
        }
    }

    private void temple(Frame f, int y, int seed, Zone zone) {
        for (int u = -5; u <= 5; u++) for (int v = -6; v <= 6; v++) {
            if (Math.hypot(u, v) > 7.6) continue;
            int h = hash(f.x(u, v), 270, f.z(u, v));
            boolean rim = Math.abs(u) == 5 || Math.abs(v) == 6;
            set(f, u, v, y - 1, masonry(zone, h));
            if (rim) { if (h % 4 != 0) set(f, u, v, y, brick(zone) + "_slab"); }
            else if (h % 9 != 0) set(f, u, v, y, masonry(zone, h / 5));
        }
        for (int e : new int[]{-1, 1}) for (int v = -4; v <= 4; v += 4) {
            int tall = v == 4 ? 6 : 2 + hash(seed + e, 271, v) % 5;
            for (int i = 1; i <= tall; i++) set(f, e * 3, v, y + i, i == 1 || i == 6 ? "chiseled_" + (zone == Zone.CANYON ? "red_sandstone" : "stone_bricks") : zone == Zone.CANYON ? "cut_red_sandstone" : masonry(zone, i + v));
        }
        for (int u = -4; u <= 4; u++) set(f, u, 4, y + 7, u == 0 ? "gold_block" : masonry(zone, u + 9));
        for (int u = -2; u <= 2; u++) if (u != 0) set(f, u, 4, y + 8, brick(zone) + "_slab");
        set(f, 0, 4, y + 1, zone == Zone.CANYON ? "chiseled_red_sandstone" : "chiseled_stone_bricks");
        set(f, 0, 4, y + 2, "lantern[hanging=false]");
        for (int e : new int[]{-1, 1}) set(f, e, 4, y + 1, "decorated_pot");
    }

    private void stoneHead(Frame f, int y, int seed, Zone zone) {
        for (int u = -4; u <= 4; u++) for (int v = -3; v <= 4; v++) for (int i = 0; i < 8; i++) {
            double d = Math.sqrt(u * u / 13.0 + v * v / 12.0 + (i - 2.2) * (i - 2.2) / 26.0);
            if (d <= 1) set(f, u, v, y + i, masonry(Zone.MOSS, hash(u, i, v)));
        }
        for (int e : new int[]{-1, 1}) { // 눈과 눈썹
            set(f, e * 2, -3, y + 3, "air");
            set(f, e * 2, -2, y + 3, "verdant_froglight");
            for (int u = 1; u <= 2; u++) set(f, e * u, -3, y + 5, "mossy_stone_bricks");
            for (int i = 1; i < 5; i++) set(f, e * 4, 0, y + i, "mossy_cobblestone");
        }
        for (int i = 2; i < 5; i++) set(f, 0, -4, y + i, "mossy_stone_bricks"); // 코
        for (int u = -1; u <= 1; u++) set(f, u, -4, y, "mossy_stone_brick_slab[type=top]");
        for (int u = -2; u <= 2; u++) for (int v = -1; v <= 2; v++) if (hash(u, seed, v) % 2 == 0) for (int i = 8; i > 3; i--) {
            var there = c.get(f.x(u, v), y + i - 1, f.z(u, v));
            if (there == null || there.getMaterial().isAir()) continue;
            set(f, u, v, y + i, u == 0 && v == 0 ? "flowering_azalea" : "moss_carpet");
            break;
        }
    }

    private void torii(Frame f, int y, int seed, Zone zone) {
        for (int v = -7; v < 4; v++) for (int u = -1; u <= 1; u++) set(f, u, v, y - 1, hash(u, 272, v) % 3 == 0 ? "mossy_stone_bricks" : "stone_bricks");
        for (int at : new int[]{-5, -1}) {
            for (int e : new int[]{-1, 1}) { set(f, e * 3, at, y, "polished_deepslate"); for (int i = 1; i < 6; i++) set(f, e * 3, at, y + i, "stripped_mangrove_log"); }
            for (int u = -3; u <= 3; u++) set(f, u, at, y + 4, "mangrove_planks");
            for (int u = -4; u <= 4; u++) { set(f, u, at, y + 6, "mangrove_planks"); set(f, u, at, y + 7, "deepslate_tile_slab"); }
            set(f, 0, at, y + 5, "gold_block");
            for (int e : new int[]{-1, 1}) set(f, e * 2, at, y + 3, "lantern[hanging=true]");
        }
        for (int u = -2; u <= 2; u++) for (int v = 3; v <= 6; v++) { // 작은 사당
            set(f, u, v, y, "polished_andesite");
            boolean side = Math.abs(u) == 2 || v == 6;
            for (int i = 1; i < 4; i++) set(f, u, v, y + i, Math.abs(u) == 2 && (v == 3 || v == 6) ? "stripped_mangrove_log" : side ? "calcite" : "air");
        }
        for (int k = 0; k < 3; k++) for (int u = -3 + k; u <= 3 - k; u++) for (int v = 2; v <= 7; v++) set(f, u, v, y + 4 + k, Math.abs(u) == 3 - k ? "deepslate_tile_stairs[facing=" + (u > 0 ? f.left() : f.right()) + "]" : "deepslate_tiles");
        for (int v = 2; v <= 7; v++) set(f, 0, v, y + 7, "deepslate_tile_slab");
        set(f, 0, 5, y + 1, "gold_block");
        for (int e : new int[]{-1, 1}) { set(f, e, 5, y + 1, "candle[candles=4,lit=true]"); set(f, e * 3, 2, y, "stone_brick_wall"); set(f, e * 3, 2, y + 1, "lantern[hanging=false]"); }
    }

    private void shipwreck(Frame f, int y, int seed, Zone zone) {
        for (int v = -7; v <= 7; v++) { // 모래에 반쯤 묻혀 갈비뼈처럼 드러난 배
            double wide = 3.6 * Math.sqrt(Math.max(0, 1 - Math.pow(v / 8.0, 2)));
            int w = (int) Math.round(wide), sink = v > 3 ? 1 : 0;
            for (int e : new int[]{-1, 1}) {
                int tall = v % 3 == 0 ? 4 : 1 + hash(v, seed, e) % 3;
                for (int i = 0; i < tall - sink; i++) set(f, e * w, v, y + i, v % 3 == 0 ? "dark_oak_log" : of(hash(v, i, e), "spruce_planks", "dark_oak_planks", "stripped_dark_oak_log"));
            }
            for (int u = -w + 1; u < w; u++) if (hash(u, seed, v) % 3 > 0) set(f, u, v, y - 1, "dark_oak_planks");
        }
        for (int i = 0; i < 7; i++) set(f, 0, 0, y + i, "stripped_spruce_log");
        for (int u = -3; u <= 3; u++) set(f, u, 0, y + 6, "spruce_fence");
        for (int u = -2; u <= 2; u++) for (int i = 3; i < 6; i++) if (hash(u, i, seed) % 3 > 0) set(f, u, 0, y + i, "light_gray_wool");
        for (int i = 0; i < 6; i++) set(f, 0, 0, y + i, "stripped_spruce_log");
        for (int t = 1; t < 4; t++) set(f, 0, -7 - (t > 1 ? 1 : 0), y + t + 1, "spruce_log[axis=" + along(f) + "]");
        set(f, 1, 3, y, "barrel[facing=" + f.front() + "]");
        set(f, 5, -2, y, "barrel[facing=up]");
        set(f, -5, 2, y, "dark_oak_slab");
        set(f, 5, 3, y, "dark_oak_slab");
    }

    // ── 자연 ──

    private void giantTree(Frame f, int y, int seed, Zone zone) {
        boolean cherry = zone == Zone.CHERRY;
        String wood = cherry ? "cherry" : zone == Zone.FOREST ? "dark_oak" : "oak";
        int tall = cherry ? 13 : 16;
        Continent.broad((x, yy, z, d) -> { if (c.get(x, yy, z) == null || c.get(x, yy, z).getMaterial().isAir() || d.getMaterial().name().endsWith("_LOG")) c.set(x, yy, z, d); }, f.ox(), y, f.oz(), wood, tall, cherry ? 8 : 7, seed);
        for (int a = -2; a <= 3; a++) for (int b = -2; b <= 3; b++) { // 굵은 밑동과 뿌리
            double d = Math.hypot(a - 0.5, b - 0.5);
            int up = d < 1.8 ? 5 : d < 2.4 ? 2 : d < 3 && hash(a, seed, b) % 2 == 0 ? 1 : 0;
            for (int i = -1; i < up; i++) set(f.ox() + a, y + i, f.oz() + b, wood + "_wood");
        }
        for (int n = 0; n < 5; n++) { // 가지에 매단 등불
            double a = n * Math.PI * 2 / 5;
            int x = f.ox() + (int) Math.round(Math.cos(a) * 4.5), z = f.oz() + (int) Math.round(Math.sin(a) * 4.5);
            for (int i = 4; i < tall + 6; i++) {
                var over = c.get(x, y + i, z);
                if (over == null || over.getMaterial().isAir()) continue;
                set(x, y + i - 1, z, "iron_chain[axis=y]");
                set(x, y + i - 2, z, "lantern[hanging=true]");
                break;
            }
        }
        for (int n = 0; n < 14; n++) {
            int a = hash(seed, n, 5) % 11 - 5, b = hash(seed, n, 6) % 11 - 5;
            if (Math.hypot(a, b) > 3.6) set(f.ox() + a, y, f.oz() + b, cherry ? "pink_petals[flower_amount=4]" : n % 4 == 0 ? "brown_mushroom" : "moss_carpet");
        }
    }

    /** 땅마다 다른 물웅덩이: 풀밭 연못, 얼어붙은 못, 용암, 오아시스 */
    private void pond(Frame f, int y, int seed, Zone zone) {
        boolean ice = zone == Zone.SNOW || zone == Zone.CRYSTAL, lava = zone == Zone.ASH || zone == Zone.MAGMA, oasis = zone == Zone.CANYON;
        String fill = lava ? "lava" : "water", bed = lava ? "magma_block" : oasis ? "sand" : ice ? "gravel" : "clay";
        for (int u = -8; u <= 8; u++) for (int v = -8; v <= 8; v++) {
            int x = f.x(u, v), z = f.z(u, v), h = hash(x, 273, z);
            double a = Math.atan2(v, u), edge = 5.6 + Math.sin(a * 2 + seed % 6) * 0.9 + Math.sin(a * 3 + seed % 5) * 0.6, d = Math.hypot(u, v);
            if (d > edge + 1.6) continue;
            if (d > edge) { // 기슭
                set(x, y - 1, z, lava ? of(h, "blackstone", "magma_block", "basalt") : ice ? "snow_block" : oasis ? h % 3 == 0 ? "grass_block" : "sand" : of(h, "grass_block", "mud", "gravel", "grass_block"));
                if (h % 9 == 0) set(x, y, z, rock(zone, h / 9));
                else if (!lava && !ice && h % 3 == 0) for (int i = 0; i <= h / 9 % 3; i++) set(x, y + i, z, "sugar_cane");
                else if (lava && h % 5 == 0) for (int i = 0; i < 2 + h / 5 % 3; i++) set(x, y + i, z, "basalt[axis=y]");
                continue;
            }
            int deep = d < edge - 2.5 ? 3 : d < edge - 1 ? 2 : 1;
            for (int i = 1; i <= deep; i++) set(x, y - i, z, fill);
            set(x, y - deep - 1, z, bed);
            if (ice) set(x, y - 1, z, h % 5 == 0 ? "packed_ice" : "ice");
            else if (lava) { if (h % 7 == 0) set(x, y - 1, z, "magma_block"); }
            else if (h % 13 == 0) set(x, y, z, "lily_pad");
            else if (deep == 3 && h % 4 == 0) set(x, y - 3, z, "seagrass");
        }
        if (lava) return;
        if (oasis) {
            for (int e : new int[]{-1, 1}) Continent.palm((x, yy, z, d) -> c.set(x, yy, z, d), f.x(e * 7, e * 2), y, f.z(e * 7, e * 2), 7 + seed % 3, seed / 3 + e * 200 + 200);
            return;
        }
        String wood = zone == Zone.CHERRY ? "mangrove" : "spruce";
        for (int v = -7; v <= (zone == Zone.CHERRY ? 7 : -1); v++) for (int u = 0; u <= 1; u++) { // 낚시 자리, 벚꽃 연못은 건너는 다리
            for (int i = 1; i < 4; i++) if (v % 3 == 0) set(f, u, v, y - i, wood + "_log");
            int up = zone == Zone.CHERRY && Math.abs(v) < 4 ? 1 : 0;
            set(f, u, v, y + up, wood + (up == 0 && Math.abs(v) > 5 || zone != Zone.CHERRY ? "_slab" : "_planks"));
            if (zone == Zone.CHERRY && Math.abs(v) < 6) set(f, u == 0 ? -1 : 2, v, y + up, wood + "_fence");
        }
        if (zone != Zone.CHERRY) {
            set(f, 2, -1, y - 1, wood + "_log");
            set(f, 2, -1, y, wood + "_fence");
            set(f, 2, -1, y + 1, "lantern[hanging=false]");
        }
    }

    private void arch(Frame f, int y, int seed, Zone zone) {
        for (int u = -8; u <= 8; u++) for (int v = -2; v <= 2; v++) for (int i = -1; i < 11; i++) {
            int h = hash(f.x(u, v), i, f.z(u, v));
            double d = Math.hypot(u * 1.15, i), thick = 1.7 + Math.abs(u) * 0.14 + h % 100 / 160.0;
            if (Math.sqrt(Math.pow(d - 7.2, 2) + v * v * 1.6) > thick) continue;
            set(f, u, v, y + i, rock(zone, zone == Zone.CANYON ? i / 2 : h));
        }
    }

    private void skeleton(Frame f, int y, int seed, Zone zone) {
        String spine = "bone_block[axis=" + along(f) + "]", rib = "bone_block[axis=y]", side = "bone_block[axis=" + across(f) + "]";
        for (int v = -3; v <= 8; v++) {
            int up = v > 5 ? 5 - (v - 5) : 5;
            set(f, 0, v, y + up, spine);
            if (v < -2 || v > 5 || v % 2 != 0) continue;
            int w = v == 4 ? 2 : 3;
            for (int e : new int[]{-1, 1}) {
                for (int u = 1; u <= w; u++) set(f, e * u, v, y + 5, side);
                int broken = hash(seed + e, 274, v) % 4 == 0 ? 3 : 0;
                for (int i = broken; i < 5; i++) set(f, e * (w + (i > 0 && i < 4 ? 1 : 0)), v, y + i, rib);
            }
        }
        for (int u = -2; u <= 2; u++) for (int v = -7; v <= -4; v++) for (int i = 0; i < 4; i++) { // 땅에 떨군 머리
            boolean snout = v < -5;
            if (snout && (Math.abs(u) == 2 || i > 2) || Math.abs(u) == 2 && (i == 0 || i == 3)) continue;
            set(f, u, v, y + i, Math.abs(u) == (snout ? 1 : 2) && i == 2 && v == -5 ? "black_concrete" : v == -7 && i == 1 ? "air" : rib);
        }
        for (int e : new int[]{-1, 1}) { // 굽은 뿔
            set(f, e * 2, -4, y + 3, rib);
            set(f, e * 3, -4, y + 4, rib);
            set(f, e * 3, -4, y + 5, rib);
            set(f, e * 3, -5, y + 6, rib);
        }
        for (int u = -4; u <= 4; u++) for (int v = -6; v <= 6; v++) if (hash(u, seed + 3, v) % 7 == 0) set(f, u, v, y - 1, rock(zone, u + v));
    }

    private void igloo(Frame f, int y, int seed, Zone zone) {
        for (int u = -4; u <= 4; u++) for (int v = -4; v <= 4; v++) for (int i = 0; i < 5; i++) {
            double d = Math.sqrt(u * u + v * v + i * i);
            if (d > 4.4) continue;
            set(f, u, v, y + i, d > 3.3 ? hash(u, i, v) % 7 == 0 ? "ice" : "snow_block" : i == 0 && hash(u, 275, v) % 2 == 0 ? "light_gray_carpet" : "air");
        }
        for (int v = -5; v <= -3; v++) for (int i = 0; i < 3; i++) for (int u = -1; u <= 1; u++) set(f, u, v, y + i, u != 0 || i == 2 ? "snow_block" : "air");
        set(f, 0, 0, y, "campfire[lit=true]");
        set(f, 2, 1, y, "barrel[facing=up]");
        set(f, -2, 1, y, "red_wool");
        set(f, -2, 0, y, "white_wool");
        set(f, 2, -5, y, "spruce_fence");
        set(f, 2, -5, y + 1, "lantern[hanging=false]");
        for (int u = -5; u <= -3; u++) { set(f, u, -5, y, "spruce_slab"); } // 썰매
        set(f, -4, -5, y + 1, "white_carpet");
        for (int i = 0; i < 3; i++) set(f, 4, -4, y + i, "spruce_fence");
        set(f, 4, -4, y + 3, "light_blue_wool");
    }

    private void mushroomRing(Frame f, int y, int seed, Zone zone) {
        for (int n = 0; n < 4; n++) {
            double a = n * Math.PI / 2 + seed % 3;
            int cu = (int) Math.round(Math.cos(a) * 4.6), cv = (int) Math.round(Math.sin(a) * 4.6), tall = 4 + (n * 3 + seed) % 6, r = 2 + (n + seed) % 2;
            String cap = n % 2 == 0 ? "red_mushroom_block" : "brown_mushroom_block";
            for (int i = 0; i < tall; i++) set(f, cu, cv, y + i, "mushroom_stem");
            for (int u = -r; u <= r; u++) for (int v = -r; v <= r; v++) {
                double d = Math.hypot(u, v);
                if (d > r + 0.4) continue;
                set(f, cu + u, cv + v, y + tall, cap);
                if (n % 2 == 0 && d > r - 0.7) set(f, cu + u, cv + v, y + tall - 1, cap);
                if (d < r - 0.6) set(f, cu + u, cv + v, y + tall + 1, cap);
            }
            set(f, cu + 1, cv, y + tall - 1, "shroomlight");
        }
        for (int n = 0; n < 26; n++) {
            double a = n * Math.PI / 13;
            int u = (int) Math.round(Math.cos(a) * 3), v = (int) Math.round(Math.sin(a) * 3);
            set(f, u, v, y - 1, "moss_block");
            if (n % 2 == 0 && c.get(f.x(u, v), y, f.z(u, v)) == null) set(f, u, v, y, n % 4 == 0 ? "red_mushroom" : "brown_mushroom");
        }
        set(f, 0, 0, y - 1, "ochre_froglight");
        set(f, 0, 0, y, "moss_carpet");
    }
}
