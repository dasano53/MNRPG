package kr.jhrpg.plugin;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import kr.jhrpg.plugin.DungeonConfig.MobDef;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;

/**
 * 보스 하나의 두뇌: 체력바, 패턴(대지 강타 / 돌진), 50% 부하 소환, 25% 광폭화.
 * 패턴은 바닥에 붉은 예고를 먼저 그리고 windup 뒤에 판정한다 — 피할 수 있어야 한다.
 */
final class Boss {
    private static final long TICK = 5; // 두뇌 주기 (틱)
    private static final int WARN = 0xff4a2a;
    private static final Particle.DustOptions WARN_DUST = new Particle.DustOptions(Color.fromRGB(255, 70, 40), 1.6f);

    private final JhRpgPlugin plugin;
    private final Dungeons dungeons;
    private final Dungeons.Run run;
    private final LivingEntity entity;
    private final MobDef def;
    private final FxModels.Animator anim;
    private final BossBar bar;
    private final ScheduledTask brain;
    private double sinceLast;
    private boolean busy, summoned, enraged;
    private int step; // 패턴 순서: 강타 → 돌진 → (낙하)

    Boss(JhRpgPlugin plugin, Dungeons dungeons, Dungeons.Run run, LivingEntity entity, MobDef def) {
        this.plugin = plugin;
        this.dungeons = dungeons;
        this.run = run;
        this.entity = entity;
        this.def = def;
        this.anim = plugin.fxModels().attach(entity, def.model());
        this.bar = BossBar.bossBar(Component.text(def.name(), NamedTextColor.RED, TextDecoration.BOLD), 1f,
                BossBar.Color.RED, BossBar.Overlay.NOTCHED_10);
        this.brain = entity.getScheduler().runAtFixedRate(plugin, t -> think(), null, 40L, TICK);
    }

    boolean is(Entity e) {
        return e.getUniqueId().equals(entity.getUniqueId());
    }

    void showBar(Player p) {
        p.showBossBar(bar);
    }

    void hideBar(Player p) {
        p.hideBossBar(bar);
    }

    void onDeath() {
        if (brain != null) brain.cancel();
        bar.progress(0f);
        anim.play("death");
        for (var p : run.online()) hideBar(p);
    }

    void remove() {
        if (brain != null) brain.cancel();
        for (var p : run.online()) hideBar(p);
        if (entity.isValid()) entity.remove();
    }

    private double hpRatio() {
        var max = entity.getAttribute(Attribute.MAX_HEALTH);
        return entity.getHealth() / (max == null ? def.hp() : max.getValue());
    }

    private void think() {
        if (!entity.isValid() || entity.isDead()) return;
        double hp = hpRatio();
        bar.progress((float) Math.max(0, Math.min(1, hp)));
        var b = def.boss();

        if (!summoned && hp <= 0.5 && b.summonMob() != null && b.summonCount() > 0) {
            summoned = true;
            summon();
        }
        if (!enraged && hp <= 0.25) {
            enraged = true;
            bar.color(BossBar.Color.PURPLE);
            entity.setGlowing(true);
            run.notice(plugin.config().message("dungeon-enrage", ph("boss", def.name())), 3);
            entity.getWorld().playSound(entity.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 1.5f, 0.6f);
        }
        if (entity instanceof Mob mob && (mob.getTarget() == null || !(mob.getTarget() instanceof Player))) {
            mob.setTarget(dungeons.nearest(run, entity.getLocation()));
        }
        if (busy) return;
        sinceLast += TICK / 20.0;
        if (sinceLast < b.intervalSec() * (enraged ? 0.5 : 1)) return;
        sinceLast = 0;
        var target = dungeons.nearest(run, entity.getLocation());
        if (target == null) return;
        int kinds = b.meteorCount() > 0 ? 3 : 2;
        int next = step++ % kinds;
        if (next == 2) meteor();
        else if (next == 0 || target.getLocation().distance(entity.getLocation()) < 4) slam();
        else charge(target);
    }

    private void freeze(boolean frozen) {
        if (entity instanceof Mob mob) mob.setAware(!frozen);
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
        entity.getScheduler().runAtFixedRate(plugin, task -> {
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
            for (var p : run.online()) {
                if (!p.getWorld().equals(c.getWorld()) || p.getLocation().distance(c) > b.slamRadius()) continue;
                p.damage(b.slamDamage(), entity);
                var away = p.getLocation().toVector().subtract(c.toVector()).setY(0);
                if (away.lengthSquared() < 1e-4) away = new Vector(0, 0, 1);
                p.setVelocity(away.normalize().multiply(0.8).setY(0.7));
            }
            recover(10);
        }, null, 1L, 2L);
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
        var hit = new HashSet<java.util.UUID>();
        entity.getScheduler().runAtFixedRate(plugin, task -> {
            if (t[0] < windup) {
                warnLine(start, path, b.chargeDistance());
                t[0] += 2;
                return;
            }
            int moving = t[0] - windup;
            if (moving == 0) {
                entity.getWorld().playSound(entity.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 1.2f, 1f);
            }
            entity.setVelocity(path.clone().multiply(1.1).setY(-0.1));
            entity.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, entity.getLocation().add(0, 0.3, 0), 2, 0.3, 0.1, 0.3, 0.01);
            for (var p : run.online()) {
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
        }, null, 1L, 2L);
    }

