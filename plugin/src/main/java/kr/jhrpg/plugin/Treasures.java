package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 대륙에 숨은 별빛 크리스탈. 사람마다 한 번씩 얻고, 얻은 것은 그 사람에게만 사라진다.
 * 크리스탈을 셋 모을 때마다 대시(웅크리기 두 번)를 한 번 더 쓸 수 있다. 자리는 continent.yml 의 treasure.
 */
final class Treasures implements Listener {
    /** 웅크리기를 이 시간 안에 두 번 하면 대시 */
    private static final long DOUBLE_MS = 300;
    private static final double SPEED = 1.35, LIFT = 0.22;
    private static final int SPIN_TICKS = 40, HEAR = 20;
    private static final TextColor STAR = TextColor.color(0x9FE8FF);

    private record Crystal(int x, int y, int z, String hint) {
        Location at(World w) { return new Location(w, x + 0.5, y, z + 0.5); }
    }

    private record Shown(int index, ItemDisplay display, Interaction box) {}

    private final JhRpgPlugin plugin;
    private final List<Crystal> crystals = new ArrayList<>();
    private final NamespacedKey key;
    private final int perDash, rechargeSec;
    private final List<Shown> shown = new ArrayList<>();
    private final Map<UUID, Long> sneaked = new HashMap<>();
    /** 쓴 대시가 돌아오는 때 */
    private final Map<UUID, Deque<Long>> used = new HashMap<>();
    private int turn;

    Treasures(JhRpgPlugin plugin) {
        this.plugin = plugin;
        var c = YamlConfiguration.loadConfiguration(new InputStreamReader(plugin.getResource("continent.yml"), StandardCharsets.UTF_8)).getConfigurationSection("treasure");
        perDash = c.getInt("per-dash");
        rechargeSec = c.getInt("recharge");
        for (var m : c.getMapList("crystals")) crystals.add(new Crystal((int) m.get("x"), (int) m.get("y"), (int) m.get("z"), (String) m.get("hint")));
        if (crystals.size() > Long.SIZE) throw new IllegalStateException("continent.yml: treasure.crystals 는 " + Long.SIZE + "개까지");
        key = new NamespacedKey(plugin, "found_crystal");
    }

