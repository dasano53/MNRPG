package kr.jhrpg.plugin;

import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.EnumSet;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 일반 몬스터의 싸우는 버릇 (dungeons.yml 의 mobs.<id>.trick). 바닐라의 쫓아와 때리기 위에 이따금 끼어든다.
 * 다치게 하는 것은 먼저 멈춰 서서 붉은 가루로 알리므로 피할 수 있고, 그동안 평타를 치지 않아 전체 세기는 비슷하다.
 */
final class MobTricks implements Goal<Mob> {
    /** near ~ far 칸일 때 wind 틱 동안 준비하고 움직인다. reach: 뛰는 거리를 빠르기로 바꾸는 값 (up 이 클수록 오래 떠서 멀리 간다). rest: 다음까지 쉬는 초 */
    enum Kind {
        /** 망자: 비틀거리다 와락 덮친다 */
        SURGE(1.8, 4.5, 14, 0.12, 4.4, 5),
        /** 기사: 무기를 겨누고 곧게 파고든다 */
        LUNGE(2.5, 7, 14, 0.18, 5.5, 6),
        /** 짐승: 뛰어올라 물고 다시 물러난다 */
        POUNCE(3, 7, 9, 0.42, 7.5, 5),
        /** 돌덩이: 둘레를 내리찍는다 */
        SLAM(0, 3, 20, 0, 0, 7),
        /** 혼령: 옆으로 미끄러지며 다가온다 */
        DRIFT(3, 14, 0, 0.1, 0, 3),
        /** 궁수: 다가오면 뒤로 뛰어 거리를 벌린다 */
        BACK(0, 4.5, 0, 0.3, 0, 4);

        final double near, far, up, reach;
        final int wind, rest;

        Kind(double near, double far, int wind, double up, double reach, int rest) {
            this.near = near;
            this.far = far;
            this.wind = wind;
            this.up = up;
            this.reach = reach;
            this.rest = rest;
        }
    }

    private static final double SLAM_RADIUS = 3.2, HIT = 1.9;
    private static final int AFTER = 12;

    private final JhRpgPlugin plugin;
    private final Mob mob;
    private final Kind kind;
    private int ready, from;
    private boolean moved, hit;
    private Player foe;

    private MobTricks(JhRpgPlugin plugin, Mob mob, Kind kind) {
        this.plugin = plugin;
        this.mob = mob;
        this.kind = kind;
        ready = Bukkit.getCurrentTick() + ThreadLocalRandom.current().nextInt(10, 60); // 처음 만나 다가올 때 한 번 보여 준다
    }

    static void teach(JhRpgPlugin plugin, Mob mob, Kind kind) { Bukkit.getMobGoals().addGoal(mob, 1, new MobTricks(plugin, mob, kind)); }

    private void rest() { ready = Bukkit.getCurrentTick() + ThreadLocalRandom.current().nextInt(kind.rest * 14, kind.rest * 28); }

    @Override
    public boolean shouldActivate() {
        if (Bukkit.getCurrentTick() < ready || !mob.isOnGround() || !(mob.getTarget() instanceof Player p)) return false;
        double far = mob.getLocation().distance(p.getLocation());
        if (far < kind.near || far > kind.far || Math.abs(p.getY() - mob.getY()) > 2 || !mob.hasLineOfSight(p)) return false;
        foe = p;
        return true;
    }

    @Override
    public boolean shouldStayActive() { return foe.isValid() && !foe.isDead() && foe.getWorld() == mob.getWorld() && time() < kind.wind + AFTER; }

    private int time() { return Bukkit.getCurrentTick() - from; }

    @Override
    public void start() {
        from = Bukkit.getCurrentTick();
        moved = hit = false;
        mob.getPathfinder().stopPathfinding();
    }

    @Override
    public void stop() {
        rest();
        foe = null;
    }

