package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import net.kyori.adventure.key.Key;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 권능 이펙트의 도형 (tools/gen_shapes.py). 두께가 있는 도트 그림 하나를 아이템 디스플레이로 띄우고,
 * 그림을 넘기면서 크기·방향·자리를 클라이언트가 부드럽게 잇게 한다. 색은 어두움·중간·밝음 셋을 함께 준다.
 * 그림의 위쪽이 '앞'이다. 어떤 권능이 무엇을 띄우는지는 SkillFx 에 있다.
 */
public final class Shapes {
    private enum Mode { FLOW, HOLD, LOOP }
    private record Sheet(int frames, Mode mode, int grow) {}

    /** HOLD 그림이 마지막에 부서지는 틱 */
    private static final int BREAK_TICKS = 6;
    /** 그림 한 변에 대한 두께 */
    private static final float DEPTH = 0.4f;
    private static final Vector3f UP = new Vector3f(0, 1, 0);

    private final JhRpgPlugin plugin;
    private final Map<String, Sheet> sheets = new HashMap<>();

    public Shapes(JhRpgPlugin plugin) {
        this.plugin = plugin;
        var yml = YamlConfiguration.loadConfiguration(new InputStreamReader(plugin.getResource("shapes.yml"), StandardCharsets.UTF_8));
        for (var id : yml.getKeys(false))
            sheets.put(id, new Sheet(yml.getInt(id + ".frames"), Mode.valueOf(yml.getString(id + ".mode", "").toUpperCase(Locale.ROOT)), yml.getInt(id + ".grow")));
    }

    // ── 방향 ──

    /** 그림의 위쪽을 up 으로, 앞면을 normal 쪽으로 두는 회전 */
    static Quaternionf face(Vector3f up, Vector3f normal) {
        var y = new Vector3f(up).normalize();
        var z = new Vector3f(normal).sub(new Vector3f(y).mul(normal.dot(y)));
        if (z.lengthSquared() < 1e-6) z.set(Math.abs(y.x) < 0.9 ? 1 : 0, 0, Math.abs(y.x) < 0.9 ? 0 : 1).sub(new Vector3f(y).mul(z.dot(y)));
        z.normalize();
        // 아이템 디스플레이는 그림을 y 축으로 반 바퀴 돌려 그린다. 되돌려 둔다
        return new Quaternionf().setFromNormalized(new Matrix3f(new Vector3f(y).cross(z), y, z)).rotateY((float) Math.PI);
    }

    /** 바닥에 눕힌다. 그림 위쪽 = dir */
    static Quaternionf flat(Vector dir) { return face(dir.toVector3f(), UP); }

    /** 세운다. 앞면이 dir 의 반대쪽(시전자)을 본다 */
    static Quaternionf stand(Vector dir) { return face(UP, dir.toVector3f().negate()); }

    /** dir 로 나아가는 면을 그 축으로 roll(도) 만큼 기울인다. 0 은 수평, 90 은 수직, 180 은 반대로 휘두르기 */
    static Quaternionf tilt(Vector dir, double roll) {
        var d = dir.toVector3f().normalize();
        return face(d, new Quaternionf().rotateAxis((float) Math.toRadians(roll), d).transform(face(d, UP).transform(new Vector3f(0, 0, -1))));
    }

    public Shape of(String id, Location at, int[] colors) { return new Shape(id, at, colors); }

    public final class Shape {
        private final String id;
        private final Sheet sheet;
        private final Location at;
        private final int[] colors;
        private Quaternionf from = new Quaternionf().rotateY((float) Math.PI), to;
        private float w0 = 1, h0 = 1, w1 = -1, h1 = -1, pivot, spin;
        private int life = 10, delay, moveTicks, travelTicks;
        private Vector travel;
        private Entity owner;
        private Vector offset;
        private double radius, angle, turn;
        private boolean orbit, worn, billboard;
        private ItemDisplay display;
        private boolean stopped;

        private Shape(String id, Location at, int[] colors) {
            this.id = id;
            this.sheet = sheets.get(id);
            if (sheet == null) throw new IllegalArgumentException("없는 도형: " + id);
            this.at = at.clone();
            this.at.setYaw(0);
            this.at.setPitch(0);
            this.colors = colors;
        }

        public Shape rot(Quaternionf q) { from = q; return this; }
        /** 수명 동안 이 방향으로 돌아간다 */
        public Shape rotTo(Quaternionf q) { to = q; return this; }
        public Shape size(double s) { return size(s, s); }
        public Shape size(double w, double h) { w0 = (float) w; h0 = (float) h; return this; }
        /** 수명 동안 이 크기가 된다 */
        public Shape grow(double s) { return grow(s, s); }
        public Shape grow(double w, double h) { w1 = (float) w; h1 = (float) h; return this; }
        /** 움직임(회전·크기)에 걸리는 틱. 없으면 수명 전체 */
        public Shape over(int ticks) { moveTicks = ticks; return this; }
        public Shape life(int ticks) { life = Math.max(2, ticks); return this; }
        public Shape delay(int ticks) { delay = ticks; return this; }
        /** 그림의 이 높이(-0.5 아래끝 ~ 0.5 위끝)를 기준점에 둔다 */
        public Shape pivot(double y) { pivot = (float) y; return this; }
        /** 그림 면 위에서 한 틱에 도는 각도 */
        public Shape spin(double degPerTick) { spin = (float) Math.toRadians(degPerTick); return this; }
        /** ticks 동안 이만큼 움직인다 */
        public Shape go(Vector way, int ticks) { travel = way; travelTicks = Math.clamp(ticks, 1, 59); return this; }
        /** 늘 보는 사람 쪽을 본다 */
        public Shape billboard() { billboard = true; return this; }
        /** 따라다닌다. off 는 세상 기준 */
        public Shape follow(Entity e, Vector off) { owner = e; offset = off; return this; }
        /** 몸에 붙는다. off 와 rot 은 남쪽(+z)을 볼 때 기준이고, 바라보는 쪽을 따라 함께 돈다 */
        public Shape wear(Entity e, Vector off) { worn = true; return follow(e, off); }
        /** 둘레를 돈다. 그림 앞면은 바깥을 본다 */
        public Shape orbit(Entity e, double r, double height, double start, double degPerTick) {
            orbit = true;
            radius = r;
            angle = Math.toRadians(start);
            turn = Math.toRadians(degPerTick);
            return follow(e, new Vector(0, height, 0));
        }

