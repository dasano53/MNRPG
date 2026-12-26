package kr.jhrpg.plugin;

import kr.jhrpg.plugin.DungeonConfig.FieldDef;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;

/**
 * 사냥터: 본 월드의 원형 구역마다 설정된 몬스터를 채워 둔다.
 * - 근처(반경+24)에 플레이어가 있을 때만 respawn 초마다 한 마리씩, max-mobs 까지
 * - 아무도 없으면 남은 몬스터를 치운다 (쌓이지 않게)
 * - 처치 시 바닐라 드롭 대신 사냥터 드롭표 (경험치·골드는 Combat 이 체력 기준으로 준다)
 */
final class Fields implements Listener {
    private static final int NEAR = 24, MIN_PLAYER_DIST = 6;

    private final JhRpgPlugin plugin;
    private final NamespacedKey fieldKey;
    private final Map<String, Set<UUID>> mobs = new HashMap<>();
    private final Map<String, Long> nextSpawn = new HashMap<>();
    private final Map<UUID, String> inField = new HashMap<>();
    private final Map<UUID, Long> warned = new HashMap<>();

    Fields(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.fieldKey = new NamespacedKey(plugin, "field");
    }

    void start() {
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> tick(), 20, 20);
    }

    /** 지금 서 있는 사냥터. 없으면 null */
    DungeonConfig.FieldDef here(Player p) {
        var id = inField.get(p.getUniqueId());
        return id == null ? null : plugin.dungeonConfig().fields().get(id);
    }

    private void tick() {
        var fields = plugin.dungeonConfig().fields();
        long now = System.currentTimeMillis();
        for (var f : fields.values()) {
            var world = Bukkit.getWorld(f.world());
            if (world == null) continue;
            var alive = mobs.computeIfAbsent(f.id(), k -> new HashSet<>());
            alive.removeIf(id -> {
                var e = Bukkit.getEntity(id);
                return e == null || !e.isValid();
            });
            var near = world.getPlayers().stream()
                    .filter(p -> p.getGameMode() != GameMode.SPECTATOR && !p.isDead() && dist(p.getLocation(), f) <= f.radius() + NEAR)
                    .toList();
            if (near.isEmpty()) {
                removeAll(alive);
                continue;
            }
            if (alive.size() < f.maxMobs() && now >= nextSpawn.getOrDefault(f.id(), 0L)) {
                nextSpawn.put(f.id(), now + (long) (f.respawnSec() * 1000));
                spawnOne(f, world, near, alive);
            }
        }
        // 구역에 들어서면 이름 알림
        for (var p : Bukkit.getOnlinePlayers()) {
            var here = fields.values().stream()
                    .filter(f -> f.world().equals(p.getWorld().getName()) && dist(p.getLocation(), f) <= f.radius())
                    .findFirst().orElse(null);
            var before = inField.get(p.getUniqueId());
            if (here != null && !plugin.story().fieldOpen(p, here.id())) { // 순간이동 등으로 이미 안에 들어온 사람은 밖으로
                if (walks(p)) turnBack(p, here);
                here = null;
            }
            var id = here == null ? null : here.id();
            if (Objects.equals(before, id)) continue;
            if (id == null) inField.remove(p.getUniqueId());
            else {
                inField.put(p.getUniqueId(), id);
                plugin.hud().notice(p, plugin.config().message("field-enter", ph("name", here.name()), ph("level", here.level())), 3);
            }
        }
    }

    private static boolean walks(Player p) { return !p.isDead() && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE); }

    /** 이야기에서 아직 열리지 않은 사냥터에는 걸어 들어갈 수 없다 */
    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!e.hasChangedBlock() || !walks(e.getPlayer())) return;
        var p = e.getPlayer();
        for (var f : plugin.dungeonConfig().fields().values()) {
            if (!f.world().equals(p.getWorld().getName()) || dist(e.getTo(), f) > f.radius() || dist(e.getFrom(), f) <= f.radius() || plugin.story().fieldOpen(p, f.id())) continue;
            e.setCancelled(true);
            blocked(p, f);
            var out = p.getLocation().toVector().subtract(new Vector(f.x() + 0.5, p.getY(), f.z() + 0.5)).setY(0).normalize();
            p.setVelocity(out.multiply(0.7).setY(0.25));
            return;
        }
    }

    private void turnBack(Player p, FieldDef f) {
        var out = p.getLocation().toVector().subtract(new Vector(f.x() + 0.5, p.getY(), f.z() + 0.5)).setY(0);
        if (out.lengthSquared() < 1) out = new Vector(1, 0, 0);
        out.normalize().multiply(f.radius() + 4);
        var at = ground(p.getWorld(), f.x() + out.getBlockX(), f.z() + out.getBlockZ()).getLocation().add(0.5, 1, 0.5);
        at.setYaw(p.getYaw());
        p.teleportAsync(at);
        blocked(p, f);
    }

    private void blocked(Player p, FieldDef f) {
        long now = System.currentTimeMillis();
        if (now < warned.getOrDefault(p.getUniqueId(), 0L)) return;
        warned.put(p.getUniqueId(), now + 4000);
        int no = plugin.story().chapterOfField(f.id()).no();
        plugin.hud().notice(p, Component.text(f.name(), NamedTextColor.RED).append(Component.text("  이야기 제" + no + "장에서 열립니다", NamedTextColor.GRAY)), 3);
        p.playSound(p.getLocation(), Sound.BLOCK_CHAIN_PLACE, 1f, 0.6f);
    }

    private void spawnOne(FieldDef f, World world, List<Player> near, Set<UUID> alive) {
        var rnd = ThreadLocalRandom.current();
        for (int attempt = 0; attempt < 8; attempt++) {
            double a = rnd.nextDouble(Math.PI * 2), r = Math.sqrt(rnd.nextDouble()) * f.radius();
            int x = f.x() + (int) Math.round(Math.cos(a) * r), z = f.z() + (int) Math.round(Math.sin(a) * r);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
            var ground = ground(world, x, z);
            if (!ground.getType().isSolid() || Tag.LOGS.isTagged(ground.getType())) continue; // 물과 나무줄기 위는 건너뜀
            var at = ground.getLocation().add(0.5, 1, 0.5);
            at.setYaw(rnd.nextFloat() * 360);
            if (near.stream().anyMatch(p -> p.getWorld() == world && p.getLocation().distanceSquared(at) < MIN_PLAYER_DIST * MIN_PLAYER_DIST)) continue;
            var def = plugin.dungeonConfig().mobs().get(pick(f, rnd));
            var e = Mobs.spawn(def, at, ent -> ent.getPersistentDataContainer().set(fieldKey, PersistentDataType.STRING, f.id()));
            alive.add(e.getUniqueId());
            plugin.mobModels().attach(e, def);
            return;
        }
    }

    /** 나뭇잎 아래의 땅. 숲에서도 나무 밑에 자리를 잡는다 */
    private static org.bukkit.block.Block ground(World world, int x, int z) { return world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES); }

    private static String pick(FieldDef f, Random rnd) {
        int roll = rnd.nextInt(f.totalWeight());
        for (var s : f.spawns()) {
            roll -= s.weight();
            if (roll < 0) return s.mob();
        }
        return f.spawns().getLast().mob();
    }

    private static double dist(Location l, FieldDef f) {
        double dx = l.getX() - f.x(), dz = l.getZ() - f.z();
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static void removeAll(Set<UUID> ids) {
        for (var id : ids) {
            var e = Bukkit.getEntity(id);
            if (e != null) e.remove();
        }
        ids.clear();
    }

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        var id = e.getEntity().getPersistentDataContainer().get(fieldKey, PersistentDataType.STRING);
        if (id == null) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        var set = mobs.get(id);
        if (set != null) set.remove(e.getEntity().getUniqueId());
        var f = plugin.dungeonConfig().fields().get(id);
        var killer = e.getEntity().getKiller();
        if (f == null || killer == null) return;
        var got = Mobs.rollDrops(plugin, killer, f.drops());
        if (!got.isEmpty()) killer.sendMessage(plugin.config().message("field-loot", ph("list", String.join(", ", got))));
    }

    /** 사냥터 몬스터는 물에 빠져도 드라운드 등으로 바뀌지 않는다 (바뀌면 사냥터 표시가 사라진다) */
    @EventHandler(ignoreCancelled = true)
    public void onTransform(EntityTransformEvent e) {
        if (e.getEntity().getPersistentDataContainer().has(fieldKey)) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        inField.remove(e.getPlayer().getUniqueId());
        warned.remove(e.getPlayer().getUniqueId());
    }

    /** 서버 종료 시 사냥터 몬스터 정리 */
    void shutdown() {
        mobs.values().forEach(Fields::removeAll);
    }
}
