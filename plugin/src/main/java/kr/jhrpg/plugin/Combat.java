package kr.jhrpg.plugin;

import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.entity.Entity;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import kr.jhrpg.core.PlayerProfile;
import kr.jhrpg.core.WeaponType;
import org.bukkit.event.entity.EntityShootBowEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityCombustByBlockEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;

/** 평타/스킬 데미지 계산과 처치 경험치. */
public final class Combat implements Listener {
    private final JhRpgPlugin plugin;
    /** 적마다 지금 떠 있는 피해 숫자 */
    private final Map<UUID, TextDisplay> numbers = new java.util.HashMap<>();
    /** 스킬이 직접 넣는 데미지는 평타 계산을 다시 거치지 않게 표시 */
    private boolean applyingSkillDamage;
    private boolean skillCrit;
    private boolean swingFlip;
    /** 방금 계산한 평타가 치명타였는지 (같은 이벤트의 showDamage 가 읽고 지운다) */
    private boolean crit;
    /** 방금 휘두른 평타가 얼마나 찼는지 (0~1). 서버가 피해를 넣기 전에 쿨다운을 되돌리므로 그보다 먼저 적어 둔다 */
    private double charge = 1;
    /** 활을 끝까지 당긴 화살 = 공격력의 이만큼 (한 발에 1초쯤 걸리는 값) */
    private static final double SHOT = 1.6;
    /** 무적기: 플레이어 → 무적이 끝나는 시각(ms) */
    private final Map<UUID, Long> invulnUntil = new ConcurrentHashMap<>();
    /** 방호: 플레이어 → (감소 비율, 끝나는 시각) */
    private record Guard(double reduction, long until) {}
    private final Map<UUID, Guard> guards = new ConcurrentHashMap<>();

    public Combat(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    public void skillDamage(Player source, LivingEntity target, double damage) { skillDamage(source, target, damage, false); }

    /** strong: 치명타로 보여 준다 (피해에는 이미 들어 있다) */
    void skillDamage(Player source, LivingEntity target, double damage, boolean strong) {
        target.setNoDamageTicks(0); // 방금 맞은 평타나 앞 타격에 막히지 않게
        applyingSkillDamage = true;
        skillCrit = strong;
        try {
            target.damage(damage, source);
        } finally {
            applyingSkillDamage = false;
        }
    }

    public void grantInvuln(Player p, long ms) {
        invulnUntil.merge(p.getUniqueId(), System.currentTimeMillis() + ms, Math::max);
    }

    public void grantGuard(Player p, double reduction, long ms) {
        guards.put(p.getUniqueId(), new Guard(Math.min(0.9, reduction), System.currentTimeMillis() + ms));
    }

    /** 보호막: 플레이어 → (남은 양, 끝나는 시각) */
    private record Shield(double left, long until) {}
    private final Map<UUID, Shield> shields = new ConcurrentHashMap<>();

    /** 받는 피해를 amount 만큼 대신 받는다. 남아 있던 보호막과 더하지 않고 큰 쪽을 쓴다 */
    public void grantShield(Player p, double amount, long ms) {
        long now = System.currentTimeMillis();
        shields.merge(p.getUniqueId(), new Shield(amount, now + ms), (old, fresh) -> old.until() > now && old.left() > fresh.left() ? old : fresh);
    }

    /** 공격력 증가: 플레이어 → (평타·권능 피해 증가 비율, 끝나는 시각) */
    private record Boost(double bonus, long until) {}
    private final Map<UUID, Boost> boosts = new ConcurrentHashMap<>();

    public void grantBoost(Player p, double bonus, long ms) {
        long now = System.currentTimeMillis();
        boosts.merge(p.getUniqueId(), new Boost(bonus, now + ms), (old, fresh) -> old.until() > now && old.bonus() > fresh.bonus() ? old : fresh);
    }

    /** 지금 걸린 공격력 증가의 배율 (없으면 1) */
    double boost(Player p) {
        var b = boosts.get(p.getUniqueId());
        return b == null || b.until() <= System.currentTimeMillis() ? 1 : 1 + b.bonus();
    }

    /** 반격 자세: 플레이어 → (막았을 때 할 일, 끝나는 시각) */
    private record Counter(Runnable strike, long until) {}
    private final Map<UUID, Counter> counters = new ConcurrentHashMap<>();

    /** ms 안에 적에게 맞으면 그 피해를 막고 strike 를 한 번 한다 */
    public void grantCounter(Player p, long ms, Runnable strike) {
        counters.put(p.getUniqueId(), new Counter(strike, System.currentTimeMillis() + ms));
    }

    /** 몬스터나 몬스터가 쏜 것에 맞았나 (함정·낙하·독은 받아칠 수 없다) */
    private static boolean byEnemy(EntityDamageEvent e) {
        if (!(e instanceof EntityDamageByEntityEvent hit)) return false;
        var from = hit.getDamager() instanceof org.bukkit.entity.Projectile shot && shot.getShooter() instanceof Entity shooter ? shooter : hit.getDamager();
        return from instanceof LivingEntity && !(from instanceof Player);
    }

    /** RPG 몬스터는 햇볕에 타지 않는다. setShouldBurnInDay 는 26.3 의 좀비에게 듣지 않는다 */
    @EventHandler(ignoreCancelled = true)
    public void onSunburn(EntityCombustEvent e) {
        if (!(e instanceof EntityCombustByBlockEvent) && !(e instanceof EntityCombustByEntityEvent) && Mobs.idOf(e.getEntity()) != null) e.setCancelled(true);
    }

    /** 덤불이나 선인장에 찔려 혼자 죽지도 않는다 */
    @EventHandler(ignoreCancelled = true)
    public void onThorn(EntityDamageEvent e) {
        if (e.getCause() == EntityDamageEvent.DamageCause.CONTACT && Mobs.idOf(e.getEntity()) != null) e.setCancelled(true);
    }

    /** 나가면 남은 효과를 지운다 */
    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent e) {
        var id = e.getPlayer().getUniqueId();
        for (var map : java.util.List.of(invulnUntil, guards, shields, boosts, counters)) map.remove(id);
    }

