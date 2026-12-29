package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.body.ItemDialogBody;
import io.papermc.paper.registry.data.dialog.body.PlainMessageDialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 다이얼로그 뒤에 깔리는 영역별 창 그림. 창 제목 자리에 폰트 jhrpg:board 의 그림 글자를 넣는다.
 * 글리프 코드와 크기, Theme·Art 의 순서는 tools/gen_board.py 와 반드시 같아야 한다.
 */
@SuppressWarnings("UnstableApiUsage")
final class Board {
    enum Theme { QUEST, FORGE, SHOP, PARTY, SKILL, JEWEL, CODEX, JOB, DUNGEON, WIN, FAIL, LAND }

    /** 제목 글씨와 문양은 그림에 들어 있다 */
    enum Art {
        QUEST_BOARD(Theme.QUEST), QUEST_LOCKED(Theme.QUEST), QUEST_DONE(Theme.QUEST), QUEST_KILL(Theme.QUEST),
        QUEST_LEVEL(Theme.QUEST), QUEST_DUNGEON(Theme.QUEST), QUEST_ABANDON(Theme.QUEST),
        FORGE(Theme.FORGE), FORGE_ITEM(Theme.FORGE), SHOP(Theme.SHOP), SHOP_ITEM(Theme.SHOP),
        PARTY(Theme.PARTY), PARTY_INVITE(Theme.PARTY), PARTY_LEAVE(Theme.PARTY),
        SKILL_SWORD(Theme.SKILL), SKILL_DAGGER(Theme.SKILL), SKILL_SPEAR(Theme.SKILL),
        SKILL_AXE(Theme.SKILL), SKILL_BOW(Theme.SKILL), SKILL_STAFF(Theme.SKILL),
        ACCESSORY(Theme.JEWEL), RING(Theme.JEWEL), NECKLACE(Theme.JEWEL), EARRING(Theme.JEWEL),
        CODEX(Theme.CODEX), JOBS(Theme.JOB), DUNGEONS(Theme.DUNGEON),
        SKILL_GREATSWORD(Theme.SKILL),
        FORGE_SUCCESS(Theme.WIN), FORGE_FAIL(Theme.FAIL), FORGE_BREAK(Theme.FAIL),
        ABILITIES(Theme.SKILL),
        LAND(Theme.LAND), LAND_BUY(Theme.LAND), LAND_INVITE(Theme.LAND),
        JOB_MINER(Theme.JOB), JOB_FARMER(Theme.LAND), JOB_BUTCHER(Theme.CODEX), JOB_FISHER(Theme.PARTY),
        JOB_SMITH(Theme.FORGE), JOB_CHEF(Theme.WIN), HARVEST(Theme.SHOP),
        BAZAAR(Theme.PARTY), RANKING(Theme.WIN), TITLES(Theme.WIN),
        STORY(Theme.QUEST), GIFT(Theme.WIN), PARTY_FIND(Theme.PARTY), RECORDS(Theme.DUNGEON), MOUNTS(Theme.LAND), BIG_FISH(Theme.PARTY), LOOKS(Theme.WIN), BACKS(Theme.WIN), HEADS(Theme.WIN), OWN_FOOD(Theme.WIN);

        final Theme theme;

        Art(Theme theme) { this.theme = theme; }
    }

    record Frame(Component title, List<DialogBody> body) {}

    private static final Key FONT = Key.key("jhrpg:board");
    private static final int TOP = 0xE000, SLIM = 0xE080, PIECES = 0xE100;
    private static final int BACK_1 = 0xF801, BACK_BOARD = 0xF802, START = 0xF803, END = 0xF804;
    private static final int GRID_Y = 67, MID_H = 11, MAX_MID = 40;

    /** 26.3 다이얼로그 배치: 본문 시작 y, 본문 요소 사이 간격 */
    private static final int BODY_Y = 63, TOP_END = 144, SPACING = 10, PADDING = 2;
    /** 문양 자리 높이. 이 다음 본문이 TOP_END 에서 시작한다. */
    private static final int ART_LINES = 7, ART_H = textHeight(ART_LINES);
    /**
     * 내용이 이보다 길면 문양을 뺀다. 스크롤되는 창에서는 글이 고정된 문양 위로 지나가 겹쳐 보인다.
     * SAFE: 1080p 최대화 창의 GUI 배율 4 (화면 높이 약 250) 에서 스크롤 없이 들어가는 높이.
     * LARGE: 배율 3 의 전체 화면. 플레이어가 메뉴에서 "큰 문양"을 켰을 때만 쓴다 (서버는 배율을 알 수 없다).
     */
    static final int SAFE = 184, LARGE = 294;

