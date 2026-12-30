package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 포탈: 마을과 사냥터 어귀에 선 문. 문 안으로 걸어 들어가면 창이 열리고, 가 본 적 있는 다른 포탈로 옮겨 준다.
 * 자리는 continent.yml 의 portals 이고 id 는 지도와 같다 (지명의 id, 사냥터는 field:id). 문 앞(REACH)까지 한 번 가면 켜지고, Continent.visited 와 같은 곳에 gate:id 로 적는다. 그 지명을 이미 가 본 사람에게도 켜져 있다.
 * 사냥터의 문은 사냥터 밖에 있어, 이야기가 아직 열지 않은 사냥터라도 걸어서 온 적이 있으면 문 앞까지는 온다.
 * 이미 만들어진 대륙에도 켤 때 한 번 세우고, 자리를 옮기면 새 자리에 다시 세운다 (옛 문의 블록은 남는다).
 */
@SuppressWarnings("UnstableApiUsage")
final class Portals implements Runnable, Listener {
    static final long PERIOD_TICKS = 4;
    private static final int COLS = 9, ROWS = 3;
    /** 문에서 이만큼 가까이 오면 켜진다 */
    private static final double REACH = 8;
    private static final TextColor STAR = TextColor.color(0x9FE4FF);

    /** x, y, z: 문턱 가운데의 땅, face: 문이 바라보는 쪽. 나온 사람은 그쪽으로 세 칸 앞에 선다 */
    record Gate(String id, String name, int level, Material icon, int x, int y, int z, BlockFace face) {
        Location middle(World w) { return new Location(w, x + 0.5, y + 1, z + 0.5); }

        Location exit(World w) {
            var at = middle(w).add(face.getModX() * 3, 0, face.getModZ() * 3);
            at.setDirection(face.getDirection());
            return at;
        }

        /** 문 안에 서 있는지 */
        boolean holds(Location at) {
            double dx = at.getX() - x - 0.5, dz = at.getZ() - z - 0.5;
            double through = dx * face.getModX() + dz * face.getModZ(), side = dx * face.getModZ() - dz * face.getModX();
            return Math.abs(through) < 0.75 && Math.abs(side) < 1.5 && at.getY() > y && at.getY() < y + 4;
        }
    }

    private final JhRpgPlugin plugin;
    private final Map<String, Gate> gates = new LinkedHashMap<>();
    /** 문 안에 서 있는 사람. 창을 닫아도 문에서 나왔다 들어가야 다시 열린다 */
    private final Map<UUID, Gate> inside = new HashMap<>();

    Portals(JhRpgPlugin plugin, ConfigurationSection s) {
        this.plugin = plugin;
        for (var id : s.getKeys(false)) {
            var c = s.getConfigurationSection(id);
            int x = c.getInt("x"), z = c.getInt("z");
            var icon = Material.matchMaterial(c.getString("icon", ""));
            var place = plugin.continent().places.get(id);
            var field = id.startsWith("field:") ? plugin.dungeonConfig().fields().get(id.substring(6)) : null;
            if (place == null && field == null || icon == null) throw new IllegalStateException("continent.yml: portals." + id + " 의 이름이나 icon 이 잘못됨");
            gates.put(id, new Gate(id, place != null ? place.name() : field.name(), field == null ? 0 : field.level(), icon, x, plugin.continent().top(x, z), z, BlockFace.valueOf(c.getString("face"))));
        }
        if (gates.size() > COLS * ROWS) throw new IllegalStateException("continent.yml: portals 는 " + COLS * ROWS + "개까지");
    }

    Map<String, Gate> gates() { return gates; }

    /** 이 자리가 포탈 곁인지. 몬스터가 태어나지 않게 한다 */
    boolean near(Location at, double far) {
        return at.getWorld().getName().equals(Continent.WORLD) && gates.values().stream().anyMatch(g -> Math.hypot(at.getX() - g.x, at.getZ() - g.z) < far);
    }

    /** 아직 갈 수 없는 까닭. 갈 수 있으면 null */
    String locked(Player p, Gate g) {
        var land = plugin.continent();
        return g.id.equals("capital") || land.visited(p, "gate:" + g.id) || land.visited(p, g.id) ? null : "이 포탈 앞까지 한 번 가면 켜집니다";
    }

