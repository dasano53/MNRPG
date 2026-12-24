package kr.jhrpg.plugin;

import io.papermc.paper.event.player.PlayerArmSwingEvent;
import kr.jhrpg.core.BodyYaw;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 갑옷에서 튀어나온 입체 장식(어깨·허리·등)을 플레이어 몸에 붙인다. 모델은 jharmor_<look> (tools/gen_armor_deco.py).
 * 갈아입기·웅크리기·엎드리기를 놓치지 않도록 매 틱 지금 모습과 맞춘다.
 */
final class ArmorModels implements Listener {
    private static final int SWING_TICKS = 6;

    private static final class Worn {
        String look;
        FxModels.Outfit outfit = FxModels.Outfit.NONE;
        Location last;
        float body;
        int swing;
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
        worn.values().forEach(w -> w.outfit.close());
        worn.clear();
    }

    private void tick(Player p) {
        var w = worn.computeIfAbsent(p.getUniqueId(), id -> {
            var fresh = new Worn();
            fresh.last = p.getLocation();
            fresh.body = p.getYaw();
            return fresh;
        });
        var at = p.getLocation();
        if (at.getWorld() != w.last.getWorld()) { // BetterModel 은 옮겨 간 월드에서 본인에게는 다시 띄우지 않는다
            w.outfit.close();
            w.outfit = FxModels.Outfit.NONE;
            w.look = null;
            w.last = at;
        }
        w.body = BodyYaw.next(w.body, at.getYaw(), at.getX() - w.last.getX(), at.getZ() - w.last.getZ(), w.swing > 0);
        w.last = at;
        if (w.swing > 0) w.swing--;

        var look = look(p);
        if (!java.util.Objects.equals(look, w.look)) {
            w.outfit.close();
            w.look = look;
            w.outfit = plugin.fxModels().dress(p, look == null ? null : "jharmor_" + look);
        }
        w.outfit.pose(w.body, p.getPose() == Pose.SNEAKING);
    }

    /** 지금 붙어 있어야 하는 장식. 몸이 눕거나 안 보이는 동안은 없음 */
    private String look(Player p) {
        if (p.isDead() || p.isInvisible() || p.getGameMode() == GameMode.SPECTATOR) return null;
        if (p.getPose() != Pose.STANDING && p.getPose() != Pose.SNEAKING) return null;
        var def = plugin.gear().of(p.getInventory().getChestplate());
        return def == null ? null : def.look();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSwing(PlayerArmSwingEvent e) {
        var w = worn.get(e.getPlayer().getUniqueId());
        if (w != null) w.swing = SWING_TICKS;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        var w = worn.remove(e.getPlayer().getUniqueId());
        if (w != null) w.outfit.close();
    }
}
