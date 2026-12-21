package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import kr.jhrpg.core.Enhancement;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;
import static kr.jhrpg.plugin.Weapons.line;

/**
 * 강화기 (3줄 상자). 장비와 보호권을 칸에 넣고 노드를 눌러 강화한다.
 * [10] 장비 칸  [12] 보호권 칸  [14][15][16] 노드  [22] 정보
 * 내 인벤토리의 장비/보호권을 클릭하면 칸으로 들어가고, 칸을 클릭하면 돌려받는다. 창을 닫으면 모두 돌려준다.
 * 아이템은 Session 필드가 원본이며, 화면 칸에는 그것을 보여 줄 뿐이다 (복제 방지: 모든 클릭은 취소하고 직접 옮긴다).
 */
public final class EnhanceGui implements Listener {
    private static final int EQUIP_SLOT = 10, SCROLL_SLOT = 12, INFO_SLOT = 22;
    private static final int[] NODE_SLOTS = {14, 15, 16};
    private static final Material[] NODE_ICONS = {Material.RED_DYE, Material.YELLOW_DYE, Material.LIGHT_BLUE_DYE};

    private final JhRpgPlugin plugin;
    private final NamespacedKey scrollKey;
    private final Set<Session> open = new HashSet<>();

    public EnhanceGui(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.scrollKey = new NamespacedKey(plugin, "protect_scroll");
    }

    static final class Session implements InventoryHolder {
        final Player player;
        ItemStack equip;
        ItemStack scroll;
        Inventory inventory;

        Session(Player player) {
            this.player = player;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    public void open(Player p) {
        var s = new Session(p);
        s.inventory = plugin.getServer().createInventory(s, 27, Component.text("강화기"));
        // 손에 RPG 무기를 들고 열면 바로 장비 칸에 넣어 준다
        var hand = p.getInventory().getItemInMainHand();
        if (enhanceable(hand)) {
            s.equip = hand;
            p.getInventory().setItemInMainHand(null);
        }
        open.add(s);
        render(s);
        p.openInventory(s.inventory);
    }

    /** 플러그인 종료 시 열린 창의 아이템을 모두 돌려준다 */
    public void closeAll() {
        for (var s : new ArrayList<>(open)) s.player.closeInventory();
    }

    // ── 보호권 ──

    @SuppressWarnings("UnstableApiUsage")
    public ItemStack protectScroll(int amount) {
        var item = ItemStack.of(Material.PAPER, amount);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg:protect_scroll"));
        item.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        item.editPersistentDataContainer(pdc -> pdc.set(scrollKey, PersistentDataType.BOOLEAN, true));
        item.editMeta(meta -> {
            meta.displayName(line("장비 보호권", NamedTextColor.AQUA));
            meta.lore(Weapons.lines(NamedTextColor.GRAY, "강화기의 보호권 칸에 넣어 두면", "파괴 위험이 있는 강화에서 1장 쓰고", "장비 파괴를 막는다."));
        });
        return item;
    }

    private boolean enhanceable(ItemStack item) {
        return plugin.weapons().of(item) != null || plugin.gear().of(item) != null;
    }

    /** 무기는 무기 노드, 방어구·장신구는 장비 노드 */
    private java.util.List<kr.jhrpg.plugin.RpgConfig.NodeDef> effects(ItemStack item) {
        var cfg = plugin.config();
        return item != null && plugin.gear().of(item) != null ? cfg.gearNodeEffects() : cfg.nodeEffects();
    }

    private boolean isScroll(ItemStack item) {
        return item != null && !item.isEmpty() && item.getPersistentDataContainer().has(scrollKey);
    }

    // ── 이벤트 ──

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Session s)) return;
        e.setCancelled(true); // 아이템 이동은 전부 직접 처리한다
        var p = s.player;
        var clicked = e.getClickedInventory();
        if (clicked == null) return;

        if (clicked == p.getInventory()) { // 내 인벤토리 → 칸에 넣기
            var item = e.getCurrentItem();
            if (item == null || item.isEmpty()) return;
            if (enhanceable(item) && s.equip == null) {
                s.equip = item;
                clicked.setItem(e.getSlot(), null);
            } else if (isScroll(item) && (s.scroll == null || s.scroll.isSimilar(item))) {
                if (s.scroll == null) s.scroll = item;
                else s.scroll.setAmount(s.scroll.getAmount() + item.getAmount());
                clicked.setItem(e.getSlot(), null);
            } else {
                return;
            }
            sound(p, Sound.UI_BUTTON_CLICK, 1.4f);
            render(s);
            return;
        }

