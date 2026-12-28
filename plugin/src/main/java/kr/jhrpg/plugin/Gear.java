package kr.jhrpg.plugin;

import com.destroystokyo.paper.event.player.PlayerArmorChangeEvent;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Equippable;
import io.papermc.paper.datacomponent.item.ItemAttributeModifiers;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import kr.jhrpg.plugin.GearConfig.GearDef;
import kr.jhrpg.plugin.GearConfig.Slot;
import kr.jhrpg.plugin.GearConfig.Stats;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 방어구·장신구.
 * - 아이템 PDC jhrpg:gear = 장비 id. 능력치는 늘 gear.yml 에서 읽는다(설정을 바꾸면 이미 가진 장비에도 반영).
 * - 방어구는 바닐라처럼 입고, 장신구는 /장신구 창에 끼운다. 끼운 장신구는 플레이어 PDC(jhrpg:accessories)에 id 로 저장.
 * - 능력치 합계는 필요할 때마다 계산한다 (갑옷 4칸 + 장신구 3칸이라 싸다).
 */
public final class Gear implements Listener, org.bukkit.command.CommandExecutor {
    private static final List<Slot> ACCESSORY_SLOTS = List.of(Slot.RING, Slot.NECKLACE, Slot.EARRING);

    private final JhRpgPlugin plugin;
    private final NamespacedKey gearKey, accKey, backKey, headKey;

    public Gear(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.gearKey = new NamespacedKey(plugin, "gear");
        this.accKey = new NamespacedKey(plugin, "accessories");
        this.backKey = new NamespacedKey(plugin, "back");
        this.headKey = new NamespacedKey(plugin, "head");
    }

    private GearConfig cfg() { return plugin.gearConfig(); }

    // ── 아이템 ──

    @SuppressWarnings("UnstableApiUsage")
    public ItemStack create(GearDef def) {
        var item = ItemStack.of(def.material());
        item.editPersistentDataContainer(pdc -> pdc.set(gearKey, PersistentDataType.STRING, def.id()));
        refresh(item);
        return item;
    }

    /** 이 장비에 할 수 있는 꾸밈(Looks.java): 갑옷은 등, 투구는 머리. 나머지는 null */
    Looks.Part decoPart(ItemStack item) {
        return !(of(item) instanceof GearDef d) || d.look() == null ? null : d.slot() == Slot.CHEST ? Looks.Part.BACK : d.slot() == Slot.HEAD ? Looks.Part.HEAD : null;
    }

    private NamespacedKey decoKey(Looks.Part part) { return part == Looks.Part.HEAD ? headKey : backKey; }

    /** 갑옷이나 투구에 한 꾸밈. 없거나 목록에서 없어졌으면 null */
    Looks.Style deco(ItemStack item) {
        var part = decoPart(item);
        var id = part == null ? null : item.getPersistentDataContainer().get(decoKey(part), PersistentDataType.STRING);
        return id != null && plugin.lookList().get(id) instanceof Looks.Style s && s.part() == part ? s : null;
    }

    /** @param item decoPart 가 있는 장비
     *  @param id null 이면 벗긴다 */
    void deco(ItemStack item, String id) {
        var key = decoKey(decoPart(item));
        item.editPersistentDataContainer(pdc -> {
            if (id == null) pdc.remove(key);
            else pdc.set(key, PersistentDataType.STRING, id);
        });
        refresh(item);
    }

