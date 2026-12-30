package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import kr.jhrpg.core.Enhancement;
import kr.jhrpg.core.WeaponType;
import kr.jhrpg.plugin.GearConfig.Part;
import kr.jhrpg.plugin.GearConfig.Tier;
import kr.jhrpg.plugin.RpgConfig.NodeEffect;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * RPG 무기 아이템 만들기/판별/강화 상태.
 * 아이템 PDC: jhrpg:weapon = 무기 종류, jhrpg:tier = 등급(gear.yml), jhrpg:awaken = 각성 단계, jhrpg:enh = [남은 시도, 노드0, 노드1, ...]
 */
public final class Weapons {
    /** 강화로 붙는 보너스. 강화 안 된 무기는 NONE */
    public record Bonus(double attack, double crit, double skill, double cooldown) {
        public static final Bonus NONE = new Bonus(0, 0, 0, 0);
    }

    private final JhRpgPlugin plugin;
    private final NamespacedKey typeKey;
    private final NamespacedKey enhKey, tierKey, coreKey, awakenKey, speedKey, relicKey, lookKey, makerKey;

    public Weapons(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.typeKey = new NamespacedKey(plugin, "weapon");
        this.enhKey = new NamespacedKey(plugin, "enh");
        this.tierKey = new NamespacedKey(plugin, "tier");
        this.coreKey = new NamespacedKey(plugin, "core");
        this.awakenKey = new NamespacedKey(plugin, "awaken");
        this.speedKey = new NamespacedKey(plugin, "speed");
        this.relicKey = new NamespacedKey(plugin, "relic");
        this.lookKey = new NamespacedKey(plugin, "look");
        this.makerKey = new NamespacedKey(plugin, "maker");
    }

    /** 가장 낮은 등급의 무기 */
    public ItemStack create(WeaponType type) { return create(type, plugin.gearConfig().tiers().getFirst()); }

    public ItemStack create(WeaponType type, Tier tier) {
        var item = ItemStack.of(plugin.config().weapons().get(type).material());
        item.editPersistentDataContainer(pdc -> {
            pdc.set(typeKey, PersistentDataType.STRING, type.name());
            pdc.set(tierKey, PersistentDataType.STRING, tier.id());
        });
        item.editMeta(meta -> meta.setUnbreakable(true));
        setEnhancement(item, new Enhancement(plugin.config().enhancement()));
        return item;
    }

    /** 이름난 무기 */
    ItemStack create(Relics.Relic r) {
        var item = create(r.kind().type, plugin.relicsConfig().tier());
        item.editPersistentDataContainer(pdc -> pdc.set(relicKey, PersistentDataType.STRING, r.kind().id));
        redraw(item, enhancement(item));
        return item;
    }

    /** 제작한 장비(무기·방어구·장신구)에 만든 사람을 새긴다. work: 대장장이의 몇 번째 작품인지, 대장장이가 아니면 0 */
    void sign(ItemStack item, String maker, int work) {
        item.editPersistentDataContainer(pdc -> pdc.set(makerKey, PersistentDataType.STRING, maker + " " + work));
        setEnhancement(item, enhancement(item));
    }

    /** 새겨진 이름, 없으면 null */
    Component signature(ItemStack item) {
        var made = item.getPersistentDataContainer().get(makerKey, PersistentDataType.STRING);
        if (made == null) return null;
        var part = made.split(" ");
        return part[1].equals("0") ? line("만든 사람  " + part[0], NamedTextColor.GRAY) : line("대장장이 " + part[0] + "의 " + part[1] + "번째 작품", NamedTextColor.GOLD);
    }

    /** 이름난 무기면 그 종류, 아니면 null */
    Relics.Kind relic(ItemStack item) { return Relics.Kind.of(item.getPersistentDataContainer().get(relicKey, PersistentDataType.STRING)); }

    /** 등급을 붙인 무기 이름. 이름난 무기는 제 이름으로 부른다 */
    String name(ItemStack item) { return name(item, tier(item)); }

    private String name(ItemStack item, Tier tier) {
        var relic = relic(item);
        return relic == null ? tier.weaponName(of(item)) : tier.name() + " 「" + plugin.relicsConfig().all().get(relic).name() + "」";
    }

    // ── 겉모습 (Looks.java) ──

