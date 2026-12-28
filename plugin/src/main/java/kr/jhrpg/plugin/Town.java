package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import io.papermc.paper.registry.data.dialog.ActionButton;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.*;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.profile.PlayerTextures;

import java.io.File;
import java.util.*;

import static kr.jhrpg.plugin.RpgConfig.ph;

/**
 * 스폰 마을: 광장과 건물(코드로 짓는다, 건물은 Village), 기능 NPC, 안전지대, 마을 이동.
 * NPC 는 역할에 맞는 스킨을 입은 마네킹이고, PDC jhrpg:npc = 역할 (이야기 인물은 @id). 우클릭하면 역할에 맞는 창을 연다.
 */
public final class Town implements Listener {

    /** label: 이름 밑에 뜨는 하는 일 / hand: 손에 든 것의 아이템 모델. 스킨과 머리 소품은 역할 이름으로 찾는다 (tools/gen_npc.py) */
    public enum Role {
        SHOP("상점", "npc/shop_hand"), ENHANCE("강화 · 제작", "npc/enhance_hand"), DUNGEON("던전 입장", "npc/dungeon_hand"), SKILL("권능", "npc/skill_hand"),
        QUEST("의뢰", "npc/quest_hand"), ACCESSORY("장비 · 세공", "npc/accessory_hand"), WILD("야생으로 이동", "npc/wild_hand"), FERRY("배편", "npc/ferry_hand");

        final String label, hand;

        Role(String label, String hand) {
            this.label = label;
            this.hand = hand;
        }
    }

