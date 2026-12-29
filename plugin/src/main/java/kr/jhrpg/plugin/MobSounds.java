package kr.jhrpg.plugin;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import org.bukkit.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.*;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 몬스터의 목소리. 몸은 바닐라 좀비나 해골이라도 그 소리는 끄고, dungeons.yml 의 sounds 에 적은 소리를 대신 낸다.
 * 몬스터가 월드에 들어올 때 싸우는 버릇(MobTricks)도 여기서 붙인다.
 */
final class MobSounds implements Listener {
    /** 소리 한 겹. pitch 는 0.5(낮게) ~ 2(높게) */
    private record Layer(Sound sound, float pitch, float volume) {}

    /** 한 종류가 내는 소리. 때마다 여러 겹을 함께 낸다. 비어 있으면 소리가 없다 */
    record Voice(List<Layer> idle, List<Layer> hurt, List<Layer> death, List<Layer> attack, List<Layer> step) {}

    private static final int PERIOD = 4, HEAR = 18, IDLE_MIN = 6000, IDLE_MAX = 15000, HURT_GAP = 350;

    private static final class Body {
        final Mob mob;
        final DungeonConfig.MobDef def;
        Location last;
        double walked;
        long idleAt = System.currentTimeMillis() + ThreadLocalRandom.current().nextInt(1500, IDLE_MAX), hurtAt;

        Body(Mob mob, DungeonConfig.MobDef def) {
            this.mob = mob;
            this.def = def;
            this.last = mob.getLocation();
        }
    }

    private final JhRpgPlugin plugin;
    private final Map<UUID, Body> bodies = new HashMap<>();

    MobSounds(JhRpgPlugin plugin) { this.plugin = plugin; }

    void start() { Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> tick(), PERIOD, PERIOD); }

    // ── 설정 ──

    /** "소리 높낮이 크기" 를 + 로 잇는다. 높낮이와 크기는 빼면 1 */
    static Map<String, Voice> load(ConfigurationSection c) {
        var out = new HashMap<String, Voice>();
        for (var id : c.getKeys(false)) {
            var where = "dungeons.yml: sounds." + id;
            var s = c.getConfigurationSection(id);
            out.put(id, new Voice(layers(s, "idle", where), layers(s, "hurt", where), layers(s, "death", where), layers(s, "attack", where), layers(s, "step", where)));
        }
        return out;
    }

    private static List<Layer> layers(ConfigurationSection s, String when, String where) {
        var text = s.getString(when, "").trim();
        if (text.isEmpty()) return List.of();
        var out = new ArrayList<Layer>();
        for (var part : text.split("\\s*\\+\\s*")) {
            var a = part.split("\\s+");
            var sound = Registry.SOUND_EVENT.get(NamespacedKey.minecraft(a[0]));
            if (sound == null) throw new IllegalArgumentException(where + "." + when + " 에 없는 소리: " + a[0]);
            out.add(new Layer(sound, a.length > 1 ? Float.parseFloat(a[1]) : 1, a.length > 2 ? Float.parseFloat(a[2]) : 1));
        }
        return List.copyOf(out);
    }

    // ── 소리 ──

    /** 같은 소리가 되풀이되지 않게 높낮이를 조금씩 흔든다. 보스는 멀리까지 들린다 */
    private static void play(Body b, List<Layer> layers) {
        float shake = ThreadLocalRandom.current().nextFloat(0.93f, 1.07f), loud = b.def.boss() == null ? 0.8f : 1.6f;
        for (var l : layers) b.mob.getWorld().playSound(b.mob.getLocation(), l.sound, SoundCategory.HOSTILE, l.volume * loud, Math.clamp(l.pitch * shake, 0.5f, 2f));
    }

    private void tick() {
        long now = System.currentTimeMillis();
        for (var b : bodies.values()) {
            if (b.mob.isDead()) continue;
            var at = b.mob.getLocation();
            double moved = at.getWorld() == b.last.getWorld() ? Math.hypot(at.getX() - b.last.getX(), at.getZ() - b.last.getZ()) : 0;
            b.last = at;
            if (moved < 3 && b.mob.isOnGround()) b.walked += moved; // 순간이동은 걸음이 아니다
            if (b.walked > 1.7 * b.def.scale()) {
                b.walked = 0;
                play(b, b.def.sound().step);
            }
            if (now < b.idleAt) continue;
            b.idleAt = now + ThreadLocalRandom.current().nextInt(IDLE_MIN, IDLE_MAX);
            if (b.mob.hasAI() && at.getWorld().getPlayers().stream().anyMatch(p -> p.getLocation().distanceSquared(at) < HEAR * HEAR)) play(b, b.def.sound().idle);
        }
    }

    @EventHandler
    public void onAdd(EntityAddToWorldEvent e) {
        var id = Mobs.idOf(e.getEntity());
        var def = id == null ? null : plugin.dungeonConfig().mobs().get(id);
        if (def == null || !(e.getEntity() instanceof Mob mob)) return;
        if (def.trick() != null && mob.hasAI()) MobTricks.teach(plugin, mob, def.trick());
        if (def.sound() == null) return;
        mob.setSilent(true);
        bodies.put(mob.getUniqueId(), new Body(mob, def));
    }

    @EventHandler
    public void onRemove(EntityRemoveFromWorldEvent e) { bodies.remove(e.getEntity().getUniqueId()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        var b = bodies.get(e.getEntity().getUniqueId());
        long now = System.currentTimeMillis();
        if (b == null || now < b.hurtAt || e.getFinalDamage() >= b.mob.getHealth()) return; // 쓰러질 때는 onDeath 만
        b.hurtAt = now + HURT_GAP;
        play(b, b.def.sound().hurt);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent e) {
        var b = bodies.get(e.getEntity().getUniqueId());
        if (b != null) play(b, b.def.sound().death);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onHit(EntityDamageByEntityEvent e) { if (e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK) attack(e.getDamager().getUniqueId()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) { attack(e.getEntity().getUniqueId()); }

    private void attack(UUID id) {
        var b = bodies.get(id);
        if (b != null) play(b, b.def.sound().attack);
    }
}