    /** 이름·설명을 지금 설정과 강화 상태로 다시 그린다. RPG 장비가 아니면 아무것도 안 한다. */
    @SuppressWarnings("UnstableApiUsage")
    public void refresh(ItemStack item) {
        var def = of(item);
        if (def == null) return;
        // 바닐라 방어력/방어 강도는 없애고 우리 능력치만 쓴다 (예전에 만든 장비도 여기서 고쳐진다)
        item.setData(DataComponentTypes.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.itemAttributes().build());
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, io.papermc.paper.datacomponent.item.TooltipDisplay.tooltipDisplay()
                .addHiddenComponents(DataComponentTypes.UNBREAKABLE, DataComponentTypes.ATTRIBUTE_MODIFIERS).build());
        var deco = deco(item);
        var suffix = deco == null ? "" : "_" + deco.id();
        if (def.slot().accessory()) item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg:accessory/" + def.id()));
        else if (def.look() != null) {
            item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg:armor/" + def.id() + (def.slot() == Slot.HEAD ? suffix : "")));
            var worn = Equippable.equippable(def.material().getEquipmentSlot());
            // 투구는 입은 그림을 정하지 않아야 아이템 모델(입체 투구)이 머리에 그대로 보인다
            if (def.slot() != Slot.HEAD) worn.assetId(Key.key("jhrpg:" + def.look() + suffix));
            item.setData(DataComponentTypes.EQUIPPABLE, worn.build());
        }
        item.editMeta(meta -> meta.setUnbreakable(true));
        var enh = plugin.weapons().enhancement(item);
        int total = Weapons.total(enh);
        item.editMeta(meta -> {
            var name = Component.text(def.name(), def.tier() == null ? NamedTextColor.GOLD : TextColor.color(def.tier().color()));
            if (total > 0) name = name.append(Component.text(" +" + total, NamedTextColor.YELLOW));
            meta.displayName(name.decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            var lore = new ArrayList<Component>();
            lore.add(Weapons.line(def.slot().displayName + (def.slot().accessory() ? " · 장신구 (/장신구)" : " · 방어구") + (def.level() > 1 ? " · Lv." + def.level() + " 부터" : ""), Weapons.LABEL));
            if (deco != null) lore.add(Weapons.line(deco.part().title + "  " + deco.name(), deco.color()));
            lore.add(Weapons.DIVIDER);
            var s = itemStats(item, def);
            if (s.hp() != 0) lore.add(Weapons.stat("golden_apple", Weapons.line("최대 체력 +" + Weapons.num(s.hp()), NamedTextColor.WHITE)));
            if (s.defense() != 0) lore.add(Weapons.stat("iron_chestplate", Weapons.line("받는 피해 -" + Weapons.num(s.defense() * 100) + "%", NamedTextColor.WHITE)));
            if (s.attack() != 0) lore.add(Weapons.stat("iron_sword", Weapons.line("공격력 +" + Weapons.num(s.attack() * 100) + "%", NamedTextColor.WHITE)));
            if (s.crit() != 0) lore.add(Weapons.stat("nether_star", Weapons.line("치명타 확률 +" + Weapons.num(s.crit() * 100) + "%", NamedTextColor.WHITE)));
            if (!def.slot().accessory() && def.tier() != null) sets(def.tier().id()).forEach((n, bonus) ->
                    lore.add(Weapons.line(def.tier().name() + " 세트 " + n + "벌  ", Weapons.LABEL).append(oneLine(statLines(bonus)))));
            lore.addAll(plugin.weapons().enhanceLines(item, enh));
            meta.lore(lore);
        });
    }

    /** 강화 수치를 남긴 채 다음 등급 장비로 바꾼 아이템 */
    ItemStack promote(ItemStack old, GearDef next) {
        var item = old.withType(next.material());
        item.editPersistentDataContainer(pdc -> pdc.set(gearKey, PersistentDataType.STRING, next.id()));
        plugin.weapons().refund(item);
        return item;
    }

    static java.util.List<Component> statLines(Stats s) {
        var out = new ArrayList<Component>();
        if (s.hp() != 0) out.add(Weapons.line("최대 체력 +" + Weapons.num(s.hp()), NamedTextColor.RED));
        if (s.defense() != 0) out.add(Weapons.line("받는 피해 -" + Weapons.num(s.defense() * 100) + "%", NamedTextColor.AQUA));
        if (s.attack() != 0) out.add(Weapons.line("공격력 +" + Weapons.num(s.attack() * 100) + "%", NamedTextColor.YELLOW));
        if (s.crit() != 0) out.add(Weapons.line("치명타 확률 +" + Weapons.num(s.crit() * 100) + "%", NamedTextColor.LIGHT_PURPLE));
        return out;
    }

    /** RPG 장비면 그 설정, 아니면 null (설정에서 지워진 장비도 null) */
    public GearDef of(ItemStack item) {
        if (item == null || item.isEmpty()) return null;
        var id = item.getPersistentDataContainer().get(gearKey, PersistentDataType.STRING);
        return id == null ? null : cfg().gear().get(id);
    }

    // ── 능력치 ──

    /** 장비 기본 능력치 + 강화 노드 + 세공·각인 */
    private Stats itemStats(ItemStack item, GearDef def) {
        var enh = plugin.weapons().enhancement(item);
        var rolls = plugin.rolls();
        double hp = rolls.sum(item, RpgConfig.NodeEffect.HP), defense = rolls.sum(item, RpgConfig.NodeEffect.DEFENSE);
        double attack = rolls.sum(item, RpgConfig.NodeEffect.ATTACK), crit = rolls.sum(item, RpgConfig.NodeEffect.CRIT);
        var effects = plugin.config().gearNodeEffects();
        for (int i = 0; i < effects.size(); i++) {
            double v = effects.get(i).perLevel() * enh.node(i);
            switch (effects.get(i).effect()) {
                case HP -> hp += v;
                case DEFENSE -> defense += v;
                case ATTACK -> attack += v;
                case CRIT -> crit += v;
                default -> { }
            }
        }
        return def.stats().plus(new Stats(hp, defense, attack, crit));
    }

