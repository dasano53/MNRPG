package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import kr.jhrpg.core.Repeat;
import kr.jhrpg.plugin.QuestConfig.QuestDef;
import kr.jhrpg.plugin.QuestConfig.Type;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Animals;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.time.LocalDate;
import java.util.*;
import java.util.function.Consumer;

import static kr.jhrpg.plugin.RpgConfig.ph;

/**
 * 의뢰(퀘스트). 게시판(/의뢰 또는 게시판지기 NPC)에서 받고, 조건을 채우면 다시 게시판에서 보상을 받는다.
 * 진행 상태는 플레이어 PDC 에 문자열로 저장한다:
 *   jhrpg:quest_active = "id=진행도;..."   jhrpg:quest_done = "id=완료한 날(epochDay);..."
 */
public final class Quests implements Listener, CommandExecutor {
    /** HIDDEN: 레벨이 높아져 더는 보여 주지 않는 의뢰 */
    enum State { HIDDEN, LOCKED, AVAILABLE, ACTIVE, READY, DONE }

    private final JhRpgPlugin plugin;
    private final NamespacedKey activeKey, doneKey;

    public Quests(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.activeKey = new NamespacedKey(plugin, "quest_active");
        this.doneKey = new NamespacedKey(plugin, "quest_done");
    }

    private Map<String, QuestDef> defs() { return plugin.questConfig().quests(); }

    // ── 저장 ──

    private Map<String, Integer> read(Player p, NamespacedKey key) {
        var out = new LinkedHashMap<String, Integer>();
        var raw = p.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (raw == null || raw.isEmpty()) return out;
        for (var part : raw.split(";")) {
            var kv = part.split("=", 2);
            if (kv.length != 2) continue;
            try {
                out.put(kv[0], Integer.parseInt(kv[1]));
            } catch (NumberFormatException ignored) {
                // 손상된 항목은 버린다
            }
        }
        return out;
    }

    private void write(Player p, NamespacedKey key, Map<String, Integer> map) {
        var sj = new StringJoiner(";");
        map.forEach((k, v) -> sj.add(k + "=" + v));
        p.getPersistentDataContainer().set(key, PersistentDataType.STRING, sj.toString());
    }

    private static int today() { return (int) LocalDate.now().toEpochDay(); }

    // ── 상태 ──

    private int level(Player p) {
        var profile = plugin.profiles().get(p);
        return profile == null ? 0 : profile.level();
    }

    private int progressOf(Player p, QuestDef q, Map<String, Integer> active) {
        if (q.type() == Type.ARM) return Arrays.stream(p.getInventory().getStorageContents()).anyMatch(i -> plugin.weapons().of(i) != null) ? 1 : 0;
        return q.type() == Type.LEVEL ? Math.min(q.amount(), level(p)) : active.getOrDefault(q.id(), 0);
    }

    State state(Player p, QuestDef q, Map<String, Integer> active, Map<String, Integer> done) {
        if (plugin.questConfig().story(q)) { // 이야기는 정해진 차례대로만
            int now = plugin.questConfig().storyStep(done.keySet()), n = plugin.questConfig().steps().indexOf(q.id());
            if (n != now) return n < now ? State.DONE : State.LOCKED;
        }
        if (q.job() != null && (plugin.careers().career(p) != q.job() || q.promotes() && plugin.careers().promoted(p))) return State.HIDDEN;
        if (active.containsKey(q.id())) return progressOf(p, q, active) >= q.amount() ? State.READY : State.ACTIVE;
        var doneDay = done.get(q.id());
        if (doneDay != null && !q.repeat().resetSince(doneDay, today())) return State.DONE;
        if (level(p) > q.maxLevel() || q.job() != null && plugin.careers().level(p) > q.jobMaxLevel()) return State.HIDDEN;
        if (level(p) < q.minLevel() || q.job() != null && plugin.careers().level(p) < q.jobLevel()) return State.LOCKED;
        for (var r : q.requires()) if (!done.containsKey(r)) return State.LOCKED;
        return State.AVAILABLE;
    }

