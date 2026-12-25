package kr.jhrpg.plugin;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.TreeType;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.block.data.type.Wall;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.bukkit.Material.*;

/**
 * 광장 둘레의 마을: 땅 고르기, 길, NPC 역할마다 건물 하나, 선착장, 나무.
 * 광장 중심에서 본 상대 좌표로 짓고, 난수 씨앗이 고정이라 다시 지어도 같은 모양이다.
 */
final class Village {
    /** 광장 둘레에서 건물이 끝나는 곳까지의 칸 수. 이 밖 SLOPE 칸은 원래 지형으로 이어지는 비탈이다. */
    static final int REACH = 17, SLOPE = 7;

    private record Style(Material beam, Material wall, Material stairs, Material ridge, Material base, Material door, Material banner) {}

    private record Plot(Town.Role role, int dx, int dz, BlockFace front, int width, int depth, int height, Style style) {}

    private final World w;
    private final int cx, cy, cz, r;
    private final Random rnd = new Random(20261224);
    private final Map<Town.Role, Location> doors = new EnumMap<>(Town.Role.class);
    /** 건물이나 길이 차지한 칸 (풀과 나무를 놓지 않는다) */
    private final Set<Long> used = new HashSet<>();

    Village(World w, Town.TownConfig c) {
        this.w = w;
        this.cx = c.x();
        this.cy = c.y();
        this.cz = c.z();
        this.r = c.radius();
    }

    private Plot[] plots() {
        int a = r + 5, b = r + 3;
        return new Plot[]{
                new Plot(Town.Role.QUEST, 0, a, BlockFace.NORTH, 13, 11, 5,
                        new Style(DARK_OAK_LOG, WHITE_TERRACOTTA, DEEPSLATE_TILE_STAIRS, DEEPSLATE_TILES, COBBLED_DEEPSLATE, DARK_OAK_DOOR, BROWN_WALL_BANNER)),
                new Plot(Town.Role.ENHANCE, a, 0, BlockFace.WEST, 11, 9, 4,
                        new Style(DARK_OAK_LOG, STONE_BRICKS, DEEPSLATE_BRICK_STAIRS, DEEPSLATE_BRICKS, COBBLED_DEEPSLATE, SPRUCE_DOOR, ORANGE_WALL_BANNER)),
                new Plot(Town.Role.SHOP, -a, 0, BlockFace.EAST, 9, 9, 4,
                        new Style(SPRUCE_LOG, WHITE_TERRACOTTA, SPRUCE_STAIRS, SPRUCE_PLANKS, COBBLESTONE, SPRUCE_DOOR, GREEN_WALL_BANNER)),
                new Plot(Town.Role.SKILL, -(r + 7), b, BlockFace.NORTH, 9, 9, 6,
                        new Style(DARK_OAK_LOG, DEEPSLATE_BRICKS, DARK_PRISMARINE_STAIRS, DARK_PRISMARINE, POLISHED_DEEPSLATE, DARK_OAK_DOOR, PURPLE_WALL_BANNER)),
                new Plot(Town.Role.ACCESSORY, r + 7, b, BlockFace.NORTH, 9, 9, 4,
                        new Style(SPRUCE_LOG, WHITE_TERRACOTTA, MANGROVE_STAIRS, MANGROVE_PLANKS, STONE_BRICKS, SPRUCE_DOOR, RED_WALL_BANNER)),
        };
    }

    // ── 순서 ──

    /** 땅과 길. 광장을 짓기 전에 부른다. */
    void ground() {
        flatten();
        for (var p : plots()) {
            for (int u = -p.width / 2 - 1; u <= p.width / 2 + 1; u++) for (int v = -1; v <= p.depth; v++) fill(at(p, u, v, -1));
            path(p.dx + p.front.getModX() * 2, p.dz + p.front.getModZ() * 2);
        }
        path(r + 4, -(r + 1));
    }