    /** 낙하: 플레이어 발밑마다(남는 수는 무작위 자리) 원을 예고 → windup 뒤 그 원 안에 피해. 보스는 그동안 계속 움직인다. */
    /** icicle-fall 스프라이트에서 고드름이 땅에 닿는 프레임 */
    private static final int ICICLE_HIT = 24;

    private void meteor() {
        var b = def.boss();
        busy = true;
        anim.play("cast");
        var rnd = ThreadLocalRandom.current();
        var spots = new java.util.ArrayList<Location>();
        for (var p : run.online()) {
            if (spots.size() < b.meteorCount() && p.getWorld().equals(entity.getWorld()) && !p.isDead()) spots.add(p.getLocation());
        }
        var c = entity.getLocation();
        while (spots.size() < b.meteorCount()) {
            double a = rnd.nextDouble(Math.PI * 2), d = 3 + rnd.nextDouble(8);
            spots.add(c.clone().add(Math.cos(a) * d, 0, Math.sin(a) * d));
        }
        c.getWorld().playSound(c, Sound.ENTITY_EVOKER_PREPARE_ATTACK, 1.5f, 0.7f);
        int windup = (int) Math.round(b.meteorWindup() * 20);
        for (var s : spots) danger(s, b.meteorRadius(), windup);
        int[] t = {0};
        entity.getScheduler().runAtFixedRate(plugin, task -> {
            // 고드름이 땅에 닿는 프레임(ICICLE_HIT)이 피해 순간과 겹치게 미리 떨어뜨린다
            if (t[0] <= windup - ICICLE_HIT && t[0] + 2 > windup - ICICLE_HIT) {
                for (var s : spots) plugin.sprites().play(s, "icicle-fall", b.meteorRadius() * 2.2, 1, Sprites.Mode.UPRIGHT);
            }
            if (t[0] < windup) {
                for (var s : spots) warnCircle(s, b.meteorRadius(), t[0] / (double) windup);
                t[0] += 2;
                return;
            }
            task.cancel();
            var hit = new HashSet<java.util.UUID>();
            for (var s : spots) {
                var w = s.getWorld();
                w.spawnParticle(Particle.EXPLOSION, s.clone().add(0, 0.5, 0), 1);
                w.spawnParticle(Particle.SNOWFLAKE, s.clone().add(0, 1, 0), 40, b.meteorRadius() / 2, 0.8, b.meteorRadius() / 2, 0.05);
                w.playSound(s, Sound.BLOCK_GLASS_BREAK, 1.2f, 0.6f);
                for (var p : run.online()) {
                    if (!p.getWorld().equals(w) || hit.contains(p.getUniqueId()) || p.getLocation().distance(s) > b.meteorRadius()) continue;
                    hit.add(p.getUniqueId());
                    p.damage(b.meteorDamage(), entity);
                    p.setFreezeTicks(Math.max(p.getFreezeTicks(), 100)); // 서리: 잠깐 얼어붙는 화면
                }
            }
            recover(6);
        }, null, 1L, 2L);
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
            dungeons.spawnMob(run, mobDef, at);
        }
    }

    private void recover(long ticks) {
        entity.getScheduler().runDelayed(plugin, t -> {
            freeze(false);
            busy = false;
        }, null, ticks);
    }

    /** 원형 예고: 테두리 + 안쪽이 progress 만큼 차오른다 */
    /** 바닥 위험 장판: 예고 시간(ticks) 동안 한 번 재생되도록 빠르기를 맞춘다 */
    private void danger(Location c, double r, int ticks) {
        var sheet = plugin.sprites().sheet("danger-zone-ground");
        if (sheet == null) return;
        int step = Math.max(1, (int) Math.ceil(sheet.frames() / (double) Math.max(1, ticks)));
        plugin.sprites().play(c, "danger-zone-ground", r * 2.1, step, Sprites.Mode.GROUND);
    }

    private void warnCircle(Location c, double r, double progress) {
        var w = c.getWorld();
        int n = (int) (r * 10);
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * i / n;
            w.spawnParticle(Particle.DUST, c.getX() + Math.cos(a) * r, c.getY() + 0.15, c.getZ() + Math.sin(a) * r, 1, WARN_DUST);
        }
        double fill = r * progress;
        int m = (int) (fill * 8) + 1;
        for (int i = 0; i < m; i++) {
            double a = Math.PI * 2 * i / m;
            w.spawnParticle(Particle.DUST, c.getX() + Math.cos(a) * fill, c.getY() + 0.15, c.getZ() + Math.sin(a) * fill, 1, WARN_DUST);
        }
    }

    /** 직선 예고: 폭 2칸짜리 길의 양쪽 선 */
    private void warnLine(Location start, Vector dir, double length) {
        var w = start.getWorld();
        var side = new Vector(-dir.getZ(), 0, dir.getX()).multiply(1.0);
        for (double d = 0; d <= length; d += 0.5) {
            var p = start.clone().add(dir.clone().multiply(d)).add(0, 0.15, 0);
            w.spawnParticle(Particle.DUST, p.clone().add(side), 1, WARN_DUST);
            w.spawnParticle(Particle.DUST, p.clone().subtract(side), 1, WARN_DUST);
        }
    }
}