    /** 정보창에 보여 줄 진행 중 의뢰 */
    record Tracked(String name, int now, int max) {}

    // ── 이야기 (Story) ──

    Map<String, Integer> done(Player p) { return read(p, doneKey); }

    Map<String, Integer> active(Player p) { return read(p, activeKey); }

    State state(Player p, QuestDef q) { return state(p, q, active(p), done(p)); }

    void begin(Player p, QuestDef q) {
        var active = active(p);
        active.put(q.id(), 0);
        write(p, activeKey, active);
    }

    /** 끝난 것으로 적고 보상을 준다 */
    void finish(Player p, QuestDef q) {
        var active = active(p);
        active.remove(q.id());
        write(p, activeKey, active);
        var done = done(p);
        done.put(q.id(), today());
        write(p, doneKey, done);
        var got = Mobs.grant(plugin, p, q.rewards());
        p.sendMessage(plugin.config().message("quest-complete", ph("name", q.name()), ph("list", String.join(", ", got))));
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1.2f);
    }

    /** 지금 차례가 아닌 이야기 의뢰를 진행 목록에서 뺀다 (이야기가 생기기 전에 받아 둔 것) */
    void keepOnly(Player p, QuestDef current) {
        var active = active(p);
        if (active.keySet().removeIf(id -> plugin.questConfig().steps().contains(id) && (current == null || !id.equals(current.id())))) write(p, activeKey, active);
    }

    /** 이야기를 steps 번째 의뢰부터 하도록 맞춘다 */
    void setStory(Player p, int steps) {
        var order = plugin.questConfig().steps();
        var done = done(p);
        order.forEach(done::remove);
        for (var id : order.subList(0, steps)) done.put(id, today());
        write(p, doneKey, done);
        keepOnly(p, null);
    }

    /** 정보창에 보여 줄 이야기. 레벨이 모자라면 필요한 레벨을, 다 끝냈으면 null */
    Tracked storyTracked(Player p) {
        var q = plugin.story().current(p);
        if (q == null) return null;
        if (level(p) < q.minLevel()) return new Tracked("Lv." + q.minLevel() + " 부터 이어짐", level(p), q.minLevel());
        return new Tracked(q.name(), progressOf(p, q, active(p)), q.amount());
    }

    int now(Player p, QuestDef q) { return Math.min(q.amount(), progressOf(p, q, active(p))); }

    /** 게시판에서 받은 의뢰. 보상을 받을 수 있는 의뢰가 먼저 */
    List<Tracked> tracked(Player p) {
        var active = read(p, activeKey);
        return active.keySet().stream().map(defs()::get).filter(q -> q != null && !plugin.questConfig().story(q))
                .map(q -> new Tracked(q.name(), progressOf(p, q, active), q.amount()))
                .sorted(Comparator.comparing(t -> t.now() < t.max())).toList();
    }

    // ── 진행 ──

    /** 고기를 얻는 가축 */
    private static final Set<EntityType> LIVESTOCK = EnumSet.of(EntityType.COW, EntityType.MOOSHROOM, EntityType.PIG, EntityType.SHEEP, EntityType.CHICKEN, EntityType.RABBIT);

    /** 처치·클리어·채집 등이 일어났을 때 맞는 진행 중 의뢰를 count 만큼 올린다 */
    public void progress(Player p, Type type, String target, int count) { progress(p, type, target, count, false); }

    private void progress(Player p, Type type, String target, int count, boolean storyOnly) {
        var active = read(p, activeKey);
        if (active.isEmpty()) return;
        boolean changed = false;
        for (var entry : active.entrySet()) {
            var q = defs().get(entry.getKey());
            if (q == null || q.type() != type || entry.getValue() >= q.amount()) continue;
            if (!q.target().equals(target) && !q.target().equals(QuestConfig.ANY)) continue;
            boolean story = plugin.questConfig().story(q);
            if (storyOnly && !story) continue;
            int now = Math.min(q.amount(), entry.getValue() + count);
            entry.setValue(now);
            changed = true;
            if (now >= q.amount()) {
                if (story) continue; // 보상은 Story 가 바로 준다
                plugin.hud().notice(p, plugin.config().message("quest-ready", ph("name", q.name())), 4);
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.6f);
            } else {
                plugin.hud().say(p, plugin.config().message("quest-progress", ph("name", q.name()), ph("now", now), ph("max", q.amount())));
            }
        }
        if (changed) write(p, activeKey, active);
    }

    @EventHandler
    public void onKill(EntityDeathEvent e) {
        var killer = e.getEntity().getKiller();
        var id = Mobs.idOf(e.getEntity());
        if (killer == null) return;
        if (id != null) {
            progress(killer, Type.KILL, id, 1);
            // 이야기는 가까운 파티원도 함께 나아간다
            for (var m : plugin.parties().shareGroup(killer, e.getEntity().getLocation())) if (m != killer) progress(m, Type.KILL, id, 1, true);
        }
        // 새끼는 치지 않는다
        else if (LIVESTOCK.contains(e.getEntityType()) && e.getEntity() instanceof Animals a && a.isAdult()) progress(killer, Type.LIVESTOCK, null, 1);
    }

    /** 다 자란 작물만 친다 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHarvest(BlockBreakEvent e) {
        var b = e.getBlock();
        if (e.getPlayer().getGameMode() != GameMode.CREATIVE && Careers.ripe(b)) progress(e.getPlayer(), Type.HARVEST, null, 1);
    }

    /** 들어왔을 때 받을 수 있는 일일·주간 의뢰를 알린다 */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        var p = e.getPlayer();
        p.getScheduler().runDelayed(plugin, t -> {
            var active = read(p, activeKey);
            var done = read(p, doneKey);
            long n = defs().values().stream().filter(q -> q.repeats() && state(p, q, active, done) == State.AVAILABLE).count();
            if (n > 0) p.sendMessage(plugin.config().message("quest-repeat", ph("count", n)));
        }, null, 80L);
    }

    // ── 게시판 창 ──

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    /** 진행도 빈 칸 색 (갈색 버튼·게시판 위) */
    private static final TextColor EMPTY_CELL = TextColor.color(0x5E5044);
    private static final TextColor FOLD_COLOR = TextColor.color(0xF0DCB0);

    /** 글자 크기로 그려지는 아이템 그림 */
    private static Component icon(QuestDef q, State state) {
        if (state == State.ACTIVE && q.type() == Type.HERB) return Ui.blockSprite("poppy");
        var item = switch (state) {
            case READY -> "emerald";
            case DONE -> "book";
            case LOCKED -> "barrier";
            case HIDDEN -> "barrier";
            case AVAILABLE -> q.repeats() ? "clock_00" : "writable_book";
            case ACTIVE -> switch (q.type()) {
                case KILL, ARM -> "iron_sword";
                case LEVEL -> "experience_bottle";
                case DUNGEON, FIND -> "trial_key";
                case MEET -> "writable_book";
                case MINE -> "iron_pickaxe";
                case FISH -> "fishing_rod";
                case HARVEST -> "wheat";
                case LIVESTOCK -> "beef";
                case COOK -> "cooked_beef";
                case HERB, ENHANCE, REFINE, PROMOTE, AWAKEN -> "amethyst_shard";
                case DAILY -> "clock_00";
            };
        };
        return Ui.sprite(item);
    }

    private static NamedTextColor color(State state) {
        return switch (state) {
            case READY -> NamedTextColor.GREEN;
            case ACTIVE -> NamedTextColor.AQUA;
            case AVAILABLE -> NamedTextColor.YELLOW;
            default -> NamedTextColor.GRAY;
        };
    }

    private static Component title(QuestDef q, State state) {
        return Component.empty().append(icon(q, state)).append(Component.text(" "))
                .append(Weapons.line(q.name(), state == State.AVAILABLE ? NamedTextColor.WHITE : color(state)));
    }

    /** 진행 중이면 "■■■□□ 3/5", 아니면 목표 */
    private Component goal(Player p, QuestDef q, State state, Map<String, Integer> active, int cells) {
        if (state == State.ACTIVE || state == State.READY) {
            int now = Math.min(q.amount(), progressOf(p, q, active));
            return Ui.bar(now, q.amount(), cells, color(state), EMPTY_CELL)
                    .append(Weapons.line(" " + now + "/" + q.amount(), NamedTextColor.WHITE));
        }
        return Weapons.line("목표 " + target(q), NamedTextColor.GRAY);
    }

    /** 진행 숫자 앞에 적는 짧은 목표 */
    String goalName(QuestDef q) {
        return switch (q.type()) {
            case KILL -> prey(q) + " 처치";
            case DUNGEON -> dungeonName(q) + " 클리어";
            case LEVEL -> "레벨 올리기";
            default -> target(q);
        };
    }

    private String prey(QuestDef q) { return q.target().equals(QuestConfig.ANY) ? "몬스터" : plugin.dungeonConfig().mobs().get(q.target()).name(); }

    private String dungeonName(QuestDef q) { return q.target().equals(QuestConfig.ANY) ? "던전" : plugin.dungeonConfig().dungeons().get(q.target()).name(); }

    String target(QuestDef q) {
        return switch (q.type()) {
            case ARM -> "상인 미르에게 무기 받기";
            case KILL -> prey(q) + " " + q.amount() + "마리 처치";
            case DUNGEON -> dungeonName(q) + " " + q.amount() + "회 클리어";
            case FIND -> "던전 입구 찾기";
            case MEET -> plugin.questConfig().people().get(q.target()).name() + " 만나기";
            case LEVEL -> "Lv." + q.amount() + " 달성";
            case MINE -> "광석 " + q.amount() + "개 캐기";
            case FISH -> "물고기 " + q.amount() + "마리 낚기";
            case HARVEST -> "다 자란 작물 " + q.amount() + "개 거두기";
            case LIVESTOCK -> "가축 " + q.amount() + "마리 잡기";
            case COOK -> (q.target().equals(QuestConfig.ANY) ? "요리" : plugin.cookingConfig().foods().get(q.target()).name()) + " " + q.amount() + "번 만들기";
            case HERB -> "약초 " + q.amount() + "개 캐기";
            case ENHANCE -> "장비 강화 " + q.amount() + "번 하기";
            case REFINE -> "장비 세공 " + q.amount() + "번 하기";
            case PROMOTE -> "장비 승급·제작 " + q.amount() + "번 하기";
            case AWAKEN -> "무기 각성 " + q.amount() + "번 하기";
            case DAILY -> "일일 의뢰 " + q.amount() + "개 완료";
        };
    }

    private Component status(Player p, QuestDef q, State state, Map<String, Integer> done) {
        return switch (state) {
            case HIDDEN -> Component.empty();
            case LOCKED -> Weapons.line(lockReason(p, q, done), NamedTextColor.RED);
            case AVAILABLE -> Weapons.line(switch (q.repeat()) {
                case DAILY -> "매일 받을 수 있는 의뢰";
                case WEEKLY -> "매주 받을 수 있는 의뢰";
                case NONE -> "받을 수 있는 의뢰";
            }, NamedTextColor.YELLOW);
            case ACTIVE -> Weapons.line("진행 중", NamedTextColor.GRAY);
            case READY -> Weapons.line("조건 달성! 보상을 받으세요", NamedTextColor.GREEN);
            case DONE -> Weapons.line(switch (q.repeat()) {
                case DAILY -> "오늘 완료함 (내일 다시)";
                case WEEKLY -> "이번 주 완료함 (월요일에 다시)";
                case NONE -> "완료함";
            }, NamedTextColor.DARK_GRAY);
        };
    }

    /** 게시판: 지금 할 수 있는 의뢰만. 완료 가능한 것부터 보여 주고, 일일·주간과 잠긴 것, 끝낸 것은 따로 묶는다. */
    public void open(Player p) { board(p, false); }

    private void board(Player p, boolean repeats) {
        var active = read(p, activeKey);
        var done = read(p, doneKey);
        var byState = new EnumMap<State, List<QuestDef>>(State.class);
        for (var s : State.values()) byState.put(s, new ArrayList<>());
        var ready = new ArrayList<QuestDef>(); // 접어 둔 일일·주간 가운데 보상 대기·새 의뢰
        var fresh = new ArrayList<QuestDef>();
        for (var q : defs().values()) {
            if (plugin.questConfig().story(q)) continue;
            var s = state(p, q, active, done);
            if (q.repeats() == repeats) byState.get(s).add(q);
            if (q.repeats() && s == State.READY) ready.add(q);
            if (q.repeats() && s == State.AVAILABLE) fresh.add(q);
        }

        var buttons = new ArrayList<ActionButton>();
        var summary = new ArrayList<Component>();
        if (!repeats) buttons.add(plugin.ui().button(plugin.story().label(p), List.of(), BUTTON_WIDTH, plugin.book()::open));
        for (var s : List.of(State.READY, State.ACTIVE, State.AVAILABLE)) {
            var quests = byState.get(s);
            for (var q : quests) buttons.add(questButton(p, q, s, active, done));
            if (!quests.isEmpty()) summary.add(Weapons.line(switch (s) {
                case READY -> "보상 대기 ";
                case ACTIVE -> "진행 중 ";
                default -> "새 의뢰 ";
            } + quests.size(), color(s)));
        }
        var head = summary.isEmpty() ? Weapons.line("지금 할 수 있는 의뢰가 없습니다.", NamedTextColor.GRAY)
                : Component.join(JoinConfiguration.separator(Weapons.line("  ·  ", NamedTextColor.DARK_GRAY)), summary);
        if (repeats) {
            if (ready.size() > 1) buttons.add(allButton("보상 모두 받기", NamedTextColor.GREEN, ready, State.READY));
            if (fresh.size() > 1) buttons.add(allButton("모두 수락하기", NamedTextColor.YELLOW, fresh, State.AVAILABLE));
            for (var q : byState.get(State.DONE)) buttons.add(questButton(p, q, State.DONE, active, done));
        } else {
            var count = !ready.isEmpty() ? "  보상 " + ready.size() : !fresh.isEmpty() ? "  새 의뢰 " + fresh.size() : "";
            buttons.add(plugin.ui().button("일일·주간 의뢰" + count, ready.isEmpty() ? FOLD_COLOR : NamedTextColor.GREEN, BUTTON_WIDTH, pl -> board(pl, true)));
        }
        for (var s : repeats ? List.<State>of() : List.of(State.LOCKED, State.DONE)) {
            int n = byState.get(s).size();
            if (n > 0) buttons.add(plugin.ui().button(foldTitle(s) + " " + n + "개 보기", FOLD_COLOR, BUTTON_WIDTH, pl -> openFolded(pl, s)));
        }
        plugin.ui().show(p, Board.Art.QUEST_BOARD, List.of(Ui.text(head)), buttons, 2, repeats ? this::open : null);
    }

    private ActionButton allButton(String label, TextColor color, List<QuestDef> quests, State expected) {
        return plugin.ui().button(label, color, BUTTON_WIDTH, pl -> {
            for (var q : quests) act(pl, q.id(), expected);
            board(pl, true);
        });
    }

    private static final int BUTTON_WIDTH = 200;

    private static String foldTitle(State s) { return s == State.LOCKED ? "잠긴 의뢰" : "끝낸 의뢰"; }

    private ActionButton questButton(Player p, QuestDef q, State state, Map<String, Integer> active, Map<String, Integer> done) {
        var label = title(q, state);
        if (state == State.ACTIVE) label = label.append(Component.text("  ")).append(goal(p, q, state, active, 5));
        return plugin.ui().button(label, tooltip(p, q, state, active, done), BUTTON_WIDTH, pl -> detail(pl, q.id()));
    }

    private static final TextColor TIP_HEAD = TextColor.color(0xF6DEA0), TIP_TEXT = TextColor.color(0xF0E6D2),
            TIP_DESC = TextColor.color(0xC9B99F), TIP_LABEL = TextColor.color(0x9A8060), TIP_LINE = TextColor.color(0x685236);

    /** 의뢰 버튼에 마우스를 올리면 뜨는 설명 */
    private List<Component> tooltip(Player p, QuestDef q, State state, Map<String, Integer> active, Map<String, Integer> done) {
        var divider = Component.text(" ".repeat(36), TIP_LINE, TextDecoration.STRIKETHROUGH);
        boolean started = state == State.ACTIVE || state == State.READY;
        var out = new ArrayList<Component>();
        out.add(icon(q, state).append(Component.text(" " + q.name(), TIP_HEAD)));
        out.add(divider);
        out.add(Component.text(q.desc(), TIP_DESC));
        out.add(Component.empty());
        out.add(started ? Component.text("진행  ", TIP_LABEL).append(goal(p, q, state, active, 10))
                : Component.text("목표  ", TIP_LABEL).append(Component.text(target(q), TIP_TEXT)));
        out.add(Component.text("보상", TIP_LABEL));
        out.addAll(rewardLines(q));
        out.add(divider);
        out.add(status(p, q, state, done).color(switch (state) {
            case HIDDEN, LOCKED -> TextColor.color(0xE0705A);
            case READY -> TextColor.color(0x9CCB6A);
            case AVAILABLE -> TIP_HEAD;
            case ACTIVE -> TIP_TEXT;
            case DONE -> TIP_LABEL;
        }));
        return out;
    }

    /** 잠긴 의뢰 / 끝낸 의뢰만 모은 창 */
    private void openFolded(Player p, State fold) {
        var active = read(p, activeKey);
        var done = read(p, doneKey);
        var buttons = new ArrayList<ActionButton>();
        for (var q : defs().values())
            if (!q.repeats() && !plugin.questConfig().story(q) && state(p, q, active, done) == fold) buttons.add(questButton(p, q, fold, active, done));
        plugin.ui().show(p, fold == State.LOCKED ? Board.Art.QUEST_LOCKED : Board.Art.QUEST_DONE, List.of(Ui.text(Weapons.line(
                fold == State.LOCKED ? "마우스를 올리면 여는 조건이 보입니다." : "이미 보상을 받은 의뢰입니다.", NamedTextColor.GRAY))),
                buttons, 2, this::open);
    }

    /** 그 직업의 승급 의뢰 id. 없으면 null */
    String promotion(Careers.Career job) {
        return defs().values().stream().filter(q -> q.promotes() && q.job() == job).map(QuestDef::id).findFirst().orElse(null);
    }

    /** 직업을 바꾸면 하던 직업 의뢰는 사라지고 승급 의뢰는 처음부터 다시 한다. 오늘 끝낸 일일 의뢰는 되돌아와도 다시 받을 수 없다 */
    void forgetCareer(Player p) {
        for (var key : List.of(activeKey, doneKey)) {
            var map = read(p, key);
            if (map.keySet().removeIf(id -> defs().get(id) != null && (key == activeKey ? defs().get(id).job() != null : defs().get(id).promotes()))) write(p, key, map);
        }
    }

    void detail(Player p, String id) {
        var q = defs().get(id);
        if (q == null) {
            open(p);
            return;
        }
        Consumer<Player> back = pl -> board(pl, q.repeats());
        var active = read(p, activeKey);
        var done = read(p, doneKey);
        var state = state(p, q, active, done);
        var body = new ArrayList<DialogBody>();
        body.add(Ui.text(title(q, state), Weapons.line(q.desc(), NamedTextColor.WHITE),
                goal(p, q, state, active, 16).append(Weapons.line("  ·  ", NamedTextColor.DARK_GRAY)).append(status(p, q, state, done)),
                rewardLine(q)));
        body.addAll(rewardBody(q));
        var buttons = new ArrayList<ActionButton>();
        switch (state) {
            case AVAILABLE -> buttons.add(plugin.ui().button("수락하기", NamedTextColor.YELLOW, 150, pl -> {
                act(pl, id, State.AVAILABLE);
                back.accept(pl);
            }));
            case READY -> buttons.add(plugin.ui().button("보상 받기", NamedTextColor.GREEN, 150, pl -> {
                act(pl, id, State.READY);
                back.accept(pl);
            }));
            case ACTIVE -> {
                var spot = plugin.atlas().spotFor(p, q);
                if (spot != null) buttons.add(plugin.ui().button("길 안내: " + spot.name(), NamedTextColor.YELLOW, 150, pl -> plugin.atlas().lead(pl, spot)));
                buttons.add(plugin.ui().button("포기하기", NamedTextColor.RED, 150, pl ->
                    plugin.ui().confirm(pl, Board.Art.QUEST_ABANDON, List.of(Ui.text(Weapons.line("'" + q.name() + "' 의뢰를 포기할까요? 진행도가 사라집니다.", NamedTextColor.WHITE))),
                            Weapons.line("포기", NamedTextColor.RED), pp -> {
                                act(pp, id, State.ACTIVE);
                                back.accept(pp);
                            },
                            Weapons.line("취소", NamedTextColor.GRAY), pp -> detail(pp, id))));
            }
            default -> { }
        }
        boolean folded = !q.repeats() && (state == State.LOCKED || state == State.DONE);
        var art = switch (q.type()) {
            case KILL, ARM -> Board.Art.QUEST_KILL;
            case LEVEL -> Board.Art.QUEST_LEVEL;
            case DUNGEON, FIND -> Board.Art.QUEST_DUNGEON;
            case MINE, FISH, HARVEST, LIVESTOCK, COOK, HERB -> Board.Art.JOBS;
            case ENHANCE, REFINE, PROMOTE, AWAKEN -> Board.Art.FORGE;
            case MEET -> Board.Art.STORY;
            case DAILY -> Board.Art.QUEST_BOARD;
        };
        plugin.ui().show(p, art, body, buttons, 1,
                folded ? pl -> openFolded(pl, state) : back);
    }

    /** 상세 창의 보상 중 골드·경험치 */
    private static Component rewardLine(QuestDef q) {
        var r = q.rewards();
        var money = new ArrayList<Component>();
        if (r.gold() > 0) money.add(Weapons.line(r.gold() + "G", NamedTextColor.GOLD));
        if (r.exp() > 0) money.add(Weapons.line("경험치 " + r.exp(), NamedTextColor.GREEN));
        if (q.jobExp() > 0) money.add(Weapons.line(q.job().display + " 경험치 " + q.jobExp(), NamedTextColor.AQUA));
        return Weapons.line("보상  ", NamedTextColor.GRAY)
                .append(Component.join(JoinConfiguration.separator(Weapons.line("  ·  ", NamedTextColor.DARK_GRAY)), money));
    }

    /** 상세 창의 보상 중 아이템은 그림으로 */
    private List<DialogBody> rewardBody(QuestDef q) {
        var out = new ArrayList<DialogBody>();
        for (var d : q.rewards().drops()) {
            ItemStack item;
            Component name;
            switch (d.item()) {
                case "protect_scroll" -> {
                    item = plugin.enhanceGui().protectScroll(d.amount());
                    name = Weapons.line("장비 보호권", NamedTextColor.AQUA);
                }
                case "gear" -> {
                    var def = plugin.gearConfig().gear().get(d.id());
                    item = plugin.gear().create(def);
                    item.setAmount(d.amount());
                    name = Weapons.line(def.name(), NamedTextColor.GOLD);
                }
                case "core" -> {
                    var part = plugin.gearConfig().parts().get(d.id());
                    item = plugin.weapons().part(part, d.amount());
                    name = Weapons.line(part.name(), TextColor.color(part.color()));
                }
                default -> {
                    item = SkillGui.cardIcon(d.grade());
                    item.setAmount(d.amount());
                    name = Weapons.line(d.grade().displayName + " 권능 카드", d.grade().color);
                    var shown = name;
                    item.editMeta(meta -> meta.displayName(shown));
                }
            }
            if (d.amount() > 1) name = name.append(Weapons.line(" x" + d.amount(), NamedTextColor.WHITE));
            if (d.chance() < 1) name = name.append(Weapons.line(" (" + Math.round(d.chance() * 100) + "% 확률)", NamedTextColor.GRAY));
            out.add(Ui.item(item, List.of(name)));
        }
        return out;
    }

    /** 버튼을 누른 순간의 상태가 창을 띄울 때와 같을 때만 처리한다 (오래된 창 버튼 방지) */
    void act(Player p, String id, State expected) {
        var q = defs().get(id);
        if (q == null) return;
        var active = read(p, activeKey);
        var done = read(p, doneKey);
        if (state(p, q, active, done) != expected) return;
        switch (expected) {
            case AVAILABLE -> {
                active.put(q.id(), 0);
                write(p, activeKey, active);
                p.sendMessage(plugin.config().message("quest-accept", ph("name", q.name())));
                p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1f);
                var spot = plugin.atlas().spotFor(p, q);
                if (spot != null) plugin.atlas().lead(p, spot);
            }
            case ACTIVE -> {
                active.remove(q.id());
                write(p, activeKey, active);
                p.sendMessage(plugin.config().message("quest-abandon", ph("name", q.name())));
            }
            case READY -> {
                active.remove(q.id());
                write(p, activeKey, active);
                done.put(q.id(), today());
                write(p, doneKey, done);
                var got = Mobs.grant(plugin, p, q.rewards());
                p.sendMessage(plugin.config().message("quest-complete", ph("name", q.name()), ph("list", String.join(", ", got))));
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1.2f);
                if (q.promotes()) plugin.careers().promote(p);
                if (q.jobExp() > 0) plugin.careers().addExp(p, q.jobExp());
                if (q.repeat() == Repeat.DAILY) progress(p, Type.DAILY, q.id(), 1);
            }
            default -> { }
        }
    }

    String lockReason(Player p, QuestDef q, Map<String, Integer> done) {
        if (level(p) < q.minLevel()) return "Lv." + q.minLevel() + " 부터";
        if (q.job() != null && plugin.careers().level(p) < q.jobLevel()) return q.job().display + " Lv." + q.jobLevel() + " 부터";
        for (var r : q.requires()) {
            if (!done.containsKey(r)) {
                var req = defs().get(r);
                return "먼저: " + (req == null ? r : req.name());
            }
        }
        return "";
    }

    /** 설명 상자의 보상: 한 줄에 하나씩 */
    List<Component> rewardLines(QuestDef q) {
        var out = new ArrayList<Component>();
        var r = q.rewards();
        if (q.promotes()) out.add(reward("nether_star", "승급 : " + q.job().display + " 출신 " + q.job().next, TIP_TEXT));
        if (r.gold() > 0) out.add(reward("gold_ingot", r.gold() + "G", TIP_TEXT));
        if (r.exp() > 0) out.add(reward("experience_bottle", "경험치 " + r.exp(), TIP_TEXT));
        if (q.jobExp() > 0) out.add(reward("experience_bottle", q.job().display + " 경험치 " + q.jobExp(), TIP_TEXT));
        for (var d : r.drops()) {
            var line = switch (d.item()) {
                case "protect_scroll" -> reward("paper", "장비 보호권", TIP_TEXT);
                case "gear" -> reward("iron_chestplate", plugin.gearConfig().gear().get(d.id()).name(), TIP_TEXT);
                case "core" -> reward("nether_star", plugin.gearConfig().parts().get(d.id()).name(), TIP_TEXT);
                default -> reward("paper", d.grade().displayName + " 권능 카드", d.grade().color);
            };
            if (d.amount() > 1) line = line.append(Component.text(" x" + d.amount(), TIP_TEXT));
            if (d.chance() < 1) line = line.append(Component.text(" " + Math.round(d.chance() * 100) + "%", TIP_LABEL));
            out.add(line);
        }
        return out;
    }

    private static Component reward(String item, String text, TextColor color) {
        return Component.empty().append(Ui.sprite(item)).append(Component.text(" " + text, color));
    }
}