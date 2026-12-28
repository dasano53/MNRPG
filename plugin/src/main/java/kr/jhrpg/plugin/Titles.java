package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scoreboard.Scoreboard;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.stream.Collectors;

import static kr.jhrpg.plugin.RpgConfig.ph;
import static kr.jhrpg.plugin.Weapons.line;

/**
 * /칭호: 한 번 얻은 칭호는 없어지지 않고, 그중 하나를 골라 이름 앞에 단다 (채팅, Tab 목록, 머리 위, 순위). 능력치는 없다.
 * 저장: 플레이어 PDC jhrpg:titles = "이름;…", jhrpg:title = 달고 있는 것. 그래서 enum 이름은 바꾸지 않는다.
 */
final class Titles implements Listener, CommandExecutor {
    private static final TextColor GREEN = NamedTextColor.GREEN, BLUE = TextColor.color(0x7FC8FF), PURPLE = TextColor.color(0xC99AFF),
            GOLD = TextColor.color(0xFFC94A), RED = TextColor.color(0xFF6A5A);

    enum Title {
        LEVEL_10("떠오르는 별", GREEN, "레벨 10 달성", level(10)),
        LEVEL_30("이름난 모험가", BLUE, "레벨 30 달성", level(30)),
        LEVEL_50("대륙의 영웅", GOLD, "레벨 50 달성", level(50)),
        ASH_HALL("잿빛 파수꾼", GREEN, "ash_hall"),
        FROST_CRYPT("서리를 녹인 자", GREEN, "frost_crypt"),
        EMBER_THRONE("불씨의 주인", BLUE, "ember_throne"),
        COLOSSUS("거상 사냥꾼", BLUE, "colossus_garden"),
        MOON_SHRINE("여우를 홀린 자", BLUE, "moon_shrine"),
        WRECK_TIDE("심해의 항해자", PURPLE, "wreck_tide"),
        SUN_TOMB("해를 되찾은 자", PURPLE, "sun_tomb"),
        VOLCANO_NEST("용 사냥꾼", RED, "volcano_nest"),
        ABYSS_5("심연을 걷는 자", PURPLE, "심연 5단계를 한 던전에서 격파", (pl, p) -> pl.dungeonConfig().dungeons().keySet().stream().anyMatch(id -> pl.dungeons().depth(p, id) >= 5)),
        ABYSS_ALL("심연의 지배자", RED, "모든 던전의 심연을 끝까지 격파", (pl, p) -> pl.dungeons().depth(p) >= pl.dungeonConfig().dungeons().size() * pl.dungeonConfig().abyss().tiers().size()),
        FIELD_BOSS("제단의 사냥꾼", PURPLE, "필드 보스를 모두 한 번씩 격파", (pl, p) -> pl.dungeonConfig().fieldBosses().bosses().values().stream().allMatch(b -> pl.codex().met(p, b.mob()))),
        CODEX_10("몬스터 학자", BLUE, "몬스터 도감 10종 완성", (pl, p) -> pl.codex().completed(p) >= 10),
        CODEX_ALL("살아 있는 도감", GOLD, "몬스터 도감 모두 완성", (pl, p) -> pl.codex().completed(p) >= pl.codex().listed().size()),
        HARVEST("풍요의 손", PURPLE, "수확물 도감 모두 등록", (pl, p) -> pl.codex().groups(p) == Market.Group.values().length),
        MASTER("장인", GOLD, "대장장이나 요리사로 승급", (pl, p) -> pl.careers().promoted(p)),
        SECRET("비기를 이은 자", PURPLE, "숨은 스승에게 비기 배우기", (pl, p) -> pl.masters().any(p)),
        RELIC("무기가 고른 자", PURPLE, "이름난 무기 얻기", (pl, p) -> pl.relics().any(p)),
        ARCHER("바람을 읽는 눈", BLUE, "바람 활터에서 가장 높은 메달 받기", (pl, p) -> pl.archery().ace(p));

        final String display, how, dungeon;
        final TextColor color;
        final BiPredicate<JhRpgPlugin, Player> earned;

        Title(String display, TextColor color, String how, BiPredicate<JhRpgPlugin, Player> earned) {
            this(display, color, how, null, earned);
        }

        /** 던전이나 토벌을 깨면 얻는다. 칭호가 생기기 전에 보스를 잡은 사람도 도감 기록으로 얻는다 */
        Title(String display, TextColor color, String dungeon) {
            this(display, color, null, dungeon, (pl, p) -> {
                var d = pl.dungeonConfig().dungeons().get(dungeon);
                return d != null && pl.codex().counts(p).containsKey(d.boss());
            });
        }

        Title(String display, TextColor color, String how, String dungeon, BiPredicate<JhRpgPlugin, Player> earned) {
            this.display = display;
            this.color = color;
            this.how = how;
            this.dungeon = dungeon;
            this.earned = earned;
        }

        private static BiPredicate<JhRpgPlugin, Player> level(int n) { return (pl, p) -> pl.profiles().get(p).level() >= n; }

