package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import kr.jhrpg.plugin.QuestConfig.Person;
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
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 바람 활터: 활터지기에게 활을 빌려 45초 동안 솟아오르는 과녁을 쏜다. 무기와 레벨은 상관없고, 옆바람이 화살을 민다. 한 번에 한 사람.
 * 자리는 continent.yml 의 wind_range (Landmarks.range), 활터지기는 quests.yml 의 story.people, 메달과 골드는 config.yml 의 archery.
 * 빌린 활과 화살은 표시를 달아 끝나거나 나가거나 다시 들어올 때 거둔다. 저장: 플레이어 PDC jhrpg:range_best, jhrpg:range_paid = "날짜 오늘 받은 골드".
 */
final class Archery implements Listener {
    record Medal(String name, TextColor color, int score, long gold) {
        /** 낮은 것부터 */
        static List<Medal> load(FileConfiguration c) {
            var out = new ArrayList<Medal>();
            for (var m : c.getMapList("archery.medals")) {
                var color = TextColor.fromHexString(String.valueOf(m.get("color")));
                if (color == null || !(m.get("score") instanceof Number s) || !(m.get("gold") instanceof Number g)) throw new IllegalArgumentException("config.yml: archery.medals 의 color, score, gold 를 확인하세요");
                if (!out.isEmpty() && (s.intValue() <= out.getLast().score || g.longValue() < out.getLast().gold)) throw new IllegalArgumentException("config.yml: archery.medals 는 점수와 골드가 낮은 것부터 적어야 함");
                out.add(new Medal(String.valueOf(m.get("name")), color, s.intValue(), g.longValue()));
            }
            if (out.isEmpty()) throw new IllegalArgumentException("config.yml: archery.medals 가 비었음");
            return List.copyOf(out);
        }
    }

    /** 과녁이 서는 줄. x: 터 한가운데에서 동쪽으로, y: 바닥에서 과녁 한가운데까지, points: 가운데·안쪽·바깥 */
    private record Row(double x, double y, double radius, int[] points) {}

    private static final Row[] ROWS = {new Row(-2, 1.6, 0.85, new int[]{10, 6, 3}), new Row(7, 2.7, 0.95, new int[]{15, 9, 5}), new Row(17, 3.8, 1.05, new int[]{20, 12, 7})};
    /** 과녁 그림(tools/gen_range.py)의 고리와 같아야 한다 */
    private static final double INNER = 0.35, MIDDLE = 0.7;
    private static final int READY = 60, PLAY = 45 * 20, RUSH = 15 * 20, GUST = 9 * 20, STAY = 70, MAX_STREAK = 5, SIDE = 7;
    /** 바람 1 이 화살을 한 틱에 미는 빠르기 */
    private static final double PUSH = 0.005;
    private static final String KEEPER = "hangyeol", PLACE = "wind_range";
    private static final TextColor WIND = TextColor.color(0x9FE3FF);

    private static final class Target {
        final ItemDisplay view;
        final Row row;
        final int born;
        double z, drift;

        Target(ItemDisplay view, Row row, double z, int born) {
            this.view = view;
            this.row = row;
            this.z = z;
            this.born = born;
        }
    }

    private static final class Shot {
        final AbstractArrow arrow;
        Vector last;
        int age;

        Shot(AbstractArrow arrow, Vector last) {
            this.arrow = arrow;
            this.last = last;
        }
    }

    private static final class Game {
        final Player p;
        final List<Target> targets = new ArrayList<>();
        final List<Shot> shots = new ArrayList<>();
        final List<Row> bag = new ArrayList<>();
        int t, score, streak, hits, wind, next;
        /** 활을 쥐여 주느라 옮긴 물건과 그 칸 */
        ItemStack moved;
        int slot, to = -1;

        Game(Player p) { this.p = p; }
    }

