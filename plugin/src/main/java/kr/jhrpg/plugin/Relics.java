package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import kr.jhrpg.core.WeaponType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 이름난 무기: 외딴곳에 박혀 있는 무기 셋. 저마다 다른 시험을 이기면 얻고, 한 사람이 하나씩만 얻는다 (다른 사람 것은 그대로 남는다).
 * 산울림은 울리는 순간에 맞춰 당기고, 그믐은 밤에 달아나는 그림자를 쫓고, 이슬길은 창끝을 세 가지 물에 적셔 온다.
 * 얻은 것은 보통 무기처럼 강화·세공·승급·제작하고, 이름과 모습과 버릇(strike)만 다르다. 자리와 글과 숫자는 gear.yml 의 relics.
 * 저장: 플레이어 PDC jhrpg:relic_<무기> = 이슬길을 적신 차례(1부터), 얻었으면 OWNED. 무기에는 jhrpg:relic = 무기 이름 (Weapons).
 */
final class Relics implements Listener {
    /** 이름은 저장 값이자 모델 이름(tools/gen_weapons3d.py 의 RELICS)이라 바꾸지 않는다 */
    enum Kind {
        ECHO(WeaponType.GREATSWORD, 1.15f, 1.55f), GLOOM(WeaponType.DAGGER, 0.6f, 1.05f), DEW(WeaponType.SPEAR, 1f, 1.7f);

        final WeaponType type;
        final String id = name().toLowerCase(Locale.ROOT);
        /** 땅에 박힌 모습의 크기와 높이 */
        final float scale, lift;

        Kind(WeaponType type, float scale, float lift) {
            this.type = type;
            this.scale = scale;
            this.lift = lift;
        }

        static Kind of(String id) {
            for (var k : values()) if (k.id.equals(id)) return k;
            return null;
        }
    }

    /** site: 들판에 흩어진 못의 이름 (Continent.sites). 같은 이름이면 어느 것이든 된다 */
    record Water(String site, String hint) {}

    /** hint: 모험 일지의 소문, found: 처음 만졌을 때, every/power/radius: 버릇의 숫자 */
    record Relic(Kind kind, String name, TextColor color, String lore, int x, int z, String hint, List<String> found, int every, double power, double radius) {
        /** 무기 설명에 적는 버릇 */
        String trait() {
            var n = Weapons.num(power * 100) + "%";
            return switch (kind) {
                case ECHO -> every + "번째 평타마다 메아리: 피해 +" + n + ", 둘레의 적도 " + n;
                case GLOOM -> "등 뒤에서 베는 평타 +" + n;
                case DEW -> every + "번째 평타마다 체력 " + n + " 회복";
            };
        }
    }

    record RelicsConfig(GearConfig.Tier tier, Map<Kind, Relic> all, List<Water> waters) {
        static RelicsConfig load(FileConfiguration c, GearConfig gears) {
            var tier = gears.tier(c.getString("relics.tier", ""));
            if (tier == null) throw new IllegalArgumentException("gear.yml: relics.tier 가 weapon-tiers 에 없음");
            var all = new EnumMap<Kind, Relic>(Kind.class);
            for (var k : Kind.values()) {
                var where = "gear.yml: relics." + k.id;
                var s = c.getConfigurationSection("relics." + k.id);
                if (s == null) throw new IllegalArgumentException(where + " 없음");
                var color = TextColor.fromHexString(s.getString("color", ""));
                if (color == null || s.getStringList("found").isEmpty() || s.getDouble("power") <= 0 || k != Kind.GLOOM && s.getInt("every") < 1) throw new IllegalArgumentException(where + " 의 color, found, power, every 를 확인하세요");
                all.put(k, new Relic(k, s.getString("name", k.id), color, s.getString("lore", ""), s.getInt("x"), s.getInt("z"), s.getString("hint", ""), List.copyOf(s.getStringList("found")), s.getInt("every"), s.getDouble("power"), s.getDouble("radius")));
            }
            var waters = c.getMapList("relics.dew.waters").stream().map(m -> new Water(String.valueOf(m.get("site")), String.valueOf(m.get("hint")))).toList();
            if (waters.isEmpty()) throw new IllegalArgumentException("gear.yml: relics.dew.waters 가 비었음");
            return new RelicsConfig(tier, all, waters);
        }
    }

