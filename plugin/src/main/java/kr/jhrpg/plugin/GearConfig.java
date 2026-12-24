package kr.jhrpg.plugin;

import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.*;

/** gear.yml(방어구·장신구·무기 등급·상점)을 읽은 불변 스냅샷. */
public record GearConfig(Map<String, GearDef> gear, List<Tier> tiers, List<ShopEntry> shop) {

    public enum Slot {
        HEAD("투구"), CHEST("갑옷"), LEGS("각반"), FEET("신발"),
        RING("반지"), NECKLACE("목걸이"), EARRING("귀걸이");

        public final String displayName;

        Slot(String displayName) { this.displayName = displayName; }

        public boolean accessory() { return ordinal() >= RING.ordinal(); }
    }

    /** 장비가 주는 능력치. 합산용으로도 쓴다. */
    public record Stats(double hp, double defense, double attack, double crit) {
        public static final Stats NONE = new Stats(0, 0, 0, 0);

        public Stats plus(Stats o) {
            return new Stats(hp + o.hp, defense + o.defense, attack + o.attack, crit + o.crit);
        }
    }

    /** level: 이 레벨부터 능력치가 붙는다 */
    public record GearDef(String id, String name, Slot slot, Material material, int level, Stats stats) {}

    /** 무기 등급 (낮은 것부터). power: 기본 공격력 배율, core/cores/gold: 바로 아래 등급에서 승급하는 재료 */
    public record Tier(String id, String name, int level, double power, String core, int cores, long gold, int color) {}

    public Tier tier(String id) {
        for (var t : tiers) if (t.id().equals(id)) return t;
        return null;
    }

    /** spec: protect_scroll | skill_card:<등급> | gear:<id> | weapon:<종류> | 바닐라 아이템 */
    public record ShopEntry(String spec, int amount, long price) {}

    public static GearConfig load(FileConfiguration c) {
        var gear = new LinkedHashMap<String, GearDef>();
        var gs = c.getConfigurationSection("gear");
        if (gs != null) for (var id : gs.getKeys(false)) {
            var g = gs.getConfigurationSection(id);
            var where = "gear.yml: gear." + id;
            Slot slot;
            try {
                slot = Slot.valueOf(g.getString("slot", "").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(where + ".slot 잘못됨: " + g.getString("slot"));
            }
            var material = Material.matchMaterial(g.getString("material", ""));
            if (material == null || !material.isItem()) throw new IllegalArgumentException(where + ".material 잘못됨: " + g.getString("material"));
            if (!slot.accessory() && !material.getEquipmentSlot().name().equals(slot.name()))
                throw new IllegalArgumentException(where + ".material 이 " + slot + " 부위 아이템이 아님: " + material);
            gear.put(id, new GearDef(id, g.getString("name", id), slot, material, g.getInt("level", 1), new Stats(
                    g.getDouble("hp"), g.getDouble("defense"), g.getDouble("attack"), g.getDouble("crit"))));
        }

        var tiers = new ArrayList<Tier>();
        var ts = c.getConfigurationSection("weapon-tiers");
        if (ts != null) for (var id : ts.getKeys(false)) {
            var t = ts.getConfigurationSection(id);
            var where = "gear.yml: weapon-tiers." + id;
            int color;
            try {
                color = Integer.parseInt(t.getString("color", "#ffaa00").replace("#", ""), 16);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(where + ".color 는 #RRGGBB 형식");
            }
            var tier = new Tier(id, t.getString("name", id), t.getInt("level", 1), t.getDouble("power", 1),
                    t.getString("core", ""), t.getInt("cores"), t.getLong("gold"), color);
            if (tier.power() <= 0) throw new IllegalArgumentException(where + ".power 는 0보다 커야 함");
            if (!tiers.isEmpty() && (tier.core().isEmpty() || tier.cores() < 1)) throw new IllegalArgumentException(where + " 승급 재료(core, cores)가 없음");
            tiers.add(tier);
        }
        if (tiers.isEmpty()) tiers.add(new Tier("novice", "견습", 1, 1, "", 0, 0, 0xFFAA00));

        var shop = new ArrayList<ShopEntry>();
        for (var m : c.getMapList("shop")) {
            var spec = String.valueOf(m.get("item"));
            var price = m.get("price") instanceof Number n ? n.longValue() : -1;
            if (price < 0) throw new IllegalArgumentException("gear.yml: shop " + spec + " 의 price 가 없음");
            var amount = m.get("amount") instanceof Number n ? n.intValue() : 1;
            validate(spec, gear);
            shop.add(new ShopEntry(spec, amount, price));
        }
        if (shop.size() > 45) throw new IllegalArgumentException("gear.yml: shop 은 45개까지");
        return new GearConfig(Collections.unmodifiableMap(gear), List.copyOf(tiers), List.copyOf(shop));
    }

    private static void validate(String spec, Map<String, GearDef> gear) {
        var where = "gear.yml: shop item " + spec;
        if (spec.equals("protect_scroll") || spec.equals("enhance_stone")) return;
        if (spec.startsWith("skill_card:")) {
            try {
                RpgConfig.Grade.valueOf(spec.substring(11));
                return;
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(where + " 등급 잘못됨");
            }
        }
        if (spec.startsWith("gear:")) {
            if (!gear.containsKey(spec.substring(5))) throw new IllegalArgumentException(where + " 없는 장비");
            return;
        }
        if (spec.startsWith("weapon:")) {
            try {
                kr.jhrpg.core.WeaponType.valueOf(spec.substring(7));
                return;
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(where + " 없는 무기 종류");
            }
        }
        var m = Material.matchMaterial(spec);
        if (m == null || !m.isItem()) throw new IllegalArgumentException(where + " 알 수 없는 아이템");
    }
}