    private Board() {}

    /**
     * 창 내용에 맞는 크기의 그림 제목과, 문양 자리를 앞에 넣은 본문을 만든다.
     * @param medal 메달 안에 놓을 아이템 (메달이 빈 Art 에서만, 없으면 null)
     * @param maxContent 문양을 넣을 수 있는 가장 긴 내용 (SAFE 또는 LARGE)
     */
    static Frame frame(Art art, ItemStack medal, List<? extends DialogBody> body, List<? extends DialogInput> inputs, int buttons, int columns, int maxContent) {
        int content = -SPACING;
        for (var b : body) content += SPACING + height(b);
        for (var i : inputs) content += SPACING + (i instanceof TextDialogInput ? 33 : 17);
        if (buttons > 0) {
            int rows = Math.ceilDiv(buttons, columns);
            content += SPACING + rows * 20 + (rows - 1) * 2;
        }
        boolean full = content + ART_H + SPACING <= maxContent;
        var out = new ArrayList<DialogBody>();
        if (full && medal != null) {
            // 한 줄(17) + 간격 10 + 아이템 칸 44 = ART_H. 아이템 그림이 메달 가운데에 온다.
            out.add(Ui.text(Component.text(" ")));
            out.add(DialogBody.item(medal).showTooltip(true).showDecorations(true).width(16).height(ART_H - SPACING - textHeight(1)).build());
        } else if (full) {
            out.add(Ui.text(Collections.nCopies(ART_LINES, Component.text(" "))));
        } else if (medal != null) {
            out.add(Ui.item(medal, List.of()));
        }
        content += full ? ART_H + SPACING : medal != null ? 16 + SPACING : 0;
        out.addAll(body);
        return new Frame(title(art, full, content), out);
    }

    private static Component title(Art art, boolean full, int content) {
        int first = full ? (TOP_END - GRID_Y) / MID_H : 0;
        int end = Math.clamp(Math.ceilDiv(BODY_Y + content + PADDING - GRID_Y, MID_H), first, MAX_MID - 1);
        var sb = new StringBuilder().appendCodePoint(START);
        int top = (full ? TOP : SLIM) + art.ordinal() * 2;
        int pieces = PIECES + art.theme.ordinal() * MAX_MID * 4;
        piece(sb, top, top + 1);
        for (int k = first; k < end; k++) piece(sb, pieces + k, pieces + MAX_MID + k);
        piece(sb, pieces + MAX_MID * 2 + end, pieces + MAX_MID * 3 + end);
        sb.appendCodePoint(END);
        return Component.text(sb.toString(), NamedTextColor.WHITE).font(FONT).shadowColor(ShadowColor.none());
    }

    /** 왼쪽·오른쪽 반쪽을 붙여 그리고 처음 자리로 돌아온다 (글리프 폭은 그림보다 1 크다) */
    private static void piece(StringBuilder sb, int left, int right) {
        sb.appendCodePoint(left).appendCodePoint(BACK_1).appendCodePoint(right).appendCodePoint(BACK_1).appendCodePoint(BACK_BOARD);
    }

    // ── 높이 계산 (클라이언트가 글을 줄바꿈하는 방식을 어림한다) ──

    private static int textHeight(int lines) { return lines * 9 + 8; }

    static int height(DialogBody body) {
        if (body instanceof PlainMessageDialogBody text) return textHeight(lineCount(text));
        var item = (ItemDialogBody) body;
        return item.description() == null ? item.height() : Math.max(item.height(), textHeight(lineCount(item.description())));
    }

    private static int lineCount(PlainMessageDialogBody text) {
        int lines = 0, max = text.width() - 8;
        for (var line : PlainTextComponentSerializer.plainText().serialize(text.contents()).split("\n", -1)) {
            lines++;
            int x = 0;
            for (var word : line.split("(?<= )")) {
                int w = width(word.stripTrailing());
                if (x > 0 && x + w > max) {
                    lines++;
                    x = 0;
                }
                x += width(word);
            }
        }
        return lines;
    }

    static int width(String s) {
        return s.codePoints().map(c -> c == ' ' ? 4 : c >= 0x1100 ? 8 : 6).sum();
    }
}