    /** 입힌 겉모습: 지나온 등급이나 weapon-looks 의 id. 원래 모습이거나 목록에서 없어졌으면 null */
    String look(ItemStack item) {
        var id = item.getPersistentDataContainer().get(lookKey, PersistentDataType.STRING);
        return id != null && (plugin.lookList().containsKey(id) || plugin.gearConfig().tier(id) != null) ? id : null;
    }

    /** @param id null 이면 원래 모습 */
    void look(ItemStack item, String id) {
        item.editPersistentDataContainer(pdc -> {
            if (id == null) pdc.remove(lookKey);
            else pdc.set(lookKey, PersistentDataType.STRING, id);
        });
        redraw(item, enhancement(item));
    }

    /** 원래 모습 말고 고를 수 있는 등급. 이름난 무기는 지금 등급의 모습도 고른다 */
    List<Tier> pastTiers(ItemStack item) {
        var tiers = plugin.gearConfig().tiers();
        return tiers.subList(0, tiers.indexOf(tier(item)) + (relic(item) == null ? 0 : 1));
    }

    /** 무기 모델 이름 뒤에 붙는 말. 첫 등급은 붙이지 않는다 */
    private String suffix(String id) { return id.equals(plugin.gearConfig().tiers().getFirst().id()) ? "" : "_" + id; }

    /** 겉모습을 입은 화면 표시용 그림 */
    @SuppressWarnings("UnstableApiUsage")
    ItemStack icon(WeaponType type, String look) {
        var item = icon(type);
        var model = plugin.config().weapons().get(type).model();
        if (model != null) item.setData(DataComponentTypes.ITEM_MODEL, Key.key(model + suffix(look)));
        return item;
    }

