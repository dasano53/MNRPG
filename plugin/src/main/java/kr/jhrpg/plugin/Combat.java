package kr.jhrpg.plugin;

import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;

/** 평타/스킬 데미지 계산과 처치 경험치. */
public final class Combat implements Listener {
    private final JhRpgPlugin plugin;
    private final NamespacedKey arrowDamageKey;
    /** 스킬이 직접 넣는 데미지는 평타 계산을 다시 거치지 않게 표시 */
    private boolean applyingSkillDamage;
    private boolean swingFlip;
    /** 무적기: 플레이어 → 무적이 끝나는 시각(ms) */
    private final Map<UUID, Long> invulnUntil = new ConcurrentHashMap<>();
    /** 방호: 플레이어 → (감소 비율, 끝나는 시각) */
    private record Guard(double reduction, long until) {}
    private final Map<UUID, Guard> guards = new ConcurrentHashMap<>();

    public Combat(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.arrowDamageKey = new NamespacedKey(plugin, "skill_damage");
    }

    public void skillDamage(Player source, LivingEntity target, double damage) {
        applyingSkillDamage = true;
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

    /** 플레이어가 받는 피해: 무적기면 무효, 방호면 감소 */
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
        var defense = plugin.gear().stats(p).defense();
        if (defense > 0) e.setDamage(e.getDamage() * (1 - defense));
        var guard = guards.get(p.getUniqueId());
        if (guard != null) {
            if (guard.until() > now) e.setDamage(e.getDamage() * (1 - guard.reduction()));
            else guards.remove(p.getUniqueId());
        }
    }

    public void tagSkillArrow(AbstractArrow arrow, double damage) {
        arrow.getPersistentDataContainer().set(arrowDamageKey, PersistentDataType.DOUBLE, damage);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (applyingSkillDamage) return;

        // 스킬 화살
        if (e.getDamager() instanceof AbstractArrow arrow) {
            var tagged = arrow.getPersistentDataContainer().get(arrowDamageKey, PersistentDataType.DOUBLE);
            if (tagged != null) e.setDamage(tagged);
            return;
        }

        // RPG 무기 평타
        if (!(e.getDamager() instanceof Player p) || e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return;
        var weapon = plugin.weapons().held(p);
        var profile = plugin.profiles().get(p);
        if (weapon == null || profile == null) return;
        var cfg = plugin.config();
        var bonus = plugin.weapons().bonus(p.getInventory().getItemInMainHand());
        var gear = plugin.gear().stats(p);
        double damage = cfg.weapons().get(weapon).damage() * cfg.formula().attackMultiplier(profile)
                * (1 + bonus.attack() + gear.attack()) * Math.max(0.2, p.getAttackCooldown());
        if (ThreadLocalRandom.current().nextDouble() < cfg.formula().critChance(profile) + bonus.crit() + gear.crit()) {
            damage *= cfg.formula().critMultiplier();
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 1f);
            plugin.sprites().play(e.getEntity().getLocation().add(0, e.getEntity().getHeight() + 0.6, 0), "crit-star-number", 1.3, 1, null);
        }
        e.setDamage(damage);
        // 평타 베기 궤적: 휘두를 때마다 기울기를 번갈아
        swingFlip = !swingFlip;
        plugin.effects().slash(Effects.inFront(p, 0.4, 1.3), p.getYaw(), swingFlip ? 0.9f : -0.9f,
                1.9, cfg.weapons().get(weapon).color(), 120, 3, 4);
    }

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        var killer = e.getEntity().getKiller();
        if (killer == null || e.getEntity() instanceof Player) return;
        var profile = plugin.profiles().get(killer);
        if (profile == null) return;
        var cfg = plugin.config();
        var maxHp = e.getEntity().getAttribute(Attribute.MAX_HEALTH);
        double mobHp = maxHp == null ? 10 : maxHp.getValue();
        // 가까운 파티원과 똑같이 나눈다. 함께한 사람이 많을수록 전체 보상이 조금 늘어난다.
        var group = plugin.parties().shareGroup(killer, e.getEntity().getLocation());
        double share = (1 + cfg.party().shareBonus() * (group.size() - 1)) / group.size();
        long exp = Math.round(mobHp * cfg.expPerMobHealth() * share);
        long gold = Math.round(mobHp * cfg.goldPerMobHealth() * share);
        for (var p : group) {
            var pp = plugin.profiles().get(p);
            if (pp == null) continue;
            if (gold > 0) pp.addGold(gold);
            grantExp(p, exp);
        }
    }

    /** 경험치 지급 + 레벨업 알림/능력치 갱신 */
    public void grantExp(Player killer, long exp) {
        var profile = plugin.profiles().get(killer);
        if (profile == null) return;
        var cfg = plugin.config();
        boolean wasCapped = profile.level() >= cfg.levelCap();
        int gained = profile.addExp(exp, cfg.leveling(), cfg.levelCap());
        if (gained > 0) {
            killer.sendMessage(cfg.message("level-up", ph("level", profile.level())));
            plugin.hud().notice(killer, cfg.message("level-up", ph("level", profile.level())), 4);
            plugin.sprites().play(killer.getLocation().add(0, killer.getHeight() + 0.9, 0), "xp-bar-level-up", 2.2, 1, null);
            killer.playSound(killer.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
            plugin.profiles().applyAttributes(killer);
        }
        if (!wasCapped && profile.level() >= cfg.levelCap()) {
            killer.sendMessage(cfg.message("level-capped", ph("cap", cfg.levelCap())));
        }
    }
}
