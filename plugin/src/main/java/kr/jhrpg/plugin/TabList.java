package kr.jhrpg.plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * Tab 을 누르면 보이는 접속자 목록. 위에는 접속자 수와 대륙의 시각, 아래에는 필드 보스와 시세, 기다리는 선물.
 * 이름마다 레벨과 직업·칭호, 있는 던전이나 사냥터를 붙인다. 숨은 곳을 들키지 않게 그 밖의 자리는 적지 않는다.
 */
final class TabList implements Runnable {
    static final long PERIOD_TICKS = 20;
    private static final TextColor GOLD = TextColor.color(0xE9C46A), DIM = TextColor.color(0x8A7A62);

    private final JhRpgPlugin plugin;

    TabList(JhRpgPlugin plugin) { this.plugin = plugin; }

    @Override
    public void run() {
        var head = head();
        for (var p : Bukkit.getOnlinePlayers()) {
            var profile = plugin.profiles().get(p);
            if (profile == null) continue;
            var name = name(p, profile.level());
            if (!name.equals(p.playerListName())) p.playerListName(name);
            if (p.getPlayerListOrder() != profile.level()) p.setPlayerListOrder(profile.level()); // 레벨이 높은 사람부터
            p.sendPlayerListHeaderAndFooter(head, foot(p));
        }
    }

    private Component name(Player p, int level) {
        var name = line("Lv." + level + " ", NamedTextColor.YELLOW).append(p.displayName());
        var dungeon = plugin.dungeons().nameOf(p);
        var field = plugin.fields().here(p);
        var place = dungeon != null ? dungeon : field != null ? field.name() : null;
        return place == null ? name : name.append(line("  " + place, dungeon != null ? NamedTextColor.RED : NamedTextColor.GRAY));
    }

    private static Component head() {
        var land = Bukkit.getWorld(Continent.WORLD);
        return lines(List.of(Component.empty(), Component.text("✦ 정현공책 RPG ✦", GOLD, TextDecoration.BOLD),
                line("접속 " + Bukkit.getOnlinePlayers().size() + "명", NamedTextColor.WHITE).append(land == null ? Component.empty() : line("   " + clock(land), Relics.night(land) ? NamedTextColor.AQUA : NamedTextColor.YELLOW)), rule()));
    }

    /** 대륙의 낮밤과 시각. 게임의 0 은 아침 6시다 */
    static String clock(World w) {
        long t = w.getTime();
        return (Relics.night(w) ? "☾ 밤 " : "☀ 낮 ") + String.format("%02d:%02d", (t / 1000 + 6) % 24, t % 1000 * 6 / 1000 * 10);
    }

    private Component foot(Player p) {
        var out = new ArrayList<Component>(List.of(rule(), plugin.fieldBosses().soon(), line("다음 시세까지 " + plugin.market().left(), NamedTextColor.GRAY)));
        int gifts = plugin.gifts().count(p);
        if (gifts > 0) out.add(line("풀지 않은 선물 " + gifts + "개  /선물함", NamedTextColor.LIGHT_PURPLE));
        out.add(Component.empty());
        return lines(out);
    }

    private static Component rule() { return Component.text("────────────────────", DIM); }

    private static Component lines(List<Component> lines) { return Component.join(JoinConfiguration.newlines(), lines); }
}