    /** 플레이어가 받는 피해: 무적기면 무효, 반격 자세면 받아치고, 방호면 줄고, 남은 것은 보호막이 먼저 받는다 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerHurt(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        long now = System.currentTimeMillis();
        var until = invulnUntil.get(p.getUniqueId());
        if (until != null) {
            if (until > now) {
                e.setCancelled(true);
                return;
            }
            invulnUntil.remove(p.getUniqueId());
        }
        var counter = counters.get(p.getUniqueId());
        if (counter != null && counter.until() <= now) counters.remove(p.getUniqueId());
        else if (counter != null && byEnemy(e)) {
            counters.remove(p.getUniqueId());
            e.setCancelled(true);
            p.getScheduler().run(plugin, t -> counter.strike().run(), null);
            return;
        }
        var defense = plugin.gear().stats(p).defense();
        if (defense > 0) e.setDamage(e.getDamage() * (1 - defense));
        var guard = guards.get(p.getUniqueId());
        if (guard != null) {
            if (guard.until() > now) e.setDamage(e.getDamage() * (1 - guard.reduction()));
            else guards.remove(p.getUniqueId());
        }
        var shield = shields.get(p.getUniqueId());
        if (shield != null) {
            double took = Math.min(shield.left(), e.getDamage());
            if (shield.until() <= now || shield.left() - took < 0.01) shields.remove(p.getUniqueId());
            else shields.put(p.getUniqueId(), new Shield(shield.left() - took, shield.until()));
            if (shield.until() > now) {
                p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_HIT, 0.8f, 1.2f);
                if (e.getDamage() - took < 0.01) e.setCancelled(true);
                else e.setDamage(e.getDamage() - took);
            }
        }
    }

    @EventHandler
    public void onSwing(PrePlayerAttackEntityEvent e) {
        charge = e.getPlayer().getAttackCooldown();
        // 반도 안 찬 연타는 그대로 무적 시간에 막히게 둔다
        if (charge >= 0.5) openUp(e.getAttacked());
    }

    @EventHandler(ignoreCancelled = true)
    public void onArrowHit(ProjectileHitEvent e) {
        if (e.getEntity().getShooter() instanceof Player && e.getHitEntity() != null) openUp(e.getHitEntity());
    }

    /** 방금 다른 사람에게 맞은 몬스터도 이번 피해를 다 받게 한다. 그냥 두면 여럿이 때릴 때 서로의 피해가 지워진다 */
    private static void openUp(Entity target) {
        if (target instanceof LivingEntity mob && Mobs.idOf(mob) != null) mob.setNoDamageTicks(0);
    }

