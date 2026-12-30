package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import kr.jhrpg.core.LandGrid;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.Sign;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.Farmland;
import org.bukkit.block.sign.Side;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.world.PortalCreateEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.projectiles.BlockProjectileSource;
import org.bukkit.util.BoundingBox;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.logging.Level;

/**
 * 개인 땅 (/땅). 평지 월드 jh_farm 의 빈 땅을 골드로 사서 집을 짓고 농사를 짓고 물건을 보관한다.
 * 땅 배치는 LandGrid, 주인과 함께하는 사람은 plugins/JHRPG/land.yml 에 저장한다.
 */
public final class Lands extends ChunkGenerator implements Listener, TabExecutor {
    static final String WORLD = "jh_farm";
    private static final int GROUND = 63, BOTTOM = 32;
    private static final long INVITE_MS = 60_000;
    private static final String EGG = "_SPAWN_EGG";

    /** 함께하는 사람의 권한 */
    enum Role {
        JOINT("공동", "주인처럼 짓고, 상자와 화로도 함께 쓴다", NamedTextColor.GOLD),
        HELPER("협동", "짓고 농사짓는다. 상자와 화로는 못 연다", NamedTextColor.AQUA);

        final String label, tip;
        final NamedTextColor color;

        Role(String label, String tip, NamedTextColor color) {
            this.label = label;
            this.tip = tip;
            this.color = color;
        }
    }

    /** 하려는 일. STORE 는 물건이 든 블록과 개체를 다루는 일 */
    private enum Need { BUILD, STORE }

    private record Member(String name, Role role) {}

    private static final class Land {
        final int cell;
        final UUID owner;
        final String name;
        final Map<UUID, Member> members = new LinkedHashMap<>();

        Land(int cell, UUID owner, String name) {
            this.cell = cell;
            this.owner = owner;
            this.name = name;
        }

        boolean allows(UUID id, Need need) {
            if (owner.equals(id)) return true;
            var m = members.get(id);
            return m != null && (m.role == Role.JOINT || need == Need.BUILD);
        }
    }

    private record Invite(Land land, Role role, long expires) {}

    private final JhRpgPlugin plugin;
    private final File file;
    private final Map<Integer, Land> lands = new HashMap<>();
    private final Map<UUID, Invite> invites = new HashMap<>();