    // ── 드나들기 ──

    @Override
    public void run() {
        var w = Bukkit.getWorld(Continent.WORLD);
        if (w == null) return;
        for (var p : w.getPlayers()) {
            if (plugin.profiles().get(p) == null || p.isDead()) continue;
            for (var x : gates.values()) if (Math.hypot(p.getX() - x.x - 0.5, p.getZ() - x.z - 0.5) < REACH && locked(p, x) != null) {
                plugin.continent().visit(p, "gate:" + x.id);
                plugin.hud().notice(p, Component.text(x.name + " 포탈이 켜졌습니다", STAR), 3);
                p.sendMessage(line("✦ " + x.name + " 포탈이 켜졌습니다. 이제 다른 포탈에서 이곳으로 올 수 있습니다.", STAR));
                p.playSound(p.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 0.7f, 1.3f);
            }
            var g = gates.values().stream().filter(x -> x.holds(p.getLocation())).findFirst().orElse(null);
            if (g == null) inside.remove(p.getUniqueId());
            else if (inside.put(p.getUniqueId(), g) != g) {
                p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.5f, 1.5f);
                open(p, g);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { inside.remove(e.getPlayer().getUniqueId()); }

    private void open(Player p, Gate from) {
        int level = plugin.profiles().get(p).level();
        var ui = new ChestUi.Page(ROWS + 2, new ChestUi.Art(ChestUi.PORTAL_TOP, ChestUi.PORTAL_BODY)).exit(0, p, plugin.menu());
        int town = 0, field = COLS; // 마을과 명소는 첫 줄, 사냥터는 그 아래
        for (var g : gates.values()) {
            int cell = g.level == 0 ? town++ : field++;
            var lock = locked(p, g);
            var text = new ArrayList<Component>(List.of(line(g.name, lock == null ? NamedTextColor.GOLD : NamedTextColor.GRAY)));
            if (g.level > 0) text.add(line("사냥터  Lv." + g.level, level >= g.level ? NamedTextColor.GREEN : NamedTextColor.RED));
            text.add(g == from ? line("지금 있는 곳", STAR) : lock != null ? line(lock, NamedTextColor.RED) : line("누르면 이동합니다", NamedTextColor.YELLOW));
            ui.set(cell % COLS, 1 + cell / COLS, lock == null ? ChestUi.label(ItemStack.of(g.icon), text) : ChestUi.icon("gui/step_lock", text), g == from || lock != null ? null : q -> go(q, g));
        }
        ui.open(p);
    }

    private void go(Player p, Gate to) {
        p.closeInventory();
        var from = inside.get(p.getUniqueId());
        String no = from == null || !from.holds(p.getLocation()) ? "포탈 안에 서 있어야 합니다."
                : plugin.archery().playing(p) ? "활쏘기를 마친 뒤에 이동해 주세요." : locked(p, to);
        if (no != null) {
            p.sendMessage(line(no, NamedTextColor.RED));
            return;
        }
        var at = to.exit(p.getWorld());
        glow(p);
        p.getWorld().getChunkAtAsync(at).thenCompose(c -> plugin.armorModels().travel(p, at)).thenAccept(ok -> {
            if (!ok) return;
            glow(p);
            p.sendMessage(line(to.name + " 포탈로 나왔습니다.", STAR));
        });
    }

    private static void glow(Player p) {
        p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 18, 0.4, 0.8, 0.4, 0.04);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.5f, 1.4f);
    }

    // ── 세우기 ──

    /** 아직 세우지 않은 문을 세운다 */
    void build(World w) {
        var key = new NamespacedKey(plugin, "portals");
        var pdc = w.getPersistentDataContainer();
        var have = new HashSet<>(List.of(pdc.getOrDefault(key, PersistentDataType.STRING, "").split(" ")));
        for (var g : gates.values()) if (have.add(g.id + "@" + g.x + "," + g.z + g.face)) raise(w, g);
        pdc.set(key, PersistentDataType.STRING, String.join(" ", have).trim());
    }

