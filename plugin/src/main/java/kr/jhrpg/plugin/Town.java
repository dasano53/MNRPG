package kr.jhrpg.plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.util.*;

import static kr.jhrpg.plugin.RpgConfig.ph;

/**
 * 스폰 마을: 광장(코드로 짓는다), 기능 NPC, 안전지대.
 * NPC 는 AI 없는 무적 주민이고, PDC jhrpg:npc = 역할. 우클릭하면 역할에 맞는 창을 연다.
 */
public final class Town implements Listener {

    public enum Role { SHOP, ENHANCE, DUNGEON, SKILL, QUEST, ACCESSORY }

    public record NpcDef(String name, Role role, Villager.Profession profession) {}

    public record TownConfig(String name, String world, int x, int y, int z, int radius, int safeRadius, List<NpcDef> npcs) {
        static TownConfig load(FileConfiguration c) {
            var t = c.getConfigurationSection("town");
            if (t == null) throw new IllegalArgumentException("town.yml: town 없음");
            var npcs = new ArrayList<NpcDef>();
            for (var m : t.getMapList("npcs")) {
                var where = "town.yml: npcs " + m.get("name");
                Role role;
                try {
                    role = Role.valueOf(String.valueOf(m.get("role")).toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException(where + " 의 role 잘못됨: " + m.get("role"));
                }
                var prof = Registry.VILLAGER_PROFESSION.get(NamespacedKey.minecraft(String.valueOf(m.get("profession") == null ? "none" : m.get("profession")).toLowerCase(Locale.ROOT)));
                if (prof == null) throw new IllegalArgumentException(where + " 의 profession 잘못됨: " + m.get("profession"));
                npcs.add(new NpcDef(String.valueOf(m.get("name")), role, prof));
            }
            int radius = t.getInt("radius", 11);
            if (radius < 6 || radius > 30) throw new IllegalArgumentException("town.yml: radius 는 6~30");
            return new TownConfig(t.getString("name", "마을"), t.getString("world", "world"), t.getInt("x"), t.getInt("y", 65),
                    t.getInt("z"), radius, Math.max(radius, t.getInt("safe-radius", radius + 10)), List.copyOf(npcs));
        }
    }

    private final JhRpgPlugin plugin;
    private final NamespacedKey npcKey;

    public Town(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.npcKey = new NamespacedKey(plugin, "npc");
    }

    private TownConfig cfg() { return plugin.townConfig(); }

    private boolean inSafeZone(Location l) {
        var c = cfg();
        if (!l.getWorld().getName().equals(c.world())) return false;
        double dx = l.getX() - (c.x() + 0.5), dz = l.getZ() - (c.z() + 0.5);
        return dx * dx + dz * dz <= (double) c.safeRadius() * c.safeRadius();
    }

    // ── 짓기 (/rpg town build) ──

    /** 관리자가 선 자리를 마을 중심으로 저장하고 광장·NPC 를 새로 놓는다 */
    public void build(Player admin) {
        var at = admin.getLocation();
        var file = new File(plugin.getDataFolder(), "town.yml");
        var yml = YamlConfiguration.loadConfiguration(file);
        yml.set("town.world", at.getWorld().getName());
        yml.set("town.x", at.getBlockX());
        yml.set("town.y", at.getBlockY());
        yml.set("town.z", at.getBlockZ());
        try {
            yml.save(file);
        } catch (java.io.IOException e) {
            admin.sendMessage(Component.text("town.yml 저장 실패: " + e.getMessage(), NamedTextColor.RED));
            return;
        }
        plugin.reloadRpgConfig();
        var c = cfg();
        var world = at.getWorld();
        buildPlaza(world, c);
        spawnNpcs(world, c);
        world.setSpawnLocation(c.x(), c.y(), c.z());
        admin.sendMessage(Component.text(c.name() + " 을(를) 지었습니다. 월드 스폰도 여기로 옮겼습니다.", NamedTextColor.GREEN));
    }

