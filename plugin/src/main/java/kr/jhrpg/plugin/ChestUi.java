package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import kr.jhrpg.core.CookTiming;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 도트 그림을 배경으로 깐 상자형 창. 제목 자리에 폰트 jhrpg:gui 의 그림 글자를 넣고 그 위에 아이템을 놓는다.
 * 글리프 코드와 좌표는 tools/gen_gui.py 와 반드시 같아야 한다.
 */
final class ChestUi implements Listener {
    static final int SHOP_TOP = 0xE000, SHOP_BODY = 0xE001, TAB = 0xE002, ALTAR = 0xE003;
    /** + 갈래(GearConfig.Goods) * 2 + (0 고름, 1 아님) */
    static final int SHOP_TAB = 0xE078;
    /** + WeaponType 순서. 제목, 문양, 색이 무기마다 다르다. */
    static final int SKILL_TOP = 0xE010, SKILL_BODY = 0xE018;
    static final int COOK_TOP = 0xE005, COOK_BODY = 0xE006;
    static final int BAZAAR_TOP = 0xE007, BAZAAR_BODY = 0xE008;
    static final int GIFT_TOP = 0xE00D, GIFT_BODY = 0xE00E;
    /** 모험가 창(Look). PARTY, TRADE 는 + 0 켜짐 1 꺼짐 */
    static final int PORTAL_TOP = 0xE068, PORTAL_BODY = 0xE069;
    static final int LOOK_TOP = 0xE00F, LOOK_BODY = 0xE004, LOOK_PARTY = 0xE02B, LOOK_GIFT = 0xE02D, LOOK_TRADE = 0xE067;
    /** 거래. OK 는 + (0 확인, 1 취소), READY 는 확인한 사람의 칸을 두르는 테 */
    static final int TRADE_TOP = 0xE02E, TRADE_BODY = 0xE02F, TRADE_OK = 0xE064, TRADE_READY = 0xE066;
    /** 제작. PICK 은 + (0 종류 줄, 1 등급 줄), SLOT 은 + (0 종류, 1 등급, 2 드는 것), PART 는 + (0 있음, 1 모자람), MAKE 는 + (0 켜짐, 1 꺼짐), TAB 은 + 묶음 * 2 + (0 고름, 1 아님), LABEL 은 줄 이름 */
    static final int CRAFT_TOP = 0xE009, CRAFT_BODY = 0xE00A;
    static final int CRAFT_PICK = 0xE020, CRAFT_READY = 0xE022, CRAFT_SLOT = 0xE023, CRAFT_PART = 0xE026, CRAFT_VIEW = 0xE028, CRAFT_MAKE = 0xE029, CRAFT_TAB = 0xE06A, CRAFT_LABEL = 0xE072;
    /**
     * 모험 일지. NODE 는 + 줄 * 3 + (0 끝냄, 1 지금, 2 아직), LINK 는 + 줄 * 2 + (0 아직, 1 지남), DOWN 은 + (0 아직, 1 지남),
     * ARROW 는 + (0 첫 줄 오른쪽, 1 둘째 줄 왼쪽, 2 아래), LEAD 는 + (0 켜짐, 1 꺼짐)
     */
    static final int BOOK_TOP = 0xE00B, BOOK_BODY = 0xE00C, BOOK_TAB = 0xE050, BOOK_NODE = 0xE051, BOOK_LINK = 0xE057, BOOK_DOWN = 0xE05B, BOOK_ARROW = 0xE05D, BOOK_LEAD = 0xE060, BOOK_READ = 0xE062;
    /** 대륙 지도. PIN_* + (지도 위 y / 2) */
    static final int MAP_TOP = 0xE040, MAP_BODY = 0xE041, MAP_LEFT = 0xE042, MAP_RIGHT = 0xE043;
    static final int PIN_YOU = 0xE100, PIN_PARTY = 0xE140, PIN_GOAL = 0xE180, PIN_W = 11;
    /** 요리 불 맞추기 막대. STRIP + n 은 폭 2^n 인 흰 띠 (글자 색으로 물들인다) */
    private static final int BAR = 0xE030, NEEDLE = 0xE031, STRIP = 0xE038, BAR_W = 164, BAR_PAD = 2, NEEDLE_W = 5;
    static final int TAB_W = 20, ALTAR_W = 26;
    private static final int SIDE = 14, BG_W = 176 + SIDE * 2, DIGIT_W = 6;
    /** 클라이언트가 상자 창 제목을 그리기 시작하는 x */
    private static final int TITLE_X = 8;
    private static final Key FONT = Key.key("jhrpg:gui");

    private final JhRpgPlugin plugin;

