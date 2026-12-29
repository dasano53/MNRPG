package kr.jhrpg.plugin;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import kr.jhrpg.plugin.DungeonConfig.MobDef;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

import static kr.jhrpg.plugin.RpgConfig.ph;

/**
 * 보스 하나의 두뇌: 체력바, 패턴(설정의 patterns 순서. 보스마다 다른 전용 공격은 BossMoves), 50% 부하 소환, 2단계 변신, 25% 광폭화 (심연에서는 더 일찍).
 * 패턴은 바닥에 붉은 예고를 먼저 그리고 windup 뒤에 판정한다 — 피할 수 있어야 한다.
 */
final class Boss {
    private static final long TICK = 5; // 두뇌 주기 (틱)
    static final int WARN = 0xff4a2a;
    static final Particle.DustOptions WARN_DUST = new Particle.DustOptions(Color.fromRGB(255, 70, 40), 1.6f);

    private final JhRpgPlugin plugin;
    final Arena run;
    final LivingEntity entity;
    final MobDef def;
    private final BossMoves moves;
    FxModels.Animator anim; // 2단계에서 갈아입는다
    private final BossBar bar;
    private final ScheduledTask brain;
    private double sinceLast;
    boolean busy, phase2;
    /** 지금 돌고 있는 예약이 어느 공격의 것인지. 예약을 거는 쪽(loop, later)이 이어 준다. 공격이 아니면 null */
    DungeonConfig.Pattern cause;
    private boolean summoned, enraged, asked;
    private int step; // 다음에 쓸 패턴 순번
    private double toughness;
    /** 모델에 입힌 색. 0 이면 그대로 */
    private int shade;
    /** 받는 피해 배율. 정신을 잃은 동안 커진다 (BossMoves) */
    double open = 1;
    /** 지금 살아 있는 보스. 던전과 들판이 함께 쓴다 */
    private static final Map<UUID, Boss> LIVE = new HashMap<>();

    /** 이 엔티티가 보스면 그 두뇌, 아니면 null */
    static Boss of(Entity e) { return LIVE.get(e.getUniqueId()); }

    /** 체력 상한을 넘는 보스가 피해를 나눠 받는 정도. 다른 대상은 1 */
    static double toughness(Entity e) {
        var b = of(e);
        return b == null ? 1 : b.toughness;
    }

    Boss(JhRpgPlugin plugin, Arena run, LivingEntity entity, MobDef def) {
        this.plugin = plugin;
        this.run = run;
        this.entity = entity;
        this.def = def;
        this.anim = plugin.fxModels().attach(entity, def.model());
        this.moves = new BossMoves(this, plugin, run.center(), run.radius());
        LIVE.put(entity.getUniqueId(), this);
        crowd(run.online().size());
        this.bar = BossBar.bossBar(Component.text(def.name(), NamedTextColor.RED, TextDecoration.BOLD), 1f,
                BossBar.Color.RED, BossBar.Overlay.NOTCHED_10);
        this.brain = entity.getScheduler().runAtFixedRate(plugin, t -> think(), null, ENTER + 20L, TICK);
        enter();
    }

    /** 온몸을 한 가지 색으로 물들인다. 모습이 바뀌어도 이어진다 */
    void shade(int color) {
        shade = color;
        anim.tint(color);
    }

    /** 모델의 entrance 동작(gen_ember_lord.py 의 entrance): 땅에 닿거나 솟는 틱, 울부짖는 틱, 전체 길이 */
    private static final int ENTER_HIT = 18, ENTER_ROAR = 38, ENTER = 64;

