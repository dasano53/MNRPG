package kr.jhrpg.plugin;

import kr.jhrpg.plugin.QuestConfig.Chapter;
import kr.jhrpg.plugin.QuestConfig.QuestDef;
import kr.jhrpg.plugin.QuestConfig.Type;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 모험 일지: 이야기의 장마다 할 일이 길로 이어진 창. 끝낸 것, 지금 할 것, 남은 것이 한눈에 보이고
 * 지난 말도 다시 읽는다. 아랫줄에는 배우기 의뢰([안내])가 있다. 그림은 tools/gen_gui.py 의 book().
 */
final class Book implements Listener {
    /** 한 장에 놓을 수 있는 단계. 첫 줄은 왼쪽에서 오른쪽, 둘째 줄은 오른쪽에서 왼쪽 */
    static final int STEPS = 8;
    private static final int NODE_W = 20, LINK_W = 14, DOWN_W = 8, LEAD_W = 72, READ_W = 90, WRAP = 24;
    private static final String LESSON = "guide_";
    private static final TextColor NAME = TextColor.color(0xF6C66A), LABEL = TextColor.color(0x9A8060);

    private final JhRpgPlugin plugin;
    private final NamespacedKey itemKey;

    Book(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.itemKey = new NamespacedKey(plugin, "story_book");
    }

    // ── 아이템 ──

