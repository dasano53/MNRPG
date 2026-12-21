package kr.jhrpg.plugin;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import kr.jhrpg.plugin.DungeonConfig.DungeonDef;
import kr.jhrpg.plugin.DungeonConfig.MobDef;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;

/**
 * 던전 진행: 입장 → 카운트다운 → 웨이브 → 보스 → 보상 → 귀환.
 * 던전마다 동시에 한 판(Run)만 돌고, 같은 던전에 들어온 사람은 그 판에 합류한다.
 * 던전 월드(jh_dungeon)는 빈 월드로 만들고 경기장은 코드로 짓는다.
 */
public final class Dungeons implements Listener, TabExecutor {
    static final String WORLD = "jh_dungeon";
    private static final int FLOOR_Y = 64, RADIUS = 16;
    private static final Material MARKER = Material.CHISELED_POLISHED_BLACKSTONE;

    private final JhRpgPlugin plugin;
    private final NamespacedKey runKey, mobKey;
    private final Map<String, Run> runs = new HashMap<>();
    private final Map<UUID, Run> byPlayer = new HashMap<>();

    enum Phase { COUNTDOWN, WAVE, BOSS, CLEAR }

    final class Run {
        final DungeonDef def;
        final Set<UUID> players = new LinkedHashSet<>();
        final Map<UUID, Location> returns = new HashMap<>();
        final Set<UUID> mobs = new HashSet<>();
        Phase phase = Phase.COUNTDOWN;
        boolean closed;
        int wave = -1;
        Boss boss;
        final List<ScheduledTask> tasks = new ArrayList<>();

        Run(DungeonDef def) {
            this.def = def;
        }

        List<Player> online() {
            return players.stream().map(Bukkit::getPlayer).filter(Objects::nonNull).toList();
        }

        void notice(Component text, double seconds) {
            for (var p : online()) plugin.hud().notice(p, text, seconds);
        }
    }

    public Dungeons(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.runKey = new NamespacedKey(plugin, "dungeon_run");
        this.mobKey = new NamespacedKey(plugin, "dungeon_mob");
    }

    private DungeonConfig cfg() {
        return plugin.dungeonConfig();
    }