    private void raise(World w, Gate g) {
        clear(w, g);
        // 바닥: 땅에 박힌 둥근 단
        for (int a = -4; a <= 4; a++) for (int b = -4; b <= 4; b++) {
            double d = Math.hypot(a, b);
            if (d > 4.2) continue;
            put(w, g.x + a, g.y, g.z + b, d > 3.4 ? Material.POLISHED_DEEPSLATE : (a + b & 1) == 0 ? Material.DEEPSLATE_TILES : Material.DEEPSLATE_BRICKS);
            for (int y = g.y - 1; y > g.y - 4 && w.getBlockAt(g.x + a, y, g.z + b).isPassable(); y--) put(w, g.x + a, y, g.z + b, Material.DEEPSLATE_BRICKS);
        }
        // 문틀: 안쪽 폭 3, 높이 4
        for (int u = -2; u <= 2; u++) {
            side(w, g, u, 0, Material.CHISELED_DEEPSLATE);
            side(w, g, u, 5, Math.abs(u) == 2 ? Material.POLISHED_DEEPSLATE : Material.DEEPSLATE_TILES);
        }
        for (int u : new int[]{-2, 2}) {
            for (int v = 1; v <= 4; v++) side(w, g, u, v, v == 3 ? Material.WAXED_CUT_COPPER : Material.POLISHED_DEEPSLATE);
            side(w, g, u, 6, Material.LANTERN);
        }
        side(w, g, -1, 6, Material.DEEPSLATE_TILE_SLAB);
        side(w, g, 1, 6, Material.DEEPSLATE_TILE_SLAB);
        side(w, g, 0, 6, Material.PEARLESCENT_FROGLIGHT);

        float yaw = g.exit(w).getYaw();
        var middle = g.middle(w).add(0, 2, 0);
        middle.setYaw(yaw);
        w.getNearbyEntities(middle, 3, 5, 3, e -> e instanceof Display && e.getPersistentDataContainer().has(tag())).forEach(Entity::remove);
        w.spawn(middle, ItemDisplay.class, d -> {
            var item = ItemStack.of(Material.PAPER);
            item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg:portal"));
            d.setItemStack(item);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(3, 4, 1), new Quaternionf()));
            d.getPersistentDataContainer().set(tag(), PersistentDataType.STRING, g.id);
        });
        w.spawn(middle.clone().add(0, 4.7, 0), TextDisplay.class, d -> {
            d.text(Component.text(g.name + " 포탈", STAR));
            d.setBillboard(Display.Billboard.VERTICAL);
            d.setBackgroundColor(Color.fromARGB(0xB0, 0x14, 0x16, 0x26));
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(1.6f), new Quaternionf()));
            d.getPersistentDataContainer().set(tag(), PersistentDataType.STRING, g.id);
        });
    }

    private NamespacedKey tag() { return new NamespacedKey(plugin, "portal"); }

    /** 문틀의 한 칸. u: 옆으로, v: 위로 */
    private static void side(World w, Gate g, int u, int v, Material m) { put(w, g.x + u * g.face.getModZ(), g.y + v, g.z - u * g.face.getModX(), m); }

    private static void put(World w, int x, int y, int z, Material m) { w.getBlockAt(x, y, z).setType(m, false); }

    /** 자리 위를 비운다. 걸친 나무는 줄기와 잎이 떠 있지 않게 이어진 데까지 치운다 */
    private static void clear(World w, Gate g) {
        var trees = new ArrayDeque<Block>();
        for (int a = -5; a <= 5; a++) for (int b = -5; b <= 5; b++) for (int y = g.y + 1; y < g.y + 14; y++) {
            var at = w.getBlockAt(g.x + a, y, g.z + b);
            if (Math.hypot(a, b) > 5.3 || at.isEmpty()) continue;
            if (tree(at)) trees.add(at);
            else if (y < g.y + 9) at.setType(Material.AIR, false);
        }
        while (!trees.isEmpty()) {
            var at = trees.poll();
            if (!tree(at)) continue;
            at.setType(Material.AIR, false);
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                var next = at.getRelative(dx, dy, dz);
                if (Math.hypot(next.getX() - g.x, next.getZ() - g.z) < 10 && tree(next)) trees.add(next);
            }
        }
    }

    private static boolean tree(Block b) { return Tag.LOGS.isTagged(b.getType()) || Tag.LEAVES.isTagged(b.getType()); }
}
