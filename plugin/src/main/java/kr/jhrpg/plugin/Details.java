package kr.jhrpg.plugin;

import kr.jhrpg.plugin.Continent.Zone;
import kr.jhrpg.plugin.Landmarks.Frame;

import java.util.HashSet;
import java.util.Set;

/**
 * 대륙의 자잘한 볼거리: 수도 큰길의 벤치·화단·등줄, 길가 울타리와 쉼터, 사냥터 둘레의 소품.
 * 큰 건물(Landmarks)을 다 그린 뒤 빈자리에만 놓는다. 난수 대신 좌표로 뽑은 값만 쓴다.
 */
final class Details {
    private interface Prop { void draw(Frame f, int y, int seed); }

    private static final String[] FLOWERS = {"allium", "red_tulip", "pink_tulip", "white_tulip", "cornflower", "oxeye_daisy", "poppy", "azure_bluet"};

    private final Continent land;
    private final Canvas c;

    Details(Continent land, Canvas c) {
        this.land = land;
        this.c = c;
    }

    private void set(Frame f, int u, int v, int y, String spec) { c.set(f.x(u, v), y, f.z(u, v), spec); }

    private static String of(int seed, String... from) { return from[Math.floorMod(seed, from.length)]; }

    private static int hash(int x, int y, int z) { return Continent.hash(x, y, z); }

    // ── 자리 ──

    /** 네모 (2r+1)칸이 비었고 높이 차가 한 칸 이내면 자리를 맡고 발 디디는 높이를, 아니면 -1 */
    private int claim(int x, int z, int r) {
        int low = 999, high = -1;
        for (int a = -r; a <= r; a++) for (int b = -r; b <= r; b++) {
            var zone = land.zone(x + a, z + b);
            if (zone == Zone.ROAD || zone == Zone.FARM || zone == Zone.SEA || zone == Zone.MAGMA || c.taken(x + a, z + b)) return -1;
            int top = land.top(x + a, z + b);
            low = Math.min(low, top);
            high = Math.max(high, top);
        }
        if (low < Continent.SEA || high - low > 1) return -1;
        for (int a = -r; a <= r; a++) for (int b = -r; b <= r; b++) {
            c.take(x + a, z + b);
            if (land.top(x + a, z + b) < high) c.set(x + a, high, z + b, ground(land.zone(x + a, z + b)));
        }
        return high + 1;
    }

    private static String ground(Zone zone) {
        return switch (zone) {
            case SNOW, CRYSTAL -> "snow_block";
            case ASH, MAGMA -> "blackstone";
            case CANYON -> "red_sand";
            case BEACH -> "sand";
            case ROCK, GRAVEL, CITY -> "gravel";
            default -> "grass_block";
        };
    }

    /** (x, z) 둘레에서 빈자리를 찾아 그 땅에 어울리는 소품 하나를 (tx, tz) 쪽을 보게 놓는다 */
    private boolean place(int x, int z, int tx, int tz, int seed, Prop[] from) {
        for (int n = 0; n < 9; n++) {
            int px = x + (n % 3 - 1) * 3, pz = z + (n / 3 - 1) * 3, y = claim(px, pz, 2);
            if (y < 0) continue;
            int dx = tx - px, dz = tz - pz;
            var f = Math.abs(dx) > Math.abs(dz) ? new Frame(px, pz, Integer.signum(dx), 0) : new Frame(px, pz, 0, dz < 0 ? -1 : 1);
            from[Math.floorMod(seed, from.length)].draw(f, y, seed / 7);
            return true;
        }
        return false;
    }

    // ── 길가 ──

    /** 길에서 두 칸 떨어진 둘레선을 따라 드문드문 울타리를 치고, 사이사이에 쉼터와 짐수레를 둔다 */
    void roads() {
        for (var road : land.roads) for (int n = 1; n < road.size(); n++) {
            var a = road.get(n - 1);
            var b = road.get(n);
            double len = Math.hypot(b[0] - a[0], b[1] - a[1]), ux = (b[0] - a[0]) / len, uz = (b[1] - a[1]) / len;
            for (double t = 28; t < len - 12; t += 38) {
                int x = (int) Math.round(a[0] + ux * t), z = (int) Math.round(a[1] + uz * t), seed = hash(x, 81, z), side = seed % 2 == 0 ? 1 : -1;
                for (int s = 8; s < 17; s += 3) {
                    int px = (int) Math.round(x - uz * s * side), pz = (int) Math.round(z + ux * s * side);
                    if (inField(px, pz, 6) || !place(px, pz, x, z, seed / 2, wayside(land.zone(px, pz)))) continue;
                    break;
                }
            }
        }
        fences();
    }