    /** 화면 표시용 무기 그림 (실제 무기 아님) */
    @SuppressWarnings("UnstableApiUsage")
    public ItemStack icon(WeaponType type) {
        var def = plugin.config().weapons().get(type);
        var item = ItemStack.of(def.material());
        if (def.model() != null) item.setData(DataComponentTypes.ITEM_MODEL, Key.key(def.model()));
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay()
                .addHiddenComponents(DataComponentTypes.ATTRIBUTE_MODIFIERS).build());
        return item;
    }

    /** 장착 칸: 핫바의 1번. 여기 있는 무기만 평타와 권능이 된다 */
    static final int SLOT = 0;

    /** 장착한 무기를 손에 들고 있으면 그 종류, 아니면 null */
    public WeaponType held(Player p) {
        return p.getInventory().getHeldItemSlot() == SLOT ? equipped(p) : null;
    }

    /** 장착한 무기의 종류, 없으면 null */
    WeaponType equipped(Player p) { return of(p.getInventory().getItem(SLOT)); }

    /** 손에 든 무기를 쓸 수 있는지. 장착한 무기가 없으면 손에 든 것을 장착 칸으로 옮긴다. 이미 다른 무기를 장착했으면 알리고 false */
    boolean equip(Player p) {
        var inv = p.getInventory();
        int at = inv.getHeldItemSlot();
        var item = inv.getItem(at);
        if (at == SLOT || of(item) == null) return true;
        if (plugin.archery().playing(p)) return false; // 활터는 빌려줄 때의 칸을 기억했다가 되돌린다
        if (equipped(p) != null) {
            plugin.hud().say(p, plugin.config().message("weapon-not-equipped"));
            return false;
        }
        inv.setItem(at, inv.getItem(SLOT));
        inv.setItem(SLOT, item);
        inv.setHeldItemSlot(SLOT);
        p.playSound(p.getLocation(), org.bukkit.Sound.ITEM_ARMOR_EQUIP_IRON, 1f, 1f);
        plugin.hud().say(p, plugin.config().message("weapon-equipped"));
        return true;
    }

    public WeaponType of(ItemStack item) {
        if (item == null || item.isEmpty()) return null;
        var name = item.getPersistentDataContainer().get(typeKey, PersistentDataType.STRING);
        if (name == null) return null;
        try {
            return WeaponType.valueOf(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // ── 등급 ──

    /** 무기의 등급. 등급이 생기기 전에 만든 무기는 견습, 대검만은 그 모습 그대로 최고 등급이었던 것으로 본다 */
    public Tier tier(ItemStack item) {
        var tiers = plugin.gearConfig().tiers();
        var id = item.getPersistentDataContainer().get(tierKey, PersistentDataType.STRING);
        var tier = plugin.gearConfig().tier(id != null ? id : of(item) == WeaponType.GREATSWORD ? "lord" : "");
        return tier == null ? tiers.getFirst() : tier;
    }

    /** 다음 등급, 없으면 null */
    private Tier next(Tier tier) {
        var tiers = plugin.gearConfig().tiers();
        int i = tiers.indexOf(tier) + 1;
        return i < tiers.size() ? tiers.get(i) : null;
    }

    /** 장비가 다음 등급으로 올라가는 길. change: 능력치 변화 설명, apply: 다음 등급으로 바꾼 아이템을 돌려주는 일 */
    record Upgrade(Tier tier, String from, String to, List<Component> change, java.util.function.UnaryOperator<ItemStack> apply) {}

    /** 더 오를 등급이 없거나 등급이 없는 아이템이면 null. tier.craft() 면 강화 창에서는 올릴 수 없다. */
    Upgrade upgrade(ItemStack item) {
        var type = of(item);
        if (type != null) {
            var now = tier(item);
            var next = next(now);
            double base = plugin.config().weapons().get(type).damage();
            return next == null ? null : new Upgrade(next, now.weaponName(type), next.weaponName(type),
                    List.of(line(String.format("공격력 %.1f ▶ %.1f", base * now.power(), base * next.power()), NamedTextColor.GREEN)), i -> {
                promote(i, next);
                return i;
            });
        }
        var def = plugin.gear().of(item);
        var next = def == null ? null : plugin.gearConfig().next(def);
        return next == null ? null : new Upgrade(next.tier(), def.name(), next.name(),
                List.of(Gear.oneLine(Gear.statLines(def.stats())), line("▶ ", NamedTextColor.GREEN).append(Gear.oneLine(Gear.statLines(next.stats())))),
                i -> plugin.gear().promote(i, next));
    }

    /** 겹쳐 든 장비는 하나만 손에 남기고 나머지를 빈 칸으로 옮긴다 (한 번 값으로 여러 개가 바뀌지 않게). 빈 칸이 없으면 false */
    static boolean single(Player p) {
        var inv = p.getInventory();
        var item = inv.getItemInMainHand();
        if (item.getAmount() <= 1) return true;
        int slot = inv.firstEmpty();
        if (slot < 0) {
            p.sendMessage(line("겹친 장비를 나눌 빈 칸이 인벤토리에 필요합니다.", NamedTextColor.RED));
            return false;
        }
        inv.setItem(slot, item.asQuantity(item.getAmount() - 1));
        inv.setItemInMainHand(item.asOne());
        return true;
    }

    /** 강화 수치는 그대로 두고 등급만 바꾼다. 옛 등급의 겉모습은 벗겨 새 모습을 보여 주고, 산 겉모습은 그대로 둔다 */
    private void promote(ItemStack item, Tier tier) {
        boolean old = look(item) != null && !plugin.lookList().containsKey(look(item));
        item.editPersistentDataContainer(pdc -> {
            pdc.set(tierKey, PersistentDataType.STRING, tier.id());
            if (old) pdc.remove(lookKey);
        });
        refund(item);
    }

    /** 승급한 장비의 강화 기회를 조금 되돌려주고 설명을 다시 그린다 */
    void refund(ItemStack item) {
        var rules = plugin.config().enhancement();
        var enh = enhancement(item);
        setEnhancement(item, new Enhancement(Math.min(rules.attempts(), enh.attemptsLeft() + PROMOTE_ATTEMPTS), enh.nodes(), false));
    }

    static final int PROMOTE_ATTEMPTS = 8;

    // ── 각성 (제작 등급 무기만) ──

    int awakened(ItemStack item) {
        return item.getPersistentDataContainer().getOrDefault(awakenKey, PersistentDataType.INTEGER, 0);
    }

    /** 등급과 각성을 더한 공격력 배율 */
    private double power(ItemStack item) { return power(tier(item), awakened(item)); }

    double power(Tier tier, int awakened) { return tier.power() * (1 + plugin.gearConfig().awakening().power() * awakened); }

    /** 다음 각성에 드는 것 (레벨·재료·골드만 쓴다). 각성할 수 없는 무기거나 끝까지 했으면 null */
    Tier awakenCost(ItemStack item) {
        var a = plugin.gearConfig().awakening();
        if (of(item) == null || !tier(item).craft() || awakened(item) >= a.max()) return null;
        int n = awakened(item) + 1;
        var cost = new java.util.LinkedHashMap<String, Integer>();
        a.cost().forEach((id, amount) -> cost.put(id, amount * n));
        var tier = tier(item);
        return new Tier(tier.id(), tier.name(), a.level(), tier.power(), cost, a.gold() * n, tier.color(), true, tier.names());
    }

    void awaken(ItemStack item) {
        int n = awakened(item) + 1;
        item.editPersistentDataContainer(pdc -> pdc.set(awakenKey, PersistentDataType.INTEGER, n));
        redraw(item, enhancement(item));
    }

    /** 손에 든 무기의 기본 공격력. 등급에 맞는 레벨이 아니면 견습 무기만큼만 나온다 */
    public double damage(Player p) {
        var item = p.getInventory().getItemInMainHand();
        var tier = tier(item);
        var profile = plugin.profiles().get(p);
        double base = plugin.config().weapons().get(of(item)).damage();
        if (profile == null) return base;
        base *= plugin.config().mastery().damageMultiplier(profile.mastery(of(item)));
        return profile.level() < tier.level() ? base : base * power(item);
    }

    // ── 승급·제작 재료 ──

    @SuppressWarnings("UnstableApiUsage")
    public ItemStack part(Part part, int amount) {
        if (part.item() != null) return ItemStack.of(part.item(), amount);
        var item = ItemStack.of(org.bukkit.Material.AMETHYST_SHARD, amount);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg:core/" + part.id()));
        item.editPersistentDataContainer(pdc -> pdc.set(coreKey, PersistentDataType.STRING, part.id()));
        item.editMeta(meta -> {
            meta.displayName(line(part.name(), TextColor.color(part.color())));
            var lore = new ArrayList<>(lines(NamedTextColor.GRAY, part.use(), "얻는 곳: " + part.from()));
            if (part.price() > 0) lore.add(line("파는 값 " + part.price() + "G", NamedTextColor.GOLD));
            meta.lore(lore);
        });
        return item;
    }

    boolean isPart(ItemStack item, String id) {
        if (item == null || item.isEmpty()) return false;
        var part = plugin.gearConfig().parts().get(id);
        if (part != null && part.item() != null) return item.getType() == part.item() && !item.hasItemMeta();
        return id.equals(item.getPersistentDataContainer().get(coreKey, PersistentDataType.STRING));
    }

    public int countParts(Player p, String id) {
        int n = 0;
        for (var item : p.getInventory().getStorageContents()) if (isPart(item, id)) n += item.getAmount();
        return n;
    }

    /** 이 등급으로 올리거나 만들지 못하는 까닭, 할 수 있으면 null */
    String missing(Player p, Tier tier) {
        var profile = plugin.profiles().get(p);
        if (profile == null || profile.level() < tier.level()) return "Lv." + tier.level() + " 부터 할 수 있습니다.";
        for (var e : tier.cost().entrySet()) {
            int have = countParts(p, e.getKey());
            if (have < e.getValue()) return plugin.gearConfig().parts().get(e.getKey()).name() + "이(가) 부족합니다. (" + have + "/" + e.getValue() + ")";
        }
        return profile.gold() < tier.gold() ? "골드가 부족합니다. (필요 " + tier.gold() + "G)" : null;
    }

    /** 필요 레벨·재료·골드. 모자란 것은 붉게 */
    List<Component> costLines(Player p, Tier tier) {
        var profile = plugin.profiles().get(p);
        var out = new ArrayList<Component>();
        out.add(line("필요 레벨 " + tier.level(), profile != null && profile.level() >= tier.level() ? NamedTextColor.WHITE : NamedTextColor.RED));
        tier.cost().forEach((id, need) -> {
            var part = plugin.gearConfig().parts().get(id);
            int have = countParts(p, id);
            out.add(line(part.name() + " " + have + "/" + need, have >= need ? TextColor.color(part.color()) : NamedTextColor.RED));
        });
        out.add(line("비용 " + tier.gold() + "G", profile != null && profile.gold() >= tier.gold() ? NamedTextColor.GOLD : NamedTextColor.RED));
        return out;
    }

    /** 재료와 골드를 꺼낸다. missing 이 null 일 때만 부른다. */
    void pay(Player p, Tier tier) {
        takeParts(p, tier.cost());
        plugin.profiles().get(p).spendGold(tier.gold());
    }

    /** 재료를 꺼낸다. 개수는 부르는 쪽에서 먼저 확인한다. */
    void takeParts(Player p, java.util.Map<String, Integer> parts) {
        var contents = p.getInventory().getStorageContents();
        parts.forEach((id, need) -> {
            int n = need;
            for (var item : contents) {
                if (n == 0) break;
                if (!isPart(item, id)) continue;
                int take = Math.min(n, item.getAmount());
                item.setAmount(item.getAmount() - take);
                n -= take;
            }
        });
        p.getInventory().setStorageContents(contents);
    }

    public Enhancement enhancement(ItemStack item) {
        var rules = plugin.config().enhancement();
        var data = item.getPersistentDataContainer().get(enhKey, PersistentDataType.INTEGER_ARRAY);
        if (data == null || data.length < 1) return new Enhancement(rules);
        // 설정에서 노드 수가 바뀌어도 깨지지 않게 길이를 맞춘다
        var nodes = Arrays.copyOf(Arrays.copyOfRange(data, 1, data.length), rules.nodes());
        return new Enhancement(data[0], nodes, false);
    }

    /** 강화 상태를 아이템에 적고 이름/설명을 다시 그린다. */
    public void setEnhancement(ItemStack item, Enhancement enh) {
        var nodes = enh.nodes();
        var data = new int[nodes.length + 1];
        data[0] = enh.attemptsLeft();
        System.arraycopy(nodes, 0, data, 1, nodes.length);
        item.editPersistentDataContainer(pdc -> pdc.set(enhKey, PersistentDataType.INTEGER_ARRAY, data));
        redraw(item, enh);
        plugin.gear().refresh(item); // 방어구·장신구면 그쪽 설명을 다시 그린다
        plugin.tools().redraw(item, enh);
    }

    public Bonus bonus(ItemStack item) {
        if (of(item) == null) return Bonus.NONE;
        var enh = enhancement(item);
        double attack = 0, crit = 0, skill = 0;
        var effects = nodes(item);
        for (int i = 0; i < effects.size(); i++) {
            double v = effects.get(i).perLevel() * enh.node(i);
            switch (effects.get(i).effect()) {
                case ATTACK -> attack += v;
                case CRIT -> crit += v;
                case SKILL -> skill += v;
            }
        }
        var rolls = plugin.rolls();
        return new Bonus(attack + rolls.sum(item, NodeEffect.ATTACK), crit + rolls.sum(item, NodeEffect.CRIT),
                skill + rolls.sum(item, NodeEffect.SKILL), rolls.sum(item, NodeEffect.COOLDOWN));
    }

    /** 이 장비의 강화 노드. 이미 가장 빠른 무기와 활은 공격 속도 대신 다른 노드를 쓴다. 강화할 수 없으면 빈 목록 */
    List<RpgConfig.NodeDef> nodes(ItemStack item) {
        var cfg = plugin.config();
        var type = of(item);
        if (type == null) return plugin.gear().of(item) != null ? cfg.gearNodeEffects() : plugin.tools().nodes(item);
        double speed = cfg.weapons().get(type).speed();
        if (speed > 0 && speed < cfg.maxSpeed()) return cfg.nodeEffects();
        return cfg.nodeEffects().stream().map(n -> n.effect() == NodeEffect.SPEED ? cfg.fastNode() : n).toList();
    }

    /** 강화까지 더한 초당 휘두르는 횟수 */
    private double speed(ItemStack item, Enhancement enh) {
        double base = plugin.config().weapons().get(of(item)).speed(), add = 0;
        var effects = nodes(item);
        for (int i = 0; i < effects.size(); i++) if (effects.get(i).effect() == NodeEffect.SPEED) add += effects.get(i).perLevel() * enh.node(i);
        return add == 0 ? base : Math.min(plugin.config().maxSpeed(), base * (1 + add));
    }

    /** 노드가 level 일 때의 효과. 무기의 공격력은 더해지는 고정치로 적는다 */
    String nodeText(ItemStack item, RpgConfig.NodeDef def, int level) {
        double v = def.perLevel() * level;
        return of(item) != null && def.effect() == NodeEffect.ATTACK ? "평타 공격력 +" + num(plugin.config().weapons().get(of(item)).damage() * power(item) * v)
                : effectText(def.effect(), v);
    }

    public static int total(Enhancement enh) {
        return Arrays.stream(enh.nodes()).sum();
    }

    @SuppressWarnings("UnstableApiUsage")
    private void redraw(ItemStack item, Enhancement enh) {
        var type = of(item);
        if (type == null) return;
        var cfg = plugin.config();
        var def = cfg.weapons().get(type);
        int total = total(enh);
        var tier = tier(item);
        var relic = relic(item) == null ? null : plugin.relicsConfig().all().get(relic(item));
        int awakened = awakened(item);
        var look = look(item);
        if (item.getType() != def.material()) item.setType(def.material()); // 설정의 재질이 바뀌면 가지고 있던 무기도 따라간다
        item.editPersistentDataContainer(pdc -> pdc.set(tierKey, PersistentDataType.STRING, tier.id()));
        if (def.model() != null) item.setData(DataComponentTypes.ITEM_MODEL, Key.key(def.model() + (look != null ? suffix(look) : relic != null ? "_" + relic.kind().id : suffix(tier.id()))));
        // 바닐라 '공격 피해/공격 속도/부서지지 않음' 설명은 실제 RPG 수치와 달라서 숨긴다
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay()
                .addHiddenComponents(DataComponentTypes.ATTRIBUTE_MODIFIERS, DataComponentTypes.UNBREAKABLE, DataComponentTypes.ENCHANTMENTS).build());
        if (type == WeaponType.BOW) { // 화살 하나로 끝없이 쏜다
            item.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.INFINITY, 1);
            item.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, false);
        }
        item.editMeta(meta -> {
            var name = Component.text(name(item, tier), TextColor.color(tier.color()));
            if (total > 0) name = name.append(Component.text(" +" + total, NamedTextColor.YELLOW));
            if (awakened > 0) name = name.append(Component.text(" " + "✦".repeat(awakened), TextColor.color(0xFFC44A)));
            meta.displayName(name.decoration(TextDecoration.ITALIC, false));
            if (def.speed() > 0) { // 초당 휘두르는 횟수. 맨손이 4 라서 그만큼 뺀다
                meta.removeAttributeModifier(Attribute.ATTACK_SPEED);
                meta.addAttributeModifier(Attribute.ATTACK_SPEED, new AttributeModifier(speedKey, speed(item, enh) - 4,
                        AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
            }

            var lore = new ArrayList<Component>();
            lore.add(line("무기" + (tier.level() > 1 ? " · Lv." + tier.level() + " 부터 제 힘을 냄" : ""), LABEL));
            if (relic != null) lore.add(line(relic.lore(), relic.color()));
            if (look != null) lore.add(plugin.lookList().get(look) instanceof Looks.Style s ? line("겉모습  " + s.name(), s.color()) : line("겉모습  " + plugin.gearConfig().tier(look).weaponName(type), NamedTextColor.GRAY));
            lore.add(DIVIDER);
            lore.add(stat("iron_sword", line(String.format("공격력 %.1f", def.damage() * power(tier, awakened)), NamedTextColor.WHITE)));
            if (def.speed() > 0) lore.add(line("초당 " + num(speed(item, enh)) + "번 휘두름", NamedTextColor.GRAY));
            if (relic != null) lore.add(line("버릇  " + relic.trait(), relic.color()));
            if (awakened > 0) lore.add(line("각성 " + awakened + "단계  공격력 +" + num(plugin.gearConfig().awakening().power() * awakened * 100) + "%", TextColor.color(0xFFC44A)));
            lore.addAll(enhanceLines(item, enh));
            lore.add(DIVIDER);
            lore.add(line("권능  F · ⇧F · Q · ⇧Q   (장착: /스킬)", LABEL));
            meta.lore(lore);
        });
    }

    // ── 아이템 설명 (무기·방어구·장신구 공용) ──

    static final TextColor LABEL = TextColor.color(0xA89070);
    static final Component DIVIDER = Component.text(" ".repeat(36), TextColor.color(0x685236))
            .decoration(TextDecoration.ITALIC, false).decorate(TextDecoration.STRIKETHROUGH);

    /** 작은 그림 + 능력치 한 줄 */
    static Component stat(String sprite, Component text) {
        return Component.empty().decoration(TextDecoration.ITALIC, false).append(Ui.sprite(sprite)).append(Component.text(" ")).append(text);
    }

    /** 구분선 + 강화 노드 + 남은 기회 + 세공·각인 + 만든 사람 */
    List<Component> enhanceLines(ItemStack item, Enhancement enh) {
        var effects = nodes(item);
        var rules = plugin.config().enhancement();
        var out = new ArrayList<Component>();
        out.add(DIVIDER);
        for (int i = 0; i < effects.size(); i++) {
            int level = enh.node(i);
            var e = effects.get(i);
            var row = line(e.name() + "  ", level > 0 ? NamedTextColor.GOLD : NamedTextColor.GRAY)
                    .append(line("★".repeat(level), NamedTextColor.YELLOW))
                    .append(line("☆".repeat(Math.max(0, rules.maxLevel() - level)), NamedTextColor.DARK_GRAY));
            out.add(level > 0 ? row.append(line("  " + nodeText(item, e, level), NamedTextColor.WHITE)) : row);
        }
        out.add(line("강화 기회  ", LABEL).append(line(enh.attemptsLeft() + "/" + rules.attempts(),
                enh.attemptsLeft() > 0 ? NamedTextColor.WHITE : NamedTextColor.RED)));
        for (var kind : Rolls.Kind.values()) out.addAll(plugin.rolls().lines(item, kind));
        var made = signature(item);
        if (made != null) out.add(made);
        return out;
    }

    /** 가지고 있던 장비와 재료의 이름·설명을 지금 형식으로 다시 그린다 (접속할 때) */
    void refreshInventory(Player p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            var item = inv.getItem(i);
            if (item == null) continue;
            if (of(item) != null) redraw(item, enhancement(item));
            else if (plugin.gear().of(item) != null) plugin.gear().refresh(item);
            else if (plugin.jobs().isStone(item)) inv.setItem(i, plugin.jobs().stone(item.getAmount()));
            else {
                var id = item.getPersistentDataContainer().get(coreKey, PersistentDataType.STRING);
                var part = id == null ? null : plugin.gearConfig().parts().get(id);
                if (part != null) inv.setItem(i, part(part, item.getAmount()));
            }
        }
        giveArrow(p);
    }

    /** 활은 화살이 하나 있어야 시위가 당겨진다 (무한이라 줄지 않는다) */
    void giveArrow(Player p) {
        var inv = p.getInventory();
        if (inv.contains(org.bukkit.Material.ARROW)) return;
        for (var item : inv) if (of(item) == WeaponType.BOW) {
            inv.addItem(ItemStack.of(org.bukkit.Material.ARROW));
            return;
        }
    }

    static String stars(int level, int max) {
        return "★".repeat(level) + "☆".repeat(Math.max(0, max - level));
    }

    static String effectText(NodeEffect effect, double value) {
        return switch (effect) {
            case ATTACK -> "평타 +" + num(value * 100) + "%";
            case CRIT -> "치명 +" + num(value * 100) + "%p";
            case SKILL -> "스킬 +" + num(value * 100) + "%";
            case HP -> "체력 +" + num(value);
            case DEFENSE -> "피해 -" + num(value * 100) + "%";
            case COOLDOWN -> "권능 대기 -" + num(value * 100) + "%";
            case SPEED -> "공격 속도 +" + num(value * 100) + "%";
            case TOOL_SPEED -> "빠르기 +" + num(value * 100) + "%";
            case LUCK -> "세공석·보호권 확률 +" + num(value * 100) + "%";
            case STURDY -> "내구도가 안 줄 확률 " + num(value * 100) + "%";
        };
    }

    /** 소수 첫째 자리까지, 딱 떨어지면 정수로 */
    static String num(double v) {
        var s = String.format(java.util.Locale.ROOT, "%.1f", v);
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }

    static Component line(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    static List<Component> lines(NamedTextColor color, String... texts) {
        return Arrays.stream(texts).map(t -> line(t, color)).toList();
    }
}
