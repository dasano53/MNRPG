package kr.jhrpg.plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * /지도: 대륙 그림 위에 내 자리와 파티원을 표시하고, 지명을 누르면 정보창에 그곳까지의 방향과 거리를 보여 준다.
 * 길만 알려 주고 옮겨 주지는 않는다. 그림의 자리는 tools/gen_gui.py 의 land() 와 같다.
 */
final class Atlas implements CommandExecutor {
    /** 지도에 나오는 곳. intro: 가 본 뒤에 보여 주는 한 줄 (없으면 null). near 안에 들어서면 도착이다. lock: 아직 갈 수 없는 까닭 (갈 수 있으면 null) */
    record Spot(String id, String name, String intro, String kind, int level, int x, int z, int near, String lock) {
        /** 아직 갈 수 없는 곳. 지도에서 고를 수 없다 */
        boolean locked() { return lock != null; }
    }

    private static final String TRACE = "수상한 기운";

    private static final int COLS = 9, ROWS = 5, MAP_X = 7, MAP_W = 162, MAP_H = 90;
    private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};
    private static final String[] WINDS = {"남", "남서", "서", "북서", "북", "북동", "동", "남동"};

    private final JhRpgPlugin plugin;
    private final NamespacedKey goalKey;
    private Trail trail;
    private boolean phase;

    Atlas(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.goalKey = new NamespacedKey(plugin, "map_goal");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    private List<Spot> spots(Player p) {
        var story = plugin.story();
        var out = new ArrayList<Spot>();
        for (var q : plugin.continent().places.values()) {
            if (q.kind().equals("field")) continue; // 사냥터는 아래에서 dungeons.yml 의 이름과 레벨로 넣는다
            var kind = switch (q.kind()) {
                case "capital" -> "수도";
                case "port" -> "항구 마을";
                case "village" -> "산마을";
                case "mine" -> "광산";
                case "lighthouse", "shrine", "bones" -> "명소";
                case "altar" -> "필드 보스 제단";
                case "range" -> "놀이터";
                default -> "던전 입구";
            };
            var dungeon = plugin.dungeonConfig().dungeons().values().stream().filter(d -> d.name().equals(q.name())).findFirst().orElse(null);
            if (dungeon != null && !story.gateOpen(p, dungeon.id())) { // 찾기 전에는 이름을 숨긴다
                boolean seeking = story.seeking(p, dungeon.id());
                out.add(new Spot(q.id(), seeking ? TRACE : "???", null, seeking ? "이야기에서 찾는 곳" : "아직 알려지지 않은 곳", 0, q.x(), q.z(), 0, seeking ? null : "이야기를 따라가면 찾을 수 있습니다"));
                continue;
            }
            var boss = plugin.dungeonConfig().fieldBosses().bosses().get(q.id());
            out.add(new Spot(q.id(), q.name(), q.intro(), kind, boss == null ? q.level() : boss.level(), q.x(), q.z(), Math.min(30, q.radius()), null));
        }
        for (var f : plugin.dungeonConfig().fields().values()) {
            if (!f.world().equals(Continent.WORLD)) continue;
            var lock = story.fieldOpen(p, f.id()) ? null : "이야기 제" + story.chapterOfField(f.id()).no() + "장에서 열립니다";
            out.add(new Spot("field:" + f.id(), f.name(), f.intro(), "사냥터", f.level(), f.x(), f.z(), f.radius(), lock));
        }
        var arming = story.current(p);
        var shop = arming != null && arming.type() == QuestConfig.Type.ARM ? plugin.town().stand(Town.Role.SHOP) : null;
        if (shop != null && shop.getWorld().getName().equals(Continent.WORLD)) out.add(new Spot("npc:shop", "상인 미르", null, "무기를 주는 상인", 0, shop.getBlockX(), shop.getBlockZ(), 4, null));
        var who = story.meeting(p);
        if (who != null) out.add(new Spot("person:" + who.id(), who.name(), null, "이야기 인물", 0, who.x(), who.z(), 4, null));
        return out;
    }

    // ── 창 ──

    void open(Player p) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        var goal = goal(p);
        var art = new ChestUi.Art(ChestUi.MAP_TOP, ChestUi.MAP_BODY)
                .put(MAP_X, ChestUi.MAP_LEFT, MAP_W / 2).put(MAP_X + MAP_W / 2, ChestUi.MAP_RIGHT, MAP_W / 2);
        if (goal != null) pin(art, ChestUi.PIN_GOAL, goal.x, goal.z);
        var party = plugin.parties().of(p);
        if (party != null) for (var m : party.online()) if (m != p) pin(art, ChestUi.PIN_PARTY, m.getLocation());
        pin(art, ChestUi.PIN_YOU, p.getLocation());

        var cells = new TreeMap<Integer, List<Spot>>();
        for (var s : spots(p)) cells.computeIfAbsent(cell(s.x, COLS, plugin.continent().width()) + COLS * cell(s.z, ROWS, plugin.continent().height()), k -> new ArrayList<>()).add(s);
        var page = new ChestUi.Page(ROWS + 1, art);
        page.exit(0, p, plugin.menu());
        page.set(8, 0, ChestUi.blank(List.of(line("길 안내 끄기", NamedTextColor.RED),
                line(goal == null ? "지금은 안내 중인 곳이 없습니다" : "안내 중: " + goal.name, NamedTextColor.GRAY),
                Component.empty(),
                line("◆ 나", TextColor.color(0x4FF06A)), line("◆ 파티원", TextColor.color(0x5AB4FF)), line("◎ 안내 중인 곳", TextColor.color(0xFF5A4A)))),
                q -> choose(q, null));
        cells.forEach((cell, here) -> page.set(cell % COLS, cell / COLS + 1, ChestUi.blank(describe(p, profile.level(), here, goal)), q -> choose(q, next(here, goal))));
        page.open(p);
    }

    private static int cell(int at, int n, int size) { return Math.clamp((at + size / 2) * n / size, 0, n - 1); }

    private void pin(ChestUi.Art art, int glyph, Location at) {
        if (at.getWorld().getName().equals(Continent.WORLD)) pin(art, glyph, at.getBlockX(), at.getBlockZ());
    }

    private void pin(ChestUi.Art art, int glyph, int x, int z) {
        art.put(MAP_X + cell(x, MAP_W, plugin.continent().width()) - ChestUi.PIN_W / 2, glyph + cell(z, MAP_H, plugin.continent().height()) / 2, ChestUi.PIN_W);
    }

    /** 한 칸에 여러 곳이 있으면 누를 때마다 다음 곳. 끝까지 돌면 안내를 끈다 */
    private static Spot next(List<Spot> here, Spot goal) {
        var open = here.stream().filter(s -> !s.locked()).toList();
        int at = open.indexOf(goal) + 1;
        return at < open.size() ? open.get(at) : null;
    }

    private List<Component> describe(Player p, int level, List<Spot> here, Spot goal) {
        var out = new ArrayList<Component>();
        for (var s : here) {
            if (!out.isEmpty()) out.add(Component.empty());
            out.add(line((s.equals(goal) ? "▶ " : "") + s.name, NamedTextColor.GOLD));
            var kind = line(s.kind, NamedTextColor.GRAY);
            if (s.level > 0) kind = kind.append(line("  Lv." + s.level, level >= s.level ? NamedTextColor.GREEN : NamedTextColor.RED));
            out.add(kind);
            if (s.locked()) {
                out.add(line(s.lock, NamedTextColor.RED));
                continue;
            }
            if (s.intro != null) out.add(plugin.continent().visited(p, s.id) ? line(s.intro, TextColor.color(0xD8CDB4)) : line("아직 가 보지 않은 곳", NamedTextColor.DARK_GRAY));
            if (plugin.continent().portals().gates().containsKey(s.id)) out.add(line("✦ 포탈이 있는 곳", TextColor.color(0x9FE4FF)));
            if (p.getWorld().getName().equals(Continent.WORLD)) out.add(line(WINDS[turn(p, s.x, s.z, 0)] + "쪽으로 " + distance(p, s) + "m", NamedTextColor.WHITE));
        }
        long open = here.stream().filter(s -> !s.locked()).count();
        if (open == 0) return out;
        out.add(Component.empty());
        out.add(line(open > 1 ? "누를 때마다 다음 곳으로 길 안내" : here.contains(goal) ? "누르면 길 안내 끄기" : "누르면 길 안내", NamedTextColor.YELLOW));
        return out;
    }

    private void choose(Player p, Spot s) {
        if (s == null) p.getPersistentDataContainer().remove(goalKey);
        else p.getPersistentDataContainer().set(goalKey, PersistentDataType.STRING, s.id);
        p.playSound(p.getLocation(), s == null ? Sound.UI_BUTTON_CLICK : Sound.ITEM_BOOK_PAGE_TURN, 0.6f, 1.2f);
        open(p);
    }

    // ── 길 안내 ──

    /** 의뢰를 하러 갈 곳: 그 몬스터가 가장 많이 나오는 사냥터, 던전 입구(대륙에 입구가 없으면 수도의 던전 안내인), 광산. 정해진 곳이 없으면 null */
    Spot spotFor(Player p, QuestConfig.QuestDef q) {
        if (q.target().equals(QuestConfig.ANY) && (q.type() == QuestConfig.Type.KILL || q.type() == QuestConfig.Type.DUNGEON)) return null;
        return switch (q.type()) {
            case ARM -> spots(p).stream().filter(s -> s.id.equals("npc:shop")).findFirst().orElse(null);
            case LEVEL -> ground(p);
            case MINE -> spots(p).stream().filter(s -> s.kind.equals("광산")).findFirst().orElse(null);
            case KILL -> plugin.dungeonConfig().fields().values().stream().filter(f -> share(f, q.target()) > 0)
                    .max(Comparator.comparingDouble(f -> share(f, q.target())))
                    .flatMap(f -> spots(p).stream().filter(s -> s.id.equals("field:" + f.id())).findFirst()).orElse(null);
            case DUNGEON, FIND -> {
                var gate = plugin.continent().gate(q.target());
                yield spots(p).stream().filter(s -> gate == null ? s.kind.equals("수도") : s.id.equals(gate.id())).filter(s -> !s.locked()).findFirst().orElse(null);
            }
            case MEET -> spots(p).stream().filter(s -> s.id.equals("person:" + q.target())).findFirst().orElse(null);
            default -> null;
        };
    }

    /** 지금 레벨로 사냥하기 좋은, 열린 사냥터 */
    private Spot ground(Player p) {
        int level = plugin.profiles().get(p).level();
        var open = spots(p).stream().filter(s -> s.id.startsWith("field:") && !s.locked()).toList();
        return open.stream().filter(s -> s.level <= level + 1).max(Comparator.comparingInt(Spot::level)).orElse(open.stream().min(Comparator.comparingInt(Spot::level)).orElse(null));
    }

    private static double share(DungeonConfig.FieldDef f, String mob) {
        return f.spawns().stream().filter(s -> s.mob().equals(mob)).mapToInt(DungeonConfig.FieldSpawn::weight).sum() / (double) f.totalWeight();
    }

    void lead(Player p, String place) { spots(p).stream().filter(s -> s.id.equals(place)).findFirst().ifPresent(s -> lead(p, s)); }

    void lead(Player p, Spot s) {
        p.getPersistentDataContainer().set(goalKey, PersistentDataType.STRING, s.id);
        p.sendMessage(line("길 안내: ", NamedTextColor.GRAY).append(line(s.name, NamedTextColor.WHITE)).append(line("  바닥의 하얀 점을 따라가세요 (끄기: /지도)", NamedTextColor.GRAY)));
    }

    /** 안내 중이거나 이미 그곳에 와 있는지 */
    boolean leading(Player p, Spot s) { return goal(p) != null || distance(p, s) <= 12; }

    void stop(Player p) { p.getPersistentDataContainer().remove(goalKey); }

    private Spot goal(Player p) {
        var id = p.getPersistentDataContainer().get(goalKey, PersistentDataType.STRING);
        return id == null ? null : spots(p).stream().filter(s -> s.id.equals(id) && !s.locked()).findFirst().orElse(null);
    }

    /** 점선이 흐르도록 정보창을 그릴 때마다 한 번 */
    void pulse() { phase = !phase; }

    /** 바닥에 점선을 그리고, 정보창에 넣을 "↗ 솔바람 고원 230m". 안내 중이 아니면 null. 도착했으면 알리고 끝낸다 */
    Component guide(Player p) {
        var s = goal(p);
        if (s == null) return null;
        if (!p.getWorld().getName().equals(Continent.WORLD)) return Component.text(s.name + " (대륙에서 안내)", NamedTextColor.GRAY);
        int far = distance(p, s);
        if (s.near > 0 && far <= s.near) {
            p.getPersistentDataContainer().remove(goalKey);
            plugin.hud().notice(p, Component.text(s.name + "에 도착했습니다", NamedTextColor.GOLD), 3);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7f, 1.4f);
            return null;
        }
        if (trail == null) trail = new Trail(plugin.continent());
        var ahead = trail.show(p, s.x, s.z, phase);
        if (ahead.ferry()) return Component.text("⚓ 뱃사공에게 말 걸기  ", NamedTextColor.YELLOW).append(Component.text(s.name, NamedTextColor.WHITE));
        return Component.text(ARROWS[turn(p, ahead.x(), ahead.z(), p.getYaw())] + " ", NamedTextColor.YELLOW)
                .append(Component.text(s.name + " ", NamedTextColor.WHITE)).append(Component.text(far + "m", NamedTextColor.AQUA));
    }

    private static int distance(Player p, Spot s) { return (int) Math.hypot(s.x - p.getX(), s.z - p.getZ()); }

    /** yaw 쪽을 앞으로 볼 때 (x, z) 가 있는 여덟 방향 (0 = 앞, 시계 방향). 마크의 yaw 0 은 남쪽이다 */
    private static int turn(Player p, double x, double z, float yaw) {
        double to = Math.toDegrees(Math.atan2(-(x - p.getX()), z - p.getZ()));
        return Math.floorMod(Math.round((float) (to - yaw) / 45), 8);
    }
}
