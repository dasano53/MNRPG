package kr.jhrpg.plugin;

import kr.jhrpg.plugin.DungeonConfig.Move;
import kr.jhrpg.plugin.DungeonConfig.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.IntPredicate;

/**
 * 보스마다 하나씩만 가진 전용 공격. 같은 공격을 두 보스가 나눠 쓰지 않는다 (dungeons.yml 의 patterns).
 * 모델의 동작 이름은 공격 이름의 소문자이고, 타격 시각은 tools/gen_*.py 의 HIT 와 windup 이 같아야 한다.
 */
final class BossMoves {
    private static final Particle.DustOptions SAFE = new Particle.DustOptions(Color.fromRGB(120, 255, 170), 1.8f);
    private static final Particle.DustOptions GOLD = new Particle.DustOptions(Color.fromRGB(255, 210, 80), 1.8f);
    private static final Particle.DustOptions CHAIN = new Particle.DustOptions(Color.fromRGB(150, 165, 170), 1.5f);

    private final Boss b;
    private final JhRpgPlugin plugin;
    /** 경기장 한가운데(바닥 위)와 반지름 */
    private final Location center;
    private final double arena;
    /** 지금 놓여 있는 소품. 보스가 쓰러지면 함께 치운다 */
    private final List<FxModels.Prop> props = new ArrayList<>();

    BossMoves(Boss boss, JhRpgPlugin plugin, Location center, double arena) {
        this.b = boss;
        this.plugin = plugin;
        this.center = center;
        this.arena = arena;
    }

    void close() {
        props.forEach(FxModels.Prop::close);
        props.clear();
        stones.forEach(Entity::remove);
        stones.clear();
        thorns.forEach(Entity::remove);
        thorns.clear();
        lamps.forEach(Entity::remove);
        lamps.clear();
    }

    /** 돌아가며 쓰는 공격을 시작한다. 끝나면 스스로 b.recover 를 부른다 */
    void start(Pattern pattern, Move m, Player target) {
        b.busy = true;
        b.freeze(true);
        if (pattern != Pattern.BURROW) b.anim.play(pattern.name().toLowerCase(java.util.Locale.ROOT));
        switch (pattern) {
            case LEAP -> leap(m, 0);
            case BLIZZARD -> blizzard(m);
            case GLACIER -> glacier(m);
            case CLEAVE -> cleave(m, target);
            case QUAKE -> quake(m);
            case ROOTS -> roots(m);
            case SEEDS -> seeds(m);
            case MIRAGE -> mirage(m);
            case FOXFIRE -> foxfire(m);
            case MOONLIGHT -> moonlight(m);
            case TAILS -> tails(m, target);
            case WHIRLPOOL -> whirlpool(m);
            case BROADSIDE -> broadside(m, target);
            case ANCHOR -> anchor(m);
            case ROLL -> roll(m);
            case BURROW -> burrow(m);
            case VENOM -> venom(m, target);
            case SUNDIAL -> sundial(m, target);
            case STRAFE -> strafe(m);
            case SCATTER -> scatter(m);
            case COMET -> comet(m);
            case SHARDS -> shards(m);
            case TOMBS -> tombs(m);
            case SHEAR -> shear(m);
            case STALK -> stalk(m);
            case BLINK -> blink(m);
            case SALVO -> salvo(m);
            case ECLIPSE -> eclipse(m);
            case LANCES -> lances(m);
            case BOULDER -> boulder(m);
            case STAMPEDE -> stampede(m, m.count());
            case CAGE -> cage(m);
            case GALE -> gale(m);
            case PINCER -> pincer(m);
            case RECALL -> recall(m);
            default -> throw new IllegalArgumentException("BossMoves 에 없는 공격: " + pattern);
        }
    }

    // ── 도구 ──

    /** 2틱마다 step(지난 틱) 을 부른다. true 를 돌려주면 멈춘다. 보스가 사라지면 저절로 멈춘다 */
    private void loop(IntPredicate step) {
        int[] t = {0};
        var mine = b.cause;
        b.entity.getScheduler().runAtFixedRate(plugin, task -> {
            b.during(mine, () -> {
                if (b.entity.isDead() || step.test(t[0])) task.cancel(); // 쓰러지는 동작 동안에도 엔티티는 남아 있다
            });
            t[0] += 2;
        }, null, 1L, 2L);
    }

    private void later(int ticks, Runnable r) {
        var mine = b.cause;
        if (ticks <= 0) r.run();
        else b.entity.getScheduler().runDelayed(plugin, t -> { if (!b.entity.isDead()) b.during(mine, r); }, null, ticks);
    }

    private static int ticks(double sec) {
        return (int) Math.round(sec * 20);
    }

    private FxModels.Prop prop(String name, Location at, double scale, int ticks) {
        var p = plugin.fxModels().prop(b.fx(name), at, (float) scale, ticks);
        props.removeIf(FxModels.Prop::closed);
        props.add(p);
        return p;
    }

    private Location here() {
        return flat(b.entity.getLocation());
    }

    /** 경기장 바닥 높이의 같은 자리 */
    private Location flat(Location l) {
        var at = l.clone();
        at.setY(center.getY());
        at.setPitch(0);
        return at;
    }

    /** 경기장 벽에서 margin 칸 안쪽으로 당긴다 */
    Location inside(Location l, double margin) {
        var off = l.toVector().subtract(center.toVector()).setY(0);
        double max = arena - margin;
        return off.length() <= max ? flat(l) : flat(center.clone().add(off.normalize().multiply(max)));
    }

    private Location spot(double min, double max) {
        double a = rnd().nextDouble(Math.PI * 2), d = Math.sqrt(rnd().nextDouble(min * min, max * max));
        return center.clone().add(Math.cos(a) * d, 0, Math.sin(a) * d);
    }

    private static ThreadLocalRandom rnd() {
        return ThreadLocalRandom.current();
    }

    /** from 에서 to 를 보는 수평 방향 */
    private static Vector dir(Location from, Location to) {
        var d = to.toVector().subtract(from.toVector()).setY(0);
        return d.lengthSquared() < 1e-4 ? new Vector(0, 0, 1) : d.normalize();
    }

    /** 보스 몸을 그쪽으로 돌린다 */
    private void face(Vector dir) {
        b.entity.teleport(b.entity.getLocation().setDirection(dir));
    }

    private void hurt(Player p, double damage, Vector push) {
        p.damage(damage, b.entity);
        if (push != null) p.setVelocity(push);
    }

    private static double dist(Location a, Location b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    /** 뛰어넘은 것이 아니라 경기장 밖 높이에 있는 사람은 뺀다 */
    private boolean low(Player p) {
        return Math.abs(p.getLocation().getY() - center.getY()) < 3;
    }

    private void sound(Location at, Sound s, double volume, double pitch) {
        at.getWorld().playSound(at, s, (float) volume, (float) pitch);
    }

    private void tell(String text) {
        b.run.notice(Component.text(b.def.name(), NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text(text, NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false)), 3);
    }

    private static void ring(Location c, double r, Particle.DustOptions dust) {
        int n = (int) (r * 7) + 6;
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * i / n;
            c.getWorld().spawnParticle(Particle.DUST, c.getX() + Math.cos(a) * r, c.getY() + 0.15, c.getZ() + Math.sin(a) * r, 1, dust);
        }
    }

    private static void line(Location from, Location to, Particle.DustOptions dust) {
        var d = to.toVector().subtract(from.toVector());
        int n = Math.max(1, (int) (d.length() / 0.5));
        for (int i = 0; i <= n; i++) from.getWorld().spawnParticle(Particle.DUST, from.clone().add(d.clone().multiply(i / (double) n)).add(0, 0.15, 0), 1, dust);
    }

    /** 원을 예고하고 delay 틱 뒤 그 안을 때린다. 그림은 땅에 닿는 순간(lead 틱)이 맞도록 먼저 부른다 */
    private void strike(Location at, double r, int delay, double damage, String model, double scale, int lead, Consumer<Player> onHit) {
        loop(t -> {
            if (t <= delay - lead && t + 2 > delay - lead) prop(model, at, scale, 60);
            if (t < delay) {
                b.warnCircle(at, r, t / (double) delay);
                return false;
            }
            for (var p : b.targets()) if (low(p) && dist(p.getLocation(), at) <= r) {
                hurt(p, damage, new Vector(0, 0.6, 0));
                onHit.accept(p);
            }
            return true;
        });
    }

    // ── 옛이야기 (던전의 모든 보스가 한 번씩) ──

    private final List<Entity> lamps = new ArrayList<>();
    /** 답을 고르는 시간(틱), 등불이 비추는 반지름, 틀린 사람이 잃는 체력의 비율 */
    static final int ANSWER = 200;
    static final double LIT = 3.5, WRONG = 0.6;