    /** 등장: 땅을 뚫고 솟거나 하늘에서 떨어져 울부짖는다. 그동안은 서로 다치지 않는다 */
    private void enter() {
        busy = true;
        entity.setInvulnerable(true);
        freeze(true);
        anim.play("entrance");
        var w = entity.getWorld();
        var c = ground(entity.getLocation());
        int[] t = {0};
        loop(task -> {
            if (t[0] < ENTER_HIT) {
                w.spawnParticle(Particle.BLOCK, c, 30, 1.6, 0.2, 1.6, c.clone().subtract(0, 1, 0).getBlock().getBlockData());
                if (t[0] % 6 == 0) w.playSound(c, Sound.BLOCK_DEEPSLATE_BREAK, 2f, 0.5f);
            } else if (t[0] == ENTER_HIT) {
                plugin.fxModels().play(fx("core"), c, 1.2f);
                w.spawnParticle(Particle.EXPLOSION, c, 6, 2, 0.5, 2);
                ember(c.clone().add(0, 1, 0), 80, 2.5);
                w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.5f);
                shake(c, 40);
                for (var p : targets()) { // 피해 없이 밀어내기만
                    var away = p.getLocation().toVector().subtract(c.toVector()).setY(0);
                    if (away.length() < 7 && away.lengthSquared() > 1e-4) p.setVelocity(away.normalize().multiply(1.1).setY(0.4));
                }
            } else if (t[0] == ENTER_ROAR) {
                w.playSound(c, Sound.ENTITY_WARDEN_ROAR, 2f, 0.7f);
                shake(c, 40);
                for (var p : targets()) p.showTitle(Title.title(Component.text(def.name(), NamedTextColor.GOLD, TextDecoration.BOLD), Component.text(run.name(), NamedTextColor.GRAY),
                        Title.Times.times(Duration.ofMillis(150), Duration.ofMillis(1500), Duration.ofMillis(400))));
            }
            if (t[0] >= ENTER_ROAR && t[0] < ENTER_ROAR + 12) for (double r = 1 + (t[0] - ENTER_ROAR) * 0.9, a = 0; a < Math.PI * 2; a += 0.35)
                w.spawnParticle(Particle.CLOUD, c.getX() + Math.cos(a) * r, c.getY() + 0.4, c.getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0);
            if ((t[0] += 2) < ENTER) return;
            task.cancel();
            entity.setInvulnerable(false);
            began = System.currentTimeMillis();
            recover(1);
        });
    }

    // ── 기여도 ──

    private long began = System.currentTimeMillis(), ended;
    private final Map<UUID, Double> dealt = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();

    /** p 가 보스 체력을 amount 만큼 깎았다 (사람에게 보이는 크기) */
    void hurtBy(Player p, double amount) {
        dealt.merge(p.getUniqueId(), amount, Double::sum);
        names.put(p.getUniqueId(), p.getName());
    }

    /** 사람마다 깎은 체력의 비율 (모두 더하면 1). 많이 깎은 사람부터 */
    Map<UUID, Double> shares() {
        double all = dealt.values().stream().mapToDouble(Double::doubleValue).sum();
        var out = new java.util.LinkedHashMap<UUID, Double>();
        dealt.entrySet().stream().sorted(Map.Entry.<UUID, Double>comparingByValue().reversed()).forEach(e -> out.put(e.getKey(), e.getValue() / all));
        return out;
    }

    String nameOf(UUID id) { return names.get(id); }

    /** 싸우던 사람이 모두 떠났다: 처음 상태로 돌아간다 */
    void rest() {
        entity.setHealth(entity.getAttribute(Attribute.MAX_HEALTH).getValue());
        entity.setGlowing(false);
        bar.color(BossBar.Color.RED);
        enraged = summoned = false;
        dealt.clear();
        toughness = 0; // 몰려왔던 사람 수만큼 튼튼해진 것도 되돌린다
        crowd(0);
        began = System.currentTimeMillis();
    }

    /** 싸우기 시작해 쓰러질 때까지 걸린 초 */
    int seconds() { return (int) Math.max(1, (ended - began) / 1000); }

    /** 격파한 뒤 모두에게: 걸린 시간과 누가 얼마나 깎았는지. 중간에 쓰러져 나간 사람도 적힌다 */
    void report(Collection<Player> to) {
        double all = dealt.values().stream().mapToDouble(Double::doubleValue).sum();
        if (all <= 0) return;
        int sec = seconds();
        var order = dealt.entrySet().stream().sorted(Map.Entry.<UUID, Double>comparingByValue().reversed()).toList();
        for (var p : to) {
            p.sendMessage(Component.empty());
            p.sendMessage(Component.text("  " + def.name() + " 격파", NamedTextColor.GOLD, TextDecoration.BOLD)
                    .append(Component.text("   " + Records.time(sec), NamedTextColor.GRAY).decoration(TextDecoration.BOLD, false)));
            for (int i = 0; i < order.size(); i++) {
                var id = order.get(i).getKey();
                boolean me = id.equals(p.getUniqueId());
                if (i >= 10 && !me) continue; // 토벌에 사람이 많아도 열 줄까지, 그 아래면 자기 줄만 덧붙인다
                double share = order.get(i).getValue() / all;
                int full = (int) Math.round(share * 20);
                p.sendMessage(Component.text("  " + (i + 1) + ". ", i == 0 ? NamedTextColor.YELLOW : NamedTextColor.GRAY)
                        .append(Component.text(names.get(id), me ? NamedTextColor.GREEN : NamedTextColor.WHITE))
                        .append(Component.text("  " + "|".repeat(full), i == 0 ? NamedTextColor.GOLD : NamedTextColor.RED))
                        .append(Component.text("|".repeat(20 - full), NamedTextColor.DARK_GRAY))
                        .append(Component.text(String.format("  %.1f%%", share * 100), NamedTextColor.YELLOW))
                        .append(Component.text(String.format("  피해 %,.0f · 초당 %,.0f", order.get(i).getValue(), order.get(i).getValue() / sec), NamedTextColor.GRAY)));
            }
            p.sendMessage(Component.empty());
            double mine = dealt.getOrDefault(p.getUniqueId(), 0.0) / all;
            p.showTitle(Title.title(Component.text("격파!", NamedTextColor.GOLD, TextDecoration.BOLD), Component.text(String.format("내 기여도 %.1f%%", mine * 100), NamedTextColor.YELLOW),
                    Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(2500), Duration.ofMillis(500))));
        }
    }

    /** 모델의 death 동작 길이 */
    private static final int DEATH_TICKS = 40;

    boolean is(Entity e) {
        return e.getUniqueId().equals(entity.getUniqueId());
    }

    /** 받는 피해를 이만큼으로 나눈다: 체력 상한을 넘는 몫 × 함께 싸우는 사람 몫 */
    double toughness() {
        return toughness;
    }

    /** 지금 n 명이 싸운다. 한 번 늘어난 체력은 사람이 나가도 줄지 않는다 (남은 비율은 그대로) */
    void crowd(int n) {
        toughness = Math.max(toughness, Math.max(1, def.hp() / Mobs.MAX_HP) * (1 + def.boss().hpPerPlayer() * Math.max(0, n - 1)));
    }

    void showBar(Player p) {
        p.showBossBar(bar);
    }

    void hideBar(Player p) {
        p.hideBossBar(bar);
    }

    void onDeath() {
        ended = System.currentTimeMillis();
        LIVE.remove(entity.getUniqueId());
        if (brain != null) brain.cancel();
        moves.close();
        bar.progress(0f);
        anim.play("death");
        // 엔티티가 사라져도 모델은 남으므로 쓰러지는 동작(2초)이 끝나면 직접 치운다
        plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, t -> anim.close(), DEATH_TICKS);
        for (var p : run.online()) hideBar(p);
    }

    void remove() {
        LIVE.remove(entity.getUniqueId());
        if (brain != null) brain.cancel();
        for (var p : run.online()) hideBar(p);
        moves.close();
        if (entity.isValid()) {
            anim.close();
            entity.remove();
        }
    }

    double hpRatio() {
        var max = entity.getAttribute(Attribute.MAX_HEALTH);
        return entity.getHealth() / (max == null ? def.hp() : max.getValue());
    }

    /** 체력이 이만큼 남으면 옛이야기를 묻는다 */
    static final double ASK_AT = 0.35;

    private void think() {
        if (!entity.isValid() || entity.isDead()) return;
        double hp = hpRatio();
        bar.progress((float) Math.max(0, Math.min(1, hp)));
        var b = def.boss();

        if (!summoned && hp <= 0.5 && b.summonMob() != null && b.summonCount() > 0) {
            summoned = true;
            summon();
        }
        if (!enraged && hp <= b.enrageAt()) {
            enraged = true;
            bar.color(BossBar.Color.PURPLE);
            entity.setGlowing(true);
            run.notice(plugin.config().message("dungeon-enrage", ph("boss", def.name())), 3);
            entity.getWorld().playSound(entity.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 1.5f, 0.6f);
        }
        if (entity instanceof Mob mob && (mob.getTarget() == null || !(mob.getTarget() instanceof Player))) {
            mob.setTarget(run.nearest(entity.getLocation()));
        }
        if (busy) return;
        if (!phase2 && b.phase2() != null && hp <= b.phase2().at()) {
            transform();
            return;
        }
        if (!asked && run.tale() != null && hp <= ASK_AT) {
            asked = true;
            moves.riddle(run.tale());
            return;
        }
        sinceLast += TICK / 20.0;
        if (sinceLast < b.intervalSec() * (enraged ? 0.5 : 1)) return;
        sinceLast = 0;
        var target = victim();
        if (target == null) return;
        var pattern = nextPattern();
        during(pattern, () -> attack(pattern, target));
    }

    /** r 이 도는 동안의 피해와 거기서 건 예약은 모두 이 공격의 것이다 */
    void during(DungeonConfig.Pattern pattern, Runnable r) {
        var before = cause;
        cause = pattern;
        try {
            r.run();
        } finally {
            cause = before;
        }
    }

    private void attack(DungeonConfig.Pattern pattern, Player target) {
        var b = def.boss();
        if (pattern.custom()) {
            moves.start(pattern, b.moves().get(pattern), target);
            return;
        }
        switch (pattern) {
            case SLAM -> slam();
            case CHARGE -> charge(target);
            case METEOR -> meteor();
            case FISSURE -> fissure(target);
            case RING -> ring();
            case SWORDS -> swords();
            case GAZE -> gaze();
            case BREATH -> breath(target);
            case SHARE -> share(target);
            default -> throw new IllegalStateException("BossMoves 의 공격: " + pattern);
        }
    }

    /** 적힌 순서대로. 혼자 싸울 때 여럿이 하는 공격은 건너뛴다 */
    private DungeonConfig.Pattern nextPattern() {
        var all = def.boss().patterns();
        for (int i = 1; i < all.size() && all.get(step % all.size()).group() && targets().size() < 2; i++) step++;
        return all.get(step++ % all.size());
    }

    /** 보스 이름 끝 글자에 받침이 있으면 with, 없으면 without */
    String josa(String with, String without) {
        char last = def.name().charAt(def.name().length() - 1);
        return last >= '가' && last <= '힣' && (last - '가') % 28 == 0 ? without : with;
    }

    /** 패턴이 노릴 사람. 토벌에서는 가까운 사람만 계속 노리지 않게 아무나 고른다 */
    Player victim() {
        var all = targets();
        if (!run.raid() || all.isEmpty()) return run.nearest(entity.getLocation());
        return all.get(ThreadLocalRandom.current().nextInt(all.size()));
    }

    /** 이 보스 색의 이펙트 모델 이름 */
    String fx(String name) {
        return "jhfx_" + def.boss().fx() + "_" + name;
    }

    private boolean fire() {
        return def.boss().fx().equals("ember") || def.boss().fx().equals("dragon");
    }

    private boolean moon() {
        return def.boss().fx().equals("moon");
    }

    private boolean tide() {
        return def.boss().fx().equals("tide");
    }

    private boolean sun() {
        return def.boss().fx().equals("sun");
    }

    private boolean frost() {
        return def.boss().fx().equals("frost");
    }

    /** 맞은 뒤끝: 불 보스는 불을 붙이고, 나머지는 발을 묶는다 */
    void afflict(Player p, int ticks) {
        if (fire() || sun()) p.setFireTicks(Math.max(p.getFireTicks(), ticks));
        else p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, 1, false, true, true));
    }

    /** 공격하는 동안 제자리에 세운다. setAware 만 끄면 걷던 힘이 남아 미끄러지므로 AI 를 통째로 끈다 */
    void freeze(boolean frozen) {
        if (frozen && !entity.isOnGround()) entity.teleport(ground(entity.getLocation())); // AI 가 꺼지면 떨어지지 않는다
        entity.setAI(!frozen);
    }

    /** 2틱마다 부른다. 쓰러지면 멈춘다 (쓰러지는 동작 동안에도 엔티티는 남아 있다) */
    private void loop(Consumer<ScheduledTask> step) {
        var mine = cause;
        entity.getScheduler().runAtFixedRate(plugin, task -> {
            if (entity.isDead()) task.cancel();
            else during(mine, () -> step.accept(task));
        }, null, 1L, 2L);
    }

    /** 대지 강타: 보스 주변 원을 예고 → 원 안의 플레이어에게 피해 + 띄우기 */
    private void slam() {
        var b = def.boss();
        busy = true;
        freeze(true);
        anim.play("slam");
        entity.getWorld().playSound(entity.getLocation(), Sound.ENTITY_IRON_GOLEM_ATTACK, 1.5f, 0.5f);
        int windup = (int) Math.round(b.slamWindup() * 20);
        danger(entity.getLocation(), b.slamRadius(), windup);
        int[] t = {0};
        loop(task -> {
            var c = entity.getLocation();
            if (t[0] < windup) {
                warnCircle(c, b.slamRadius(), t[0] / (double) windup);
                t[0] += 2;
                return;
            }
            task.cancel();
            plugin.fxModels().play(RpgConfig.SkillType.SLAM, c, RpgConfig.Grade.EPIC, WARN);
            c.getWorld().spawnParticle(Particle.EXPLOSION, c.clone().add(0, 0.5, 0), 4, 1.5, 0.2, 1.5);
            c.getWorld().playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 0.6f);
            for (var p : targets()) {
                if (!p.getWorld().equals(c.getWorld()) || p.getLocation().distance(c) > b.slamRadius()) continue;
                p.damage(b.slamDamage(), entity);
                var away = p.getLocation().toVector().subtract(c.toVector()).setY(0);
                if (away.lengthSquared() < 1e-4) away = new Vector(0, 0, 1);
                p.setVelocity(away.normalize().multiply(0.8).setY(0.7));
            }
            recover(10);
        });
    }

    /** 돌진: 대상 쪽으로 붉은 길을 예고 → 그 길을 따라 돌진하며 부딪힌 플레이어에게 피해 */
    private void charge(Player target) {
        var b = def.boss();
        busy = true;
        freeze(true);
        anim.play("charge");
        var start = entity.getLocation();
        var dir = target.getLocation().toVector().subtract(start.toVector()).setY(0);
        if (dir.lengthSquared() < 1e-4) dir = start.getDirection().setY(0);
        dir.normalize();
        var face = start.clone().setDirection(dir);
        entity.teleport(face);
        var path = dir.clone();
        int windup = (int) Math.round(b.chargeWindup() * 20);
        entity.getWorld().playSound(start, Sound.ENTITY_RAVAGER_STEP, 1.5f, 0.6f);
        int[] t = {0};
        var hit = new HashSet<UUID>();
        loop(task -> {
            if (t[0] < windup) {
                warnLine(start, path, b.chargeDistance(), 1);
                t[0] += 2;
                return;
            }
            int moving = t[0] - windup;
            if (moving == 0) {
                entity.setAI(true); // AI 가 꺼져 있으면 속도가 먹지 않는다
                if (entity instanceof Mob mob) mob.setAware(false);
                entity.getWorld().playSound(entity.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 1.2f, 1f);
            }
            entity.setVelocity(path.clone().multiply(1.1).setY(-0.1));
            entity.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, entity.getLocation().add(0, 0.3, 0), 2, 0.3, 0.1, 0.3, 0.01);
            for (var p : targets()) {
                if (hit.contains(p.getUniqueId()) || !p.getWorld().equals(entity.getWorld())) continue;
                if (p.getLocation().distance(entity.getLocation()) < 2.0) {
                    hit.add(p.getUniqueId());
                    p.damage(b.chargeDamage(), entity);
                    p.setVelocity(path.clone().multiply(1.2).setY(0.5));
                }
            }
            t[0] += 2;
            boolean far = entity.getLocation().distance(start) >= b.chargeDistance();
            if (far || moving > 30) {
                task.cancel();
                entity.setVelocity(new Vector());
                recover(14);
            }
        });
    }

    /** 얼음 낙하. 보스는 그동안 계속 움직인다 */
    private void meteor() {
        var b = def.boss();
        anim.play("meteor");
        rain(b.meteorCount(), b.meteorRadius(), b.meteorWindup(), b.meteorDamage(), SWORD_HIT, 6,
                s -> plugin.fxModels().play(fx("icicle"), s, (float) (b.meteorRadius() / 2.4)),
                s -> {
                    var w = s.getWorld();
                    w.spawnParticle(Particle.EXPLOSION, s.clone().add(0, 0.5, 0), 1);
                    w.spawnParticle(Particle.SNOWFLAKE, s.clone().add(0, 1, 0), 40, b.meteorRadius() / 2, 0.8, b.meteorRadius() / 2, 0.05);
                    w.playSound(s, Sound.BLOCK_GLASS_BREAK, 1.2f, 0.6f);
                },
                p -> p.setFreezeTicks(Math.max(p.getFreezeTicks(), 100))); // 서리: 잠깐 얼어붙는 화면
    }

    /** jhfx_ember_sword 모델에서 검이 땅에 꽂히는 틱 (gen_ember_lord.py 의 SWORD_LAND) */
    static final int SWORD_HIT = 10;

    /** 검의 비: 플레이어 발밑으로 거대한 검이 떨어진다. 2단계에서는 세 자루 더 */
    private void swords() {
        var s = def.boss().swords();
        freeze(true);
        anim.play("swords");
        rain(Math.max(s.count(), run.online().size() + 2) + (phase2 ? 3 : 0), s.radius(), s.windup(), s.damage(), SWORD_HIT, 16,
                at -> plugin.fxModels().play(fx("sword"), at, (float) (s.radius() / 2.4)),
                at -> {
                    ember(at.clone().add(0, 0.5, 0), 25, s.radius() / 2);
                    at.getWorld().playSound(at, Sound.BLOCK_ANVIL_LAND, 1f, 0.5f);
                    at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.1f);
                },
                p -> afflict(p, 40));
    }

    /**
     * 플레이어 발밑마다(남는 수는 무작위 자리) 원을 예고 → windup 뒤 그 원 안에 피해.
     * drop 은 떨어지는 그림이 땅에 닿는 순간이 피해와 겹치도록 lead 틱 먼저 부른다.
     */
    private void rain(int count, double radius, double windupSec, double damage, int lead, long rest,
                      Consumer<Location> drop, Consumer<Location> impact, Consumer<Player> onHit) {
        busy = true;
        var rnd = ThreadLocalRandom.current();
        var spots = new ArrayList<Location>();
        for (var p : targets()) {
            if (spots.size() < count && p.getWorld().equals(entity.getWorld()) && !p.isDead()) spots.add(ground(p.getLocation()));
        }
        var c = entity.getLocation();
        while (spots.size() < count) {
            double a = rnd.nextDouble(Math.PI * 2), d = 3 + rnd.nextDouble(8);
            spots.add(moves.inside(c.clone().add(Math.cos(a) * d, 0, Math.sin(a) * d), 1));
        }
        c.getWorld().playSound(c, Sound.ENTITY_EVOKER_PREPARE_ATTACK, 1.5f, 0.7f);
        int windup = (int) Math.round(windupSec * 20);
        for (var s : spots) danger(s, radius, windup);
        int[] t = {0};
        loop(task -> {
            if (t[0] <= windup - lead && t[0] + 2 > windup - lead) spots.forEach(drop);
            if (t[0] < windup) {
                for (var s : spots) warnCircle(s, radius, t[0] / (double) windup);
                t[0] += 2;
                return;
            }
            task.cancel();
            var hit = new HashSet<UUID>();
            for (var s : spots) {
                impact.accept(s);
                for (var p : targets()) {
                    if (p.getLocation().distance(s) > radius || !hit.add(p.getUniqueId())) continue;
                    p.damage(damage, entity);
                    onHit.accept(p);
                }
            }
            recover(rest);
        });
    }

    /** jhfx_ember_fissure 모델: 길이 14칸, 균열이 한 틱에 나아가는 칸 (gen_ember_lord.py 의 blocks, step) */
    static final double FISSURE_LENGTH = 14, FISSURE_PER_TICK = 0.05 / 0.035;

    /** 균열 참격: 대상 쪽 길을 예고 → 내려치면 균열이 앞으로 달려 나간다. 2단계에서는 세 갈래 */
    private void fissure(Player target) {
        var f = def.boss().fissure();
        busy = true;
        freeze(true);
        var start = entity.getLocation();
        var dir = target.getLocation().toVector().subtract(start.toVector()).setY(0);
        if (dir.lengthSquared() < 1e-4) dir = start.getDirection().setY(0);
        dir.normalize();
        start.setDirection(dir);
        entity.teleport(start);
        anim.play("fissure");
        start.getWorld().playSound(start, Sound.ENTITY_WARDEN_SONIC_CHARGE, 1.2f, 0.7f);
        var dirs = new ArrayList<Vector>();
        for (double deg : phase2 ? new double[]{-30, 0, 30} : new double[]{0}) dirs.add(dir.clone().rotateAroundY(Math.toRadians(deg)));
        int windup = (int) Math.round(f.windup() * 20);
        int[] t = {0};
        double speed = FISSURE_PER_TICK * f.length() / FISSURE_LENGTH;
        var hit = new HashSet<UUID>();
        loop(task -> {
            if (t[0] < windup) {
                for (var d : dirs) warnLine(start, d, f.length(), f.width());
                t[0] += 2;
                return;
            }
            if (t[0] - windup < 2) {
                for (var d : dirs) plugin.fxModels().play(fx("fissure"), start.clone().setDirection(d), (float) (f.length() / FISSURE_LENGTH));
                start.getWorld().playSound(start, Sound.ENTITY_GENERIC_EXPLODE, 1.3f, 0.6f);
                start.getWorld().playSound(start, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1.5f, 0.6f);
            }
            double back = (t[0] - windup) * speed - 0.5, front = (t[0] - windup + 2) * speed;
            for (var p : targets()) {
                var off = p.getLocation().toVector().subtract(start.toVector());
                if (hit.contains(p.getUniqueId()) || Math.abs(off.getY()) > 3) continue;
                for (var d : dirs) {
                    double along = off.dot(d), aside = Math.abs(off.getX() * d.getZ() - off.getZ() * d.getX());
                    if (along < back || along > Math.min(front, f.length()) || aside > f.width()) continue;
                    hit.add(p.getUniqueId());
                    p.damage(f.damage(), entity);
                    p.setVelocity(new Vector(0, 0.75, 0));
                    afflict(p, 40);
                    break;
                }
            }
            for (var d : dirs) ember(start.clone().add(d.clone().multiply(Math.min(front, f.length()))).add(0, 0.5, 0), 6, 0.6);
            t[0] += 2;
            if (front >= f.length()) {
                task.cancel();
                recover(14);
            }
        });
    }

    /** jhfx_ember_ring / core 모델의 바깥 반지름(칸). core 는 고리의 안쪽 절반 */
    private static final double RING_RADIUS = 9;
    /** 2단계: 고리가 터진 뒤 안쪽이 터지기까지 */
    private static final int CORE_DELAY = 26;

    /** 불의 고리: 바깥 고리가 터지므로 보스 곁으로 파고들어야 한다. 2단계에서는 이어서 안쪽도 터진다 */
    private void ring() {
        var r = def.boss().ring();
        busy = true;
        freeze(true);
        anim.play("ring");
        var c = ground(entity.getLocation());
        c.setPitch(0);
        double inner = r.radius() / 2;
        float scale = (float) (r.radius() / RING_RADIUS);
        c.getWorld().playSound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1.5f, 0.5f);
        int windup = (int) Math.round(r.windup() * 20);
        int[] t = {0};
        loop(task -> {
            if (t[0] < windup) {
                double progress = t[0] / (double) windup;
                circle(c, inner);
                circle(c, r.radius());
                circle(c, inner + inner * progress);
                t[0] += 2;
                return;
            }
            if (t[0] - windup < 2) blast(c, fx("ring"), scale, inner, r.radius(), r.damage());
            if (phase2 && t[0] - windup < CORE_DELAY) {
                warnCircle(c, inner, (t[0] - windup) / (double) CORE_DELAY);
                t[0] += 2;
                return;
            }
            task.cancel();
            if (phase2) blast(c, fx("core"), scale, 0, inner, r.damage());
            recover(16);
        });
    }

    /** 반지름 from~to 고리 안의 플레이어에게 피해 + 위로 띄우기 */
    private void blast(Location c, String model, float scale, double from, double to, double damage) {
        plugin.fxModels().play(model, c, scale);
        c.getWorld().playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.4f, 0.7f);
        c.getWorld().playSound(c, Sound.ITEM_FIRECHARGE_USE, 1.4f, 0.6f);
        for (var p : targets()) {
            var off = p.getLocation().toVector().subtract(c.toVector());
            double d = Math.hypot(off.getX(), off.getZ());
            if (d < from || d > to || Math.abs(off.getY()) > 3) continue;
            p.damage(damage, entity);
            p.setVelocity(new Vector(0, 0.8, 0));
            afflict(p, 60);
        }
    }

    /** 시선이 보스 쪽에서 이 각도 안이면 마주 본 것 (코사인 60도) */
    private static final double FACING = 0.5;

    /** 눈 at 에서 look 쪽을 볼 때 target 을 마주 보는가. 높낮이는 따지지 않아 땅이나 하늘을 봐도 피할 수 없다 */
    static boolean faces(Location eye, Location target) {
        var to = target.toVector().subtract(eye.toVector()).setY(0);
        if (to.lengthSquared() < 1e-4) return true;
        double yaw = Math.toRadians(eye.getYaw());
        return to.normalize().dot(new Vector(-Math.sin(yaw), 0, Math.cos(yaw))) > FACING;
    }

    /** 해의 눈: 예고 뒤 번쩍이는 순간 보스를 보고 있으면 맞는다. 등을 돌리면 피한다 */
    private void gaze() {
        var g = def.boss().gaze();
        busy = true;
        freeze(true);
        anim.play("gaze");
        var w = entity.getWorld();
        w.playSound(entity.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 2f, 0.6f);
        run.notice(Component.text(def.name(), NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text("의 눈이 빛납니다! 등을 돌리세요!", NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false)), 3);
        int windup = (int) Math.round(g.windup() * 20);
        int[] t = {0};
        loop(task -> {
            var eye = entity.getLocation().add(0, entity.getHeight() * 0.8, 0);
            if (t[0] < windup) {
                double near = t[0] / (double) windup, r = 5 * (1 - near) + 0.5;
                for (int i = 0; i < 16; i++) { // 빛이 눈으로 모여든다
                    double a = Math.PI * i / 8 + near * 6;
                    w.spawnParticle(Particle.DUST, eye.clone().add(Math.cos(a) * r, Math.sin(a * 2) * r * 0.3, Math.sin(a) * r), 1, new Particle.DustOptions(Color.fromRGB(255, 200, 70), 1.8f));
                }
                for (var p : targets()) {
                    boolean seen = faces(p.getEyeLocation(), entity.getLocation());
                    hint(p, seen ? Component.text("◉ 보스를 보고 있습니다", NamedTextColor.RED) : Component.text("◎ 눈을 피했습니다", NamedTextColor.GREEN));
                    if (t[0] % 8 == 0) p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BELL, 0.7f, (float) (0.8 + near));
                }
                t[0] += 2;
                return;
            }
            task.cancel();
            w.spawnParticle(Particle.END_ROD, eye, 120, 0.4, 0.4, 0.4, 0.5);
            w.playSound(eye, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 2f, 0.8f);
            for (var p : targets()) {
                if (!faces(p.getEyeLocation(), entity.getLocation())) continue;
                p.damage(g.damage(), entity);
                p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 50, 0, false, false, true));
                afflict(p, 60);
            }
            recover(14);
        });
    }

    /** 불숨이 쓸고 가는 시간(틱)과 좌우 각도, jhfx_dragon_breath 모델의 길이 (gen_volcano.py 의 SWEEP, FAN) */
    static final int SWEEP = 30, FAN = 55;
    private static final double BREATH_LENGTH = 16;
    /** 불기둥 가운데에서 이 각도까지 맞는다 */
    private static final double BREATH_HALF = 13;

    /** 쓸기 시작하고 t 틱 뒤 불숨의 방향 (정면에서 왼쪽으로 + 몇 도) */
    static double breathAngle(int t) {
        return FAN - 2.0 * FAN * t / SWEEP;
    }

    /** 불숨: 부채꼴을 예고 → 왼쪽에서 오른쪽으로 쓸어 낸다. 늦게 닿는 쪽에서 이미 지나간 쪽이나 옆구리로 피한다 */
    private void breath(Player target) {
        var b = def.boss().breath();
        busy = true;
        freeze(true);
        var start = ground(entity.getLocation());
        var dir = target.getLocation().toVector().subtract(start.toVector()).setY(0);
        if (dir.lengthSquared() < 1e-4) dir = start.getDirection().setY(0);
        dir.normalize();
        start.setDirection(dir);
        entity.teleport(start);
        anim.play("breath");
        var front = dir;
        var w = start.getWorld();
        w.playSound(start, Sound.ENTITY_ENDER_DRAGON_GROWL, 1.6f, 0.7f);
        int windup = (int) Math.round(b.windup() * 20);
        int[] t = {0};
        var hit = new HashSet<UUID>();
        loop(task -> {
            if (t[0] < windup) {
                for (int deg = -FAN; deg <= FAN; deg += 5) {
                    var d = front.clone().rotateAroundY(Math.toRadians(deg));
                    boolean edge = Math.abs(deg) == FAN;
                    for (double r = edge ? 1 : b.length(); r <= b.length(); r += 0.7) w.spawnParticle(Particle.DUST, start.clone().add(d.clone().multiply(r)).add(0, 0.15, 0), 1, WARN_DUST);
                }
                var first = front.clone().rotateAroundY(Math.toRadians(FAN)); // 불이 시작되는 쪽
                w.spawnParticle(Particle.FLAME, start.clone().add(first.multiply(1 + b.length() * t[0] / windup)).add(0, 0.4, 0), 6, 0.3, 0.2, 0.3, 0.01);
                t[0] += 2;
                return;
            }
            int s = t[0] - windup;
            if (s < 2) plugin.fxModels().play(fx("breath"), start, (float) (b.length() / BREATH_LENGTH));
            if (s % 6 == 0) w.playSound(start, Sound.ENTITY_BLAZE_SHOOT, 1.4f, 0.6f);
            for (var p : targets()) {
                var off = p.getLocation().toVector().subtract(start.toVector());
                if (hit.contains(p.getUniqueId()) || Math.abs(off.getY()) > 3) continue;
                off.setY(0);
                if (off.length() > b.length() || off.length() < 1) continue;
                double side = Math.toDegrees(Math.atan2(off.getX() * front.getZ() - off.getZ() * front.getX(), off.dot(front)));
                if (Math.abs(side - breathAngle(s)) > BREATH_HALF) continue;
                hit.add(p.getUniqueId());
                p.damage(b.damage(), entity);
                afflict(p, 80);
            }
            t[0] += 2;
            if (s >= SWEEP) {
                task.cancel();
                recover(16);
            }
        });
    }

    /** 낙인을 나눠 맞을 사람 수. 함께 싸우는 사람이 이보다 적으면 모두 */
    static final int SHARE_NEED = 4;

    /** need 명이 모여야 할 때 inside 명이 모이면 한 사람이 맞는 피해 */
    static double shareDamage(double damage, int need, int inside) {
        return damage * Math.max(1, need) / Math.max(1, inside);
    }

    /** 용의 낙인: 한 사람 둘레의 원이 따라다니다 터진다. 원 안에 여럿이 모일수록 덜 아프다 */
    private void share(Player marked) {
        var b = def.boss().share();
        busy = true;
        freeze(true);
        anim.play("share");
        var gold = new Particle.DustOptions(Color.fromRGB(255, 210, 80), 1.8f);
        var w = entity.getWorld();
        w.playSound(entity.getLocation(), Sound.ENTITY_ENDER_DRAGON_FLAP, 2f, 0.6f);
        int need = Math.min(SHARE_NEED, targets().size());
        run.notice(Component.text(marked.getName(), NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text(" 님에게 용의 낙인! " + need + "명이 노란 원에 모여 나눠 맞으세요!", NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false)), 3);
        int windup = (int) Math.round(b.windup() * 20);
        int[] t = {0};
        var at = new Location[]{ground(marked.getLocation())};
        loop(task -> {
            if (targets().contains(marked)) at[0] = ground(marked.getLocation()); // 쓰러지거나 나가면 그 자리에 남는다
            var c = at[0];
            var inside = targets().stream().filter(p -> flat(p.getLocation(), c) <= b.radius()).toList();
            if (t[0] < windup) {
                double near = t[0] / (double) windup;
                for (int i = 0; i < 40; i++) {
                    double a = Math.PI * i / 20;
                    w.spawnParticle(Particle.DUST, c.clone().add(Math.cos(a) * b.radius(), 0.2, Math.sin(a) * b.radius()), 1, gold);
                    if (i % 5 == 0) w.spawnParticle(Particle.DUST, c.clone().add(Math.cos(a) * b.radius() * (1 - near), 0.2, Math.sin(a) * b.radius() * (1 - near)), 1, gold);
                }
                for (int i = 0; i < 5; i++) w.spawnParticle(Particle.DUST, c.clone().add(0, 3 + i * 0.4, 0), 1, gold); // 멀리서도 보이는 기둥
                if (t[0] % 4 == 0) for (var p : targets()) hint(p, Component.text("낙인  " + "●".repeat(Math.min(need, inside.size())) + "○".repeat(Math.max(0, need - inside.size())),
                        inside.contains(p) ? NamedTextColor.GREEN : NamedTextColor.GOLD));
                if (t[0] % 10 == 0) w.playSound(c, Sound.BLOCK_NOTE_BLOCK_BIT, 1.2f, (float) (0.7 + near));
                t[0] += 2;
                return;
            }
            task.cancel();
            plugin.fxModels().play(fx("core"), c, (float) (b.radius() / (RING_RADIUS / 2)));
            w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.6f, 0.6f);
            for (var p : inside) {
                p.damage(shareDamage(b.damage(), need, inside.size()), entity);
                afflict(p, 40);
            }
            recover(20);
        });
    }

    private static double flat(Location a, Location b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    /** 1단계 모델의 transform 에서 갑옷이 터지는 틱, 2단계 모델의 emerge 길이 (gen_ember_lord.py) */
    private static final int ARMOR_BREAK = 37, EMERGE = 28;

    /** 2단계: 무릎 꿇고 버티다 갑옷이 터지며 다른 모델로 바뀐다. 그동안은 무적 */
    private void transform() {
        phase2 = true;
        busy = true;
        freeze(true);
        entity.setInvulnerable(true);
        anim.play("transform");
        var w = entity.getWorld();
        w.playSound(entity.getLocation(), Sound.ENTITY_WARDEN_ROAR, 1.5f, 0.6f);
        entity.getScheduler().runDelayed(plugin, t -> {
            var c = ground(entity.getLocation());
            c.setPitch(0);
            anim.close();
            anim = plugin.fxModels().attach(entity, def.boss().phase2().model());
            if (shade != 0) anim.tint(shade);
            anim.play("emerge");
            bar.color(BossBar.Color.YELLOW);
            var text = def.boss().phase2().text();
            run.notice(text == null ? plugin.config().message("dungeon-phase2", ph("boss", def.name()))
                    : Component.text(def.name(), NamedTextColor.GOLD, TextDecoration.BOLD).append(Component.text(text, NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false)), 3);
            plugin.fxModels().play(fx("core"), c, run.raid() ? 1.8f : 0.8f);
            w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.6f, 0.5f);
            ember(c.clone().add(0, 2, 0), 120, 1.5);
            for (var p : targets()) { // 피해 없이 밀어내기만
                var away = p.getLocation().toVector().subtract(c.toVector()).setY(0);
                if (away.length() > 6) continue;
                if (away.lengthSquared() < 1e-4) away = new Vector(0, 0, 1);
                p.setVelocity(away.normalize().multiply(1.3).setY(0.5));
            }
            entity.getScheduler().runDelayed(plugin, t2 -> {
                entity.setInvulnerable(false);
                sinceLast = 0;
                recover(1);
            }, null, EMERGE);
        }, null, ARMOR_BREAK);
    }

    private void summon() {
        var b = def.boss();
        var mobDef = plugin.dungeonConfig().mobs().get(b.summonMob());
        if (mobDef == null) return;
        run.notice(plugin.config().message("dungeon-summon", ph("boss", def.name())), 3);
        var c = entity.getLocation();
        c.getWorld().playSound(c, Sound.ENTITY_EVOKER_PREPARE_SUMMON, 1.5f, 0.8f);
        var rnd = ThreadLocalRandom.current();
        for (int i = 0; i < b.summonCount(); i++) {
            double a = rnd.nextDouble(Math.PI * 2);
            var at = c.clone().add(Math.cos(a) * 3, 0.5, Math.sin(a) * 3);
            at.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, at, 20, 0.3, 0.6, 0.3, 0.02);
            run.spawnMob(mobDef, at);
        }
    }

    void recover(long ticks) {
        entity.getScheduler().runDelayed(plugin, t -> {
            freeze(false);
            if (entity instanceof Mob mob) mob.setAware(true);
            busy = false;
        }, null, ticks);
    }

    /** 이 판에서 맞을 수 있는 플레이어 */
    List<Player> targets() {
        return run.online().stream().filter(p -> p.getWorld().equals(entity.getWorld()) && !p.isDead() && p.getGameMode() != org.bukkit.GameMode.SPECTATOR).toList();
    }

    /** 뛰고 있어도 예고와 이펙트는 경기장 바닥 높이에 그린다 */
    static Location ground(Location at) {
        for (int i = 0; i < 4 && at.getBlock().isPassable() && at.clone().subtract(0, 1, 0).getBlock().isPassable(); i++) at.subtract(0, 1, 0);
        at.setY(at.getBlock().isPassable() ? at.getBlockY() : at.getBlockY() + 1);
        return at;
    }

    private void ember(Location at, int count, double spread) {
        if (moon()) {
            at.getWorld().spawnParticle(Particle.CHERRY_LEAVES, at.clone().add(0, 1, 0), count, spread, 0.6, spread);
            at.getWorld().spawnParticle(Particle.END_ROD, at, count / 2, spread, 0.4, spread, 0.05);
            return;
        }
        if (tide()) {
            at.getWorld().spawnParticle(Particle.SPLASH, at, count * 4, spread, 0.4, spread);
            at.getWorld().spawnParticle(Particle.BUBBLE_POP, at.clone().add(0, 0.6, 0), count, spread, 0.8, spread, 0.03);
            return;
        }
        if (sun()) {
            at.getWorld().spawnParticle(Particle.WAX_ON, at, count, spread, 0.5, spread);
            at.getWorld().spawnParticle(Particle.FLAME, at, count / 2, spread, 0.4, spread, 0.05);
            at.getWorld().spawnParticle(Particle.BLOCK, at, count * 2, spread, 0.3, spread, Material.RED_SAND.createBlockData());
            return;
        }
        if (frost()) {
            at.getWorld().spawnParticle(Particle.SNOWFLAKE, at, count * 2, spread, 0.5, spread, 0.05);
            at.getWorld().spawnParticle(Particle.BLOCK, at, count * 2, spread, 0.3, spread, Material.BLUE_ICE.createBlockData());
            return;
        }
        if (!fire()) {
            at.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, at, count, spread, 0.4, spread);
            at.getWorld().spawnParticle(Particle.BLOCK, at, count * 2, spread, 0.3, spread, Material.MOSS_BLOCK.createBlockData());
            return;
        }
        at.getWorld().spawnParticle(Particle.FLAME, at, count, spread, 0.4, spread, 0.06);
        at.getWorld().spawnParticle(Particle.LAVA, at, count / 5, spread, 0.2, spread);
    }

    /** 공격 안내를 화면 가운데 아래에 잠깐 띄운다. 액션바는 체력 표시(Hud)가 5틱마다 다시 그리므로 쓰지 않는다 */
    void hint(Player p, Component text) {
        p.showTitle(Title.title(Component.empty(), text, Title.Times.times(Duration.ZERO, Duration.ofMillis(700), Duration.ofMillis(200))));
    }

    /** 무거운 것이 부딪칠 때 가까운 사람 화면이 살짝 흔들린다 (피해 없음) */
    void shake(Location at, double range) {
        for (var p : targets()) if (p.getLocation().distance(at) < range) p.playHurtAnimation(0);
    }

    /** 바닥 위험 장판: 예고 시간(ticks) 동안 한 번 재생되도록 빠르기를 맞춘다 */
    void danger(Location c, double r, int ticks) {
        var sheet = plugin.sprites().sheet("danger-zone-ground");
        if (sheet == null) return;
        int step = Math.max(1, (int) Math.ceil(sheet.frames() / (double) Math.max(1, ticks)));
        plugin.sprites().play(c, "danger-zone-ground", r * 2.1, step, null);
    }

    /** 원형 예고: 테두리 + 안쪽이 progress 만큼 차오른다 */
    void warnCircle(Location c, double r, double progress) {
        circle(c, r);
        circle(c, r * progress);
    }

    void circle(Location c, double r) {
        int n = (int) (r * 9) + 1;
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * i / n;
            c.getWorld().spawnParticle(Particle.DUST, c.getX() + Math.cos(a) * r, c.getY() + 0.15, c.getZ() + Math.sin(a) * r, 1, WARN_DUST);
        }
    }

    /** 직선 예고: 가운데에서 half 칸씩 떨어진 양쪽 선 */
    void warnLine(Location start, Vector dir, double length, double half) {
        var w = start.getWorld();
        var side = new Vector(-dir.getZ(), 0, dir.getX()).multiply(half);
        for (double d = 0; d <= length; d += 0.5) {
            var p = start.clone().add(dir.clone().multiply(d)).add(0, 0.15, 0);
            w.spawnParticle(Particle.DUST, p.clone().add(side), 1, WARN_DUST);
            w.spawnParticle(Particle.DUST, p.clone().subtract(side), 1, WARN_DUST);
        }
    }
}
