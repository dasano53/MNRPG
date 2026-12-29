package kr.jhrpg.plugin;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * 갑옷에서 튀어나온 입체 장식(어깨·허리·등)을 플레이어 몸에 붙인다. 모델은 armor/deco_<look>[_sneak] (tools/gen_armor_deco.py).
 * 보이지 않는 거치대가 장식을 머리에 쓰고 플레이어에게 올라탄다. 클라이언트는 올라탄 생물의 몸을 탈것의 몸과 똑같이 돌려 그리므로
 * (LivingEntityRenderer.solveBodyRot) 장식이 몸보다 늦게 돌지 않는다. 몸 방향은 클라이언트만 알아서, 서버가 각도를 보내면 늦는다.
 */
final class ArmorModels implements Listener {
    private static final String TAG = "jhrpg_armor_deco";

    private static final float LEAN = 5;

    private static final class Worn {
        String model;
        ArmorStand stand;
        boolean travelling;
        float yaw;
        int side; // 몸이 머리의 어느 쪽으로 돌아가 있나 (-1 왼쪽, 1 오른쪽)
    }

    private final JhRpgPlugin plugin;
    private final Map<UUID, Worn> worn = new HashMap<>();

    ArmorModels(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    void start() {
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> Bukkit.getOnlinePlayers().forEach(this::tick), 1, 1);
    }

    /** 플러그인이 꺼질 때 모두 벗긴다 */
    void shutdown() {
        Bukkit.getOnlinePlayers().forEach(this::drop);
        worn.clear();
    }

    /** 플레이어를 옮긴다. 무언가 올라탄 플레이어는 다른 월드로 옮겨지지 않으므로 장식을 먼저 내리고, 도착하면 다시 단다 */
    CompletableFuture<Boolean> travel(Player p, Location to) {
        unmount(p, to);
        var w = worn.computeIfAbsent(p.getUniqueId(), id -> new Worn());
        w.travelling = true;
        return p.teleportAsync(to).whenComplete((ok, error) -> w.travelling = false);
    }

    /** 바로 teleport 하기 전에: 다른 월드로 가면 장식을 내린다 */
    void unmount(Player p, Location to) {
        if (p.getWorld() != to.getWorld()) drop(p);
    }

    private void tick(Player p) {
        var w = worn.computeIfAbsent(p.getUniqueId(), id -> new Worn());
        var model = model(p);
        if (model == null || w.stand != null && (!w.stand.isValid() || !p.equals(w.stand.getVehicle()))) drop(p);
        if (model == null || w.travelling) return;
        if (w.stand == null) {
            w.stand = p.getWorld().spawn(p.getLocation(), ArmorStand.class, s -> {
                s.addScoreboardTag(TAG);
                s.setPersistent(false);
                s.setInvisible(true);
                s.setMarker(true);
                s.setInvulnerable(true);
                s.setSilent(true);
                s.setGravity(false);
            });
            if (!p.addPassenger(w.stand)) {
                drop(p);
                return;
            }
        }
        w.stand.setRotation(p.getYaw() + LEAN * side(p, w), 0);
        if (model.equals(w.model)) return;
        w.model = model;
        var item = new ItemStack(Material.PAPER);
        item.editMeta(m -> m.setItemModel(new NamespacedKey(plugin, "armor/deco_" + model)));
        w.stand.getEquipment().setItem(EquipmentSlot.HEAD, item, true);
    }

    /**
     * 거치대의 몸은 머리와 50도 안일 때만 탈것의 몸과 같고, 넘으면 10도쯤 튄다. 플레이어의 몸은 옆으로 걷거나 고개를 돌리면
     * 머리에서 딱 50도까지 돌아가므로, 거치대의 머리를 몸이 있는 쪽으로 조금 옮겨 그 경계에 걸리지 않게 한다.
     */
    private static int side(Player p, Worn w) {
        var keys = p.getCurrentInput();
        int strafe = (keys.isRight() ? 1 : 0) - (keys.isLeft() ? 1 : 0);
        float turned = Location.normalizeYaw(p.getYaw() - w.yaw);
        w.yaw = p.getYaw();
        if (strafe != 0) w.side = keys.isBackward() ? -strafe : strafe;
        else if (turned != 0) w.side = turned > 0 ? -1 : 1;
        return w.side;
    }

    /** 장식을 뗀다. 다른 플러그인이 월드를 옮기면 거치대가 새로 만들어지므로 표시로 찾아 모두 치운다 */
    private void drop(Player p) {
        for (var e : p.getPassengers()) if (e.getScoreboardTags().contains(TAG)) e.remove();
        var w = worn.get(p.getUniqueId());
        if (w == null) return;
        if (w.stand != null) w.stand.remove();
        w.stand = null;
        w.model = null;
    }

    /** 지금 붙어 있어야 하는 장식. 몸이 눕거나 안 보이는 동안은 없음 */
    private String model(Player p) {
        if (p.isDead() || p.isInvisible() || p.getGameMode() == GameMode.SPECTATOR) return null;
        if (p.getPose() != Pose.STANDING && p.getPose() != Pose.SNEAKING) return null;
        var def = plugin.gear().of(p.getInventory().getChestplate());
        return def == null || def.look() == null ? null : def.look() + (p.getPose() == Pose.SNEAKING ? "_sneak" : "");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        drop(e.getPlayer());
        worn.remove(e.getPlayer().getUniqueId());
    }
}