    void start() {
        var w = Bukkit.getWorld(Continent.WORLD);
        if (w != null) for (var c : w.getLoadedChunks()) show(c);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, SPIN_TICKS, SPIN_TICKS);
    }

    // ── 기록: 얻은 것의 비트. 목록의 차례가 곧 비트라서 continent.yml 에는 뒤에만 더한다 ──

    private long found(Player p) { return p.getPersistentDataContainer().getOrDefault(key, PersistentDataType.LONG, 0L); }

    private int count(Player p) { return Long.bitCount(found(p)); }

    int dashes(Player p) { return count(p) / perDash; }

    // ── 보이기 ──

    @EventHandler
    public void onLoad(ChunkLoadEvent e) {
        if (Continent.here(e.getWorld())) Bukkit.getScheduler().runTask(plugin, () -> { if (e.getChunk().isLoaded()) show(e.getChunk()); });
    }

    private void show(Chunk c) {
        shown.removeIf(s -> !s.display.isValid());
        for (int i = 0; i < crystals.size(); i++) {
            var t = crystals.get(i);
            int index = i;
            if (t.x >> 4 != c.getX() || t.z >> 4 != c.getZ() || shown.stream().anyMatch(s -> s.index == index)) continue;
            var at = t.at(c.getWorld());
            var item = ItemStack.of(Material.PAPER);
            item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg:treasure/crystal"));
            var display = c.getWorld().spawn(at.clone().add(0, 0.8, 0), ItemDisplay.class, d -> {
                d.setItemStack(item);
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                d.setPersistent(false);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setInterpolationDuration(SPIN_TICKS);
            });
            var box = c.getWorld().spawn(at, Interaction.class, b -> {
                b.setPersistent(false);
                b.setInteractionWidth(1.1f);
                b.setInteractionHeight(1.5f);
                b.setResponsive(true);
            });
            var s = new Shown(i, display, box);
            shown.add(s);
            for (var p : c.getWorld().getPlayers()) if (has(p, s)) hide(p, s);
        }
    }

    private boolean has(Player p, Shown s) { return (found(p) >> s.index & 1) != 0; }

    private void hide(Player p, Shown s) {
        p.hideEntity(plugin, s.display);
        p.hideEntity(plugin, s.box);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { for (var s : shown) if (has(e.getPlayer(), s)) hide(e.getPlayer(), s); }

    /** 천천히 돌리고, 아직 얻지 않은 사람이 가까이 오면 반짝이며 소리를 낸다 */
    private void tick() {
        shown.removeIf(s -> !s.display.isValid());
        turn++;
        for (var s : shown) {
            var t = s.display.getTransformation();
            s.display.setInterpolationDelay(0);
            s.display.setTransformation(new org.bukkit.util.Transformation(t.getTranslation(), new Quaternionf().rotateY((float) (turn * Math.PI / 2)), t.getScale(), t.getRightRotation()));
            var at = s.display.getLocation();
            for (var p : at.getWorld().getPlayers()) {
                if (has(p, s) || p.getLocation().distanceSquared(at) > HEAR * HEAR) continue;
                p.spawnParticle(Particle.END_ROD, at, 5, 0.35, 0.4, 0.35, 0.01);
                p.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.2f, 1.2f);
            }
        }
    }

    // ── 얻기 ──

    @EventHandler
    public void onClick(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !(e.getRightClicked() instanceof Interaction)) return;
        for (var s : shown) if (s.box.equals(e.getRightClicked())) {
            e.setCancelled(true);
            if (!has(e.getPlayer(), s) && plugin.profiles().get(e.getPlayer()) != null) take(e.getPlayer(), s);
            return;
        }
    }

    private void take(Player p, Shown s) {
        p.getPersistentDataContainer().set(key, PersistentDataType.LONG, found(p) | 1L << s.index);
        hide(p, s);
        int n = count(p);
        var at = s.display.getLocation();
        p.spawnParticle(Particle.FIREWORK, at, 30, 0.2, 0.3, 0.2, 0.12);
        p.playSound(at, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.4f);
        plugin.hud().notice(p, line("별빛 크리스탈  " + n + " / " + crystals.size(), STAR), 4);
        if (n % perDash == 0) p.sendMessage(line("[보물] ", STAR).append(line("대시를 " + n / perDash + "번까지 이어 쓸 수 있습니다! ", NamedTextColor.WHITE)).append(line("(웅크리기를 빠르게 두 번)", NamedTextColor.YELLOW)));
        else p.sendMessage(line("[보물] ", STAR).append(line(perDash - n % perDash + "개를 더 찾으면 대시가 늘어납니다.", NamedTextColor.WHITE)));
    }

    /** 모험 일지에 적는 진행과 남은 크리스탈의 수수께끼 */
    List<Component> progress(Player p) {
        var out = new ArrayList<Component>();
        out.add(line("숨은 보물", STAR));
        out.add(line("별빛 크리스탈  " + count(p) + " / " + crystals.size(), STAR));
        out.add(line("크리스탈 " + perDash + "개마다 대시 +1 (지금 " + dashes(p) + "번)", NamedTextColor.WHITE));
        out.add(line("대시: 웅크리기를 빠르게 두 번", NamedTextColor.GRAY));
        long got = found(p);
        for (int i = 0; i < crystals.size(); i++) {
            if (i == 0) out.add(Component.empty());
            boolean has = (got >> i & 1) != 0;
            out.add(line((has ? "✔ " : "◆ ") + crystals.get(i).hint, has ? NamedTextColor.GREEN : NamedTextColor.GRAY));
        }
        return out;
    }

    // ── 대시 ──

    @EventHandler(ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent e) {
        if (!e.isSneaking()) return;
        var p = e.getPlayer();
        long now = System.currentTimeMillis();
        var last = sneaked.put(p.getUniqueId(), now);
        if (last == null || now - last > DOUBLE_MS) return;
        sneaked.remove(p.getUniqueId());
        dash(p, now);
    }

    private void dash(Player p, long now) {
        int max = dashes(p);
        if (max == 0 || p.isDead() || p.isInsideVehicle() || p.isFlying() || p.isGliding() || p.isInWater() || p.getGameMode() == GameMode.SPECTATOR) return;
        var spent = used.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
        while (!spent.isEmpty() && spent.peek() <= now) spent.poll();
        if (spent.size() >= max) {
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.5f, 0.6f);
            return;
        }
        // 한 번씩 차례로 돌아온다
        spent.add((spent.isEmpty() ? now : spent.peekLast()) + rechargeSec * 1000L);
        var dir = direction(p);
        p.setVelocity(dir.multiply(SPEED).setY(LIFT));
        p.setFallDistance(0);
        p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation().add(0, 0.2, 0), 8, 0.25, 0.05, 0.25, 0.03);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_BREEZE_JUMP, 0.5f, 1.5f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline()) p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_CLUSTER_STEP, 0.7f, 1.6f); }, (spent.peekLast() - now) / 50);
    }

    /** 누르고 있는 방향키 쪽. 아무것도 안 눌렀으면 바라보는 쪽 */
    private static Vector direction(Player p) {
        var in = p.getCurrentInput();
        double front = (in.isForward() ? 1 : 0) - (in.isBackward() ? 1 : 0), left = (in.isLeft() ? 1 : 0) - (in.isRight() ? 1 : 0);
        if (front == 0 && left == 0) front = 1;
        double yaw = Math.toRadians(p.getYaw()), fx = -Math.sin(yaw), fz = Math.cos(yaw);
        return new Vector(fx * front + fz * left, 0, fz * front - fx * left).normalize();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        sneaked.remove(e.getPlayer().getUniqueId());
        used.remove(e.getPlayer().getUniqueId());
    }

    void shutdown() { for (var s : shown) for (Entity x : List.of(s.display, s.box)) x.remove(); }
}