    private static final int OWNED = -1, LEAVE = 30, BOX = 2;
    /** 산울림: 당기는 횟수, 울리기 전에 고리가 모이는 시간, 일찍·늦게 당겨도 되는 틱 */
    private static final int PULLS = 5, LEAD = 20, EARLY = 4, LATE = 9, HOLD = 5;
    /** 그믐: 따라잡는 횟수, 옮겨 가는 거리, 자리에서 벗어나는 한계, 잡은 것으로 치는 거리 */
    private static final int CATCHES = 6, HOP_MIN = 9, HOP_MAX = 14, ROAM = 18;
    private static final double CATCH = 2.2;

    private record Shown(ItemDisplay weapon, Interaction box, List<Entity> all) {}

    /** 치르고 있는 시험. 무기마다 한 번에 한 사람 */
    private static final class Trial {
        final Player p;
        final Location at;
        /** 지난 틱, 이긴 횟수, 다음에 울리는 때나 그림자를 놓치는 때, 마지막으로 당긴 때 */
        int t, won, due, pulled;
        ItemDisplay shade;

        Trial(Player p, Location at) {
            this.p = p;
            this.at = at;
        }
    }

    private final JhRpgPlugin plugin;
    private final Map<Kind, Shown> shown = new EnumMap<>(Kind.class);
    private final Map<Kind, Trial> trials = new EnumMap<>(Kind.class);
    private final Map<UUID, Integer> hits = new HashMap<>();
    private int turn;

    Relics(JhRpgPlugin plugin) { this.plugin = plugin; }

    private Relic def(Kind k) { return plugin.relicsConfig().all().get(k); }

    void start() {
        var w = Bukkit.getWorld(Continent.WORLD);
        if (w != null) for (var c : w.getLoadedChunks()) show(c);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
    }

    // ── 기록 ──

    private NamespacedKey key(Kind k) { return new NamespacedKey(plugin, "relic_" + k.id); }

    private int step(Player p, Kind k) { return p.getPersistentDataContainer().getOrDefault(key(k), PersistentDataType.INTEGER, 0); }

    private void step(Player p, Kind k, int n) { p.getPersistentDataContainer().set(key(k), PersistentDataType.INTEGER, n); }

    boolean owns(Player p, Kind k) { return step(p, k) == OWNED; }

    boolean any(Player p) {
        for (var k : Kind.values()) if (owns(p, k)) return true;
        return false;
    }

    /** 모험 일지에 적는 소문. 이슬길을 적시는 중이면 다음 물의 수수께끼 */
    List<Component> progress(Player p) {
        var out = new ArrayList<Component>();
        out.add(line("이름난 무기", NamedTextColor.GOLD));
        for (var r : plugin.relicsConfig().all().values()) {
            boolean has = owns(p, r.kind);
            out.add(line((has ? "✔ 「" + r.name + "」  " : "◆ ") + (has ? r.trait() : r.hint), has ? r.color : NamedTextColor.GRAY));
        }
        int wet = step(p, Kind.DEW);
        if (wet > 0) out.add(line("  " + next(wet), NamedTextColor.AQUA));
        return out;
    }

    private String next(int wet) {
        var waters = plugin.relicsConfig().waters();
        return wet > waters.size() ? "창끝이 다 젖었다. 박혀 있던 자리로 돌아가자." : "적실 물 (" + (wet - 1) + "/" + waters.size() + "): " + waters.get(wet - 1).hint();
    }

    // ── 보이기 ──