    private Stats itemStats(ItemStack item) {
        var def = of(item);
        return def == null ? Stats.NONE : itemStats(item, def);
    }

    private Map<Integer, Stats> sets(String tier) { return cfg().sets().getOrDefault(tier, Map.of()); }

    /** 입은 방어구(제 부위에 있고 착용 레벨이 되는 것만)와 그 세트 효과 + 끼운 장신구 + 도감 보너스 + 음식 버프 합계. 피해 감소는 60% 상한. */
    public Stats stats(Player p) {
        var total = plugin.codex().bonus(p).plus(plugin.cooking().bonus(p));
        var profile = plugin.profiles().get(p);
        int level = profile == null ? 1 : profile.level();
        var worn = new java.util.HashMap<String, Integer>();
        for (var item : p.getInventory().getArmorContents()) {
            var def = of(item);
            if (def == null || def.slot().accessory() || level < def.level()) continue;
            total = total.plus(itemStats(item));
            if (def.tier() != null) worn.merge(def.tier().id(), 1, Integer::sum);
        }
        for (var e : worn.entrySet()) for (var set : sets(e.getKey()).entrySet()) if (e.getValue() >= set.getKey()) total = total.plus(set.getValue());
        for (var item : accessories(p).values()) if (level >= of(item).level()) total = total.plus(itemStats(item));
        return new Stats(total.hp(), Math.min(0.6, total.defense()), total.attack(), total.crit());
    }

    @EventHandler
    public void onArmorChange(PlayerArmorChangeEvent e) {
        plugin.profiles().applyAttributes(e.getPlayer());
    }

    // ── 장신구 저장: 칸마다 아이템 통째로 (강화 상태 보존). 예전 "RING=id;…" 형식은 읽을 때 옮긴다 ──

    private NamespacedKey slotKey(Slot slot) {
        return new NamespacedKey(plugin, "acc_" + slot.name().toLowerCase(java.util.Locale.ROOT));
    }

    public Map<Slot, ItemStack> accessories(Player p) {
        var pdc = p.getPersistentDataContainer();
        var legacy = pdc.get(accKey, PersistentDataType.STRING);
        if (legacy != null) {
            pdc.remove(accKey);
            for (var part : legacy.split(";")) {
                var kv = part.split("=", 2);
                if (kv.length != 2) continue;
                var def = cfg().gear().get(kv[1]);
                if (def != null && def.slot().accessory())
                    pdc.set(slotKey(def.slot()), PersistentDataType.BYTE_ARRAY, create(def).serializeAsBytes());
            }
        }
        var out = new EnumMap<Slot, ItemStack>(Slot.class);
        for (var slot : ACCESSORY_SLOTS) {
            var raw = pdc.get(slotKey(slot), PersistentDataType.BYTE_ARRAY);
            if (raw == null) continue;
            var item = ItemStack.deserializeBytes(raw);
            var def = of(item);
            if (def != null && def.slot() == slot) out.put(slot, item);
        }
        return out;
    }

    private void saveAccessories(Player p, Map<Slot, ItemStack> acc) {
        var pdc = p.getPersistentDataContainer();
        for (var slot : ACCESSORY_SLOTS) {
            var item = acc.get(slot);
            if (item == null) pdc.remove(slotKey(slot));
            else pdc.set(slotKey(slot), PersistentDataType.BYTE_ARRAY, item.serializeAsBytes());
        }
        plugin.profiles().applyAttributes(p);
    }

    // ── /장신구 창 (Dialog): 칸 고르기 → 인벤토리의 장신구 목록에서 끼우기·빼기 ──

