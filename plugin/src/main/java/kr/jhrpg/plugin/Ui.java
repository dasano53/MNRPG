package kr.jhrpg.plugin;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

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
    private static final int TEXT_WIDTH = 300;

    private final JhRpgPlugin plugin;

    public Ui(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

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

    static Component lines(List<Component> lines) {
        return Component.join(JoinConfiguration.newlines(), lines);
    }

    // ── 창 ──

    /**
     * 창을 띄운다. 버튼이 없으면 알림 창(확인 버튼 하나).
     * @param back 닫기 버튼을 눌렀을 때 할 일 (null 이면 그냥 닫힘, 아니면 "뒤로" 버튼)
     */
    public void show(Player p, String title, List<? extends DialogBody> body, List<? extends DialogInput> inputs,
                     List<ActionButton> buttons, int columns, Consumer<Player> back) {
        var exit = back == null
                ? ActionButton.builder(Component.text("닫기")).width(120).build()
                : button(Component.text("◀ 뒤로"), List.of(), 120, back);
        var base = DialogBase.builder(Component.text(title))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(body)
                .inputs(inputs)
                .build();
        var type = buttons.isEmpty() ? DialogType.notice(exit)
                : DialogType.multiAction(buttons).columns(Math.max(1, columns)).exitAction(exit).build();
        p.showDialog(Dialog.create(f -> f.empty().base(base).type(type)));
    }

    public void show(Player p, String title, List<? extends DialogBody> body, List<ActionButton> buttons, int columns, Consumer<Player> back) {
        show(p, title, body, List.of(), buttons, columns, back);
    }

    /** 예/아니오 창 */
    public void confirm(Player p, String title, List<? extends DialogBody> body,
                        Component yes, Consumer<Player> onYes, Component no, Consumer<Player> onNo) {
        var base = DialogBase.builder(Component.text(title)).canCloseWithEscape(true).pause(false).body(body).build();
        var type = DialogType.confirmation(button(yes, List.of(), 120, onYes), button(no, List.of(), 120, onNo));
        p.showDialog(Dialog.create(f -> f.empty().base(base).type(type)));
    }
}