    @EventHandler
    public void onLoad(ChunkLoadEvent e) {
        if (Continent.here(e.getWorld())) Bukkit.getScheduler().runTask(plugin, () -> { if (e.getChunk().isLoaded()) show(e.getChunk()); });
    }

    private Location spot(World w, Relic r) { return new Location(w, r.x + 0.5, plugin.continent().top(r.x, r.z) + 1, r.z + 0.5); }

    private void show(Chunk c) {
        for (var r : plugin.relicsConfig().all().values()) {
            var old = shown.get(r.kind);
            if (r.x >> 4 != c.getX() || r.z >> 4 != c.getZ() || old != null && old.weapon.isValid()) continue;
            var at = spot(c.getWorld(), r);
            var all = new ArrayList<Entity>();
            // 조각은 모두 한자리에 세우고 모양으로 옮긴다. 옆 청크에 걸치지 않게
            switch (r.kind) {
                case ECHO -> {
                    all.add(rock(at, Material.STONE, 0, 0, 1.7f, 0.35f));
                    all.add(rock(at, Material.MOSSY_COBBLESTONE, 0.9f, 0.7f, 1.1f, 0.9f));
                    all.add(rock(at, Material.ANDESITE, -1f, 0.5f, 1.2f, -0.5f));
                    all.add(rock(at, Material.MOSS_BLOCK, -0.4f, -1f, 0.9f, 0.2f));
                }
                case GLOOM -> {
                    all.add(rock(at, Material.POLISHED_BLACKSTONE, 0, 0, 0.9f, 0.4f));
                    all.add(rock(at, Material.BLACKSTONE, 0.6f, 0.4f, 0.6f, 1f));
                    all.add(rock(at, Material.CRYING_OBSIDIAN, -0.5f, 0.4f, 0.5f, -0.3f));
                }
                case DEW -> {
                    all.add(rock(at, Material.MOSS_BLOCK, 0, 0, 1.2f, 0.4f));
                    all.add(rock(at, Material.PRISMARINE, 0.7f, -0.5f, 0.7f, 1f));
                    all.add(rock(at, Material.MOSSY_STONE_BRICKS, -0.7f, 0.4f, 0.8f, -0.4f));
                }
            }
            var weapon = weapon(at, r.kind);
            var box = at.getWorld().spawn(at, Interaction.class, b -> {
                b.setPersistent(false);
                b.setInteractionWidth(BOX);
                b.setInteractionHeight(3f);
                b.setResponsive(true);
            });
            all.add(weapon);
            all.add(box);
            shown.put(r.kind, new Shown(weapon, box, all));
            for (var p : c.getWorld().getPlayers()) if (owns(p, r.kind)) hide(p, r.kind);
        }
    }

    private static BlockDisplay rock(Location at, Material m, float x, float z, float size, float turn) {
        return at.getWorld().spawn(at, BlockDisplay.class, d -> {
            var q = new Quaternionf().rotateY(turn).rotateX(turn * 0.2f);
            var half = q.transform(new Vector3f(size / 2, size / 2, size / 2)); // 블록 그림은 모서리가 기준이라 가운데로 옮긴다
            d.setBlock(m.createBlockData());
            d.setPersistent(false);
            d.setTransformation(new Transformation(new Vector3f(x, size * 0.18f, z).sub(half), q, new Vector3f(size), new Quaternionf()));
        });
    }

