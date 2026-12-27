package kr.jhrpg.plugin;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.time.Duration;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Dialog(1.21.6+) 창 도우미. 상자 GUI 대신 쓰는 서버 쪽 대화창.
 * 버튼을 누르면 서버에서 콜백이 돌고(플레이어 스케줄러에서), 창은 닫힌다 — 화면을 갱신하려면 콜백에서 다시 연다.
 */
@SuppressWarnings("UnstableApiUsage")
public final class Ui {
    /** 버튼 하나는 한 번만, 창을 띄워 두고 10분 안에만 누를 수 있다 (오래된 창의 버튼으로 두 번 사는 것 방지) */
    private static final ClickCallback.Options ONCE = ClickCallback.Options.builder()
            .uses(1).lifetime(Duration.ofMinutes(10)).build();
    private static final int TEXT_WIDTH = 380;

    private final JhRpgPlugin plugin;
    private final NamespacedKey largeArtKey;

    public Ui(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.largeArtKey = new NamespacedKey(plugin, "large_art");
    }

    /** 긴 창에도 문양을 넣을지 (GUI 배율이 낮은 사람용, 플레이어마다 저장) */
    boolean largeArt(Player p) { return p.getPersistentDataContainer().getOrDefault(largeArtKey, PersistentDataType.BOOLEAN, false); }

    void setLargeArt(Player p, boolean on) { p.getPersistentDataContainer().set(largeArtKey, PersistentDataType.BOOLEAN, on); }

    private int maxContent(Player p) { return largeArt(p) ? Board.LARGE : Board.SAFE; }

    // ── 버튼 ──

    public ActionButton button(Component label, List<Component> tooltip, int width, BiConsumer<Player, DialogResponseView> click) {
        var b = ActionButton.builder(label).width(width).action(DialogAction.customClick((view, audience) -> {
            if (audience instanceof Player p) p.getScheduler().run(plugin, t -> click.accept(p, view), null);
        }, ONCE));
        if (!tooltip.isEmpty()) b.tooltip(lines(tooltip));
        return b.build();
    }

    public ActionButton button(Component label, List<Component> tooltip, int width, Consumer<Player> click) {
        return button(label, tooltip, width, (p, view) -> click.accept(p));
    }

    public ActionButton button(String label, TextColor color, int width, Consumer<Player> click) {
        return button(Component.text(label, color), List.of(), width, click);
    }

    // ── 본문 ──

    public static DialogBody text(Component... lines) {
        return DialogBody.plainMessage(lines(List.of(lines)), TEXT_WIDTH);
    }

    public static DialogBody text(List<Component> lines) {
        return DialogBody.plainMessage(lines(lines), TEXT_WIDTH);
    }

    /** 아이템 그림(마우스를 올리면 설명) + 오른쪽 글 */
    public static DialogBody item(ItemStack item, List<Component> description) {
        var b = DialogBody.item(item).showTooltip(true).showDecorations(true);
        if (!description.isEmpty()) b.description(DialogBody.plainMessage(lines(description), 250));
        return b.build();
    }

    /** 진행도 막대. 조금이라도 진행했으면 한 칸은 채우고, 다 채우기 전에는 끝 칸을 비워 둔다. */
    static Component bar(int now, int max, int cells, TextColor filled, TextColor empty) {
        int n = now <= 0 ? 0 : now >= max ? cells : Math.clamp((long) now * cells / max, 1, cells - 1);
        return Component.empty()
                .append(Component.text("■".repeat(n), filled))
                .append(Component.text("■".repeat(cells - n), empty));
    }

    /** 글자 크기로 그려지는 아이템 그림. item 은 마크 아이템 그림 이름. */
    /** 블록 그림 (꽃처럼 아이템 그림이 따로 없는 것) */
    static Component blockSprite(String block) {
        return Component.object(ObjectContents.sprite(Key.key("blocks"), Key.key("block/" + block))).color(NamedTextColor.WHITE);
    }

    static Component sprite(String item) {
        return Component.object(ObjectContents.sprite(Key.key("items"), Key.key("item/" + item))).color(NamedTextColor.WHITE);
    }

    static Component lines(List<Component> lines) {
        return Component.join(JoinConfiguration.newlines(), lines);
    }

    // ── 창 ──

    /**
     * 창을 띄운다. 버튼이 없으면 알림 창(확인 버튼 하나).
     * @param medal 문양의 메달 안에 놓을 아이템 (없으면 null)
     * @param back 닫기 버튼을 눌렀을 때 할 일 (null 이면 그냥 닫히고, 메뉴에서 연 창이면 메뉴로 돌아간다)
     */
    void show(Player p, Board.Art art, ItemStack medal, List<? extends DialogBody> body, List<? extends DialogInput> inputs,
              List<ActionButton> buttons, int columns, Consumer<Player> back) {
        var frame = Board.frame(art, medal, body, inputs, buttons.size(), columns, maxContent(p));
        var exit = back == null && plugin.menu().inside(p) ? button(Component.text("◀ 메뉴"), List.of(), 120, plugin.menu()::open)
                : back == null ? ActionButton.builder(Component.text("닫기")).width(120).build()
                : button(Component.text("◀ 뒤로"), List.of(), 120, back);
        var base = DialogBase.builder(frame.title())
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(frame.body())
                .inputs(inputs)
                .build();
        var type = buttons.isEmpty() ? DialogType.notice(exit)
                : DialogType.multiAction(buttons).columns(Math.max(1, columns)).exitAction(exit).build();
        p.showDialog(Dialog.create(f -> f.empty().base(base).type(type)));
    }

    void show(Player p, Board.Art art, List<? extends DialogBody> body, List<ActionButton> buttons, int columns, Consumer<Player> back) {
        show(p, art, null, body, List.of(), buttons, columns, back);
    }

    /** 예/아니오 창. DialogType.confirmation 은 버튼을 화면 맨 아래에 두어 창 그림 밖으로 나가므로 쓰지 않는다. */
    void confirm(Player p, Board.Art art, List<? extends DialogBody> body,
                 Component yes, Consumer<Player> onYes, Component no, Consumer<Player> onNo) {
        var frame = Board.frame(art, null, body, List.of(), 2, 2, maxContent(p));
        var base = DialogBase.builder(frame.title()).canCloseWithEscape(true).pause(false).body(frame.body()).build();
        var type = DialogType.multiAction(List.of(button(yes, List.of(), 120, onYes), button(no, List.of(), 120, onNo))).columns(2).build();
        p.showDialog(Dialog.create(f -> f.empty().base(base).type(type)));
    }
}
