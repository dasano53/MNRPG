package kr.jhrpg.plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/**
 * 대륙 월드 jh_land: 지형 그림(continent.png)과 지명(continent.yml)으로 땅을 만들고 Landmarks 의 건물을 얹는다.
 * 같은 플러그인이면 누가 켜도 같은 대륙이 나오므로 월드 파일을 나눌 필요가 없다.
 * 관리자가 아니면 광석과 다 자란 작물만 캘 수 있고, 캔 자리는 잠시 뒤 다시 찬다.
 */
final class Continent extends ChunkGenerator implements Listener {
    static final String WORLD = "jh_land";
    static final int SEA = 62;
    private static final long REGROW_TICKS = 20 * 180;

    /** 순서는 tools/gen_continent.py 의 ZONES 와 같다 */
    enum Zone {
        SEA(Biome.OCEAN), BEACH(Biome.BEACH), PLAINS(Biome.PLAINS), FOREST(Biome.FOREST), PINE(Biome.TAIGA), SNOW(Biome.SNOWY_SLOPES), CRYSTAL(Biome.ICE_SPIKES),
        ROCK(Biome.STONY_PEAKS), ASH(Biome.BASALT_DELTAS), MAGMA(Biome.BASALT_DELTAS), CANYON(Biome.BADLANDS), CHERRY(Biome.CHERRY_GROVE), MOSS(Biome.DARK_FOREST),
        ROAD(null), FARM(Biome.PLAINS), CITY(Biome.PLAINS), GRAVEL(Biome.WINDSWEPT_HILLS);

        final Biome biome;

        Zone(Biome biome) { this.biome = biome; }
    }

    /** intro: 처음 들어선 사람에게 보여 주는 한 줄. 던전 입구와 사냥터 자리에는 없다 (null) */
    record Place(String id, String name, String intro, String kind, int level, int x, int y, int z, int flat, int radius) {
        /** 지도를 그린 뒤에 늘어 플러그인이 터를 고르는 곳. 볼거리(Wilds)가 자리를 옮기지 않게 맨 나중에 그린다 */
        boolean late() { return kind.equals("bones") || kind.equals("altar") || kind.equals("range"); }
    }

    private static final Zone[] ZONES = Zone.values();

    private final JhRpgPlugin plugin;
    private final int w, h;
    private final int[] map;
    final Map<String, Place> places = new LinkedHashMap<>();
    private Portals portals;
    /** 뱃사공. to 는 건너편 뱃사공의 id */
    record Ferry(String id, String name, int x, int z, String to, String dest) {}

    final Map<String, Ferry> ferries = new LinkedHashMap<>();
    /** 갈림길의 이정표. to 는 가리키는 지명 id */
    record Junction(int x, int z, List<String> to) {}

    final List<Junction> signs = new ArrayList<>();
    /** 길마다 지나는 점 [x, z] */
    final List<List<int[]>> roads = new ArrayList<>();
    private Canvas canvas;
    /** 들판의 볼거리. canvas 를 그릴 때 채워진다 */
    List<Wilds.Site> sites = List.of();
    private final Map<UUID, String> at = new HashMap<>();
    private final Map<UUID, Wilds.Site> found = new HashMap<>();
    /** 캔 자리 → 원래 블록 */
    private final Map<Location, BlockData> regrow = new HashMap<>();
    private final NamespacedKey minedKey, visitedKey;
    /** 다른 큰 글자가 떠 있어 도착 글을 미루는 때까지 */
    private final Map<UUID, Long> hush = new HashMap<>();

    Continent(JhRpgPlugin plugin) {
        this.plugin = plugin;
        minedKey = new NamespacedKey(plugin, "mined");
        visitedKey = new NamespacedKey(plugin, "visited");
        try (var png = plugin.getResource("continent.png"); var yml = plugin.getResource("continent.yml")) {
            var img = ImageIO.read(png);
            w = img.getWidth();
            h = img.getHeight();
            map = img.getRGB(0, 0, w, h, null, 0, w);
            var c = YamlConfiguration.loadConfiguration(new InputStreamReader(yml, StandardCharsets.UTF_8));
            var ps = c.getConfigurationSection("places");
            for (var id : ps.getKeys(false)) {
                var p = ps.getConfigurationSection(id);
                places.put(id, new Place(id, p.getString("name"), p.getString("intro"), p.getString("kind"), p.getInt("level"), p.getInt("x"), p.getInt("y"), p.getInt("z"), p.getInt("flat"), p.getInt("radius")));
            }
            var fs = c.getConfigurationSection("ferries");
            for (var id : fs.getKeys(false)) {
                var f = fs.getConfigurationSection(id);
                ferries.put(id, new Ferry(id, f.getString("name"), f.getInt("x"), f.getInt("z"), f.getString("to"), f.getString("dest")));
            }
            for (var s : c.getMapList("signs")) {
                var to = ((List<?>) s.get("to")).stream().map(Object::toString).toList();
                for (var id : to) if (!places.containsKey(id)) throw new IllegalStateException("continent.yml: signs 에 없는 지명: " + id);
                signs.add(new Junction(((Number) s.get("x")).intValue(), ((Number) s.get("z")).intValue(), to));
            }
            for (var r : c.getList("roads")) {
                var road = new ArrayList<int[]>();
                for (var q : (List<?>) r) {
                    if (q instanceof List<?> l) road.add(new int[]{((Number) l.get(0)).intValue(), ((Number) l.get(1)).intValue()});
                    else road.add(new int[]{places.get(q.toString()).x, places.get(q.toString()).z});
                }
                roads.add(road);
            }
        } catch (IOException e) {
            throw new IllegalStateException("대륙 지도를 읽지 못했습니다", e);
        }
    }

    // ── 월드 ──

