package kr.jhrpg.plugin;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 앉아 쉬기: /앉기 는 선 자리에, 빈손으로 계단을 누르면 의자처럼, 모닥불이나 그 곁의 통나무를 누르면 불을 보고 앉는다.
 * 앉아 있으면 체력과 마나가 조금씩 차고, 모닥불 곁이면 두 배, 함께 쉬는 사람이 있으면 더 찬다. 싸우면 일어난다 (Mounts.off).
 * 보이지 않는 그림 조각에 태운 것이라 저장하지 않는다.
 */
final class Rest implements CommandExecutor, Listener {
    /** 1초에 차는 몫 (최대 체력과 마나에 대한 비율). 함께 쉬는 사람은 MATES 명까지 친다 */
    static final double PLAIN = 0.01, FIRE = 0.02, MATE = 0.005;
    static final int MATES = 4, WARM = 4;
    private static final double REACH = 3.5, TIRED = 0.5;
    private static final long HINT_MS = 300_000;
    private static final TextColor EMBER = TextColor.color(0xffb060);

    /** @param stand 일어나 설 자리, on: 앉은 블록, fire: 쬐는 모닥불 (없으면 null) */
    private record Seat(ItemDisplay view, Location stand, Block on, Block fire) {}

    private final JhRpgPlugin plugin;
    private final NamespacedKey seatKey;
    private final Map<UUID, Seat> seats = new HashMap<>();
    private final Map<UUID, Long> hinted = new HashMap<>();

    Rest(JhRpgPlugin plugin) {
        this.plugin = plugin;
        seatKey = new NamespacedKey(plugin, "seat");
    }