    private final JhRpgPlugin plugin;
    private final NamespacedKey toolKey, bestKey, paidKey;
    private final List<Entity> decor = new ArrayList<>();
    private final List<Entity> idle = new ArrayList<>();
    private final List<ItemDisplay> flags = new ArrayList<>();
    private TextDisplay board;
    private Game game;
    private int clock;

    Archery(JhRpgPlugin plugin) {
        this.plugin = plugin;
        toolKey = new NamespacedKey(plugin, "range_tool");
        bestKey = new NamespacedKey(plugin, "range_best");
        paidKey = new NamespacedKey(plugin, "range_paid");
    }

    void start() { Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1, 1); }

    void shutdown() {
        if (game != null) stop("서버를 다시 켜느라 놀이를 멈췄습니다.");
        clear();
    }

    int best(Player p) { return p.getPersistentDataContainer().getOrDefault(bestKey, PersistentDataType.INTEGER, 0); }

    /** 가장 높은 메달을 받을 만큼 쏜 적이 있는지 (칭호) */
    boolean ace(Player p) { return best(p) >= plugin.medals().getLast().score; }

    boolean playing(Player p) { return game != null && game.p.equals(p); }

    /** 활터에서 빌린 활이나 화살인지 */
    boolean borrowed(ItemStack item) { return item != null && item.getPersistentDataContainer().has(toolKey); }

    // ── 자리 ──

    private Continent.Place place() { return plugin.continent().places.get(PLACE); }

    private Location at(World w, double x, double y, double z) {
        var q = place();
        return new Location(w, q.x() + 0.5 + x, q.y() + 1 + y, q.z() + 0.5 + z);
    }

    /** 활을 쏘는 마루 위 */
    private boolean inside(Player p) {
        if (!p.isOnline() || p.isDead() || !Continent.here(p.getWorld())) return false;
        var d = p.getLocation().subtract(at(p.getWorld(), 0, 0, 0));
        return d.getX() > -22 && d.getX() < -13 && Math.abs(d.getZ()) < 8.5 && d.getY() > -1 && d.getY() < 5;
    }

    // ── 꾸밈 ──

    private void decor() {
        var w = Bukkit.getWorld(Continent.WORLD);
        if (w == null) return;
        var mid = at(w, 0, 0, 0);
        boolean near = w.getPlayers().stream().anyMatch(p -> p.getLocation().distanceSquared(mid) < 90 * 90);
        if (!near) {
            if (game == null) clear();
            return;
        }
        if (!decor.isEmpty() && decor.stream().allMatch(Entity::isValid)) {
            if (game == null) idle();
            return;
        }
        for (double x : new double[]{-22, -4, 7, 20}) for (int z : new int[]{-10, 10}) if (!w.isChunkLoaded(at(w, x, 0, z).getBlockX() >> 4, at(w, x, 0, z).getBlockZ() >> 4)) return;
        clear();
        board = w.spawn(at(w, 19, 7.2, 0).setRotation(90, 0), TextDisplay.class, d -> {
            d.setPersistent(false);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setBackgroundColor(Color.fromARGB(150, 18, 22, 34));
            d.setLineWidth(400);
            d.setViewRange(2);
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(8), new Quaternionf()));
        });
        decor.add(board);
        flags.clear();
        for (int z : new int[]{-9, 9}) {
            var f = model(at(w, -4, 5.2, z), "range/pennant");
            f.setInterpolationDuration(10);
            flags.add(f);
        }
        decor.addAll(flags);
        blow(0);
        board();
        if (game == null) idle();
    }

    /** 아무도 쏘지 않을 때 줄마다 하나씩 세워 두는 과녁 */
    private void idle() {
        if (!idle.isEmpty() && idle.stream().allMatch(Entity::isValid)) return;
        idle.forEach(Entity::remove);
        idle.clear();
        for (int i = 0; i < ROWS.length; i++) idle.add(target(ROWS[i], (i - 1) * -4));
    }

    private void clear() {
        decor.forEach(Entity::remove);
        decor.clear();
        idle.forEach(Entity::remove);
        idle.clear();
    }

    private static ItemDisplay model(Location at, String model) {
        return at.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setItemStack(Town.prop(model));
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            d.setPersistent(false);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTeleportDuration(1);
        });
    }

    private ItemDisplay target(Row row, double z) {
        var d = model(at(Bukkit.getWorld(Continent.WORLD), row.x, row.y, z).setRotation(-90, 0), "range/target");
        size(d, 0.01f);
        d.setInterpolationDuration(4);
        Bukkit.getScheduler().runTaskLater(plugin, () -> { // 바닥에서 솟는다
            d.setInterpolationDelay(0);
            size(d, (float) row.radius * 2);
        }, 2);
        return d;
    }

    private static void size(ItemDisplay d, float s) { d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(s), new Quaternionf())); }

    /** 깃발은 바람이 부는 쪽으로 날리고, 약할수록 처진다. ItemDisplay 는 모델을 뒤로 돌려 그린다 */
    private void blow(int wind) {
        for (var f : flags) {
            f.setInterpolationDelay(0);
            f.setTransformation(new Transformation(new Vector3f(), new Quaternionf().rotateY((float) Math.toRadians(wind < 0 ? -90 : 90)).rotateZ((float) Math.toRadians(-20 * (4 - Math.abs(wind)))), new Vector3f(1.6f), new Quaternionf()));
        }
    }

    private void board() {
        if (board == null || !board.isValid()) return;
        var g = game;
        if (g == null) {
            var top = plugin.progress().range();
            board.text(line("바람 활터\n", NamedTextColor.GOLD).append(line(top == null ? "첫 기록을 기다립니다" : "최고 기록  " + top.getKey() + "  " + top.getValue() + "점", NamedTextColor.WHITE)));
            return;
        }
        int left = Math.min(PLAY, READY + PLAY - g.t);
        board.text(line(g.p.getName() + "  ", NamedTextColor.GOLD).append(line(g.score + "점", NamedTextColor.WHITE))
                .append(line(g.streak > 1 ? "  " + g.streak + "연속" : "", NamedTextColor.YELLOW)).append(Component.newline())
                .append(line("남은 " + Math.ceilDiv(left, 20) + "초   ", left <= RUSH ? NamedTextColor.RED : NamedTextColor.GRAY)).append(line(wind(g.wind), WIND)));
    }

    /** 쏘는 사람이 보는 쪽으로 적은 바람. 동쪽을 보고 쏘니 +z 가 오른쪽이다 */
    private static String wind(int w) { return w == 0 ? "바람 없음" : w < 0 ? "바람 " + "◀".repeat(-w) : "바람 " + "▶".repeat(w); }

    // ── 시작과 끝 ──

    /** 활터지기에게 말을 걸었으면 true */
    boolean talk(Player p, Person who) {
        if (!who.id().equals(KEEPER)) return false;
        int best = best(p);
        var lines = new ArrayList<>(best == 0 ? who.before() : who.after());
        lines.add((best == 0 ? "" : "네 기록은 " + best + "점이고. ") + "오늘 더 받을 수 있는 상은 " + (plugin.medals().getLast().gold - paid(p)) + "G야. 쏴 볼래?");
        plugin.story().page(p, who, lines, 0, "활 빌리기", this::begin);
        return true;
    }

    private void begin(Player p) {
        if (plugin.profiles().get(p) == null) return;
        if (game != null) {
            p.sendMessage(line(game.p == p ? "이미 쏘고 있습니다." : game.p.getName() + " 님이 쏘고 있습니다. 끝나면 다시 오세요.", NamedTextColor.GRAY));
            return;
        }
        if (board == null || !board.isValid() || !inside(p)) {
            p.sendMessage(line("마루 위에 올라와서 말을 걸어 주세요.", NamedTextColor.GRAY));
            return;
        }
        plugin.mounts().off(p);
        var g = new Game(p);
        if (!lend(g)) {
            p.sendMessage(line("활과 화살을 넣게 가방을 두 칸 비워 주세요.", NamedTextColor.RED));
            return;
        }
        game = g;
        idle.forEach(Entity::remove);
        idle.clear();
        blow(0);
        board();
        plugin.hud().notice(p, line("솟아오르는 과녁을 쏘세요. 깃발이 바람을 알려 줍니다", WIND), 4);
    }

    private boolean lend(Game g) {
        var inv = g.p.getInventory();
        var free = new ArrayList<Integer>();
        for (int i = 35; i >= 0; i--) if (inv.getItem(i) == null) free.add(i); // 뒤쪽 칸부터
        if (free.size() < 2) return false;
        g.slot = inv.getHeldItemSlot();
        var held = inv.getItem(g.slot);
        if (held != null) {
            g.to = free.getFirst();
            g.moved = held.clone();
            inv.setItem(g.to, held);
        }
        var bow = ItemStack.of(Material.BOW);
        bow.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg:weapon/bow"));
        bow.setData(DataComponentTypes.ITEM_NAME, line("활터에서 빌린 활", WIND));
        bow.addUnsafeEnchantment(Enchantment.INFINITY, 1);
        bow.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, false);
        bow.editMeta(m -> m.setUnbreakable(true));
        bow.editPersistentDataContainer(d -> d.set(toolKey, PersistentDataType.BYTE, (byte) 1));
        inv.setItem(g.slot, bow);
        if (!inv.contains(Material.ARROW)) {
            var arrow = ItemStack.of(Material.ARROW);
            arrow.editPersistentDataContainer(d -> d.set(toolKey, PersistentDataType.BYTE, (byte) 1));
            inv.addItem(arrow);
        }
        return true;
    }

    private void takeBack(Player p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) if (borrowed(inv.getItem(i))) inv.setItem(i, null);
        if (borrowed(p.getItemOnCursor())) p.setItemOnCursor(null);
    }

    /** 놀이를 거두고 하던 사람을 돌려준다 */
    private Game close() {
        var g = game;
        game = null;
        g.targets.forEach(t -> t.view.remove());
        g.shots.forEach(s -> s.arrow.remove());
        takeBack(g.p);
        var inv = g.p.getInventory();
        if (g.moved != null && inv.getItem(g.slot) == null && g.moved.equals(inv.getItem(g.to))) {
            inv.setItem(g.slot, inv.getItem(g.to));
            inv.setItem(g.to, null);
        }
        blow(0);
        board();
        return g;
    }

    private void stop(String why) { close().p.sendMessage(line(why, NamedTextColor.GRAY)); }

    private long paid(Player p) {
        var s = p.getPersistentDataContainer().getOrDefault(paidKey, PersistentDataType.STRING, "").split(" ");
        return s.length == 2 && s[0].equals(LocalDate.now().toString()) ? Long.parseLong(s[1]) : 0;
    }

    private void finish() {
        var g = close();
        var p = g.p;
        var pdc = p.getPersistentDataContainer();
        int before = best(p);
        if (g.score > before) pdc.set(bestKey, PersistentDataType.INTEGER, g.score);
        Medal medal = null;
        for (var m : plugin.medals()) if (g.score >= m.score) medal = m;
        var tag = line("[바람 활터] ", WIND);
        p.sendMessage(tag.append(line(g.score + "점", NamedTextColor.WHITE)).append(line("  맞힌 과녁 " + g.hits + "개", NamedTextColor.GRAY))
                .append(medal == null ? line("  " + plugin.medals().getFirst().score + "점부터 메달을 받습니다", NamedTextColor.GRAY) : line("  " + medal.name, medal.color))
                .append(line(g.score > before && before > 0 ? "  새 기록!" : "", NamedTextColor.YELLOW)));
        long gold = medal == null ? 0 : medal.gold - paid(p);
        if (gold > 0) { // 하루에 가장 좋은 메달의 골드까지만
            pdc.set(paidKey, PersistentDataType.STRING, LocalDate.now() + " " + medal.gold);
            plugin.profiles().get(p).addGold(gold);
            p.sendMessage(tag.append(line("오늘의 상 +" + gold + "G", NamedTextColor.GOLD)));
        }
        plugin.hud().notice(p, line(g.score + "점" + (medal == null ? "" : "  " + medal.name), medal == null ? NamedTextColor.WHITE : medal.color), 4);
        p.playSound(p.getLocation(), medal == null ? Sound.BLOCK_NOTE_BLOCK_BASS : Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.2f);
        plugin.progress().onRange(p, g.score);
        board();
    }

    // ── 쏘기 ──

    private void tick() {
        if (++clock % 20 == 0) decor();
        var g = game;
        if (g == null) return;
        if (!inside(g.p) || !decor.stream().allMatch(Entity::isValid)) {
            stop("마루를 벗어나 놀이를 멈췄습니다.");
            return;
        }
        g.t++;
        if (g.t <= READY) {
            if (g.t % 20 == 1) {
                plugin.hud().notice(g.p, line(String.valueOf((READY - g.t) / 20 + 1), NamedTextColor.YELLOW), 1);
                g.p.playSound(g.p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
            }
            if (g.t == READY) g.p.playSound(g.p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.6f);
            return;
        }
        int played = g.t - READY;
        if (played >= PLAY) {
            finish();
            return;
        }
        if (played % GUST == 0) gust(g);
        for (var s : List.copyOf(g.shots)) fly(g, s);
        targets(g, played >= PLAY - RUSH);
        if (played % 10 == 0) board();
    }

    private void gust(Game g) {
        int was = g.wind;
        while (g.wind == was) g.wind = ThreadLocalRandom.current().nextInt(-3, 4);
        blow(g.wind);
        g.p.playSound(g.p.getLocation(), Sound.ENTITY_BREEZE_IDLE_AIR, 0.6f, 1.2f);
    }

    private void targets(Game g, boolean rush) {
        g.targets.removeIf(t -> {
            if (g.t - t.born < STAY) return false;
            t.view.remove();
            return true;
        });
        for (var t : g.targets) {
            if (t.drift == 0) continue;
            t.z += t.drift;
            if (Math.abs(t.z) > SIDE) t.drift = -Math.signum(t.z) * Math.abs(t.drift);
            t.view.teleport(at(t.view.getWorld(), t.row.x, t.row.y, t.z).setRotation(-90, 0));
        }
        if (g.targets.size() >= (rush ? 3 : 2) || g.t < g.next) return;
        if (g.bag.isEmpty()) {
            g.bag.addAll(List.of(ROWS[0], ROWS[1], ROWS[1], ROWS[2]));
            Collections.shuffle(g.bag);
        }
        var row = g.bag.removeLast();
        double z;
        do z = ThreadLocalRandom.current().nextDouble(-SIDE, SIDE);
        while (tooClose(g, row, z));
        var t = new Target(target(row, z), row, z, g.t);
        if (rush) t.drift = ThreadLocalRandom.current().nextBoolean() ? 0.07 : -0.07;
        g.targets.add(t);
        g.next = g.t + 6;
        g.p.playSound(t.view.getLocation(), Sound.BLOCK_WOODEN_TRAPDOOR_OPEN, 1.5f, 1.3f);
    }

    private static boolean tooClose(Game g, Row row, double z) { return g.targets.stream().anyMatch(t -> t.row == row && Math.abs(t.z - z) < 3); }

    /** 화살이 한 틱 동안 지난 선이 과녁의 면을 뚫었는지 본다. 과녁은 부딪히는 몸이 없다 */
    private void fly(Game g, Shot s) {
        var now = s.arrow.getLocation().toVector();
        var from = s.last;
        s.last = now;
        for (var t : g.targets.stream().sorted((a, b) -> Double.compare(a.row.x, b.row.x)).toList()) {
            var c = at(s.arrow.getWorld(), t.row.x, t.row.y, t.z).toVector();
            if (from.getX() >= c.getX() || now.getX() < c.getX()) continue;
            var cross = from.clone().add(now.clone().subtract(from).multiply((c.getX() - from.getX()) / (now.getX() - from.getX())));
            double off = Math.hypot(cross.getY() - c.getY(), cross.getZ() - c.getZ()) / t.row.radius;
            if (off > 1) continue;
            hit(g, t, cross.toLocation(s.arrow.getWorld()), off <= INNER ? 0 : off <= MIDDLE ? 1 : 2);
            s.arrow.remove();
            g.shots.remove(s);
            return;
        }
        if (!s.arrow.isValid() || s.arrow.isInBlock() || ++s.age > 60) {
            s.arrow.remove();
            g.shots.remove(s);
            g.streak = 0;
            return;
        }
        s.arrow.setVelocity(s.arrow.getVelocity().add(new Vector(0, 0, g.wind * PUSH)));
    }

    private void hit(Game g, Target t, Location at, int ring) {
        int got = t.row.points[ring] + Math.min(g.streak, MAX_STREAK);
        g.streak++;
        g.hits++;
        g.score += got;
        g.targets.remove(t);
        t.view.remove();
        var color = ring == 0 ? NamedTextColor.GOLD : ring == 1 ? NamedTextColor.YELLOW : NamedTextColor.WHITE;
        var pop = at.getWorld().spawn(at.clone().add(-0.3, 0.6, 0), TextDisplay.class, d -> {
            d.setPersistent(false);
            d.text(line("+" + got, color));
            d.setBillboard(Display.Billboard.CENTER);
            d.setBackgroundColor(Color.fromARGB(0));
            d.setShadowed(true);
            d.setBrightness(new Display.Brightness(15, 15));
            float s = 1.6f + (float) (t.row.x + 2) * 0.09f; // 먼 줄도 읽히게
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(s), new Quaternionf()));
        });
        Bukkit.getScheduler().runTaskLater(plugin, pop::remove, 18);
        at.getWorld().spawnParticle(Particle.BLOCK, at, 14, 0.2, 0.3, 0.3, 0, Material.STRIPPED_BIRCH_LOG.createBlockData());
        g.p.playSound(g.p.getLocation(), Sound.ENTITY_ARROW_HIT_PLAYER, 0.7f, ring == 0 ? 1.6f : ring == 1 ? 1.25f : 1f);
        board();
    }

    @EventHandler
    public void onShoot(EntityShootBowEvent e) {
        if (!borrowed(e.getBow())) return;
        var g = game;
        if (g == null || e.getEntity() != g.p || g.t <= READY || !(e.getProjectile() instanceof AbstractArrow arrow)) {
            e.setCancelled(true);
            return;
        }
        arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        arrow.setPersistent(false);
        g.shots.add(new Shot(arrow, arrow.getLocation().toVector()));
    }

    /** 활터의 화살은 아무도 다치게 하지 않고 지나간다 */
    @EventHandler
    public void onHit(ProjectileHitEvent e) {
        if (e.getHitEntity() != null && game != null && game.shots.stream().anyMatch(s -> s.arrow.equals(e.getEntity()))) e.setCancelled(true);
    }

    // ── 빌린 활 지키기 ──

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) { if (borrowed(e.getItemDrop().getItemStack())) e.setCancelled(true); }

    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent e) { if (borrowed(e.getMainHandItem()) || borrowed(e.getOffHandItem())) e.setCancelled(true); }

    /** 쏘는 동안에는 가방을 만지지 않는다. 숫자 키로 옮기는 것까지 한꺼번에 막는다 */
    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent e) { if (game != null && e.getWhoClicked() == game.p) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) { if (game != null && e.getPlayer() == game.p) stop("명령어를 써서 놀이를 멈췄습니다."); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) { if (game != null && e.getPlayer() == game.p) close(); }

    /** 서버가 갑자기 꺼져 남은 활 */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) { takeBack(e.getPlayer()); }
}
