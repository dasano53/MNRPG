package kr.jhrpg.plugin;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;

import java.util.*;

/** 화면 오른쪽 정보창: 지금 있는 곳, 길 안내, 진행 중인 의뢰, 파티원 체력. /정보창 으로 끄고 켠다. */
final class Sidebar implements Runnable, Listener, CommandExecutor {
    static final long PERIOD_TICKS = 10;
    private static final int MAX_QUESTS = 3, MAX_PARTY = 4, HP_CELLS = 10;
    private static final TextColor GOLD = TextColor.color(0xE9C46A), DIM = TextColor.color(0xB4A588);

    private static final class View {
        final Objective objective;
        List<Component> shown = List.of();

        View(Objective objective) { this.objective = objective; }
    }

    private final JhRpgPlugin plugin;
    private final NamespacedKey offKey;
    private final Map<UUID, View> views = new HashMap<>();

    Sidebar(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.offKey = new NamespacedKey(plugin, "sidebar_off");
    }

    private boolean off(Player p) { return p.getPersistentDataContainer().has(offKey); }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        if (off(p)) p.getPersistentDataContainer().remove(offKey);
        else p.getPersistentDataContainer().set(offKey, PersistentDataType.BOOLEAN, true);
        p.sendMessage(Component.text("오른쪽 정보창을 " + (off(p) ? "껐습니다." : "켰습니다."), NamedTextColor.GRAY));
        return true;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { views.remove(e.getPlayer().getUniqueId()); }

    @Override
    public void run() {
        plugin.atlas().pulse();
        for (var p : Bukkit.getOnlinePlayers()) {
            if (plugin.profiles().get(p) == null) continue;
            var guide = plugin.atlas().guide(p); // 정보창을 꺼도 도착은 알린다
            if (off(p)) {
                if (views.remove(p.getUniqueId()) != null) p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
                continue;
            }
            show(views.computeIfAbsent(p.getUniqueId(), id -> create(p)), lines(p, guide));
        }
    }

    private static View create(Player p) {
        var board = Bukkit.getScoreboardManager().getNewScoreboard();
        var o = board.registerNewObjective("info", Criteria.DUMMY, Component.text("✦ 정현공책 RPG ✦", GOLD, TextDecoration.BOLD));
        o.setDisplaySlot(DisplaySlot.SIDEBAR);
        o.numberFormat(NumberFormat.blank());
        p.setScoreboard(board);
        return new View(o);
    }

    /** 바뀐 줄만 고친다 */
    private static void show(View v, List<Component> lines) {
        for (int i = 0; i < Math.max(lines.size(), v.shown.size()); i++) {
            if (i >= lines.size()) {
                v.objective.getScore("line" + i).resetScore();
                continue;
            }
            if (i < v.shown.size() && v.shown.get(i).equals(lines.get(i))) continue;
            var s = v.objective.getScore("line" + i);
            s.setScore(-i);
            s.customName(lines.get(i));
        }
        v.shown = lines;
    }

    private List<Component> lines(Player p, Component guide) {
        var out = new ArrayList<Component>();
        out.add(rule());
        place(p, out);
        if (guide != null) out.add(Component.text(" ").append(guide));
        var boss = plugin.fieldBosses().line();
        if (boss != null) out.add(boss);
        var profile = plugin.profiles().get(p);
        int points = profile.combatPoints() + profile.lifePoints();
        if (points > 0) out.add(Component.text(" ✚ 능력치 포인트 " + points, NamedTextColor.GREEN).append(Component.text("  /능력치", DIM)));
        var story = plugin.quests().storyTracked(p);
        if (story != null) {
            head(out, "제" + plugin.story().chapter(p).no() + "장 " + plugin.story().chapter(p).name());
            var q = plugin.story().current(p);
            boolean waits = plugin.quests().state(p, q) == Quests.State.LOCKED; // 레벨이 모자라 기다리는 중
            if (!waits) out.add(Component.text(" ▸ ", GOLD).append(Component.text(q.name(), NamedTextColor.WHITE)));
            out.add(Component.text(waits ? " ▸ " + story.name() + " " : "    " + plugin.quests().goalName(q) + " ", waits ? NamedTextColor.WHITE : NamedTextColor.GRAY).append(Component.text(story.now() + "/" + story.max(), NamedTextColor.YELLOW)));
        }
        var quests = plugin.quests().tracked(p);
        if (!quests.isEmpty()) {
            head(out, "의뢰");
            for (var q : quests.subList(0, Math.min(MAX_QUESTS, quests.size()))) {
                boolean ready = q.now() >= q.max();
                out.add(Component.text(ready ? " ✔ " : " • ", ready ? NamedTextColor.GREEN : DIM).append(Component.text(q.name() + " ", NamedTextColor.WHITE))
                        .append(ready ? Component.text("완료", NamedTextColor.GREEN) : Component.text(q.now() + "/" + q.max(), NamedTextColor.YELLOW)));
            }
            if (quests.size() > MAX_QUESTS) out.add(Component.text("   외 " + (quests.size() - MAX_QUESTS) + "개", DIM));
        }
        var party = plugin.parties().of(p);
        if (party != null) {
            head(out, "파티");
            party.online().stream().filter(m -> m != p).limit(MAX_PARTY).forEach(m -> out.add(member(m)));
        }
        out.add(rule());
        return out;
    }

    private void place(Player p, List<Component> out) {
        var dungeon = plugin.dungeons().nameOf(p);
        var field = plugin.fields().here(p);
        var place = plugin.continent().here(p);
        var farm = plugin.lands().place(p);
        String name, tip;
        if (dungeon != null) {
            name = dungeon;
            tip = plugin.dungeons().objective(p);
        } else if (farm != null) {
            name = farm[0];
            tip = farm[1];
        } else if (field != null) {
            name = field.name();
            tip = "사냥터 Lv." + field.level();
        } else if (place != null) {
            name = place.name();
            tip = place.kind().equals("altar") ? "필드 보스 제단 Lv." + plugin.dungeonConfig().fieldBosses().bosses().get(place.id()).level() : place.level() > 0 ? "권장 Lv." + place.level() : "안전한 곳";
        } else {
            boolean land = p.getWorld().getName().equals(Continent.WORLD);
            name = land ? "대륙의 들길" : "야생";
            tip = land ? "/지도 로 길 찾기" : "";
        }
        out.add(Component.text(" ◈ ", GOLD).append(Component.text(name, NamedTextColor.WHITE)));
        var spot = Component.text("    " + tip, field != null ? NamedTextColor.RED : NamedTextColor.GRAY);
        if (dungeon == null) spot = spot.append(Component.text("  " + p.getLocation().getBlockX() + ", " + p.getLocation().getBlockZ(), DIM));
        out.add(spot);
    }

    private static Component rule() { return Component.text("─────────────", DIM); }

    private static void head(List<Component> out, String title) { out.add(Component.text(" ❖ " + title, GOLD)); }

    private static Component member(Player m) {
        var max = m.getAttribute(Attribute.MAX_HEALTH);
        double ratio = max == null ? 1 : Math.clamp(m.getHealth() / max.getValue(), 0, 1);
        int on = (int) Math.ceil(ratio * HP_CELLS);
        return Component.text(" " + m.getName() + " ", NamedTextColor.WHITE)
                .append(Component.text("|".repeat(on), ratio > 0.5 ? NamedTextColor.GREEN : ratio > 0.25 ? NamedTextColor.YELLOW : NamedTextColor.RED))
                .append(Component.text("|".repeat(HP_CELLS - on), NamedTextColor.DARK_GRAY));
    }
}