    void start() { Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20, 20); }

    void shutdown() { for (var id : List.copyOf(seats.keySet())) if (Bukkit.getPlayer(id) instanceof Player p) up(p); }

    boolean sitting(Player p) { return seats.containsKey(p.getUniqueId()); }

    // ── 앉기와 일어나기 ──

    /** 앉을 수 없는 까닭. 앉을 수 있으면 null */
    private String refuse(Player p) {
        if (p.isDead() || p.isInsideVehicle() || p.getGameMode() == GameMode.SPECTATOR || plugin.profiles().get(p) == null) return "지금은 앉을 수 없습니다.";
        if (plugin.dungeons().inside(p)) return "던전 안에서는 마음 놓고 쉴 수 없습니다.";
        if (plugin.archery().playing(p)) return "활터 놀이가 끝난 뒤에 쉬어 주세요.";
        if (!plugin.mounts().calm(p)) return "싸우는 동안에는 앉을 수 없습니다.";
        return null;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (!(sender instanceof Player p)) return true;
        if (sitting(p)) {
            up(p);
            return true;
        }
        ground(p, null);
        return true;
    }

    /** 선 자리에 앉는다. fire 가 있으면 그쪽을 본다 */
    private void ground(Player p, Block fire) {
        var at = p.getLocation();
        var under = at.clone().subtract(0, 0.1, 0).getBlock();
        if (refuse(p) == null && (at.getBlock().isLiquid() || !under.isSolid())) p.sendMessage(line("단단한 땅 위에서 앉아 주세요.", NamedTextColor.RED));
        else sit(p, under, at, fire);
    }

    private void sit(Player p, Block on, Location at, Block fire) {
        var why = refuse(p);
        if (why == null && seats.values().stream().anyMatch(s -> s.on.equals(on))) why = "이미 누가 앉아 있습니다.";
        if (why != null) {
            p.sendMessage(line(why, NamedTextColor.RED));
            return;
        }
        var stand = p.getLocation();
        if (fire == null) fire = fire(at);
        else at.setDirection(fire.getLocation().add(0.5, 0, 0.5).subtract(at).toVector().setY(0));
        at.setPitch(0);
        var view = p.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.getPersistentDataContainer().set(seatKey, PersistentDataType.BOOLEAN, true);
        });
        p.setRotation(at.getYaw(), stand.getPitch());
        if (!view.addPassenger(p)) {
            view.remove();
            p.sendMessage(line("지금은 앉을 수 없습니다.", NamedTextColor.RED));
            return;
        }
        seats.put(p.getUniqueId(), new Seat(view, stand, on, fire));
        p.getWorld().playSound(at, Sound.BLOCK_WOOL_PLACE, 0.6f, 0.9f);
        plugin.hud().notice(p, line(fire == null ? "앉아 쉬는 중" : "모닥불 곁에서 쉬는 중", EMBER).append(line("  웅크리면 일어나기", NamedTextColor.GRAY)), 4);
    }

    /** 일어난다. 앉아 있지 않으면 아무 일도 없다 */
    void up(Player p) {
        var s = seats.remove(p.getUniqueId());
        if (s == null) return;
        s.view.eject();
        s.view.remove();
        // 멀리 옮겨지는 중이면 그대로 둔다
        if (p.isDead() || p.getWorld() != s.stand.getWorld() || p.getLocation().distanceSquared(s.stand) > (REACH + 2) * (REACH + 2)) return;
        var to = s.stand.clone();
        to.setYaw(p.getYaw());
        to.setPitch(p.getPitch());
        p.teleport(to, PlayerTeleportEvent.TeleportCause.DISMOUNT);
    }

    /** 가까이에 타는 모닥불. 없으면 null */
    private static Block fire(Location at) {
        Block best = null;
        double near = Double.MAX_VALUE;
        var c = at.getBlock();
        for (int x = -WARM; x <= WARM; x++) for (int y = -1; y <= 1; y++) for (int z = -WARM; z <= WARM; z++) {
            var b = c.getRelative(x, y, z);
            if (x * x + z * z < near && burning(b)) {
                near = x * x + z * z;
                best = b;
            }
        }
        return best;
    }

    private static boolean burning(Block b) { return Tag.CAMPFIRES.isTagged(b.getType()) && ((Lightable) b.getBlockData()).isLit(); }

    // ── 쉬기 ──

    private void tick() {
        for (var e : List.copyOf(seats.entrySet())) {
            var p = Bukkit.getPlayer(e.getKey());
            var s = e.getValue();
            if (p == null || !s.view.isValid() || !s.on.isSolid()) {
                if (p != null) up(p);
                else {
                    seats.remove(e.getKey());
                    s.view.remove();
                }
                continue;
            }
            var profile = plugin.profiles().get(p);
            if (profile == null || p.isDead()) continue;
            boolean warm = s.fire != null && burning(s.fire);
            double rate = warm ? FIRE + MATE * Math.min(MATES, mates(s)) : PLAIN;
            double hp = p.getAttribute(Attribute.MAX_HEALTH).getValue(), mana = plugin.config().formula().maxMana(profile);
            boolean full = p.getHealth() >= hp && profile.mana() >= mana;
            if (p.getHealth() < hp) p.heal(hp * rate, EntityRegainHealthEvent.RegainReason.CUSTOM);
            profile.setMana(Math.min(mana, profile.mana() + mana * rate));
            if (warm && !full) p.getWorld().spawnParticle(Particle.HEART, s.view.getLocation().add(0, 1.6, 0), 1, 0.3, 0.1, 0.3, 0);
        }
        for (var p : Bukkit.getOnlinePlayers()) hint(p);
    }

    /** 같은 불을 쬐는 다른 사람 수 */
    private int mates(Seat s) { return (int) seats.values().stream().filter(o -> o != s && s.fire.equals(o.fire)).count(); }

    /** 지친 채로 모닥불 곁에 오면 쉬는 법을 알린다 */
    private void hint(Player p) {
        long now = System.currentTimeMillis();
        if (p.getHealth() > p.getAttribute(Attribute.MAX_HEALTH).getValue() * TIRED || sitting(p) || refuse(p) != null
                || now - hinted.getOrDefault(p.getUniqueId(), 0L) < HINT_MS || fire(p.getLocation()) == null) return;
        hinted.put(p.getUniqueId(), now);
        plugin.hud().notice(p, line("모닥불", EMBER).append(line("을 빈손으로 누르면 앉아서 쉽니다", NamedTextColor.WHITE)), 5);
    }

    // ── 이벤트 ──

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(PlayerInteractEvent e) {
        var p = e.getPlayer();
        var b = e.getClickedBlock();
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND || p.isSneaking() || sitting(p) || p.isInsideVehicle()
                || !p.getInventory().getItemInMainHand().isEmpty()) return;
        var top = b.getLocation().add(0.5, 1, 0.5);
        if (top.distance(p.getLocation()) > REACH) return;
        if (burning(b)) {
            e.setCancelled(true);
            ground(p, b);
        } else if (!b.getRelative(BlockFace.UP).isPassable()) return;
        else if (b.getBlockData() instanceof Stairs s && s.getHalf() == Bisected.Half.BOTTOM) {
            e.setCancelled(true);
            Vector front = s.getFacing().getOppositeFace().getDirection();
            sit(p, b, b.getLocation().add(0.5, 0.5, 0.5).add(front.clone().multiply(0.15)).setDirection(front), null);
        } else if (Tag.LOGS.isTagged(b.getType()) && fire(b.getLocation()) instanceof Block fire) {
            e.setCancelled(true);
            sit(p, b, top, fire);
        }
    }

    /** 웅크려 일어나거나 다른 곳으로 옮겨졌을 때 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDismount(EntityDismountEvent e) {
        if (e.getEntity() instanceof Player p && seats.get(p.getUniqueId()) instanceof Seat s && s.view.equals(e.getDismounted())) p.getScheduler().run(plugin, t -> up(p), null);
    }

    /** 앉아 있는 동안 서버가 갑자기 꺼졌으면 자리가 사람 자료에 남아 함께 돌아온다 */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        var p = e.getPlayer();
        p.getScheduler().run(plugin, t -> {
            if (!(p.getVehicle() instanceof ItemDisplay d) || !d.getPersistentDataContainer().has(seatKey) || sitting(p)) return;
            var at = p.getLocation();
            at.setY(d.getY() + 0.1); // 앉은 몸은 땅보다 낮다
            d.remove();
            p.teleport(at);
        }, null);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        up(e.getPlayer());
        hinted.remove(e.getPlayer().getUniqueId());
    }
}