    /** 끝이 땅을 보게 세운 무기 */
    private static ItemDisplay weapon(Location at, Kind k) {
        var item = ItemStack.of(Material.PAPER);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg:weapon/" + k.type.name().toLowerCase(Locale.ROOT) + "_" + k.id));
        return at.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setItemStack(item);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            d.setPersistent(false);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setInterpolationDuration(6);
            pose(d, k, 0, k.scale);
        });
    }

    private static void pose(ItemDisplay d, Kind k, float up, float scale) {
        d.setInterpolationDelay(0);
        d.setTransformation(new Transformation(new Vector3f(0, k.lift * scale / k.scale + up, 0), new Quaternionf().rotateY(0.5f).rotateZ((float) Math.toRadians(135)), new Vector3f(scale), new Quaternionf()));
    }

    private void hide(Player p, Kind k) {
        var s = shown.get(k);
        if (s != null) for (var e : s.all) p.hideEntity(plugin, e);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { for (var k : Kind.values()) if (owns(e.getPlayer(), k)) hide(e.getPlayer(), k); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { hits.remove(e.getPlayer().getUniqueId()); }

    // ── 시험 ──

    @EventHandler
    public void onClick(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !(e.getRightClicked() instanceof Interaction box)) return;
        for (var s : shown.entrySet()) if (s.getValue().box.equals(box)) {
            e.setCancelled(true);
            if (!owns(e.getPlayer(), s.getKey()) && plugin.profiles().get(e.getPlayer()) != null) touch(e.getPlayer(), s.getKey());
            return;
        }
    }

    static boolean night(World w) { return w.getTime() >= 13000 && w.getTime() < 23000; }

    private void touch(Player p, Kind k) {
        var trial = trials.get(k);
        if (trial != null) {
            if (trial.p != p) p.sendMessage(line("다른 사람이 시험을 치르고 있습니다.", NamedTextColor.GRAY));
            else if (k == Kind.ECHO) pull(trial);
            return;
        }
        if (k == Kind.DEW) {
            int wet = step(p, k);
            if (wet > plugin.relicsConfig().waters().size()) {
                win(p, k);
                return;
            }
            if (wet == 0) {
                tell(p, k);
                step(p, k, 1);
            }
            p.sendMessage(line("[이슬길] ", def(k).color).append(line(next(step(p, k)), NamedTextColor.WHITE)));
            return;
        }
        tell(p, k);
        if (k == Kind.GLOOM && !night(p.getWorld())) {
            p.sendMessage(line("한낮에는 날이 보이지 않는다. 달이 뜨면 다시 오자.", NamedTextColor.GRAY));
            return;
        }
        trial = new Trial(p, shown.get(k).weapon.getLocation());
        trials.put(k, trial);
        if (k == Kind.ECHO) {
            trial.due = 50;
            plugin.hud().notice(p, line("고리가 모여 울리는 순간에 우클릭", def(k).color), 3);
        } else {
            rest(k);
            plugin.hud().notice(p, line("달아나는 그림자를 " + CATCHES + "번 따라잡으세요", def(k).color), 3);
            trial.shade = weapon(trial.at, k);
            hop(trial);
        }
    }

    /** 처음 만났을 때의 글 */
    private void tell(Player p, Kind k) {
        for (var s : def(k).found) p.sendMessage(Component.text("  ").append(line(s, TextColor.color(0xB8AFA0)).decorate(net.kyori.adventure.text.format.TextDecoration.ITALIC)));
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.8f, 0.7f);
    }

    private void tick() {
        turn++;
        for (var k : List.copyOf(trials.keySet())) {
            var t = trials.get(k);
            if (!t.p.isOnline() || t.p.isDead() || t.p.getWorld() != t.at.getWorld() || t.p.getLocation().distanceSquared(t.at) > LEAVE * LEAVE || !shown.get(k).weapon.isValid()) {
                end(k);
                continue;
            }
            t.t++;
            if (k == Kind.ECHO) echo(t);
            else gloom(t);
        }
        if (turn % 20 == 0) second();
    }

    private void second() {
        for (var e : shown.entrySet()) {
            var at = e.getValue().weapon.getLocation();
            if (!e.getValue().weapon.isValid()) continue;
            if (e.getKey() == Kind.GLOOM) rest(Kind.GLOOM); // 해가 지고 뜰 때
            if (trials.containsKey(e.getKey()) || e.getKey() == Kind.GLOOM && !night(at.getWorld())) continue;
            var dust = new Particle.DustOptions(Color.fromRGB(def(e.getKey()).color.value()), 1.1f);
            for (var p : at.getWorld().getPlayers()) if (!owns(p, e.getKey()) && p.getLocation().distanceSquared(at) < 32 * 32) p.spawnParticle(Particle.DUST, at.clone().add(0, 1.6, 0), 6, 0.5, 0.9, 0.5, 0, dust);
        }
        var waters = plugin.relicsConfig().waters();
        for (var p : Bukkit.getOnlinePlayers()) {
            int wet = step(p, Kind.DEW);
            if (wet < 1 || wet > waters.size() || !Continent.here(p.getWorld()) || p.isDead() || !near(p, waters.get(wet - 1).site())) continue;
            step(p, Kind.DEW, wet + 1);
            p.spawnParticle(Particle.SPLASH, p.getLocation().add(0, 1, 0), 60, 0.6, 0.6, 0.6, 0.2);
            p.playSound(p.getLocation(), Sound.ITEM_BUCKET_FILL, 1f, 1.3f);
            plugin.hud().notice(p, line("창끝이 물기를 머금었다  " + wet + " / " + waters.size(), def(Kind.DEW).color), 4);
            p.sendMessage(line("[이슬길] ", def(Kind.DEW).color).append(line(next(wet + 1), NamedTextColor.WHITE)));
        }
    }

    private boolean near(Player p, String site) {
        return plugin.continent().sites.stream().anyMatch(s -> s.name().equals(site) && Math.hypot(p.getX() - s.x(), p.getZ() - s.z()) <= s.r() + 1 && Math.abs(p.getY() - s.y()) < 8);
    }

    // 산울림

    private void echo(Trial t) {
        int left = t.due - t.t;
        if (left == 0) {
            t.at.getWorld().playSound(t.at, Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 1.1f);
            t.at.getWorld().playSound(t.at, Sound.BLOCK_BELL_RESONATE, 0.7f, 1.6f);
            t.at.getWorld().spawnParticle(Particle.BLOCK, t.at.clone().add(0, 0.4, 0), 40, 0.8, 0.2, 0.8, 0.1, Material.STONE.createBlockData());
        } else if (left > 0 && left <= LEAD && left % 2 == 0) ring(t.at, 0.9 + 3.6 * left / LEAD, def(Kind.ECHO).color.value());
        else if (left < -LATE) lose(Kind.ECHO, "울림을 놓쳤다. 무기가 도로 가라앉는다.");
    }

    private void pull(Trial t) {
        if (t.pulled > 0 && t.t - t.pulled < HOLD) return; // 한 번 누른 것이 겹쳐 들어온다
        if (t.t < HOLD) return;
        int off = t.t - t.due;
        if (off < -EARLY) {
            lose(Kind.ECHO, "아직 울리지 않았다. 무기가 꿈쩍도 하지 않는다.");
            return;
        }
        t.pulled = t.t;
        t.won++;
        pose(shown.get(Kind.ECHO).weapon, Kind.ECHO, 0.22f * t.won, Kind.ECHO.scale);
        t.at.getWorld().playSound(t.at, Sound.BLOCK_GRINDSTONE_USE, 0.8f, 0.6f + 0.1f * t.won);
        ring(t.at, 3, def(Kind.ECHO).color.value());
        if (t.won == PULLS) win(t.p, Kind.ECHO);
        else {
            t.due = t.t + ThreadLocalRandom.current().nextInt(26, 46);
            plugin.hud().notice(t.p, line(t.won + " / " + PULLS, def(Kind.ECHO).color), 1.5);
        }
    }

    private static void ring(Location at, double r, int color) {
        var dust = new Particle.DustOptions(Color.fromRGB(color), 1.4f);
        for (int i = 0; i < 28; i++) {
            double a = i * Math.PI / 14;
            at.getWorld().spawnParticle(Particle.DUST, at.getX() + Math.cos(a) * r, at.getY() + 0.25, at.getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0, dust);
        }
    }

    // 그믐

    private void gloom(Trial t) {
        var at = t.shade.getLocation();
        if (!t.p.isInsideVehicle() && Math.hypot(t.p.getX() - at.getX(), t.p.getZ() - at.getZ()) <= CATCH && Math.abs(t.p.getY() - at.getY()) < 3) {
            t.won++;
            t.at.getWorld().playSound(at, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1f, 0.9f + 0.1f * t.won);
            if (t.won == CATCHES) win(t.p, Kind.GLOOM);
            else {
                plugin.hud().notice(t.p, line(t.won + " / " + CATCHES, def(Kind.GLOOM).color), 1.5);
                hop(t);
            }
        } else if (t.t >= t.due) lose(Kind.GLOOM, "그림자가 어둠에 녹았다. 돌 위에서 다시 시작하자.");
        else if (t.t % 5 == 0) {
            pose(t.shade, Kind.GLOOM, 0.3f, Kind.GLOOM.scale * (0.55f + 0.45f * Math.min(1, (t.due - t.t) / 50f))); // 사라질수록 작아진다
            at.getWorld().spawnParticle(Particle.DUST, at.add(0, 1, 0), 5, 0.25, 0.5, 0.25, 0, new Particle.DustOptions(Color.fromRGB(def(Kind.GLOOM).color.value()), 1.2f), true);
        }
    }

    /** 그림자를 걸어갈 수 있는 다른 자리로 옮긴다. 달려야 따라잡을 만큼만 기다린다 */
    private void hop(Trial t) {
        var rnd = ThreadLocalRandom.current();
        var from = t.shade.getLocation();
        var to = t.at.clone();
        for (int i = 0; i < 40; i++) {
            double a = rnd.nextDouble(Math.PI * 2), r = rnd.nextDouble(HOP_MIN, HOP_MAX);
            int x = (int) Math.floor(from.getX() + Math.cos(a) * r), z = (int) Math.floor(from.getZ() + Math.sin(a) * r);
            if (Math.hypot(x - t.at.getX(), z - t.at.getZ()) > ROAM) continue;
            int y = plugin.continent().top(x, z) + 1;
            var b = t.at.getWorld().getBlockAt(x, y, z);
            boolean low = b.isPassable() || b.getType() == Material.SNOW || Tag.SLABS.isTagged(b.getType()); // 눈더미와 반 칸은 걸어 오른다
            if (Math.abs(y - t.at.getY()) > 3 || !low || b.isLiquid() || !b.getRelative(0, 1, 0).isPassable() || !b.getRelative(0, 2, 0).isPassable()) continue;
            to = new Location(t.at.getWorld(), x + 0.5, y, z + 0.5);
            break;
        }
        var step = to.toVector().subtract(from.toVector()).multiply(1 / 24.0);
        var dust = new Particle.DustOptions(Color.fromRGB(def(Kind.GLOOM).color.value()), 1f);
        for (int i = 0; i <= 24; i++) t.at.getWorld().spawnParticle(Particle.DUST, from.toVector().add(step.clone().multiply(i)).toLocation(t.at.getWorld()).add(0, 1, 0), 2, 0.1, 0.1, 0.1, 0, dust, true);
        t.shade.teleport(to);
        t.due = t.t + 22 + (int) (4.4 * to.distance(t.p.getLocation()));
    }

    // 끝

    private void lose(Kind k, String why) {
        var p = trials.get(k).p;
        end(k);
        p.playSound(p.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.4f, 0.6f);
        plugin.hud().notice(p, line("다시 처음부터", NamedTextColor.RED), 2);
        p.sendMessage(line(why, NamedTextColor.GRAY));
    }

    private void end(Kind k) {
        var t = trials.remove(k);
        if (t == null) return;
        if (t.shade != null) t.shade.remove();
        var s = shown.get(k);
        if (!s.weapon.isValid()) return;
        rest(k);
    }

    /** 제자리의 모습. 그믐은 낮이거나 그림자가 달아난 동안 보이지 않는다 */
    private void rest(Kind k) {
        var w = shown.get(k).weapon;
        boolean gone = k == Kind.GLOOM && (trials.containsKey(k) || !night(w.getWorld()));
        pose(w, k, 0, gone ? 0 : k.scale);
    }

    private void win(Player p, Kind k) {
        var r = def(k);
        step(p, k, OWNED);
        end(k);
        hide(p, k);
        Jobs.give(p, plugin.weapons().create(r));
        p.showTitle(Title.title(line("「" + r.name + "」의 주인", r.color), line(r.lore, NamedTextColor.WHITE)));
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 0.8f);
        p.spawnParticle(Particle.DUST, p.getLocation().add(0, 1.2, 0), 60, 0.7, 0.9, 0.7, 0, new Particle.DustOptions(Color.fromRGB(r.color.value()), 1.5f));
        p.sendMessage(line("[이름난 무기] ", NamedTextColor.GOLD).append(line("「" + r.name + "」", r.color)).append(line("이(가) 손에 들어왔습니다. " + r.trait(), NamedTextColor.WHITE)));
        plugin.progress().onRelic(p, r);
    }

    void shutdown() {
        for (var t : trials.values()) if (t.shade != null) t.shade.remove();
        for (var s : shown.values()) s.all.forEach(Entity::remove);
    }

    // ── 버릇 ──

    /** 평타 한 번(charge: 휘두르기가 찬 정도)에 무기의 버릇을 더한 피해. 등급에 맞는 레벨이 아니면 버릇도 나오지 않는다 */
    double strike(Player p, LivingEntity target, double damage, double charge) {
        var item = p.getInventory().getItemInMainHand();
        var k = plugin.weapons().relic(item);
        if (k == null || charge < 0.5 || plugin.profiles().get(p).level() < plugin.weapons().tier(item).level()) return damage;
        var r = def(k);
        if (k == Kind.GLOOM) {
            var face = target.getLocation().getDirection().setY(0);
            var to = p.getLocation().toVector().subtract(target.getLocation().toVector()).setY(0);
            if (face.lengthSquared() < 1e-6 || to.lengthSquared() < 1e-6 || face.normalize().dot(to.normalize()) > -0.3) return damage;
            target.getWorld().spawnParticle(Particle.DUST, target.getLocation().add(0, target.getHeight() * 0.6, 0), 8, 0.2, 0.3, 0.2, 0, new Particle.DustOptions(Color.fromRGB(r.color.value()), 1f));
            return damage * (1 + r.power);
        }
        if (hits.merge(p.getUniqueId(), 1, Integer::sum) < r.every) return damage;
        hits.remove(p.getUniqueId());
        if (k == Kind.DEW) {
            p.heal(p.getAttribute(Attribute.MAX_HEALTH).getValue() * r.power);
            p.spawnParticle(Particle.SPLASH, p.getLocation().add(0, 0.6, 0), 14, 0.4, 0.3, 0.4, 0.1);
            p.playSound(p.getLocation(), Sound.BLOCK_POINTED_DRIPSTONE_DRIP_WATER, 1f, 1.2f);
            return damage;
        }
        var at = target.getLocation();
        ring(at, r.radius * 0.6, r.color.value());
        at.getWorld().playSound(at, Sound.BLOCK_BELL_RESONATE, 0.35f, 1.8f);
        // 지금 맞는 일이 끝난 뒤에 퍼진다
        Bukkit.getScheduler().runTask(plugin, () -> { for (var foe : Skills.enemiesNear(at, r.radius)) if (foe != target) plugin.combat().skillDamage(p, foe, damage * r.power); });
        return damage * (1 + r.power);
    }
}
