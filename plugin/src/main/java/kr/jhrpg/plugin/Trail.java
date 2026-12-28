package kr.jhrpg.plugin;

import org.bukkit.Color;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.entity.Player;

import java.util.*;

/** 길 안내의 하얀 점선: 대륙의 길(continent.yml 의 roads)과 뱃길을 따라 목적지까지 잇고, 발 앞의 땅에 점을 찍는다. */
final class Trail {
    /** 길 위의 점 사이 간격, 점선의 간격과 길이 */
    private static final double STEP = 8, DOT = 1.5, FIRST = 2, LENGTH = 26;
    /** 화살표가 가리키는 점선 위의 거리 */
    private static final double LOOK = 14;
    /** 길이 아닌 곳, 가파른 곳, 바다를 한 칸 가는 값 (길 위는 1) */
    private static final double WILD = 1.35, STEEP = 4, WATER = 8, FERRY = 40;
    /** 길이 휘는 가장 큰 폭 */
    private static final int BEND = 14;
    private static final Particle.DustOptions WHITE = new Particle.DustOptions(Color.fromRGB(0xFFFBEA), 1.7f);

    private record Link(int to, double cost) {}

    /** 목적지까지 남은 값과 다음 점 (-1 이면 곧장 목적지로) */
    private record Route(double[] left, int[] next) {}

    /** 점선이 향하는 곳. ferry: 곧 배를 타야 한다 */
    record Ahead(double x, double z, boolean ferry) {}

    private final Continent land;
    private final List<double[]> nodes = new ArrayList<>();
    private final List<List<Link>> links = new ArrayList<>();
    /** 뱃사공 자리 → 건너편 자리 */
    private final Map<Integer, Integer> ferries = new HashMap<>();
    private final Map<Long, Route> routes = new HashMap<>();

    Trail(Continent land) {
        this.land = land;
        for (var road : land.roads) {
            int before = -1;
            for (int i = 1; i < road.size(); i++) {
                int[] a = road.get(i - 1), b = road.get(i);
                double len = Math.hypot(b[0] - a[0], b[1] - a[1]), ux = (b[0] - a[0]) / len, uz = (b[1] - a[1]) / len;
                int n = (int) Math.ceil(len / STEP);
                for (int k = before < 0 ? 0 : 1; k <= n; k++) {
                    double x = a[0] + ux * len * k / n, z = a[1] + uz * len * k / n, side = bend(x, z, ux, uz);
                    int now = node(x - uz * side, z + ux * side);
                    if (before >= 0) link(before, now, far(before, now));
                    before = now;
                }
            }
        }
        for (int i = 0; i < nodes.size(); i++) for (int j = i + 2; j < nodes.size(); j++) if (far(i, j) <= STEP * 1.5) link(i, j, far(i, j)); // 갈림길
        int roads = nodes.size();
        var docks = new HashMap<String, Integer>();
        for (var f : land.ferries.values()) {
            int dock = node(f.x(), f.z());
            docks.put(f.id(), dock);
            int near = 0;
            for (int i = 0; i < roads; i++) if (far(i, dock) < far(near, dock)) near = i;
            if (far(near, dock) < 60) link(dock, near, far(near, dock) * WILD);
        }
        for (var f : land.ferries.values()) {
            int from = docks.get(f.id()), to = docks.get(f.to());
            links.get(from).add(new Link(to, FERRY));
            ferries.put(from, to);
        }
    }

    /** 지도를 그릴 때 길이 조금씩 휘어져(gen_continent.py 의 along) 설정의 직선과 어긋난다: 길 한가운데까지 옆으로 몇 칸인지. 길이 안 보이는 도시 안은 0 */
    private double bend(double x, double z, double ux, double uz) {
        for (int d = 0; d <= BEND; d++) for (int s = -1; s <= 1; s += 2) {
            if (!road(x, z, ux, uz, d * s)) continue;
            int end = d * s;
            while (Math.abs(end) < BEND + 8 && road(x, z, ux, uz, end + s)) end += s;
            int start = d * s;
            while (Math.abs(start) < BEND + 8 && road(x, z, ux, uz, start - s)) start -= s;
            return (start + end) / 2.0;
        }
        return 0;
    }

    private boolean road(double x, double z, double ux, double uz, int side) {
        return land.zone((int) Math.round(x - uz * side), (int) Math.round(z + ux * side)) == Continent.Zone.ROAD;
    }

    private int node(double x, double z) {
        nodes.add(new double[]{x, z});
        links.add(new ArrayList<>());
        return nodes.size() - 1;
    }

    private double far(int a, int b) { return Math.hypot(nodes.get(a)[0] - nodes.get(b)[0], nodes.get(a)[1] - nodes.get(b)[1]); }

    private void link(int a, int b, double cost) {
        links.get(a).add(new Link(b, cost));
        links.get(b).add(new Link(a, cost));
    }

