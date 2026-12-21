package kr.jhrpg.plugin;

import com.destroystokyo.paper.event.player.PlayerArmorChangeEvent;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemAttributeModifiers;
import kr.jhrpg.plugin.GearConfig.GearDef;
import kr.jhrpg.plugin.GearConfig.Slot;
import kr.jhrpg.plugin.GearConfig.Stats;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Map;

/**
 * 방어구·장신구.
 * - 아이템 PDC jhrpg:gear = 장비 id. 능력치는 늘 gear.yml 에서 읽는다(설정을 바꾸면 이미 가진 장비에도 반영).
 * - 방어구는 바닐라처럼 입고, 장신구는 /장신구 창에 끼운다. 끼운 장신구는 플레이어 PDC(jhrpg:accessories)에 id 로 저장.
 * - 능력치 합계는 필요할 때마다 계산한다 (갑옷 4칸 + 장신구 3칸이라 싸다).
 */
public final class Gear implements Listener, org.bukkit.command.CommandExecutor {
    private static final Map<Slot, Integer> GUI_SLOTS = Map.of(Slot.RING, 11, Slot.NECKLACE, 13, Slot.EARRING, 15);

    private final JhRpgPlugin plugin;
    private final NamespacedKey gearKey, accKey;

    public Gear(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.gearKey = new NamespacedKey(plugin, "gear");
        this.accKey = new NamespacedKey(plugin, "accessories");
    }

    private GearConfig cfg() { return plugin.gearConfig(); }

    // ── 아이템 ──

