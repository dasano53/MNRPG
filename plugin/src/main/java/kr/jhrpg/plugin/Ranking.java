package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * /순위: 레벨·골드·직업·도감·심연·활터 순위. 접속하지 않은 사람도 나온다.
 * 직업과 도감, 심연, 활터 기록은 플레이어 데이터에 있어 접속 중에만 읽을 수 있으므로, 나갈 때와 순위를 볼 때 players.db 의 ranking 에 적어 둔다.
 */
final class Ranking implements Listener, CommandExecutor {
    /** 순위표에 적어 두는 것 */
    record Entry(UUID id, String name, String career, int careerLevel, int codex, String title, int abyss, int range) {}

    /** name 은 순위표가 생긴 뒤로 접속하지 않았으면 null, title 은 달고 있지 않으면 null */
    record Row(UUID id, String name, int level, long exp, long gold, String career, int careerLevel, int codex, Titles.Title title, int abyss, int range) {}

    private enum Kind {
        LEVEL("레벨", Comparator.comparingInt(Row::level).thenComparingLong(Row::exp)),
        GOLD("골드", Comparator.comparingLong(Row::gold)),
        CAREER("직업", Comparator.comparingInt(Row::careerLevel)),
        CODEX("도감", Comparator.comparingInt(Row::codex)),
        ABYSS("심연", Comparator.comparingInt(Row::abyss)),
        RANGE("활터", Comparator.comparingInt(Row::range));

        final String display;
        final Comparator<Row> order;

        Kind(String display, Comparator<Row> order) {
            this.display = display;
            this.order = order;
        }

        String value(Row r) {
            return switch (this) {
                case LEVEL -> "Lv." + r.level;
                case GOLD -> String.format("%,dG", r.gold);
                case CAREER -> r.career + " Lv." + r.careerLevel;
                case CODEX -> r.codex + "종 등록";
                case ABYSS -> "모두 " + r.abyss + "단계";
                case RANGE -> r.range + "점";
            };
        }

        /** 아직 시작하지 않은 사람은 뺀다 */
        boolean counts(Row r) {
            return switch (this) {
                case LEVEL -> true;
                case GOLD -> r.gold > 0;
                case CAREER -> r.careerLevel > 0;
                case CODEX -> r.codex > 0;
                case ABYSS -> r.abyss > 0;
                case RANGE -> r.range > 0;
            };
        }
    }

    private static final int TOP = 5;
    private static final TextColor[] MEDALS = {TextColor.color(0xFFD75E), TextColor.color(0xD5DEE8), TextColor.color(0xE09A5A)};

    private final JhRpgPlugin plugin;
    private final ProfileStore store;

    Ranking(JhRpgPlugin plugin, ProfileStore store) {
        this.plugin = plugin;
        this.store = store;
    }

    private Entry entry(Player p) {
        var careers = plugin.careers();
        var career = careers.career(p);
        var worn = plugin.titles().worn(p);
        return new Entry(p.getUniqueId(), p.getName(), career == null ? "" : careers.promoted(p) ? career.next : career.display,
                career == null ? 0 : careers.level(p), plugin.codex().registered(p), worn == null ? "" : worn.name(), plugin.dungeons().depth(p), plugin.archery().best(p));
    }

    private List<Entry> online() { return Bukkit.getOnlinePlayers().stream().map(this::entry).toList(); }

    private void save(List<Entry> entries) {
        try {
            store.saveRanking(entries);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "순위 저장 실패", e);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        var entry = List.of(entry(e.getPlayer()));
        plugin.getServer().getAsyncScheduler().runNow(plugin, t -> save(entry));
    }

    /** 서버를 끌 때 */
    void shutdown() { save(online()); }

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p, Kind.LEVEL);
        return true;
    }

    private void open(Player p, Kind kind) {
        var entries = online();
        plugin.getServer().getAsyncScheduler().runNow(plugin, t -> {
            save(entries);
            plugin.profiles().saveAllNow(); // 레벨과 골드는 지금 값으로
            try {
                var rows = store.ranking();
                p.getScheduler().run(plugin, s -> show(p, kind, rows), null);
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "순위를 읽지 못했습니다", e);
            }
        });
    }

    private void show(Player p, Kind kind, List<Row> all) {
        var rows = new ArrayList<Row>();
        for (var r : all) {
            var name = r.name != null ? r.name : Bukkit.getOfflinePlayer(r.id).getName();
            if (name != null && kind.counts(r)) rows.add(new Row(r.id, name, r.level, r.exp, r.gold, r.career, r.careerLevel, r.codex, r.title, r.abyss, r.range));
        }
        rows.sort(kind.order.reversed().thenComparing(Row::name));
        var lines = new ArrayList<Component>();
        int mine = -1;
        for (int i = 0; i < rows.size(); i++) {
            var r = rows.get(i);
            boolean me = r.id.equals(p.getUniqueId());
            if (me) mine = i;
            if (i < TOP) lines.add(line((i + 1) + "위  ", i < MEDALS.length ? MEDALS[i] : NamedTextColor.GRAY)
                    .append(r.title == null ? Component.empty() : r.title.tag())
                    .append(line(r.name, me ? NamedTextColor.GREEN : NamedTextColor.WHITE)).append(line("   " + kind.value(r), NamedTextColor.YELLOW)));
        }
        if (rows.isEmpty()) lines.add(line("아직 순위가 없습니다.", NamedTextColor.GRAY));
        lines.add(Component.empty());
        lines.add(mine < 0 ? line("내 순위 없음", NamedTextColor.GRAY)
                : line("내 순위 " + (mine + 1) + "위  ·  " + kind.value(rows.get(mine)) + "  ·  모두 " + rows.size() + "명", NamedTextColor.GREEN));
        var buttons = new ArrayList<ActionButton>();
        for (var k : Kind.values()) buttons.add(plugin.ui().button(k.display, k == kind ? NamedTextColor.GREEN : NamedTextColor.YELLOW, 70, pl -> open(pl, k)));
        buttons.add(plugin.ui().button("내 칭호", NamedTextColor.AQUA, 70, plugin.titles()::open));
        buttons.add(plugin.ui().button("공략 기록", NamedTextColor.AQUA, 70, plugin.records()::open));
        buttons.add(plugin.ui().button("월척 기록", NamedTextColor.AQUA, 70, plugin.angling()::open));
        plugin.ui().show(p, Board.Art.RANKING, List.of(Ui.text(lines)), buttons, 4, null);
    }
}
