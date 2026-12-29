package kr.jhrpg.plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 파티원 부르기 (/파티 부르기, /파티 이동). 파티장이 대륙에서 부르면 떨어져 있는 파티원이 CALL_MS 안에 그 자리로 올 수 있다.
 * 오는 사람은 CAST 틱 동안 가만히 서 있어야 하고, 움직이거나 다치면 끊긴다 (싸움에서 달아나는 데 쓰지 못하게).
 * 이야기가 아직 열어 주지 않은 사냥터에는 불려 갈 수 없다.
 */
final class PartyCall implements Listener {
    /** at: 부른 자리, until: 이때까지 올 수 있고 그동안은 다시 부르지 못한다 */
    record Call(Location at, String place, long until) {}

    private static final long CALL_MS = 60_000;
    private static final int CAST = 60, STEP = 5;
    /** 이보다 가까이 있는 파티원은 부르지 않는다 */
    private static final double NEAR = 40;

    private final JhRpgPlugin plugin;
    private final Parties parties;
    /** 떠날 채비를 하는 사람과 그 차례. 다치면 빠진다 */
    private final Map<UUID, Object> casting = new HashMap<>();

    PartyCall(JhRpgPlugin plugin, Parties parties) {
        this.plugin = plugin;
        this.parties = parties;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    static boolean live(Parties.Party party) { return party.call != null && party.call.until > System.currentTimeMillis(); }

    private static boolean far(Player m, Location at) { return m.getWorld() != at.getWorld() || m.getLocation().distanceSquared(at) > NEAR * NEAR; }

    void call(Player p) {
        var party = parties.of(p);
        var at = p.getLocation();
        String why = null;
        if (party == null || !party.isLeader(p)) why = "파티장만 파티원을 부를 수 있습니다.";
        else if (live(party)) why = "조금 전에 불렀습니다. " + (party.call.until - System.currentTimeMillis() + 999) / 1000 + "초 뒤에 다시 부를 수 있습니다.";
        else if (plugin.dungeons().inside(p)) why = "던전 안에서는 부를 수 없습니다. 파티원은 던전 창에서 합류할 수 있습니다.";
        else if (!at.getWorld().getName().equals(Continent.WORLD)) why = "대륙에서만 부를 수 있습니다.";
        else if (p.isDead() || at.getBlock().isLiquid() || !at.clone().subtract(0, 0.6, 0).getBlock().isSolid()) why = "단단한 땅 위에 서서 불러 주세요.";
        else if (party.online().stream().noneMatch(m -> far(m, at))) why = "떨어져 있는 파티원이 없습니다.";
        if (why != null) {
            Parties.say(p, why, NamedTextColor.RED);
            return;
        }
        var field = plugin.fields().here(p);
        var place = plugin.continent().here(p);
        party.call = new Call(at, field != null ? field.name() : place != null ? place.name() : "대륙의 들길", System.currentTimeMillis() + CALL_MS);
        Parties.say(p, "파티원을 불렀습니다: " + party.call.place + " (" + CALL_MS / 1000 + "초 동안 올 수 있음)", NamedTextColor.GREEN);
        var text = Component.text("[파티] ", NamedTextColor.AQUA).append(Component.text(p.getName() + " 님이 " + party.call.place + "에서 부릅니다.", NamedTextColor.YELLOW))
                .append(Component.text("  [이동하기]", NamedTextColor.GREEN).clickEvent(ClickEvent.runCommand("/파티 이동")));
        for (var m : party.online()) if (far(m, at)) {
            m.sendMessage(text);
            m.playSound(m.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.5f);
        }
    }

    /** 부른 자리로 갈 수 없는 까닭. 갈 수 있으면 null */
    private String stuck(Player p, Call call) {
        if (p.isDead()) return "쓰러져 있습니다.";
        if (plugin.dungeons().inside(p)) return "던전 안에서는 이동할 수 없습니다. 먼저 /던전 퇴장";
        if (plugin.archery().playing(p)) return "활쏘기를 마친 뒤에 이동해 주세요.";
        var field = plugin.fields().locked(p, call.at);
        return field == null ? null : "아직 열리지 않은 사냥터입니다: " + field.name() + " (이야기 제" + plugin.story().chapterOfField(field.id()).no() + "장)";
    }

    void go(Player p) {
        var party = parties.of(p);
        var call = party != null && live(party) ? party.call : null;
        var why = call == null ? "지금은 부르는 파티장이 없습니다." : casting.containsKey(p.getUniqueId()) ? "이미 떠날 채비를 하고 있습니다." : stuck(p, call);
        if (why != null) {
            Parties.say(p, why, NamedTextColor.RED);
            return;
        }
        var turn = new Object();
        casting.put(p.getUniqueId(), turn);
        plugin.hud().notice(p, Component.text("떠날 채비를 합니다. 움직이지 마세요", NamedTextColor.AQUA), CAST / 20.0);
        var from = p.getLocation();
        int[] t = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            boolean hurt = casting.get(p.getUniqueId()) != turn;
            if (hurt || !p.isOnline() || p.getWorld() != from.getWorld() || p.getLocation().distanceSquared(from) > 0.25) {
                task.cancel();
                casting.remove(p.getUniqueId(), turn);
                plugin.hud().hideNotice(p);
                if (p.isOnline()) Parties.say(p, hurt ? "다쳐서 이동이 끊겼습니다." : "움직여서 이동이 끊겼습니다.", NamedTextColor.RED);
                return;
            }
            double a = t[0] * 0.35;
            for (int i = 0; i < 3; i++) p.getWorld().spawnParticle(Particle.END_ROD, from.getX() + Math.cos(a + i * 2.1) * 0.9, from.getY() + 0.1, from.getZ() + Math.sin(a + i * 2.1) * 0.9, 1, 0, 0, 0, 0);
            if ((t[0] += STEP) <= CAST) return;
            task.cancel();
            casting.remove(p.getUniqueId(), turn);
            var no = parties.of(p) != party ? "파티에 있지 않습니다." : stuck(p, call);
            if (no != null) Parties.say(p, no, NamedTextColor.RED);
            else arrive(p, party, call);
        }, 1, STEP);
    }

    private void arrive(Player p, Parties.Party party, Call call) {
        p.leaveVehicle();
        p.setFallDistance(0);
        plugin.armorModels().travel(p, call.at).thenAccept(ok -> {
            if (!ok) {
                Parties.say(p, "이동하지 못했습니다. 다시 시도해 주세요.", NamedTextColor.RED);
                return;
            }
            p.getWorld().spawnParticle(Particle.CLOUD, call.at.clone().add(0, 0.5, 0), 14, 0.4, 0.4, 0.4, 0.02);
            p.getWorld().playSound(call.at, Sound.ENTITY_ENDERMAN_TELEPORT, 0.5f, 1.2f);
            for (var m : party.online()) Parties.say(m, p.getName() + " 님이 " + call.place + "에 도착했습니다.", NamedTextColor.GREEN);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) { casting.remove(e.getEntity().getUniqueId()); }
}
