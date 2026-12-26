package kr.jhrpg.plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 보스에게 가는 길의 기믹. 던전마다 탐험 구역에서 푸는 것(first)과 시련의 길에서 피하는 것(second)이 하나씩, 모두 다르다.
 * 2틱마다 tick 이 불리고 done 이 되면 Dungeons 가 다음 문을 연다. 함정은 최대 체력의 몇 % 로 아프고, 함정만으로 쓰러지지는 않는다.
 */
final class DungeonTrials {
    private DungeonTrials() {}

    static Trial first(Dungeons d, Dungeons.Run run) {
        return switch (run.def.theme()) {
            case ASH -> new Lamps(d, run, 0);
            case FROST -> new Bells(d, run);
            case EMBER -> new Lamps(d, run, 45 * 10);
            case MOSS -> new Nodes(d, run, "root_heart", "뿌리 심장", "shroomlight", 0);
            case MOON -> new FoxGates(d, run);
            case TIDE -> new Kegs(d, run);
            case SUN -> new Mirrors(d, run);
            case DRAGON -> new Nodes(d, run, "chain_crystal", "봉인 수정", "crying_obsidian", 40 * 10);
        };
    }

    static Trial second(Dungeons d, Dungeons.Run run) {
        return switch (run.def.theme()) {
            case ASH -> new Crumble(d, run);
            case FROST -> new Icicles(d, run);
            case EMBER -> new Jets(d, run);
            case MOSS -> new Still(d, run);
            case MOON -> new Memory(d, run);
            case TIDE -> new Wave(d, run);
            case SUN -> new Shade(d, run);
            case DRAGON -> new Breath(d, run);
        };
    }

    abstract static class Trial {
        final Dungeons d;
        final Dungeons.Run run;
        final DungeonSite s;
        final List<Entity> props = new ArrayList<>();
        final Random rnd = ThreadLocalRandom.current();
        /** 시작한 뒤 지난 횟수 (1 = 2틱) */
        int t;
        boolean done;

        Trial(Dungeons d, Dungeons.Run run) {
            this.d = d;
            this.run = run;
            this.s = run.site;
        }

        abstract void start();

        abstract void tick();

        /** 무엇을 해야 하는지 한 줄 */
        abstract String goal();

        /** 정보창에 보일 진행 */
        abstract String status();

        /** 블록을 눌렀을 때. 기믹의 물건이면 true */
        boolean click(Player p, int x, int y, int z) { return false; }

        void died(Entity e) {}

        void stop() {
            props.forEach(Entity::remove);
            props.clear();
        }

        // ── 도구 ──

        final Location at(double x, double y, double z) { return d.at(run, x, y, z); }

        final Block block(int x, int y, int z) { return d.block(run, x, y, z); }

        final void put(int x, int y, int z, String spec) { block(x, y, z).setBlockData(Canvas.data(spec), false); }

        final double rx(Player p) { return p.getLocation().getX() - run.def.arenaX(); }

        final double ry(Player p) { return p.getLocation().getY() - Dungeons.FLOOR_Y; }

        final double rz(Player p) { return p.getLocation().getZ(); }

        final List<Player> alive() { return run.online().stream().filter(p -> !p.isDead() && p.getGameMode() != GameMode.SPECTATOR && p.getWorld().getName().equals(Dungeons.WORLD)).toList(); }

        /** 시련의 길 안에 있는 사람 */
        final List<Player> walkers() { return alive().stream().filter(p -> rz(p) > s.c0 + 1 && rz(p) < s.c1 + 1).toList(); }

        final void sound(Location l, Sound snd, double vol, double pitch) { l.getWorld().playSound(l, snd, (float) vol, (float) pitch); }

        final void all(Sound snd, double vol, double pitch) { for (var p : alive()) p.playSound(p.getLocation(), snd, (float) vol, (float) pitch); }

        final void dust(Location l, int color, int n, double spread) { l.getWorld().spawnParticle(Particle.DUST, l, n, spread, spread, spread, new Particle.DustOptions(Color.fromRGB(color), 1.5f)); }

        final TextDisplay label(double x, double y, double z, String text) {
            var e = at(x, y, z).getWorld().spawn(at(x, y, z), TextDisplay.class, l -> {
                l.text(Component.text(text, NamedTextColor.YELLOW));
                l.setBillboard(Display.Billboard.CENTER);
                l.setBackgroundColor(Color.fromARGB(110, 0, 0, 0));
                l.setBrightness(new Display.Brightness(15, 15));
                l.setViewRange(0.35f);
                l.setPersistent(false);
            });
            props.add(e);
            return e;
        }

        final BlockDisplay prop(double x, double y, double z, String spec, Vector3f move, Vector3f size, int bright) {
            var e = at(x, y, z).getWorld().spawn(at(x, y, z), BlockDisplay.class, b -> {
                b.setBlock(Canvas.data(spec));
                b.setTransformation(new Transformation(move, new Quaternionf(), size, new Quaternionf()));
                if (bright > 0) b.setBrightness(new Display.Brightness(bright, bright));
                b.setPersistent(false);
                b.setViewRange(2f);
            });
            props.add(e);
            return e;
        }

        final void hurt(Player p, double share) { d.trap(p, share); }

        /** 북쪽 끝에 닿은 사람이 있으면 끝 */
        final void reach() { for (var p : alive()) if (rz(p) < s.c0 + 2.5 && ry(p) > 0) done = true; }

        final String left() {
            double best = alive().stream().mapToDouble(this::rz).min().orElse(s.c1);
            return "보스 문까지 " + Math.max(0, (int) (best - s.c0 - 2)) + "칸";
        }