    // ── 명령 ──

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("플레이어만 쓸 수 있습니다.");
            return true;
        }
        var msg = plugin.config();
        var sub = args.length == 0 ? "" : args[0];
        switch (sub) {
            case "입장", "enter" -> {
                if (args.length < 2) {
                    p.sendMessage(Component.text("사용법: /던전 입장 <id>", NamedTextColor.RED));
                    return true;
                }
                enter(p, args[1]);
            }
            case "퇴장", "leave" -> {
                if (!byPlayer.containsKey(p.getUniqueId())) p.sendMessage(msg.message("dungeon-not-in"));
                else leave(p, true);
            }
            default -> {
                p.sendMessage(msg.message("dungeon-list-header"));
                for (var d : cfg().dungeons().values()) {
                    p.sendMessage(msg.message("dungeon-list-entry", ph("name", d.name()), ph("level", d.minLevel()), ph("id", d.id())));
                }
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) return List.of("입장", "퇴장");
        if (args.length == 2 && args[0].equals("입장")) return List.copyOf(cfg().dungeons().keySet());
        return List.of();
    }

    // ── 입장/퇴장 ──

    public void enter(Player p, String id) {
        var msg = plugin.config();
        var def = cfg().dungeons().get(id);
        if (def == null) {
            p.sendMessage(msg.message("dungeon-unknown", ph("id", id)));
            return;
        }
        if (byPlayer.containsKey(p.getUniqueId())) {
            p.sendMessage(msg.message("dungeon-already"));
            return;
        }
        var profile = plugin.profiles().get(p);
        if (profile == null || profile.level() < def.minLevel()) {
            p.sendMessage(msg.message("dungeon-level", ph("name", def.name()), ph("level", def.minLevel())));
            return;
        }
        var run = runs.get(id);
        if (run != null && run.phase == Phase.CLEAR) {
            p.sendMessage(msg.message("dungeon-busy"));
            return;
        }
        boolean fresh = run == null;
        if (fresh) {
            run = new Run(def);
            runs.put(id, run);
        }
        run.players.add(p.getUniqueId());
        run.returns.put(p.getUniqueId(), p.getLocation());
        byPlayer.put(p.getUniqueId(), run);
        p.teleportAsync(playerSpawn(def));
        p.sendMessage(msg.message("dungeon-enter", ph("name", def.name())));
        if (run.boss != null) run.boss.showBar(p);
        if (fresh) startCountdown(run);
    }

    /** 판에서 뺀다. teleport 면 들어오기 전 자리로 돌려보낸다. */
    public void leave(Player p, boolean teleport) {
        var run = byPlayer.remove(p.getUniqueId());
        if (run == null) return;
        run.players.remove(p.getUniqueId());
        var back = run.returns.remove(p.getUniqueId());
        if (run.boss != null) run.boss.hideBar(p);
        plugin.hud().hideNotice(p);
        if (teleport) {
            p.teleportAsync(back != null ? back : mainSpawn());
            p.sendMessage(plugin.config().message("dungeon-left"));
        }
        if (run.players.isEmpty()) reset(run);
    }

    /** 남은 일반 몬스터(소환된 부하 포함)를 없앤다 */
    private void removeMobs(Run run) {
        for (var id : run.mobs) {
            var e = Bukkit.getEntity(id);
            if (e != null) e.remove();
        }
        run.mobs.clear();
    }

    /** 판을 정리한다: 몬스터·보스 제거, 예약 작업 취소 */
    private void reset(Run run) {
        if (run.closed) return;
        run.closed = true;
        run.tasks.forEach(ScheduledTask::cancel);
        run.tasks.clear();
        if (run.boss != null) run.boss.remove();
        removeMobs(run);
        for (var id : List.copyOf(run.players)) {
            var p = Bukkit.getPlayer(id);
            if (p != null) leave(p, true);
        }
        runs.remove(run.def.id(), run);
    }

    public void shutdown() {
        for (var run : List.copyOf(runs.values())) reset(run);
    }

    // ── 진행 ──

    private void startCountdown(Run run) {
        int[] left = {run.def.countdownSec()};
        run.tasks.add(Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> {
            if (left[0] <= 0) {
                t.cancel();
                nextWave(run);
                return;
            }
            run.notice(plugin.config().message("dungeon-countdown", ph("name", run.def.name()), ph("sec", left[0])), 1.2);
            for (var p : run.online()) p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1.2f);
            left[0]--;
        }, 20L, 20L));
    }

    private void nextWave(Run run) {
        if (run.closed) return;
        run.wave++;
        var waves = run.def.waves();
        if (run.wave >= waves.size()) {
            spawnBoss(run);
            return;
        }
        run.phase = Phase.WAVE;
        run.notice(plugin.config().message("dungeon-wave", ph("wave", run.wave + 1), ph("total", waves.size())), 3);
        for (var p : run.online()) p.playSound(p.getLocation(), Sound.EVENT_RAID_HORN, 0.7f, 1.2f);
        var rnd = ThreadLocalRandom.current();
        for (var entry : waves.get(run.wave)) {
            var def = cfg().mobs().get(entry.mob());
            for (int i = 0; i < entry.count(); i++) {
                double a = rnd.nextDouble(Math.PI * 2);
                var at = arenaCenter(run.def).add(Math.cos(a) * 10, 1, Math.sin(a) * 10 - 2);
                spawnMob(run, def, at);
            }
        }
    }

    private void spawnBoss(Run run) {
        run.phase = Phase.BOSS;
        var def = cfg().mobs().get(run.def.boss());
        var at = arenaCenter(run.def).add(0.5, 1, -6.5);
        at.setYaw(0);
        at.getWorld().strikeLightningEffect(at);
        var entity = spawnMob(run, def, at);
        run.boss = new Boss(plugin, this, run, entity, def);
        run.notice(plugin.config().message("dungeon-boss", ph("boss", def.name())), 4);
        for (var p : run.online()) {
            run.boss.showBar(p);
            p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.6f, 0.7f);
        }
    }

    LivingEntity spawnMob(Run run, MobDef def, Location at) {
        @SuppressWarnings("unchecked")
        var cls = (Class<? extends LivingEntity>) def.type().getEntityClass();
        var e = at.getWorld().spawn(at, cls, ent -> {
            ent.customName(Component.text(def.name(), def.boss() != null ? NamedTextColor.DARK_RED : NamedTextColor.RED));
            ent.setCustomNameVisible(def.boss() == null);
            setBase(ent, Attribute.MAX_HEALTH, def.hp());
            ent.setHealth(def.hp());
            setBase(ent, Attribute.ATTACK_DAMAGE, def.damage());
            setBase(ent, Attribute.MOVEMENT_SPEED, def.speed());
            setBase(ent, Attribute.FOLLOW_RANGE, 48);
            if (def.scale() != 1) setBase(ent, Attribute.SCALE, def.scale());
            if (def.boss() != null) setBase(ent, Attribute.KNOCKBACK_RESISTANCE, 0.9);
            ent.setRemoveWhenFarAway(false);
            ent.setPersistent(false);
            ent.setCanPickupItems(false);
            if (ent instanceof Zombie z) {
                z.setAdult();
                z.setShouldBurnInDay(false);
            }
            if (ent instanceof AbstractSkeleton s) s.setShouldBurnInDay(false);
            if (ent instanceof Mob mob && mob.getEquipment() != null) {
                var eq = mob.getEquipment();
                if (ent instanceof Zombie) eq.clear();
                for (var slot : org.bukkit.inventory.EquipmentSlot.values()) {
                    if (slot != org.bukkit.inventory.EquipmentSlot.BODY && slot != org.bukkit.inventory.EquipmentSlot.SADDLE) eq.setDropChance(slot, 0f);
                }
            }
            var pdc = ent.getPersistentDataContainer();
            pdc.set(runKey, PersistentDataType.STRING, run.def.id());
            pdc.set(mobKey, PersistentDataType.STRING, def.id());
        });
        run.mobs.add(e.getUniqueId());
        if (e instanceof Mob mob) mob.setTarget(nearest(run, e.getLocation()));
        return e;
    }

    private static void setBase(LivingEntity e, Attribute a, double v) {
        var inst = e.getAttribute(a);
        if (inst != null) inst.setBaseValue(v);
    }

    Player nearest(Run run, Location from) {
        Player best = null;
        double bestD = Double.MAX_VALUE;
        for (var p : run.online()) {
            if (p.isDead() || !p.getWorld().equals(from.getWorld())) continue;
            double d = p.getLocation().distanceSquared(from);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    private void clear(Run run) {
        run.phase = Phase.CLEAR;
        removeMobs(run);
        run.notice(plugin.config().message("dungeon-clear"), 6);
        for (var p : run.online()) {
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
            giveRewards(p, run.def);
        }
        run.tasks.add(Bukkit.getGlobalRegionScheduler().runDelayed(plugin, t -> reset(run), 20L * 8));
    }

    private void giveRewards(Player p, DungeonDef def) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        var r = def.rewards();
        var got = new ArrayList<String>();
        if (r.gold() > 0) {
            profile.addGold(r.gold());
            got.add(r.gold() + "G");
        }
        if (r.exp() > 0) {
            plugin.combat().grantExp(p, r.exp());
            got.add("경험치 " + r.exp());
        }
        var rnd = ThreadLocalRandom.current();
        for (var drop : r.drops()) {
            if (rnd.nextDouble() >= drop.chance()) continue;
            ItemStack item;
            String label;
            if (drop.item().equals("protect_scroll")) {
                item = plugin.enhanceGui().protectScroll(drop.amount());
                label = "장비 보호권 x" + drop.amount();
            } else {
                var pool = plugin.config().skillById().values().stream().filter(s -> s.grade() == drop.grade()).toList();
                if (pool.isEmpty()) continue;
                var skill = pool.get(rnd.nextInt(pool.size()));
                item = plugin.skills().card(skill);
                item.setAmount(drop.amount());
                label = "[" + drop.grade().displayName + "] " + skill.name() + " 권능 카드";
            }
            for (var left : p.getInventory().addItem(item).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
            got.add(label);
        }
        p.sendMessage(plugin.config().message("dungeon-reward", ph("list", String.join(", ", got))));
    }

    // ── 이벤트 ──

    @EventHandler
    public void onMobDeath(EntityDeathEvent e) {
        var id = e.getEntity().getPersistentDataContainer().get(runKey, PersistentDataType.STRING);
        if (id == null) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        var run = runs.get(id);
        if (run == null || !run.mobs.remove(e.getEntity().getUniqueId())) return;
        if (run.boss != null && run.boss.is(e.getEntity())) {
            run.boss.onDeath();
            clear(run);
            return;
        }
        if (run.phase == Phase.WAVE && run.mobs.isEmpty()) {
            run.tasks.add(Bukkit.getGlobalRegionScheduler().runDelayed(plugin, t -> nextWave(run), 40L));
        }
    }

    /** 던전 몬스터는 참가자만 노린다 (서로 싸우지 않게) */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetEvent e) {
        if (e.getTarget() == null || !e.getEntity().getPersistentDataContainer().has(runKey)) return;
        if (!(e.getTarget() instanceof Player)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCombust(EntityCombustEvent e) {
        if (e.getEntity().getPersistentDataContainer().has(runKey)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent e) {
        var p = e.getPlayer();
        var run = byPlayer.get(p.getUniqueId());
        if (run == null) return;
        var back = run.returns.get(p.getUniqueId());
        if (back != null) e.setRespawnLocation(back);
        leave(p, false);
        p.sendMessage(plugin.config().message("dungeon-fallen"));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        leave(e.getPlayer(), true);
    }

    /** 판 밖에서 던전 월드에 접속하면(서버가 꺼졌다 켜진 경우 등) 본 월드로 보낸다 */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        var p = e.getPlayer();
        if (p.getWorld().getName().equals(WORLD) && !byPlayer.containsKey(p.getUniqueId())) p.teleportAsync(mainSpawn());
    }

    // ── 월드·경기장 ──

    private static Location mainSpawn() {
        return Bukkit.getWorlds().getFirst().getSpawnLocation();
    }

    World world() {
        var w = Bukkit.getWorld(WORLD);
        if (w == null) {
            w = new WorldCreator(WORLD).generator(new ChunkGenerator() {}).generateStructures(false).createWorld();
            w.setGameRule(GameRules.KEEP_INVENTORY, true);
            w.setGameRule(GameRules.SPAWN_MOBS, false);
            w.setGameRule(GameRules.ADVANCE_TIME, false);
            w.setGameRule(GameRules.ADVANCE_WEATHER, false);
            w.setGameRule(GameRules.MOB_GRIEFING, false);
            w.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
            w.setTime(18000);
            w.setStorm(false);
        }
        return w;
    }

    Location arenaCenter(DungeonDef def) {
        var w = world();
        var center = new Location(w, def.arenaX(), FLOOR_Y, 0);
        if (center.getBlock().getType() != MARKER) buildArena(center);
        return center.clone();
    }

    private Location playerSpawn(DungeonDef def) {
        var at = arenaCenter(def).add(0.5, 1, 11.5);
        at.setYaw(180);
        return at;
    }

    /** 원형 경기장: 바닥 문양 + 둘레 벽 + 빛 기둥 8개 */
    private void buildArena(Location c) {
        var w = c.getWorld();
        int cx = c.getBlockX(), cz = c.getBlockZ();
        for (int x = -RADIUS - 2; x <= RADIUS + 2; x++) {
            for (int z = -RADIUS - 2; z <= RADIUS + 2; z++) {
                double d = Math.sqrt(x * x + z * z);
                if (d > RADIUS + 1.5) continue;
                Material floor;
                if (d > RADIUS - 0.5) floor = Material.POLISHED_BLACKSTONE_BRICKS;
                else if (Math.abs(d - 8) < 0.5) floor = Material.CHISELED_DEEPSLATE;
                else if (Math.abs(d - 3) < 0.5) floor = Material.POLISHED_BLACKSTONE;
                else floor = ((int) d) % 2 == 0 ? Material.DEEPSLATE_TILES : Material.POLISHED_DEEPSLATE;
                w.getBlockAt(cx + x, FLOOR_Y, cz + z).setType(floor, false);
                w.getBlockAt(cx + x, FLOOR_Y - 1, cz + z).setType(Material.DEEPSLATE_BRICKS, false);
                if (d > RADIUS + 0.5) {
                    for (int y = 1; y <= 5; y++) w.getBlockAt(cx + x, FLOOR_Y + y, cz + z).setType(Material.DEEPSLATE_BRICKS, false);
                    w.getBlockAt(cx + x, FLOOR_Y + 6, cz + z).setType(Material.POLISHED_BLACKSTONE_BRICK_WALL, false);
                }
            }
        }
        // 바닥 빛 (반지름 8 원 위, 8방향)
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            w.getBlockAt(cx + (int) Math.round(Math.cos(a) * 8), FLOOR_Y, cz + (int) Math.round(Math.sin(a) * 8)).setType(Material.SHROOMLIGHT, false);
        }
        // 빛 기둥
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i + Math.PI / 8;
            int px = cx + (int) Math.round(Math.cos(a) * 13), pz = cz + (int) Math.round(Math.sin(a) * 13);
            for (int y = 1; y <= 5; y++) w.getBlockAt(px, FLOOR_Y + y, pz).setType(Material.POLISHED_BLACKSTONE, false);
            w.getBlockAt(px, FLOOR_Y + 6, pz).setType(Material.SHROOMLIGHT, false);
            w.getBlockAt(px, FLOOR_Y + 7, pz).setType(Material.POLISHED_BLACKSTONE_SLAB, false);
        }
        w.getBlockAt(cx, FLOOR_Y, cz).setType(MARKER, false);
    }
}
