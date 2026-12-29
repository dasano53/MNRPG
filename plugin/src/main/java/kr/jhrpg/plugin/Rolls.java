package kr.jhrpg.plugin;

import kr.jhrpg.plugin.RpgConfig.NodeEffect;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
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

    /** 세공석의 등급. 붙는 옵션의 품질은 from ~ to 사이다. part: gear.yml 의 materials (일반은 Jobs.stone) */
    enum Stone {
        COMMON("일반", null, NamedTextColor.WHITE, 0, 0.4), LEGEND("전설", "refine_stone", NamedTextColor.GOLD, 0.4, 0.8), MYTH("신화", "myth_stone", TextColor.color(0xFF74A0), 0.8, 1);

        final String display, part;
        final TextColor color;
        final double from, to;

        Stone(String display, String part, TextColor color, double from, double to) {
            this.display = display;
            this.part = part;
            this.color = color;
            this.from = from;
            this.to = to;
        }

        /** 한 등급 위, 신화면 null */
        Stone next() { return this == MYTH ? null : values()[ordinal() + 1]; }
    }

    record Roll(NodeEffect effect, double quality) {
        Stone grade() { return quality >= Stone.MYTH.from ? Stone.MYTH : quality >= Stone.LEGEND.from ? Stone.LEGEND : Stone.COMMON; }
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
        if (raw == null || raw.isEmpty()) return List.of();
        var out = new ArrayList<Roll>();
        for (var part : raw.split(";")) {
            var kv = part.split(":");
            out.add(new Roll(NodeEffect.valueOf(kv[0]), Double.parseDouble(kv[1])));
        }
        return out;
    }

    boolean full(ItemStack item) { return get(item, Kind.REFINE).size() >= Math.min(rules(Kind.REFINE).lines(), pool(Kind.REFINE, item).size()); }

    /** 세공: 아직 없는 효과 한 줄을 더한다. luck 0~1: 클수록 그 등급 안에서 좋은 품질이 잘 나온다 */
    void refine(ItemStack item, Stone stone, double luck, RandomGenerator random) {
        var rolls = new ArrayList<>(get(item, Kind.REFINE));
        rolls.addAll(draw(item, Kind.REFINE, 1, rolls, luck, stone.from, stone.to, random));
        int times = times(item);
        item.editPersistentDataContainer(pdc -> pdc.set(timesKey, PersistentDataType.INTEGER, times + 1));
        write(item, Kind.REFINE, rolls);
    }

    /** 가장 최근에 붙은 세공 옵션을 지운다 */
    void undo(ItemStack item) {
        var rolls = get(item, Kind.REFINE);
        if (!rolls.isEmpty()) write(item, Kind.REFINE, rolls.subList(0, rolls.size() - 1));
    }

    /** 각인: 옵션을 모두 새로 정한다 */
    void engrave(ItemStack item, double luck, RandomGenerator random) { write(item, Kind.ENGRAVE, draw(item, Kind.ENGRAVE, rules(Kind.ENGRAVE).lines(), List.of(), luck, 0, 1, random)); }

    /** 대장장이가 제작한 장비에 붙는 세공 줄 수 */
    private static final int BLESS_LINES = 2;

    /** 대장장이가 제작한 장비의 세공: 품질이 range 안이고 다음 세공 값은 오르지 않는다. 이미 붙은 세공이 더 좋으면 그대로 두고 false */
    boolean bless(ItemStack item, double luck, double[] range, RandomGenerator random) {
        var rolls = draw(item, Kind.REFINE, BLESS_LINES, List.of(), luck, range[0], range[1], random);
        if (quality(get(item, Kind.REFINE)) >= quality(rolls)) return false;
        write(item, Kind.REFINE, rolls);
        return true;
    }

    private static double quality(List<Roll> rolls) { return rolls.stream().mapToDouble(Roll::quality).sum(); }

    /** 새 옵션 lines 줄. 이미 있는 것(have)과 같은 효과는 겹치지 않는다 */
    private List<Roll> draw(ItemStack item, Kind kind, int lines, List<Roll> have, double luck, double from, double to, RandomGenerator random) {
        var effects = new ArrayList<>(pool(kind, item).keySet());
        have.forEach(r -> effects.remove(r.effect()));
        Collections.shuffle(effects, random);
        var out = new ArrayList<Roll>();
        for (var e : effects.subList(0, Math.min(effects.size(), lines)))
            out.add(new Roll(e, from + (to - from) * Math.pow(random.nextDouble(), 2 - Math.clamp(luck, 0, 1))));
        return out;
    }

    private void write(ItemStack item, Kind kind, List<Roll> rolls) {
        var text = rolls.stream().map(r -> r.effect().name() + ":" + String.format(Locale.ROOT, "%.4f", r.quality())).toList();
        item.editPersistentDataContainer(pdc -> pdc.set(keys[kind.ordinal()], PersistentDataType.STRING, String.join(";", text)));
        plugin.weapons().setEnhancement(item, plugin.weapons().enhancement(item)); // 설명을 다시 그린다
    }

    /** 세공과 거듭 세공한 횟수를 from 에서 to 로 옮긴다. to 에 있던 세공은 사라진다 */
    void moveRefine(ItemStack from, ItemStack to) {
        var key = keys[Kind.REFINE.ordinal()];
        var refine = from.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        int times = times(from);
        to.editPersistentDataContainer(pdc -> {
            if (refine == null) pdc.remove(key);
            else pdc.set(key, PersistentDataType.STRING, refine);
            pdc.set(timesKey, PersistentDataType.INTEGER, times);
        });
        from.editPersistentDataContainer(pdc -> {
            pdc.remove(key);
            pdc.remove(timesKey);
        });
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
            out.add(line(kind.display + "  ", Weapons.LABEL).append(line("[" + g.display + "] ", g.color))
                    .append(line(Weapons.effectText(roll.effect(), value(item, kind, roll)), NamedTextColor.WHITE)));
        }
        return out;
    }

    /** 품질 from ~ to 에서 나올 수 있는 옵션과 값의 범위 */
    List<Component> poolLines(ItemStack item, Kind kind, double from, double to) {
        var out = new ArrayList<Component>();
        pool(kind, item).forEach((e, r) -> out.add(line(Weapons.effectText(e, r[0] + (r[1] - r[0]) * from) + " ~ " + Weapons.effectText(e, r[0] + (r[1] - r[0]) * to).replaceAll("^\\D+", ""), NamedTextColor.GRAY)));
        return out;
    }
}