        /** 물건 가까이에서 부하가 나타난다 */
        final void ambush(double x, double z, int n) {
            var kind = run.def.waves().getFirst().getFirst().mob();
            for (int i = 0; i < n; i++) { double a = Math.PI * 2 * i / n + rnd.nextDouble(); d.spawnNear(run, kind, x + Math.cos(a) * 3, z + Math.sin(a) * 3); }
        }
    }

    // ── 탐험 구역의 기믹 ──

    /** 화로에 불 붙이기 (잿빛 회랑) / 제한 시간 안에 밸브 잠그기 (잿불 왕좌) */
    private static final class Lamps extends Trial {
        private final int limit;
        private final boolean[] on;
        private final TextDisplay[] labels;
        private int left;

        Lamps(Dungeons d, Dungeons.Run run, int limit) {
            super(d, run);
            this.limit = limit;
            on = new boolean[s.goals.size()];
            labels = new TextDisplay[on.length];
        }

        String goal() { return limit > 0 ? "밸브 3개를 45초 안에 모두 잠가 쇳물을 식히세요" : "꺼진 화로 4개를 찾아 우클릭해 불을 붙이세요"; }

        String status() { return (limit > 0 ? "밸브 " : "화로 ") + count() + "/" + on.length + (left > 0 ? "  " + (left + 9) / 10 + "초" : ""); }

        private int count() { int n = 0; for (var b : on) if (b) n++; return n; }

        void start() {
            for (int i = 0; i < on.length; i++) {
                var g = s.goals.get(i);
                show(i);
                labels[i] = label(g[0] + 0.5, limit > 0 ? 3.4 : 3, g[1] + 0.5, limit > 0 ? "열린 밸브 · 우클릭" : "꺼진 화로 · 우클릭");
            }
            if (limit > 0) bridge(false);
        }

        private void show(int i) {
            var g = s.goals.get(i);
            if (limit > 0) { put(g[0], 1, g[1], "polished_blackstone"); put(g[0], 2, g[1], "copper_bulb[lit=" + !on[i] + "]"); put(g[0], 3, g[1], "lever[face=floor,powered=" + on[i] + "]"); }
            else { put(g[0], 1, g[1], "polished_blackstone"); put(g[0], 2, g[1], on[i] ? "campfire[lit=true]" : "campfire[lit=false]"); }
        }

        /** 쇳물이 굳어 생기는 다리 */
        private void bridge(boolean up) {
            for (int z = s.a0 + 12; z <= s.a0 + 20; z++) for (int x = -3; x <= 3; x++) put(x, 0, z, up ? DungeonSite.rnd(x, 1, z) < 0.25 ? "magma_block" : "obsidian" : "air");
        }

        boolean click(Player p, int x, int y, int z) {
            for (int i = 0; i < on.length; i++) {
                var g = s.goals.get(i);
                if (g[0] != x || g[1] != z || y < 1 || y > 3) continue;
                if (on[i] || done) return true;
                on[i] = true;
                show(i);
                labels[i].text(Component.text(limit > 0 ? "잠겼다" : "타오른다", NamedTextColor.GREEN));
                sound(at(x, 2, z), limit > 0 ? Sound.BLOCK_IRON_TRAPDOOR_CLOSE : Sound.ITEM_FIRECHARGE_USE, 1.2, 0.8);
                at(x, 2, z).getWorld().spawnParticle(limit > 0 ? Particle.CLOUD : Particle.FLAME, at(x + 0.5, 3, z + 0.5), 30, 0.3, 0.4, 0.3, 0.03);
                if (limit > 0 && left == 0) left = limit;
                if (count() == on.length) {
                    left = 0;
                    done = true;
                    if (limit > 0) { bridge(true); all(Sound.BLOCK_LAVA_EXTINGUISH, 1, 0.6); run.notice(Component.text("쇳물이 굳어 다리가 되었습니다", NamedTextColor.GOLD), 4); }
                } else ambush(x, z, 2);
                return true;
            }
            return false;
        }