    ChestUi(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    /** 창 제목에 그림을 쌓는다. x 는 창 왼쪽 끝이 0 이고, 글리프 폭은 그림보다 1 크다. */
    static final class Art {
        private final TextComponent.Builder out = Component.text();
        private int cursor;

        /** 빈 그림. x 0 에서 시작한다. */
        private Art() {}

        /** 배경은 글리프 높이 제한 때문에 위(제목·문양)와 아래로 나뉘어 있다 */
        Art(int top, int body) {
            cursor = TITLE_X;
            put(-SIDE, top, BG_W).put(-SIDE, body, BG_W);
        }

        Art put(int x, int glyph, int width) {
            return draw(x, Character.toString(glyph), width + 1, NamedTextColor.WHITE);
        }

        /** 그 열의 칸을 두르는 테두리 */
        Art frame(int col, int glyph) { return put(6 + col * 18, glyph, TAB_W); }

        /** 숫자와 쉼표만 */
        Art number(int x, String digits, TextColor color) {
            return draw(x, digits, digits.length() * (DIGIT_W + 1), color);
        }

        private Component end(int x) { return out.append(Glyphs.space(x - cursor)).build(); }

        private Art draw(int x, String text, int advance, TextColor color) {
            out.append(Glyphs.space(x - cursor)).append(Component.text(text, color).font(FONT));
            cursor = x + advance;
            return this;
        }
    }

    /** 화면 가운데 부제목에 띄우는 막대: 바탕, 좋음·완벽 칸, 바늘. 폭이 늘 같아 흔들리지 않는다. */
    static Component cookBar(CookTiming t, double at) {
        int inner = BAR_W - BAR_PAD * 2;
        var bar = new Art().put(0, BAR, BAR_W);
        zone(bar, t.target() - t.good(), t.target() + t.good(), TextColor.color(0xE8A83C));
        zone(bar, t.target() - t.perfect(), t.target() + t.perfect(), TextColor.color(0x6CE05A));
        return bar.put(BAR_PAD + (int) Math.round(at * inner) - NEEDLE_W / 2, NEEDLE, NEEDLE_W).end(BAR_W)
                .shadowColor(ShadowColor.none());
    }

    private static void zone(Art bar, double from, double to, TextColor color) {
        int inner = BAR_W - BAR_PAD * 2;
        int x = BAR_PAD + Math.max(0, (int) Math.round(from * inner)), end = BAR_PAD + Math.min(inner, (int) Math.round(to * inner));
        while (x < end) {
            int bit = 31 - Integer.numberOfLeadingZeros(Math.min(32, end - x));
            bar.draw(x, Character.toString(STRIP + bit), (1 << bit) + 1, color);
            x += 1 << bit;
        }
    }

    interface Tap { void tap(Player p, boolean bag, int slot, boolean right); }

    /** 창 하나. 내용이 바뀌면 새로 만들어 다시 연다. */
    static final class Page implements InventoryHolder {
        private final Inventory inv;
        private final Map<Integer, Consumer<Player>> actions = new HashMap<>();
        private Tap tap;

        Page(int rows, Art art) {
            inv = Bukkit.createInventory(this, rows * 9, art.out.build());
        }

        /** @param action 눌렀을 때 할 일 (null 이면 보기만 하는 아이템) */
        Page set(int col, int row, ItemStack item, Consumer<Player> action) {
            int slot = row * 9 + col;
            inv.setItem(slot, item);
            if (action != null) actions.put(slot, action);
            return this;
        }

        /** 왼쪽 위 단추: 메뉴에서 연 창이면 메뉴로 돌아가고, 아니면 닫는다 */
        Page exit(int row, Player p, Menu menu) {
            return menu.inside(p) ? set(0, row, icon("gui/prev", List.of(Weapons.line("메뉴로 돌아가기", NamedTextColor.YELLOW), Weapons.line("Esc: 닫기", NamedTextColor.GRAY))), menu::open)
                    : set(0, row, blank(List.of(Weapons.line("닫기", NamedTextColor.RED))), Player::closeInventory);
        }

        /** 할 일이 정해지지 않은 칸과 자기 가방을 눌렀을 때 */
        Page tap(Tap tap) {
            this.tap = tap;
            return this;
        }

        void open(Player p) { p.openInventory(inv); }

        @Override
        public Inventory getInventory() { return inv; }
    }

    /** 리소스팩 그림을 입힌 표시용 아이템. 첫 줄이 이름, 나머지가 설명. */
    @SuppressWarnings("UnstableApiUsage")
    static ItemStack icon(String model, List<Component> text) {
        var item = ItemStack.of(Material.PAPER);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg:" + model));
        return label(item, text);
    }

    static ItemStack label(ItemStack item, List<Component> text) {
        item.editMeta(m -> {
            m.displayName(text.getFirst());
            m.lore(text.subList(1, text.size()));
        });
        return item;
    }

    /** 배경에 이미 그려진 단추 위에 놓는 투명한 아이템 */
    static ItemStack blank(List<Component> text) { return icon("gui/blank", text); }


    // 창 안의 아이템은 그림일 뿐이므로, 창이 열려 있는 동안에는 자기 가방까지 모든 이동을 막는다

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Page page)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() == null || (e.getClick() != ClickType.LEFT && e.getClick() != ClickType.RIGHT)) return;
        boolean bag = e.getClickedInventory() != page.inv, right = e.getClick() == ClickType.RIGHT;
        int slot = e.getSlot();
        var set = bag ? null : page.actions.get(slot);
        Consumer<Player> action = set != null || page.tap == null ? set : p -> page.tap.tap(p, bag, slot, right);
        if (action == null || !(e.getWhoClicked() instanceof Player p)) return;
        // 클릭 처리 중에는 창을 열고 닫을 수 없어 다음 틱에 한다. 그새 창이 바뀌었으면 무시한다.
        p.getScheduler().run(plugin, t -> {
            if (p.getOpenInventory().getTopInventory().getHolder(false) == page) action.accept(p);
        }, null);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Page) e.setCancelled(true);
    }
}