    void start() {
        var world = new WorldCreator(WORLD).generator(this).biomeProvider(new Biomes()).generateStructures(false).createWorld();
        world.setGameRule(GameRules.KEEP_INVENTORY, true);
        world.setGameRule(GameRules.MOB_GRIEFING, false);
        world.setGameRule(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, 0);
        world.setGameRule(GameRules.SPREAD_VINES, false);
        world.setGameRule(GameRules.LOCATOR_BAR, false); // 켜 두면 경험치 막대 자리를 차지한다
        world.setGameRule(GameRules.SPAWN_PATROLS, false);
        world.setGameRule(GameRules.SPAWN_WANDERING_TRADERS, false);
        world.setGameRule(GameRules.SPAWN_PHANTOMS, false);
        world.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
        world.getWorldBorder().setCenter(0, 0);
        world.getWorldBorder().setSize(w + 160);
        var done = new NamespacedKey(plugin, "continent_built");
        if (!world.getPersistentDataContainer().has(done)) {
            plugin.town().buildAt(world);
            world.getPersistentDataContainer().set(done, PersistentDataType.BYTE, (byte) 1);
            guides(world, "");
        } else guides(world, "ash_gate frost_gate ember_gate moss_gate"); // 안내인 기록이 없던 때 만든 월드에는 이 넷이 서 있다
        signposts(world);
        try (var yml = plugin.getResource("continent.yml")) {
            portals = new Portals(plugin, YamlConfiguration.loadConfiguration(new InputStreamReader(yml, StandardCharsets.UTF_8)).getConfigurationSection("portals"));
        } catch (IOException e) {
            throw new IllegalStateException("포탈 자리를 읽지 못했습니다", e);
        }
        portals.build(world);
        Bukkit.getPluginManager().registerEvents(portals, plugin);
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> portals.run(), 40, Portals.PERIOD_TICKS);
        canvas(); // 이미 만들어진 대륙에서도 볼거리 이름을 띄울 수 있게
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> announce(), 40, 20);
    }

    /** 대륙의 사냥터 {x, z, 반지름}. 둘레에 소품을 놓고 울타리를 비켜 친다 */
    List<int[]> fields() {
        return plugin.dungeonConfig().fields().values().stream().filter(f -> f.world().equals(WORLD)).map(f -> new int[]{f.x(), f.z(), f.radius()}).toList();
    }

    /** 갈림길에 이정표를 세운다. 널빤지는 기둥의 앞뒤에 하나씩 붙어 가리키는 쪽으로 뻗는다. 기둥 속에 박혀 글자가 가리던 옛 널빤지는 한 번 갈아 단다 */
    private void signposts(World world) {
        var done = new NamespacedKey(plugin, "continent_signs");
        if (world.getPersistentDataContainer().getOrDefault(done, PersistentDataType.BYTE, (byte) 0) >= 2) return;
        for (var s : Landmarks.signs(this)) {
            for (int cx = s.x() - 3 >> 4; cx <= s.x() + 3 >> 4; cx++) for (int cz = s.z() - 3 >> 4; cz <= s.z() + 3 >> 4; cz++)
                for (var e : world.getChunkAt(cx, cz).getEntities()) if (e instanceof TextDisplay && Math.hypot(e.getX() - s.x() - 0.5, e.getZ() - s.z() - 0.5) < 2) e.remove();
            for (int i = 0; i < 4; i++) world.getBlockAt(s.x(), s.y() + i, s.z()).setType(i == 0 ? Material.COBBLESTONE_WALL : Material.SPRUCE_FENCE, false);
            world.getBlockAt(s.x(), s.y() + 4, s.z()).setType(Material.LANTERN, false);
            for (int n = 0; n < s.to().size(); n++) {
                var to = s.to().get(n);
                double dx = to.x - s.x(), dz = to.z - s.z(), len = Math.hypot(dx, dz);
                dx /= len;
                dz /= len;
                float yaw = (float) Math.toDegrees(Math.atan2(dz, dx));
                String label = to.name + "  " + Math.round(len / 10) * 10 + "m";
                for (int side : new int[]{1, -1}) {
                    var at = new Location(world, s.x() + 0.5 + dx * 1.15 - dz * 0.2 * side, s.y() + 3.35 - n * 0.52, s.z() + 0.5 + dz * 1.15 + dx * 0.2 * side, side > 0 ? yaw : yaw + 180, 0);
                    world.spawn(at, TextDisplay.class, t -> {
                        t.text(Component.text(side > 0 ? " " + label + " ▶ " : " ◀ " + label + " ", TextColor.color(0xFFF2D0)));
                        t.setBackgroundColor(Color.fromARGB(255, 92, 62, 38));
                        t.setLineWidth(400);
                        t.setBillboard(Display.Billboard.FIXED);
                        t.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(1.5f), new Quaternionf()));
                    });
                }
            }
        }
        world.getPersistentDataContainer().set(done, PersistentDataType.BYTE, (byte) 2);
    }

    /** 아직 안내인이 없는 던전 입구에 세운다. 이미 있는 대륙에 던전이나 마을이 늘어도 채워진다 */
    private void guides(World world, String before) {
        var key = new NamespacedKey(plugin, "continent_guides");
        var pdc = world.getPersistentDataContainer();
        var have = new LinkedHashSet<>(List.of(pdc.getOrDefault(key, PersistentDataType.STRING, before).split(" ")));
        for (var g : Landmarks.gates(this)) {
            if (!have.add(g.id())) continue;
            raise(world, places.get(g.id()).x, places.get(g.id()).z, places.get(g.id()).flat() + 8);
            plugin.town().spawnGuide(new Location(world, g.x() + 0.5, g.y(), g.z() + 0.5, g.yaw(), 0), g.name());
        }
        for (var p : places.values()) if (p.late() && have.add(p.id)) raise(world, p.x, p.z, p.flat() + 8);
        if (have.add("mine_houses")) raise(world, places.get("mine").x, places.get("mine").z, places.get("mine").radius()); // 산에 묻혀 있던 광산 집을 옮긴다
        if (have.add("igloo_ice")) { // 등불에 녹아 물이 찬 얼음집을 다시 짓는다
            canvas();
            for (var s : sites) if (s.name().equals("얼음집")) {
                for (int x = -s.r() - 3; x <= s.r() + 3; x++) for (int z = -s.r() - 3; z <= s.r() + 3; z++) for (int y = 0; y < 6; y++) {
                    var b = world.getBlockAt(s.x() + x, s.y() + y, s.z() + z);
                    if (b.getType() == Material.WATER) b.setType(Material.AIR, false);
                }
                raise(world, s.x(), s.z(), s.r());
            }
        }
        for (var f : ferries.values()) {
            if (have.add(f.id())) plugin.town().spawnFerryman(dock(world, f), f.name());
        }
        for (var who : plugin.questConfig().people().values()) { // 자리를 옮기면 새로 세운다. 옛 자리의 마네킹은 Town.onLoad 가 치운다
            var name = "person_" + who.id() + "_";
            var id = name + who.x() + "_" + who.z();
            have.removeIf(k -> k.startsWith(name) && !k.equals(id));
            if (!have.add(id)) continue;
            if (who.camp()) camp(world, who);
            plugin.town().spawnPerson(stand(world, who), who);
        }
        pdc.set(key, PersistentDataType.STRING, String.join(" ", have).trim());
    }

    /** 이야기 인물이 서 있는 자리 */
    Location stand(World world, QuestConfig.Person who) {
        return new Location(world, who.x() + 0.5, top(who.x(), who.z()) + 1, who.z() + 0.5, who.yaw(), 0);
    }

    /** 길가에 머무는 인물의 자리: 옆에 모닥불, 뒤에 짐과 등불 */
    private void camp(World world, QuestConfig.Person who) {
        double a = Math.toRadians(who.yaw());
        int fx = (int) Math.round(-Math.sin(a)), fz = (int) Math.round(Math.cos(a)); // 바라보는 쪽
        put(world, who.x() - fz * 3, who.z() + fx * 3, Material.CAMPFIRE);
        put(world, who.x() - fx * 2, who.z() - fz * 2, Material.BARREL, Material.LANTERN);
        put(world, who.x() - fx * 2 - fz, who.z() - fz * 2 + fx, Material.STRIPPED_SPRUCE_LOG);
        put(world, who.x() - fx * 2 + fz, who.z() - fz * 2 - fx, Material.HAY_BLOCK);
    }

    private void put(World world, int x, int z, Material... up) {
        world.getChunkAt(x >> 4, z >> 4);
        for (int i = 0; i < up.length; i++) world.getBlockAt(x, top(x, z) + 1 + i, z).setType(up[i], false);
    }

    /** 이미 만들어진 청크에 나중에 늘어난 곳을 세운다. 가장자리에서 반쯤 만들어진 청크도 있어 모두 불러와 그린다 */
    private void raise(World world, int px, int pz, int r) {
        for (int cx = px - r >> 4; cx <= px + r >> 4; cx++) for (int cz = pz - r >> 4; cz <= pz + r >> 4; cz++) {
            var chunk = world.getChunkAt(cx, cz);
            for (int i = 0; i < 16; i++) for (int j = 0; j < 16; j++) {
                int x = cx * 16 + i, z = cz * 16 + j;
                if (canvas().taken(x, z)) for (int y = top(x, z) + 1; y < top(x, z) + 24; y++) chunk.getBlock(i, y, j).setType(Material.AIR, false); // 자라던 나무와 덤불
            }
            canvas().copy(cx, cz, (i, y, j, d) -> chunk.getBlock(i, y, j).setBlockData(d, false));
        }
    }

    private Location dock(World world, Ferry f) {
        return new Location(world, f.x() + 0.5, top(f.x(), f.z()) + 1, f.z() + 0.5);
    }

    /** 말을 건 뱃사공의 건너편으로 태워 준다 */
    void sail(Player p, Location ferryman) {
        var from = ferries.values().stream().min(Comparator.comparingDouble(f -> dock(ferryman.getWorld(), f).distanceSquared(ferryman))).orElseThrow();
        plugin.armorModels().travel(p, dock(ferryman.getWorld(), ferries.get(from.to())).add(0, 0, 2)).thenAccept(ok -> {
            if (!ok) return;
            p.playSound(p.getLocation(), Sound.ENTITY_BOAT_PADDLE_WATER, 1f, 0.9f);
            p.sendMessage(Component.text("배를 타고 " + from.dest() + "에 도착했습니다.", NamedTextColor.AQUA));
        });
    }

    /** 서버를 끄기 전에 캔 자리를 되돌린다 */
    void shutdown() {
        List.copyOf(regrow.keySet()).forEach(this::grow);
    }

    Portals portals() { return portals; }

    int width() { return w; }

    int height() { return h; }

    /** 지금 들어서 있는 지명. 없으면 null */
    Place here(Player p) {
        var id = at.get(p.getUniqueId());
        return id == null ? null : places.get(id);
    }

    /** 던전의 입구. 대륙에 입구가 없는 던전이면 null */
    Place gate(String dungeon) {
        var name = plugin.dungeonConfig().dungeons().get(dungeon).name();
        return places.values().stream().filter(q -> q.name.equals(name)).findFirst().orElse(null);
    }

    /** 이 자리가 입구인 던전. 던전 입구가 아니면 null */
    DungeonConfig.DungeonDef dungeonAt(Place q) {
        return q == null ? null : plugin.dungeonConfig().dungeons().values().stream().filter(d -> d.name().equals(q.name)).findFirst().orElse(null);
    }

    int top(int x, int z) { return (cell(x, z) >> 16) & 255; }

    Zone zone(int x, int z) { return ZONES[(cell(x, z) >> 8) & 255]; }

    private int cell(int x, int z) {
        int px = x + w / 2, pz = z + h / 2;
        return px < 0 || pz < 0 || px >= w || pz >= h ? 30 << 16 : map[pz * w + px];
    }

    private synchronized Canvas canvas() {
        if (canvas == null) canvas = Landmarks.draw(this);
        return canvas;
    }

    /** 지명에 들어서면 이름을 띄운다 (사냥터 이름은 Fields 가 띄운다) */
    private void announce() {
        for (var p : Bukkit.getOnlinePlayers()) {
            String here = null;
            if (p.getWorld().getName().equals(WORLD)) for (var q : places.values()) {
                if (Math.hypot(p.getX() - q.x, p.getZ() - q.z) <= q.radius) here = q.id;
            }
            Wilds.Site site = null;
            if (here == null && p.getWorld().getName().equals(WORLD)) for (var s : sites) {
                if (Math.hypot(p.getX() - s.x(), p.getZ() - s.z()) <= s.r() + 4 && Math.abs(p.getY() - s.y()) < 24) site = s;
            }
            boolean greeted = greet(p, here == null ? null : places.get(here));
            var was = site == null ? found.remove(p.getUniqueId()) : found.put(p.getUniqueId(), site);
            if (site != null && !site.equals(was)) plugin.hud().notice(p, Component.text(site.name(), TextColor.color(0xD8E8B8)), 2);
            if (Objects.equals(here, here == null ? at.remove(p.getUniqueId()) : at.put(p.getUniqueId(), here)) || here == null) continue;
            if (greeted) continue; // 같은 이름이 가운데에 크게 떠 있다
            var q = places.get(here);
            var dungeon = dungeonAt(q);
            if (dungeon != null && !plugin.story().gateOpen(p, dungeon.id())) {
                if (!plugin.story().seeking(p, dungeon.id())) plugin.hud().notice(p, Component.text("굳게 닫힌 문이 서 있다", NamedTextColor.GRAY), 3);
                continue;
            }
            var text = Component.text(q.name, NamedTextColor.GOLD);
            if (q.level > 0) text = text.append(Component.text("  던전 입구 · 입장 Lv." + q.level, NamedTextColor.GRAY));
            plugin.hud().notice(p, text, 3);
        }
    }

    // ── 처음 온 곳 ──

    /** 가 본 적 있는 곳인지. 지명은 그 id, 사냥터는 field:id (Atlas.Spot 의 id 와 같다) */
    boolean visited(Player p, String id) { return (" " + visits(p) + " ").contains(" " + id + " "); }

    private String visits(Player p) { return p.getPersistentDataContainer().getOrDefault(visitedKey, PersistentDataType.STRING, ""); }

    void visit(Player p, String id) { p.getPersistentDataContainer().set(visitedKey, PersistentDataType.STRING, (visits(p) + " " + id).trim()); }

    /** 큰 글자를 띄웠으니 그동안 도착 글을 미룬다 */
    void hush(Player p, int seconds) { hush.merge(p.getUniqueId(), System.currentTimeMillis() + seconds * 1000L, Math::max); }

    /** 처음 들어선 곳의 이름과 한 줄을 크게 보여 준다. 미뤄지면 그곳을 떠나기 전까지 다시 본다. 띄웠으면 true */
    private boolean greet(Player p, Place q) {
        if (!p.getWorld().getName().equals(WORLD) || p.isDead() || plugin.profiles().get(p) == null || System.currentTimeMillis() < hush.getOrDefault(p.getUniqueId(), 0L)) return false;
        String id = null, name = null, intro = null;
        if (q != null && q.intro != null) {
            id = q.id;
            name = q.name;
            intro = q.intro;
        }
        if (id == null || visited(p, id)) for (var f : plugin.dungeonConfig().fields().values()) {
            if (f.intro() == null || visited(p, "field:" + f.id()) || !f.world().equals(WORLD) || Math.hypot(p.getX() - f.x(), p.getZ() - f.z()) > f.radius() || !plugin.story().fieldOpen(p, f.id())) continue;
            id = "field:" + f.id();
            name = f.name();
            intro = f.intro();
        }
        if (id == null || visited(p, id)) return false;
        visit(p, id);
        p.showTitle(Title.title(Hud.big(name, TextColor.color(0xFFF1C9)), Component.text(intro, TextColor.color(0xD8CDB4)),
                Title.Times.times(Duration.ofMillis(700), Duration.ofMillis(2600), Duration.ofMillis(900))));
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.8f, 0.7f);
        hush(p, 5);
        return true;
    }

    /** 들어오자마자 뜨는 글은 화면이 열리기 전에 지나가므로 잠시 기다린다 */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) { hush(e.getPlayer(), 8); }

    // ── 땅 ──

    static int hash(int x, int y, int z) {
        int n = x * 374761393 + z * 668265263 + y * 1274126177;
        n = (n ^ n >>> 13) * 1103515245;
        return (n ^ n >>> 16) & 0x7fffffff;
    }

    /** 0~1 */
    static double rand(int x, int y, int z) { return (hash(x, y, z) % 100003) / 100003.0; }

    /** size 칸마다 바뀌는 부드러운 얼룩 0~1 */
    static double patch(int x, int z, int size, int salt) {
        int gx = Math.floorDiv(x, size), gz = Math.floorDiv(z, size);
        double fx = (x - gx * size) / (double) size, fz = (z - gz * size) / (double) size;
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        double a = rand(gx, salt, gz), b = rand(gx + 1, salt, gz), c = rand(gx, salt, gz + 1), d = rand(gx + 1, salt, gz + 1);
        return (a + (b - a) * fx) * (1 - fz) + (c + (d - c) * fx) * fz;
    }

    private static BlockData d(Material m) { return Canvas.data(m); }

    private static Material pick(double r, Material... from) { return from[(int) (r * from.length)]; }

    private static final Material[] BANDS = {Material.TERRACOTTA, Material.TERRACOTTA, Material.ORANGE_TERRACOTTA, Material.ORANGE_TERRACOTTA, Material.YELLOW_TERRACOTTA, Material.TERRACOTTA,
            Material.WHITE_TERRACOTTA, Material.ORANGE_TERRACOTTA, Material.RED_TERRACOTTA, Material.RED_TERRACOTTA, Material.BROWN_TERRACOTTA, Material.ORANGE_TERRACOTTA, Material.LIGHT_GRAY_TERRACOTTA};

    Material surface(Zone zone, int x, int y, int z) {
        double r = rand(x, 1, z), s = patch(x, z, 11, 5) * 0.75 + r * 0.25;
        return switch (zone) {
            case SEA -> s < 0.45 ? Material.SAND : s < 0.8 ? Material.GRAVEL : Material.CLAY;
            case BEACH -> Material.SAND;
            case PLAINS, FOREST, CHERRY -> y < SEA ? Material.SAND : Material.GRASS_BLOCK;
            case PINE -> y < SEA ? Material.GRAVEL : s < 0.3 ? Material.PODZOL : s > 0.8 ? Material.COARSE_DIRT : Material.GRASS_BLOCK;
            case SNOW -> Material.SNOW_BLOCK;
            case CRYSTAL -> s < 0.3 ? Material.PACKED_ICE : s > 0.85 ? Material.BLUE_ICE : Material.SNOW_BLOCK;
            case ROCK -> s < 0.3 ? Material.ANDESITE : s > 0.72 ? pick(r, Material.COBBLESTONE, Material.GRAVEL, Material.TUFF) : Material.STONE;
            case ASH -> s < 0.28 ? Material.BLACKSTONE : s < 0.5 ? Material.TUFF : s < 0.72 ? Material.SMOOTH_BASALT : pick(r, Material.GRAVEL, Material.DEEPSLATE, Material.COBBLED_DEEPSLATE);
            case MAGMA -> r < 0.5 ? Material.MAGMA_BLOCK : Material.BLACKSTONE;
            case CANYON -> top(x + 2, z) == y && top(x, z + 2) == y || s < 0.25 ? s > 0.8 ? Material.COARSE_DIRT : Material.RED_SAND : BANDS[Math.floorMod(y, BANDS.length)];
            case MOSS -> s < 0.42 ? Material.MOSS_BLOCK : s > 0.85 ? Material.ROOTED_DIRT : Material.GRASS_BLOCK;
            case ROAD -> { // 지나는 땅에 맞춘 길. 얼룩은 뭉쳐서 바뀐다
                double q = patch(x, z, 5, 14) * 0.7 + r * 0.3;
                yield switch (biomeZone(x, z)) {
                    case SNOW, CRYSTAL -> q < 0.35 ? Material.PACKED_MUD : q < 0.6 ? Material.GRAVEL : q < 0.75 ? Material.COBBLESTONE : Material.SNOW_BLOCK;
                    case ASH, MAGMA -> q < 0.4 ? Material.POLISHED_BLACKSTONE_BRICKS : q < 0.52 ? Material.CRACKED_POLISHED_BLACKSTONE_BRICKS : q < 0.7 ? Material.GRAVEL : Material.TUFF_BRICKS;
                    case CANYON -> q < 0.4 ? Material.SMOOTH_SANDSTONE : q < 0.6 ? Material.CUT_SANDSTONE : q < 0.72 ? Material.PACKED_MUD : Material.SANDSTONE;
                    case CHERRY -> q < 0.42 ? Material.DIRT_PATH : q < 0.62 ? Material.STONE_BRICKS : q < 0.75 ? Material.MOSSY_STONE_BRICKS : Material.GRAVEL;
                    case MOSS -> q < 0.4 ? Material.MOSSY_COBBLESTONE : q < 0.6 ? Material.DIRT_PATH : q < 0.75 ? Material.MOSSY_STONE_BRICKS : Material.ROOTED_DIRT;
                    default -> q < 0.62 ? Material.DIRT_PATH : q < 0.72 ? Material.COARSE_DIRT : q < 0.84 ? Material.GRAVEL : Material.COBBLESTONE;
                };
            }
            case FARM -> Material.FARMLAND;
            case CITY -> s < 0.35 ? Material.COBBLESTONE : s < 0.6 ? Material.STONE_BRICKS : s < 0.8 ? Material.ANDESITE : pick(r, Material.GRAVEL, Material.CRACKED_STONE_BRICKS, Material.POLISHED_ANDESITE);
            case GRAVEL -> pick(r, Material.GRAVEL, Material.STONE, Material.ANDESITE, Material.COBBLESTONE, Material.GRAVEL);
        };
    }

    Material below(Zone zone, int x, int y, int z) {
        return switch (zone) {
            case PLAINS, FOREST, CHERRY, PINE, MOSS, ROAD, FARM -> Material.DIRT;
            case BEACH, SEA -> Material.SANDSTONE;
            case SNOW -> Material.SNOW_BLOCK;
            case CRYSTAL -> Material.PACKED_ICE;
            case ASH, MAGMA -> rand(x, y, z) < 0.5 ? Material.BLACKSTONE : Material.DEEPSLATE;
            case CANYON -> BANDS[Math.floorMod(y, BANDS.length)];
            default -> Material.STONE;
        };
    }

    private static final Material[] ORES = {Material.COAL_ORE, Material.COAL_ORE, Material.COPPER_ORE, Material.IRON_ORE, Material.IRON_ORE, Material.REDSTONE_ORE, Material.LAPIS_ORE, Material.GOLD_ORE, Material.DIAMOND_ORE};

    static Material ore(double r) { return pick(r, ORES); }

    @Override
    public void generateNoise(WorldInfo info, Random random, int cx, int cz, ChunkData out) {
        var canvas = canvas();
        for (int i = 0; i < 16; i++) for (int j = 0; j < 16; j++) column(out, canvas, cx * 16 + i, cz * 16 + j, i, j);
        // 나무는 청크 경계를 넘으므로 둘레 칸의 나무까지 그려 이 청크 몫만 적는다
        Canvas.Sink sink = (x, y, z, d) -> {
            int i = x - cx * 16, j = z - cz * 16;
            if (i < 0 || j < 0 || i > 15 || j > 15 || y < 1 || y > 300) return;
            var there = out.getType(i, y, j);
            boolean leaf = Tag.LEAVES.isTagged(d.getMaterial());
            if (there.isAir() || !leaf && (Tag.LEAVES.isTagged(there) || Tag.SLABS.isTagged(there) || !there.isSolid())) out.setBlock(i, y, j, d);
        };
        for (int gx = Math.floorDiv(cx * 16 - 9, 6); gx <= Math.floorDiv(cx * 16 + 24, 6); gx++) {
            for (int gz = Math.floorDiv(cz * 16 - 9, 6); gz <= Math.floorDiv(cz * 16 + 24, 6); gz++) plant(sink, canvas, gx, gz);
        }
        canvas.copy(cx, cz, out::setBlock);
        for (int i = 0; i < 16; i++) for (int j = 0; j < 16; j++) snow(out, cx * 16 + i, cz * 16 + j, i, j);
    }

    private void column(ChunkData out, Canvas canvas, int x, int z, int i, int j) {
        int top = top(x, z), lava = cell(x, z) & 255;
        var zone = zone(x, z);
        out.setBlock(i, 0, j, Material.BEDROCK);
        int soil = zone == Zone.CANYON ? 34 : zone == Zone.CITY || zone == Zone.ROCK ? 1 : 4;
        for (int y = 1; y < top; y++) {
            Material m;
            if (y >= top - soil) m = below(zone, x, y, z);
            else {
                m = Material.STONE;
                int vein = hash(x >> 2, (y >> 2) + 900, z >> 2) % 1000;
                if (vein < 28 && rand(x, y, z) < 0.45) m = ore(vein / 28.0);
            }
            out.setBlock(i, y, j, m);
        }
        out.setBlock(i, top, j, d(surface(zone, x, top, z)));
        for (int y = top + 1; y <= SEA; y++) out.setBlock(i, y, j, Material.WATER);
        if (lava > 0) for (int y = top + 1; y <= lava; y++) out.setBlock(i, y, j, Material.LAVA);
        double r = rand(x, 2, z);
        if (zone == Zone.ROAD && top < SEA + 1) { // 물 위의 길은 나무다리
            boolean edge = zone(x + 1, z) != Zone.ROAD || zone(x - 1, z) != Zone.ROAD || zone(x, z + 1) != Zone.ROAD || zone(x, z - 1) != Zone.ROAD;
            out.setBlock(i, SEA + 1, j, d(edge ? Material.STRIPPED_SPRUCE_WOOD : r < 0.2 ? Material.DARK_OAK_PLANKS : Material.SPRUCE_PLANKS));
            if (edge && Math.floorMod(x + z, 6) == 0) {
                for (int y = top + 1; y <= SEA; y++) out.setBlock(i, y, j, Material.SPRUCE_LOG);
                out.setBlock(i, SEA + 2, j, Material.SPRUCE_FENCE);
                if (Math.floorMod(x + z, 12) == 0) out.setBlock(i, SEA + 3, j, Material.LANTERN);
            }
            return;
        }
        if (canvas.taken(x, z) || lava > 0) return;
        if (top < SEA - 2) {
            seabed(out, x, z, i, j, top, r);
            return;
        }
        if (top < SEA) {
            if (r < 0.12 && patch(x, z, 9, 15) > 0.5) switch (biomeZone(x, z)) { case PLAINS, FOREST, PINE, MOSS, CHERRY -> out.setBlock(i, SEA + 1, j, Material.LILY_PAD); default -> {} }
            return;
        }
        var step = step(zone, x, z, top);
        if (step != null) {
            out.setBlock(i, top + 1, j, Canvas.data(step));
            return;
        }
        double s = patch(x, z, 9, 7);
        String plant = switch (zone) {
            case PLAINS -> r < 0.24 ? "short_grass" : r < 0.27 && s > 0.55 ? pickFlower(x, z) : r < 0.28 ? "bush" : r < 0.4 && patch(x, z, 17, 12) > 0.66 ? "wildflowers[flower_amount=" + (1 + hash(x, 3, z) % 4) + "]" : r > 0.93 && s > 0.6 ? "tall_grass" : null;
            case FOREST -> r < 0.16 ? "short_grass" : r < 0.21 ? "fern" : r < 0.222 ? pickFlower(x, z) : r < 0.45 && s > 0.5 ? "leaf_litter[segment_amount=" + (1 + hash(x, 3, z) % 4) + "]" : r > 0.975 ? "large_fern" : r > 0.965 ? "brown_mushroom" : null;
            case PINE -> r < 0.17 ? "fern" : r < 0.24 ? "short_grass" : r < 0.255 ? "sweet_berry_bush[age=3]" : r > 0.95 ? "large_fern" : r > 0.94 ? "brown_mushroom" : null;
            case CHERRY -> r < 0.05 + 0.4 * s * s ? "pink_petals[flower_amount=" + (1 + hash(x, 3, z) % 4) + "]" : r > 0.88 ? "short_grass" : null;
            case MOSS -> r < 0.1 ? "moss_carpet" : r < 0.24 ? "short_grass" : r < 0.27 ? "azalea" : r < 0.28 ? "flowering_azalea" : r < 0.3 ? "fern" : r > 0.97 ? "large_fern" : r > 0.955 ? "red_mushroom" : r > 0.945 ? "firefly_bush" : null;
            case CANYON -> r < 0.012 ? "dead_bush" : null;
            case FARM -> {
                int kind = hash(Math.floorDiv(x, 22), 4, Math.floorDiv(z, 16)) % 4;
                yield kind == 0 ? "carrots[age=7]" : kind == 1 ? "potatoes[age=7]" : "wheat[age=7]";
            }
            default -> null;
        };
        boolean shore = top == SEA && (zone(x + 1, z) == Zone.SEA || zone(x - 1, z) == Zone.SEA || zone(x, z + 1) == Zone.SEA || zone(x, z - 1) == Zone.SEA
                || top(x + 1, z) < SEA || top(x - 1, z) < SEA || top(x, z + 1) < SEA || top(x, z - 1) < SEA);
        if (shore && zone != Zone.CANYON && zone != Zone.SNOW && zone != Zone.CRYSTAL && zone != Zone.ASH && zone != Zone.FARM && zone.biome != null && patch(x, z, 12, 13) > 0.55) { // 물가의 갈대밭
            if (r < 0.45) for (int up = 1; up <= 1 + hash(x, 4, z) % 3; up++) out.setBlock(i, top + up, j, Material.SUGAR_CANE);
            else if (r > 0.9) out.setBlock(i, top + 1, j, Material.FIREFLY_BUSH);
            if (r < 0.45 || r > 0.9) return;
        }
        if (plant != null && (plant.equals("tall_grass") || plant.equals("large_fern"))) {
            out.setBlock(i, top + 1, j, Canvas.data(plant + "[half=lower]"));
            out.setBlock(i, top + 2, j, Canvas.data(plant + "[half=upper]"));
            return;
        }
        if (plant != null && (zone == Zone.FARM || surface(zone, x, top, z) != Material.SAND)) out.setBlock(i, top + 1, j, Canvas.data(plant));
    }

    /** 바로 위 칸으로 한 칸 오르는 자리에 반 칸을 놓아 비탈을 부드럽게 한다. 흙길은 어디서나, 바위땅과 눈밭은 비탈마다 */
    private String step(Zone zone, int x, int z, int top) {
        int one = 0, two = 0;
        for (int[] o : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            if (zone != Zone.ROAD || zone(x + o[0], z + o[1]) == Zone.ROAD) {
                if (top(x + o[0], z + o[1]) == top + 1) one++;
                else if (top(x + o[0] * 2, z + o[1] * 2) == top + 1) two++;
            }
        }
        if (zone == Zone.SNOW || zone == Zone.CRYSTAL) return one > 0 ? "snow[layers=" + (5 + hash(x, 16, z) % 2) + "]" : two > 0 ? "snow[layers=3]" : null;
        if (one == 0) return null;
        return switch (zone) {
            case ROAD -> switch (biomeZone(x, z)) {
                case SNOW, CRYSTAL -> "cobblestone_slab";
                case ASH, MAGMA -> "polished_blackstone_brick_slab";
                case CANYON -> "smooth_sandstone_slab";
                case CHERRY -> "stone_brick_slab";
                case MOSS -> "mossy_cobblestone_slab";
                default -> hash(x, 16, z) % 3 == 0 ? "cobblestone_slab" : "spruce_slab";
            };
            case ROCK, GRAVEL -> patch(x, z, 7, 16) > 0.4 ? hash(x, 16, z) % 2 == 0 ? "andesite_slab" : "stone_slab" : null;
            case ASH -> patch(x, z, 7, 16) > 0.4 ? hash(x, 16, z) % 2 == 0 ? "blackstone_slab" : "cobbled_deepslate_slab" : null;
            case CANYON -> patch(x, z, 7, 16) > 0.35 ? "red_sandstone_slab" : null;
            default -> null;
        };
    }

    /** 바닷속: 얕은 남쪽 바다의 산호밭, 그 밖의 다시마 숲과 해초 */
    private void seabed(ChunkData out, int x, int z, int i, int j, int top, double r) {
        int deep = SEA - top;
        double wood = patch(x, z, 21, 17);
        if (z > 40 && deep < 16 && wood > 0.62) {
            String[] kinds = {"tube", "brain", "bubble", "fire", "horn"};
            String kind = kinds[hash(Math.floorDiv(x, 4), 18, Math.floorDiv(z, 4)) % 5];
            if (r < 0.3) for (int up = 1; up <= Math.min(deep - 2, 1 + hash(x, 19, z) % 3); up++) out.setBlock(i, top + up, j, Canvas.data(kind + "_coral_block"));
            else if (r < 0.6) out.setBlock(i, top + 1, j, Canvas.data(kind + (r < 0.45 ? "_coral" : "_coral_fan") + "[waterlogged=true]"));
            else if (r < 0.66) out.setBlock(i, top + 1, j, Canvas.data("sea_pickle[pickles=3,waterlogged=true]"));
        } else if (deep > 5 && deep < 30 && wood < 0.4 && r < 0.22) {
            int tall = Math.min(deep - 2, 4 + hash(x, 19, z) % 14);
            for (int up = 1; up <= tall; up++) out.setBlock(i, top + up, j, Canvas.data(up == tall ? "kelp[age=25]" : "kelp_plant"));
        } else if (deep < 24 && r < 0.24) out.setBlock(i, top + 1, j, Material.SEAGRASS);
    }

    /** 바다 위로 솟은 바위. 북쪽 눈밭 앞바다는 빙산이 된다 */
    private void seaStack(Canvas.Sink out, int x, int z, int seed) {
        int bed = top(x, z), tall = SEA + 3 + seed % 7;
        boolean berg = z < -300 && x < 0;
        for (int y = bed; y <= tall; y++) {
            double r = (berg ? 5 : 2.6) * Math.sqrt((tall - y + 1.0) / (tall - bed + 1.0)) + 0.6;
            for (int a = -6; a <= 6; a++) for (int b = -6; b <= 6; b++) {
                double v = rand(x + a, y, z + b);
                if (Math.hypot(a, b) + v * 0.8 > r) continue;
                out.put(x + a, y, z + b, d(berg ? y >= tall - 1 ? Material.SNOW_BLOCK : v < 0.7 ? Material.PACKED_ICE : Material.BLUE_ICE : y > SEA + 2 && v < 0.3 ? Material.MOSS_BLOCK : pick(v, Material.STONE, Material.ANDESITE, Material.MOSSY_COBBLESTONE)));
            }
        }
    }

    private static String pickFlower(int x, int z) {
        String[] f = {"poppy", "dandelion", "oxeye_daisy", "cornflower", "azure_bluet", "allium"};
        return f[(int) (patch(x, z, 23, 11) * f.length) % f.length];
    }

    /** 추운 곳은 나무와 지붕 위에 눈이 얇게 쌓인다 */
    private void snow(ChunkData out, int x, int z, int i, int j) {
        var zone = zone(x, z);
        boolean cold = zone == Zone.SNOW || zone == Zone.CRYSTAL || zone == Zone.ROAD && biomeZone(x, z).biome == Biome.SNOWY_SLOPES || top(x, z) > 112 && zone == Zone.ROCK && x < 300;
        if (!cold || top(x, z) < SEA) return;
        for (int y = Math.min(250, top(x, z) + 45); y >= top(x, z); y--) {
            var m = out.getType(i, y, j);
            if (m.isAir()) continue;
            if (Tag.LEAVES.isTagged(m) || m.isOccluding() && m != Material.PACKED_ICE && m != Material.BLUE_ICE) out.setBlock(i, y + 1, j, Canvas.data("snow[layers=" + (patch(x, z, 6, 20) > 0.5 ? 2 : 1) + "]"));
            return;
        }
    }

    // ── 나무 ──

    private void plant(Canvas.Sink out, Canvas canvas, int gx, int gz) {
        int x = gx * 6 + hash(gx, 21, gz) % 6, z = gz * 6 + hash(gx, 22, gz) % 6, y = top(x, z) + 1;
        var zone = zone(x, z);
        double r = rand(gx, 23, gz), k = rand(gx, 24, gz);
        if (zone == Zone.SEA && y < SEA - 2 && y > SEA - 24 && r < 0.004) {
            for (var p : places.values()) if (Math.hypot(x - p.x, z - p.z) < p.flat + 70 && !p.kind.equals("capital")) return;
            for (int a = -6; a <= 6; a++) for (int b = -6; b <= 6; b++) if (zone(x + a, z + b) != Zone.SEA || canvas.taken(x + a, z + b)) return;
            seaStack(out, x, z, hash(gx, 25, gz));
            return;
        }
        if (y <= SEA || (cell(x, z) & 255) > 0) return;
        for (int[] o : new int[][]{{0, 0}, {3, 0}, {-3, 0}, {0, 3}, {0, -3}}) {
            var n = zone(x + o[0], z + o[1]);
            if (canvas.taken(x + o[0], z + o[1]) || n == Zone.ROAD || n == Zone.CITY || n == Zone.FARM) return;
        }
        for (var p : places.values()) if (p.kind.equals("field") && Math.hypot(x - p.x, z - p.z) < p.flat && r > 0.05) return; // 사냥터는 트여 있다
        int seed = hash(gx, 25, gz);
        if (r > 0.7 && rand(gx, 27, gz) < (switch (zone) { case PLAINS, BEACH -> 0.12; case CANYON, ASH -> 0.05; default -> 0.3; })) litter(out, x, y, z, zone, seed);
        switch (zone) {
            case PLAINS -> { if (r < 0.05) broad(out, x, y, z, k < 0.6 ? "oak" : "birch", 5 + seed % 3, 3.2, seed); else if (r < 0.062) boulder(out, x, y, z, 1.6 + k, seed, Zone.PLAINS); }
            case FOREST -> { if (r < 0.62) { if (k < 0.12) broad(out, x, y, z, "dark_oak", 8 + seed % 3, 4.8, seed); else broad(out, x, y, z, k < 0.72 ? "oak" : "birch", 5 + seed % 4, 2.8 + k, seed); } else if (r < 0.635) boulder(out, x, y, z, 1.5 + k, seed, zone); }
            case PINE -> { if (r < 0.6) pine(out, x, y, z, 11 + seed % 11, seed); else if (r < 0.62) boulder(out, x, y, z, 1.5 + k * 1.4, seed, zone); }
            case SNOW -> { if (r < 0.13) pine(out, x, y, z, 9 + seed % 9, seed); else if (r < 0.15) boulder(out, x, y, z, 1.6 + k, seed, zone); }
            case CRYSTAL -> { if (r < 0.26) crystal(out, x, y, z, 7 + seed % 9 + (k > 0.86 ? 13 : 0), 1.2 + k * 1.7, seed); else if (r < 0.3) pine(out, x, y, z, 8 + seed % 6, seed); }
            case ROCK -> { if (r < 0.05) boulder(out, x, y, z, 1.6 + k * 1.4, seed, zone); else if (r < 0.09 && y < 112) pine(out, x, y, z, 8 + seed % 6, seed); }
            case ASH -> { if (r < 0.07) charred(out, x, y, z, 5 + seed % 5, seed); else if (r < 0.1) boulder(out, x, y, z, 1.6 + k * 2.2, seed, zone); }
            case CHERRY -> { if (r < 0.3) broad(out, x, y, z, "cherry", 5 + seed % 3, 4.4 + k, seed); }
            case MOSS -> { if (r < 0.10) broad(out, x, y, z, "jungle", 13 + seed % 6, 5.8, seed); else if (r < 0.5) broad(out, x, y, z, k < 0.6 ? "oak" : "dark_oak", 6 + seed % 4, 3.6, seed); else if (r < 0.55) boulder(out, x, y, z, 1.8 + k * 1.6, seed, zone); }
            case CANYON -> { if (r < 0.05) for (int i = 0; i < 2 + seed % 3; i++) out.put(x, y + i, z, d(Material.CACTUS)); else if (r < 0.075) hoodoo(out, x, y, z, 7 + seed % 10, seed); }
            case BEACH -> { if (r < 0.035 && y > SEA + 1) palm(out, x, y, z, 7 + seed % 4, seed); }
            case GRAVEL -> { if (r < 0.10) boulder(out, x, y, z, 1.6 + k * 1.6, seed, zone); }
            default -> {}
        }
    }

    /** 나무가 없는 자리의 쓰러진 통나무, 그루터기, 덤불, 뼈 */
    private void litter(Canvas.Sink out, int x, int y, int z, Zone zone, int seed) {
        boolean alongX = seed / 3 % 2 == 0;
        String wood = switch (zone) { case PINE, SNOW -> "spruce"; case CHERRY -> "cherry"; case MOSS -> "dark_oak"; case BEACH -> "stripped_oak"; default -> "oak"; };
        switch (zone) {
            case PLAINS, FOREST, PINE, CHERRY, MOSS, SNOW, BEACH -> {
                int kind = zone == Zone.BEACH ? 0 : seed % 4;
                if (kind == 0) { // 땅이 고른 곳에만 눕는다
                    int len = 4 + seed / 11 % 3;
                    for (int t = 0; t < len; t++) if (top(x + (alongX ? t : 0), z + (alongX ? 0 : t)) != y - 1) return;
                    for (int t = 0; t < len; t++) {
                        int lx = x + (alongX ? t : 0), lz = z + (alongX ? 0 : t);
                        out.put(lx, y, lz, Canvas.data(wood + "_log[axis=" + (alongX ? "x" : "z") + "]"));
                        if (zone != Zone.BEACH && zone != Zone.SNOW && hash(lx, 28, lz) % 3 == 0) out.put(lx, y + 1, lz, Canvas.data(hash(lx, 29, lz) % 4 == 0 ? "brown_mushroom" : "moss_carpet"));
                    }
                } else if (kind == 1) {
                    out.put(x, y, z, Canvas.data(wood + "_log[axis=y]"));
                    if (seed % 3 == 0) out.put(x, y + 1, z, Canvas.data("moss_carpet"));
                } else { // 키 작은 덤불
                    var leaf = leaves(wood);
                    out.put(x, y, z, leaf);
                    for (int n = 0; n < 4; n++) if ((seed >> n + 4 & 1) == 0) {
                        int bx = x + (n == 0 ? 1 : n == 1 ? -1 : 0), bz = z + (n == 2 ? 1 : n == 3 ? -1 : 0);
                        if (top(bx, bz) == y - 1) out.put(bx, y, bz, leaf);
                    }
                    if (kind == 2) out.put(x, y + 1, z, leaf);
                }
            }
            case ASH, CANYON -> {
                var bone = Canvas.data("bone_block[axis=y]");
                for (int e : new int[]{0, 3}) if (top(x + (alongX ? e : 0), z + (alongX ? 0 : e)) == y - 1) for (int i = 0; i < 2 + seed % 2; i++) out.put(x + (alongX ? e : 0), y + i, z + (alongX ? 0 : e), bone);
            }
            default -> {}
        }
    }

    private static BlockData leaves(String wood) { return Canvas.data(wood + "_leaves[persistent=true,distance=1]"); }

    /** 넓은잎나무. 벚나무는 납작하고 크게 퍼진다 */
    static void broad(Canvas.Sink out, int x, int y, int z, String wood, int height, double r, int seed) {
        var leaf = leaves(wood);
        var log = Canvas.data(wood + "_log");
        boolean cherry = wood.equals("cherry"), thick = height > 10;
        double flat = cherry ? 0.5 : 0.8;
        int lobes = cherry || r > 4 ? 4 : 2;
        for (int n = 0; n <= lobes; n++) {
            double a = (seed % 628) / 100.0 + n * Math.PI * 2 / lobes, off = n == 0 ? 0 : r * 0.48, lr = n == 0 ? r * 0.82 : r * 0.66;
            double lx = x + Math.cos(a) * off, lz = z + Math.sin(a) * off, ly = y + height - (n == 0 ? 0 : 1.4 + (seed >> n) % 2);
            int e = (int) Math.ceil(lr);
            for (int i = -e; i <= e; i++) for (int j = -e; j <= e; j++) for (int k = -e; k <= e; k++) {
                double q = (i * i + j * j) / (lr * lr) + k * k / (lr * lr * flat * flat);
                if (q > 1.05 || q > 0.72 && hash((int) lx + i, (int) ly + k, (int) lz + j) % 4 == 0) continue;
                out.put((int) Math.round(lx) + i, (int) Math.round(ly) + k, (int) Math.round(lz) + j, leaf);
            }
            for (double t = 0; n > 0 && r > 4 && t < 1; t += 0.2) out.put((int) Math.round(x + (lx - x) * t), (int) Math.round(y + height * 0.55 + (ly - y - height * 0.55) * t), (int) Math.round(z + (lz - z) * t), log);
        }
        for (int i = -1; i < height; i++) for (int a = 0; a < (thick ? 4 : 1); a++) out.put(x + a % 2, y + i, z + a / 2, log);
    }

    static void pine(Canvas.Sink out, int x, int y, int z, int height, int seed) {
        var leaf = leaves("spruce");
        double base = 1.9 + height * 0.13;
        for (int i = 2 + seed % 2; i <= height + 1; i++) {
            double t = (i - 2) / (double) (height - 1), r = i > height ? 0.35 : Math.max(1.05, base * (1 - t) * (i % 2 == 0 ? 1.0 : 0.66) + 0.35); // 줄기가 드러나지 않게
            int e = (int) Math.ceil(r);
            for (int a = -e; a <= e; a++) for (int b = -e; b <= e; b++) {
                double q = Math.hypot(a, b);
                if (q <= r && !(q > 1.1 && q > r - 0.6 && hash(x + a, y + i, z + b) % 5 == 0)) out.put(x + a, y + i, z + b, leaf);
            }
        }
        for (int i = -1; i < height; i++) out.put(x, y + i, z, d(Material.SPRUCE_LOG));
    }

    private static void crystal(Canvas.Sink out, int x, int y, int z, int height, double r, int seed) {
        double a = (seed % 628) / 100.0, lean = 0.1 + (seed % 7) * 0.05;
        for (int i = -2; i <= height; i++) {
            double t = Math.max(0, i) / (double) height, cx = x + Math.cos(a) * lean * i, cz = z + Math.sin(a) * lean * i, q = r * (t < 0.25 ? 0.85 + t * 0.6 : 1.3 * (1 - t));
            int e = (int) Math.ceil(q);
            for (int m = -e; m <= e; m++) for (int n = -e; n <= e; n++) {
                if (Math.abs(m) + Math.abs(n) * 0.9 > q + 0.3) continue;
                int v = hash(x + m, i / 2, z + n) % 10;
                out.put((int) Math.round(cx) + m, y + i, (int) Math.round(cz) + n, d(v < 5 ? Material.PACKED_ICE : v < 8 ? Material.BLUE_ICE : Material.LIGHT_BLUE_STAINED_GLASS));
            }
        }
    }

    private static void charred(Canvas.Sink out, int x, int y, int z, int height, int seed) {
        for (int i = -1; i < height; i++) out.put(x, y + i, z, Canvas.data("polished_basalt[axis=y]"));
        for (int n = 0; n < 3; n++) {
            int side = (seed + n) % 4, dx = side == 0 ? 1 : side == 1 ? -1 : 0, dz = side == 2 ? 1 : side == 3 ? -1 : 0, at = y + height - 3 + n;
            for (int t = 1; t <= 2; t++) out.put(x + dx * t, at, z + dz * t, Canvas.data("basalt[axis=" + (dx != 0 ? "x" : "z") + "]"));
            for (int up = 1; up <= 1 + (seed >> n) % 2; up++) out.put(x + dx * 2, at + up, z + dz * 2, Canvas.data("basalt[axis=y]"));
        }
    }

    static void palm(Canvas.Sink out, int x, int y, int z, int height, int seed) {
        double a = seed % 628 / 100.0;
        int tx = x, tz = z;
        for (int i = -1; i < height; i++) {
            double t = Math.max(0, i) / (double) height;
            tx = x + (int) Math.round(Math.cos(a) * t * t * 3);
            tz = z + (int) Math.round(Math.sin(a) * t * t * 3);
            out.put(tx, y + i, tz, d(Material.JUNGLE_LOG));
        }
        for (int n = 0; n < 8; n++) for (int t = 0; t <= 4; t++) {
            double b = n * Math.PI / 4;
            out.put(tx + (int) Math.round(Math.cos(b) * t), y + height - (t > 2 ? t - 2 : 0), tz + (int) Math.round(Math.sin(b) * t), leaves("jungle"));
        }
    }

    private void hoodoo(Canvas.Sink out, int x, int y, int z, int height, int seed) {
        for (int i = -2; i <= height; i++) {
            double r = 1.3 + (i > height - 3 ? 1.1 : 0) + Math.sin(i * 0.9 + seed) * 0.45 + (i < 2 ? 0.8 : 0);
            for (int a = -3; a <= 3; a++) for (int b = -3; b <= 3; b++) if (Math.hypot(a, b) <= r) out.put(x + a, y + i, z + b, d(BANDS[Math.floorMod(y + i, BANDS.length)]));
        }
    }

    private void boulder(Canvas.Sink out, int x, int y, int z, double r, int seed, Zone zone) {
        int e = (int) Math.ceil(r) + 1;
        for (int a = -e; a <= e; a++) for (int b = -e; b <= e; b++) for (int c = -2; c <= e; c++) {
            double q = Math.sqrt(a * a * (0.8 + seed % 5 * 0.1) + b * b + c * c * 1.5) + rand(x + a, y + c, z + b) * 0.6;
            if (q > r + 0.2) continue;
            double v = rand(x + a, c, z + b);
            out.put(x + a, y + c, z + b, d(switch (zone) {
                case ASH -> v < 0.1 ? Material.MAGMA_BLOCK : pick(v, Material.BLACKSTONE, Material.BASALT, Material.SMOOTH_BASALT);
                case MOSS, FOREST, PINE -> v < 0.45 ? Material.MOSSY_COBBLESTONE : v < 0.6 ? Material.MOSS_BLOCK : Material.COBBLESTONE;
                case GRAVEL -> v < 0.32 ? ore(v / 0.32) : v < 0.7 ? Material.STONE : Material.ANDESITE;
                default -> pick(v, Material.STONE, Material.ANDESITE, Material.COBBLESTONE);
            }));
        }
    }

    // ── 바이옴 ──

    Zone biomeZone(int x, int z) {
        for (int s = 0; s < 16; s += 5) for (int[] o : new int[][]{{s, 0}, {-s, 0}, {0, s}, {0, -s}}) {
            var n = zone(x + o[0], z + o[1]);
            if (n != Zone.ROAD) return n;
        }
        return Zone.PLAINS;
    }

    private final class Biomes extends BiomeProvider {
        @Override
        public Biome getBiome(WorldInfo info, int x, int y, int z) { return biomeZone(x, z).biome; }

        @Override
        public List<Biome> getBiomes(WorldInfo info) {
            return Arrays.stream(ZONES).map(q -> q.biome).filter(Objects::nonNull).distinct().toList();
        }
    }

    @Override
    public Location getFixedSpawnLocation(World world, Random random) {
        var c = places.get("capital");
        return new Location(world, c.x + 0.5, c.y + 1, c.z + 4.5);
    }

    // ── 지키기 ──

    static boolean here(World w) { return w.getName().equals(WORLD); }

    private static boolean ripe(Block b) {
        return b.getType().name().endsWith("_ORE") || crop(b);
    }

    /** 대륙의 다 자란 작물. 마을 안에서도 거둘 수 있다 (캔 자리는 다시 자란다) */
    static boolean crop(Block b) {
        return here(b.getWorld()) && Tag.CROPS.isTagged(b.getType()) && b.getBlockData() instanceof Ageable a && a.getAge() == a.getMaximumAge();
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (here(e.getBlock().getWorld()) && !ripe(e.getBlock()) && !e.getPlayer().hasPermission("jhrpg.admin")) e.setCancelled(true);
    }

    /** 캔 광석은 돌로, 작물은 빈 밭으로 두었다가 다시 채운다 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMined(BlockBreakEvent e) {
        var b = e.getBlock();
        if (!here(b.getWorld()) || !ripe(b) || e.getPlayer().getGameMode() == GameMode.CREATIVE) return;
        var at = b.getLocation();
        var was = b.getBlockData();
        regrowLater(at, was);
        if (!Tag.CROPS.isTagged(was.getMaterial())) Bukkit.getRegionScheduler().run(plugin, at, t -> { if (regrow.containsKey(at)) at.getBlock().setType(Material.COBBLESTONE, false); });
    }

    /** 꽃을 꺾어 두었다가 다시 피운다 */
    void pluck(Block b) {
        regrowLater(b.getLocation(), b.getBlockData());
        b.setType(Material.AIR, false);
    }

    private void regrowLater(Location at, BlockData was) {
        regrow.put(at, was);
        // 서버가 갑자기 꺼져도 되돌릴 수 있게 캔 자리를 청크에 함께 저장한다
        var pdc = at.getChunk().getPersistentDataContainer();
        pdc.set(minedKey, PersistentDataType.STRING, pdc.getOrDefault(minedKey, PersistentDataType.STRING, "") + mark(at) + was.getAsString() + "\n");
        Bukkit.getRegionScheduler().runDelayed(plugin, at, t -> grow(at), REGROW_TICKS);
    }

    private static String mark(Location at) { return at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ() + " "; }

    /** 캔 자리를 원래 블록으로 되돌리고 청크에 적어 둔 것을 지운다 */
    private void grow(Location at) {
        var was = regrow.remove(at);
        if (was == null) return;
        at.getBlock().setBlockData(was, false);
        var pdc = at.getChunk().getPersistentDataContainer();
        var left = pdc.getOrDefault(minedKey, PersistentDataType.STRING, "").lines().filter(l -> !l.startsWith(mark(at))).map(l -> l + "\n").collect(java.util.stream.Collectors.joining());
        if (left.isEmpty()) pdc.remove(minedKey);
        else pdc.set(minedKey, PersistentDataType.STRING, left);
    }

    /** 지난번에 갑자기 꺼져 되돌리지 못한 자리를 되돌린다 */
    @EventHandler
    public void onLoad(ChunkLoadEvent e) {
        if (!here(e.getWorld())) return;
        var saved = e.getChunk().getPersistentDataContainer().get(minedKey, PersistentDataType.STRING);
        if (saved == null) return;
        saved.lines().forEach(l -> {
            var s = l.split(" ", 4);
            var at = new Location(e.getWorld(), Integer.parseInt(s[0]), Integer.parseInt(s[1]), Integer.parseInt(s[2]));
            if (regrow.putIfAbsent(at, Bukkit.createBlockData(s[3])) == null) grow(at); // 이미 있으면 아직 되살아날 때가 아니다
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) { guard(e.getPlayer(), e); }

    @EventHandler(ignoreCancelled = true)
    public void onFill(PlayerBucketFillEvent e) { guard(e.getPlayer(), e); }

    @EventHandler(ignoreCancelled = true)
    public void onEmpty(PlayerBucketEmptyEvent e) { guard(e.getPlayer(), e); }

    /** 도끼로 껍질을 벗기거나 괭이와 삽으로 땅을 바꾸는 것 */
    @EventHandler(ignoreCancelled = true)
    public void onChange(EntityChangeBlockEvent e) { if (e.getEntity() instanceof Player p) guard(p, e); }

    private static void guard(Player p, org.bukkit.event.Cancellable e) {
        if (here(p.getWorld()) && !p.hasPermission("jhrpg.admin")) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTrample(PlayerInteractEvent e) {
        if (e.getAction() == Action.PHYSICAL && e.getClickedBlock() != null && e.getClickedBlock().getType() == Material.FARMLAND && here(e.getPlayer().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTrample(EntityInteractEvent e) {
        if (e.getBlock().getType() == Material.FARMLAND && here(e.getBlock().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) { if (here(e.getEntity().getWorld())) e.blockList().clear(); }

    /** 용암 줄기 곁의 나무와 지붕이 타지 않게 */
    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockIgniteEvent e) { if (here(e.getBlock().getWorld()) && e.getCause() != BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL) e.setCancelled(true); }

    /** 등불 곁의 얼음과 눈이 녹지 않게 */
    @EventHandler(ignoreCancelled = true)
    public void onMelt(BlockFadeEvent e) { if (here(e.getBlock().getWorld()) && (e.getBlock().getType() == Material.ICE || e.getBlock().getType() == Material.SNOW)) e.setCancelled(true); }

    /** 몬스터는 사냥터에서만 나온다. 동물은 그대로 둔다 */
    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (e.getEntity() instanceof Enemy && e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.NATURAL && here(e.getLocation().getWorld())) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        at.remove(e.getPlayer().getUniqueId());
        found.remove(e.getPlayer().getUniqueId());
        hush.remove(e.getPlayer().getUniqueId());
    }
}
