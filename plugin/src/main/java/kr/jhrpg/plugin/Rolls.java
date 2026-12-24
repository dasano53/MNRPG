package kr.jhrpg.plugin;

import kr.jhrpg.plugin.RpgConfig.Grade;
import kr.jhrpg.plugin.RpgConfig.NodeEffect;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.random.RandomGenerator;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 장비에 무작위로 붙는 옵션 (세공·각인).
 * 아이템 PDC jhrpg:refine / jhrpg:engrave = "효과:품질;…". 품질은 0~1 이고, 실제 값은 config.yml 의 범위에서 읽는다.
 */
final class Rolls {
    enum Kind {
        REFINE("세공", "refine_stone"), ENGRAVE("각인", "engrave_stone");

        final String display, stone;

        /** stone: 드는 재료 (gear.yml 의 materials) */
        Kind(String display, String stone) {
            this.display = display;
            this.stone = stone;
        }
    }

    record Roll(NodeEffect effect, double quality) {
        Grade grade() {
            return quality >= 0.92 ? Grade.LEGENDARY : quality >= 0.7 ? Grade.EPIC : quality >= 0.4 ? Grade.RARE : Grade.COMMON;
        }
    }

    private final JhRpgPlugin plugin;
    private final NamespacedKey[] keys;
    private final NamespacedKey timesKey;

    Rolls(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.keys = new NamespacedKey[Kind.values().length];
        for (var k : Kind.values()) keys[k.ordinal()] = new NamespacedKey(plugin, k.name().toLowerCase(Locale.ROOT));
        this.timesKey = new NamespacedKey(plugin, "refine_times");
    }

    RpgConfig.RollRules rules(Kind kind) {
        var s = plugin.config().smithing();
        return kind == Kind.REFINE ? s.refine() : s.engrave();
    }

    private java.util.Map<NodeEffect, double[]> pool(Kind kind, ItemStack item) {
        return plugin.weapons().of(item) != null ? rules(kind).weapon() : rules(kind).gear();
    }

    List<Roll> get(ItemStack item, Kind kind) {
        var raw = item.getPersistentDataContainer().get(keys[kind.ordinal()], PersistentDataType.STRING);
        if (raw == null) return List.of();
        var out = new ArrayList<Roll>();
        for (var part : raw.split(";")) {
            var kv = part.split(":");
            out.add(new Roll(NodeEffect.valueOf(kv[0]), Double.parseDouble(kv[1])));
        }
        return out;
    }

    /** 옵션을 모두 새로 정한다. 같은 효과는 겹치지 않는다. luck 0~1: 클수록 좋은 품질이 잘 나온다 */
    void reroll(ItemStack item, Kind kind, double luck, RandomGenerator random) {
        var effects = new ArrayList<>(pool(kind, item).keySet());
        Collections.shuffle(effects, random);
        var text = new ArrayList<String>();
        for (var e : effects.subList(0, Math.min(effects.size(), rules(kind).lines())))
            text.add(e.name() + ":" + String.format(Locale.ROOT, "%.4f", Math.pow(random.nextDouble(), 2 - Math.clamp(luck, 0, 1))));
        int times = times(item);
        item.editPersistentDataContainer(pdc -> {
            pdc.set(keys[kind.ordinal()], PersistentDataType.STRING, String.join(";", text));
            if (kind == Kind.REFINE) pdc.set(timesKey, PersistentDataType.INTEGER, times + 1);
        });
        plugin.weapons().setEnhancement(item, plugin.weapons().enhancement(item)); // 설명을 다시 그린다
    }

    private int times(ItemStack item) {
        return item.getPersistentDataContainer().getOrDefault(timesKey, PersistentDataType.INTEGER, 0);
    }

    /** 세공은 같은 장비에 거듭할수록 비싸진다 */
    long gold(ItemStack item, Kind kind) {
        var r = rules(kind);
        return kind == Kind.REFINE ? Math.min(r.goldMax(), Math.round(r.gold() * Math.pow(r.goldStep(), times(item)))) : r.gold();
    }

    private double value(ItemStack item, Kind kind, Roll roll) {
        var range = pool(kind, item).get(roll.effect());
        return range == null ? 0 : range[0] + (range[1] - range[0]) * roll.quality();
    }

    /** 세공과 각인을 더한 이 효과의 값 */
    double sum(ItemStack item, NodeEffect effect) {
        double sum = 0;
        for (var kind : Kind.values()) for (var roll : get(item, kind)) if (roll.effect() == effect) sum += value(item, kind, roll);
        return sum;
    }

    List<Component> lines(ItemStack item, Kind kind) {
        var out = new ArrayList<Component>();
        for (var roll : get(item, kind)) {
            var g = roll.grade();
            out.add(line(kind.display + "  ", Weapons.LABEL).append(line("◆ " + g.displayName + "  ", g.color))
                    .append(line(Weapons.effectText(roll.effect(), value(item, kind, roll)), NamedTextColor.WHITE)));
        }
        return out;
    }

    /** 나올 수 있는 옵션과 값의 범위 */
    List<Component> poolLines(ItemStack item, Kind kind) {
        var out = new ArrayList<Component>();
        pool(kind, item).forEach((e, r) -> out.add(line(Weapons.effectText(e, r[0]) + " ~ " + Weapons.effectText(e, r[1]).replaceAll("^\\D+", ""), NamedTextColor.GRAY)));
        return out;
    }
}
