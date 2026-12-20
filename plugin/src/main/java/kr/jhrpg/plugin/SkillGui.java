package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import kr.jhrpg.core.SkillBook;
import kr.jhrpg.core.WeaponType;
import kr.jhrpg.plugin.RpgConfig.SkillDef;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 권능 장착 창 (6줄).
 * 1줄: 무기 계열 탭  /  2줄: 장착 칸 4개 (F, ⇧F, Q, ⇧Q)  /  4~5줄: 그 무기의 권능 목록
 * 권능 클릭 → 빈 칸에 장착 (칸이 다 찼으면 선택 상태가 되고, 장착 칸을 누르면 그 칸에 넣는다)
 * 장착 칸 클릭(선택 없음) → 해제
 */
public final class SkillGui implements Listener {
    private static final int TAB_START = 1;
    private static final int[] LOADOUT_SLOTS = {19, 21, 23, 25};
    private static final int LIST_START = 36;

    private final JhRpgPlugin plugin;

    public SkillGui(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    static final class Session implements InventoryHolder {
        WeaponType weapon;
        String selected;
        Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    public void open(Player p) {
        var s = new Session();
        var held = plugin.weapons().held(p);
        s.weapon = held != null ? held : WeaponType.SWORD;
        s.inventory = plugin.getServer().createInventory(s, 54, Component.text("권능"));
        render(p, s);
        p.openInventory(s.inventory);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Session s)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != s.inventory) return;
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        var book = profile.skills();
        int slot = e.getRawSlot();

        int tab = slot - TAB_START;
        if (tab >= 0 && tab < WeaponType.values().length && slot < 9) {
            s.weapon = WeaponType.values()[tab];
            s.selected = null;
            click(p);
        }
        for (int i = 0; i < LOADOUT_SLOTS.length; i++) {
            if (slot != LOADOUT_SLOTS[i]) continue;
            if (s.selected != null) {
                book.equip(s.weapon, i, s.selected);
                s.selected = null;
            } else {
                book.unequip(s.weapon, i);
            }
            click(p);
        }
        var list = plugin.config().skills().get(s.weapon);
        int idx = slot - LIST_START;
        if (idx >= 0 && idx < list.size()) {
            var def = list.get(idx);
            if (!book.knows(def.id())) {
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.5f);
            } else {
                int empty = book.firstEmpty(s.weapon);
                boolean already = java.util.Arrays.asList(book.loadout(s.weapon)).contains(def.id());
                if (!already && empty >= 0) {
                    book.equip(s.weapon, empty, def.id());
                    s.selected = null;
                } else {
                    s.selected = def.id().equals(s.selected) ? null : def.id();
                }
                click(p);
            }
        }
        render(p, s);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Session) e.setCancelled(true);
    }

    private static void click(Player p) {
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.4f);
    }

    private void render(Player p, Session s) {
        var inv = s.inventory;
        var book = plugin.profiles().get(p).skills();
        var filler = pane(Material.BLACK_STAINED_GLASS_PANE);
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, filler);

        // 무기 탭
        var types = WeaponType.values();
        for (int i = 0; i < types.length; i++) {
            var type = types[i];
            var tab = plugin.weapons().icon(type);
            boolean on = type == s.weapon;
            tab.editMeta(meta -> {
                meta.displayName(line(type.displayName, on ? NamedTextColor.GOLD : NamedTextColor.GRAY));
                meta.lore(java.util.List.of(line(on ? "보는 중" : "클릭하여 보기", NamedTextColor.DARK_GRAY)));
            });
            if (on) tab.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
            inv.setItem(TAB_START + i, tab);
        }

        // 장착 칸
        var loadout = book.loadout(s.weapon);
        for (int i = 0; i < SkillBook.SLOTS; i++) {
            var def = loadout[i] == null ? null : plugin.config().skillById().get(loadout[i]);
            ItemStack icon;
            var lore = new ArrayList<Component>();
            if (def == null) {
                icon = ItemStack.of(Material.LIGHT_GRAY_STAINED_GLASS_PANE);
                icon.editMeta(meta -> meta.displayName(line("[" + Skills.KEY_LABELS[0] + "] 빈 칸", NamedTextColor.GRAY)));
            } else {
                icon = cardIcon(def);
                lore.addAll(describe(def));
                lore.add(Component.empty());
                lore.add(line(s.selected == null ? "클릭하여 해제" : "클릭하여 이 칸에 넣기", NamedTextColor.YELLOW));
            }
            int slotNo = i;
            icon.editMeta(meta -> {
                meta.displayName(line("[" + Skills.KEY_LABELS[slotNo] + "] " + (def == null ? "빈 칸" : def.name()),
                        def == null ? NamedTextColor.GRAY : def.grade().color));
                if (def == null) lore.add(line(s.selected == null ? "아래 권능을 눌러 장착" : "클릭하여 이 칸에 넣기", NamedTextColor.YELLOW));
                meta.lore(lore);
            });
            inv.setItem(LOADOUT_SLOTS[i], icon);
        }
        var keys = ItemStack.of(Material.BOOK);
        keys.editMeta(meta -> {
            meta.displayName(line("사용법", NamedTextColor.GOLD));
            meta.lore(Weapons.lines(NamedTextColor.GRAY,
                    "권능은 해당 계열 무기를 주 손에 들었을 때만 쓸 수 있다.",
                    "F / Shift+F / Q / Shift+Q 로 1~4번 칸 사용",
                    "검과 방패 외의 무기는 보조 손을 비워야 한다.",
                    "희귀 이상 권능은 스킬 카드로 배운다."));
        });
        inv.setItem(31, keys);

        // 권능 목록
        var list = plugin.config().skills().get(s.weapon);
        for (int i = 0; i < list.size() && LIST_START + i < inv.getSize(); i++) {
            var def = list.get(i);
            boolean known = book.knows(def.id());
            var icon = known ? cardIcon(def) : ItemStack.of(Material.GRAY_DYE);
            var lore = new ArrayList<>(describe(def));
            lore.add(Component.empty());
            if (!known) lore.add(line("미습득 — 스킬 카드가 필요하다", NamedTextColor.RED));
            else if (def.id().equals(s.selected)) lore.add(line("선택됨 — 넣을 장착 칸을 누르세요", NamedTextColor.GREEN));
            else lore.add(line("클릭하여 장착", NamedTextColor.YELLOW));
            icon.editMeta(meta -> {
                meta.displayName(line("[" + def.grade().displayName + "] " + def.name(), known ? def.grade().color : NamedTextColor.DARK_GRAY));
                meta.lore(lore);
            });
            if (def.id().equals(s.selected)) icon.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
            inv.setItem(LIST_START + i, icon);
        }
    }

    private static java.util.List<Component> describe(SkillDef def) {
        var lines = new ArrayList<Component>();
        lines.add(line(def.desc(), NamedTextColor.WHITE));
        lines.add(line(String.format("재사용 %.0f초 · 마나 %.0f · 계수 %.1f", def.cooldownSec(), def.mana(), def.power()), NamedTextColor.DARK_AQUA));
        if (def.invulnSec() > 0) lines.add(line(String.format("무적 %.1f초", def.invulnSec()), NamedTextColor.AQUA));
        return lines;
    }

    @SuppressWarnings("UnstableApiUsage")
    static ItemStack cardIcon(SkillDef def) {
        var item = ItemStack.of(Material.PAPER);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg:skill_card/" + def.grade().name().toLowerCase()));
        return item;
    }

    @SuppressWarnings("UnstableApiUsage")
    private static ItemStack pane(Material m) {
        var item = ItemStack.of(m);
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay().hideTooltip(true).build());
        return item;
    }
}
