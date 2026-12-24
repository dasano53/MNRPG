package kr.jhrpg.plugin;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.block.data.type.Wall;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** 월드가 생기기 전에 건물을 미리 그려 두는 종이. 청크가 만들어질 때 그 청크 몫만 옮겨 적는다. */
final class Canvas {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    private static final Map<String, BlockData> CACHE = new ConcurrentHashMap<>();

    /** (청크 x, 청크 z) → 16칸 높이 구간마다 블록 4096개 (null = 땅 그대로) */
    private final Map<Long, Map<Integer, BlockData[]>> chunks = new HashMap<>();
    private final Set<Long> taken = new HashSet<>();

    static BlockData data(String spec) {
        return CACHE.computeIfAbsent(spec, Bukkit::createBlockData);
    }

    static long key(int a, int b) { return (long) a << 32 ^ b & 0xffffffffL; }

    void set(int x, int y, int z, BlockData d) {
        chunks.computeIfAbsent(key(x >> 4, z >> 4), k -> new HashMap<>())
                .computeIfAbsent(y >> 4, k -> new BlockData[4096])[(y & 15) << 8 | (z & 15) << 4 | x & 15] = d;
    }

    void set(int x, int y, int z, String spec) { set(x, y, z, data(spec)); }

    BlockData get(int x, int y, int z) {
        var c = chunks.get(key(x >> 4, z >> 4));
        var s = c == null ? null : c.get(y >> 4);
        return s == null ? null : s[(y & 15) << 8 | (z & 15) << 4 | x & 15];
    }

    /** 이 칸에는 나무와 풀이 자라지 않고, 다른 건물도 들어서지 않는다 */
    void take(int x, int z) { taken.add(key(x, z)); }

    boolean taken(int x, int z) { return taken.contains(key(x, z)); }

    interface Sink { void put(int x, int y, int z, BlockData d); }

    void copy(int cx, int cz, Sink out) {
        var c = chunks.get(key(cx, cz));
        if (c == null) return;
        c.forEach((sy, cells) -> {
            for (int i = 0; i < 4096; i++) if (cells[i] != null) out.put(i & 15, sy * 16 + (i >> 8), i >> 4 & 15, cells[i]);
        });
    }

    /** 울타리·유리판·담을 이웃에 잇는다. 다 그린 뒤 한 번 부른다. */
    void connect() {
        chunks.forEach((k, c) -> c.forEach((sy, cells) -> {
            int bx = (int) (k >> 32) * 16, bz = (int) (long) k * 16;
            for (int i = 0; i < 4096; i++) {
                if (cells[i] == null) continue;
                int x = bx + (i & 15), y = sy * 16 + (i >> 8), z = bz + (i >> 4 & 15);
                if (cells[i] instanceof Wall) {
                    var w = (Wall) cells[i].clone();
                    var on = new boolean[4];
                    for (int s = 0; s < 4; s++) {
                        on[s] = joins(w, x, y, z, SIDES[s]);
                        w.setHeight(SIDES[s], on[s] ? Wall.Height.LOW : Wall.Height.NONE);
                    }
                    w.setUp(!(on[0] && on[2] && !on[1] && !on[3] || on[1] && on[3] && !on[0] && !on[2]));
                    cells[i] = w;
                } else if (cells[i] instanceof MultipleFacing && !(cells[i] instanceof Leaves)) {
                    var m = (MultipleFacing) cells[i].clone();
                    if (m.getAllowedFaces().size() != 4) continue;
                    for (var f : SIDES) m.setFace(f, joins(m, x, y, z, f));
                    cells[i] = m;
                }
            }
        }));
    }

    private boolean joins(BlockData me, int x, int y, int z, BlockFace f) {
        var o = get(x + f.getModX(), y, z + f.getModZ());
        return o != null && (o.getMaterial() == me.getMaterial() || o.getMaterial().isOccluding());
    }

    static BlockData data(Material m) { return data(m.getKey().toString()); }
}