    /** 길을 벗어나 곧장 걷는 값 */
    private double walk(double ax, double az, double bx, double bz) {
        double d = Math.hypot(bx - ax, bz - az), sum = 0;
        int n = Math.max(1, (int) Math.ceil(d / 6)), high = land.top((int) ax, (int) az);
        for (int i = 1; i <= n; i++) {
            int x = (int) (ax + (bx - ax) * i / n), z = (int) (az + (bz - az) * i / n), top = land.top(x, z);
            sum += d / n * (land.zone(x, z) == Continent.Zone.SEA ? WATER : Math.abs(top - high) > 6 ? STEEP : WILD);
            high = top;
        }
        return sum;
    }

    private Route route(int gx, int gz) {
        return routes.computeIfAbsent((long) gx << 32 | gz & 0xFFFFFFFFL, k -> {
            var left = new double[nodes.size()];
            var next = new int[nodes.size()];
            Arrays.fill(next, -1);
            record Entry(int at, double cost) {}
            var queue = new PriorityQueue<Entry>(Comparator.comparingDouble(Entry::cost));
            for (int i = 0; i < left.length; i++) {
                left[i] = walk(nodes.get(i)[0], nodes.get(i)[1], gx, gz);
                queue.add(new Entry(i, left[i]));
            }
            while (!queue.isEmpty()) {
                var e = queue.poll();
                if (e.cost > left[e.at]) continue;
                for (var l : links.get(e.at)) { // 뱃길은 양쪽 뱃사공이 서로를 가리키므로 거꾸로 따라가도 같다
                    if (left[l.to] <= e.cost + l.cost) continue;
                    left[l.to] = e.cost + l.cost;
                    next[l.to] = e.at;
                    queue.add(new Entry(l.to, left[l.to]));
                }
            }
            return new Route(left, next);
        });
    }

    /** 지금 자리에서 목적지까지 지나는 점들. 배를 타는 곳에서 끊긴다 */
    private List<double[]> path(double x, double z, int gx, int gz) {
        var route = route(gx, gz);
        double best = walk(x, z, gx, gz);
        int at = -1;
        for (int i = 0; i < nodes.size(); i++) {
            var n = nodes.get(i);
            if (Math.hypot(n[0] - x, n[1] - z) + route.left[i] >= best) continue;
            double cost = walk(x, z, n[0], n[1]) + route.left[i];
            if (cost >= best) continue;
            best = cost;
            at = i;
        }
        var out = new ArrayList<double[]>();
        out.add(new double[]{x, z});
        while (at >= 0) {
            out.add(nodes.get(at));
            int to = route.next[at];
            if (to >= 0 && Objects.equals(ferries.get(at), to)) return out;
            at = to;
        }
        out.add(new double[]{gx + 0.5, gz + 0.5});
        return out;
    }

    /** 점선을 한 번 그리고 앞쪽의 한 점을 돌려준다. phase 를 번갈아 주면 점이 앞으로 흐른다 */
    Ahead show(Player p, int gx, int gz, boolean phase) {
        var path = path(p.getX(), p.getZ(), gx, gz);
        double skip = FIRST + (phase ? DOT / 2 : 0), walked = 0;
        int y = p.getLocation().getBlockY();
        double[] look = path.getLast();
        for (int i = 1; i < path.size() && walked < LENGTH; i++) {
            double[] a = path.get(i - 1), b = path.get(i);
            double d = Math.hypot(b[0] - a[0], b[1] - a[1]);
            for (; skip <= d && walked + skip < LENGTH; skip += DOT) {
                double x = a[0] + (b[0] - a[0]) * skip / d, z = a[1] + (b[1] - a[1]) * skip / d;
                int ground = ground(p.getWorld(), (int) Math.floor(x), y, (int) Math.floor(z));
                if (ground == Integer.MIN_VALUE) continue; // 벽 속이나 벼랑
                y = ground;
                p.spawnParticle(Particle.DUST, x, y + 0.15, z, 3, 0.04, 0.02, 0.04, 0, WHITE);
            }
            if (walked < LOOK && walked + d >= LOOK) look = new double[]{a[0] + (b[0] - a[0]) * (LOOK - walked) / d, a[1] + (b[1] - a[1]) * (LOOK - walked) / d};
            walked += d;
            skip = Math.max(0, skip - d);
        }
        var end = path.getLast();
        boolean ferry = Math.hypot(end[0] - gx, end[1] - gz) > 2 && Math.hypot(end[0] - p.getX(), end[1] - p.getZ()) < 24;
        return new Ahead(look[0], look[1], ferry);
    }

    /** 앞 점의 높이에서 가까운, 설 수 있는 땅 위 */
    private static int ground(World w, int x, int near, int z) {
        if (!w.isChunkLoaded(x >> 4, z >> 4)) return Integer.MIN_VALUE;
        for (int y = near + 2; y >= near - 5; y--) {
            var below = w.getBlockAt(x, y - 1, z);
            if ((below.isLiquid() || !below.isPassable() && !(below.getBlockData() instanceof Leaves)) && w.getBlockAt(x, y, z).isPassable() && !w.getBlockAt(x, y, z).isLiquid()) return y;
        }
        return Integer.MIN_VALUE;
    }
}