        int slot = e.getRawSlot();
        if (slot == EQUIP_SLOT && s.equip != null) {
            give(p, s.equip);
            s.equip = null;
        } else if (slot == SCROLL_SLOT && s.scroll != null) {
            give(p, s.scroll);
            s.scroll = null;
        } else {
            for (int i = 0; i < NODE_SLOTS.length && i < plugin.config().enhancement().nodes(); i++) {
                if (slot == NODE_SLOTS[i]) attempt(s, i);
            }
        }
        render(s);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Session) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder(false) instanceof Session s) || !open.remove(s)) return;
        if (s.equip != null) give(s.player, s.equip);
        if (s.scroll != null) give(s.player, s.scroll);
        s.equip = s.scroll = null;
    }

    private static void give(Player p, ItemStack item) {
        for (var left : p.getInventory().addItem(item).values()) p.getWorld().dropItem(p.getLocation(), left);
    }

    private void attempt(Session s, int node) {
        var p = s.player;
        var cfg = plugin.config();
        var rules = cfg.enhancement();
        if (s.equip == null) {
            p.sendMessage(cfg.message("enhance-no-weapon"));
            sound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f);
            return;
        }
        var enh = plugin.weapons().enhancement(s.equip);
        int level = enh.node(node);
        if (enh.attemptsLeft() <= 0 || level >= rules.maxLevel()) {
            sound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f);
            return;
        }
        long cost = cfg.enhanceCost(level);
        int stones = cfg.stoneCost(level);
        var profile = plugin.profiles().get(p);
        if (profile == null || profile.gold() < cost) {
            p.sendMessage(cfg.message("enhance-no-gold", ph("cost", cost)));
            sound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f);
            return;
        }
        if (!plugin.jobs().takeStones(p, stones)) {
            p.sendMessage(cfg.message("enhance-no-stone", ph("count", stones)));
            sound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f);
            return;
        }
        boolean useScroll = level >= rules.destroyFrom() && s.scroll != null;
        if (useScroll) {
            s.scroll.setAmount(s.scroll.getAmount() - 1);
            if (s.scroll.getAmount() <= 0) s.scroll = null;
        }
        profile.spendGold(cost);

        var result = enh.attempt(node, useScroll, rules, ThreadLocalRandom.current());
        var nodeName = effects(s.equip).get(node).name();
        switch (result) {
            case SUCCESS -> {
                plugin.weapons().setEnhancement(s.equip, enh);
                p.sendMessage(cfg.message("enhance-success", ph("node", nodeName), ph("level", enh.node(node))));
                sound(p, Sound.BLOCK_ANVIL_USE, 1.3f);
                sound(p, Sound.ENTITY_PLAYER_LEVELUP, 1.6f);
                plugin.sprites().play(p.getLocation().add(0, p.getHeight() + 0.8, 0), "item-upgrade", 1.4, 1, null);
            }
            case FAIL -> {
                plugin.weapons().setEnhancement(s.equip, enh);
                p.sendMessage(cfg.message("enhance-fail", ph("node", nodeName), ph("level", enh.node(node))));
                if (useScroll) p.sendMessage(cfg.message("enhance-protected"));
                sound(p, Sound.BLOCK_ANVIL_LAND, 0.7f);
            }
            case DESTROYED -> {
                s.equip = null;
                p.sendMessage(cfg.message("enhance-destroyed"));
                sound(p, Sound.ENTITY_ITEM_BREAK, 0.6f);
            }
            default -> { }
        }
    }

    private static void sound(Player p, Sound sound, float pitch) {
        p.playSound(p.getLocation(), sound, 0.8f, pitch);
    }

    // ── 그리기 ──

    private void render(Session s) {
        var cfg = plugin.config();
        var rules = cfg.enhancement();
        var inv = s.inventory;
        var filler = pane(Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, filler);

        var profile = plugin.profiles().get(s.player);
        long gold = profile == null ? 0 : profile.gold();
        int owned = plugin.jobs().countStones(s.player);

        inv.setItem(EQUIP_SLOT, s.equip != null ? s.equip
                : placeholder(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "장비 칸", "내 인벤토리의 장비를 클릭해 넣기"));
        inv.setItem(SCROLL_SLOT, s.scroll != null ? s.scroll
                : placeholder(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "보호권 칸",
                "장비 보호권을 넣어 두면", "+" + rules.destroyFrom() + " 이상 강화에서 1장 쓰고 파괴를 막는다"));

        Enhancement enh = s.equip == null ? null : plugin.weapons().enhancement(s.equip);
        for (int i = 0; i < Math.min(NODE_SLOTS.length, rules.nodes()); i++) {
            var def = effects(s.equip).get(i);
            int level = enh == null ? 0 : enh.node(i);
            var lore = new ArrayList<Component>();
            if (enh == null) {
                lore.add(line("장비를 넣으면 강화할 수 있다", NamedTextColor.GRAY));
            } else {
                lore.add(line(Weapons.stars(level, rules.maxLevel()), NamedTextColor.YELLOW));
                lore.add(line("현재 " + Weapons.effectText(def.effect(), def.perLevel() * level), NamedTextColor.WHITE));
                if (level >= rules.maxLevel()) {
                    lore.add(line("최대 단계입니다.", NamedTextColor.GOLD));
                } else {
                    lore.add(line("다음 " + Weapons.effectText(def.effect(), def.perLevel() * (level + 1)), NamedTextColor.GRAY));
                    lore.add(Component.empty());
                    lore.add(line(String.format("성공 확률 %.0f%%", rules.successAt(level) * 100), NamedTextColor.GREEN));
                    if (level >= rules.destroyFrom()) {
                        boolean safe = s.scroll != null;
                        lore.add(line(safe ? "보호권 1장 사용 (파괴 방지)"
                                        : String.format("실패 시 파괴 확률 %.0f%% — 보호권 없음!", rules.destroyChance() * 100),
                                safe ? NamedTextColor.AQUA : NamedTextColor.RED));
                    }
                    long cost = cfg.enhanceCost(level);
                    lore.add(line("비용 " + cost + "G", gold >= cost ? NamedTextColor.GOLD : NamedTextColor.RED));
                    int stones = cfg.stoneCost(level);
                    if (stones > 0) lore.add(line("강화석 " + stones + "개 (보유 " + owned + ")",
                            owned >= stones ? NamedTextColor.LIGHT_PURPLE : NamedTextColor.RED));
                    lore.add(Component.empty());
                    lore.add(line(enh.attemptsLeft() > 0 ? "▶ 클릭하여 강화" : "남은 강화 기회가 없습니다.",
                            enh.attemptsLeft() > 0 ? NamedTextColor.YELLOW : NamedTextColor.RED));
                }
            }
            var icon = ItemStack.of(NODE_ICONS[i % NODE_ICONS.length]);
            int lv = level;
            icon.editMeta(meta -> {
                meta.displayName(line(def.name() + " +" + lv, NamedTextColor.GOLD));
                meta.lore(lore);
            });
            inv.setItem(NODE_SLOTS[i], icon);
        }

        var info = ItemStack.of(Material.GOLD_INGOT);
        info.editMeta(meta -> {
            meta.displayName(line("보유 " + gold + "G", NamedTextColor.GOLD));
            meta.lore(Weapons.lines(NamedTextColor.GRAY,
                    enh == null ? "장비를 넣어 주세요" : "남은 강화 기회 " + enh.attemptsLeft() + "/" + rules.attempts(),
                    "보유 강화석 " + owned + "개 (채광·낚시, /직업)",
                    "성공: 노드 +1  실패: 기회와 재료만 소모",
                    "노드마다 최대 +" + rules.maxLevel() + ", +" + rules.destroyFrom() + " 부터 실패 시 파괴 위험"));
        });
        inv.setItem(INFO_SLOT, info);
    }

    private static ItemStack placeholder(Material m, String name, String... lore) {
        var item = ItemStack.of(m);
        item.editMeta(meta -> {
            meta.displayName(line(name, NamedTextColor.WHITE));
            meta.lore(Weapons.lines(NamedTextColor.GRAY, lore));
        });
        return item;
    }

    @SuppressWarnings("UnstableApiUsage")
    private static ItemStack pane(Material m) {
        var item = ItemStack.of(m);
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay().hideTooltip(true).build());
        return item;
    }
}