    @SuppressWarnings("UnstableApiUsage")
    public ItemStack create(GearDef def) {
        var item = ItemStack.of(def.material());
        item.editPersistentDataContainer(pdc -> pdc.set(gearKey, PersistentDataType.STRING, def.id()));
        // 바닐라 방어력/방어 강도는 없애고 우리 능력치만 쓴다
        item.setData(DataComponentTypes.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.itemAttributes().build());
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, io.papermc.paper.datacomponent.item.TooltipDisplay.tooltipDisplay()
                .addHiddenComponents(DataComponentTypes.UNBREAKABLE, DataComponentTypes.ATTRIBUTE_MODIFIERS).build());
        item.editMeta(meta -> {
            meta.setUnbreakable(true);
            meta.displayName(Weapons.line(def.name(), NamedTextColor.GOLD));
            var lore = new ArrayList<Component>();
            lore.add(Weapons.line(def.slot().displayName + (def.slot().accessory() ? " · 장신구 (/장신구)" : " · 방어구"), NamedTextColor.GRAY));
            lore.addAll(statLines(def.stats()));
            meta.lore(lore);
        });
        return item;
    }

    static java.util.List<Component> statLines(Stats s) {
        var out = new ArrayList<Component>();
        if (s.hp() != 0) out.add(Weapons.line(String.format("최대 체력 +%.0f", s.hp()), NamedTextColor.RED));
        if (s.defense() != 0) out.add(Weapons.line(String.format("받는 피해 -%.0f%%", s.defense() * 100), NamedTextColor.AQUA));
        if (s.attack() != 0) out.add(Weapons.line(String.format("공격력 +%.0f%%", s.attack() * 100), NamedTextColor.YELLOW));
        if (s.crit() != 0) out.add(Weapons.line(String.format("치명타 확률 +%.0f%%", s.crit() * 100), NamedTextColor.LIGHT_PURPLE));
        return out;
    }

    /** RPG 장비면 그 설정, 아니면 null (설정에서 지워진 장비도 null) */
    public GearDef of(ItemStack item) {
        if (item == null || item.isEmpty()) return null;
        var id = item.getPersistentDataContainer().get(gearKey, PersistentDataType.STRING);
        return id == null ? null : cfg().gear().get(id);
    }

    // ── 능력치 ──

    /** 입은 방어구(제 부위에 있는 것만) + 끼운 장신구 능력치 합계. 피해 감소는 60% 상한. */
    public Stats stats(Player p) {
        var total = Stats.NONE;
        for (var item : p.getInventory().getArmorContents()) {
            var def = of(item);
            if (def != null && !def.slot().accessory()) total = total.plus(def.stats());
        }
        for (var def : accessories(p).values()) total = total.plus(def.stats());
        return new Stats(total.hp(), Math.min(0.6, total.defense()), total.attack(), total.crit());
    }

    @EventHandler
    public void onArmorChange(PlayerArmorChangeEvent e) {
        plugin.profiles().applyAttributes(e.getPlayer());
    }

    // ── 장신구 저장: "RING=id;NECKLACE=id" ──

    public Map<Slot, GearDef> accessories(Player p) {
        var out = new EnumMap<Slot, GearDef>(Slot.class);
        var raw = p.getPersistentDataContainer().get(accKey, PersistentDataType.STRING);
        if (raw == null || raw.isEmpty()) return out;
        for (var part : raw.split(";")) {
            var kv = part.split("=", 2);
            if (kv.length != 2) continue;
            var def = cfg().gear().get(kv[1]);
            try {
                var slot = Slot.valueOf(kv[0]);
                if (def != null && def.slot() == slot) out.put(slot, def);
            } catch (IllegalArgumentException ignored) {
                // 모르는 칸 이름은 무시
            }
        }
        return out;
    }

    private void saveAccessories(Player p, Map<Slot, GearDef> acc) {
        var sj = new java.util.StringJoiner(";");
        acc.forEach((slot, def) -> sj.add(slot.name() + "=" + def.id()));
        p.getPersistentDataContainer().set(accKey, PersistentDataType.STRING, sj.toString());
        plugin.profiles().applyAttributes(p);
    }

    // ── /장신구 창 ──

    static final class Screen implements InventoryHolder {
        Inventory inventory;

        @Override
        public Inventory getInventory() { return inventory; }
    }

    @Override
    public boolean onCommand(org.bukkit.command.CommandSender sender, org.bukkit.command.Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    public void open(Player p) {
        var s = new Screen();
        s.inventory = plugin.getServer().createInventory(s, 27, Component.text("장신구"));
        render(p, s);
        p.openInventory(s.inventory);
    }

    @SuppressWarnings("UnstableApiUsage")
    private void render(Player p, Screen s) {
        var inv = s.inventory;
        inv.clear();
        var acc = accessories(p);
        for (var e : GUI_SLOTS.entrySet()) {
            var def = acc.get(e.getKey());
            ItemStack icon;
            if (def != null) icon = create(def);
            else {
                icon = ItemStack.of(org.bukkit.Material.GRAY_STAINED_GLASS_PANE);
                icon.editMeta(m -> {
                    m.displayName(Weapons.line(e.getKey().displayName + " 칸 (비어 있음)", NamedTextColor.GRAY));
                    m.lore(Weapons.lines(NamedTextColor.DARK_GRAY, "아래 인벤토리의 " + e.getKey().displayName + "를 클릭하면 낍니다."));
                });
            }
            inv.setItem(e.getValue(), icon);
        }
        var total = stats(p);
        var info = ItemStack.of(org.bukkit.Material.BOOK);
        info.editMeta(m -> {
            m.displayName(Weapons.line("장비 능력치 합계", NamedTextColor.GOLD));
            var lore = statLines(total);
            m.lore(lore.isEmpty() ? Weapons.lines(NamedTextColor.GRAY, "장비 능력치가 없습니다.") : lore);
        });
        inv.setItem(22, info);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Screen s)) return;
        e.setCancelled(true); // 모든 이동은 직접 처리한다 (복제 방지)
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() == null) return;
        var acc = accessories(p);
        if (e.getClickedInventory() == s.inventory) {
            // 위 칸 클릭: 빼기
            for (var entry : GUI_SLOTS.entrySet()) {
                if (entry.getValue() != e.getRawSlot()) continue;
                var def = acc.remove(entry.getKey());
                if (def == null) return;
                if (!p.getInventory().addItem(create(def)).isEmpty()) {
                    acc.put(entry.getKey(), def); // 인벤토리가 꽉 차면 그대로 둔다
                    p.sendMessage(Component.text("인벤토리에 빈 칸이 없습니다.", NamedTextColor.RED));
                    return;
                }
                saveAccessories(p, acc);
                p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_GENERIC, 1f, 0.8f);
                render(p, s);
            }
            return;
        }
        // 아래 인벤토리 클릭: 장신구면 끼우기 (원래 끼던 것은 그 자리로 돌려준다)
        var clicked = e.getCurrentItem();
        var def = of(clicked);
        if (def == null || !def.slot().accessory()) return;
        clicked.setAmount(clicked.getAmount() - 1);
        var old = acc.put(def.slot(), def);
        if (old != null) {
            for (var left : p.getInventory().addItem(create(old)).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
        saveAccessories(p, acc);
        p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_GOLD, 1f, 1.2f);
        render(p, s);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Screen) e.setCancelled(true);
    }
}
