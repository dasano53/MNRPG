package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import kr.jhrpg.core.Enhancement;
import kr.jhrpg.core.WeaponType;
import kr.jhrpg.plugin.RpgConfig.NodeEffect;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * RPG 무기 아이템 만들기/판별/강화 상태.
 * 아이템 PDC: jhrpg:weapon = 무기 종류, jhrpg:enh = [남은 시도, 노드0, 노드1, ...]
 */
public final class Weapons {
    /** 강화로 붙는 보너스. 강화 안 된 무기는 NONE */
    public record Bonus(double attack, double crit, double skill) {
        public static final Bonus NONE = new Bonus(0, 0, 0);
    }

    private final JhRpgPlugin plugin;
    private final NamespacedKey typeKey;
    private final NamespacedKey enhKey;

    public Weapons(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.typeKey = new NamespacedKey(plugin, "weapon");
        this.enhKey = new NamespacedKey(plugin, "enh");
    }

    @SuppressWarnings("UnstableApiUsage")
    public ItemStack create(WeaponType type) {
        var def = plugin.config().weapons().get(type);
        var item = ItemStack.of(def.material());
        if (def.model() != null) item.setData(DataComponentTypes.ITEM_MODEL, Key.key(def.model()));
        item.editPersistentDataContainer(pdc -> pdc.set(typeKey, PersistentDataType.STRING, type.name()));
        item.editMeta(meta -> meta.setUnbreakable(true));
        setEnhancement(item, new Enhancement(plugin.config().enhancement()));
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

    /** 주 손에 든 RPG 무기 종류, 없으면 null */
    public WeaponType held(Player p) {
        return of(p.getInventory().getItemInMainHand());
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
    }

    public Bonus bonus(ItemStack item) {
        if (of(item) == null) return Bonus.NONE;
        return bonus(enhancement(item));
    }

    public Bonus bonus(Enhancement enh) {
        double attack = 0, crit = 0, skill = 0;
        var effects = plugin.config().nodeEffects();
        for (int i = 0; i < effects.size(); i++) {
            double v = effects.get(i).perLevel() * enh.node(i);
            switch (effects.get(i).effect()) {
                case ATTACK -> attack += v;
                case CRIT -> crit += v;
                case SKILL -> skill += v;
            }
        }
        return new Bonus(attack, crit, skill);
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
        // 바닐라 '공격 피해/공격 속도/부서지지 않음' 설명은 실제 RPG 수치와 달라서 숨긴다
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay()
                .addHiddenComponents(DataComponentTypes.ATTRIBUTE_MODIFIERS, DataComponentTypes.UNBREAKABLE).build());
        item.editMeta(meta -> {
            var name = Component.text(type.displayName, NamedTextColor.GOLD);
            if (total > 0) name = name.append(Component.text(" +" + total, NamedTextColor.YELLOW));
            meta.displayName(name.decoration(TextDecoration.ITALIC, false));

            var lore = new ArrayList<Component>();
            lore.add(line("무기", LABEL));
            lore.add(DIVIDER);
            lore.add(stat("iron_sword", line("공격력 " + (int) def.damage(), NamedTextColor.WHITE)));
            lore.addAll(enhanceLines(enh, cfg.nodeEffects()));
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

    /** 구분선 + 강화 노드 + 남은 기회 */
    List<Component> enhanceLines(Enhancement enh, List<RpgConfig.NodeDef> effects) {
        var rules = plugin.config().enhancement();
        var out = new ArrayList<Component>();
        out.add(DIVIDER);
        for (int i = 0; i < effects.size(); i++) {
            int level = enh.node(i);
            var e = effects.get(i);
            var row = line(e.name() + "  ", level > 0 ? NamedTextColor.GOLD : NamedTextColor.GRAY)
                    .append(line("★".repeat(level), NamedTextColor.YELLOW))
                    .append(line("☆".repeat(Math.max(0, rules.maxLevel() - level)), NamedTextColor.DARK_GRAY));
            out.add(level > 0 ? row.append(line("  " + effectText(e.effect(), e.perLevel() * level), NamedTextColor.WHITE)) : row);
        }
        out.add(line("강화 기회  ", LABEL).append(line(enh.attemptsLeft() + "/" + rules.attempts(),
                enh.attemptsLeft() > 0 ? NamedTextColor.WHITE : NamedTextColor.RED)));
        return out;
    }

    /** 가지고 있던 장비의 이름·설명을 지금 형식으로 다시 그린다 (접속할 때) */
    void refreshInventory(Player p) {
        for (var item : p.getInventory()) {
            if (of(item) != null) redraw(item, enhancement(item));
            else if (item != null) plugin.gear().refresh(item);
        }
    }

    static String stars(int level, int max) {
        return "★".repeat(level) + "☆".repeat(Math.max(0, max - level));
    }

    static String effectText(NodeEffect effect, double value) {
        return switch (effect) {
            case ATTACK -> String.format("평타 +%.0f%%", value * 100);
            case CRIT -> String.format("치명 +%.0f%%p", value * 100);
            case SKILL -> String.format("스킬 +%.0f%%", value * 100);
            case HP -> String.format("체력 +%.0f", value);
            case DEFENSE -> String.format("피해 -%.0f%%", value * 100);
        };
    }

    static Component line(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    static List<Component> lines(NamedTextColor color, String... texts) {
        return Arrays.stream(texts).map(t -> line(t, color)).toList();
    }
}