    /** 활 평타: 화살 대신 바람 촉을 쏜다. 피해는 쏘는 순간의 무기·능력치로 정하고, 날아가 닿은 적이 받는다 (Skills.shoot) */
    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        if (!(e.getEntity() instanceof Player p) || plugin.weapons().of(e.getBow()) != WeaponType.BOW) return;
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        e.setCancelled(true);
        if (!plugin.weapons().equip(p) || plugin.weapons().held(p) != WeaponType.BOW) return;
        boolean strong = rollCrit(p, profile);
        plugin.skills().shoot(p, basic(p, profile) * SHOT * e.getForce() * (strong ? plugin.config().formula().critMultiplier() : 1), e.getForce(), strong);
    }

    /** 치명타를 뺀 평타 한 번의 피해 */
    private double basic(Player p, PlayerProfile profile) {
        var bonus = plugin.weapons().bonus(p.getInventory().getItemInMainHand());
        return plugin.weapons().damage(p) * boost(p) * plugin.config().formula().attackMultiplier(profile) * (1 + bonus.attack() + plugin.gear().stats(p).attack());
    }

    private boolean rollCrit(Player p, PlayerProfile profile) {
        var bonus = plugin.weapons().bonus(p.getInventory().getItemInMainHand());
        return ThreadLocalRandom.current().nextDouble() < plugin.config().formula().critChance(profile) + bonus.crit() + plugin.gear().stats(p).crit();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        crit = applyingSkillDamage && skillCrit;
        if (applyingSkillDamage) return;

        // RPG 무기 평타
        if (!(e.getDamager() instanceof Player p) || e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return;
        if (!plugin.weapons().equip(p)) {
            e.setCancelled(true);
            return;
        }
        var weapon = plugin.weapons().held(p);
        var profile = plugin.profiles().get(p);
        if (weapon == null || profile == null) return;
        var cfg = plugin.config();
        double damage = basic(p, profile) * Math.max(0.2, charge);
        if (rollCrit(p, profile)) {
            damage *= cfg.formula().critMultiplier();
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 1f);
            crit = true;
        }
        if (e.getEntity() instanceof LivingEntity target) damage = plugin.relics().strike(p, target, damage, charge);
        e.setDamage(damage);
        // 평타 베기 궤적: 휘두를 때마다 기울기를 번갈아
        swingFlip = !swingFlip;
        plugin.effects().slash(Effects.inFront(p, 0.4, 1.3), p.getYaw(), swingFlip ? 0.9f : -0.9f,
                1.9, cfg.weapons().get(weapon).color(), 120, 3, 4);
    }

    /** 플레이어가 준 실제 피해와 남은 체력을 맞은 대상 위에 잠깐 띄운다 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void showDamage(EntityDamageByEntityEvent e) {
        boolean wasCrit = crit;
        crit = false;
        boolean byPlayer = e.getDamager() instanceof Player
                || e.getDamager() instanceof AbstractArrow arrow && arrow.getShooter() instanceof Player;
        if (!byPlayer || !(e.getEntity() instanceof LivingEntity target) || target instanceof Player || target instanceof ArmorStand) return;
        double dealt = e.getFinalDamage();
        if (dealt <= 0) return;
        var max = target.getAttribute(Attribute.MAX_HEALTH);
        double left = Math.max(0, target.getHealth() - dealt);
        double full = max == null ? target.getHealth() : max.getValue();
        // 체력 상한을 넘는 보스는 피해를 나눠 받는다. 보여 줄 때는 원래 크기로 되돌린다
        double tough = Boss.toughness(target);
        dealt *= tough;
        left *= tough;
        full *= tough;
        var text = Component.text(String.format(wasCrit ? "%.0f!" : "%.0f", dealt),
                        wasCrit ? NamedTextColor.GOLD : NamedTextColor.WHITE, TextDecoration.BOLD)
                .append(Component.newline())
                .append(Component.text(String.format("%.0f / %.0f", Math.ceil(left), full), NamedTextColor.RED)
                        .decoration(TextDecoration.BOLD, false));
        var rnd = ThreadLocalRandom.current();
        var at = target.getLocation().add(rnd.nextDouble(-0.4, 0.4), target.getHeight() + 0.9, rnd.nextDouble(-0.4, 0.4));
        var display = at.getWorld().spawn(at, TextDisplay.class, d -> {
            d.text(text);
            d.setBillboard(Display.Billboard.CENTER);
            d.setBackgroundColor(org.bukkit.Color.fromARGB(0));
            d.setShadowed(true);
            d.setSeeThrough(true);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setPersistent(false);
            d.setTeleportDuration(12);
        });
        var before = numbers.put(target.getUniqueId(), display); // 같은 적의 앞 숫자는 체력을 지우고 위로 비켜 준다
        if (before != null && before.isValid()) {
            before.text(before.text().children(java.util.List.of()));
            before.teleportAsync(before.getLocation().add(0, 0.8, 0));
        }
        display.getScheduler().runDelayed(plugin, t -> display.teleportAsync(display.getLocation().add(0, 0.5, 0)), null, 2L);
        display.getScheduler().runDelayed(plugin, t -> {
            numbers.remove(target.getUniqueId(), display);
            display.remove();
        }, null, 16L);
    }

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        var killer = e.getEntity().getKiller();
        if (killer == null || e.getEntity() instanceof Player) return;
        var mob = plugin.dungeonConfig().mobs().get(String.valueOf(Mobs.idOf(e.getEntity())));
        if (mob != null && mob.speed() == 0) return; // 던전 기믹의 물건은 몬스터가 아니다
        var profile = plugin.profiles().get(killer);
        if (profile == null) return;
        var cfg = plugin.config();
        var maxHp = e.getEntity().getAttribute(Attribute.MAX_HEALTH);
        double mobHp = maxHp == null ? 10 : maxHp.getValue();
        // 가까운 파티원과 똑같이 나눈다. 함께한 사람이 많을수록 전체 보상이 조금 늘어난다.
        var group = plugin.parties().shareGroup(killer, e.getEntity().getLocation());
        double share = (1 + cfg.party().shareBonus() * (group.size() - 1)) / group.size();
        long exp = Math.round(mobHp * cfg.expPerMobHealth() * share);
        long gold = Math.round(cfg.mobGold().of(mobHp) * share);
        for (var p : group) {
            var pp = plugin.profiles().get(p);
            if (pp == null) continue;
            if (gold > 0) pp.addGold(gold);
            grantExp(p, exp);
            plugin.abilities().train(p, exp);
            junk(p, e.getEntity());
        }
    }

    /** 몬스터의 잡템: 함께한 사람마다 따로 굴리고, 쓰러진 자리에 떨어진 것은 그 사람만 주울 수 있다 */
    private void junk(Player p, org.bukkit.entity.Entity dead) {
        var id = Mobs.idOf(dead);
        var def = id == null ? null : plugin.dungeonConfig().mobs().get(id);
        if (def == null) return;
        for (var drop : def.drops()) {
            var part = plugin.gearConfig().parts().get(drop.id());
            if (part == null || java.util.concurrent.ThreadLocalRandom.current().nextDouble() >= drop.chance()) continue;
            dead.getWorld().dropItemNaturally(dead.getLocation().add(0, 0.6, 0), plugin.weapons().part(part, drop.amount()), i -> {
                i.setOwner(p.getUniqueId());
                i.setPickupDelay(12);
            });
        }
    }

    /** 경험치 지급 + 레벨업 알림/능력치 갱신 */
    public void grantExp(Player killer, long exp) {
        var profile = plugin.profiles().get(killer);
        if (profile == null) return;
        var cfg = plugin.config();
        int cap = plugin.progress().levelCap();
        boolean wasCapped = profile.level() >= cap;
        int gained = profile.addExp(exp, cfg.leveling(), cap);
        if (gained > 0) {
            killer.sendMessage(cfg.message("level-up", ph("level", profile.level())));
            plugin.hud().notice(killer, cfg.message("level-up", ph("level", profile.level())), 4);
            plugin.sprites().play(killer.getLocation().add(0, killer.getHeight() + 0.9, 0), "xp-bar-level-up", 2.2, 1, null);
            killer.playSound(killer.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
            plugin.profiles().applyAttributes(killer);
            if (!killer.isDead()) { // 레벨이 오르면 체력과 배고픔이 가득 찬다
                killer.setHealth(killer.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
                killer.setFoodLevel(20);
            }
        }
        if (!wasCapped && profile.level() >= cap) {
            killer.sendMessage(cfg.message("level-capped", ph("cap", cap)));
            var next = plugin.progress().next();
            if (next != null) killer.sendMessage(cfg.message("cap-next", ph("name", plugin.dungeonConfig().dungeons().get(next.getKey()).name()), ph("cap", next.getValue())));
        }
    }
}