    private void fences() {
        Set<Long> ring = new HashSet<>();
        for (int x = -1010; x < 1010; x++) for (int z = -565; z < 565; z++) {
            if (land.zone(x, z) != Zone.ROAD) continue;
            if (land.zone(x + 1, z) == Zone.ROAD && land.zone(x - 1, z) == Zone.ROAD && land.zone(x, z + 1) == Zone.ROAD && land.zone(x, z - 1) == Zone.ROAD) continue;
            for (int a = -2; a <= 2; a++) for (int b = -2; b <= 2; b++) if (Math.max(Math.abs(a), Math.abs(b)) == 2 && Continent.patch(x + a, z + b, 15, 83) > 0.62) ring.add(Canvas.key(x + a, z + b));
        }
        for (long k : ring) {
            int x = (int) (k >> 32), z = (int) k, top = land.top(x, z);
            String wood = switch (land.zone(x, z)) {
                case PLAINS -> "oak_fence";
                case FOREST, PINE, SNOW -> "spruce_fence";
                case CHERRY -> "cherry_fence";
                case MOSS -> "mossy_cobblestone_wall";
                case ASH -> "polished_blackstone_brick_wall";
                case CANYON -> "red_sandstone_wall";
                default -> null;
            };
            if (wood == null || top < Continent.SEA || c.taken(x, z) || inField(x, z, 2) || byRoad(x, z)) continue;
            c.set(x, top + 1, z, wood);
            c.take(x, z);
        }
    }