        /** 모르는 이름이면 null */
        static Title of(String name) {
            for (var t : values()) if (t.name().equals(name)) return t;
            return null;
        }

        /** 이름 앞에 붙는 글 */
        Component tag() { return Component.text("[" + display + "] ", color); }
    }

    private static final String TEAM = "jh_title_";

    private final JhRpgPlugin plugin;
    private final NamespacedKey ownedKey, wornKey;

    Titles(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.ownedKey = new NamespacedKey(plugin, "titles");
        this.wornKey = new NamespacedKey(plugin, "title");
    }

    void start() {
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> tags(), 20, 20);
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> Bukkit.getOnlinePlayers().forEach(this::check), 100, 100);
    }

    // ── 얻기 ──

    private Set<Title> owned(Player p) {
        var out = EnumSet.noneOf(Title.class);
        for (var name : p.getPersistentDataContainer().getOrDefault(ownedKey, PersistentDataType.STRING, "").split(";")) {
            var t = Title.of(name);
            if (t != null) out.add(t);
        }
        return out;
    }

    /** 달고 있는 칭호. 없으면 null */
    Title worn(Player p) { return Title.of(p.getPersistentDataContainer().get(wornKey, PersistentDataType.STRING)); }

    private void check(Player p) {
        if (plugin.profiles().get(p) == null) return;
        var owned = owned(p);
        for (var t : Title.values()) if (!owned.contains(t) && t.earned.test(plugin, p)) give(p, t);
    }

    /** 던전을 깬 사람 모두에게 (도감은 마지막에 친 사람만 오른다) */
    void onClear(Player p, String dungeon) {
        for (var t : Title.values()) if (dungeon.equals(t.dungeon)) give(p, t);
    }

    private void give(Player p, Title t) {
        var owned = owned(p);
        if (!owned.add(t)) return;
        p.getPersistentDataContainer().set(ownedKey, PersistentDataType.STRING, owned.stream().map(Enum::name).collect(Collectors.joining(";")));
        p.sendMessage(plugin.config().message("title-new", ph("name", t.display)));
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.4f);
    }

    // ── 머리 위 이름 ──

    /** 정보창 때문에 사람마다 점수판이 달라, 보는 사람의 점수판마다 이름표를 맞춘다 */
    private void tags() {
        for (var board : boards()) for (var p : Bukkit.getOnlinePlayers()) tag(board, p.getUniqueId(), p.getName(), worn(p));
    }

    private static void tag(Scoreboard board, UUID id, String name, Title worn) {
        var team = board.getTeam(TEAM + id);
        if (team == null) {
            if (worn == null) return;
            team = board.registerNewTeam(TEAM + id);
        }
        var prefix = worn == null ? Component.empty() : worn.tag();
        if (!team.prefix().equals(prefix)) team.prefix(prefix);
        if (!team.hasEntry(name)) team.addEntry(name);
    }

    private static Set<Scoreboard> boards() { return Bukkit.getOnlinePlayers().stream().map(Player::getScoreboard).collect(Collectors.toSet()); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        var boards = boards();
        boards.add(Bukkit.getScoreboardManager().getMainScoreboard());
        for (var board : boards) {
            var team = board.getTeam(TEAM + e.getPlayer().getUniqueId());
            if (team != null) team.unregister();
        }
    }

    // ── 창 ──

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    void open(Player p) {
        if (plugin.profiles().get(p) == null) return;
        check(p);
        var owned = owned(p);
        var worn = worn(p);
        var buttons = new ArrayList<ActionButton>();
        for (var t : Title.values()) {
            boolean has = owned.contains(t);
            var tip = List.<Component>of(line(how(t), NamedTextColor.WHITE), line(t == worn ? "달고 있음. 누르면 뗍니다" : has ? "누르면 이름 앞에 답니다" : "아직 얻지 못했습니다", NamedTextColor.GRAY));
            buttons.add(plugin.ui().button(line((t == worn ? "✔ " : "") + t.display, has ? t.color : NamedTextColor.DARK_GRAY), tip, 122, pl -> wear(pl, t)));
        }
        plugin.ui().show(p, Board.Art.TITLES, List.of(Ui.text(
                line("모은 칭호 " + owned.size() + " / " + Title.values().length, NamedTextColor.GOLD),
                worn == null ? line("달고 있는 칭호가 없습니다", NamedTextColor.GRAY) : worn.tag().append(line(p.getName(), NamedTextColor.WHITE)))), buttons, 3, null);
    }

    private String how(Title t) {
        if (t.dungeon == null) return t.how;
        var d = plugin.dungeonConfig().dungeons().get(t.dungeon);
        return d == null ? "지금은 얻을 수 없음" : d.name() + " 클리어";
    }

    private void wear(Player p, Title t) {
        var pdc = p.getPersistentDataContainer();
        if (owned(p).contains(t)) {
            if (worn(p) == t) pdc.remove(wornKey);
            else pdc.set(wornKey, PersistentDataType.STRING, t.name());
            plugin.careers().showName(p);
            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
        } else {
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1f);
        }
        open(p);
    }
}