    @Override
    public void tick() {
        if (!moved) {
            mob.lookAt(foe);
            if (time() < kind.wind) {
                warn();
                return;
            }
            moved = true;
            act();
        }
        if (kind.reach == 0 || hit || mob.getLocation().distanceSquared(foe.getLocation()) > HIT * HIT) return;
        hit = true;
        mob.attack(foe);
        if (kind == Kind.POUNCE) leap(toFoe().multiply(-0.55), 0.28);
    }

    private void warn() {
        if (time() % 3 != 0) return;
        var w = mob.getWorld();
        var at = mob.getLocation();
        if (kind != Kind.SLAM) w.spawnParticle(Particle.DUST, at.add(0, mob.getHeight() * 0.7, 0), 5, 0.3, 0.2, 0.3, 0, Boss.WARN_DUST);
        else for (double a = 0; a < Math.PI * 2; a += 0.3) w.spawnParticle(Particle.DUST, at.getX() + Math.cos(a) * SLAM_RADIUS, at.getY() + 0.15, at.getZ() + Math.sin(a) * SLAM_RADIUS, 1, 0, 0, 0, 0, Boss.WARN_DUST);
    }

    private void act() {
        var to = toFoe();
        switch (kind) {
            case SURGE, LUNGE, POUNCE -> leap(to.multiply(Math.max(0.2, (mob.getLocation().distance(foe.getLocation()) - 1) / kind.reach)), kind.up);
            case DRIFT -> {
                double side = ThreadLocalRandom.current().nextBoolean() ? 0.5 : -0.5;
                leap(new Vector(to.getX() * 0.25 - to.getZ() * side, 0, to.getZ() * 0.25 + to.getX() * side), kind.up);
                mob.getWorld().spawnParticle(Particle.SOUL, mob.getLocation().add(0, 0.8, 0), 4, 0.2, 0.4, 0.2, 0.01);
            }
            case BACK -> leap(to.multiply(-0.7), kind.up);
            case SLAM -> slam();
        }
    }

    private Vector toFoe() {
        var to = foe.getLocation().toVector().subtract(mob.getLocation().toVector()).setY(0);
        return to.lengthSquared() < 1e-4 ? mob.getLocation().getDirection().setY(0) : to.normalize();
    }

    /** 발 디딜 땅이 있는 쪽으로만 뛴다. 다리나 벼랑에서 스스로 떨어지지 않게 */
    private void leap(Vector push, double up) {
        var way = push.clone().normalize();
        for (int i = 1; i <= 6; i++) { // 가장 멀리 뛰는 거리
            var b = mob.getLocation().add(way.clone().multiply(i)).getBlock();
            boolean floor = false;
            for (int down = 0; down <= 3 && !floor; down++) floor = b.getRelative(0, -down, 0).isSolid();
            if (!floor) return;
        }
        mob.setVelocity(push.setY(up));
    }

    private void slam() {
        plugin.mobModels().play(mob, "attack");
        var at = mob.getLocation();
        var w = at.getWorld();
        w.spawnParticle(Particle.BLOCK, at, 40, SLAM_RADIUS / 2, 0.1, SLAM_RADIUS / 2, at.clone().subtract(0, 1, 0).getBlock().getBlockData());
        w.playSound(at, Sound.ITEM_MACE_SMASH_GROUND, SoundCategory.HOSTILE, 0.9f, 0.7f);
        double damage = mob.getAttribute(Attribute.ATTACK_DAMAGE).getValue() * 1.2;
        for (var p : at.getNearbyPlayers(SLAM_RADIUS, 2)) {
            if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR || p.isDead()) continue;
            if (Math.hypot(p.getX() - at.getX(), p.getZ() - at.getZ()) <= SLAM_RADIUS) p.damage(damage, mob);
        }
    }

    @Override
    public GoalKey<Mob> getKey() { return GoalKey.of(Mob.class, new NamespacedKey(plugin, "trick")); }

    @Override
    public EnumSet<GoalType> getTypes() { return EnumSet.of(GoalType.MOVE, GoalType.LOOK); }
}