    private static void buildPlaza(World w, TownConfig c) {
        int r = c.radius(), cx = c.x(), cy = c.y(), cz = c.z();
        int edge = r + 4; // 광장 둘레 4칸은 잔디 둔덕으로 평평하게 다듬는다
        for (int dx = -edge; dx <= edge; dx++) {
            for (int dz = -edge; dz <= edge; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > edge + 0.5) continue;
                int x = cx + dx, z = cz + dz;
                if (d > r + 0.5) {
                    for (int y = cy; y <= cy + 8; y++) w.getBlockAt(x, y, z).setType(Material.AIR, false);
                    for (int y = cy - 2; y >= cy - 6; y--) {
                        var b = w.getBlockAt(x, y, z);
                        if (!b.getType().isSolid()) b.setType(Material.DIRT, false);
                    }
                    w.getBlockAt(x, cy - 1, z).setType(Material.GRASS_BLOCK, false);
                    continue;
                }
                // 위는 비우고, 아래는 받친다
                for (int y = cy; y <= cy + 8; y++) w.getBlockAt(x, y, z).setType(Material.AIR, false);
                for (int y = cy - 2; y >= cy - 6; y--) {
                    var b = w.getBlockAt(x, y, z);
                    if (!b.getType().isSolid()) b.setType(Material.STONE, false);
                }
                Material floor;
                if (d > r - 0.5) floor = Material.POLISHED_DEEPSLATE;          // 테두리
                else if (Math.abs(dx) <= 1 || Math.abs(dz) <= 1) floor = Material.SMOOTH_STONE; // 십자 길
                else if (((int) d) % 3 == 0) floor = Material.STONE_BRICKS;
                else floor = Material.POLISHED_ANDESITE;
                w.getBlockAt(x, cy - 1, z).setType(floor, false);
                // 테두리 낮은 담 (동서남북 입구는 비움)
                if (d > r - 0.5 && Math.abs(dx) > 1 && Math.abs(dz) > 1) w.getBlockAt(x, cy, z).setType(Material.STONE_BRICK_WALL);
            }
        }
        // 분수: 가운데 3x3 물, 둘레 5x5 돌벽
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                boolean inner = Math.abs(dx) <= 1 && Math.abs(dz) <= 1;
                if (inner) w.getBlockAt(cx + dx, cy - 1, cz + dz).setType(Material.WATER);
                else w.getBlockAt(cx + dx, cy, cz + dz).setType(Material.MOSSY_STONE_BRICK_WALL);
            }
        }
        w.getBlockAt(cx, cy - 2, cz).setType(Material.SEA_LANTERN, false);
        // 가로등 8개
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 8 + i * Math.PI / 4;
            int x = cx + (int) Math.round(Math.cos(a) * (r - 1.5)), z = cz + (int) Math.round(Math.sin(a) * (r - 1.5));
            w.getBlockAt(x, cy, z).setType(Material.SPRUCE_FENCE);
            w.getBlockAt(x, cy + 1, z).setType(Material.SPRUCE_FENCE);
            var lantern = w.getBlockAt(x, cy + 2, z);
            lantern.setType(Material.LANTERN);
            if (lantern.getBlockData() instanceof Lantern l) {
                l.setHanging(false);
                lantern.setBlockData(l);
            }
        }
    }

    private void spawnNpcs(World w, TownConfig c) {
        var center = new Location(w, c.x() + 0.5, c.y(), c.z() + 0.5);
        for (var e : w.getNearbyEntities(center, c.radius() + 8, 10, c.radius() + 8)) {
            if (e.getPersistentDataContainer().has(npcKey)) e.remove();
        }
        int n = c.npcs().size();
        for (int i = 0; i < n; i++) {
            var def = c.npcs().get(i);
            double a = Math.PI / 2 + i * 2 * Math.PI / n; // 남쪽부터 둘러 선다
            var at = center.clone().add(Math.cos(a) * (c.radius() - 4), 0, Math.sin(a) * (c.radius() - 4));
            at.setDirection(center.toVector().subtract(at.toVector())); // 광장 가운데를 본다
            w.spawn(at, Villager.class, v -> {
                v.setAI(false);
                v.setInvulnerable(true);
                v.setSilent(true);
                v.setCollidable(false);
                v.setPersistent(true);
                v.setRemoveWhenFarAway(false);
                v.setProfession(def.profession());
                v.setVillagerLevel(5); // 직업 옷이 다 보이게
                v.customName(Component.text(def.name(), NamedTextColor.GOLD));
                v.setCustomNameVisible(true);
                v.getPersistentDataContainer().set(npcKey, PersistentDataType.STRING, def.role().name());
            });
        }
    }

    // ── NPC ──

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEntityEvent e) {
        var role = e.getRightClicked().getPersistentDataContainer().get(npcKey, PersistentDataType.STRING);
        if (role == null) return;
        e.setCancelled(true); // 주민 거래창 대신
        if (e.getHand() != EquipmentSlot.HAND) return;
        var p = e.getPlayer();
        switch (Role.valueOf(role)) {
            case SHOP -> plugin.shop().open(p);
            case ENHANCE -> plugin.enhanceGui().open(p);
            case DUNGEON -> openDungeons(p);
            case SKILL -> plugin.skillGui().open(p);
            case QUEST -> plugin.quests().open(p);
            case ACCESSORY -> plugin.gear().open(p);
        }
    }

    // ── 던전 안내 창 ──

    static final class DungeonScreen implements InventoryHolder {
        final List<String> ids = new ArrayList<>();
        Inventory inventory;

        @Override
        public Inventory getInventory() { return inventory; }
    }

    private void openDungeons(Player p) {
        var s = new DungeonScreen();
        s.inventory = plugin.getServer().createInventory(s, 27, Component.text("던전 안내"));
        var profile = plugin.profiles().get(p);
        int level = profile == null ? 0 : profile.level();
        for (var d : plugin.dungeonConfig().dungeons().values()) {
            if (s.ids.size() >= 27) break;
            boolean ok = level >= d.minLevel();
            var icon = ItemStack.of(ok ? Material.IRON_DOOR : Material.BARRIER);
            icon.editMeta(m -> {
                m.displayName(Weapons.line(d.name(), ok ? NamedTextColor.GOLD : NamedTextColor.GRAY));
                m.lore(List.of(
                        Weapons.line("입장 Lv." + d.minLevel() + " 이상", ok ? NamedTextColor.GREEN : NamedTextColor.RED),
                        Weapons.line("웨이브 " + d.waves().size() + "개 + 보스", NamedTextColor.GRAY),
                        Weapons.line("보상 " + d.rewards().gold() + "G, 경험치 " + d.rewards().exp() + " 외", NamedTextColor.GRAY),
                        Component.empty(),
                        Weapons.line(ok ? "클릭하여 입장" : "레벨이 부족합니다", ok ? NamedTextColor.YELLOW : NamedTextColor.RED)));
            });
            s.inventory.setItem(s.ids.size(), icon);
            s.ids.add(d.id());
        }
        p.openInventory(s.inventory);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof DungeonScreen s)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != s.inventory) return;
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= s.ids.size()) return;
        p.closeInventory();
        plugin.dungeons().enter(p, s.ids.get(slot));
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof DungeonScreen) e.setCancelled(true);
    }

    // ── 안전지대 ──

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (e.getEntity() instanceof Enemy && e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.CUSTOM
                && e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.COMMAND && inSafeZone(e.getLocation())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && inSafeZone(p.getLocation())) {
            e.setCancelled(true);
            if (e.getCause() == EntityDamageEvent.DamageCause.VOID) p.teleportAsync(p.getWorld().getSpawnLocation());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent e) {
        if (e.getTarget() instanceof Player p && inSafeZone(p.getLocation())) e.setCancelled(true);
    }

    /** 처음 들어온 사람: 마을로 보내고 할 일을 안내한다 */
    @EventHandler
    public void onFirstJoin(org.bukkit.event.player.PlayerJoinEvent e) {
        var p = e.getPlayer();
        if (p.hasPlayedBefore()) return;
        var c = cfg();
        var w = Bukkit.getWorld(c.world());
        if (w != null) p.teleportAsync(new Location(w, c.x() + 0.5, c.y(), c.z() + 0.5));
        p.sendMessage(plugin.config().message("town-welcome", ph("name", c.name())));
        p.sendMessage(plugin.config().message("town-guide"));
    }
}