        void tick() {
            if (left > 0 && --left == 0) {
                Arrays.fill(on, false);
                for (int i = 0; i < on.length; i++) { show(i); labels[i].text(Component.text("열린 밸브 · 우클릭", NamedTextColor.YELLOW)); }
                run.notice(Component.text("압력이 다시 차올라 밸브가 모두 열렸습니다", NamedTextColor.RED), 4);
                all(Sound.BLOCK_FIRE_EXTINGUISH, 1, 0.6);
            }
            if (limit == 0 || t % 4 != 0) return;
            for (int i = 0; i < on.length; i++) if (!on[i]) { var g = s.goals.get(i); at(0, 0, 0).getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, at(g[0] + 0.5, 3.6, g[1] + 0.5), 1, 0.1, 0.1, 0.1, 0.02); }
        }
    }

    /** 무덤 넷의 촛불 수가 종을 칠 차례를 알려 준다 (서리 묘소) */
    private static final class Bells extends Trial {
        private static final String[] COLOR = {"red", "light_blue", "yellow", "lime"}, NAME = {"붉은", "푸른", "노란", "초록"};
        /** order[c]: 색 c 의 차례 (0부터) */
        private final Integer[] order = {0, 1, 2, 3};
        private int next;

        Bells(Dungeons d, Dungeons.Run run) { super(d, run); }

        String goal() { return "무덤 네 곳의 촛불 수를 세어, 적은 색부터 차례로 종을 치세요"; }

        String status() { return "종 " + next + "/4"; }

        int order(int color) { return order[color]; }

        void start() {
            Collections.shuffle(Arrays.asList(order), rnd);
            var place = new ArrayList<>(List.of(0, 1, 2, 3));
            Collections.shuffle(place, rnd);
            for (int c = 0; c < 4; c++) {
                var g = s.goals.get(place.get(c));
                put(g[0], 0, g[1], COLOR[c] + "_concrete");
                put(g[0], 1, g[1], COLOR[c] + "_candle[candles=" + (order[c] + 1) + ",lit=true]");
                label(g[0] + 0.5, 2.6, g[1] + 0.5, NAME[c] + " 촛불의 무덤");
                var b = s.goals.get(4 + c);
                put(b[0], 0, b[1], COLOR[c] + "_concrete");
                put(b[0], 1, b[1], COLOR[c] + "_concrete");
                put(b[0], 2, b[1], "bell[attachment=floor,facing=south]");
                label(b[0] + 0.5, 3.6, b[1] + 0.5, NAME[c] + " 종");
            }
        }

        boolean click(Player p, int x, int y, int z) {
            for (int c = 0; c < 4; c++) {
                var b = s.goals.get(4 + c);
                if (b[0] != x || b[1] != z || y < 1 || y > 2) continue;
                if (done) return true;
                sound(at(x, 2, z), Sound.BLOCK_BELL_USE, 2, 0.7 + c * 0.2);
                if (order[c] == next) {
                    dust(at(x + 0.5, 3, z + 0.5), 0x8fe6ff, 30, 0.4);
                    if (++next == 4) { done = true; all(Sound.BLOCK_BELL_RESONATE, 1, 0.8); }
                } else {
                    next = 0;
                    run.notice(Component.text("종소리가 어긋났습니다. 무덤이 열립니다!", NamedTextColor.RED), 3);
                    all(Sound.ENTITY_SKELETON_HORSE_DEATH, 0.8, 0.6);
                    ambush(x, z + 5, 3);
                }
                return true;
            }
            return false;
        }

        void tick() {}
    }

    /** 부숴야 하는 것 (잠든 거상의 뜰의 뿌리 심장 / 화산룡의 둥지의 봉인 수정). window 안에 모두 부수지 못하면 되살아난다 */
    private static final class Nodes extends Trial {
        private final String mob, name, look;
        private final int window;
        private final LivingEntity[] body;
        private final BlockDisplay[] shell;
        private final boolean[] broken;
        private final boolean[] met;
        private int left;

        Nodes(Dungeons d, Dungeons.Run run, String mob, String name, String look, int window) {
            super(d, run);
            this.mob = mob; this.name = name; this.look = look; this.window = window;
            int n = s.goals.size();
            body = new LivingEntity[n]; shell = new BlockDisplay[n]; broken = new boolean[n]; met = new boolean[n];
        }

        String goal() { return window > 0 ? "봉인 수정 3개를 40초 안에 모두 부수세요. 늦으면 되살아납니다" : "숲에 숨은 뿌리 심장 4개를 찾아 부수세요"; }

        String status() { return name + " " + count() + "/" + broken.length + (left > 0 ? "  " + (left + 9) / 10 + "초" : ""); }

        private int count() { int n = 0; for (var b : broken) if (b) n++; return n; }

        void start() { for (int i = 0; i < broken.length; i++) grow(i); }

        private void grow(int i) {
            var g = s.goals.get(i);
            broken[i] = false;
            body[i] = d.spawnNode(run, mob, at(g[0] + 0.5, 1, g[1] + 0.5));
            if (shell[i] == null) shell[i] = prop(g[0] + 0.5, 1.2, g[1] + 0.5, look, new Vector3f(-0.8f, 0, -0.8f), new Vector3f(1.6f), 15);
        }

        void died(Entity e) {
            for (int i = 0; i < body.length; i++) {
                if (body[i] == null || !body[i].getUniqueId().equals(e.getUniqueId()) || broken[i]) continue;
                broken[i] = true;
                var g = s.goals.get(i);
                shell[i].remove();
                shell[i] = null;
                var c = at(g[0] + 0.5, 2, g[1] + 0.5);
                c.getWorld().spawnParticle(Particle.BLOCK, c, 60, 0.6, 0.6, 0.6, Canvas.data(look));
                sound(c, window > 0 ? Sound.BLOCK_GLASS_BREAK : Sound.BLOCK_WOOD_BREAK, 1.6, 0.6);
                if (window > 0 && left == 0) left = window;
                if (count() == broken.length) { left = 0; done = true; }
            }
        }

        void tick() {
            for (int i = 0; i < body.length; i++) {
                var g = s.goals.get(i);
                if (broken[i]) continue;
                if (!body[i].isValid()) { grow(i); continue; } // 죽지 않고 사라졌으면 다시
                float k = 1.6f + 0.18f * (float) Math.sin(t * 0.35 + i);
                if (t % 3 == 0) { shell[i].setInterpolationDelay(0); shell[i].setInterpolationDuration(6); shell[i].setTransformation(new Transformation(new Vector3f(-k / 2, 0, -k / 2), new Quaternionf(), new Vector3f(k), new Quaternionf())); }
                if (t % 5 == 0) dust(at(g[0] + 0.5, 2.4, g[1] + 0.5), run.def.theme().color, 4, 0.8);
                if (t % 15 == 0) sound(at(g[0], 2, g[1]), Sound.ENTITY_WARDEN_HEARTBEAT, 1.4, 1);
                if (!met[i]) for (var p : alive()) if (Math.hypot(rx(p) - g[0], rz(p) - g[1]) < 9) { met[i] = true; ambush(g[0], g[1], 2); break; }
            }
            if (left > 0 && --left == 0) {
                for (int i = 0; i < broken.length; i++) if (broken[i]) grow(i);
                run.notice(Component.text("부서진 수정이 용의 숨결로 되살아났습니다", NamedTextColor.RED), 4);
                all(Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1, 0.6);
            }
        }
    }

    /** 문 셋 가운데 등불이 아홉인 문만 진짜다. 틀리면 처음으로 (달그림자 사당) */
    private static final class FoxGates extends Trial {
        private static final int[] X = {-16, 0, 16};
        final int[] right = new int[3];
        private final Map<UUID, Double> before = new HashMap<>();
        private int passed;

        FoxGates(Dungeons d, Dungeons.Run run) { super(d, run); }

        String goal() { return "등불이 정확히 아홉 개 켜진 문으로만 지나가세요. 구미호의 꼬리는 아홉입니다"; }

        String status() { return "여우 문 " + passed + "/3"; }

        private int z(int row) { return s.a0 + 10 + (2 - row) * 14; }

        void start() { for (int r = 0; r < 3; r++) light(r); }

        private void light(int r) {
            right[r] = rnd.nextInt(3);
            for (int g = 0; g < 3; g++) {
                int n = g == right[r] ? 9 : rnd.nextBoolean() ? 8 : rnd.nextBoolean() ? 7 : 10;
                for (int i = 0; i < 10; i++) put(X[g] - 2 + i % 5, i < 5 ? 8 : 7, z(r) + 1, i < n ? "pearlescent_froglight" : "gray_concrete");
            }
        }

        void tick() {
            for (var p : alive()) {
                double z = rz(p), x = rx(p);
                var old = before.put(p.getUniqueId(), z);
                if (old == null) continue;
                for (int r = 0; r < 3; r++) {
                    if (!(old > z(r) && z <= z(r))) continue;
                    int g = x < -8 ? 0 : x > 8 ? 2 : 1;
                    if (g == right[r]) {
                        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1, 1 + r * 0.2f);
                        passed = Math.max(passed, r + 1);
                        if (r == 2) done = true;
                        else if (passed == r + 1) ambush(X[g], z(r) - 7, 2);
                    } else {
                        p.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, p.getLocation().add(0, 1, 0), 40, 0.4, 0.8, 0.4, 0.05);
                        light(r);
                        before.remove(p.getUniqueId());
                        d.toCheckpoint(run, p);
                        plugin().hud().notice(p, Component.text("여우불에 홀려 처음으로 돌아왔습니다", NamedTextColor.LIGHT_PURPLE), 3);
                        p.playSound(p.getLocation(), Sound.ENTITY_FOX_SCREECH, 1, 0.8f);
                    }
                    break;
                }
            }
        }

        private JhRpgPlugin plugin() { return d.plugin(); }
    }

    /** 화약통 셋을 날라 대포로 문을 부순다 (난파선의 만) */
    private static final class Kegs extends Trial {
        private final UUID[] carrier = new UUID[3];
        private final boolean[] loaded = new boolean[3];
        private final BlockDisplay[] held = new BlockDisplay[3];

        Kegs(Dungeons d, Dungeons.Run run) { super(d, run); }

        String goal() { return "화약통 3개를 하나씩 들어 문 앞 대포로 나르세요. 드는 동안 느려집니다"; }

        String status() { return "대포 화약 " + count() + "/3"; }

        private int count() { int n = 0; for (var b : loaded) if (b) n++; return n; }

        void start() {
            for (int i = 0; i < 3; i++) { home(i); var g = s.goals.get(i); label(g[0] + 0.5, 2.6, g[1] + 0.5, "화약통 · 우클릭해 들기"); }
            var c = s.goals.get(3);
            put(c[0], 1, c[1], "polished_blackstone"); put(c[0], 1, c[1] - 1, "blackstone"); put(c[0], 2, c[1] - 1, "blackstone"); put(c[0], 2, c[1] - 2, "blackstone"); put(c[0], 2, c[1], "cauldron");
            put(c[0] - 1, 1, c[1], "dark_oak_trapdoor[half=bottom,open=true,facing=west]"); put(c[0] + 1, 1, c[1], "dark_oak_trapdoor[half=bottom,open=true,facing=east]");
            label(c[0] + 0.5, 3.8, c[1] + 0.5, "녹슨 대포 · 화약통을 들고 우클릭");
        }

        private void home(int i) { var g = s.goals.get(i); carrier[i] = null; if (held[i] != null) { held[i].remove(); held[i] = null; } put(g[0], 1, g[1], "barrel[facing=up]"); }

        boolean click(Player p, int x, int y, int z) {
            for (int i = 0; i < 3; i++) {
                var g = s.goals.get(i);
                if (g[0] != x || g[1] != z || y != 1 || carrier[i] != null || loaded[i]) continue;
                if (Arrays.asList(carrier).contains(p.getUniqueId())) { p.sendMessage(Component.text("한 번에 하나만 들 수 있습니다.", NamedTextColor.RED)); return true; }
                carrier[i] = p.getUniqueId();
                put(x, 1, z, "air");
                held[i] = prop(rx(p), ry(p) + 2.1, rz(p), "barrel[facing=up]", new Vector3f(-0.35f, 0, -0.35f), new Vector3f(0.7f), 0);
                held[i].setTeleportDuration(3);
                sound(p.getLocation(), Sound.BLOCK_BARREL_OPEN, 1, 0.8);
                ambush(x, z, 2);
                return true;
            }
            var c = s.goals.get(3);
            if (Math.abs(x - c[0]) > 1 || Math.abs(z - c[1] + 1) > 1 || y > 2) return false;
            for (int i = 0; i < 3; i++) if (p.getUniqueId().equals(carrier[i])) {
                loaded[i] = true;
                carrier[i] = null;
                held[i].remove();
                held[i] = null;
                p.removePotionEffect(PotionEffectType.SLOWNESS);
                sound(at(x, 2, z), Sound.ENTITY_TNT_PRIMED, 1.4, 1);
                if (count() == 3) fire();
            }
            return true;
        }

        private void fire() {
            done = true;
            var c = s.goals.get(3);
            var hit = at(0.5, 3, s.gateZ(0));
            at(0, 0, 0).getWorld().spawnParticle(Particle.EXPLOSION, at(c[0] + 0.5, 2.5, c[1] - 3), 4, 0.3, 0.3, 0.3);
            hit.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, hit, 2, 1, 1, 0);
            all(Sound.ENTITY_GENERIC_EXPLODE, 1.4, 0.7);
        }

        void tick() {
            for (int i = 0; i < 3; i++) {
                if (carrier[i] == null) { if (!loaded[i] && t % 6 == 0) { var g = s.goals.get(i); dust(at(g[0] + 0.5, 2.2, g[1] + 0.5), 0xffd060, 2, 0.3); } continue; }
                var p = Bukkit.getPlayer(carrier[i]);
                if (p == null || !alive().contains(p)) { home(i); continue; }
                held[i].teleport(p.getLocation().add(0, 2.1, 0));
                if (t % 10 == 0) p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 0, true, false));
            }
        }
    }

    /** 거울을 돌려 햇빛을 해의 눈까지 잇는다 (해무덤 신전) */
    private static final class Mirrors extends Trial {
        private static final String[] FACE = {"north", "east", "south", "west"};
        private static final int[] DX = {0, 1, 0, -1}, DZ = {-1, 0, 1, 0};
        final int[] dir = new int[4];
        private final List<Entity> beam = new ArrayList<>();
        private int lit;

        Mirrors(Dungeons d, Dungeons.Run run) { super(d, run); }

        String goal() { return "거울을 우클릭해 돌려서 햇빛을 북서쪽 벽의 해의 눈까지 이으세요"; }

        String status() { return "빛이 닿은 거울 " + lit + "/4"; }

        /** 거울 i 의 정답 방향: 다음 자리 쪽 */
        int answer(int i) {
            var a = s.goals.get(i + 1);
            var b = s.goals.get(i + 2);
            return b[0] > a[0] ? 1 : b[0] < a[0] ? 3 : b[1] < a[1] ? 0 : 2;
        }

        void start() {
            for (int i = 0; i < 4; i++) {
                dir[i] = (answer(i) + 1 + rnd.nextInt(3)) % 4;
                var g = s.goals.get(i + 1);
                put(g[0], 1, g[1], "chiseled_red_sandstone");
                put(g[0], 2, g[1], "gold_block");
                show(i);
                label(g[0] + 0.5, 4.2, g[1] + 0.5, "해의 거울 · 우클릭해 돌리기");
            }
            var e = s.goals.get(5);
            put(e[0], 1, e[1], "chiseled_red_sandstone"); put(e[0], 2, e[1], "gold_block"); put(e[0], 3, e[1], "redstone_lamp[lit=false]");
            label(e[0] + 0.5, 4.6, e[1] + 0.5, "해의 눈");
            trace();
        }

        private void show(int i) { var g = s.goals.get(i + 1); put(g[0], 3, g[1], "end_rod[facing=" + FACE[dir[i]] + "]"); }

        boolean click(Player p, int x, int y, int z) {
            for (int i = 0; i < 4; i++) {
                var g = s.goals.get(i + 1);
                if (g[0] != x || g[1] != z || y < 1 || y > 3) continue;
                if (done) return true;
                dir[i] = (dir[i] + 1) % 4;
                show(i);
                sound(at(x, 2, z), Sound.BLOCK_GRINDSTONE_USE, 0.8, 1.4);
                int was = lit;
                trace();
                if (lit > was && !done) { all(Sound.BLOCK_BEACON_POWER_SELECT, 0.7, 1 + lit * 0.15); ambush(g[0], g[1], 2); }
                return true;
            }
            return false;
        }

        /** 빛줄기를 다시 긋는다 */
        private void trace() {
            beam.forEach(Entity::remove);
            props.removeAll(beam);
            beam.clear();
            int x = s.goals.get(0)[0], z = s.goals.get(0)[1], way = 0;
            lit = 0;
            for (int hop = 0; hop < 6; hop++) {
                int n = 0, hit = -1;
                int x0 = x, z0 = z;
                while (n++ < 60 && hit < 0) {
                    x += DX[way]; z += DZ[way];
                    for (int i = 1; i < 6; i++) if (s.goals.get(i)[0] == x && s.goals.get(i)[1] == z) hit = i;
                    if (hit < 0 && block(x, 3, z).getType().isOccluding()) break;
                }
                float len = Math.abs(x - x0) + Math.abs(z - z0);
                float w = 0.22f;
                var size = DX[way] != 0 ? new Vector3f(len * DX[way], w, w) : new Vector3f(w, w, len * DZ[way]);
                beam.add(prop(x0 + 0.5, 3.4, z0 + 0.5, "ochre_froglight", DX[way] != 0 ? new Vector3f(0, 0, -w / 2) : new Vector3f(-w / 2, 0, 0), size, 15));
                if (hit < 0) return;
                if (hit == 5) {
                    if (lit < 4) return;
                    done = true;
                    put(x, 3, z, "redstone_lamp[lit=true]");
                    dust(at(x + 0.5, 4, z + 0.5), 0xffc44a, 80, 1);
                    all(Sound.BLOCK_BEACON_ACTIVATE, 1, 1.2);
                    return;
                }
                lit = Math.max(lit, hit);
                way = dir[hit - 1];
            }
        }

        void tick() {}
    }

    // ── 시련의 길 ──

    /** 밟으면 잠시 뒤 무너지는 다리 (잿빛 회랑) */
    private static final class Crumble extends Trial {
        private final Map<Integer, Integer> shake = new HashMap<>(), gone = new HashMap<>();

        Crumble(Dungeons d, Dungeons.Run run) { super(d, run); }

        String goal() { return "다리는 밟으면 무너집니다. 끊긴 곳을 뛰어넘으며 디딤터까지 달리세요"; }

        String status() { return left(); }

        private boolean weak(int z) { int k = z - s.c0; return k >= 6 && k <= 39 && !(k >= 16 && k <= 18) && !(k >= 28 && k <= 30); }

        private void row(int z, boolean on) { for (int x = -1; x <= 1; x++) put(x, 0, z, on ? "cracked_deepslate_bricks" : "air"); }

        /** 처음부터 끊겨 있는 줄 */
        private boolean gap(int z) { return (z - s.c0) % 5 == 3; }

        void start() { for (int z = s.c0; z <= s.c1; z++) if (weak(z)) row(z, !gap(z)); }

        void tick() {
            for (var p : walkers()) {
                int z = (int) Math.floor(rz(p));
                if (ry(p) > 0.9 && ry(p) < 1.3 && weak(z) && !gap(z) && !gone.containsKey(z) && shake.putIfAbsent(z, 7) == null) sound(p.getLocation(), Sound.BLOCK_DEEPSLATE_BREAK, 0.8, 0.7);
            }
            shake.entrySet().removeIf(e -> {
                e.setValue(e.getValue() - 1);
                at(0, 0, 0).getWorld().spawnParticle(Particle.BLOCK, at(0.5, 0, e.getKey() + 0.5), 4, 1, 0.1, 0.4, Canvas.data("cracked_deepslate_bricks"));
                if (e.getValue() > 0) return false;
                row(e.getKey(), false);
                gone.put(e.getKey(), 45);
                return true;
            });
            gone.entrySet().removeIf(e -> {
                e.setValue(e.getValue() - 1);
                if (e.getValue() > 0) return false;
                row(e.getKey(), true);
                return true;
            });
            reach();
        }
    }

    /** 고드름이 발밑으로 떨어지는 굴 (서리 묘소) */
    private static final class Icicles extends Trial {
        private record Drop(double x, double z, int at, BlockDisplay ice) {}

        private final List<Drop> drops = new ArrayList<>();

        Icicles(Dungeons d, Dungeons.Run run) { super(d, run); }

        String goal() { return "바닥에 붉은 원이 보이면 비키세요. 고드름이 떨어집니다"; }

        String status() { return left(); }

        void start() {}

        void tick() {
            if (t % 9 == 0) for (var p : walkers()) for (int i = 0; i < 3; i++) {
                double x = rx(p) + (i == 0 ? 0 : rnd.nextGaussian() * 4), z = rz(p) - rnd.nextDouble(9); // 달리는 앞쪽에 떨어진다
                if (z < s.c0 + 1) continue;
                drops.add(new Drop(x, z, t + 12, prop(x, 11, z, "packed_ice", new Vector3f(-0.4f, 0, -0.4f), new Vector3f(0.8f, 2.4f, 0.8f), 12)));
            }
            drops.removeIf(o -> {
                int left = o.at - t;
                if (left > 0) {
                    if (left % 2 == 0) for (int i = 0; i < 14; i++) { double a = i * Math.PI / 7; o.ice.getWorld().spawnParticle(Particle.DUST, at(o.x + Math.cos(a) * 1.8, 1.15, o.z + Math.sin(a) * 1.8), 1, Boss.WARN_DUST); }
                    if (left == 4) { o.ice.setTeleportDuration(7); o.ice.teleport(at(o.x, 1, o.z)); }
                    return false;
                }
                o.ice.remove();
                props.remove(o.ice);
                var c = at(o.x, 1.2, o.z);
                c.getWorld().spawnParticle(Particle.BLOCK, c, 30, 0.8, 0.3, 0.8, Canvas.data("packed_ice"));
                sound(c, Sound.BLOCK_GLASS_BREAK, 0.8, 0.7);
                for (var p : walkers()) if (Math.hypot(rx(p) - o.x, rz(p) - o.z) < 1.9 && ry(p) < 3.5) { hurt(p, 0.14); p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1)); }
                return true;
            });
            reach();
        }
    }

    /** 세 줄씩 번갈아 솟는 불기둥 (잿불 왕좌) */
    private static final class Jets extends Trial {
        private final Map<UUID, Integer> safeUntil = new HashMap<>();

        Jets(Dungeons d, Dungeons.Run run) { super(d, run); }

        String goal() { return "불줄기는 번갈아 솟습니다. 꺼진 틈에 한 줄씩 건너세요"; }

        String status() { return left(); }

        void start() {}

        void tick() {
            int cycle = t % 36, on = cycle / 12, k = cycle % 12;
            var w = at(0, 0, 0).getWorld();
            var here = walkers();
            if (here.isEmpty()) return;
            for (int row = 0; row < 9; row++) {
                int z = s.c0 + 5 + row * 4;
                boolean lit = row % 3 == on && k >= 1 && k <= 8, soon = row % 3 == (on + 1) % 3 && k >= 7;
                if (soon && t % 2 == 0) w.spawnParticle(Particle.SMOKE, at(0.5, 1.2, z + 0.5), 22, 4.5, 0.1, 0.2, 0.02);
                if (!lit) continue;
                if (k == 1) sound(at(0, 1, z), Sound.ITEM_FIRECHARGE_USE, 0.7, 0.8);
                for (int x = -9; x <= 9; x += 2) w.spawnParticle(Particle.FLAME, at(x + 0.5, 1.2 + rnd.nextDouble(2.2), z + 0.5), 3, 0.5, 0.6, 0.1, 0.01);
                for (var p : here) if (Math.abs(rz(p) - z - 0.5) < 0.85 && ry(p) < 5 && safeUntil.getOrDefault(p.getUniqueId(), 0) <= t) {
                    safeUntil.put(p.getUniqueId(), t + 10);
                    hurt(p, 0.16);
                    p.setFireTicks(20);
                }
            }
            reach();
        }
    }

    /** 거인이 숨을 들이쉬는 동안 움직이면 들킨다 (잠든 거상의 뜰) */
    private static final class Still extends Trial {
        private int wait = 22, phase;
        private final Map<UUID, Vector> stood = new HashMap<>();

        Still(Dungeons d, Dungeons.Run run) { super(d, run); }

        String goal() { return "거인이 숨을 들이쉬면 그 자리에 멈추세요. 움직이면 들킵니다"; }

        String status() { return phase == 2 ? "멈추세요!" : left(); }

        void start() {}

        void tick() {
            var here = walkers();
            if (here.isEmpty()) return;
            if (--wait <= 0) {
                phase = (phase + 1) % 3;
                wait = phase == 0 ? 22 + rnd.nextInt(28) : phase == 1 ? 10 : 20;
                for (var p : here) {
                    if (phase == 1) { d.plugin().hud().notice(p, Component.text("거인이 숨을 들이쉽니다… 멈추세요!", NamedTextColor.RED), 3); p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_LISTENING, 1.5f, 0.6f); }
                    if (phase == 2) { stood.put(p.getUniqueId(), p.getLocation().toVector()); p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 0.6f); }
                    if (phase == 0) { d.plugin().hud().notice(p, Component.text("다시 잠들었습니다. 지금 가세요!", NamedTextColor.GREEN), 2); p.playSound(p.getLocation(), Sound.ENTITY_SNIFFER_SNIFFING, 1.2f, 0.6f); }
                }
            }
            if (phase == 2) for (var p : here) {
                var from = stood.get(p.getUniqueId());
                if (t % 3 == 0) dust(p.getLocation().add(0, 2.3, 0), 0x7be05a, 2, 0.2);
                if (from == null || Math.hypot(from.getX() - p.getX(), from.getZ() - p.getZ()) < 0.4) continue;
                stood.remove(p.getUniqueId()); // 한 숨에 한 번만
                hurt(p, 0.25);
                p.setVelocity(new Vector(0, 0.5, 1.5));
                sound(p.getLocation(), Sound.ENTITY_IRON_GOLEM_ATTACK, 1.4, 0.5);
                p.getWorld().spawnParticle(Particle.BLOCK, p.getLocation(), 40, 1, 0.3, 1, Canvas.data("moss_block"));
            }
            reach();
        }
    }

    /** 잠깐 빛나는 길을 외워 건넌다 (달그림자 사당) */
    private static final class Memory extends Trial {
        static final int ROWS = 12;
        /** 줄마다 안전한 칸 (0~4) */
        final boolean[][] safe = new boolean[ROWS][5];
        private final Map<Integer, Integer> gone = new HashMap<>();
        private final Set<Integer> found = new HashSet<>();
        private boolean shown;

        Memory(Dungeons d, Dungeons.Run run) { super(d, run); }

        String goal() { return "달빛이 비춘 길을 외워 건너세요. 다른 판은 사라집니다"; }

        String status() { return left(); }

        /** 줄 row 의 남쪽 끝 z */
        int z(int row) { return s.c1 - 4 - row * 3; }

        private void tile(int row, int col, String spec) { for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) put(-7 + col * 3 + i, 0, z(row) - j, spec); }

        private String look(int row, int col) { return found.contains(row * 5 + col) ? "pink_stained_glass" : (row + col) % 2 == 0 ? "smooth_quartz" : "calcite"; }

        void start() {
            int col = rnd.nextInt(5);
            for (int r = 0; r < ROWS; r++) {
                int to = Math.clamp(col + rnd.nextInt(3) - 1, 0, 4);
                for (int c = Math.min(col, to); c <= Math.max(col, to); c++) safe[r][c] = true;
                col = to;
            }
            for (int r = 0; r < ROWS; r++) for (int c = 0; c < 5; c++) tile(r, c, look(r, c));
        }

        private void show(boolean on) {
            shown = on;
            for (int r = 0; r < ROWS; r++) for (int c = 0; c < 5; c++) if (safe[r][c]) tile(r, c, on ? "pearlescent_froglight" : look(r, c));
        }

        void tick() {
            boolean near = alive().stream().anyMatch(p -> rz(p) < s.c1 + 1 && rz(p) > s.c0);
            if (near && t % 110 == 1) { show(true); all(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1, 0.7); }
            if (shown && t % 110 == 36) { show(false); all(Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 0.6, 0.8); }
            gone.entrySet().removeIf(e -> {
                e.setValue(e.getValue() - 1);
                if (e.getValue() > 0) return false;
                tile(e.getKey() / 5, e.getKey() % 5, look(e.getKey() / 5, e.getKey() % 5));
                return true;
            });
            for (var p : walkers()) {
                if (ry(p) < 0.9 || ry(p) > 1.2) continue;
                int col = Math.floorDiv((int) Math.floor(rx(p)) + 7, 3), row = Math.floorDiv(z(0) - (int) Math.floor(rz(p)), 3);
                if (row < 0 || row >= ROWS || col < 0 || col > 4) continue;
                if (safe[row][col]) { if (found.add(row * 5 + col) && !shown) tile(row, col, look(row, col)); }
                else if (!gone.containsKey(row * 5 + col)) {
                    tile(row, col, "air");
                    gone.put(row * 5 + col, 30);
                    sound(p.getLocation(), Sound.BLOCK_GLASS_BREAK, 1, 1.2);
                }
            }
            reach();
        }
    }

    /** 북쪽에서 밀려오는 파도. 바위틈이나 짐짝 위에서 피한다 (난파선의 만) */
    private static final class Wave extends Trial {
        private static final int PERIOD = 100, WARN = 20;
        private final Set<UUID> hit = new HashSet<>();

        Wave(Dungeons d, Dungeons.Run run) { super(d, run); }

        String goal() { return "고동 소리가 나면 바위틈으로 들어가거나 짐짝 위로 오르세요. 파도가 옵니다"; }

        String status() { return left(); }

        void start() {}

        private void row(int z, boolean on) {
            if (z < s.c0 + 1 || z > s.c1) return;
            for (int x = -7; x <= 7; x++) for (int y = 1; y <= 2; y++) {
                var b = block(x, y, z);
                if (on ? b.getType().isAir() : b.getType() == Material.WATER) b.setBlockData(Canvas.data(on ? y == 2 ? "water[level=2]" : "water" : "air"), false);
            }
        }

        void tick() {
            int k = t % PERIOD;
            if (walkers().isEmpty() && k == 0) { t--; return; }
            if (k == 1) { hit.clear(); all(Sound.ITEM_GOAT_HORN_SOUND_7, 1.2, 0.8); run.notice(Component.text("파도가 밀려옵니다!", NamedTextColor.AQUA), 2); }
            int z = s.c0 + 1 + k - WARN;
            if (k >= WARN && z <= s.c1 + 3) {
                row(z, true);
                row(z - 3, false);
                if (k % 4 == 0) sound(at(0, 1, z), Sound.ENTITY_PLAYER_SPLASH_HIGH_SPEED, 1.2, 0.6);
                at(0, 0, 0).getWorld().spawnParticle(Particle.SPLASH, at(0.5, 3, z + 0.5), 40, 4, 0.4, 0.5);
                for (var p : walkers()) if (Math.abs(rz(p) - z) < 2 && Math.abs(rx(p) - 0.5) < 7.6 && ry(p) < 2.6 && hit.add(p.getUniqueId())) { hurt(p, 0.2); p.setVelocity(new Vector(0, 0.45, 1.9)); }
            }
            reach();
        }

        @Override
        void stop() {
            super.stop();
            for (int z = s.c0 + 1; z <= s.c1; z++) row(z, false);
        }
    }

    /** 해가 눈을 뜨면 그늘막 밑으로 (해무덤 신전) */
    private static final class Shade extends Trial {
        private static final int PERIOD = 85, OPEN = 60;

        Shade(Dungeons d, Dungeons.Run run) { super(d, run); }

        String goal() { return "해가 눈을 뜨기 전에 그늘막 밑으로 들어가세요"; }

        String status() { int k = t % PERIOD; return k < OPEN ? "해가 눈 뜨기까지 " + (OPEN - k + 9) / 10 + "초" : "햇빛!"; }

        void start() {}

        private boolean shaded(Player p) {
            for (int y = 2; y <= 8; y++) if (block((int) Math.floor(rx(p)), (int) Math.floor(ry(p)) + y, (int) Math.floor(rz(p))).getType().isOccluding()) return true;
            return false;
        }

        void tick() {
            int k = t % PERIOD;
            var here = walkers();
            if (here.isEmpty()) return;
            if (k == OPEN - 25) { run.notice(Component.text("해가 눈을 뜹니다. 그늘로!", NamedTextColor.GOLD), 2.5); all(Sound.BLOCK_BEACON_POWER_SELECT, 1, 0.6); }
            if (k == OPEN) all(Sound.ITEM_FIRECHARGE_USE, 1, 0.5);
            if (k >= OPEN) for (int i = 0; i < 12; i++) { double x = rnd.nextDouble(18) - 9, z = s.c0 + rnd.nextDouble(44); if (!block((int) Math.floor(x), 5, (int) Math.floor(z)).getType().isOccluding()) at(0, 0, 0).getWorld().spawnParticle(Particle.END_ROD, at(x, 1 + rnd.nextDouble(6), z), 1, 0, 0, 0, 0); }
            if (k >= OPEN && (k - OPEN) % 8 == 2) for (var p : here) if (!shaded(p)) { hurt(p, 0.12); p.setFireTicks(20); }
            reach();
        }
    }

    /** 북쪽에서 뿜어 오는 용의 숨. 돌기둥 뒤에 숨는다 (화산룡의 둥지) */
    private static final class Breath extends Trial {
        private static final int PERIOD = 80, FIRE = 55;

        Breath(Dungeons d, Dungeons.Run run) { super(d, run); }

        String goal() { return "용이 숨을 들이쉬면 흑요석 기둥 뒤(남쪽)에 숨으세요"; }

        String status() { int k = t % PERIOD; return k < FIRE ? "용의 숨까지 " + (FIRE - k + 9) / 10 + "초" : "용의 숨!"; }

        void start() {}

        private boolean covered(Player p) {
            int x = (int) Math.floor(rx(p)), z = (int) Math.floor(rz(p));
            for (int i = 1; i <= 5; i++) if (block(x, 2, z - i).getType().isOccluding()) return true;
            return false;
        }

        void tick() {
            int k = t % PERIOD;
            var here = walkers();
            if (here.isEmpty()) return;
            var w = at(0, 0, 0).getWorld();
            if (k == FIRE - 25) { run.notice(Component.text("용이 숨을 들이쉽니다. 기둥 뒤로!", NamedTextColor.RED), 2.5); all(Sound.ENTITY_ENDER_DRAGON_GROWL, 1, 0.6); }
            if (k == FIRE) all(Sound.ENTITY_ENDER_DRAGON_SHOOT, 1.2, 0.6);
            if (k >= FIRE && k < FIRE + 18) {
                for (int i = 0; i < 26; i++) w.spawnParticle(Particle.FLAME, at(rnd.nextDouble(14) - 6.5, 1 + rnd.nextDouble(3), s.c0 + rnd.nextDouble(42)), 0, 0, 0, 1, 0.7);
                if ((k - FIRE) % 6 == 2) for (var p : here) if (!covered(p)) { hurt(p, 0.14); p.setFireTicks(30); p.setVelocity(new Vector(0, 0.15, 0.7)); }
            }
            reach();
        }
    }

    /** 함정 피해: 최대 체력의 share 만큼. 1 밑으로는 내려가지 않는다 */
    static void trap(Player p, double share) {
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR || p.isDead()) return;
        double max = p.getAttribute(Attribute.MAX_HEALTH).getValue();
        p.setHealth(Math.max(Math.min(1, p.getHealth()), p.getHealth() - max * share));
        p.playHurtAnimation(0);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_HURT, 1, 1);
    }
}