    private boolean byRoad(int x, int z) {
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) if (land.zone(x + a, z + b) == Zone.ROAD) return true;
        return false;
    }

    private boolean inField(int x, int z, int more) {
        for (var s : land.fields()) if (Math.hypot(x - s[0], z - s[1]) < s[2] + more) return true;
        return false;
    }

    private Prop[] wayside(Zone zone) {
        return switch (zone) {
            case SNOW, CRYSTAL -> new Prop[]{this::iceCamp, this::cairn, this::cart, this::bones};
            case ASH, MAGMA, ROCK, GRAVEL -> new Prop[]{this::ruin, this::bones, this::cairn, this::brazier};
            case CANYON -> new Prop[]{this::jars, this::bones, this::camp, this::ruin};
            case CHERRY -> new Prop[]{this::stoneLamp, this::flowerBed, this::bench, this::cart};
            case MOSS -> new Prop[]{this::mushrooms, this::ruin, this::shrine, this::stoneLamp};
            case BEACH -> new Prop[]{this::crates, this::cart, this::rack};
            default -> new Prop[]{this::cart, this::camp, this::woodpile, this::scarecrow, this::shrine, this::flowerBed, this::bench, this::well};
        };
    }

    // ── 사냥터 ──

    /** 싸우는 자리를 막지 않게 둘레에만 놓는다 */
    void fields() {
        for (var s : land.fields()) {
            var zone = land.biomeZone(s[0], s[1]); // 한가운데로 길이 지나기도 한다
            var props = switch (zone) {
                case PLAINS, FOREST -> new Prop[]{this::dummy, this::camp, this::rack, this::flag, this::hay, this::cart};
                case PINE -> new Prop[]{this::woodpile, this::camp, this::stumps, this::flag, this::rack, this::cairn};
                case SNOW, CRYSTAL -> new Prop[]{this::iceCamp, this::bones, this::cairn, this::flag, this::spikes};
                case CANYON -> new Prop[]{this::jars, this::bones, this::camp, this::flag, this::ruin};
                case CHERRY -> new Prop[]{this::stoneLamp, this::flowerBed, this::shrine, this::flag, this::bench};
                case MOSS -> new Prop[]{this::mushrooms, this::ruin, this::shrine, this::flag};
                case BEACH -> new Prop[]{this::crates, this::rack, this::bones, this::flag};
                default -> new Prop[]{this::brazier, this::ruin, this::bones, this::flag, this::spikes};
            };
            for (int n = 0; n < 11; n++) {
                double a = n * Math.PI * 2 / 11 + 0.3;
                int x = s[0] + (int) Math.round(Math.cos(a) * (s[2] + 2)), z = s[1] + (int) Math.round(Math.sin(a) * (s[2] + 2));
                place(x, z, s[0], s[1], n, props);
            }
        }
    }

    // ── 마을 둘레 ──

    void village(int x, int z, int near, int far, boolean harbor) {
        var props = harbor ? new Prop[]{this::crates, this::rack, this::cart, this::bench, this::flowerBed} : new Prop[]{this::woodpile, this::flowerBed, this::cart, this::hay, this::bench, this::crates, this::stumps};
        for (int n = 0; n < 26; n++) {
            double a = n * 2.4, d = near + (far - near) * n / 26.0;
            place(x + (int) Math.round(Math.cos(a) * d), z + (int) Math.round(Math.sin(a) * d), x, z, n, props);
        }
    }

    // ── 수도 큰길 ──

    /** e 방향 큰길을 따라 t 칸 떨어진 곳, 길가 양쪽. half 는 길 반너비 */
    void avenue(int cx, int cz, int y, int length, boolean eastWest) {
        for (int e : new int[]{-1, 1}) {
            for (int s : new int[]{-1, 1}) {
                for (int t = 63, n = 0; t < length - 8; t += 12, n++) {
                    int off = n == 0 ? 9 : 7;
                    var f = eastWest ? new Frame(cx + e * t, cz + s * off, 0, -s) : new Frame(cx + s * off, cz + e * t, -s, 0);
                    if (!free(f, n == 0 ? 1 : 3)) continue;
                    if (n == 0) knight(f, y);
                    else if (n % 2 == 1) planter(f, y, t + s);
                    else bench(f, y, t);
                }
            }
            for (int t = 76; t < length - 8; t += 24) lights(cx, cz, y, e * t, eastWest);
        }
    }

    private boolean free(Frame f, int half) {
        for (int u = -half; u <= half; u++) for (int v = -1; v <= 1; v++) if (c.taken(f.x(u, v), f.z(u, v))) return false;
        for (int u = -half; u <= half; u++) for (int v = -1; v <= 1; v++) c.take(f.x(u, v), f.z(u, v));
        return true;
    }

    /** 큰길을 가로질러 늘어뜨린 등불 줄 */
    private void lights(int cx, int cz, int y, int t, boolean eastWest) {
        for (int s = -6; s <= 6; s++) {
            int x = eastWest ? cx + t : cx + s, z = eastWest ? cz + s : cz + t;
            if (Math.abs(s) == 6) {
                if (c.taken(x, z)) continue;
                c.take(x, z);
                c.set(x, y, z, "polished_deepslate");
                for (int i = 1; i <= 6; i++) c.set(x, y + i, z, "dark_oak_fence");
                continue;
            }
            c.set(x, y + 6, z, "iron_chain[axis=" + (eastWest ? "z" : "x") + "]");
            if (s % 2 == 0) c.set(x, y + 5, z, "lantern[hanging=true]");
        }
    }

    /** 받침 위의 기사 석상. 두 손으로 검을 짚고 있다 */
    private void knight(Frame f, int y) {
        for (int u = -1; u <= 1; u++) for (int v = -1; v <= 1; v++) {
            set(f, u, v, y, "polished_deepslate");
            set(f, u, v, y + 1, u == 0 && v == 0 ? "chiseled_deepslate" : "deepslate_tile_slab");
        }
        for (int i = 2; i < 7; i++) set(f, 0, 0, y + i, i == 6 ? "chiseled_stone_bricks" : i == 5 ? "smooth_stone" : "stone_bricks");
        for (int e : new int[]{-1, 1}) set(f, e, 0, y + 5, "stone_brick_stairs[facing=" + (e > 0 ? f.left() : f.right()) + "]");
        set(f, 0, 0, y + 7, "stone_brick_slab");
        for (int i = 2; i < 5; i++) set(f, 0, -1, y + i, i == 4 ? "iron_trapdoor[half=bottom]" : "iron_bars");
    }

    // ── 소품 (가운데 (0, 0), 둘레 2칸 안) ──

    private void bench(Frame f, int y, int seed) {
        String w = of(seed, "oak", "spruce", "dark_oak");
        for (int u = -1; u <= 1; u++) set(f, u, 0, y, w + "_stairs[facing=" + f.back() + "]");
        for (int e : new int[]{-1, 1}) set(f, e * 2, 0, y, w + "_trapdoor[open=true,facing=" + (e > 0 ? f.right() : f.left()) + "]");
    }

    /** 나무 테를 두른 긴 화단 */
    private void planter(Frame f, int y, int seed) {
        String w = of(seed, "spruce", "dark_oak");
        for (int u = -2; u <= 2; u++) {
            set(f, u, 0, y, "moss_block");
            set(f, u, 0, y + 1, u % 2 == 0 ? of(seed + u, "flowering_azalea", "azalea") : of(seed, FLOWERS));
            for (int e : new int[]{-1, 1}) set(f, u, e, y, w + "_trapdoor[open=true,facing=" + (e < 0 ? f.front() : f.back()) + "]");
        }
        for (int e : new int[]{-1, 1}) set(f, e * 3, 0, y, w + "_trapdoor[open=true,facing=" + (e > 0 ? f.right() : f.left()) + "]");
    }

    private void flowerBed(Frame f, int y, int seed) {
        for (int u = -2; u <= 2; u++) for (int v = -2; v <= 2; v++) {
            if (Math.abs(u) + Math.abs(v) > 3) continue;
            set(f, u, v, y - 1, "grass_block");
            int r = hash(f.x(u, v), 91, f.z(u, v)) % 10;
            if (r < 8) set(f, u, v, y, r < 5 ? of(seed, FLOWERS) : r < 7 ? of(seed + 3, FLOWERS) : "short_grass");
        }
        set(f, 0, 0, y, "flowering_azalea");
    }

    private void cart(Frame f, int y, int seed) {
        for (int u = -1; u <= 1; u++) {
            set(f, u, 0, y, "spruce_slab[type=top]");
            for (int e : new int[]{-1, 1}) if (u != 0) set(f, u, e, y, "dark_oak_trapdoor[open=true,facing=" + (e < 0 ? f.front() : f.back()) + "]");
        }
        set(f, -2, 0, y, "spruce_fence");
        set(f, 1, 0, y + 1, of(seed, "hay_block", "barrel[facing=up]", "melon", "pumpkin"));
        set(f, 0, 0, y + 1, of(seed / 3, "barrel[facing=up]", "hay_block", "composter"));
        if (seed % 2 == 0) set(f, 2, 1, y, "hay_block");
        if (seed % 3 == 0) set(f, 2, -1, y, "barrel[facing=up]");
    }

    private void tent(Frame f, int y, String wool, String stripe) {
        for (int v = 0; v <= 2; v++) {
            String w = v == 1 ? stripe : wool;
            for (int e : new int[]{-1, 1}) {
                set(f, e * 2, v, y, w);
                set(f, e, v, y + 1, w);
            }
            set(f, 0, v, y + 2, w);
        }
        set(f, 1, 2, y, "barrel[facing=up]");
        set(f, -1, 1, y, "red_carpet");
        set(f, -1, 2, y, "red_carpet");
    }

    private void camp(Frame f, int y, int seed) {
        tent(f, y, "white_wool", of(seed, "orange_wool", "green_wool", "blue_wool", "red_wool"));
        set(f, 0, -2, y, "campfire[lit=true]");
        for (int e : new int[]{-1, 1}) set(f, e * 2, -2, y, "stripped_spruce_log[axis=" + (f.fx() == 0 ? "z" : "x") + "]");
    }

    private void iceCamp(Frame f, int y, int seed) {
        tent(f, y, "light_gray_wool", of(seed, "light_blue_wool", "cyan_wool"));
        set(f, 0, -2, y, "soul_campfire[lit=true]");
        set(f, 2, -2, y, "spruce_log");
    }

    private void woodpile(Frame f, int y, int seed) {
        String log = of(seed, "spruce_log", "oak_log", "stripped_spruce_log") + "[axis=" + (f.fx() == 0 ? "z" : "x") + "]";
        for (int row = 0; row < 3; row++) for (int u = 0; u < 3 - row; u++) for (int v = 0; v <= 1; v++) set(f, u - 2 + (row + 1) / 2, v, y + row, log);
        set(f, 2, 0, y, "stripped_oak_log");
        set(f, 2, -1, y, "oak_slab");
    }

    private void stumps(Frame f, int y, int seed) {
        for (int n = 0; n < 4; n++) set(f, n % 2 * 3 - 1 - n / 2, n / 2 * 3 - 1, y, n == seed % 4 ? "spruce_log" : "stripped_spruce_log");
        set(f, 0, 0, y, "spruce_log[axis=x]");
        set(f, 1, 0, y, "spruce_log[axis=x]");
        set(f, 0, 0, y + 1, "moss_carpet");
        set(f, 2, -2, y, "brown_mushroom");
    }

    private void scarecrow(Frame f, int y, int seed) {
        for (int i = 0; i < 2; i++) set(f, 0, 0, y + i, i == 0 ? "oak_fence" : "hay_block");
        for (int e : new int[]{-1, 1}) set(f, e, 0, y + 1, "oak_fence");
        set(f, 0, 0, y + 2, "carved_pumpkin[facing=" + f.front() + "]");
        set(f, 2, 1, y, "hay_block");
        set(f, 2, 2, y, "hay_block");
        set(f, -2, 1, y, of(seed, "pumpkin", "melon"));
    }

    private void hay(Frame f, int y, int seed) {
        for (int u = -1; u <= 1; u++) for (int v = 0; v <= 1; v++) set(f, u, v, y, "hay_block[axis=" + of(u + v + seed, "x", "y", "z") + "]");
        set(f, 0, 0, y + 1, "hay_block");
        set(f, 1, 1, y + 1, "hay_block[axis=x]");
        set(f, 2, -1, y, "composter[level=5]");
    }

    private void shrine(Frame f, int y, int seed) {
        for (int u = -1; u <= 1; u++) for (int v = 0; v <= 1; v++) set(f, u, v, y - 1, "mossy_cobblestone");
        set(f, 0, 0, y, "mossy_stone_bricks");
        set(f, 0, 0, y + 1, "mossy_stone_brick_wall");
        set(f, 0, 0, y + 2, "lantern[hanging=false]");
        for (int e : new int[]{-1, 1}) {
            set(f, e, 0, y, "mossy_stone_brick_stairs[facing=" + (e > 0 ? f.left() : f.right()) + "]");
            set(f, e, -1, y, "candle[candles=" + (2 + seed % 3) + ",lit=true]");
        }
        set(f, 0, -1, y, "potted_" + of(seed, "poppy", "allium", "cornflower"));
    }

    private void stoneLamp(Frame f, int y, int seed) {
        for (int e : new int[]{-1, 1}) {
            set(f, e * 2, 0, y, "stone_brick_wall");
            set(f, e * 2, 0, y + 1, "chiseled_stone_bricks");
            set(f, e * 2, 0, y + 2, "lantern[hanging=false]");
        }
        for (int u = -1; u <= 1; u++) for (int v = -1; v <= 1; v++) if (hash(f.x(u, v), 92, f.z(u, v)) % 3 > 0) set(f, u, v, y, seed % 2 == 0 ? "moss_carpet" : "pink_petals[flower_amount=3]");
    }

    private void well(Frame f, int y, int seed) {
        for (int u = -1; u <= 1; u++) for (int v = -1; v <= 1; v++) {
            boolean mid = u == 0 && v == 0, corner = u != 0 && v != 0;
            for (int i = -3; i < 1; i++) set(f, u, v, y + i, mid ? i < 0 ? "water" : "air" : "mossy_cobblestone");
            if (corner) for (int i = 1; i < 3; i++) set(f, u, v, y + i, "spruce_fence");
            set(f, u, v, y + 3, mid ? "spruce_planks" : "spruce_slab");
        }
        set(f, 0, 0, y + 2, "lantern[hanging=true]");
        set(f, 2, 0, y, "water_cauldron[level=3]");
    }

    private void crates(Frame f, int y, int seed) {
        set(f, 0, 0, y, "barrel[facing=up]");
        set(f, 1, 0, y, "barrel[facing=" + f.front() + "]");
        set(f, 0, 0, y + 1, "barrel[facing=" + f.front() + "]");
        set(f, 0, 1, y, of(seed, "dried_kelp_block", "oak_planks", "hay_block"));
        set(f, -1, 0, y, "composter[level=" + (3 + seed % 4) + "]");
        set(f, -1, -1, y, "spruce_slab");
        set(f, 1, -1, y, "lantern[hanging=false]");
    }

    /** 말리는 가죽과 그물, 기대 놓은 연장 */
    private void rack(Frame f, int y, int seed) {
        for (int e : new int[]{-1, 1}) for (int i = 0; i < 3; i++) set(f, e * 2, 0, y + i, "spruce_fence");
        for (int u = -1; u <= 1; u++) {
            set(f, u, 0, y + 2, "spruce_fence");
            if (u != 0 || seed % 2 == 0) set(f, u, 0, y + 1, of(seed + u, "brown_wool", "iron_bars", "white_wool", "brown_wool"));
        }
        set(f, 1, -1, y, "barrel[facing=up]");
    }

    private void dummy(Frame f, int y, int seed) {
        for (int e : new int[]{-1, 1}) {
            set(f, e * 2, 0, y, "oak_fence");
            set(f, e * 2, 0, y + 1, e < 0 ? "target" : "hay_block");
            set(f, e * 2, 0, y + 2, e < 0 ? "oak_slab" : "carved_pumpkin[facing=" + f.front() + "]");
        }
        set(f, 0, 1, y, "fletching_table");
        set(f, 0, 0, y, "oak_slab");
    }

    private void flag(Frame f, int y, int seed) {
        String color = of(seed, "red", "blue", "yellow", "purple");
        for (int u = -1; u <= 1; u++) for (int v = -1; v <= 1; v++) if (Math.abs(u) + Math.abs(v) < 2) set(f, u, v, y, u == 0 && v == 0 ? "cobblestone" : "cobblestone_slab");
        for (int i = 1; i < 6; i++) set(f, 0, 0, y + i, "spruce_fence");
        for (int i = 3; i < 6; i++) for (int u = 1; u <= (i == 4 ? 1 : 2); u++) set(f, u, 0, y + i, i == 4 ? "white_wool" : color + "_wool");
        set(f, 0, -1, y + 1, "torch");
    }

    private void cairn(Frame f, int y, int seed) {
        for (int i = 0; i < 4; i++) for (int u = -1; u <= 1; u++) for (int v = -1; v <= 1; v++) {
            int d = Math.abs(u) + Math.abs(v);
            if (d <= 1 - i / 2 || i == 0 && d == 2) set(f, u, v, y + i, i > 1 && i == 3 ? "cobblestone_wall" : of(hash(u + seed, i, v), "cobblestone", "andesite", "stone", "mossy_cobblestone"));
        }
    }

    private void ruin(Frame f, int y, int seed) {
        String zone = switch (land.zone(f.ox(), f.oz())) {
            case CANYON -> "red_sandstone";
            case ASH, MAGMA -> "polished_blackstone_brick";
            default -> "mossy_stone_brick";
        };
        String full = zone.endsWith("brick") ? zone + "s" : "cut_" + zone;
        for (int e : new int[]{-1, 1}) for (int g : new int[]{-1, 1}) {
            int tall = 1 + hash(e + seed, 93, g) % 4;
            for (int i = 0; i < tall; i++) set(f, e * 2, g * 2, y + i, full);
            set(f, e * 2, g * 2, y + tall, zone + "_slab");
        }
        for (int u = -1; u <= 1; u++) for (int v = -1; v <= 1; v++) if (hash(f.x(u, v), 94, f.z(u, v)) % 2 == 0) set(f, u, v, y - 1, full);
        set(f, 0, 1, y, zone + "_stairs[facing=" + f.right() + "]");
        set(f, 1, 1, y, zone + "_slab");
    }

    /** 반쯤 묻힌 짐승의 갈비뼈 */
    private void bones(Frame f, int y, int seed) {
        String along = "bone_block[axis=" + (f.fx() == 0 ? "z" : "x") + "]";
        for (int v = -2; v <= 2; v++) {
            set(f, 0, v, y + 2, along);
            if (Math.floorMod(v, 2) != 0) continue;
            for (int e : new int[]{-1, 1}) {
                set(f, e, v, y + 2, "bone_block");
                if (v != 2) for (int i = 0; i < 2; i++) set(f, e * 2, v, y + i, "bone_block");
                else set(f, e * 2, v, y + 1, "bone_block");
            }
        }
        set(f, 0, -2, y + 1, "skeleton_skull[rotation=" + (seed % 16) + "]");
        set(f, 0, -2, y, "bone_block");
    }

    private void brazier(Frame f, int y, int seed) {
        for (int e : new int[]{-1, 1}) {
            set(f, e * 2, 0, y, "polished_blackstone");
            for (int i = 1; i < 3; i++) set(f, e * 2, 0, y + i, "polished_blackstone_wall");
            set(f, e * 2, 0, y + 3, "polished_blackstone");
            set(f, e, 0, y + 3, "iron_chain[axis=" + (f.fx() == 0 ? "x" : "z") + "]");
        }
        set(f, 0, 0, y + 3, "iron_chain[axis=" + (f.fx() == 0 ? "x" : "z") + "]");
        set(f, 0, 0, y + 2, "soul_lantern[hanging=true]");
        set(f, 0, 1, y - 1, "magma_block");
        set(f, 1, 0, y - 1, "magma_block");
    }

    private void spikes(Frame f, int y, int seed) {
        boolean cold = land.zone(f.ox(), f.oz()) == Zone.SNOW || land.zone(f.ox(), f.oz()) == Zone.CRYSTAL;
        int[][] at = {{0, 0, 5}, {1, 0, 3}, {-1, 1, 2}, {0, 1, 3}, {-2, -1, 1}, {2, 1, 2}};
        for (var p : at) for (int i = 0; i < p[2]; i++) set(f, p[0], p[1], y + i, cold ? i % 2 == 0 ? "packed_ice" : "blue_ice" : i % 3 == 2 ? "magma_block" : "basalt");
    }

    private void jars(Frame f, int y, int seed) {
        for (int u = -2; u <= 2; u++) set(f, u, 1, y, u == 0 ? "cut_red_sandstone" : "red_sandstone_wall");
        set(f, 0, 1, y + 1, "red_sandstone_slab");
        set(f, -1, 0, y, "decorated_pot");
        set(f, 1, 0, y, "decorated_pot");
        set(f, 2, -1, y, "decorated_pot");
        set(f, 0, 0, y, "terracotta");
        set(f, 0, 0, y + 1, "potted_cactus");
        set(f, -2, -1, y, "dead_bush");
        set(f, -2, -1, y - 1, "red_sand");
    }

    private void mushrooms(Frame f, int y, int seed) {
        String cap = seed % 2 == 0 ? "red_mushroom_block" : "brown_mushroom_block";
        int tall = 4 + seed % 3;
        for (int i = 0; i < tall; i++) set(f, 0, 0, y + i, "mushroom_stem");
        for (int u = -2; u <= 2; u++) for (int v = -2; v <= 2; v++) {
            int d = Math.abs(u) + Math.abs(v);
            if (d < 4) set(f, u, v, y + tall, cap);
            if (d < 3 && Math.max(Math.abs(u), Math.abs(v)) < 2 && seed % 2 == 0) set(f, u, v, y + tall + 1, cap);
        }
        set(f, 1, 0, y + tall - 1, "shroomlight");
        for (int[] p : new int[][]{{-2, 1}, {1, -2}, {2, 1}, {-1, -1}}) {
            set(f, p[0], p[1], y - 1, "moss_block");
            set(f, p[0], p[1], y, of(p[0] + seed, "red_mushroom", "brown_mushroom"));
        }
    }
}
