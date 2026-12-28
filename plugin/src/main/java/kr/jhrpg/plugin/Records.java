package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

import static kr.jhrpg.plugin.Weapons.line;

/** /공략기록: 던전과 심연 단계마다 처음 공략한 사람들과 가장 빨리 공략한 사람들. 기록은 Progress 가 적는다 */
final class Records implements CommandExecutor {
    private final JhRpgPlugin plugin;

    Records(JhRpgPlugin plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    void open(Player p) {
        var buttons = new ArrayList<ActionButton>();
        for (var d : plugin.dungeonConfig().dungeons().values()) {
            if (!plugin.story().gateOpen(p, d.id())) {
                buttons.add(plugin.ui().button("???", NamedTextColor.DARK_GRAY, 160, plugin.book()::open));
                continue;
            }
            var best = plugin.progress().record(d.id(), 0, false);
            buttons.add(plugin.ui().button(line(d.name(), NamedTextColor.GOLD).append(line(best == null ? "  기록 없음" : "  " + time(best.sec()), best == null ? NamedTextColor.GRAY : NamedTextColor.YELLOW)),
                    List.of(line(best == null ? "첫 기록의 주인공을 기다립니다" : names(best), NamedTextColor.WHITE), line("누르면 심연 기록까지 보기", NamedTextColor.GRAY)), 160, pl -> show(pl, d)));
        }
        plugin.ui().show(p, Board.Art.RECORDS, List.of(Ui.text(
                line("보스와 싸우기 시작해 쓰러뜨릴 때까지 걸린 시간입니다.", NamedTextColor.WHITE),
                line("처음 공략한 사람들과 가장 빠른 사람들의 이름이 남습니다.", NamedTextColor.GRAY),
                line("보통 난이도의 첫 공략은 수도 광장의 회랑 기림길에 동상으로도 섭니다.", NamedTextColor.GRAY))), buttons, 2, null);
    }

    private void show(Player p, DungeonConfig.DungeonDef d) {
        var lines = new ArrayList<Component>();
        lines.add(line(d.name(), NamedTextColor.GOLD));
        for (int tier = 0; tier <= plugin.dungeonConfig().abyss().tiers().size(); tier++) {
            var best = plugin.progress().record(d.id(), tier, false);
            if (best == null) continue;
            var first = plugin.progress().record(d.id(), tier, true);
            lines.add(Component.empty());
            lines.add(line(tier == 0 ? "보통" : "심연 " + tier + "단계", tier == 0 ? NamedTextColor.WHITE : Town.ABYSS));
            lines.add(line("가장 빠름  ", NamedTextColor.GRAY).append(line(time(best.sec()), NamedTextColor.YELLOW)).append(line("  " + names(best), NamedTextColor.WHITE)));
            lines.add(line("첫 공략  ", NamedTextColor.GRAY).append(line(first.date(), NamedTextColor.YELLOW)).append(line("  " + names(first), NamedTextColor.WHITE)));
        }
        if (lines.size() == 1) lines.add(line("아직 기록이 없습니다. 첫 기록의 주인공이 되어 보세요.", NamedTextColor.GRAY));
        plugin.ui().show(p, Board.Art.RECORDS, List.of(Ui.text(lines)), List.of(), 1, this::open);
    }

    /** 토벌은 여러 명이 함께하므로 네 사람까지만 적는다 */
    static String names(Progress.Record r) {
        var all = r.players();
        return all.size() <= 4 ? String.join(", ", all) : String.join(", ", all.subList(0, 4)) + " 외 " + (all.size() - 4) + "명";
    }

    static String time(int sec) { return (sec >= 60 ? sec / 60 + "분 " : "") + sec % 60 + "초"; }
}