    /** 길에서 들은 이야기 하나를 묻는다. 등불 셋 가운데 맞는 것 아래로 가야 한다. 절반이 넘게 맞히면 보스가 흔들린다 */
    void riddle(Tale tale) {
        b.busy = true;
        b.freeze(true);
        b.entity.setInvulnerable(true); // 그동안 때려서 넘기지 못한다
        int asked = rnd().nextInt(Tale.LINES);
        var order = new ArrayList<>(tale.lamps);
        java.util.Collections.shuffle(order);
        double a0 = rnd().nextDouble(Math.PI * 2);
        var at = new java.util.EnumMap<Tale.Lamp, Location>(Tale.Lamp.class);
        for (int i = 0; i < order.size(); i++) {
            double a = a0 + Math.PI * 2 * i / order.size();
            var s = center.clone().add(Math.cos(a) * arena * 0.55, 0, Math.sin(a) * arena * 0.55);
            at.put(order.get(i), s);
            light(order.get(i), s);
        }
        var text = Component.text(b.def.name() + ": ", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text(tale.ask(asked), NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false));
        b.run.notice(text, ANSWER / 20.0);
        for (var p : b.run.online()) p.sendMessage(text);
        sound(center, Sound.BLOCK_BELL_RESONATE, 2, 0.6);
        loop(t -> {
            if (t < ANSWER) {
                if (t % 4 == 0) at.forEach((lamp, s) -> {
                    ring(s, LIT, lamp.dust);
                    s.getWorld().spawnParticle(Particle.DUST, s.clone().add(0, 5, 0), 6, 0.1, 1.5, 0.1, lamp.dust);
                });
                if (t % 10 == 0) for (var p : b.targets()) {
                    var on = under(at, p);
                    b.hint(p, (on == null ? Component.text("이야기 속 등불 아래로", NamedTextColor.WHITE) : on.label())
                            .append(Component.text("  " + (ANSWER - t + 19) / 20, NamedTextColor.WHITE)));
                }
                if (t % 20 == 0) sound(center, Sound.BLOCK_NOTE_BLOCK_HAT, 2, 0.6 + t / (double) ANSWER);
                return false;
            }
            var right = tale.lamps.get(asked);
            lamps.forEach(Entity::remove);
            lamps.clear();
            var all = b.targets();
            int good = 0;
            for (var p : all) {
                if (under(at, p) == right) {
                    good++;
                    p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.4f);
                } else {
                    DungeonTrials.trap(p, WRONG);
                    p.getWorld().spawnParticle(Particle.SMOKE, p.getLocation().add(0, 0.2, 0), 40, 0.6, 0.1, 0.6, 0.02);
                }
            }
            b.entity.setInvulnerable(false);
            for (int i = 0; i < 60; i++) center.getWorld().spawnParticle(Particle.DUST, at.get(right).clone().add(0, i * 0.12, 0), 3, 0.3, 0.1, 0.3, right.dust);
            boolean shaken = good * 2 > all.size();
            var end = Component.text("답은 ", NamedTextColor.WHITE).append(right.label())
                    .append(Component.text(shaken ? "! " + b.def.name() + b.josa("이", "가") + " 흔들립니다. 지금 몰아치세요!" : "이었습니다.", NamedTextColor.WHITE));
            b.run.notice(end, 4);
            for (var p : b.run.online()) p.sendMessage(end);
            sound(center, shaken ? Sound.BLOCK_BEACON_DEACTIVATE : Sound.ENTITY_WITHER_SHOOT, 2, 0.7);
            if (!shaken) b.recover(20);
            else {
                b.open = OPEN;
                later(DIZZY, () -> { b.open = 1; b.recover(1); });
            }
            return true;
        });
    }

    private static Tale.Lamp under(java.util.Map<Tale.Lamp, Location> at, Player p) {
        return at.entrySet().stream().filter(e -> dist(e.getValue(), p.getLocation()) <= LIT).map(java.util.Map.Entry::getKey).findFirst().orElse(null);
    }

    /** 돌기둥 위의 등불과 이름 */
    private void light(Tale.Lamp lamp, Location s) {
        lamps.add(stone(s, Material.POLISHED_BLACKSTONE, 0.9f, 0.3f));
        lamps.add(stone(s, Material.POLISHED_BLACKSTONE, 0.3f, 2.3f));
        for (var d : List.of(stone(s.clone().add(0, 2.5, 0), Material.SHROOMLIGHT, 0.45f, 0.45f), stone(s.clone().add(0, 2.3, 0), lamp.glass, 0.85f, 0.85f))) {
            d.setBrightness(new org.bukkit.entity.Display.Brightness(15, 15));
            lamps.add(d);
        }
        lamps.add(stone(s.clone().add(0, 3.15, 0), Material.POLISHED_BLACKSTONE, 0.95f, 0.15f));
        lamps.add(s.getWorld().spawn(s.clone().add(0, 3.9, 0), org.bukkit.entity.TextDisplay.class, d -> {
            d.text(lamp.label());
            d.setBillboard(org.bukkit.entity.Display.Billboard.CENTER);
            d.setPersistent(false);
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(2, 2, 2), new Quaternionf()));
        }));
    }

    // ── 잿빛 파수꾼 ──

    /** gen_boss_models.py 의 leap: 이 틱에 뛰어올라 windup 에 떨어진다 */
    private static final int JUMP = 10;

    /** 덮치기: 노린 자리로 뛰어올라 떨어진다. count 번 이어서 */
    private void leap(Move m, int done) {
        var target = b.victim();
        if (target == null) { b.recover(1); return; }
        if (done > 0) b.anim.play("leap");
        var from = b.entity.getLocation();
        var to = inside(target.getLocation(), 3);
        int windup = ticks(m.windup());
        face(dir(from, to));
        sound(from, Sound.ENTITY_IRON_GOLEM_ATTACK, 1.5, 0.5);
        b.danger(to, m.size(), windup);
        loop(t -> {
            if (t < windup) {
                b.warnCircle(to, m.size(), t / (double) windup);
                if (t >= JUMP) {
                    double k = Math.min(1, (t + 2 - JUMP) / (double) (windup - JUMP));
                    var at = from.clone().add(to.toVector().subtract(from.toVector()).multiply(k)).add(0, 20 * k * (1 - k), 0);
                    b.entity.teleport(at.setDirection(dir(from, to)));
                }
                return false;
            }
            plugin.fxModels().play(RpgConfig.SkillType.SLAM, to, RpgConfig.Grade.EPIC, Boss.WARN);
            sound(to, Sound.ENTITY_GENERIC_EXPLODE, 1.2, 0.6);
            for (var p : b.targets()) if (low(p) && dist(p.getLocation(), to) <= m.size()) hurt(p, m.damage(), dir(to, p.getLocation()).multiply(0.7).setY(0.6));
            if (done + 1 < m.count()) later(14, () -> leap(m, done + 1));
            else b.recover(16);
            return true;
        });
    }

    // ── 서리관 묘지기 ──

    private static final int STORM = 70;  // 눈보라가 부는 틱 (gen_lowland.py 의 STORM)
    private static final int CHILL = 20;  // 이만큼 가만히 있으면 얼어붙는다

    /** 눈보라: 부는 동안 멈춰 서면 얼어붙는다. 계속 움직여야 한다. 2단계에서는 고드름도 떨어진다 */
    private void blizzard(Move m) {
        tell(b.josa("이", "가") + " 눈보라를 부릅니다! 멈추면 얼어붙습니다!");
        int windup = ticks(m.windup());
        var last = new HashMap<UUID, Location>();
        var chill = new HashMap<UUID, Integer>();
        var w = center.getWorld();
        sound(here(), Sound.ENTITY_BREEZE_CHARGE, 2, 0.5);
        loop(t -> {
            for (var p : b.targets()) w.spawnParticle(Particle.SNOWFLAKE, p.getLocation().add(0, 1.5, 0), t < windup ? 6 : 26, 4, 1.6, 4, 0.12);
            if (t < windup) return false;
            if (t % 14 == 0) sound(center, Sound.ITEM_ELYTRA_FLYING, 0.5, 1.6);
            if (b.phase2 && (t - windup) % 24 == 0) for (var p : b.targets()) strike(flat(p.getLocation()), 2, 20, m.damage() * 0.7, "icicle", 0.8, Boss.SWORD_HIT, x -> {});
            for (var p : b.targets()) {
                var now = p.getLocation();
                var was = last.put(p.getUniqueId(), now);
                if (was == null) continue;
                int c = Math.max(0, chill.getOrDefault(p.getUniqueId(), 0) + (dist(was, now) < 0.12 ? 2 : -3));
                if (c >= CHILL) {
                    c = 0;
                    hurt(p, m.damage(), null);
                    p.setFreezeTicks(200);
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 2, false, true, true));
                    w.spawnParticle(Particle.BLOCK, now.clone().add(0, 1, 0), 40, 0.4, 0.8, 0.4, Material.BLUE_ICE.createBlockData());
                    sound(now, Sound.BLOCK_GLASS_BREAK, 1.4, 0.6);
                }
                chill.put(p.getUniqueId(), c);
                int full = Math.min(7, c * 7 / CHILL);
                if (c > 0) b.hint(p, Component.text("냉기  " + "■".repeat(full) + "□".repeat(7 - full), full > 3 ? NamedTextColor.RED : NamedTextColor.AQUA));
            }
            if (t < windup + STORM) return false;
            b.recover(12);
            return true;
        });
    }

    private static final double WALL_STEP = 3, WALL_SPEED = 0.36; // 얼음벽 한 조각의 폭, 한 틱에 나아가는 칸

    /** 빙벽: 경기장을 가로질러 밀려오는 얼음벽. 한 군데 뚫린 틈으로 지나간다. 2단계에서는 반대쪽에서 한 번 더 */
    private void glacier(Move m) {
        tell(b.josa("이", "가") + " 빙벽을 밀어냅니다! 초록 틈으로 지나가세요!");
        var dir = new Vector(0, 0, 1).rotateAroundY(rnd().nextInt(8) * Math.PI / 4);
        wall(m, dir, true, !b.phase2);
        if (b.phase2) later(56, () -> wall(m, dir.clone().multiply(-1), false, true));
    }

    private void wall(Move m, Vector dir, boolean first, boolean last) {
        var side = new Vector(-dir.getZ(), 0, dir.getX());
        double gap = rnd().nextInt(-2, 3) * WALL_STEP, half = m.size() / 2;
        int windup = ticks(m.windup());
        var hit = new HashSet<UUID>();
        var pieces = new HashMap<Double, FxModels.Prop>();
        loop(t -> {
            if (t < windup) {
                for (double o = -arena; o <= arena; o += 1) {
                    double d = Math.sqrt(arena * arena - o * o);
                    boolean open = Math.abs(o - gap) <= half;
                    center.getWorld().spawnParticle(Particle.DUST, center.clone().add(side.clone().multiply(o)).add(dir.clone().multiply(-d + 1)).add(0, 0.6, 0), 2, 0.1, 0.5, 0.1, open ? SAFE : Boss.WARN_DUST);
                }
                for (int s = -1; s <= 1; s += 2) { // 안전한 길
                    var edge = center.clone().add(side.clone().multiply(gap + s * half));
                    double d = Math.sqrt(Math.max(1, arena * arena - Math.pow(gap + s * half, 2)));
                    line(edge.clone().add(dir.clone().multiply(-d)), edge.clone().add(dir.clone().multiply(d)), SAFE);
                }
                return false;
            }
            if (t - windup < 2) sound(here(), Sound.BLOCK_GLASS_BREAK, 2, 0.4);
            double at = -arena + (t - windup) * WALL_SPEED;
            // 틈의 양쪽 끝에서부터 벽 조각을 채운다
            for (int k = 0, s = 1; k <= arena * 2 / WALL_STEP; k += s > 0 ? 1 : 0, s = -s) {
                double o = gap + s * (half + WALL_STEP * (k + 0.5));
                if (Math.abs(o) > arena) continue;
                boolean in = Math.hypot(o, at) < arena - 0.5;
                var piece = pieces.get(o);
                var where = center.clone().add(side.clone().multiply(o)).add(dir.clone().multiply(at)).setDirection(dir);
                if (in && piece == null) pieces.put(o, prop("wall", where, 1, 200));
                else if (in) piece.move(where);
                else if (piece != null && at > 0) piece.close();
            }
            if (t % 10 == 0) sound(center.clone().add(dir.clone().multiply(at)), Sound.BLOCK_POWDER_SNOW_STEP, 2, 0.5);
            for (var p : b.targets()) {
                var off = p.getLocation().toVector().subtract(center.toVector());
                if (!low(p) || hit.contains(p.getUniqueId()) || Math.abs(off.dot(dir) - at) > 1 || Math.abs(off.dot(side) - gap) < half) continue;
                hit.add(p.getUniqueId());
                hurt(p, m.damage(), dir.clone().multiply(0.9).setY(0.45));
                p.setFreezeTicks(Math.max(p.getFreezeTicks(), 100));
            }
            if (at < arena) return false;
            pieces.values().forEach(FxModels.Prop::close);
            if (last) b.recover(10);
            return true;
        });
    }

    // ── 잿불 군주 바르칸 ──

    private static final int CLEAVE_GAP = 14; // 다음 베기까지 (gen_ember_lord.py 의 CLEAVE_GAP)

    /** 갈라 베기: 보스의 오른쪽 반원 → 왼쪽 반원. 2단계에서는 오른쪽을 한 번 더 */
    private void cleave(Move m, Player target) {
        var c = here();
        var front = dir(c, target.getLocation());
        face(front);
        c.setDirection(front);
        var right = new Vector(-front.getZ(), 0, front.getX());
        int windup = ticks(m.windup()), hits = b.phase2 ? 3 : 2;
        loop(t -> {
            int k = t < windup ? 0 : (t - windup) / CLEAVE_GAP + 1; // 다음에 벨 차례
            boolean cut = t >= windup && (t - windup) % CLEAVE_GAP < 2;
            if (cut) {
                double s = (k - 1) % 2 == 0 ? 1 : -1;
                var at = c.clone();
                if (s < 0) at.setYaw(at.getYaw() + 180);
                prop("cleave", at, m.size() / 9, 40);
                sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.8, 0.5);
                sound(c, Sound.ITEM_FIRECHARGE_USE, 1.4, 0.6);
                for (var p : b.targets()) {
                    var off = p.getLocation().toVector().subtract(c.toVector());
                    if (!low(p) || dist(p.getLocation(), c) > m.size() || off.dot(right) * s < 0) continue;
                    hurt(p, m.damage(), dir(c, p.getLocation()).multiply(0.5).setY(0.4));
                    b.afflict(p, 60);
                }
                if (k == hits) { b.recover(16); return true; }
            }
            if (t % 4 == 0) half(c, right.clone().multiply(k % 2 == 0 ? 1 : -1), m.size());
            return false;
        });
    }

    /** toward 쪽 반원 예고 */
    private void half(Location c, Vector toward, double r) {
        var edge = new Vector(-toward.getZ(), 0, toward.getX());
        line(c.clone().add(edge.clone().multiply(-r)), c.clone().add(edge.clone().multiply(r)), Boss.WARN_DUST);
        for (double q = r; q > 1; q -= 2.5) for (int deg = -90; deg <= 90; deg += (int) (60 / q) + 3)
            c.getWorld().spawnParticle(Particle.DUST, c.clone().add(toward.clone().rotateAroundY(Math.toRadians(deg)).multiply(q)).add(0, 0.15, 0), 1, Boss.WARN_DUST);
    }

    // ── 이끼 거상 오르둔 ──

    /** 땅울림이 한 틱에 퍼지는 칸과 끝나는 거리 (gen_colossus.py 의 QUAKE_SPEED, QUAKE_REACH) */
    private static final double QUAKE_SPEED = 0.42, QUAKE_REACH = 22;

    /** 땅울림: 발을 구를 때마다 돌 물결이 퍼진다. 닿는 순간 뛰어넘어야 한다 */
    private void quake(Move m) {
        tell(b.josa("이", "가") + " 땅을 울립니다! 돌 물결을 뛰어넘으세요!");
        int windup = ticks(m.windup()), waves = m.count() + (b.phase2 ? 1 : 0), gap = 24;
        var c = here();
        var hit = new ArrayList<HashSet<UUID>>();
        for (int i = 0; i < waves; i++) hit.add(new HashSet<>());
        int end = windup + (waves - 1) * gap + (int) (QUAKE_REACH / QUAKE_SPEED);
        loop(t -> {
            if (t < windup) {
                b.warnCircle(c, 3, t / (double) windup);
                return false;
            }
            for (int i = 0; i < waves; i++) {
                int s = t - windup - i * gap;
                if (s < 0) continue;
                if (s < 2) {
                    prop("quake", c, 1, 60);
                    sound(c, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 2, 0.5);
                }
                double r = s * QUAKE_SPEED;
                if (r > QUAKE_REACH) continue;
                for (var p : b.targets()) {
                    double d = dist(p.getLocation(), c);
                    if (d < r - 0.4 || d > r + 0.4 + 2 * QUAKE_SPEED || p.getLocation().getY() - center.getY() > 0.4 || !hit.get(i).add(p.getUniqueId())) continue;
                    hurt(p, m.damage(), dir(c, p.getLocation()).multiply(0.6).setY(0.5));
                }
            }
            if (t < end) return false;
            b.recover(8);
            return true;
        });
    }

    /** 뿌리 소용돌이: 거상에서 나선으로 뿌리가 솟아 나간다. 팔 사이로 함께 돌며 피한다. 2단계에서는 팔이 둘 더 */
    private void roots(Move m) {
        var c = here();
        int arms = m.count() + (b.phase2 ? 2 : 0), windup = ticks(m.windup()), steps = (int) (arena / 1.2);
        double base = rnd().nextDouble(Math.PI * 2), turn = rnd().nextBoolean() ? 0.2 : -0.2;
        loop(t -> {
            if (t < windup) {
                for (int a = 0; a < arms; a++) { // 첫 뿌리가 나올 쪽
                    double ang = base + Math.PI * 2 * a / arms;
                    line(c, c.clone().add(Math.cos(ang) * 4, 0, Math.sin(ang) * 4), Boss.WARN_DUST);
                }
                return false;
            }
            int s = (t - windup) / 4;
            if (s >= steps) { b.recover(16); return true; }
            if ((t - windup) % 4 != 0) return false;
            if (s % 3 == 0) sound(c, Sound.BLOCK_ROOTED_DIRT_BREAK, 2, 0.5);
            for (int a = 0; a < arms; a++) {
                double ang = base + Math.PI * 2 * a / arms + s * turn, r = 3 + s * 1.2;
                var at = c.clone().add(Math.cos(ang) * r, 0, Math.sin(ang) * r);
                if (dist(at, center) > arena - 1) continue;
                at.setYaw((float) Math.toDegrees(-ang));
                strike(at, m.size(), 16, m.damage(), "root", m.size() / 1.7, 0, p -> p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 3, false, true, true)));
            }
            return false;
        });
    }

    /** 씨앗: 시간 안에 밟고 서서 뭉개지 않은 씨앗은 터지며 모두를 때린다 */
    private void seeds(Move m) {
        int people = b.targets().size(), n = Math.min(m.count(), people) + (b.phase2 && people > 1 ? 1 : 0), windup = ticks(m.windup());
        tell(b.josa("이", "가") + " 씨앗 " + n + "개를 심었습니다! 초록 원에 올라서서 뭉개세요!");
        var spots = new ArrayList<Location>();
        for (int i = 0; i < n; i++) spots.add(spot(5, arena * 0.65));
        var pods = spots.stream().map(s -> prop("seed", s, 1, windup + 10)).toList();
        int[] done = new int[n];
        final int need = 14;
        later(30, () -> b.freeze(false));
        loop(t -> {
            int left = 0;
            for (int i = 0; i < n; i++) {
                if (done[i] >= need) continue;
                left++;
                var s = spots.get(i);
                if (b.targets().stream().anyMatch(p -> low(p) && dist(p.getLocation(), s) <= m.size())) done[i] += 2;
                if (t % 4 == 0) {
                    ring(s, m.size(), SAFE);
                    ring(s, m.size() * done[i] / need, GOLD);
                    for (int k = 0; k < 6; k++) s.getWorld().spawnParticle(Particle.DUST, s.clone().add(0, 3 + k * 0.6, 0), 1, SAFE); // 멀리서도 보이는 기둥
                }
                if (done[i] >= need) {
                    pods.get(i).close();
                    s.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, s.clone().add(0, 0.6, 0), 24, 0.7, 0.5, 0.7);
                    sound(s, Sound.BLOCK_AZALEA_LEAVES_BREAK, 2, 0.7);
                    left--;
                }
            }
            if (left == 0) { b.recover(20); return true; }
            if (t % 10 == 0) for (var p : b.targets()) b.hint(p, Component.text("씨앗 " + left + "개  " + String.format("%.1f초", (windup - t) / 20.0), NamedTextColor.GREEN));
            if (t < windup) return false;
            for (int i = 0; i < n; i++) if (done[i] < need) {
                pods.get(i).close();
                prop("core", spots.get(i), 1.2, 40);
                sound(spots.get(i), Sound.ENTITY_GENERIC_EXPLODE, 2, 0.6);
            }
            for (var p : b.targets()) hurt(p, m.damage() * (0.6 + 0.4 * left), new Vector(0, 0.5, 0));
            b.recover(20);
            return true;
        });
    }

    // ── 구미호 은월 ──

    /** 분신이 달리는 길이와 시간 (gen_blossom.py 의 fx_clone: DASH_LEN, DASH) */
    private static final double DASH_LEN = 20;
    private static final int DASH = 8;

    /** 분신: 여우 분신이 저마다 다른 쪽에서 차례로 꿰뚫고 지나간다 */
    private void mirage(Move m) {
        int n = m.count() + (b.phase2 ? 2 : 0), windup = ticks(m.windup()), gap = 11;
        double turn = rnd().nextDouble(Math.PI * 2);
        for (int i = 0; i < n; i++) {
            double a = turn + i * 2.4; // 이웃한 분신이 서로 다른 쪽에서 온다
            later(i * gap, () -> {
                var target = b.victim();
                if (target == null) return;
                var d = new Vector(Math.cos(a), 0, Math.sin(a));
                var from = flat(target.getLocation()).add(d.clone().multiply(-DASH_LEN / 2)).setDirection(d);
                prop("clone", from, 1, 60);
                sound(from, Sound.ENTITY_FOX_SCREECH, 1.4, 0.8);
                var hit = new HashSet<UUID>();
                loop(t -> {
                    if (t < windup) {
                        b.warnLine(from, d, DASH_LEN, m.size());
                        return false;
                    }
                    if (t - windup < 2) sound(target.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.4, 1.2);
                    double front = (t - windup + 2) * DASH_LEN / DASH, back = front - 2 * DASH_LEN / DASH - 1;
                    for (var p : b.targets()) {
                        var off = p.getLocation().toVector().subtract(from.toVector());
                        double along = off.dot(d), aside = Math.abs(off.getX() * d.getZ() - off.getZ() * d.getX());
                        if (!low(p) || along < back || along > front || aside > m.size() || !hit.add(p.getUniqueId())) continue;
                        hurt(p, m.damage(), d.clone().multiply(0.6).setY(0.4));
                    }
                    return t - windup >= DASH;
                });
            });
        }
        later((n - 1) * gap + windup + DASH, () -> b.recover(12));
    }

    private static final double FIRE_SPEED = 0.21; // 여우불이 한 틱에 쫓아오는 칸 (달리기는 약 0.28)

    /** 여우불: 저마다 한 사람을 정해 끝까지 쫓아온다. 꺼질 때까지 달아난다 */
    private void foxfire(Move m) {
        tell(b.josa("이", "가") + " 여우불을 풀었습니다! 꺼질 때까지 달아나세요!");
        var prey = b.targets();
        int each = m.count() + (b.phase2 ? 1 : 0), n = Math.min(12, each * prey.size()), windup = ticks(m.windup()), life = windup + 110;
        var at = new Location[n];
        var fire = new FxModels.Prop[n];
        sound(here(), Sound.ENTITY_BLAZE_AMBIENT, 1.6, 1.4);
        loop(t -> {
            int alive = 0;
            for (int i = 0; i < n; i++) {
                if (at[i] == null) { // 여우 둘레를 돌며 나타난다
                    at[i] = here();
                    fire[i] = prop("foxfire", at[i], 1, life + 10);
                }
                if (fire[i].closed()) continue;
                alive++;
                if (t < windup) {
                    double a = Math.PI * 2 * i / n + t * 0.08;
                    at[i] = here().add(Math.cos(a) * (2 + t * 0.06), 0.8, Math.sin(a) * (2 + t * 0.06));
                } else {
                    var p = prey.get(i % prey.size());
                    if (!b.targets().contains(p)) { fire[i].close(); continue; }
                    // 같은 사람을 쫓는 불끼리 겹치지 않게 조금씩 다른 빠르기로 온다
                    at[i].add(dir(at[i], p.getLocation()).multiply(2 * FIRE_SPEED * (1 - 0.12 * (i / prey.size()))));
                    for (var q : b.targets()) if (low(q) && dist(q.getLocation(), at[i]) < m.size()) {
                        hurt(q, m.damage(), dir(at[i], q.getLocation()).multiply(0.4).setY(0.3));
                        q.setFireTicks(30);
                        at[i].getWorld().spawnParticle(Particle.CHERRY_LEAVES, at[i], 20, 0.4, 0.4, 0.4);
                        sound(at[i], Sound.ENTITY_BLAZE_HURT, 1.2, 1.5);
                        fire[i].close();
                        break;
                    }
                }
                fire[i].move(at[i]);
            }
            if (t == windup || t == windup + 1) b.freeze(false);
            if (alive > 0 && t < life) return false;
            for (var f : fire) f.close();
            b.recover(1);
            return true;
        });
    }

    /** 달빛: 달빛이 드는 원 밖은 모두 맞는다. 2단계에서는 원이 하나 줄어든다 */
    private void moonlight(Move m) {
        tell(b.josa("이", "가") + " 달을 가립니다! 달빛이 드는 원으로 들어가세요!");
        int n = Math.max(1, m.count() - (b.phase2 ? 1 : 0)), windup = ticks(m.windup());
        var safe = new ArrayList<Location>();
        double a0 = rnd().nextDouble(Math.PI * 2);
        for (int i = 0; i < n; i++) {
            double a = a0 + Math.PI * 2 * i / n, d = arena * rnd().nextDouble(0.35, 0.7);
            safe.add(center.clone().add(Math.cos(a) * d, 0, Math.sin(a) * d));
        }
        safe.forEach(s -> prop("moonlight", s, m.size() / 3.2, windup + 20));
        var w = center.getWorld();
        sound(center, Sound.BLOCK_BEACON_POWER_SELECT, 2, 0.5);
        loop(t -> {
            if (t < windup) {
                safe.forEach(s -> ring(s, m.size(), SAFE));
                for (int i = 0; i < 24; i++) w.spawnParticle(Particle.DUST, spot(0, arena - 1).add(0, 0.2, 0), 1, Boss.WARN_DUST);
                if (t % 10 == 0) for (var p : b.targets()) {
                    boolean in = safe.stream().anyMatch(s -> dist(s, p.getLocation()) <= m.size());
                    b.hint(p, Component.text(in ? "◎ 달빛 안" : "◉ 어둠 속", in ? NamedTextColor.GREEN : NamedTextColor.RED));
                }
                return false;
            }
            for (int i = 0; i < 160; i++) w.spawnParticle(Particle.REVERSE_PORTAL, spot(0, arena - 1).add(0, 0.3, 0), 3, 0.2, 0.8, 0.2, 0.05);
            sound(center, Sound.ENTITY_WARDEN_SONIC_BOOM, 1.6, 0.7);
            for (var p : b.targets()) if (safe.stream().noneMatch(s -> dist(s, p.getLocation()) <= m.size())) {
                hurt(p, m.damage(), new Vector(0, 0.4, 0));
                p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 60, 0, false, false, true));
            }
            b.recover(14);
            return true;
        });
    }

    private static final int WEDGES = 8;

    /** 꼬리치기: 부챗살 여덟 칸 가운데 하나 건너 넷을 내려치고, 이어서 남은 넷을 친다 */
    private void tails(Move m, Player target) {
        var c = here();
        var front = dir(c, target.getLocation());
        face(front);
        int windup = ticks(m.windup()), gap = 20, hits = b.phase2 ? 3 : 2;
        double part = 360.0 / WEDGES;
        loop(t -> {
            int k = t < windup ? 0 : (t - windup) / gap + 1;
            if (t >= windup && (t - windup) % gap < 2) {
                for (int i = (k - 1) % 2; i < WEDGES; i += 2) {
                    var d = front.clone().rotateAroundY(Math.toRadians(part * i));
                    prop("tail", c.clone().setDirection(d), m.size() / 13, 40);
                }
                sound(c, Sound.ITEM_MACE_SMASH_GROUND, 1.8, 0.8);
                for (var p : b.targets()) {
                    if (!low(p) || dist(p.getLocation(), c) > m.size() || wedge(front, c, p.getLocation()) % 2 != (k - 1) % 2) continue;
                    hurt(p, m.damage(), dir(c, p.getLocation()).multiply(0.5).setY(0.5));
                }
                if (k == hits) { b.recover(14); return true; }
            }
            if (t % 4 == 0) for (int i = k % 2; i < WEDGES; i += 2) for (double e = -0.5; e <= 0.5; e += 0.25)
                line(c, c.clone().add(front.clone().rotateAroundY(Math.toRadians(part * (i + e))).multiply(m.size())), Boss.WARN_DUST);
            return false;
        });
    }

    /** at 이 front 를 가운데로 한 0 번부터 왼쪽으로 몇 번째 부챗살인가 */
    static int wedge(Vector front, Location c, Location at) {
        double x = at.getX() - c.getX(), z = at.getZ() - c.getZ();
        double deg = Math.toDegrees(Math.atan2(x * front.getZ() - z * front.getX(), x * front.getX() + z * front.getZ()));
        return Math.floorMod((int) Math.round(deg / (360.0 / WEDGES)), WEDGES);
    }

    // ── 난파선 소라게 무르간 ──

    /** 소용돌이: 모두를 끌어당긴 뒤 안쪽이 터진다. 물살을 거슬러 원 밖으로 달아난다 */
    private void whirlpool(Move m) {
        tell(b.josa("이", "가") + " 소용돌이를 일으킵니다! 물살을 거슬러 달아나세요!");
        var c = here();
        int windup = ticks(m.windup());
        prop("whirl", c, m.size() / 7, windup + 6);
        loop(t -> {
            if (t < windup) {
                b.warnCircle(c, m.size(), t / (double) windup);
                if (t % 8 == 0) sound(c, Sound.ENTITY_GENERIC_SPLASH, 1.6, 0.5);
                if (t % 6 == 0) for (var p : b.targets()) {
                    double d = dist(p.getLocation(), c);
                    if (d < 1.5) continue;
                    p.setVelocity(dir(p.getLocation(), c).multiply(b.phase2 ? 0.4 : 0.32).setY(p.getVelocity().getY()));
                }
                for (int i = 0; i < 8; i++) { // 빨려 드는 물살
                    double a = Math.PI * i / 4 + t * 0.1, r = m.size() * (2.4 - 1.4 * t / windup);
                    c.getWorld().spawnParticle(Particle.SPLASH, c.clone().add(Math.cos(a) * r, 0.3, Math.sin(a) * r), 6, 0.4, 0.1, 0.4);
                }
                return false;
            }
            prop("core", c, m.size() / 4.5, 40);
            sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.8, 0.5);
            for (var p : b.targets()) if (low(p) && dist(p.getLocation(), c) <= m.size()) hurt(p, m.damage(), dir(c, p.getLocation()).multiply(1.1).setY(0.8));
            b.recover(16);
            return true;
        });
    }

    /** 일제 포격: 경기장을 줄로 나눠 하나 건너 한 줄씩 쏘고, 이어서 남은 줄을 쏜다. 2단계에서는 방향을 바꿔 두 번 더 */
    private void broadside(Move m, Player target) {
        var front = dir(here(), target.getLocation());
        face(front);
        int windup = ticks(m.windup()), gap = 24, hits = b.phase2 ? 4 : 2, odd = rnd().nextInt(2);
        double lane = m.size();
        loop(t -> {
            int k = t < windup ? 0 : (t - windup) / gap + 1;
            if (t >= windup && (t - windup) % gap < 2) {
                fire(m, front, k - 1, odd);
                if (k == hits) { b.recover(16); return true; }
            }
            if (t % 4 == 0) {
                var along = k / 2 % 2 == 0 ? front : new Vector(-front.getZ(), 0, front.getX());
                var side = new Vector(-along.getZ(), 0, along.getX());
                for (int i = -(int) (arena / lane); i <= arena / lane; i++) {
                    if (Math.floorMod(i, 2) != (k + odd) % 2) continue;
                    for (double e : new double[]{-0.45, 0, 0.45}) {
                        double o = (i + e) * lane;
                        if (Math.abs(o) >= arena) continue;
                        double d = Math.sqrt(arena * arena - o * o);
                        var mid = center.clone().add(side.clone().multiply(o));
                        for (double q = -d; q < d; q += 1.4) center.getWorld().spawnParticle(Particle.DUST, mid.clone().add(along.clone().multiply(q)).add(0, 0.15, 0), 1, Boss.WARN_DUST);
                    }
                }
            }
            return false;
        });
    }

    private void fire(Move m, Vector front, int shot, int odd) {
        double lane = m.size();
        var along = shot / 2 % 2 == 0 ? front : new Vector(-front.getZ(), 0, front.getX());
        var side = new Vector(-along.getZ(), 0, along.getX());
        for (int i = -(int) (arena / lane); i <= arena / lane; i++) {
            if (Math.floorMod(i, 2) != (shot + odd) % 2 || Math.abs(i * lane) > arena - 1) continue;
            double d = Math.sqrt(arena * arena - Math.pow(i * lane, 2)) - 2;
            int n = Math.max(1, (int) (d / 7));
            for (int q = -n; q <= n; q++) prop("shell", center.clone().add(side.clone().multiply(i * lane)).add(along.clone().multiply(q * d / n)), lane / 4, 30);
        }
        sound(here(), Sound.ENTITY_GENERIC_EXPLODE, 2, 0.8);
        sound(here(), Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 2, 0.5);
        for (var p : b.targets()) {
            int i = (int) Math.round(p.getLocation().toVector().subtract(center.toVector()).dot(side) / lane);
            if (!low(p) || Math.floorMod(i, 2) != (shot + odd) % 2) continue;
            hurt(p, m.damage(), new Vector(0, 0.7, 0));
            b.afflict(p, 40);
        }
    }

    /** 닻사슬: 가까운 사람에게 닻을 건다. 사슬 길이보다 멀어지면 끊어지고, 못 끊으면 끌려와 맞는다. 2단계에서는 두 사람 */
    private void anchor(Move m) {
        var c = here();
        var caught = new ArrayList<>(b.targets().stream().sorted(Comparator.comparingDouble(p -> dist(p.getLocation(), c))).limit(b.phase2 ? 2 : 1).toList());
        int windup = ticks(m.windup());
        var hooks = new HashMap<UUID, FxModels.Prop>();
        for (var p : caught) hooks.put(p.getUniqueId(), prop("hook", p.getLocation(), 1, windup + 10));
        sound(c, Sound.BLOCK_ANVIL_LAND, 1.6, 0.6);
        loop(t -> {
            caught.removeIf(p -> {
                if (b.targets().contains(p) && dist(p.getLocation(), c) <= m.size()) return false;
                hooks.get(p.getUniqueId()).close();
                sound(p.getLocation(), Sound.BLOCK_CHAIN_BREAK, 2, 0.8);
                b.hint(p, Component.text("사슬을 끊었습니다!", NamedTextColor.GREEN));
                return true;
            });
            if (caught.isEmpty()) { b.recover(24); return true; }
            ring(c, m.size(), SAFE);
            for (var p : caught) {
                line(c.clone().add(0, 1.6, 0), p.getLocation().add(0, 0.9, 0), CHAIN);
                hooks.get(p.getUniqueId()).move(p.getLocation());
                if (t % 10 == 0) {
                    b.hint(p, Component.text("닻에 걸렸습니다! 초록 원 밖으로 달아나세요!", NamedTextColor.AQUA));
                    sound(p.getLocation(), Sound.BLOCK_CHAIN_PLACE, 1.4, 0.7);
                }
            }
            if (t < windup) return false;
            for (var p : caught) {
                hooks.get(p.getUniqueId()).close();
                double d = dist(p.getLocation(), c);
                hurt(p, m.damage(), dir(p.getLocation(), c).multiply(Math.min(2.4, d * 0.2)).setY(0.5));
                b.afflict(p, 60);
                sound(p.getLocation(), Sound.ITEM_TRIDENT_RIPTIDE_3, 1.6, 0.7);
            }
            b.recover(16);
            return true;
        });
    }

    /** 구르기: 껍데기에 숨어 벽에서 벽으로 굴러다닌다. 멈출 때마다 새 사람을 노린다 */
    private void roll(Move m) {
        int windup = ticks(m.windup()), rolls = m.count() + (b.phase2 ? 2 : 0);
        roll(m, windup, rolls);
    }

    private void roll(Move m, int windup, int left) {
        var target = b.victim();
        if (left == 0 || target == null) {
            b.anim.stop("roll");
            b.anim.play("unroll");
            b.recover(20);
            return;
        }
        var from = here();
        var d = dir(from, target.getLocation());
        double length = toWall(from, d) - 3;
        if (length < 4) { // 벽에 바짝 붙어 있으면 가운데로 튕겨 나온다
            d = dir(from, center);
            length = toWall(from, d) - 3;
        }
        var way = d;
        double far = length, speed = 0.85;
        var hit = new HashSet<UUID>();
        loop(t -> {
            if (t < windup) {
                b.warnLine(from, way, far, m.size());
                return false;
            }
            double gone = Math.min(far, (t - windup + 2) * speed);
            var at = from.clone().add(way.clone().multiply(gone));
            b.entity.teleport(at.setDirection(way));
            if (t % 6 == 0) sound(at, Sound.BLOCK_STONE_BREAK, 2, 0.5);
            at.getWorld().spawnParticle(Particle.SPLASH, at, 30, 1.2, 0.3, 1.2);
            for (var p : b.targets()) {
                if (!low(p) || dist(p.getLocation(), at) > m.size() + 0.6 || !hit.add(p.getUniqueId())) continue;
                hurt(p, m.damage(), way.clone().multiply(1.1).setY(0.6));
            }
            if (gone < far) return false;
            sound(at, Sound.ITEM_MACE_SMASH_GROUND, 1.8, 0.6);
            b.shake(at, 20);
            later(2, () -> roll(m, 14, left - 1));
            return true;
        });
    }

    /** from 에서 d 쪽으로 경기장 벽까지의 거리 */
    private double toWall(Location from, Vector d) {
        var off = from.toVector().subtract(center.toVector()).setY(0);
        double k = off.dot(d);
        return -k + Math.sqrt(Math.max(0, k * k - off.lengthSquared() + arena * arena));
    }

    // ── 해무리 뱀왕 사르한 ──

    /** 모래로 파고드는 틱, 솟아오르기 직전에 자리를 정하고 기다리는 틱 (gen_canyon.py 의 burrow, erupt) */
    private static final int DIG = 16, LOCK = 20;

    /** 모래 잠행: 땅속에서 쫓아와 발밑에서 솟구친다. 모래 물결을 보고 피한다 */
    private void burrow(Move m) {
        tell(b.josa("이", "가") + " 모래 속으로 사라졌습니다! 발밑을 조심하세요!");
        b.entity.setInvulnerable(true);
        burrow(m, m.count() + (b.phase2 ? 1 : 0));
    }

    private void burrow(Move m, int left) {
        var prey = b.victim();
        b.anim.play("burrow");
        sound(here(), Sound.BLOCK_SAND_BREAK, 2, 0.5);
        int chase = ticks(m.windup());
        var at = here();
        loop(t -> {
            var w = at.getWorld();
            if (t < DIG) {
                w.spawnParticle(Particle.BLOCK, at, 40, 1.6, 0.3, 1.6, Material.RED_SAND.createBlockData());
                return false;
            }
            if (t < DIG + chase) {
                if (prey != null && b.targets().contains(prey) && dist(at, prey.getLocation()) > 0.8) at.add(dir(at, prey.getLocation()).multiply(0.62));
                b.entity.teleport(at);
                w.spawnParticle(Particle.BLOCK, at.clone().add(0, 0.2, 0), 30, 0.9, 0.2, 0.9, Material.RED_SAND.createBlockData());
                w.spawnParticle(Particle.WAX_ON, at.clone().add(0, 0.4, 0), 4, 0.6, 0.2, 0.6);
                if (t % 6 == 0) sound(at, Sound.BLOCK_ROOTED_DIRT_BREAK, 2, 0.5);
                return false;
            }
            int s = t - DIG - chase;
            if (s < LOCK) {
                b.warnCircle(at, m.size(), s / (double) LOCK);
                return false;
            }
            b.anim.stop("burrow");
            b.anim.play("erupt");
            prop("geyser", at, m.size() / 4.5, 40);
            sound(at, Sound.ENTITY_GENERIC_EXPLODE, 1.8, 0.6);
            sound(at, Sound.ENTITY_RAVAGER_ROAR, 1.6, 0.7);
            for (var p : b.targets()) if (low(p) && dist(p.getLocation(), at) <= m.size()) hurt(p, m.damage(), dir(at, p.getLocation()).multiply(0.4).setY(1));
            if (left > 1) later(18, () -> burrow(m, left - 1));
            else {
                b.entity.setInvulnerable(false);
                b.recover(24);
            }
            return true;
        });
    }

    private static final int POOL = 160; // 독 웅덩이가 남는 틱 (gen_canyon.py 의 POOL)

    /** 독 뱉기: 떨어진 자리에 독 웅덩이가 남아 설 곳이 줄어든다 */
    private void venom(Move m, Player target) {
        face(dir(here(), target.getLocation()));
        int windup = ticks(m.windup()), n = m.count() + (b.phase2 ? 2 : 0);
        later(windup, () -> {
            var spots = new ArrayList<Location>();
            for (var p : b.targets()) if (spots.size() < n) spots.add(flat(p.getLocation()));
            while (spots.size() < n) spots.add(spot(3, arena - 4));
            sound(here(), Sound.ENTITY_LLAMA_SPIT, 2, 0.5);
            var from = here().add(0, 4, 0);
            for (var s : spots) loop(t -> { // 날아가는 독
                double k = t / 20.0;
                var at = from.clone().add(s.toVector().subtract(from.toVector()).multiply(k)).add(0, 16 * k * (1 - k), 0);
                at.getWorld().spawnParticle(Particle.ITEM_SLIME, at, 8, 0.25, 0.25, 0.25);
                b.warnCircle(s, m.size(), k);
                if (t < 20) return false;
                pool(s, m);
                return true;
            });
            b.recover(26);
        });
    }

    private void pool(Location s, Move m) {
        prop("venom", s, m.size() / 3, POOL + 10);
        sound(s, Sound.BLOCK_SLIME_BLOCK_BREAK, 1.6, 0.6);
        for (var p : b.targets()) if (low(p) && dist(p.getLocation(), s) <= m.size()) hurt(p, m.damage(), null);
        loop(t -> {
            if (t % 20 == 18) for (var p : b.targets()) if (low(p) && dist(p.getLocation(), s) <= m.size()) {
                hurt(p, m.damage() * 0.3, null);
                p.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 30, 0, false, true, true));
            }
            if (t % 6 == 0) s.getWorld().spawnParticle(Particle.ITEM_SLIME, s.clone().add(0, 0.4, 0), 4, m.size() / 2, 0.1, m.size() / 2);
            return t >= POOL;
        });
    }

    /** 해시계가 도는 틱과 그동안 도는 각도, 모델의 빛줄기 길이 (gen_canyon.py 의 DIAL, DIAL_TURN) */
    static final int DIAL = 100, DIAL_TURN = 200;
    private static final double BEAM = 24;

    /** 해시계: 보스에서 뻗은 빛줄기가 천천히 돈다. 보스를 보고 오른쪽으로 함께 돈다. 안쪽일수록 쉽다. 2단계에서는 세 줄기 */
    private void sundial(Move m, Player target) {
        tell("의 해시계가 돕니다! 빛줄기보다 먼저 오른쪽으로 도세요!");
        var c = here();
        int beams = m.count() + (b.phase2 ? 1 : 0), windup = ticks(m.windup());
        // 노린 사람이 빛줄기 한가운데 사이에 서도록
        var first = dir(c, target.getLocation()).rotateAroundY(-Math.PI / beams);
        var next = new HashMap<UUID, Integer>();
        loop(t -> {
            if (t < windup) {
                for (int i = 0; i < beams; i++) {
                    var d = first.clone().rotateAroundY(Math.PI * 2 * i / beams);
                    b.warnLine(c, d, arena, m.size());
                    for (int k = 1; k < 5; k++) c.getWorld().spawnParticle(Particle.DUST, c.clone().add(d.clone().rotateAroundY(0.05 * k + 0.004 * t).multiply(8)).add(0, 0.4, 0), 1, GOLD); // 도는 쪽
                }
                return false;
            }
            int s = t - windup;
            if (s < 2) {
                for (int i = 0; i < beams; i++) prop("beam", c.clone().setDirection(first.clone().rotateAroundY(Math.PI * 2 * i / beams)), arena / BEAM, DIAL + 10);
                sound(c, Sound.BLOCK_BEACON_ACTIVATE, 2, 0.8);
            }
            if (s % 8 == 0) sound(c, Sound.BLOCK_FIRE_AMBIENT, 2, 1.4);
            for (int i = 0; i < beams; i++) {
                var d = first.clone().rotateAroundY(Math.PI * 2 * i / beams + Math.toRadians(DIAL_TURN * s / (double) DIAL));
                for (var p : b.targets()) {
                    var off = p.getLocation().toVector().subtract(c.toVector());
                    if (!low(p) || off.dot(d) < 0.5 || Math.abs(off.getX() * d.getZ() - off.getZ() * d.getX()) > m.size() || next.getOrDefault(p.getUniqueId(), 0) > t) continue;
                    next.put(p.getUniqueId(), t + 20);
                    hurt(p, m.damage(), null);
                    b.afflict(p, 60);
                }
            }
            if (s < DIAL) return false;
            b.recover(14);
            return true;
        });
    }

    // ── 화산룡 이그람 ──

    /** 불길이 터지기까지, 타는 시간 (gen_volcano.py 의 fx_trail) */
    private static final int TRAIL_LEAD = 12, TRAIL = 70;

    /** 융단 폭격: 날아올라 한 사람 위를 지나 벽까지 가로지른다. 지나간 길이 불바다가 된다 */
    private void strafe(Move m) {
        tell(b.josa("이", "가") + " 날아올랐습니다! 지나간 길에 불이 붙습니다!");
        strafe(m, ticks(m.windup()), m.count() + (b.phase2 ? 1 : 0));
    }

    private void strafe(Move m, int windup, int left) {
        var target = b.victim();
        if (left == 0 || target == null) {
            b.anim.stop("strafe");
            b.anim.play("land");
            b.recover(24);
            return;
        }
        var from = here();
        var way = dir(from, target.getLocation());
        double wall = toWall(from, way) - 4, far = wall < 6 ? 0 : wall;
        if (far == 0) {
            way = dir(from, center);
            far = toWall(from, way) - 4;
        }
        var d = way;
        double length = far, speed = 0.75;
        double[] burnt = {0};
        loop(t -> {
            if (t < windup) {
                b.warnLine(from, d, length, m.size());
                return false;
            }
            double gone = Math.min(length, (t - windup + 2) * speed);
            var at = from.clone().add(d.clone().multiply(gone));
            b.entity.teleport(at.clone().setDirection(d));
            while (burnt[0] <= gone) {
                trail(from.clone().add(d.clone().multiply(burnt[0])).setDirection(d), m);
                burnt[0] += 4;
            }
            if (t % 8 == 0) sound(at, Sound.ENTITY_ENDER_DRAGON_FLAP, 2, 0.7);
            if (gone < length) return false;
            later(2, () -> strafe(m, 22, left - 1));
            return true;
        });
    }

    private void trail(Location s, Move m) {
        prop("trail", s, m.size() / 2.5, TRAIL_LEAD + TRAIL + 6);
        var d = s.getDirection().setY(0).normalize();
        loop(t -> {
            if (t < TRAIL_LEAD) return false;
            boolean burst = t - TRAIL_LEAD < 2;
            if (burst) sound(s, Sound.ITEM_FIRECHARGE_USE, 1.4, 0.6);
            if (burst || (t - TRAIL_LEAD) % 20 == 0) for (var p : b.targets()) {
                var off = p.getLocation().toVector().subtract(s.toVector());
                if (!low(p) || Math.abs(off.dot(d)) > 2 || Math.abs(off.getX() * d.getZ() - off.getZ() * d.getX()) > m.size()) continue;
                hurt(p, burst ? m.damage() : m.damage() * 0.3, null);
                b.afflict(p, 60);
            }
            return t >= TRAIL_LEAD + TRAIL;
        });
    }

    /** 화산탄 표식: 저마다 원이 하나씩 따라다닌다. 겹친 수만큼 아프므로 흩어진다 */
    private void scatter(Move m) {
        tell(b.josa("이", "가") + " 모두를 노립니다! 원이 겹치지 않게 흩어지세요!");
        int windup = ticks(m.windup());
        var marked = b.targets();
        loop(t -> {
            var on = marked.stream().filter(b.targets()::contains).toList();
            if (t < windup) {
                for (var p : on) {
                    var at = flat(p.getLocation());
                    int with = (int) on.stream().filter(q -> dist(q.getLocation(), at) <= m.size()).count();
                    b.circle(at, m.size());
                    if (t % 4 == 0) b.hint(p, Component.text(with > 1 ? "◉ " + with + "명이 겹쳤습니다" : "◎ 잘 떨어졌습니다", with > 1 ? NamedTextColor.RED : NamedTextColor.GREEN));
                    if (t % 10 == 0) p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BIT, 1, (float) (0.7 + t / (double) windup));
                }
                return false;
            }
            var spots = on.stream().map(p -> flat(p.getLocation())).toList();
            for (var s : spots) {
                prop("core", s, m.size() / 4.5, 40);
                sound(s, Sound.ENTITY_GENERIC_EXPLODE, 1.4, 0.8);
            }
            for (var p : b.targets()) {
                long n = spots.stream().filter(s -> dist(s, p.getLocation()) <= m.size()).count();
                if (n > 0) hurt(p, scatterDamage(m.damage(), n), new Vector(0, 0.5, 0));
            }
            b.recover(18);
            return true;
        });
    }

    /** 자기 원만 맞으면 3할, 다른 사람의 원과 겹칠 때마다 damage 가 더해진다 */
    static double scatterDamage(double damage, long circles) {
        return damage * (circles - 0.7);
    }

    private static final int COMET_FALL = 30; // 달이 떨어지는 데 걸리는 틱 (gen_volcano.py 의 COMET_FALL)

    /** 혈월 낙하: 떨어진 곳에서 멀수록 덜 아프다. size 칸 밖은 다치지 않는다 */
    private void comet(Move m) {
        tell(b.josa("이", "가") + " 혈월을 떨어뜨립니다! 되도록 멀리 달아나세요!");
        int windup = ticks(m.windup()), n = b.phase2 ? m.count() + 1 : m.count();
        double a = rnd().nextDouble(Math.PI * 2);
        for (int i = 0; i < n; i++) {
            var at = center.clone().add(Math.cos(a + Math.PI * i) * arena * 0.6, 0, Math.sin(a + Math.PI * i) * arena * 0.6);
            boolean last = i == n - 1;
            later(i * 50, () -> loop(t -> {
                if (t <= windup - COMET_FALL && t + 2 > windup - COMET_FALL) prop("comet", at, 1, 70);
                if (t < windup) {
                    b.warnCircle(at, 5, t / (double) windup);
                    if (t % 4 == 0) for (double r = 10; r < m.size(); r += 6) ring(at, r, GOLD);
                    if (t % 10 == 0) sound(at, Sound.BLOCK_BELL_USE, 2, 0.5);
                    return false;
                }
                sound(at, Sound.ENTITY_GENERIC_EXPLODE, 3, 0.4);
                sound(at, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 2, 0.6);
                for (var p : b.targets()) {
                    double damage = cometDamage(m.damage(), dist(p.getLocation(), at), m.size());
                    if (damage > 0) hurt(p, damage, dir(at, p.getLocation()).multiply(0.9).setY(0.6));
                }
                if (last) b.recover(20);
                return true;
            }));
        }
    }

    /** 5칸 안은 온전히, 거기서부터 size 칸까지 고르게 줄어든다 */
    static double cometDamage(double damage, double distance, double size) {
        return damage * Math.max(0, Math.min(1, (size - distance) / (size - 5)));
    }

    // ── 보스마다 하나씩 더한 공격 ──

    /** 잿빛 파수꾼 · 떠도는 파편: 부챗살로 날아간 파편이 벽에서 멈췄다가 뒤에서 되돌아온다 */
    private void shards(Move m) {
        var target = b.victim();
        if (target == null) { b.recover(1); return; }
        tell(b.josa("이", "가") + " 파편을 날립니다! 날아간 파편은 되돌아옵니다!");
        var from = here();
        var mid = dir(from, target.getLocation());
        face(mid);
        int windup = ticks(m.windup()), pause = 16;
        double out = 0.7, back = 0.85;
        var lanes = new ArrayList<Vector>();
        for (int i = 0; i < m.count(); i++) lanes.add(mid.clone().rotateAroundY(Math.toRadians(24) * (i - (m.count() - 1) / 2.0)));
        var far = lanes.stream().map(d -> toWall(from, d) - 1.5).toList();
        double longest = far.stream().mapToDouble(Double::doubleValue).max().orElse(1);
        int gone = windup + (int) Math.ceil(longest / out), turn = gone + pause, end = turn + (int) Math.ceil(longest / back);
        var stones = new ArrayList<FxModels.Prop>();
        var hitOut = new HashSet<UUID>();
        var hitBack = new HashSet<UUID>();
        loop(t -> {
            if (t < windup || t >= gone && t < turn) {
                if (t % 4 == 0) for (int i = 0; i < lanes.size(); i++) b.warnLine(from, lanes.get(i), far.get(i), m.size());
                if (t >= gone && t < gone + 2) sound(from, Sound.BLOCK_BEACON_ACTIVATE, 1.5, 1.6);
                return false;
            }
            if (stones.isEmpty()) {
                for (var d : lanes) stones.add(prop("shard", from.clone().setDirection(d), 1, end + 10));
                sound(from, Sound.ENTITY_BREEZE_SHOOT, 2, 0.6);
            }
            boolean home = t >= turn;
            for (int i = 0; i < lanes.size(); i++) {
                double at = home ? far.get(i) - (t - turn) * back : Math.min(far.get(i), (t - windup) * out);
                if (at < 0) { stones.get(i).close(); continue; }
                var s = from.clone().add(lanes.get(i).clone().multiply(at));
                stones.get(i).move(s.clone().setDirection(lanes.get(i)));
                for (var p : b.targets()) if (low(p) && dist(p.getLocation(), s) <= m.size() + 0.3 && (home ? hitBack : hitOut).add(p.getUniqueId()))
                    hurt(p, m.damage(), lanes.get(i).clone().multiply(home ? -0.5 : 0.5).setY(0.35));
            }
            if (t < end) return false;
            b.recover(8);
            return true;
        });
    }

    /** 서리관 묘지기 · 비석: 솟은 비석 뒤에 숨어 칼바람을 피한다. 2단계에서는 비석이 하나 적다 */
    private void tombs(Move m) {
        tell(b.josa("이", "가") + " 칼바람을 모읍니다! 비석 뒤에 숨으세요!");
        var from = here();
        int rise = 20, windup = ticks(m.windup()), n = Math.max(1, m.count() - (b.phase2 ? 1 : 0));
        var stones = new ArrayList<Location>();
        for (int i = 0; i < 60 && stones.size() < n; i++) {
            var s = spot(3, arena - 6);
            if (dist(s, from) > 5 && stones.stream().allMatch(q -> dist(q, s) > 7)) stones.add(s);
        }
        for (var s : stones) prop("tomb", s.clone().setDirection(dir(s, from)), 1, windup + 24);
        sound(from, Sound.BLOCK_DEEPSLATE_BREAK, 2, 0.5);
        loop(t -> {
            if (t < windup) {
                if (t % 4 == 0) for (var s : stones) { // 비석이 가려 주는 자리
                    var d = dir(from, s);
                    var side = new Vector(-d.getZ(), 0, d.getX()).multiply(m.size());
                    line(s.clone().add(side), s.clone().add(side).add(d.clone().multiply(SHELTER)), SAFE);
                    line(s.clone().subtract(side), s.clone().subtract(side).add(d.clone().multiply(SHELTER)), SAFE);
                }
                if (t >= rise) for (var p : b.targets()) {
                    from.getWorld().spawnParticle(Particle.SNOWFLAKE, p.getLocation().add(0, 1.2, 0), 8, 2.5, 1, 2.5, 0.1);
                    boolean safe = stones.stream().anyMatch(s -> covered(from, s, p.getLocation(), m.size()));
                    if (t % 4 == 0) b.hint(p, Component.text(safe ? "비석이 바람을 막아 줍니다" : "비석 뒤로 숨으세요", safe ? NamedTextColor.GREEN : NamedTextColor.RED));
                }
                if (t % 12 == 0) sound(from, Sound.ENTITY_BREEZE_CHARGE, 2, 0.5 + t / (double) windup);
                return false;
            }
            sound(center, Sound.ENTITY_BREEZE_WIND_BURST, 3, 0.5);
            for (int i = 0; i < 48; i++) {
                double a = Math.PI * i / 24;
                for (double r = 2; r < arena; r += 2) from.getWorld().spawnParticle(Particle.SNOWFLAKE, from.getX() + Math.cos(a) * r, from.getY() + 1, from.getZ() + Math.sin(a) * r, 1, 0.2, 0.5, 0.2, 0.05);
            }
            for (var p : b.targets()) {
                if (stones.stream().anyMatch(s -> covered(from, s, p.getLocation(), m.size()))) continue;
                hurt(p, m.damage(), dir(from, p.getLocation()).multiply(1.2).setY(0.4));
                p.setFreezeTicks(200);
            }
            b.recover(18);
            return true;
        });
    }

    /** 비석 뒤 이만큼까지 바람이 닿지 않는다 */
    private static final double SHELTER = 7;

    /** from 에서 부는 바람을 stone 이 막아 주는 자리인지. half = 비석이 가리는 폭의 절반 */
    static boolean covered(Location from, Location stone, Location at, double half) {
        var d = dir(from, stone);
        var off = at.toVector().subtract(stone.toVector()).setY(0);
        double behind = off.dot(d);
        return behind > 0 && behind < SHELTER && off.clone().subtract(d.multiply(behind)).length() <= half;
    }

    private static final double SHEAR_FROM = 80; // 가윗날이 벌어진 각도(한쪽)

    /** 바르칸 · 불가위: 양쪽으로 벌어진 불의 칼날이 앞에서 맞물린다. 앞과 뒤를 번갈아 자르므로 반대쪽으로 돌아간다 */
    private void shear(Move m) {
        var target = b.victim();
        if (target == null) { b.recover(1); return; }
        tell(b.josa("이", "가") + " 불가위를 벌립니다! 날이 닫히기 전에 반대편으로 도세요!");
        var axis = dir(here(), target.getLocation());
        face(axis);
        shear(m, axis, ticks(m.windup()), m.count() + (b.phase2 ? 1 : 0));
    }

    private void shear(Move m, Vector axis, int windup, int left) {
        var from = here();
        int close = 18;
        var hit = new HashSet<UUID>();
        var blades = new ArrayList<FxModels.Prop>();
        loop(t -> {
            if (t < windup) {
                for (int s = -1; s <= 1; s += 2) {
                    var d = axis.clone().rotateAroundY(Math.toRadians(s * SHEAR_FROM));
                    line(from, from.clone().add(d.multiply(m.size())), Boss.WARN_DUST);
                }
                for (double a = -SHEAR_FROM; a <= SHEAR_FROM; a += 4) { // 닫히며 쓸고 갈 자리
                    var d = axis.clone().rotateAroundY(Math.toRadians(a));
                    from.getWorld().spawnParticle(Particle.DUST, from.clone().add(d.multiply(m.size() * ((t % 10 + 2) / 12.0))).add(0, 0.15, 0), 1, Boss.WARN_DUST);
                }
                return false;
            }
            double was = SHEAR_FROM * (1 - (t - windup) / (double) close), now = Math.max(0, SHEAR_FROM * (1 - (t + 2 - windup) / (double) close));
            for (int i = 0; i < 2; i++) {
                var at = from.clone().setDirection(axis.clone().rotateAroundY(Math.toRadians((i == 0 ? 1 : -1) * now)));
                if (blades.size() <= i) blades.add(prop("blade", at, m.size() / 14, close + 14));
                else blades.get(i).move(at);
            }
            if (t - windup < 2) sound(from, Sound.ITEM_FIRECHARGE_USE, 2, 0.5);
            for (var p : b.targets()) {
                if (!low(p) || dist(p.getLocation(), from) > m.size()) continue;
                double off = Math.toDegrees(dir(from, p.getLocation()).angle(axis));
                if (off > was + 4 || off < now - 4 || !hit.add(p.getUniqueId())) continue;
                hurt(p, m.damage(), new Vector(0, 0.5, 0));
                b.afflict(p, 60);
            }
            if (t < windup + close) return false;
            sound(from, Sound.BLOCK_ANVIL_LAND, 2, 0.6);
            if (left > 1) later(4, () -> {
                var back = axis.clone().multiply(-1);
                face(back);
                b.anim.play("shear");
                shear(m, back, windup, left - 1);
            });
            else b.recover(16);
            return true;
        });
    }

    /** 오르둔 · 뒤쫓는 뿌리: 밟고 지나간 자리마다 뿌리가 솟는다. 2단계에서는 가끔 앞길도 막는다 */
    private void stalk(Move m) {
        tell(b.josa("이", "가") + " 발자국을 쫓습니다! 멈추거나 되돌아가지 마세요!");
        int windup = ticks(m.windup()), gap = 8;
        var last = new HashMap<UUID, Location>();
        loop(t -> {
            if (t < windup) {
                if (t % 4 == 0) for (var p : b.targets()) ring(flat(p.getLocation()), m.size(), GOLD);
                return false;
            }
            int n = (t - windup) / gap;
            if (n >= m.count()) { b.recover(24); return true; }
            if ((t - windup) % gap != 0) return false;
            for (var p : b.targets()) {
                var at = flat(p.getLocation());
                var was = last.put(p.getUniqueId(), at);
                var spot = at;
                if (b.phase2 && n % 3 == 2 && was != null) spot = inside(at.clone().add(at.toVector().subtract(was.toVector()).multiply(2.4)), 1);
                spot = spot.clone();
                spot.setYaw(rnd().nextFloat() * 360);
                strike(spot, m.size(), 14, m.damage(), "root", m.size() / 1.7, 0, q -> q.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 20, 1, false, true, true)));
                sound(spot, Sound.BLOCK_ROOTED_DIRT_BREAK, 1.4, 0.6);
            }
            return false;
        });
    }

    /** 은월 · 그림자 걸음: 사라졌다가 등 뒤에 나타나 십자로 벤다. 십자와 엑스자를 번갈아 벤다 */
    private void blink(Move m) {
        tell(b.josa("이", "가") + " 그림자에 숨습니다! 갈라지는 선 사이로 피하세요!");
        blink(m, 0, m.count() + (b.phase2 ? 2 : 0));
    }

    private void blink(Move m, int done, int total) {
        var target = b.victim();
        if (done >= total || target == null) { b.recover(16); return; }
        var old = here();
        var back = target.getLocation().getDirection().setY(0);
        if (back.lengthSquared() < 1e-4) back = new Vector(0, 0, 1);
        var to = inside(target.getLocation().add(back.normalize().multiply(-3)), 2);
        old.getWorld().spawnParticle(Particle.REVERSE_PORTAL, old.clone().add(0, 1.2, 0), 60, 0.8, 1, 0.8, 0.1);
        to.getWorld().spawnParticle(Particle.CHERRY_LEAVES, to.clone().add(0, 1.5, 0), 40, 1, 1, 1);
        b.entity.teleport(to.clone().setDirection(dir(to, target.getLocation())));
        b.anim.play("blink");
        sound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 1.5, 0.7);
        int windup = ticks(m.windup());
        double turn = done % 2 * Math.PI / 4;
        double half = 1.3;
        loop(t -> {
            if (t < windup) {
                if (t % 4 == 0) for (int i = 0; i < 4; i++) b.warnLine(to, new Vector(0, 0, 1).rotateAroundY(turn + Math.PI / 2 * i), m.size(), half);
                return false;
            }
            prop("slash", to.clone().setDirection(new Vector(0, 0, 1).rotateAroundY(turn)), m.size() / 12, 24);
            sound(to, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 2, 0.6);
            for (var p : b.targets()) if (low(p) && onCross(to, turn, p.getLocation(), m.size(), half)) hurt(p, m.damage(), new Vector(0, 0.45, 0));
            later(12, () -> blink(m, done + 1, total));
            return true;
        });
    }

    /** turn 만큼 돌린 십자(길이 length, 폭의 절반 half) 위에 있는지 */
    static boolean onCross(Location c, double turn, Location at, double length, double half) {
        var d = new Vector(0, 0, 1).rotateAroundY(turn);
        double x = at.getX() - c.getX(), z = at.getZ() - c.getZ();
        double along = Math.abs(x * d.getX() + z * d.getZ()), across = Math.abs(x * d.getZ() - z * d.getX());
        return along <= length && across <= half || across <= length && along <= half;
    }

    /** 무르간 · 포문 순서: 갑판을 네 칸으로 나눠 번쩍인 차례대로 터뜨린다. 차례를 외워 먼저 터진 칸으로 옮긴다 */
    private void salvo(Move m) {
        tell(b.josa("이", "가") + " 포문을 엽니다! 번쩍이는 차례를 외우세요!");
        int windup = ticks(m.windup()), step = b.phase2 ? 12 : 16, fire = windup + step * 4 + 8, gap = 18;
        var order = new ArrayList<>(List.of(0, 1, 2, 3));
        java.util.Collections.shuffle(order, rnd());
        loop(t -> {
            if (t % 4 == 0) for (int s = -1; s <= 1; s += 2) { // 칸을 나누는 선
                line(center, center.clone().add(s * arena, 0, 0), GOLD);
                line(center, center.clone().add(0, 0, s * arena), GOLD);
            }
            if (t < windup) return false;
            if (t < fire) {
                int k = (t - windup) / step;
                if (k > 3) return false;
                if ((t - windup) % step < 2) for (var p : b.targets()) {
                    p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BELL, 1.5f, 0.8f + k * 0.25f);
                    b.hint(p, Component.text((k + 1) + "번째", NamedTextColor.RED));
                }
                if ((t - windup) % step < step - 4) quarter(order.get(k), 70, p -> center.getWorld().spawnParticle(Particle.DUST, p.add(0, 0.2, 0), 1, Boss.WARN_DUST));
                return false;
            }
            int k = (t - fire) / gap;
            if (k > 3) { b.recover(14); return true; }
            if ((t - fire) % gap >= 2) return false;
            int zone = order.get(k);
            quarter(zone, 5, p -> prop("shell", p, 1, 40));
            quarter(zone, 26, p -> center.getWorld().spawnParticle(Particle.EXPLOSION, p.add(0, 0.6, 0), 1));
            sound(center, Sound.ENTITY_GENERIC_EXPLODE, 2.5, 0.7);
            for (var p : b.targets()) if (low(p) && quarterOf(center, p.getLocation()) == zone) hurt(p, m.damage(), new Vector(0, 0.6, 0));
            return false;
        });
    }

    static int quarterOf(Location c, Location at) {
        return (at.getX() > c.getX() ? 1 : 0) + (at.getZ() > c.getZ() ? 2 : 0);
    }

    /** 네 칸 가운데 한 칸의 아무 자리 n 군데 */
    private void quarter(int zone, int n, Consumer<Location> put) {
        for (int i = 0; i < n; i++) {
            double a = rnd().nextDouble(Math.PI / 2), d = Math.sqrt(rnd().nextDouble()) * (arena - 1);
            put.accept(center.clone().add((zone & 1) == 0 ? -Math.cos(a) * d : Math.cos(a) * d, 0, (zone & 2) == 0 ? -Math.sin(a) * d : Math.sin(a) * d));
        }
    }

    private static final int ECLIPSE = 140; // 해가 가려진 동안 (gen_canyon.py 의 ECLIPSE)

    /** 사르한 · 일식: 떠도는 그늘 밖은 모두 타오른다. 그늘을 따라 걷는다. 2단계에서는 더 빠르다 */
    private void eclipse(Move m) {
        var target = b.victim();
        if (target == null) { b.recover(1); return; }
        tell(b.josa("이", "가") + " 해를 삼킵니다! 움직이는 그늘 안에 머무르세요!");
        int windup = ticks(m.windup());
        double speed = b.phase2 ? 0.15 : 0.1;
        var at = inside(target.getLocation().add(rnd().nextDouble(-7, 7), 0, rnd().nextDouble(-7, 7)), m.size() + 2);
        var goal = new Location[]{spot(4, arena - m.size() - 2)};
        var shade = prop("shade", at, m.size() / 4, windup + ECLIPSE + 10);
        loop(t -> {
            if (t >= windup + ECLIPSE) {
                shade.close();
                b.recover(16);
                return true;
            }
            if (t >= windup) {
                if (dist(at, goal[0]) < 1) goal[0] = spot(4, arena - m.size() - 2);
                at.add(dir(at, goal[0]).multiply(speed * 2));
                shade.move(at);
            }
            ring(at, m.size(), SAFE);
            int glow = t < windup ? 30 : 90;
            for (int i = 0; i < glow; i++) {
                var s = spot(0, arena - 1);
                if (dist(s, at) > m.size()) center.getWorld().spawnParticle(Particle.DUST, s.add(0, 0.2, 0), 1, Boss.WARN_DUST);
            }
            if (t < windup) {
                if (t % 10 == 0) sound(center, Sound.BLOCK_BEACON_POWER_SELECT, 2, 0.5 + t / (double) windup);
                return false;
            }
            if ((t - windup) % 20 == 0) for (var p : b.targets()) if (low(p) && dist(p.getLocation(), at) > m.size()) {
                hurt(p, m.damage(), null);
                b.afflict(p, 40);
            }
            return false;
        });
    }

    /** 이그람 · 불벼락 창: 벽에서 벽으로 꿰뚫는 창이 한 사람씩 노리며 잇달아 날아온다. 마지막 몇 줄은 한꺼번에 되돌아온다 */
    private void lances(Move m) {
        tell(b.josa("이", "가") + " 불벼락 창을 퍼붓습니다! 마지막 창들은 되돌아옵니다!");
        int windup = ticks(m.windup()), gap = 11, n = m.count() + (b.phase2 ? 4 : 0), again = 3;
        var thrown = new ArrayList<Location>();
        loop(t -> {
            if (t < windup || (t - windup) % gap >= 2) return false;
            int k = (t - windup) / gap;
            if (k < n) {
                var all = b.targets();
                if (all.isEmpty()) { b.recover(1); return true; }
                var at = flat(all.get(k % all.size()).getLocation());
                var d = new Vector(0, 0, 1).rotateAroundY(rnd().nextDouble(Math.PI * 2));
                var from = at.clone().add(d.clone().multiply(-toWall(at, d.clone().multiply(-1)))).setDirection(d);
                lance(from, m, 18);
                if (k >= n - again) thrown.add(from);
                return false;
            }
            if (k < n + 2) return false;
            sound(center, Sound.BLOCK_BELL_RESONATE, 2, 1.4);
            for (var from : thrown) {
                var d = from.getDirection().setY(0).normalize();
                lance(from.clone().add(d.clone().multiply(toWall(from, d))).setDirection(d.multiply(-1)), m, 24);
            }
            b.recover(44);
            return true;
        });
    }

    private void lance(Location from, Move m, int delay) {
        var d = from.getDirection().setY(0).normalize();
        double length = toWall(from, d);
        int fly = 6;
        var spear = new FxModels.Prop[1];
        loop(t -> {
            if (t < delay) {
                if (t % 4 == 0) b.warnLine(from, d, length, m.size());
                return false;
            }
            var at = from.clone().add(d.clone().multiply(Math.min(length, length * (t - delay) / fly))).setDirection(d);
            if (spear[0] == null) {
                spear[0] = prop("lance", at, 1, fly + 12);
                sound(at, Sound.ITEM_TRIDENT_THROW, 2, 0.6);
                for (var p : b.targets()) {
                    var off = p.getLocation().toVector().subtract(from.toVector());
                    if (!low(p) || Math.abs(off.getX() * d.getZ() - off.getZ() * d.getX()) > m.size()) continue;
                    hurt(p, m.damage(), new Vector(0, 0.45, 0));
                    b.afflict(p, 40);
                }
            } else spear[0].move(at);
            at.getWorld().spawnParticle(Particle.FLAME, at.clone().add(0, 1, 0), 12, 0.6, 0.4, 0.6, 0.03);
            if (t < delay + fly) return false;
            spear[0].close();
            return true;
        });
    }

    // ── 필드 보스의 소품: 블록으로 만든 바위, 뿌리, 쇳조각 ──

    /** 싸움터에 남은 소품. 바위갈기의 바위와 뿔벌레의 쇳조각은 다음 공격이 쓴다 */
    private final List<BlockDisplay> stones = new ArrayList<>();
    private final List<BlockDisplay> thorns = new ArrayList<>();
    private static final int STONES = 10;

    private static BlockDisplay stone(Location at, Material m, float wide, float tall) {
        at = at.clone();
        at.setYaw(rnd().nextInt(360));
        at.setPitch(0);
        return at.getWorld().spawn(at, BlockDisplay.class, d -> {
            d.setBlock(m.createBlockData());
            d.setPersistent(false);
            d.setTeleportDuration(2);
            d.setTransformation(new Transformation(new Vector3f(-wide / 2, 0, -wide / 2), new Quaternionf(), new Vector3f(wide, tall, wide), new Quaternionf()));
        });
    }

    private void keep(BlockDisplay d) {
        stones.add(d);
        if (stones.size() > STONES) stones.removeFirst().remove();
    }

    // ── 바위갈기 쿠르간 ──

    /** 던지는 간격, 날아가는 시간(틱) (gen_altar.py 의 boulder: 0.8초마다 다섯 번) */
    private static final int TOSS = 16, FLY = 18;

    /** 바위 던지기: 엄니로 바위를 떠서 사람에게 던진다. 떨어진 바위는 남아 폭주를 막는 벽이 된다 */
    private void boulder(Move m) {
        int windup = ticks(m.windup());
        loop(t -> {
            int since = t - windup;
            if (since < 0) return false;
            if (since % TOSS == 0 && since / TOSS < m.count()) {
                var target = b.victim();
                if (target != null) {
                    var to = inside(target.getLocation(), 2);
                    face(dir(here(), to));
                    toss(m, here().add(0, 5, 0), to);
                }
            }
            if (since < TOSS * m.count()) return false;
            b.recover(10);
            return true;
        });
    }

    private void toss(Move m, Location from, Location to) {
        var rock = stone(from, Material.MOSSY_COBBLESTONE, 2.4f, 2.2f);
        stones.add(rock); // 날아가는 동안 보스가 쓰러져도 치워지게
        var way = to.toVector().subtract(from.toVector());
        sound(from, Sound.ENTITY_RAVAGER_ATTACK, 1.6, 0.6);
        b.danger(to, m.size(), FLY);
        loop(t -> {
            double k = Math.min(1, (t + 2) / (double) FLY);
            var at = from.clone().add(way.clone().multiply(k)).add(0, 14 * k * (1 - k), 0);
            at.setYaw(rock.getYaw());
            rock.teleport(at);
            b.warnCircle(to, m.size(), k);
            if (k < 1) return false;
            sound(to, Sound.ENTITY_GENERIC_EXPLODE, 1.2, 0.7);
            to.getWorld().spawnParticle(Particle.BLOCK, to.clone().add(0, 0.6, 0), 60, 1.2, 0.5, 1.2, Material.COBBLESTONE.createBlockData());
            for (var p : b.targets()) if (low(p) && dist(p.getLocation(), to) <= m.size()) hurt(p, m.damage(), dir(to, p.getLocation()).multiply(0.6).setY(0.5));
            stones.remove(rock);
            keep(rock);
            return true;
        });
    }

    /** 부딪혀 정신을 잃는 시간(틱, gen_altar.py 의 dizzy)과 그동안 더 받는 피해 */
    private static final int DIZZY = 80;
    private static final double OPEN = 1.5;

    /** 폭주: 제단 끝까지 들이받으며 달린다. 길에 바위가 있으면 부딪혀 정신을 잃는다 */
    private void stampede(Move m, int left) {
        var target = b.victim();
        if (left == 0 || target == null) {
            b.recover(20);
            return;
        }
        if (left < m.count()) b.anim.play("stampede");
        else tell(b.josa("이", "가") + " 땅을 긁습니다! 바위 뒤로 유인하세요!");
        var from = here();
        var d = dir(from, target.getLocation());
        if (toWall(from, d) < 8) d = dir(from, center); // 가장자리에 붙어 있으면 가운데 쪽으로
        var way = d;
        double far = toWall(from, d) - 2;
        var wall = stones.stream().filter(s -> {
            var off = s.getLocation().toVector().subtract(from.toVector());
            double along = off.dot(way);
            return along > 2 && along < far + 1 && Math.abs(off.getX() * way.getZ() - off.getZ() * way.getX()) < m.size() + 0.6;
        }).min(Comparator.comparingDouble(s -> dist(s.getLocation(), from))).orElse(null);
        double stop = wall == null ? far : Math.max(0, dist(wall.getLocation(), from) - 2);
        int windup = ticks(m.windup());
        face(way);
        sound(from, Sound.ENTITY_RAVAGER_ROAR, 1.8, 0.8);
        var hit = new HashSet<UUID>();
        loop(t -> {
            if (t < windup) {
                b.warnLine(from, way, stop, m.size());
                if (t % 8 == 0) from.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, from.clone().subtract(way.clone().multiply(2)), 8, 0.6, 0.1, 0.6, 0.02);
                return false;
            }
            if (t - windup < 2) b.anim.play("run");
            double gone = Math.min(stop, (t - windup + 2) * 1.05);
            var at = from.clone().add(way.clone().multiply(gone));
            b.entity.teleport(at.clone().setDirection(way));
            if (t % 4 == 0) sound(at, Sound.ENTITY_RAVAGER_STEP, 2, 0.6);
            at.getWorld().spawnParticle(Particle.BLOCK, at, 24, 1.2, 0.2, 1.2, Material.DIRT.createBlockData());
            for (var p : b.targets()) if (low(p) && dist(p.getLocation(), at) <= m.size() + 0.6 && hit.add(p.getUniqueId())) hurt(p, m.damage(), way.clone().multiply(1.2).setY(0.6));
            if (gone < stop) return false;
            b.anim.stop("run");
            if (wall == null) {
                b.shake(at, 20);
                later(6, () -> stampede(m, left - 1));
                return true;
            }
            stones.remove(wall);
            wall.remove();
            at.getWorld().spawnParticle(Particle.BLOCK, at.clone().add(way).add(0, 1, 0), 150, 1.2, 1, 1.2, Material.MOSSY_COBBLESTONE.createBlockData());
            sound(at, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 2, 0.6);
            b.shake(at, 24);
            b.anim.play("dizzy");
            tell(b.josa("이", "가") + " 바위에 부딪혀 정신을 잃었습니다! 지금 몰아치세요!");
            b.open = OPEN;
            later(DIZZY, () -> { b.open = 1; b.recover(1); });
            return true;
        });
    }

    // ── 천년목 도르벨 ──

    /** 뚫린 틈의 절반 각도, 한 번에 가두는 사람 수 */
    private static final double GAP = 0.62;
    private static final int CAGES = 5;

    /** 뿌리 우리: 사람마다 둘레에 뿌리가 솟아 조여든다. 초록 틈으로 빠져나가야 한다. 다른 데로 나가려 하면 찔려 밀려난다 */
    private void cage(Move m) {
        tell(b.josa("이", "가") + " 뿌리 우리를 세웁니다! 초록 틈으로 빠져나오세요!");
        int windup = ticks(m.windup());
        var held = new ArrayList<>(b.targets());
        java.util.Collections.shuffle(held);
        for (var who : held.subList(0, Math.min(CAGES, held.size()))) {
            var c = inside(who.getLocation(), m.size() + 1);
            double gap = rnd().nextDouble(Math.PI * 2);
            var posts = new ArrayList<BlockDisplay>();
            for (int i = 0; i < 18; i++) {
                double a = Math.PI * i / 9;
                if (Math.abs(turn(a - gap)) > GAP) posts.add(stone(c.clone().add(Math.cos(a) * m.size(), -0.2, Math.sin(a) * m.size()), i % 3 == 0 ? Material.CHERRY_LOG : Material.MANGROVE_ROOTS, 0.8f, 2 + i % 3 * 0.6f));
            }
            thorns.addAll(posts);
            sound(c, Sound.BLOCK_ROOTS_BREAK, 2, 0.6);
            var in = new HashSet<UUID>();
            var poked = new HashMap<UUID, Integer>();
            for (var p : b.targets()) if (dist(p.getLocation(), c) < m.size()) in.add(p.getUniqueId());
            loop(t -> {
                for (var p : b.targets()) {
                    if (!in.contains(p.getUniqueId()) || !low(p)) continue;
                    var off = p.getLocation().toVector().subtract(c.toVector());
                    double r = Math.hypot(off.getX(), off.getZ());
                    if (r < m.size() - 0.7) continue;
                    if (Math.abs(turn(Math.atan2(off.getZ(), off.getX()) - gap)) < GAP + 0.1) {
                        if (r > m.size() + 0.3) in.remove(p.getUniqueId());
                    } else if (t - poked.getOrDefault(p.getUniqueId(), -20) >= 14) {
                        poked.put(p.getUniqueId(), t);
                        hurt(p, m.damage() * 0.25, dir(p.getLocation(), c).multiply(0.6).setY(0.15));
                    }
                }
                if (t < windup) {
                    b.warnCircle(c, m.size(), t / (double) windup);
                    for (double a = -GAP; a <= GAP; a += 0.2) for (int h = 0; h < 3; h++) c.getWorld().spawnParticle(Particle.DUST, c.clone().add(Math.cos(gap + a) * m.size(), 0.3 + h * 0.8, Math.sin(gap + a) * m.size()), 1, SAFE);
                    return false;
                }
                for (var p : b.targets()) if (low(p) && dist(p.getLocation(), c) <= m.size()) {
                    hurt(p, m.damage(), new Vector(0, 0.5, 0));
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 2, false, true, true));
                }
                for (var d : posts) { // 안으로 접힌다
                    var to = d.getLocation().add(dir(d.getLocation(), c).multiply(m.size() - 1));
                    to.setYaw(d.getYaw());
                    d.setTeleportDuration(5);
                    d.teleport(to);
                }
                c.getWorld().spawnParticle(Particle.CHERRY_LEAVES, c.clone().add(0, 1.5, 0), 60, 1.5, 1, 1.5);
                sound(c, Sound.ENTITY_EVOKER_FANGS_ATTACK, 1.8, 0.6);
                later(12, () -> { posts.forEach(Entity::remove); thorns.removeAll(posts); });
                return true;
            });
        }
        later(windup, () -> b.recover(18));
    }

    /** 각도를 -π ~ π 로 */
    private static double turn(double a) { return Math.atan2(Math.sin(a), Math.cos(a)); }

    /** 바람이 부는 틱 (gen_altar.py 의 gale: 1.4초부터 5초) */
    private static final int WIND = 100;

    /** 꽃보라: 한쪽으로 부는 바람이 가시덤불로 떠민다. 바람을 거슬러 달려야 한다 */
    private void gale(Move m) {
        tell(b.josa("이", "가") + " 꽃보라를 일으킵니다! 가시덤불 반대쪽으로 달리세요!");
        int windup = ticks(m.windup());
        var way = new Vector(0, 0, 1).rotateAroundY(rnd().nextDouble(Math.PI * 2));
        double from = arena - m.size();
        var brush = new ArrayList<BlockDisplay>();
        for (int i = -5; i <= 5; i++) for (double r : new double[]{from + 1.2, arena - 1}) {
            var d = way.clone().rotateAroundY(i * 0.2 + (r > from + 2 ? 0.1 : 0));
            brush.add(stone(center.clone().add(d.multiply(r)), i % 2 == 0 ? Material.SWEET_BERRY_BUSH : Material.MANGROVE_ROOTS, 1.8f, 1.6f));
        }
        thorns.addAll(brush);
        var w = center.getWorld();
        loop(t -> {
            if (t % 4 == 0) for (double a = -1.15; a <= 1.15; a += 0.06) w.spawnParticle(Particle.DUST, center.clone().add(way.clone().rotateAroundY(a).multiply(from)).add(0, 0.15, 0), 1, Boss.WARN_DUST);
            for (int i = 0; i < (t < windup ? 3 : 10); i++) w.spawnParticle(Particle.CHERRY_LEAVES, spot(0, arena).add(0, 1 + rnd().nextDouble(2), 0), 0, way.getX(), 0, way.getZ(), 1);
            if (t < windup) return false;
            if (t % 20 == 0) sound(center, Sound.ENTITY_BREEZE_WIND_BURST, 1.6, 0.6);
            for (var p : b.targets()) {
                if (!low(p)) continue;
                var off = p.getLocation().toVector().subtract(center.toVector()).setY(0);
                boolean caught = off.length() > from && off.clone().normalize().dot(way) > 0.4;
                if (t % 6 == 0 && off.length() < arena) p.setVelocity(way.clone().multiply(0.34).setY(p.getVelocity().getY()));
                if (caught && t % 10 == 0) {
                    hurt(p, m.damage(), null);
                    b.hint(p, Component.text("가시덤불!", NamedTextColor.RED));
                }
            }
            if (t < windup + WIND) return false;
            brush.forEach(Entity::remove);
            thorns.removeAll(brush);
            b.recover(14);
            return true;
        });
    }

    // ── 흑철 뿔벌레 카르둔 ──

    /** 무는 간격(틱), 다음에 물 쪽을 정하는 때, 턱이 벌어진 각도의 절반, 닿지 않는 턱 안쪽 */
    private static final int BITE = 26, AIM = 8;
    private static final double JAW = 0.75, INNER = 3.6;

    /** 큰턱: 앞을 부채꼴로 문다. 몸에 바짝 붙거나 옆으로 돌면 피한다. 물 때마다 턱 끝에 쇳조각이 박힌다 */
    private void pincer(Move m) {
        int windup = ticks(m.windup());
        var front = new Vector[]{new Vector(0, 0, 1)};
        loop(t -> {
            int k = t < windup ? 0 : (t - windup) / BITE + 1, since = t < windup ? t : (t - windup) % BITE;
            if (t >= windup && since < 2) {
                bite(m, front[0]);
                if (k == m.count()) { b.recover(18); return true; }
            }
            if (since < (t < windup ? 2 : AIM)) return false;
            if (since < (t < windup ? 4 : AIM + 2)) {
                var target = b.victim();
                if (target != null) front[0] = dir(here(), target.getLocation());
                face(front[0]);
                sound(here(), Sound.BLOCK_PISTON_EXTEND, 1.6, 0.5);
            }
            double close = 1 - since / (double) (t < windup ? windup : BITE); // 두 턱이 좁혀 온다
            var c = here();
            for (int s : new int[]{-1, 1}) {
                line(c.clone().add(front[0].clone().rotateAroundY(s * JAW).multiply(INNER)), c.clone().add(front[0].clone().rotateAroundY(s * JAW).multiply(m.size())), Boss.WARN_DUST);
                line(c.clone().add(front[0].clone().rotateAroundY(s * JAW * close).multiply(INNER)), c.clone().add(front[0].clone().rotateAroundY(s * JAW * close).multiply(m.size())), GOLD);
            }
            for (double a = -JAW; a <= JAW; a += 0.08) for (double r : new double[]{INNER, m.size()}) c.getWorld().spawnParticle(Particle.DUST, c.clone().add(front[0].clone().rotateAroundY(a).multiply(r)).add(0, 0.15, 0), 1, Boss.WARN_DUST);
            return false;
        });
    }

    private void bite(Move m, Vector front) {
        var c = here();
        sound(c, Sound.ENTITY_IRON_GOLEM_DAMAGE, 2, 0.5);
        sound(c, Sound.BLOCK_ANVIL_LAND, 1.2, 0.8);
        for (double r = INNER; r < m.size(); r += 1.2) c.getWorld().spawnParticle(Particle.SWEEP_ATTACK, c.clone().add(front.clone().multiply(r)).add(0, 1, 0), 2, 0.5, 0.2, 0.5);
        for (var p : b.targets()) {
            double r = dist(p.getLocation(), c);
            if (low(p) && r > INNER && r <= m.size() && dir(c, p.getLocation()).dot(front) >= Math.cos(JAW)) hurt(p, m.damage(), front.clone().multiply(-0.5).setY(0.4));
        }
        for (int s : new int[]{-1, 1}) shard(c.clone().add(front.clone().rotateAroundY(s * JAW * 0.8).multiply(m.size())));
    }

    private void shard(Location at) { keep(stone(inside(at, 1), Material.RAW_IRON_BLOCK, 0.8f, 2.4f)); }

    /** 되부르기: 박힌 쇳조각이 모두 몸으로 날아온다. 쇳조각과 보스 사이에 서 있으면 맞는다 */
    private void recall(Move m) {
        while (stones.size() < m.count()) shard(spot(arena * 0.6, arena - 1));
        tell(b.josa("이", "가") + " 쇳조각을 되부릅니다! 붉은 선에서 비키세요!");
        int windup = ticks(m.windup()), fly = 8;
        var c = here();
        var all = List.copyOf(stones);
        var from = all.stream().map(BlockDisplay::getLocation).toList();
        sound(c, Sound.BLOCK_BEACON_ACTIVATE, 2, 0.5);
        var hit = new HashSet<UUID>();
        loop(t -> {
            if (t < windup) {
                if (t % 4 == 0) for (var f : from) b.warnLine(flat(f), dir(f, c), dist(f, c), m.size());
                for (var f : from) f.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, f.clone().add(0, 1.6, 0), 2, 0.3, 0.6, 0.3, 0.02);
                return false;
            }
            if (t - windup < 2) sound(c, Sound.ITEM_TRIDENT_RETURN, 2, 0.5);
            double k = Math.min(1, (t - windup + 2) / (double) fly);
            for (int i = 0; i < all.size(); i++) {
                var f = from.get(i);
                var d = dir(f, c);
                double length = dist(f, c), gone = length * k;
                var at = f.clone().add(d.clone().multiply(gone)).add(0, 0.6, 0);
                all.get(i).teleport(at);
                for (var p : b.targets()) {
                    var off = p.getLocation().toVector().subtract(f.toVector());
                    double along = off.dot(d);
                    if (!low(p) || along < gone - length * 2 / fly - 0.5 || along > gone + 0.5 || Math.abs(off.getX() * d.getZ() - off.getZ() * d.getX()) > m.size() || !hit.add(p.getUniqueId())) continue;
                    hurt(p, m.damage(), d.clone().multiply(0.8).setY(0.4));
                }
            }
            if (k < 1) return false;
            all.forEach(Entity::remove);
            stones.removeAll(all);
            c.getWorld().spawnParticle(Particle.CRIT, c.clone().add(0, 1.5, 0), 80, 1.5, 1, 1.5, 0.4);
            sound(c, Sound.BLOCK_ANVIL_LAND, 1.6, 0.5);
            b.recover(24);
            return true;
        });
    }
}