    public record NpcDef(String name, Role role) {}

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
                npcs.add(new NpcDef(String.valueOf(m.get("name")), role));
            }
            int radius = t.getInt("radius", 11);
            if (radius < 6 || radius > 30) throw new IllegalArgumentException("town.yml: radius 는 6~30");
            return new TownConfig(t.getString("name", "마을"), t.getString("world", "world"), t.getInt("x"), t.getInt("y", 65),
                    t.getInt("z"), radius, Math.max(radius + Village.REACH + Village.SLOPE, t.getInt("safe-radius", 0)), List.copyOf(npcs));
        }
    }

    private final JhRpgPlugin plugin;
    private final NamespacedKey npcKey;
    private final Map<Role, Location> stands = new EnumMap<>(Role.class);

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

    /** 서버 창에서 부르면 town.yml 에 저장된 자리에 짓는다 */
    public void build(CommandSender admin) {
        var c = cfg();
        var w = Bukkit.getWorld(c.world());
        if (w == null) admin.sendMessage(Component.text("town.yml 의 world 없음: " + c.world(), NamedTextColor.RED));
        else build(admin, new Location(w, c.x(), c.y(), c.z()));
    }

    /** 이미 지은 마을 안에서 부르면 원래 자리에 다시 짓고, 아니면 선 자리를 새 중심으로 삼는다 */
    public void build(Player admin) {
        if (inSafeZone(admin.getLocation()) && built(admin.getWorld(), cfg())) build((CommandSender) admin);
        else build(admin, admin.getLocation());
    }

    /** 분수 밑의 바다 랜턴이 마을을 지었다는 표시다 */
    private static boolean built(World w, TownConfig c) {
        return w.getBlockAt(c.x(), c.y() - 2, c.z()).getType() == Material.SEA_LANTERN;
    }

    /** at 을 마을 중심으로 저장하고 광장·건물·NPC 를 새로 놓는다 */
    private void build(CommandSender admin, Location at) {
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
        var village = new Village(world, c);
        village.ground();
        buildPlaza(world, c);
        spawnNpcs(world, c, village.build());
        world.setSpawnLocation(arrival(world, c));
        admin.sendMessage(Component.text(c.name() + " 을(를) 지었습니다. 월드 스폰도 여기로 옮겼습니다.", NamedTextColor.GREEN));
    }

    /** 새로 생긴 월드에 town.yml 의 자리대로 짓는다. 마을을 다른 월드에 두기로 했으면 아무것도 하지 않는다 */
    void buildAt(World w) {
        var c = cfg();
        if (c.world().equals(w.getName())) build(Bukkit.getConsoleSender(), new Location(w, c.x(), c.y(), c.z()));
    }

    /** 던전 입구에 서는 안내인 */
    void spawnGuide(Location at, String name) {
        at.getChunk();
        npc(at, new NpcDef(name, Role.DUNGEON));
    }

    void spawnFerryman(Location at, String name) {
        at.getChunk();
        npc(at, new NpcDef(name, Role.FERRY));
    }

    void spawnPerson(Location at, QuestConfig.Person who) {
        at.getChunk();
        npc(at, who.title() + " " + who.name(), PERSON + who.id());
    }

    /** 마을에서 다시 시작할 자리. 마을이 없으면 null */
    Location home() {
        var c = cfg();
        var w = Bukkit.getWorld(c.world());
        return w == null ? null : arrival(w, c);
    }

    /** 침대가 없으면 마을에서 되살아난다 (던전에서 쓰러지면 Dungeons 가 자리를 바꾼다) */
    @EventHandler(priority = EventPriority.LOW)
    public void onRespawn(org.bukkit.event.player.PlayerRespawnEvent e) {
        var home = home();
        if (home != null && !e.isBedSpawn() && !e.isAnchorSpawn()) e.setRespawnLocation(home);
    }

    /** 분수 남쪽, 분수를 바라보는 자리 */
    private static Location arrival(World w, TownConfig c) {
        return new Location(w, c.x() + 0.5, c.y(), c.z() + 4.5, 180, 0);
    }

    /** 메뉴의 마을 타일: 광장으로 이동 */
    void travel(Player p) {
        if (stuck(p)) return;
        var c = cfg();
        var w = Bukkit.getWorld(c.world());
        if (w == null) return;
        w.getChunkAtAsync(c.x() >> 4, c.z() >> 4).thenAccept(chunk -> {
            if (!built(w, c)) {
                p.sendMessage(Component.text("마을이 아직 지어지지 않았습니다.", NamedTextColor.GRAY));
                return;
            }
            arrive(p, arrival(w, c), c.name());
        });
    }

    /** 메뉴의 광산 타일: 노천광으로 내려가는 북쪽 비탈길 앞으로 이동 */
    void travelMine(Player p) {
        if (stuck(p)) return;
        var w = Bukkit.getWorld(Continent.WORLD);
        var q = plugin.continent().places.get("mine");
        if (w == null || q == null) return;
        var at = new Location(w, q.x() + 0.5, q.y() + 1, q.z() - 32.5, 0, 20);
        w.getChunkAtAsync(at).thenAccept(chunk -> arrive(p, at, q.name()));
    }

    private boolean stuck(Player p) {
        if (!plugin.dungeons().inside(p)) return false;
        p.sendMessage(Component.text("던전 안에서는 이동할 수 없습니다. 먼저 /던전 퇴장", NamedTextColor.RED));
        return true;
    }

    private static void arrive(Player p, Location at, String name) {
        p.teleportAsync(at).thenAccept(ok -> {
            if (!ok) return;
            p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.5f, 1.2f);
            p.sendMessage(Component.text(name + "에 도착했습니다.", NamedTextColor.GOLD));
        });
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

    /** stands: 역할마다 건물 앞 자리. 없는 역할은 광장에 둘러 세운다 */
    private void spawnNpcs(World w, TownConfig c, Map<Role, Location> stands) {
        this.stands.clear();
        var center = new Location(w, c.x() + 0.5, c.y(), c.z() + 0.5);
        for (var e : w.getNearbyEntities(center, c.radius() + Village.REACH, 10, c.radius() + Village.REACH)) {
            if (e.getPersistentDataContainer().has(npcKey)) e.remove();
        }
        int n = c.npcs().size();
        for (int i = 0; i < n; i++) {
            var def = c.npcs().get(i);
            double a = Math.PI / 2 + i * 2 * Math.PI / n; // 남쪽부터 둘러 선다
            var ring = center.clone().add(Math.cos(a) * (c.radius() - 5), 0, Math.sin(a) * (c.radius() - 5));
            ring.setDirection(center.toVector().subtract(ring.toVector())); // 광장 가운데를 본다
            var at = stands.getOrDefault(def.role(), ring);
            npc(at, def);
        }
    }

    private static final String PERSON = "@";

    private void npc(Location at, NpcDef def) { npc(at, def.name(), def.role().name()); }

    private void npc(Location at, String name, String key) {
        at.getWorld().spawn(at, Mannequin.class, m -> {
            m.setInvulnerable(true);
            m.setImmovable(true);
            m.setGravity(false);
            m.setSilent(true);
            m.setCollidable(false);
            m.setPersistent(true);
            m.setBodyYaw(at.getYaw());
            m.customName(Component.text(name, NamedTextColor.GOLD));
            m.setCustomNameVisible(true);
            m.getPersistentDataContainer().set(npcKey, PersistentDataType.STRING, key);
            dress(m, key);
        });
    }

    private static void dress(Mannequin m, String key) {
        boolean person = key.startsWith(PERSON);
        String id = person ? key.substring(PERSON.length()) : key.toLowerCase(Locale.ROOT);
        m.setProfile(ResolvableProfile.resolvableProfile().skinPatch(s -> s.body(Key.key("jhrpg", "entity/npc/" + id)).model(PlayerTextures.SkinModel.CLASSIC)).build());
        m.setDescription(Component.text(person ? "이야기" : Role.valueOf(key).label, NamedTextColor.GRAY));
        m.getEquipment().setHelmet(prop("npc/" + id + "_head"));
        m.getEquipment().setItemInMainHand(prop(person ? "npc/" + id + "_hand" : Role.valueOf(key).hand));
    }

    /** 마을 사람이면 역할 이름(소문자), 이야기 인물이면 그 id. 아니면 null */
    String who(Entity e) {
        var key = e.getPersistentDataContainer().get(npcKey, PersistentDataType.STRING);
        return key == null ? null : key.startsWith(PERSON) ? key.substring(PERSON.length()) : key.toLowerCase(Locale.ROOT);
    }

    static ItemStack prop(String model) {
        var item = ItemStack.of(Material.PAPER);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg", model));
        return item;
    }

    /** 예전에 세운 주민 NPC 는 마네킹으로 바꾸고, 서 있던 마네킹은 지금 옷으로 갈아입힌다 */
    @EventHandler
    public void onLoad(EntitiesLoadEvent e) {
        for (var old : e.getEntities()) {
            var role = old.getPersistentDataContainer().get(npcKey, PersistentDataType.STRING);
            if (role == null) continue;
            if (role.startsWith(PERSON)) {
                var who = plugin.questConfig().people().get(role.substring(PERSON.length()));
                if (who == null || plugin.continent().stand(old.getWorld(), who).distanceSquared(old.getLocation()) > 1) {
                    old.remove();
                    continue;
                }
            }
            if (old instanceof Mannequin m) dress(m, role);
            else if (old instanceof Villager v) Bukkit.getRegionScheduler().run(plugin, v.getLocation(), t -> {
                if (!v.isValid()) return;
                npc(v.getLocation(), new NpcDef(PlainTextComponentSerializer.plainText().serialize(Objects.requireNonNullElse(v.customName(), Component.text(Role.valueOf(role).label))), Role.valueOf(role)));
                v.remove();
            });
        }
    }

    /** 그 일을 맡은 사람이 서 있는 자리. 아직 한 번도 불러오지 않았으면 null */
    Location stand(Role role) {
        return stands.computeIfAbsent(role, r -> {
            var w = Bukkit.getWorld(cfg().world());
            return w == null ? null : w.getEntitiesByClass(Mannequin.class).stream().filter(m -> r.name().equals(m.getPersistentDataContainer().get(npcKey, PersistentDataType.STRING)))
                    .map(Entity::getLocation).findFirst().orElse(null);
        });
    }

    /** 관리자가 크리에이티브로 때려도 쓰러지지 않는다 */
    @EventHandler(ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) { if (e.getEntity().getPersistentDataContainer().has(npcKey)) e.setCancelled(true); }

    // ── NPC ──

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEntityEvent e) {
        var role = e.getRightClicked().getPersistentDataContainer().get(npcKey, PersistentDataType.STRING);
        if (role == null) return;
        e.setCancelled(true); 
        if (e.getHand() != EquipmentSlot.HAND) return;
        var p = e.getPlayer();
        if (role.startsWith(PERSON)) {
            plugin.story().talk(p, plugin.questConfig().people().get(role.substring(PERSON.length())));
            return;
        }
        switch (Role.valueOf(role)) {
            case SHOP -> plugin.shop().open(p);
            case ENHANCE -> plugin.enhanceGui().open(p);
            case DUNGEON -> openDungeons(p, plugin.continent().dungeonAt(plugin.continent().here(p)));
            case SKILL -> plugin.skillGui().open(p);
            case QUEST -> plugin.quests().open(p);
            case ACCESSORY -> plugin.gear().open(p);
            case FERRY -> plugin.continent().sail(p, e.getRightClicked().getLocation());
            case WILD -> {
                p.teleportAsync(Bukkit.getWorlds().getFirst().getSpawnLocation());
                p.sendMessage(Component.text("야생 월드로 왔습니다. 메뉴의 마을을 누르면 돌아옵니다.", NamedTextColor.GOLD));
            }
        }
    }

    // ── 던전 안내 창 ──

    /** only: 그 던전만 보여 준다 (던전 입구에 선 안내인). null 이면 모두 */
    void openDungeons(Player p, DungeonConfig.DungeonDef only) {
        var profile = plugin.profiles().get(p);
        int level = profile == null ? 0 : profile.level();
        boolean abyss = level >= plugin.dungeonConfig().abyss().level(); // 던전 옆에 심연 버튼을 나란히 둔다
        var buttons = new ArrayList<ActionButton>();
        for (var d : plugin.dungeonConfig().dungeons().values()) {
            if (only != null && only != d) continue;
            if (!plugin.story().gateOpen(p, d.id())) {
                buttons.add(plugin.ui().button("???", NamedTextColor.DARK_GRAY, 200, plugin.book()::open));
                if (abyss) buttons.add(plugin.ui().button("???", NamedTextColor.DARK_GRAY, 90, plugin.book()::open));
                continue;
            }
            boolean ok = level >= d.minLevel();
            var tip = List.of(
                    Weapons.line("입장 Lv." + d.minLevel() + " 이상", ok ? NamedTextColor.GREEN : NamedTextColor.RED),
                    Weapons.line(d.raid() ? "토벌: 거대 보스를 누구나 합류해 함께 잡습니다" : "웨이브 " + d.waves().size() + "개 + 보스", NamedTextColor.GRAY),
                    Weapons.line("보상 " + d.rewards().gold() + "G, 경험치 " + d.rewards().exp() + " 외", NamedTextColor.GRAY),
                    Weapons.line(ok ? "누르면 입장" : "레벨이 부족합니다", ok ? NamedTextColor.YELLOW : NamedTextColor.RED));
            var id = d.id();
            buttons.add(plugin.ui().button(Weapons.line((d.raid() ? "[토벌] " : "") + d.name() + "  Lv." + d.minLevel(), ok ? NamedTextColor.GOLD : NamedTextColor.GRAY),
                    tip, 200, pl -> plugin.dungeons().enter(pl, id, 0)));
            if (!abyss) continue;
            int done = plugin.dungeons().depth(p, id), all = plugin.dungeonConfig().abyss().tiers().size();
            buttons.add(plugin.ui().button(Weapons.line("심연  " + done + " / " + all, ABYSS), List.of(
                    Weapons.line("같은 던전의 어려운 단계. 최종 장비 재료를 더 줍니다", NamedTextColor.GRAY),
                    Weapons.line("기믹 없이 싸움터에서 시작합니다", NamedTextColor.GRAY)), 90, pl -> openAbyss(pl, d, only)));
        }
        if (only == null) buttons.add(plugin.ui().button(Weapons.line("필드 보스", NamedTextColor.RED), List.of(Weapons.line("정해진 시각에 대륙의 제단에 나타나는 보스", NamedTextColor.GRAY)), 200, plugin.fieldBosses()::open));
        buttons.add(plugin.ui().button(Weapons.line("공략 기록", NamedTextColor.YELLOW), List.of(Weapons.line("던전마다 처음 공략한 사람과 가장 빠른 사람", NamedTextColor.GRAY)), abyss ? 90 : 200, plugin.records()::open));
        plugin.ui().show(p, Board.Art.DUNGEONS, List.of(Ui.text(
                Weapons.line("파티장이 입장하면 파티원도 함께 들어갑니다. ??? 는 이야기를 따라가면 찾을 수 있습니다.", NamedTextColor.GRAY))), buttons, abyss ? 2 : 1, null);
    }

    static final net.kyori.adventure.text.format.TextColor ABYSS = net.kyori.adventure.text.format.TextColor.color(0xC99AFF);

    /** 심연 단계 고르기. 앞 단계를 깨야 다음 단계가 열린다 */
    private void openAbyss(Player p, DungeonConfig.DungeonDef d, DungeonConfig.DungeonDef only) {
        var tiers = plugin.dungeonConfig().abyss().tiers();
        int done = plugin.dungeons().depth(p, d.id());
        var buttons = new ArrayList<ActionButton>();
        for (int n = 1; n <= tiers.size(); n++) {
            var t = tiers.get(n - 1);
            int tier = n;
            boolean open = n <= done + 1;
            var tip = new ArrayList<Component>();
            for (int i = 0; i < n; i++) tip.add(Weapons.line("· " + tiers.get(i).text(), i == n - 1 ? NamedTextColor.WHITE : NamedTextColor.GRAY));
            tip.add(Weapons.line("보상 " + t.rewards().gold() + "G", NamedTextColor.GOLD));
            for (var drop : t.rewards().drops()) if (drop.item().equals("core") && drop.chance() >= 1)
                tip.add(Weapons.line(plugin.gearConfig().parts().get(drop.id()).name() + " " + drop.amount() + "개", NamedTextColor.GOLD));
            tip.add(Weapons.line(open ? "누르면 입장" : "심연 " + (n - 1) + "단계를 깨면 열립니다", open ? NamedTextColor.YELLOW : NamedTextColor.RED));
            buttons.add(plugin.ui().button(Weapons.line((n <= done ? "✔ " : "") + "심연 " + n + "단계", open ? ABYSS : NamedTextColor.DARK_GRAY), tip, 200, pl -> {
                if (tier <= plugin.dungeons().depth(pl, d.id()) + 1) plugin.dungeons().enter(pl, d.id(), tier);
                else openAbyss(pl, d, only);
            }));
        }
        plugin.ui().show(p, Board.Art.DUNGEONS, List.of(Ui.text(Weapons.line(d.name() + "의 심연", ABYSS),
                Weapons.line("깬 단계의 합이 /순위 에 오릅니다. 함께 가는 파티원도 앞 단계를 깼어야 합니다.", NamedTextColor.GRAY))), buttons, 1, pl -> openDungeons(pl, only));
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

    /** 마을 블록은 관리자만 바꿀 수 있다 */
    private boolean guarded(Player p, org.bukkit.block.Block b) {
        return !p.hasPermission("jhrpg.admin") && inSafeZone(b.getLocation());
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) { if (!Continent.crop(e.getBlock()) && guarded(e.getPlayer(), e.getBlock())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) { if (guarded(e.getPlayer(), e.getBlock())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) { if (guarded(e.getPlayer(), e.getBlock())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) { if (guarded(e.getPlayer(), e.getBlock())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) { e.blockList().removeIf(b -> inSafeZone(b.getLocation())); }

    /** 처음 들어온 사람: 마을로 보내고 할 일을 안내한다 */
    @EventHandler
    public void onFirstJoin(org.bukkit.event.player.PlayerJoinEvent e) {
        var p = e.getPlayer();
        if (p.hasPlayedBefore()) return;
        var c = cfg();
        var w = Bukkit.getWorld(c.world());
        if (w != null) p.teleportAsync(arrival(w, c));
        p.sendMessage(plugin.config().message("town-welcome", ph("name", c.name())));
        p.sendMessage(plugin.config().message("town-guide"));
    }
}