    public Lands(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "land.yml");
        load();
    }

    // ── 저장 ──

    /** 읽지 못하면 멈춘다. 빈 목록으로 시작하면 모두의 땅이 지워진다 */
    private void load() {
        if (!file.exists()) return;
        var yml = new YamlConfiguration();
        try {
            yml.load(file);
            for (var id : yml.getKeys(false)) {
                var s = yml.getConfigurationSection(id);
                var land = new Land(Integer.parseInt(id), UUID.fromString(s.getString("owner")), s.getString("name"));
                var ms = s.getConfigurationSection("members");
                if (ms != null) for (var m : ms.getKeys(false)) {
                    land.members.put(UUID.fromString(m), new Member(ms.getString(m + ".name"), Role.valueOf(ms.getString(m + ".role"))));
                }
                lands.put(land.cell, land);
            }
        } catch (Exception e) {
            throw new IllegalStateException("land.yml 을 읽지 못했습니다. 파일을 고치거나 백업으로 되돌려 주세요.", e);
        }
    }

    /** 쓰다가 꺼져도 앞의 파일이 남도록 새 파일에 쓴 뒤 바꾼다 */
    private boolean save() {
        var yml = new YamlConfiguration();
        for (var land : lands.values()) {
            var s = yml.createSection(String.valueOf(land.cell));
            s.set("owner", land.owner.toString());
            s.set("name", land.name);
            land.members.forEach((id, m) -> {
                s.set("members." + id + ".name", m.name);
                s.set("members." + id + ".role", m.role.name());
            });
        }
        var temp = new File(file.getPath() + ".tmp");
        try {
            yml.save(temp);
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "land.yml 저장 실패", e);
            return false;
        }
    }

    // ── 월드 ──

    void start() {
        var w = new WorldCreator(WORLD).generator(this).biomeProvider(new Plains()).generateStructures(false).createWorld();
        w.setGameRule(GameRules.KEEP_INVENTORY, true);
        w.setGameRule(GameRules.MOB_GRIEFING, false);
        w.setGameRule(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, 0);
        w.setGameRule(GameRules.LOCATOR_BAR, false);
        w.setGameRule(GameRules.SPAWN_PATROLS, false);
        w.setGameRule(GameRules.SPAWN_WANDERING_TRADERS, false);
        w.setGameRule(GameRules.SPAWN_PHANTOMS, false);
        w.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
        w.setSpawnLocation(new Location(w, LandGrid.CELL + 4, GROUND + 1, LandGrid.CELL + 4));
        w.getWorldBorder().setCenter(-LandGrid.ROAD / 2.0, -LandGrid.ROAD / 2.0);
        w.getWorldBorder().setSize(LandGrid.MAX - LandGrid.MIN);
    }

    private static final class Plains extends BiomeProvider {
        @Override
        public org.bukkit.block.Biome getBiome(WorldInfo w, int x, int y, int z) { return org.bukkit.block.Biome.PLAINS; }

        @Override
        public List<org.bukkit.block.Biome> getBiomes(WorldInfo w) { return List.of(org.bukkit.block.Biome.PLAINS); }
    }

    @Override
    public void generateSurface(WorldInfo info, Random random, int chunkX, int chunkZ, ChunkData data) {
        data.setRegion(0, BOTTOM, 0, 16, BOTTOM + 1, 16, Material.BEDROCK);
        data.setRegion(0, BOTTOM + 1, 0, 16, GROUND - 2, 16, Material.STONE);
        data.setRegion(0, GROUND - 2, 0, 16, GROUND, 16, Material.DIRT);
        for (int i = 0; i < 16; i++) for (int j = 0; j < 16; j++) {
            int x = Math.floorMod(chunkX * 16 + i, LandGrid.PITCH), z = Math.floorMod(chunkZ * 16 + j, LandGrid.PITCH);
            int wx = chunkX * 16 + i, wz = chunkZ * 16 + j;
            boolean outside = wx < LandGrid.MIN || wz < LandGrid.MIN || wx >= LandGrid.MAX || wz >= LandGrid.MAX;
            if (outside || x < LandGrid.CELL && z < LandGrid.CELL) data.setBlock(i, GROUND, j, Material.GRASS_BLOCK);
            else road(data, i, j, x, z, random);
        }
    }

    /** 자갈 섞인 돌길, 양옆의 낮은 턱, 네거리의 가로등, 땅마다 남쪽에 문기둥 */
    private static void road(ChunkData data, int i, int j, int x, int z, Random random) {
        int first = LandGrid.CELL, last = LandGrid.PITCH - 1;
        boolean edgeX = x == first || x == last, edgeZ = z == first || z == last;
        boolean cross = x >= first && z >= first;
        boolean curb = cross ? edgeX && edgeZ : edgeX || edgeZ;
        if (!curb) {
            int r = random.nextInt(10);
            data.setBlock(i, GROUND, j, r < 4 ? Material.STONE_BRICKS : r < 6 ? Material.ANDESITE : r < 8 ? Material.COBBLESTONE : r < 9 ? Material.GRAVEL : Material.CRACKED_STONE_BRICKS);
            return;
        }
        data.setBlock(i, GROUND, j, Material.POLISHED_ANDESITE);
        if (cross) {
            data.setBlock(i, GROUND + 1, j, Material.STONE_BRICK_WALL);
            data.setBlock(i, GROUND + 2, j, Material.SPRUCE_FENCE);
            data.setBlock(i, GROUND + 3, j, Material.SPRUCE_FENCE);
            data.setBlock(i, GROUND + 4, j, Material.LANTERN);
        } else if (z == first && (x == GATE - 1 || x == GATE + 4)) {
            data.setBlock(i, GROUND + 1, j, Material.STONE_BRICKS);
            if (x == GATE - 1) data.setBlock(i, GROUND + 2, j, Material.LANTERN);
        } else if (z != first || x < GATE || x >= GATE + 4) {
            data.setBlock(i, GROUND + 1, j, Material.STONE_BRICK_SLAB);
        }
    }

    /** 자리 안에서 문이 시작하는 칸 (폭 4) */
    private static final int GATE = LandGrid.CELL / 2 - 2;

    private static World world() { return Bukkit.getWorld(WORLD); }

    static boolean here(World w) { return w.getName().equals(WORLD); }

    /** 정보창에 띄울 지금 자리 {이름, 설명}. 평지 월드가 아니면 null */
    String[] place(Player p) {
        if (!here(p.getWorld())) return null;
        int cell = LandGrid.cellAt(p.getLocation().getBlockX(), p.getLocation().getBlockZ());
        if (cell < 0) return new String[]{"농지 마을 길", "/땅"};
        var land = lands.get(cell);
        if (land == null) return new String[]{"빈 땅 " + (cell + 1) + "번", "/땅 으로 구매"};
        var m = land.members.get(p.getUniqueId());
        return new String[]{land.name + "님의 땅", land.owner.equals(p.getUniqueId()) ? "주인" : m != null ? m.role.label : "구경 중"};
    }

    // ── 사기 ──

    private Land own(Player p) {
        return lands.values().stream().filter(l -> l.owner.equals(p.getUniqueId())).findFirst().orElse(null);
    }

    private long price() { return plugin.config().land().price(); }

    private void buy(Player p, int cell) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        if (own(p) != null) {
            say(p, "땅은 한 사람이 하나만 살 수 있습니다.", NamedTextColor.RED);
            return;
        }
        if (lands.containsKey(cell)) {
            say(p, "방금 다른 사람이 산 땅입니다.", NamedTextColor.RED);
            return;
        }
        long price = price();
        if (!profile.spendGold(price)) {
            say(p, "골드가 부족합니다. (" + price + "G 필요)", NamedTextColor.RED);
            return;
        }
        var land = new Land(cell, p.getUniqueId(), p.getName());
        lands.put(cell, land);
        if (!save()) {
            lands.remove(cell);
            profile.addGold(price);
            say(p, "저장하지 못해 구매를 취소했습니다. 관리자에게 알려 주세요.", NamedTextColor.RED);
            return;
        }
        plugin.profiles().saveAsync(profile);
        furnish(land);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.2f);
        say(p, (cell + 1) + "번 땅을 샀습니다. 밭과 보관 상자를 놓아 두었습니다.", NamedTextColor.GREEN);
        go(p, land);
    }

    /** 갓 산 땅에 놓는 작은 밭, 보관 상자, 문패 */
    private static void furnish(Land land) {
        var w = world();
        int x0 = LandGrid.originX(land.cell), z0 = LandGrid.originZ(land.cell);
        for (int x = 2; x < 7; x++) for (int z = 12; z < 17; z++) {
            var soil = w.getBlockAt(x0 + x, GROUND, z0 + z);
            if (x == 4 && z == 14) {
                soil.setType(Material.WATER, false);
                continue;
            }
            soil.setType(Material.FARMLAND, false);
            var wet = (Farmland) soil.getBlockData();
            wet.setMoisture(wet.getMaximumMoisture());
            soil.setBlockData(wet, false);
            soil.getRelative(BlockFace.UP).setType(Material.WHEAT, false);
        }
        var box = w.getBlockAt(x0 + 14, GROUND + 1, z0 + 14);
        box.setType(Material.CHEST);
        ((Chest) box.getState(false)).getBlockInventory().addItem(
                ItemStack.of(Material.WHEAT_SEEDS, 16), ItemStack.of(Material.CARROT, 4), ItemStack.of(Material.POTATO, 4),
                ItemStack.of(Material.OAK_SAPLING, 4), ItemStack.of(Material.WATER_BUCKET));
        var plate = w.getBlockAt(x0 + GATE + 4, GROUND + 2, z0 + LandGrid.CELL);
        plate.setType(Material.OAK_SIGN);
        var sign = (Sign) plate.getState();
        for (var side : Side.values()) {
            sign.getSide(side).line(0, Component.text((land.cell + 1) + "번 땅"));
            sign.getSide(side).line(1, Component.text(land.name));
        }
        sign.setWaxed(true);
        sign.update();
    }

    // ── 이동 ──

    private void go(Player p, Land land) { go(p, land.cell, null); }

    /** 문 앞 길로 보낸다. 길은 아무도 바꿀 수 없어 막히지 않는다 */
    private void go(Player p, int cell, Runnable then) {
        if (plugin.dungeons().inside(p)) {
            say(p, "던전 안에서는 이동할 수 없습니다. 먼저 /던전 퇴장", NamedTextColor.RED);
            return;
        }
        var at = new Location(world(), LandGrid.originX(cell) + LandGrid.CELL / 2.0, GROUND + 1, LandGrid.originZ(cell) + LandGrid.CELL + 2.5, 180, 0);
        plugin.armorModels().travel(p, at).thenAccept(ok -> {
            if (!ok) return;
            p.playSound(at, Sound.ENTITY_ENDERMAN_TELEPORT, 0.5f, 1.2f);
            if (then != null) then.run();
        });
    }

    /** 한가운데에서 가장 가까운 빈 자리. 없으면 -1 */
    private int nearestFree() {
        int best = -1;
        double min = Double.MAX_VALUE;
        for (int c = 0; c < LandGrid.COUNT; c++) {
            double d = Math.hypot(LandGrid.originX(c), LandGrid.originZ(c));
            if (d < min && !lands.containsKey(c)) {
                min = d;
                best = c;
            }
        }
        return best;
    }

    // ── 창 ──

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p) || plugin.profiles().get(p) == null) return true;
        switch (args.length == 0 ? "" : args[0]) {
            case "수락", "accept" -> accept(p);
            case "거절", "deny" -> deny(p);
            default -> open(p);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return args.length == 1 ? List.of("수락", "거절") : List.of();
    }

    private void open(Player p) {
        var own = own(p);
        var buttons = new ArrayList<ActionButton>();
        var lines = new ArrayList<Component>();
        int cell = here(p.getWorld()) ? LandGrid.cellAt(p.getLocation().getBlockX(), p.getLocation().getBlockZ()) : -1;
        boolean buying = own == null && cell >= 0 && !lands.containsKey(cell);
        if (own != null) {
            lines.add(text("내 땅 " + (own.cell + 1) + "번", NamedTextColor.GREEN));
            lines.add(text("함께하는 사람 " + own.members.size() + " / " + plugin.config().land().maxMembers(), NamedTextColor.WHITE));
            buttons.add(button("내 땅으로 가기", NamedTextColor.GREEN, pl -> go(pl, own)));
            buttons.add(button("함께하는 사람", NamedTextColor.YELLOW, this::members));
        } else if (buying) {
            lines.add(text("서 있는 곳은 빈 땅 " + (cell + 1) + "번입니다.", NamedTextColor.GREEN));
            lines.add(text("크기는 20x20 이고, 한 사람이 하나만 살 수 있습니다.", NamedTextColor.GRAY));
            lines.add(text("가진 골드 " + plugin.profiles().get(p).gold() + "G", NamedTextColor.YELLOW));
            buttons.add(button("이 땅 사기 · " + price() + "G", NamedTextColor.GOLD, pl ->
                    confirm(pl, Board.Art.LAND_BUY, (cell + 1) + "번 땅을 살까요?", price() + "G 를 씁니다.", "사기", q -> buy(q, cell))));
        } else {
            lines.add(text("아직 땅이 없습니다.", NamedTextColor.GRAY));
            lines.add(text("평지에서 마음에 드는 빈 땅에 서서 /땅 을 열면 살 수 있습니다.", NamedTextColor.GRAY));
            buttons.add(button("빈 땅 보러 가기", NamedTextColor.GREEN, pl -> {
                int free = nearestFree();
                if (free < 0) say(pl, "남은 땅이 없습니다.", NamedTextColor.RED);
                else go(pl, free, () -> say(pl, "마음에 드는 빈 땅 안에 서서 /땅 을 여세요.", NamedTextColor.YELLOW));
            }));
        }
        for (var land : lands.values()) {
            var m = land.members.get(p.getUniqueId());
            if (m == null) continue;
            lines.add(text(land.name + "님의 땅 · " + m.role.label, m.role.color));
            buttons.add(button("가기: " + land.name, m.role.color, pl -> go(pl, land)));
            buttons.add(button("나가기: " + land.name, NamedTextColor.RED, pl ->
                    confirm(pl, Board.Art.LAND, land.name + "님의 땅에서 나갈까요?", "다시 초대받아야 돌아올 수 있습니다.", "나가기", q -> remove(land, q.getUniqueId()))));
        }
        plugin.ui().show(p, buying ? Board.Art.LAND_BUY : Board.Art.LAND, List.of(Ui.text(lines)), buttons, 2, null);
    }

    private void members(Player p) {
        var land = own(p);
        if (land == null) return;
        var lines = new ArrayList<Component>();
        for (var role : Role.values()) lines.add(text(role.label + ": " + role.tip, role.color));
        var buttons = new ArrayList<ActionButton>();
        land.members.forEach((id, m) -> {
            var other = m.role == Role.JOINT ? Role.HELPER : Role.JOINT;
            lines.add(text(m.name + " · " + m.role.label, NamedTextColor.WHITE));
            buttons.add(button(m.name + ": " + other.label + "으로", other.color, pl -> {
                if (land.members.replace(id, m, new Member(m.name, other))) {
                    save();
                    evict(id);
                    tell(id, land.name + "님의 땅에서 권한이 " + other.label + "으로 바뀌었습니다.", NamedTextColor.YELLOW);
                }
                members(pl);
            }));
            buttons.add(button(m.name + ": 내보내기", NamedTextColor.RED, pl -> {
                remove(land, id);
                members(pl);
            }));
        });
        if (land.members.isEmpty()) lines.add(text("아직 함께하는 사람이 없습니다.", NamedTextColor.GRAY));
        buttons.add(button("초대하기", NamedTextColor.GREEN, this::inviteForm));
        plugin.ui().show(p, Board.Art.LAND, List.of(Ui.text(lines)), buttons, 2, this::open);
    }

    private void inviteForm(Player p) {
        var input = DialogInput.text("name", Component.text("초대할 플레이어 이름")).maxLength(16).build();
        var buttons = new ArrayList<ActionButton>();
        for (var role : Role.values()) {
            buttons.add(plugin.ui().button(text(role.label + "으로 초대", role.color), List.of(text(role.tip, NamedTextColor.GRAY)), 150, (pl, view) -> {
                var name = view.getText("name");
                var target = name == null ? null : Bukkit.getPlayerExact(name.trim());
                if (target == null) say(pl, "접속 중인 플레이어를 찾을 수 없습니다: " + name, NamedTextColor.RED);
                else invite(pl, target, role);
                members(pl);
            }));
        }
        plugin.ui().show(p, Board.Art.LAND_INVITE, null, List.of(Ui.text(text("상대가 수락해야 함께할 수 있습니다.", NamedTextColor.GRAY))),
                List.of(input), buttons, 2, this::members);
    }

    // ── 함께하기 ──

    private void invite(Player p, Player target, Role role) {
        var land = own(p);
        if (land == null) return;
        if (land.allows(target.getUniqueId(), Need.BUILD)) {
            say(p, target.getName() + " 님은 이미 함께하고 있습니다.", NamedTextColor.RED);
            return;
        }
        if (full(land)) {
            say(p, "더 초대할 수 없습니다. (최대 " + plugin.config().land().maxMembers() + "명)", NamedTextColor.RED);
            return;
        }
        invites.put(target.getUniqueId(), new Invite(land, role, System.currentTimeMillis() + INVITE_MS));
        say(p, target.getName() + " 님을 " + role.label + "으로 초대했습니다.", NamedTextColor.GREEN);
        say(target, p.getName() + " 님이 땅에 " + role.label + "으로 초대했습니다. /땅 수락 또는 /땅 거절 (60초)", NamedTextColor.YELLOW);
        target.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.5f);
        plugin.ui().confirm(target, Board.Art.LAND_INVITE, List.of(Ui.text(
                        text(p.getName() + " 님이 땅에 " + role.label + "으로 초대했습니다.", NamedTextColor.WHITE),
                        text(role.tip, role.color),
                        text("60초 안에 답해 주세요", NamedTextColor.GRAY))),
                text("수락", NamedTextColor.GREEN), this::accept, text("거절", NamedTextColor.RED), this::deny);
    }

    private boolean full(Land land) { return land.members.size() >= plugin.config().land().maxMembers(); }

    private void deny(Player p) {
        var inv = invites.remove(p.getUniqueId());
        if (inv == null) return;
        say(p, "초대를 거절했습니다.", NamedTextColor.GRAY);
        tell(inv.land.owner, p.getName() + " 님이 땅 초대를 거절했습니다.", NamedTextColor.GRAY);
    }

    private void accept(Player p) {
        var inv = invites.remove(p.getUniqueId());
        if (inv == null || inv.expires < System.currentTimeMillis()) {
            say(p, "받은 초대가 없습니다.", NamedTextColor.RED);
            return;
        }
        if (full(inv.land)) {
            say(p, "자리가 가득 찼습니다.", NamedTextColor.RED);
            return;
        }
        inv.land.members.put(p.getUniqueId(), new Member(p.getName(), inv.role));
        save();
        say(p, inv.land.name + "님의 땅에 " + inv.role.label + "으로 함께합니다. /땅 에서 갈 수 있습니다.", NamedTextColor.GREEN);
        tell(inv.land.owner, p.getName() + " 님이 " + inv.role.label + "으로 함께합니다.", NamedTextColor.GREEN);
    }

    private void remove(Land land, UUID id) {
        var m = land.members.remove(id);
        if (m == null) return;
        save();
        evict(id);
        tell(id, land.name + "님의 땅에서 나왔습니다.", NamedTextColor.GRAY);
        tell(land.owner, m.name + " 님이 땅에서 나갔습니다.", NamedTextColor.GRAY);
    }

    /** 권한이 바뀐 사람이 열어 둔 상자를 닫는다 */
    private static void evict(UUID id) {
        var p = Bukkit.getPlayer(id);
        if (p != null && here(p.getWorld())) p.closeInventory();
    }

    private void confirm(Player p, Board.Art art, String title, String detail, String yes, java.util.function.Consumer<Player> onYes) {
        plugin.ui().confirm(p, art, List.of(Ui.text(text(title, NamedTextColor.WHITE), text(detail, NamedTextColor.GRAY))),
                text(yes, NamedTextColor.GREEN), onYes, text("취소", NamedTextColor.GRAY), this::open);
    }

    private ActionButton button(String label, NamedTextColor color, java.util.function.Consumer<Player> click) {
        return plugin.ui().button(label, color, 170, click);
    }

    private static Component text(String s, NamedTextColor color) { return Component.text(s, color); }

    private static void say(Player p, String s, NamedTextColor color) {
        p.sendMessage(Component.text("[땅] ", NamedTextColor.GREEN).append(text(s, color)));
    }

    private static void tell(UUID id, String s, NamedTextColor color) {
        var p = Bukkit.getPlayer(id);
        if (p != null) say(p, s, color);
    }

    // ── 보호 ──

    /** 블록이 놓인 땅. 길, 빈 땅, 다른 월드면 null */
    private Land at(Block b) { return here(b.getWorld()) ? at(b.getX(), b.getZ()) : null; }

    private Land at(int x, int z) {
        return lands.get(LandGrid.cellAt(x, z));
    }

    private boolean denied(Player p, Location l, Need need) {
        if (!here(l.getWorld()) || p.getGameMode() == GameMode.CREATIVE && p.hasPermission("jhrpg.admin")) return false;
        var land = at(l.getBlockX(), l.getBlockZ());
        return land == null || !land.allows(p.getUniqueId(), need);
    }

    private void guard(Player p, Block b, Need need, Cancellable e) {
        if (denied(p, b.getLocation(), need)) e.setCancelled(true);
    }

    private void guard(Player p, Entity target, Cancellable e) {
        if (denied(p, target.getLocation(), holds(target) ? Need.STORE : Need.BUILD)) e.setCancelled(true);
    }

    /** 상자, 화로, 깔때기, 독서대처럼 물건이 들어 있는 블록 */
    private static boolean stores(BlockState s) { return s instanceof InventoryHolder; }

    private static Need need(Block b) { return stores(b.getState(false)) ? Need.STORE : Need.BUILD; }

    private static boolean holds(Entity e) {
        return e instanceof ItemFrame || e instanceof ArmorStand || e instanceof InventoryHolder && !(e instanceof AbstractVillager);
    }

    private static Player player(Entity e) {
        return e instanceof Player p ? p : e instanceof Projectile s && s.getShooter() instanceof Player p ? p : null;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) { guard(e.getPlayer(), e.getBlock(), need(e.getBlock()), e); }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        guard(e.getPlayer(), e.getBlock(), need(e.getBlock()), e);
        if (e instanceof BlockMultiPlaceEvent multi) for (var s : multi.getReplacedBlockStates()) guard(e.getPlayer(), s.getBlock(), Need.BUILD, e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFill(PlayerBucketFillEvent e) { guard(e.getPlayer(), e.getBlock(), Need.BUILD, e); }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEmpty(PlayerBucketEmptyEvent e) { guard(e.getPlayer(), e.getBlock(), Need.BUILD, e); }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent e) {
        var b = e.getClickedBlock();
        if (b == null || e.getAction() == Action.LEFT_CLICK_BLOCK || !here(b.getWorld())) return;
        if (denied(e.getPlayer(), b.getLocation(), need(b))) e.setUseInteractedBlock(Event.Result.DENY);
        var item = e.getItem();
        if (item != null && !item.getType().isEdible() && denied(e.getPlayer(), b.getLocation(), Need.BUILD)) e.setUseItemInHand(Event.Result.DENY);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onUse(PlayerInteractEntityEvent e) { if (!(e.getRightClicked() instanceof Player)) guard(e.getPlayer(), e.getRightClicked(), e); }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) { guard(e.getPlayer(), e.getRightClicked(), e); }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent e) { if (e.getPlayer() != null) guard(e.getPlayer(), e.getEntity(), e); }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent e) {
        var p = player(e.getRemover());
        if (p != null) guard(p, e.getEntity(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent e) { if (e.getPlayer() != null) guard(e.getPlayer(), e.getEntity(), e); }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onVehicleDamage(VehicleDamageEvent e) {
        var p = player(e.getAttacker());
        if (p != null) guard(p, e.getVehicle(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onVehicleDestroy(VehicleDestroyEvent e) {
        var p = player(e.getAttacker());
        if (p != null) guard(p, e.getVehicle(), e);
    }

    /** 사람끼리는 다치지 않고, 가축은 그 땅의 사람만 때릴 수 있다 */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        var target = e.getEntity();
        if (!here(target.getWorld())) return;
        var p = player(e.getDamager());
        if (p != null && !p.equals(target)) {
            if (target instanceof Player) e.setCancelled(true);
            else guard(p, target, e);
        } else if (e.getDamager() instanceof Projectile s && s.getShooter() instanceof BlockProjectileSource from
                && at(from.getBlock()) != at(target.getLocation().getBlock())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onShot(ProjectileHitEvent e) {
        var p = player(e.getEntity());
        if (p != null && e.getHitBlock() != null) guard(p, e.getHitBlock(), need(e.getHitBlock()), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHook(PlayerFishEvent e) {
        if (e.getState() == PlayerFishEvent.State.CAUGHT_ENTITY && e.getCaught() != null) guard(e.getPlayer(), e.getCaught(), e);
    }

    /** 남의 땅에 떨어진 물건은 줍지 못한다. 자기가 버린 것은 다시 줍는다 */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player p) || at(e.getItem().getLocation().getBlock()) == null) return;
        if (!p.getUniqueId().equals(e.getItem().getThrower()) && denied(p, e.getItem().getLocation(), Need.BUILD)) e.setCancelled(true);
    }

    // ── 가축. 상점의 스폰알은 땅 안에서만 쓰고, 땅마다 기를 수 있는 수가 정해져 있다 ──

    /** 스폰알에서 나오는 가축, 가축의 스폰알이 아니면 null */
    static EntityType livestock(ItemStack egg) {
        if (!egg(egg)) return null;
        try {
            var type = EntityType.valueOf(egg.getType().name().replace(EGG, ""));
            return type.getEntityClass() != null && Animals.class.isAssignableFrom(type.getEntityClass()) ? type : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean egg(ItemStack item) { return item != null && item.getType().name().endsWith(EGG); }

    private static boolean farmed(Entity e) { return e instanceof Animals && !(e instanceof Tameable); }

    private boolean crowded(Land land) {
        int x = LandGrid.originX(land.cell), z = LandGrid.originZ(land.cell);
        var w = world();
        return w.getNearbyEntities(new BoundingBox(x, w.getMinHeight(), z, x + LandGrid.CELL, w.getMaxHeight(), z + LandGrid.CELL),
                e -> farmed(e) && at(e.getLocation().getBlock()) == land).size() >= plugin.config().land().maxLivestock();
    }

    private void sayCrowded(Player p) { say(p, "이 땅에는 가축이 가득 찼습니다. (최대 " + plugin.config().land().maxLivestock() + "마리)", NamedTextColor.RED); }

    /** 스폰알은 바닐라에 맡기지 않는다. 땅 밖, 물 위, 스포너에 쓰는 길을 모두 막고 여기서 한 마리를 놓는다 */
    @EventHandler(priority = EventPriority.LOW)
    public void onEgg(PlayerInteractEvent e) {
        var p = e.getPlayer();
        if (!e.getAction().isRightClick() || !egg(e.getItem()) || p.getGameMode() == GameMode.CREATIVE && p.hasPermission("jhrpg.admin")) return;
        e.setUseItemInHand(Event.Result.DENY);
        var b = e.getClickedBlock();
        var type = livestock(e.getItem());
        if (b == null || type == null || b.getType().isInteractable() && !p.isSneaking()) return;
        var at = b.isPassable() ? b : b.getRelative(e.getBlockFace());
        if (!here(b.getWorld()) || denied(p, at.getLocation(), Need.BUILD)) {
            say(p, "가축은 내 땅(/땅) 안에서만 놓을 수 있습니다.", NamedTextColor.RED);
            return;
        }
        if (!at.isPassable() || at.isLiquid()) return;
        if (crowded(at(at))) {
            sayCrowded(p);
            return;
        }
        e.getItem().subtract();
        at.getWorld().spawnEntity(at.getLocation().add(0.5, 0, 0.5), type, CreatureSpawnEvent.SpawnReason.SPAWNER_EGG);
        p.swingHand(e.getHand());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFeed(PlayerInteractEntityEvent e) {
        var p = e.getPlayer();
        if (!(e.getRightClicked() instanceof Mob mob)) return;
        var item = p.getInventory().getItem(e.getHand());
        if (egg(item) && !(p.getGameMode() == GameMode.CREATIVE && p.hasPermission("jhrpg.admin"))) {
            e.setCancelled(true); // 바닐라는 같은 종류에게 쓰면 새끼를 놓는다
            return;
        }
        // 새끼를 낳을 자리가 없으면 먹이를 쓰기 전에 알린다. 새끼에게 주는 먹이는 그대로 둔다
        if (!farmed(mob) || !(mob instanceof Animals animal) || !animal.isAdult() || !animal.isBreedItem(item)) return;
        var land = at(mob.getLocation().getBlock());
        if (land == null || !crowded(land)) return;
        e.setCancelled(true);
        if (e.getHand() == EquipmentSlot.HAND) sayCrowded(p);
    }

    // 땅의 경계를 넘는 일. 물, 피스톤, 나무, 발사기로 길이나 이웃 땅을 바꾸지 못하게 한다

    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) { if (at(e.getBlock()) != at(e.getToBlock())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onPush(BlockPistonExtendEvent e) { piston(e, e.getBlocks()); }

    @EventHandler(ignoreCancelled = true)
    public void onPull(BlockPistonRetractEvent e) { piston(e, e.getBlocks()); }

    private void piston(BlockPistonEvent e, List<Block> moved) {
        if (!here(e.getBlock().getWorld())) return;
        var land = at(e.getBlock());
        var dir = e.getDirection();
        boolean out = at(e.getBlock().getRelative(dir)) != land;
        // 물건이 든 블록(항아리, 셜커 상자)은 밀리면 깨져 내용물이 나온다
        for (var b : moved) out |= at(b) != land || at(b.getRelative(dir)) != land || at(b.getRelative(dir.getOppositeFace())) != land || stores(b.getState(false));
        if (out) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent e) {
        var b = e.getBlock();
        if (egg(e.getItem()) || b.getBlockData() instanceof Directional d && at(b) != at(b.getRelative(d.getFacing()))) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onGrow(StructureGrowEvent e) {
        if (here(e.getWorld())) e.getBlocks().removeIf(s -> at(s.getBlock()) != at(e.getLocation().getBlock()));
    }

    @EventHandler(ignoreCancelled = true)
    public void onFertilize(BlockFertilizeEvent e) {
        if (here(e.getBlock().getWorld())) e.getBlocks().removeIf(s -> at(s.getBlock()) != at(e.getBlock()));
    }

    @EventHandler(ignoreCancelled = true)
    public void onPrime(ExplosionPrimeEvent e) { if (here(e.getEntity().getWorld())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent e) { if (here(e.getBlock().getWorld())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onPortal(PortalCreateEvent e) { if (here(e.getWorld())) e.setCancelled(true); }

    /** 몬스터는 나오지 않는다. 가축은 그 땅에 자리가 있을 때만 는다 */
    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.CUSTOM || e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.COMMAND || !here(e.getLocation().getWorld())) return;
        var land = farmed(e.getEntity()) ? at(e.getLocation().getBlock()) : null;
        if (e.getEntity() instanceof Enemy || land != null && crowded(land)) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { invites.remove(e.getPlayer().getUniqueId()); }
}