    /** 건물과 장식. 광장을 지은 뒤에 부른다. 역할마다 NPC 가 설 자리를 돌려준다. */
    Map<Town.Role, Location> build() {
        // 길이 닿는 곳은 광장 담을 튼다
        for (int dx = -r - 1; dx <= r + 1; dx++) for (int dz = -r - 1; dz <= r + 1; dz++) {
            var b = w.getBlockAt(cx + dx, cy, cz + dz);
            if (b.getType() == STONE_BRICK_WALL && used.contains(key(dx, dz))) put(b, AIR);
        }
        for (var p : plots()) house(p);
        gate();
        dock();
        plants();
        plaza();
        connect();
        return doors;
    }

    // ── 광장 꾸미기 ──

    /** 바닥의 나침반 무늬, 2단 분수, 벤치와 화분, 네 들머리의 돌기둥, 둘레 산울타리 */
    private void plaza() {
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            double d = Math.hypot(dx, dz);
            if (d < 3.5 || d > r - 1.5) continue;
            double turn = (Math.atan2(dz, dx) + Math.PI * 2) / (Math.PI / 4), off = turn - Math.rint(turn); // 여덟 갈래. 네 방위는 길고 사이는 짧다
            double tip = Math.floorMod((int) Math.rint(turn), 2) == 0 ? r - 2.5 : r - 5.5, half = 0.5 * (1 - (d - 3.5) / (tip - 3.5));
            if (d < tip && Math.abs(off) < half) set(cx + dx, cy - 1, cz + dz, off < 0 ? CALCITE : DEEPSLATE_TILES);
            else if (Math.abs(d - (r - 5)) < 0.5) set(cx + dx, cy - 1, cz + dz, POLISHED_DIORITE);
        }
        // 분수: 낮은 둘레돌 안의 물과, 가운데 단에서 넘쳐흐르는 물
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            double d = Math.hypot(dx, dz);
            if (d > 3.5) continue;
            set(cx + dx, cy - 1, cz + dz, d < 1.5 ? SEA_LANTERN : PRISMARINE_BRICKS);
            set(cx + dx, cy, cz + dz, d > 2.4 ? POLISHED_DEEPSLATE : WATER);
            if (Math.max(Math.abs(dx), Math.abs(dz)) <= 1) set(cx + dx, cy + 2, cz + dz, dx == 0 && dz == 0 ? CHISELED_STONE_BRICKS : SMOOTH_STONE_SLAB);
        }
        for (int y = 0; y < 2; y++) set(cx, cy + y, cz, y == 0 ? POLISHED_DEEPSLATE : CHISELED_STONE_BRICKS);
        set(cx, cy + 3, cz, STONE_BRICK_WALL);
        w.getBlockAt(cx, cy + 4, cz).setType(WATER);
        for (int n = 0; n < 8; n++) {
            double lamp = Math.PI / 8 + n * Math.PI / 4, mid = n * Math.PI / 4;
            int bx = (int) Math.round(Math.cos(lamp) * (r - 3.5)), bz = (int) Math.round(Math.sin(lamp) * (r - 3.5));
            boolean side = Math.abs(bx) > Math.abs(bz);
            var back = side ? bx > 0 ? BlockFace.EAST : BlockFace.WEST : bz > 0 ? BlockFace.SOUTH : BlockFace.NORTH; // 등받이는 바깥, 앉으면 분수를 본다
            for (int u = -1; u <= 1; u++) stair(w.getBlockAt(cx + bx + (side ? 0 : u), cy, cz + bz + (side ? u : 0)), DARK_OAK_STAIRS, back, false);
            if (n % 2 == 1) { // 대각선의 둥근 화분
                int px = (int) Math.round(Math.cos(mid) * (r - 2)), pz = (int) Math.round(Math.sin(mid) * (r - 2));
                for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
                    if (Math.abs(a) + Math.abs(b) > 1) continue;
                    set(cx + px + a, cy, cz + pz + b, a == 0 && b == 0 ? ROOTED_DIRT : MOSS_BLOCK);
                    set(cx + px + a, cy + 1, cz + pz + b, a == 0 && b == 0 ? FLOWERING_AZALEA : a == 0 ? ALLIUM : PINK_TULIP);
                }
            } else for (int e : new int[]{-1, 1}) { // 동서남북 들머리의 돌기둥
                int px = n % 4 == 0 ? (int) Math.round(Math.cos(mid) * r) : e * 2, pz = n % 4 == 0 ? e * 2 : (int) Math.round(Math.sin(mid) * r);
                for (int y = 0; y < 3; y++) set(cx + px, cy + y, cz + pz, y == 2 ? CHISELED_STONE_BRICKS : POLISHED_DEEPSLATE);
                lantern(w.getBlockAt(cx + px, cy + 3, cz + pz), false);
            }
        }
        for (int dx = -r - 3; dx <= r + 3; dx++) for (int dz = -r - 3; dz <= r + 3; dz++) {
            double d = Math.hypot(dx, dz);
            if (d < r + 1.5 || d > r + 2.5 || used.contains(key(dx, dz)) || w.getBlockAt(cx + dx, cy - 1, cz + dz).getType() != GRASS_BLOCK) continue;
            var b = w.getBlockAt(cx + dx, cy, cz + dz);
            var leaf = (Leaves) (rnd.nextInt(3) == 0 ? FLOWERING_AZALEA_LEAVES : AZALEA_LEAVES).createBlockData();
            leaf.setPersistent(true);
            b.setBlockData(leaf, false);
        }
    }

    // ── 땅 ──

    private static boolean ground(Material m) {
        return m.isSolid() && !org.bukkit.Tag.LEAVES.isTagged(m) && !org.bukkit.Tag.LOGS.isTagged(m);
    }

    private void flatten() {
        int flat = r + REACH, edge = flat + SLOPE;
        for (int dx = -edge; dx <= edge; dx++) {
            for (int dz = -edge; dz <= edge; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > edge) continue;
                int x = cx + dx, z = cz + dz, top = cy + 24;
                while (top > cy - 24 && !ground(w.getBlockAt(x, top, z).getType()) && w.getBlockAt(x, top, z).getType() != WATER) top--;
                if (w.getBlockAt(x, top, z).getType() == WATER || top <= cy - 3 && d > r + 4) { // 호수와 물가는 그대로 두고 위로 뻗은 나무만 치운다
                    for (int y = top + 1; y <= cy + 24; y++) set(x, y, z, AIR);
                    continue;
                }
                int want = cy - 1;
                if (d > flat) want += (int) Math.round((top - want) * (d - flat) / SLOPE);
                for (int y = want + 1; y <= cy + 24; y++) set(x, y, z, AIR);
                for (int y = top; y < want; y++) set(x, y, z, DIRT);
                set(x, want, z, GRASS_BLOCK);
            }
        }
    }

    /** 바닥이 뜨지 않게 단단한 곳까지 아래를 채운다 */
    private void fill(Block b) {
        b.setType(GRASS_BLOCK, false);
        for (int i = 1; i <= 20; i++) {
            var under = b.getRelative(0, -i, 0);
            if (ground(under.getType())) break;
            under.setType(i < 3 ? DIRT : STONE, false);
        }
    }

    /** (dx, dz) 에서 광장까지 폭 3칸 길 */
    private void path(int dx, int dz) {
        double len = Math.hypot(dx, dz);
        for (double t = r - 1; t <= len + 0.5; t += 0.5) {
            int px = (int) Math.round(dx * t / len), pz = (int) Math.round(dz * t / len);
            for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
                var at = w.getBlockAt(cx + px + a, cy - 1, cz + pz + b);
                fill(at);
                at.setType(switch (rnd.nextInt(6)) { case 0 -> COBBLESTONE; case 1 -> PACKED_MUD; default -> DIRT_PATH; }, false);
                used.add(key(px + a, pz + b));
            }
        }
    }

    // ── 건물 ──

    /** u = 앞에서 본 좌우, v = 앞벽(0)에서 안쪽으로, y = 바닥 위 높이 */
    private Block at(Plot p, int u, int v, int y) {
        int fx = p.front.getModX(), fz = p.front.getModZ();
        return w.getBlockAt(cx + p.dx - fx * v - fz * u, cy + y, cz + p.dz - fz * v + fx * u);
    }

    /** u 가 늘어나는 쪽 */
    private static BlockFace side(Plot p) {
        return switch (p.front) {
            case NORTH -> BlockFace.EAST;
            case SOUTH -> BlockFace.WEST;
            case WEST -> BlockFace.NORTH;
            default -> BlockFace.SOUTH;
        };
    }

    private void house(Plot p) {
        var s = p.style;
        int half = p.width / 2, back = p.depth - 1, h = p.height;
        var right = side(p);
        for (int u = -half - 1; u <= half + 1; u++) for (int v = -1; v <= p.depth; v++) {
            var g = at(p, u, v, -1);
            used.add(key(g.getX() - cx, g.getZ() - cz));
        }
        for (int u = -half; u <= half; u++) {
            for (int v = 0; v <= back; v++) {
                boolean su = Math.abs(u) == half, sv = v == 0 || v == back;
                put(at(p, u, v, -1), su || sv ? s.base : SPRUCE_PLANKS);
                if (!su && !sv) continue;
                boolean post = su && sv || su && v == back / 2 || sv && Math.abs(u) == half / 2 + 1;
                for (int y = 0; y < h; y++) {
                    var b = at(p, u, v, y);
                    if (post) put(b, s.beam);
                    else if (y == h - 1) log(b, s.beam, su ? p.front : right);
                    else put(b, y == 0 ? s.base : s.wall);
                }
                // 창문: 기둥 사이
                boolean window = !post && (su ? v % 2 == 0 : v == back ? u % 2 == 0 : false);
                for (int y = 1; window && y < h - 1; y++) if (y % 4 != 3) put(at(p, u, v, y), GLASS_PANE);
            }
        }
        // 박공: 앞뒤 벽 위 삼각형
        for (int i = 0; i <= half; i++) {
            for (int u = -half + i; u <= half - i; u++) for (int v : new int[]{0, back}) put(at(p, u, v, h + i), u == 0 && i < half - 1 ? s.beam : s.wall);
        }
        put(at(p, 0, 0, h + 1), GLASS_PANE);
        // 지붕: 처마가 한 칸 나온다
        for (int v = -1; v <= p.depth; v++) {
            for (int i = 0; i <= half; i++) {
                stair(at(p, half + 1 - i, v, h - 1 + i), s.stairs, right.getOppositeFace(), false);
                stair(at(p, -half - 1 + i, v, h - 1 + i), s.stairs, right, false);
            }
            put(at(p, 0, v, h + half), s.ridge);
        }
        // 문
        for (int y = 0; y < 2; y++) {
            var b = at(p, 0, 0, y);
            var data = (org.bukkit.block.data.type.Door) s.door.createBlockData();
            data.setFacing(p.front.getOppositeFace());
            data.setHalf(y == 0 ? Bisected.Half.BOTTOM : Bisected.Half.TOP);
            b.setBlockData(data, false);
        }
        for (int e : new int[]{-1, 1}) {
            // 문 옆 창, 기둥에 건 깃발, 처마 끝 등불
            for (int y = 1; y < 3; y++) put(at(p, e * 2, 0, y), GLASS_PANE);
            face(at(p, e * (half / 2 + 1), -1, 2), s.banner, p.front);
            lantern(at(p, e * (half + 1), -1, h - 2), true);
            // 안쪽 등불: 들보에 매단다
            for (int v = 1; v < back; v++) log(at(p, e * (half / 2), v, h - 1), s.beam, p.front);
            lantern(at(p, e * (half / 2), back / 2, h - 2), true);
        }
        var stand = at(p, 2, -2, 0).getLocation().add(0.5, 0, 0.5);
        stand.setDirection(p.front.getDirection());
        doors.put(p.role, stand);
        furnish(p);
    }

    private void furnish(Plot p) {
        int half = p.width / 2, back = p.depth - 2;
        var front = p.front;
        switch (p.role) {
            case ENHANCE -> {
                face(at(p, -1, back, 0), BLAST_FURNACE, front);
                put(at(p, 0, back, 0), LAVA_CAULDRON);
                face(at(p, 1, back, 0), BLAST_FURNACE, front);
                face(at(p, 0, back - 3, 0), ANVIL, side(p));
                put(at(p, -half + 1, back, 0), SMITHING_TABLE);
                face(at(p, half - 1, back, 0), GRINDSTONE, front);
                put(at(p, half - 1, 2, 0), BARREL);
                // 굴뚝
                for (int y = 0; y < p.height + half + 2; y++) put(at(p, half - 2, p.depth, y), BRICKS);
                put(at(p, half - 2, p.depth, p.height + half + 2), CAMPFIRE);
            }
            case SHOP -> {
                for (int u = -half + 1; u < half; u++) {
                    put(at(p, u, back, 0), u % 2 == 0 ? BARREL : CHISELED_BOOKSHELF);
                    if (u != 0 && Math.abs(u) < 3) put(at(p, u, back - 2, 0), SPRUCE_PLANKS);
                }
                put(at(p, -half + 1, 2, 0), HAY_BLOCK);
                put(at(p, half - 1, 2, 0), PUMPKIN);
                face(at(p, half - 1, back - 2, 0), SMOKER, front); // 요리 화덕
                for (int e : new int[]{-1, 1}) { // 앞 가판대
                    put(at(p, e * 4, -2, 0), BARREL);
                    put(at(p, e * 4, -3, 0), e < 0 ? MELON : HAY_BLOCK);
                }
            }
            case SKILL -> {
                for (int u = -half + 1; u < half; u++) for (int y = 0; y < 3; y++) put(at(p, u, back, y), BOOKSHELF);
                put(at(p, 0, back - 3, 0), ENCHANTING_TABLE);
                face(at(p, -2, back - 3, 0), LECTERN, front);
                put(at(p, half - 1, 2, 0), AMETHYST_BLOCK);
                put(at(p, half - 1, 2, 1), AMETHYST_CLUSTER);
                put(at(p, -half + 1, 2, 0), BREWING_STAND);
            }
            case ACCESSORY -> {
                for (int e : new int[]{-1, 1}) {
                    put(at(p, e * 2, back - 1, 0), POLISHED_BLACKSTONE);
                    put(at(p, e * 2, back - 1, 1), e < 0 ? AMETHYST_CLUSTER : GOLD_BLOCK);
                    put(at(p, e * (half - 1), 2, 0), FLOWERING_AZALEA);
                }
                face(at(p, 0, back, 0), STONECUTTER, front);
                put(at(p, 1, back, 0), CARTOGRAPHY_TABLE);
                put(at(p, -1, back, 0), LOOM);
            }
            default -> { // 의뢰소
                for (int u = -3; u <= 3; u++) put(at(p, u, back - 2, 0), u % 3 == 0 ? DARK_OAK_LOG : DARK_OAK_PLANKS);
                for (int u = -half + 1; u < half; u++) for (int y = 0; y < 3; y++) put(at(p, u, back, y), y == 1 && u % 2 == 0 ? CHISELED_BOOKSHELF : BOOKSHELF);
                face(at(p, -half + 2, 2, 0), LECTERN, front);
                put(at(p, half - 2, 2, 0), CARTOGRAPHY_TABLE);
                for (int e : new int[]{-1, 1}) for (int v = 3; v < back - 3; v += 2) stair(at(p, e * 3, v, 0), DARK_OAK_STAIRS, front, false);
            }
        }
    }

    // ── 던전 문, 선착장, 나무 ──

    /** 북동쪽 던전 문: 겉모습만 있고, 입장은 안내인에게 말을 건다 */
    private void gate() {
        var p = new Plot(Town.Role.DUNGEON, r + 5, -(r + 3), BlockFace.SOUTH, 11, 5, 8, null);
        for (int u = -6; u <= 6; u++) for (int v = -2; v <= 4; v++) {
            var g = at(p, u, v, -1);
            fill(g);
            put(g, rnd.nextInt(4) == 0 ? CRACKED_DEEPSLATE_BRICKS : rnd.nextInt(3) == 0 ? COBBLED_DEEPSLATE : DEEPSLATE_BRICKS);
            used.add(key(g.getX() - cx, g.getZ() - cz));
        }
        for (int u = -4; u <= 4; u++) for (int y = 0; y < 8; y++) {
            double hole = Math.hypot(u, Math.max(0, y - 3));
            if (Math.hypot(u, Math.max(0, y - 3)) > 5) continue;
            for (int v = 0; v < 3; v++) {
                if (hole < 2.5) {
                    if (v == 1) put(at(p, u, v, y), ORANGE_STAINED_GLASS);
                    if (v == 2) put(at(p, u, v, y), rnd.nextInt(3) == 0 ? SHROOMLIGHT : MAGMA_BLOCK);
                } else put(at(p, u, v, y), hole < 3.5 && v == 0 ? POLISHED_BLACKSTONE : rnd.nextInt(5) == 0 ? CRACKED_DEEPSLATE_BRICKS : DEEPSLATE_BRICKS);
            }
            if (hole < 2.5) put(at(p, u, 3, y), DEEPSLATE_BRICKS);
        }
        face(at(p, 0, -1, 6), WITHER_SKELETON_WALL_SKULL, p.front);
        for (int e : new int[]{-1, 1}) {
            for (int y = 0; y < 5; y++) put(at(p, e * 5, 1, y), y == 4 ? CHISELED_DEEPSLATE : POLISHED_DEEPSLATE);
            put(at(p, e * 5, 1, 5), SOUL_CAMPFIRE);
            face(at(p, e * 3, -1, 3), BLACK_WALL_BANNER, p.front);
            put(at(p, e * 5, -2, 0), DEEPSLATE_BRICK_WALL);
            lantern(at(p, e * 5, -2, 1), SOUL_LANTERN, false);
        }
        var stand = at(p, 3, -2, 0).getLocation().add(0.5, 0, 0.5);
        stand.setDirection(p.front.getDirection());
        doors.put(p.role, stand);
    }

    /** 북쪽 호수로 나가는 선착장 */
    private void dock() {
        int from = r + 1, to = r + 15;
        for (int t = from; t <= to; t++) {
            int wide = t > to - 4 ? 4 : 1;
            for (int u = -wide; u <= wide; u++) {
                for (int y = 0; y < 4; y++) set(cx + u, cy + y, cz - t, AIR);
                set(cx + u, cy - 1, cz - t, rnd.nextInt(5) == 0 ? STRIPPED_SPRUCE_LOG : SPRUCE_PLANKS);
                used.add(key(u, -t));
                boolean end = Math.abs(u) == wide && (t - from) % 4 == 2 || t == to && Math.abs(u) == wide;
                if (!end) continue;
                for (int y = -2; y > -22; y--) { // 기둥을 호수 바닥까지
                    var b = w.getBlockAt(cx + u, cy + y, cz - t);
                    if (ground(b.getType())) break;
                    b.setType(SPRUCE_LOG, false);
                }
                set(cx + u, cy, cz - t, SPRUCE_FENCE);
                lantern(w.getBlockAt(cx + u, cy + 1, cz - t), false);
            }
        }
        set(cx - 3, cy, cz - to + 1, BARREL);
        set(cx - 2, cy, cz - to, BARREL);
        set(cx + 3, cy, cz - to, HAY_BLOCK);
    }

    private void plants() {
        int[][] trees = {{-13, -11}, {-20, -8}, {-19, 11}, {-9, 25}, {9, 25}, {24, 10}, {24, -9}, {-26, 8}, {10, 15}, {-10, 15}, {26, 24}, {-25, 25}};
        for (var t : trees) {
            int dx = t[0] + Integer.signum(t[0]) * (r - 11), dz = t[1] + Integer.signum(t[1]) * (r - 11);
            if (used.contains(key(dx, dz)) || w.getBlockAt(cx + dx, cy - 1, cz + dz).getType() != GRASS_BLOCK) continue;
            w.generateTree(new Location(w, cx + dx, cy, cz + dz), rnd, TreeType.TREE);
        }
        Material[] small = {SHORT_GRASS, SHORT_GRASS, SHORT_GRASS, SHORT_GRASS, FERN, POPPY, DANDELION, OXEYE_DAISY, CORNFLOWER};
        int edge = r + REACH + SLOPE;
        for (int dx = -edge; dx <= edge; dx++) for (int dz = -edge; dz <= edge; dz++) {
            if (rnd.nextInt(5) != 0 || used.contains(key(dx, dz)) || Math.hypot(dx, dz) > edge) continue;
            for (int y = cy + 8; y >= cy - 4; y--) {
                var b = w.getBlockAt(cx + dx, y, cz + dz);
                if (b.getType() == AIR) continue;
                if (b.getType() == GRASS_BLOCK) b.getRelative(BlockFace.UP).setType(small[rnd.nextInt(small.length)], false);
                break;
            }
        }
    }

    // ── 블록 도구 ──

    private static long key(int dx, int dz) { return (long) dx << 32 ^ dz & 0xffffffffL; }

    private void set(int x, int y, int z, Material m) { w.getBlockAt(x, y, z).setType(m, false); }

    private static void put(Block b, Material m) { b.setType(m, false); }

    private static void log(Block b, Material m, BlockFace along) {
        var d = (Orientable) m.createBlockData();
        d.setAxis(along.getModX() != 0 ? org.bukkit.Axis.X : org.bukkit.Axis.Z);
        b.setBlockData(d, false);
    }

    private static void face(Block b, Material m, BlockFace f) {
        var d = m.createBlockData();
        if (d instanceof org.bukkit.block.data.FaceAttachable a) a.setAttachedFace(org.bukkit.block.data.FaceAttachable.AttachedFace.FLOOR);
        if (d instanceof Directional dir) dir.setFacing(f);
        b.setBlockData(d, false);
    }

    private static void stair(Block b, Material m, BlockFace up, boolean flip) {
        var d = (org.bukkit.block.data.type.Stairs) m.createBlockData();
        d.setFacing(up);
        d.setHalf(flip ? Bisected.Half.TOP : Bisected.Half.BOTTOM);
        b.setBlockData(d, false);
    }

    private static void lantern(Block b, boolean hanging) { lantern(b, LANTERN, hanging); }

    private static void lantern(Block b, Material m, boolean hanging) {
        var d = (Lantern) m.createBlockData();
        d.setHanging(hanging);
        b.setBlockData(d, false);
    }

    /** 한꺼번에 놓은 울타리·유리판·담은 서로 이어지지 않으므로 이웃을 보고 잇는다 */
    private void connect() {
        int e = r + REACH + 2;
        BlockFace[] sides = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
        for (int dx = -e; dx <= e; dx++) for (int dz = -e; dz <= e; dz++) for (int y = 0; y < 20; y++) {
            var b = w.getBlockAt(cx + dx, cy + y, cz + dz);
            var data = b.getBlockData();
            if (data instanceof Wall wall) {
                var on = new boolean[4];
                for (int i = 0; i < 4; i++) {
                    on[i] = joins(b, sides[i]);
                    wall.setHeight(sides[i], on[i] ? Wall.Height.LOW : Wall.Height.NONE);
                }
                wall.setUp(!(on[0] && on[2] && !on[1] && !on[3] || on[1] && on[3] && !on[0] && !on[2]));
                b.setBlockData(wall, false);
            } else if (data instanceof MultipleFacing m && !(data instanceof Leaves) && m.getAllowedFaces().size() == 4) {
                for (var f : sides) m.setFace(f, joins(b, f));
                b.setBlockData(m, false);
            }
        }
    }

    private static boolean joins(Block b, BlockFace f) {
        var o = b.getRelative(f);
        return o.getType() == b.getType() || o.getType().isOccluding();
    }
}