    /** 아직 받지 않은 사람의 가방에 빈 칸이 있으면 한 번 준다. 마지막 단축 칸이 비었으면 거기에 */
    void give(Player p) {
        var inv = p.getInventory();
        if (p.getPersistentDataContainer().has(itemKey) || inv.firstEmpty() == -1) return;
        p.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        var item = ItemStack.of(Material.PAPER);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("written_book"));
        item.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
        ChestUi.label(item, List.of(line("모험 일지", NAME), line("우클릭: 지금 할 일과 이야기 보기", NamedTextColor.GRAY), line("잃어버려도 /일지 로 열 수 있습니다", NamedTextColor.DARK_GRAY)));
        item.editMeta(m -> m.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1));
        if (inv.getItem(8) == null) inv.setItem(8, item);
        else inv.addItem(item);
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (!e.getAction().isRightClick() || e.getItem() == null || !e.getItem().getPersistentDataContainer().has(itemKey)) return;
        e.setCancelled(true);
        if (e.getHand() == EquipmentSlot.HAND) open(e.getPlayer());
    }

    // ── 창 ──

    void open(Player p) {
        if (plugin.profiles().get(p) == null) return;
        var now = plugin.story().chapter(p);
        page(p, now == null ? plugin.questConfig().chapters().getLast() : now);
        p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.7f, 1.1f);
    }

    private static int col(int i) { return i < 4 ? 1 + i * 2 : 7 - (i - 4) * 2; }

    private static int row(int i) { return i < 4 ? 1 : 3; }

    private void page(Player p, Chapter c) {
        var story = plugin.story();
        var cfg = plugin.questConfig();
        int first = cfg.steps().indexOf(c.steps().getFirst()), at = story.step(p) - first; // at: 이 장에서 지금 할 차례
        var current = story.current(p);
        var spot = current == null ? null : plugin.atlas().spotFor(p, current);

        var art = new ChestUi.Art(ChestUi.BOOK_TOP, ChestUi.BOOK_BODY).put(6 + c.no() * 18, ChestUi.BOOK_TAB, 20);
        for (int i = 0; i < c.steps().size(); i++) {
            int x = 8 + col(i) * 18, line = i < 4 ? 0 : 1;
            art.put(x - 2, ChestUi.BOOK_NODE + line * 3 + (i < at ? 0 : i == at ? 1 : 2), NODE_W);
            if (i == at) art.put(i == 4 ? x + 1 : line == 0 ? x - 17 : x + 19, ChestUi.BOOK_ARROW + (i == 4 ? 2 : line), LINK_W);
            else if (i == 4) art.put(x + 4, ChestUi.BOOK_DOWN + (i < at ? 1 : 0), DOWN_W);
            else if (i > 0) art.put(line == 0 ? x - 17 : x + 19, ChestUi.BOOK_LINK + line * 2 + (i < at ? 1 : 0), LINK_W);
        }
        art.put(7, ChestUi.BOOK_LEAD + (spot == null ? 1 : 0), LEAD_W).put(79, ChestUi.BOOK_READ, READ_W);

        var page = new ChestUi.Page(6, art);
        page.exit(0, p, plugin.menu());
        for (var other : cfg.chapters()) {
            int state = story.chapter(p) == null || other.no() < story.chapter(p).no() ? 0 : other == story.chapter(p) ? 1 : 2;
            page.set(other.no(), 0, ChestUi.icon("gui/chapter_" + other.no() + "_" + List.of("done", "now", "lock").get(state), chapterTip(p, other, state)),
                    state == 2 ? null : q -> turn(q, other));
        }
        for (int i = 0; i < c.steps().size(); i++) {
            var q = cfg.quests().get(c.steps().get(i));
            int n = i;
            page.set(col(i), row(i), icon(q, i - at, stepTip(p, q, i + 1, i - at)), i < at ? pl -> read(pl, c, n) : i == at ? this::lead : null);
        }
        var leadTip = spot == null ? List.of(line("지금 할 일은 정해진 곳이 없습니다", NamedTextColor.GRAY))
                : List.of(line("길 안내: " + spot.name(), NAME), line("바닥에 목적지까지 하얀 점이 이어집니다", NamedTextColor.GRAY));
        for (int x = 0; x < 4; x++) page.set(x, 4, ChestUi.blank(leadTip), spot == null ? null : this::lead);
        for (int x = 4; x < 9; x++) page.set(x, 4, ChestUi.blank(List.of(line("이 장의 이야기 읽기", TextColor.color(0x7FC8F0)), line("지금까지 들은 말을 차례로 봅니다", NamedTextColor.GRAY))), pl -> read(pl, c, -1));
        lessons(p, c, page);
        page.set(8, 5, ChestUi.icon("treasure/crystal", List.of(line("숨은 보물", NAME), line("별빛 크리스탈과 이름난 무기의 소문", NamedTextColor.GRAY),
                line("누르면 찾은 수와 수수께끼 보기", NamedTextColor.YELLOW))), q -> plugin.ui().show(q, Board.Art.STORY, List.of(Ui.text(plugin.treasures().progress(q)), Ui.text(plugin.relics().progress(q))),
                List.of(plugin.ui().button("◀ 모험 일지", NAME, 150, pl -> turn(pl, c))), 1, null));
        page.open(p);
    }

    private void turn(Player p, Chapter c) {
        p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.7f, 1.2f);
        page(p, c);
    }

    /** 지금 할 일의 자리로 점선을 켜고 창을 닫는다 */
    private void lead(Player p) {
        var q = plugin.story().current(p);
        var spot = q == null ? null : plugin.atlas().spotFor(p, q);
        if (spot == null) return;
        p.closeInventory();
        plugin.atlas().lead(p, spot);
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.6f, 1.3f);
    }

    private List<Component> chapterTip(Player p, Chapter c, int state) {
        if (state == 2) return List.of(line("제" + c.no() + "장  ???", NamedTextColor.DARK_GRAY), line("앞 장을 끝내면 열립니다", NamedTextColor.GRAY));
        var out = new ArrayList<Component>(List.of(line("제" + c.no() + "장  " + c.name(), NAME), line(state == 0 ? "끝낸 장" : "지금 하는 장", state == 0 ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
        for (var f : c.fields()) {
            var field = plugin.dungeonConfig().fields().get(f);
            out.add(line("사냥터  ", LABEL).append(line(field.name() + " Lv." + field.level(), NamedTextColor.WHITE)));
        }
        out.add(line("던전  ", LABEL).append(line(plugin.story().gateOpen(p, c.dungeon()) ? plugin.dungeonConfig().dungeons().get(c.dungeon()).name() : "아직 찾지 못함", NamedTextColor.WHITE)));
        return out;
    }

    /** @param turn 지금 차례에서 얼마나 떨어졌나: 음수 끝냄, 0 지금, 양수 아직 */
    private List<Component> stepTip(Player p, QuestDef q, int no, int turn) {
        var out = new ArrayList<Component>();
        boolean secret = turn > 0 && (q.type() == Type.FIND || q.type() == Type.DUNGEON);
        out.add(line(no + ". " + (secret ? "???" : q.name()), turn < 0 ? NamedTextColor.GREEN : turn == 0 ? NAME : NamedTextColor.GRAY));
        if (turn > 0) {
            out.add(line("앞의 할 일을 끝내면 이어집니다", NamedTextColor.DARK_GRAY));
            return out;
        }
        for (var s : wrap(q.desc())) out.add(line(s, NamedTextColor.GRAY));
        out.add(Component.empty());
        out.add(line("목표  ", LABEL).append(line(plugin.quests().target(q), NamedTextColor.WHITE)));
        if (turn == 0) {
            var level = plugin.profiles().get(p).level();
            if (level < q.minLevel()) out.add(line("레벨 " + q.minLevel() + "부터 이어집니다 (지금 " + level + ")", NamedTextColor.RED));
            else out.add(line("진행  ", LABEL).append(line(plugin.quests().now(p, q) + " / " + q.amount(), NamedTextColor.YELLOW)));
            var spot = plugin.atlas().spotFor(p, q);
            if (spot != null) out.add(line("가는 곳  ", LABEL).append(line(spot.name(), NamedTextColor.WHITE)));
        }
        var rewards = plugin.quests().rewardLines(q);
        if (!rewards.isEmpty()) {
            out.add(line(turn < 0 ? "받은 보상" : "보상", LABEL));
            for (var r : rewards) out.add(r.decoration(TextDecoration.ITALIC, false));
        }
        out.add(Component.empty());
        out.add(turn < 0 ? line("✔ 끝냄 · 누르면 이야기 다시 읽기", NamedTextColor.GREEN) : line("▶ 누르면 길 안내", NamedTextColor.YELLOW));
        return out;
    }

    private static ItemStack icon(QuestDef q, int turn, List<Component> tip) {
        if (turn > 0) return ChestUi.icon("gui/step_lock", tip);
        var kind = switch (q.type()) {
            case ARM -> "weapon";
            case MEET -> "meet_" + q.target();
            case LEVEL -> "level";
            case FIND -> "find";
            case DUNGEON -> "dungeon";
            default -> "kill";
        };
        return ChestUi.icon("gui/step_" + kind + (turn < 0 ? "_done" : ""), tip);
    }

    /** 빈칸에서 끊어 여러 줄로. 아이템 설명은 저절로 줄이 바뀌지 않는다 */
    private static List<String> wrap(String text) {
        var out = new ArrayList<String>();
        var now = new StringBuilder();
        for (var word : text.split(" ")) {
            if (!now.isEmpty() && now.length() + word.length() >= WRAP) {
                out.add(now.toString());
                now.setLength(0);
            }
            now.append(now.isEmpty() ? "" : " ").append(word);
        }
        out.add(now.toString());
        return out;
    }

    // ── 배우기 의뢰 ──

    private void lessons(Player p, Chapter c, ChestUi.Page page) {
        page.set(0, 5, ChestUi.label(ItemStack.of(Material.KNOWLEDGE_BOOK), List.of(line("배우기", NAME), line("강화, 요리, 채집을 하나씩 해 보고 보상을 받습니다", NamedTextColor.GRAY),
                line("이야기와 따로라서 언제 해도 됩니다", NamedTextColor.GRAY))), null);
        int col = 1;
        for (var q : plugin.questConfig().quests().values()) {
            if (!q.id().startsWith(LESSON) || col > 7) continue;
            var state = plugin.quests().state(p, q);
            var tip = new ArrayList<Component>();
            tip.add(line(q.name().replace("[안내] ", ""), state == Quests.State.LOCKED ? NamedTextColor.GRAY : NAME));
            for (var s : wrap(q.desc())) tip.add(line(s, NamedTextColor.GRAY));
            tip.add(Component.empty());
            tip.add(line("목표  ", LABEL).append(line(plugin.quests().target(q), NamedTextColor.WHITE)));
            if (state == Quests.State.ACTIVE) tip.add(line("진행  ", LABEL).append(line(plugin.quests().now(p, q) + " / " + q.amount(), NamedTextColor.YELLOW)));
            if (state != Quests.State.DONE) for (var r : plugin.quests().rewardLines(q)) tip.add(r.decoration(TextDecoration.ITALIC, false));
            var spot = plugin.atlas().spotFor(p, q);
            tip.add(switch (state) {
                case READY -> line("누르면 보상 받기", NamedTextColor.GREEN);
                case AVAILABLE -> line("누르면 시작", NamedTextColor.YELLOW);
                case ACTIVE -> line(spot == null ? "하는 중" : "하는 중 · 누르면 길 안내", NamedTextColor.AQUA);
                case DONE -> line("✔ 끝냄", NamedTextColor.GREEN);
                default -> line(plugin.quests().lockReason(p, q, plugin.quests().done(p)), NamedTextColor.RED);
            });
            var item = state == Quests.State.LOCKED || state == Quests.State.HIDDEN ? ChestUi.icon("gui/step_lock", tip) : state == Quests.State.DONE ? ChestUi.icon("gui/step_check", tip)
                    : ChestUi.label(ItemStack.of(switch (q.type()) {
                        case MINE -> Material.IRON_PICKAXE;
                        case ENHANCE -> Material.AMETHYST_SHARD;
                        case REFINE -> Material.GRINDSTONE;
                        case HERB -> Material.POPPY;
                        case COOK -> Material.SMOKER;
                        case HARVEST -> Material.WHEAT;
                        case PROMOTE -> Material.ANVIL;
                        default -> Material.PAPER;
                    }), tip);
            if (state == Quests.State.ACTIVE || state == Quests.State.READY) item.editMeta(m -> m.setEnchantmentGlintOverride(true));
            page.set(col++, 5, item, switch (state) {
                case READY, AVAILABLE -> pl -> {
                    plugin.quests().act(pl, q.id(), state);
                    page(pl, c);
                };
                case ACTIVE -> spot == null ? null : pl -> {
                    pl.closeInventory();
                    plugin.atlas().lead(pl, spot);
                };
                default -> null;
            });
        }
    }

    // ── 읽기 ──

    /** 지금까지 들은 말. only 가 0 이상이면 그 단계만 */
    private void read(Player p, Chapter c, int only) {
        var cfg = plugin.questConfig();
        int at = plugin.story().step(p) - cfg.steps().indexOf(c.steps().getFirst());
        var text = new ArrayList<Component>();
        if (only < 0) {
            text.add(line("제" + c.no() + "장  " + c.name(), NAME));
            for (var s : c.intro()) text.add(plugin.story().spoken(s));
        }
        for (int i = 0; i < c.steps().size() && i <= at; i++) {
            if (only >= 0 && i != only) continue;
            var q = cfg.quests().get(c.steps().get(i));
            if (!text.isEmpty()) text.add(Component.empty());
            text.add(line((i < at ? "✔ " : "▶ ") + (i + 1) + ". " + q.name(), i < at ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
            for (var s : q.talk()) text.add(plugin.story().spoken(s));
            if (i < at && q.type() == Type.MEET) for (var s : q.meet()) text.add(plugin.story().spoken(s.startsWith("*") ? s : cfg.people().get(q.target()).name() + ": " + s));
        }
        if (only < 0 && at >= c.steps().size()) {
            text.add(Component.empty());
            for (var s : c.outro()) text.add(plugin.story().spoken(s));
        }
        plugin.ui().show(p, Board.Art.STORY, List.of(Ui.text(text)), List.of(plugin.ui().button("◀ 모험 일지", NAME, 150, pl -> turn(pl, c))), 1, null);
    }
}
