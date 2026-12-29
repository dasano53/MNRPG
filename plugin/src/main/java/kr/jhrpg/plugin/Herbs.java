package kr.jhrpg.plugin;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import kr.jhrpg.plugin.CookingConfig.Herb;
import kr.jhrpg.plugin.Jobs.Job;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 약초 캐기: 대륙에 핀 꽃을 우클릭하고 잠깐 서 있으면 약초를 얻는다. 꽃은 광석처럼 잠시 뒤 다시 핀다.
 * 약초는 요리할 때 음식에 넣는다 (Cooking). 어떤 꽃이 무엇인지는 cooking.yml 의 herbs.
 */
public final class Herbs implements Listener {
    private static final int GATHER_TICKS = 20;
    /** 캐기 시작한 자리에서 이만큼 움직이면 그만둔다 */
    private static final double MOVE = 0.8;

    private final JhRpgPlugin plugin;
    private final Map<UUID, ScheduledTask> gathering = new HashMap<>();

    Herbs(JhRpgPlugin plugin) { this.plugin = plugin; }

    private Herb herb(Block b) {
        for (var h : plugin.cookingConfig().herbs().values()) if (h.blocks().contains(b.getType())) return h;
        return null;
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        var p = e.getPlayer();
        var b = e.getClickedBlock();
        if (!Continent.here(b.getWorld()) || p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) return;
        var herb = herb(b);
        if (herb == null || gathering.containsKey(p.getUniqueId())) return;
        e.setCancelled(true);
        var from = p.getLocation();
        int[] ticks = {0};
        p.playSound(from, Sound.BLOCK_GRASS_STEP, 0.8f, 1.2f);
        gathering.put(p.getUniqueId(), p.getScheduler().runAtFixedRate(plugin, t -> tick(p, b, herb, from, ++ticks[0]), () -> gathering.remove(p.getUniqueId()), 1, 1));
    }

    private void tick(Player p, Block b, Herb herb, Location from, int ticks) {
        boolean gone = p.isDead() || !p.getWorld().equals(from.getWorld()) || p.getLocation().distanceSquared(from) > MOVE * MOVE || !herb.blocks().contains(b.getType());
        if (gone) {
            stop(p);
            return;
        }
        if (ticks % 2 == 0) plugin.hud().say(p, Ui.bar(ticks / 2, GATHER_TICKS / 2, GATHER_TICKS / 2, NamedTextColor.GREEN, NamedTextColor.DARK_GRAY), 0.5);
        if (ticks < GATHER_TICKS) return;
        stop(p);
        var at = b.getLocation().add(0.5, 0.3, 0.5);
        p.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, at, 6, 0.25, 0.2, 0.25);
        p.playSound(at, Sound.BLOCK_CAVE_VINES_PICK_BERRIES, 1f, 1.1f);
        plugin.continent().pluck(b);
        // 요리 레벨과 약초 포인트가 높으면 가끔 하나 더 나온다
        int amount = ThreadLocalRandom.current().nextDouble() < plugin.jobs().multiplier(plugin.jobs().level(p, Job.COOKING) + plugin.jobs().pointLevels(p, kr.jhrpg.core.Stat.FARMING)) - 1 ? 2 : 1;
        var part = plugin.gearConfig().parts().get(herb.id());
        Jobs.give(p, plugin.weapons().part(part, amount));
        plugin.jobs().addExp(p, Job.COOKING, 1);
        plugin.quests().progress(p, QuestConfig.Type.HERB, null, amount);
        plugin.hud().say(p, line(part.name() + " +" + amount, net.kyori.adventure.text.format.TextColor.color(part.color())));
    }

    private void stop(Player p) {
        var task = gathering.remove(p.getUniqueId());
        if (task != null) task.cancel();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { stop(e.getPlayer()); }
}