    @Override
    public boolean onCommand(org.bukkit.command.CommandSender sender, org.bukkit.command.Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    public void open(Player p) {
        var acc = accessories(p);
        var body = new ArrayList<DialogBody>();
        var buttons = new ArrayList<ActionButton>();
        for (var slot : ACCESSORY_SLOTS) {
            var worn = acc.get(slot);
            body.add(slotBody(slot, worn));
            int owned = owned(p, slot).size();
            var label = Weapons.line(slot.displayName + (worn == null ? " 끼우기" : " 바꾸기"),
                            worn == null && owned == 0 ? NamedTextColor.GRAY : NamedTextColor.YELLOW)
                    .append(Weapons.line("  (" + owned + ")", NamedTextColor.GRAY));
            buttons.add(plugin.ui().button(label, List.of(Weapons.line("인벤토리에 있는 " + slot.displayName + " " + owned + "개", NamedTextColor.GRAY)),
                    120, pl -> openSlot(pl, slot)));
        }
        var total = new ArrayList<Component>();
        total.add(Weapons.line("능력치 합계 (방어구·세트·장신구·도감·음식)", NamedTextColor.GOLD));
        var stats = statLines(stats(p));
        total.addAll(stats.isEmpty() ? List.of(Weapons.line("장비 능력치가 없습니다.", NamedTextColor.GRAY)) : List.of(oneLine(stats)));
        body.add(Ui.text(total));
        plugin.ui().show(p, Board.Art.ACCESSORY, body, buttons, ACCESSORY_SLOTS.size(), null);
    }

    private void openSlot(Player p, Slot slot) {
        var worn = accessories(p).get(slot);
        var buttons = new ArrayList<ActionButton>();
        if (worn != null) buttons.add(plugin.ui().button("빼기", NamedTextColor.RED, 200, pl -> {
            unequip(pl, slot);
            openSlot(pl, slot);
        }));
        var owned = owned(p, slot);
        owned.forEach((index, item) -> buttons.add(plugin.ui().button(item.getItemMeta().displayName(), item.getItemMeta().lore(), 200, pl -> {
            equip(pl, slot, index, item);
            open(pl);
        })));
        plugin.ui().show(p, Board.Art.valueOf(slot.name()), List.of(slotBody(slot, worn), Ui.text(owned.isEmpty()
                        ? Weapons.line("인벤토리에 " + slot.displayName + " 종류가 없습니다.", NamedTextColor.GRAY)
                        : Weapons.line("끼울 " + slot.displayName + " 종류를 고르세요. 마우스를 올리면 능력치가 보입니다.", NamedTextColor.GRAY))),
                buttons, 1, this::open);
    }

    private DialogBody slotBody(Slot slot, ItemStack worn) {
        if (worn == null) {
            var empty = ItemStack.of(Material.GRAY_STAINED_GLASS_PANE);
            empty.editMeta(m -> m.displayName(Weapons.line(slot.displayName + " 칸", NamedTextColor.GRAY)));
            return Ui.item(empty, List.of(Weapons.line(slot.displayName + ": 비어 있음", NamedTextColor.GRAY)));
        }
        refresh(worn); // 예전에 끼운 장신구의 설명도 지금 형식으로
        var lines = new ArrayList<Component>();
        lines.add(Weapons.line(slot.displayName + ": ", NamedTextColor.GRAY).append(worn.getItemMeta().displayName()));
        lines.add(oneLine(statLines(itemStats(worn))));
        return Ui.item(worn, lines);
    }

    static Component oneLine(List<Component> parts) {
        return Component.join(net.kyori.adventure.text.JoinConfiguration.separator(Weapons.line("  ·  ", NamedTextColor.DARK_GRAY)), parts);
    }

    /** 인벤토리에 있는 이 부위 장신구: 인벤토리 칸 번호 → 그때의 아이템 */
    private Map<Integer, ItemStack> owned(Player p, Slot slot) {
        var out = new java.util.LinkedHashMap<Integer, ItemStack>();
        var contents = p.getInventory().getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            var def = of(contents[i]);
            if (def == null || def.slot() != slot) continue;
            var shown = contents[i].asOne();
            refresh(shown); // 이름·설명을 지금 설정으로
            out.put(i, shown);
        }
        return out;
    }

    /** 창을 띄운 뒤 인벤토리가 바뀌었을 수 있으니, 그 칸에 아직 같은 장신구가 있을 때만 끼운다 (복제 방지) */
    private void equip(Player p, Slot slot, int index, ItemStack shown) {
        var inv = p.getInventory();
        var current = inv.getItem(index);
        var one = current == null || current.isEmpty() ? null : current.asOne();
        if (one != null) refresh(one);
        if (one == null || !one.isSimilar(shown)) {
            p.sendMessage(Component.text("그 장신구가 인벤토리에 없습니다. 다시 골라 주세요.", NamedTextColor.RED));
            return;
        }
        inv.setItem(index, current.getAmount() > 1 ? current.asQuantity(current.getAmount() - 1) : null);
        var acc = accessories(p);
        var old = acc.put(slot, one);
        saveAccessories(p, acc);
        if (old != null) {
            refresh(old);
            for (var left : inv.addItem(old).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
        p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_GOLD, 1f, 1.2f);
    }

    private void unequip(Player p, Slot slot) {
        var acc = accessories(p);
        var worn = acc.remove(slot);
        if (worn == null) return;
        if (p.getInventory().firstEmpty() < 0) {
            p.sendMessage(Component.text("인벤토리에 빈 칸이 없습니다.", NamedTextColor.RED));
            return;
        }
        saveAccessories(p, acc);
        refresh(worn);
        p.getInventory().addItem(worn);
        p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_GENERIC, 1f, 0.8f);
    }
}