        public Shape show() {
            if (delay <= 0) spawn();
            else plugin.getServer().getRegionScheduler().runDelayed(plugin, at, t -> spawn(), delay);
            return this;
        }

        public void remove() {
            stopped = true;
            if (display != null) display.remove();
        }

        private void spawn() {
            if (stopped || owner != null && !alive()) return;
            var tf = pose(0);
            display = at.getWorld().spawn(place(0), ItemDisplay.class, d -> {
                d.setItemStack(item(0));
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setPersistent(false);
                d.setViewRange(2f);
                float box = 1.3f * Math.max(Math.max(w0, w1), Math.max(h0, h1));
                d.setDisplayWidth(box);
                d.setDisplayHeight(box);
                if (billboard) d.setBillboard(Display.Billboard.CENTER);
                d.setTeleportDuration(owner != null ? 2 : travelTicks); // 옮긴 뒤에 주면 순간이동한다
                d.setTransformation(tf);
            });
            boolean moves = to != null || w1 >= 0;
            int[] t = {0}, last = {0};
            display.getScheduler().runAtFixedRate(plugin, task -> {
                if (++t[0] >= life || owner != null && !alive()) {
                    task.cancel();
                    display.remove();
                    return;
                }
                int f = frame(t[0]);
                if (f != last[0]) display.setItemStack(item(last[0] = f));
                if (owner != null) display.teleport(place(t[0]));
                else if (travel != null && t[0] == 1) display.teleport(at.clone().add(travel));
                if (spin != 0 || orbit || worn) { // 계속 도는 것은 두 틱마다 다음 자세를 준다
                    if (t[0] % 2 == 1) tween(t[0] + 2, 2);
                } else if (moves && t[0] == 2) tween(life, moveTicks > 0 ? moveTicks : Math.max(1, life - 2)); // 첫 모습이 한 번 그려진 뒤라야 이어서 변한다
            }, null, 1L, 1L);
        }

        private boolean alive() { return owner.isValid() && !owner.isDead() && owner.getWorld().equals(at.getWorld()); }

        private void tween(int t, int ticks) {
            display.setInterpolationDelay(0);
            display.setInterpolationDuration(ticks);
            display.setTransformation(pose(t));
        }

        private Location place(int t) {
            if (owner == null) return at;
            var spot = owner.getLocation();
            var off = offset.clone();
            if (worn) off.rotateAroundY(-Math.toRadians(owner.getYaw()));
            if (orbit) off.add(new Vector(Math.sin(angle + turn * t) * radius, 0, Math.cos(angle + turn * t) * radius));
            spot.add(off);
            spot.setYaw(0);
            spot.setPitch(0);
            return spot;
        }

        private Transformation pose(int t) {
            float k = Math.min(1f, t / (float) (moveTicks > 0 ? moveTicks : life));
            var q = to == null ? new Quaternionf(from) : new Quaternionf(from).slerp(to, k);
            if (worn) q.premul(new Quaternionf().rotateY((float) -Math.toRadians(owner.getYaw())));
            if (orbit && !billboard) q.premul(new Quaternionf().rotateY((float) (angle + turn * t)));
            q.rotateZ(spin * t);
            float w = w1 < 0 ? w0 : w0 + (w1 - w0) * k, h = h1 < 0 ? h0 : h0 + (h1 - h0) * k;
            return new Transformation(q.transform(new Vector3f(0, -pivot * h, 0)), q, new Vector3f(w, h, Math.max(0.05f, Math.min(w, h) * DEPTH)), new Quaternionf());
        }

        private int frame(int t) {
            return switch (sheet.mode()) {
                case FLOW -> Math.min(sheet.frames() - 1, t * sheet.frames() / life);
                case LOOP -> t / 2 % sheet.frames();
                case HOLD -> {
                    int left = life - t, pieces = sheet.frames() - sheet.grow();
                    int fade = Math.min(BREAK_TICKS, life / 2);
                    yield left <= fade ? sheet.grow() + Math.min(pieces - 1, (fade - left) * pieces / fade) : Math.min(sheet.grow() - 1, t);
                }
            };
        }

        @SuppressWarnings("UnstableApiUsage")
        private ItemStack item(int frame) {
            var item = ItemStack.of(Material.PAPER);
            item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg", "shape/" + id));
            var data = CustomModelData.customModelData().addFloat(frame);
            for (int c : colors) data.addColor(Color.fromRGB(c));
            item.setData(DataComponentTypes.CUSTOM_MODEL_DATA, data);
            return item;
        }
    }
}
