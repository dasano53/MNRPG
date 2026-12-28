package kr.jhrpg.plugin;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 지나가는 말: 마을 사람이나 이야기 인물 곁을 지나면 그 사람이 머리 위 말풍선으로 한마디 한다.
 * 할 말은 quests.yml 의 story.murmurs 이고 이야기의 장에 따라 바뀐다. 듣는 사람에게만 보이고 저장하지 않는다.
 */
final class Murmurs implements Listener {
    static final double NEAR = 5, FAR = 9;
    /** 같은 사람이 다시 말을 거는 데 걸리는 시간, 아무나 다음 말을 거는 데 걸리는 시간 */
    static final long AGAIN_MS = 180_000, GAP_MS = 12_000;
    /** 이름과 하는 일 글자 위 */
    private static final double UP = 2.75;

    /** 한 사람이 듣는 말. last: 사람마다 마지막에 한 말, heard: 그때 */
    private static final class Ear {
        final Map<String, String> last = new HashMap<>();
        final Map<String, Long> heard = new HashMap<>();
        TextDisplay bubble;
        long until, next;
    }

    private final JhRpgPlugin plugin;
    private final Map<UUID, Ear> ears = new HashMap<>();

    Murmurs(JhRpgPlugin plugin) { this.plugin = plugin; }

    void start() { Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> Bukkit.getOnlinePlayers().forEach(this::hear), 20, 10); }

    void shutdown() { ears.values().forEach(Murmurs::hide); }

    private void hear(Player p) {
        if (plugin.profiles().get(p) == null) return;
        var ear = ears.computeIfAbsent(p.getUniqueId(), id -> new Ear());
        long now = System.currentTimeMillis();
        if (ear.bubble != null) {
            var at = ear.bubble.getLocation();
            if (now < ear.until && ear.bubble.isValid() && at.getWorld() == p.getWorld() && at.distanceSquared(p.getLocation()) < FAR * FAR) return;
            hide(ear);
        }
        if (now < ear.next || p.isDead() || p.getGameMode() == GameMode.SPECTATOR || plugin.dungeons().inside(p)) return;
        p.getNearbyEntities(NEAR, 3, NEAR).stream().filter(e -> e instanceof Mannequin && plugin.town().who(e) != null && ready(p, ear, plugin.town().who(e), now))
                .min(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(p.getLocation())))
                .ifPresent(e -> say(p, ear, e.getLocation(), plugin.town().who(e), now));
    }

    /** 만나러 온 인물은 느낌표가 떠 있으니 말을 걸지 않는다 */
    private boolean ready(Player p, Ear ear, String who, long now) {
        var meet = plugin.story().meeting(p);
        return now - ear.heard.getOrDefault(who, 0L) >= AGAIN_MS && (meet == null || !meet.id().equals(who)) && !lines(p, who).isEmpty();
    }

    /** 지금 장에서 이 사람이 할 수 있는 말 */
    List<String> lines(Player p, String who) {
        int no = plugin.story().chapterNo(p);
        return plugin.questConfig().murmurs().getOrDefault(who, List.of()).stream().filter(m -> m.from() <= no && no <= m.to()).map(QuestConfig.Murmur::say).toList();
    }

    private void say(Player p, Ear ear, Location at, String who, long now) {
        var all = lines(p, who);
        var fresh = all.size() < 2 ? all : all.stream().filter(s -> !s.equals(ear.last.get(who))).toList();
        var text = fresh.get(ThreadLocalRandom.current().nextInt(fresh.size()));
        ear.last.put(who, text);
        ear.heard.put(who, now);
        ear.until = now + 2500 + text.length() * 90L;
        ear.next = ear.until + GAP_MS;
        at.setYaw(0);
        at.setPitch(0);
        var view = ear.bubble = at.getWorld().spawn(at.add(0, UP, 0), TextDisplay.class, t -> {
            t.setPersistent(false);
            t.setVisibleByDefault(false);
            t.text(line(text, NamedTextColor.WHITE));
            t.setLineWidth(150);
            t.setBillboard(Display.Billboard.CENTER);
            t.setBackgroundColor(Color.fromARGB(0xD0, 0x1c, 0x16, 0x12));
            t.setBrightness(new Display.Brightness(15, 15));
            t.setTransformation(size(0.05f));
        });
        p.showEntity(plugin, view);
        p.playSound(at, Sound.ENTITY_VILLAGER_AMBIENT, 0.3f, 1.4f);
        view.getScheduler().runDelayed(plugin, t -> { // 작게 나타난 뒤에 커진다
            view.setInterpolationDelay(0);
            view.setInterpolationDuration(4);
            view.setTransformation(size(0.8f));
        }, null, 2);
    }

    private static Transformation size(float s) { return new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(s), new Quaternionf()); }

    private static void hide(Ear ear) {
        if (ear.bubble != null) ear.bubble.remove();
        ear.bubble = null;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        var ear = ears.remove(e.getPlayer().getUniqueId());
        if (ear != null) hide(ear);
    }
}
