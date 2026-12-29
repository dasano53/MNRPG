package kr.jhrpg.plugin;

import kr.jhrpg.plugin.DungeonConfig.MobDef;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRemoveEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 일반 몬스터의 3D 모델(dungeons.yml 의 mobs.<id>.model)과 평타 베기 궤적(slash 색). 보스는 Boss 가 직접 다룬다.
 * 모델에 있어야 하는 동작: idle, walk (BetterModel 이 알아서 재생) / spawn, attack, death (여기서 재생)
 */
final class MobModels implements Listener {
    private final JhRpgPlugin plugin;
    private final Map<UUID, FxModels.Animator> models = new ConcurrentHashMap<>();

    MobModels(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    void attach(LivingEntity e, MobDef def) {
        if (def.model() == null || def.boss() != null) return;
        var anim = plugin.fxModels().attach(e, def.model());
        models.put(e.getUniqueId(), anim);
        anim.play("spawn");
        e.getWorld().spawnParticle(Particle.LARGE_SMOKE, e.getLocation().add(0, 0.3, 0), 14, 0.4, 0.2, 0.4, 0.02);
    }

    void play(LivingEntity e, String name) {
        var anim = models.get(e.getUniqueId());
        if (anim != null) anim.play(name);
    }

    /** 막히거나 무적이어도 휘두른 것은 보이도록 취소된 피해도 받는다 */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onAttack(EntityDamageByEntityEvent e) {
        var anim = models.get(e.getDamager().getUniqueId());
        if (anim != null) anim.play("attack");
        if (e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK && e.getDamager() instanceof LivingEntity mob) slash(mob, e.getEntity());
    }

    /** 모델의 attack 동작에서 칼이 내려오는 순간에 맞춰 맞은 대상 쪽으로 옅은 궤적을 그린다 */
    private void slash(LivingEntity mob, Entity victim) {
        var id = Mobs.idOf(mob);
        var def = id == null ? null : plugin.dungeonConfig().mobs().get(id);
        if (def == null || def.boss() != null) return;
        var to = victim.getLocation().toVector().subtract(mob.getLocation().toVector()).setY(0);
        if (to.lengthSquared() < 1e-4) return;
        var at = mob.getLocation().setDirection(to);
        at.add(to.normalize().multiply(0.5)).add(0, mob.getHeight() * 0.6, 0);
        float roll = ThreadLocalRandom.current().nextBoolean() ? 0.7f : -0.7f;
        mob.getScheduler().runDelayed(plugin, t -> plugin.effects().mobSlash(at, at.getYaw(), roll, 2.0 * def.scale(), def.slashColor()), null, 2L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent e) {
        var anim = models.get(e.getEntity().getUniqueId());
        if (anim != null) anim.play("death");
    }

    /** 몬스터가 사라져도 BetterModel 모델은 남으므로 직접 치운다 */
    @EventHandler
    public void onRemove(EntityRemoveEvent e) {
        var anim = models.remove(e.getEntity().getUniqueId());
        if (anim != null) anim.close();
    }
}
