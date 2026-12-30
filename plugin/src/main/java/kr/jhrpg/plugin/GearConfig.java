package kr.jhrpg.plugin;

import kr.jhrpg.core.WeaponType;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.*;

/** gear.yml(방어구·장신구·무기 등급·상점)을 읽은 불변 스냅샷. */
public record GearConfig(Map<String, GearDef> gear, Map<String, Part> parts, List<Tier> tiers, Awakening awakening, Map<Goods, List<List<ShopEntry>>> shop, Map<String, Map<Integer, Stats>> sets, Map<String, Raw> raws) {
    /** 장비 계승에 쓰는 재료 id */
    static final String INHERIT_STONE = "inherit_stone";

    /** 제작 무기의 각성. n 단계로 갈 때 cost 와 gold 가 n 배로 든다. max 0 이면 각성이 없다 */
    public record Awakening(int max, int level, double power, Map<String, Integer> cost, long gold) {}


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

    /** level: 이 레벨부터 능력치가 붙는다. tier: 장비 등급 (없으면 null). look: 방어구의 입은 모습(리소스팩 equipment/<look>), 없으면 바닐라 모습 */
    public record GearDef(String id, String name, Slot slot, Material material, int level, Stats stats, Tier tier, String look) {}

    /** 승급·제작·세공 재료와 잡템. from: 얻는 곳, use: 쓰임새 설명, price: 상인에게 파는 값 (0 이면 팔 수 없다), item: 마크 아이템을 그대로 쓰는 재료(가죽)면 그것, 아니면 null */
    public record Part(String id, String name, String from, String use, int color, long price, Material item) {}

    /** 원재료로 처음부터 만드는 값 */
    public record Raw(Map<Material, Integer> needs, long gold) {}

    /** 승급·제작에 쓰이는 재료인가 */
    public boolean craftable(String part) {
        if (awakening.cost().containsKey(part)) return true;
        for (var t : tiers) if (t.cost().containsKey(part)) return true;
        for (var g : gear.values()) if (g.tier() != null && g.tier().cost().containsKey(part)) return true;
        return false;
    }

    /**
     * 무기 등급 (낮은 것부터). power: 기본 공격력 배율, cost(재료 id → 개수)/gold: 바로 아래 등급에서 올라올 때 드는 것.
     * craft: 강화 창에서 승급할 수 없고 제작 창에서만 만드는 최종 등급. names: 이 등급에서만 다르게 부르는 무기 이름
     */
    public record Tier(String id, String name, int level, double power, Map<String, Integer> cost, long gold, int color,
                       boolean craft, Map<WeaponType, String> names) {
        public String weaponName(WeaponType type) { return name + " " + names.getOrDefault(type, type.displayName); }
    }

    /** 방어구·장신구의 다음 등급 (같은 부위), 없거나 드는 재료가 정해지지 않았으면 null */
    public GearDef next(GearDef def) {
        int i = def.tier() == null ? tiers.size() : tiers.indexOf(tier(def.tier().id())) + 1;
        if (i >= tiers.size()) return null;
        for (var g : gear.values())
            if (g.slot() == def.slot() && g.tier() != null && g.tier().id().equals(tiers.get(i).id())) return g.tier().cost().isEmpty() ? null : g;
        return null;
    }

    public Tier tier(String id) {
        for (var t : tiers) if (t.id().equals(id)) return t;
        return null;
    }

    /** 상점의 갈래 */
    public enum Goods {
        GEAR("장비", "가장 낮은 등급의 무기·방어구·장신구"), UPGRADE("강화", "강화와 세공에 쓰는 것, 권능 카드"),
        FARM("농사", "씨앗과, 내 땅에서 기를 가축"), LIFE("생활", "생활 직업의 도구와 요리 재료");

        /** 갈래마다 줄 수, 한 줄의 칸 수 (tools/gen_gui.py 의 shop) */
        static final int ROWS = 3, COLS = 9;
        final String display, tip;

        Goods(String display, String tip) {
            this.display = display;
            this.tip = tip;
        }
    }

    /** spec: protect_scroll | skill_card:<등급> | gear:<id> | weapon:<종류> | 바닐라 아이템 */
    public record ShopEntry(String spec, int amount, long price) {}

    public static GearConfig load(FileConfiguration c) {
        var parts = new LinkedHashMap<String, Part>();
        var ps = c.getConfigurationSection("materials");
        if (ps != null) for (var id : ps.getKeys(false))
            parts.put(id, new Part(id, ps.getString(id + ".name", id), ps.getString(id + ".from", ""),
                    ps.getString(id + ".use", "장비 승급(/강화)과 제작(/제작)에 쓰는 재료."), color(ps.getString(id + ".color"), "gear.yml: materials." + id), Math.max(0, ps.getLong(id + ".price")), item(ps.getString(id + ".item"), id)));

        for (var kind : Rolls.Kind.values())
            if (!parts.containsKey(kind.stone)) throw new IllegalArgumentException("gear.yml: materials." + kind.stone + " 없음 (" + kind.display + "에 쓰는 재료)");

        if (!parts.containsKey(INHERIT_STONE)) throw new IllegalArgumentException("gear.yml: materials." + INHERIT_STONE + " 없음 (장비 계승에 쓰는 재료)");

        var tiers = new ArrayList<Tier>();
        var ts = c.getConfigurationSection("weapon-tiers");
        if (ts != null) for (var id : ts.getKeys(false)) {
            var t = ts.getConfigurationSection(id);
            var where = "gear.yml: weapon-tiers." + id;
            var cost = cost(t, parts, where);
            var names = new EnumMap<WeaponType, String>(WeaponType.class);
            var ns = t.getConfigurationSection("names");
            if (ns != null) for (var type : ns.getKeys(false)) {
                try {
                    names.put(WeaponType.valueOf(type), ns.getString(type));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException(where + ".names 에 없는 무기 종류: " + type);
                }
            }
            var tier = new Tier(id, t.getString("name", id), t.getInt("level", 1), t.getDouble("power", 1),
                    cost, t.getLong("gold"), color(t.getString("color"), where), t.getBoolean("craft"), Collections.unmodifiableMap(names));
            if (tier.power() <= 0) throw new IllegalArgumentException(where + ".power 는 0보다 커야 함");
            if (!tiers.isEmpty() && cost.isEmpty()) throw new IllegalArgumentException(where + " 재료(cost)가 없음");
            if (tiers.isEmpty() && tier.craft()) throw new IllegalArgumentException(where + " 첫 등급은 craft 가 될 수 없음");
            tiers.add(tier);
        }
        if (tiers.isEmpty()) tiers.add(new Tier("novice", "견습", 1, 1, Map.of(), 0, 0xFFAA00, false, Map.of()));

        var armorTiers = gearTiers(c, "armor-costs", tiers, parts);
        var accessoryTiers = gearTiers(c, "accessory-costs", tiers, parts);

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
            var tierId = g.getString("tier");
            var tier = tierId == null ? null : (slot.accessory() ? accessoryTiers : armorTiers).get(tierId);
            if (tierId != null && tier == null) throw new IllegalArgumentException(where + ".tier 가 weapon-tiers 에 없음: " + tierId);
            gear.put(id, new GearDef(id, g.getString("name", id), slot, material, g.getInt("level", tier == null ? 1 : tier.level()), new Stats(
                    g.getDouble("hp"), g.getDouble("defense"), g.getDouble("attack"), g.getDouble("crit")), tier, g.getString("look")));
        }

        return new GearConfig(Collections.unmodifiableMap(gear), Collections.unmodifiableMap(parts), List.copyOf(tiers), awakening(c, parts), shop(c, gear), sets(c, armorTiers), raws(c));
    }

    private static Material item(String name, String part) {
        var item = name == null ? null : Material.matchMaterial(name);
        if (name != null && (item == null || !item.isItem())) throw new IllegalArgumentException("gear.yml: materials." + part + ".item 잘못됨: " + name);
        return item;
    }

    /** shop: 갈래마다 줄의 목록, 줄마다 물건의 목록 */
    private static Map<Goods, List<List<ShopEntry>>> shop(FileConfiguration c, Map<String, GearDef> gear) {
        var out = new EnumMap<Goods, List<List<ShopEntry>>>(Goods.class);
        for (var goods : Goods.values()) {
            var where = "gear.yml: shop." + goods.name().toLowerCase(Locale.ROOT);
            var rows = new ArrayList<List<ShopEntry>>();
            for (var line : c.getList("shop." + goods.name().toLowerCase(Locale.ROOT), List.of())) {
                if (!(line instanceof List<?> items) || items.size() > Goods.COLS) throw new IllegalArgumentException(where + " 의 줄은 물건 " + Goods.COLS + "개까지의 목록");
                var row = new ArrayList<ShopEntry>();
                for (var o : items) {
                    if (!(o instanceof Map<?, ?> m)) throw new IllegalArgumentException(where + " 의 물건은 {item, price} 형식");
                    var spec = String.valueOf(m.get("item"));
                    var price = m.get("price") instanceof Number n ? n.longValue() : -1;
                    if (price < 0) throw new IllegalArgumentException(where + " " + spec + " 의 price 가 없음");
                    validate(spec, gear);
                    row.add(new ShopEntry(spec, m.get("amount") instanceof Number n ? n.intValue() : 1, price));
                }
                rows.add(List.copyOf(row));
            }
            if (rows.isEmpty() || rows.size() > Goods.ROWS) throw new IllegalArgumentException(where + " 은 1~" + Goods.ROWS + "줄");
            out.put(goods, List.copyOf(rows));
        }
        return Collections.unmodifiableMap(out);
    }

    /** raw-costs: weapon, accessory, 그 밖은 방어구의 look. 적힌 차례가 등급 줄의 차례다 */
    private static Map<String, Raw> raws(FileConfiguration c) {
        var out = new LinkedHashMap<String, Raw>();
        var rs = c.getConfigurationSection("raw-costs");
        if (rs != null) for (var id : rs.getKeys(false)) {
            var r = rs.getConfigurationSection(id);
            var needs = new LinkedHashMap<Material, Integer>();
            var ns = r.getConfigurationSection("needs");
            if (ns != null) for (var m : ns.getKeys(false)) {
                var item = Material.matchMaterial(m);
                if (item == null || !item.isItem() || ns.getInt(m) < 1) throw new IllegalArgumentException("gear.yml: raw-costs." + id + ".needs 잘못됨: " + m);
                needs.put(item, ns.getInt(m));
            }
            if (needs.isEmpty() || needs.size() > 5) throw new IllegalArgumentException("gear.yml: raw-costs." + id + ".needs 는 1~5가지");
            out.put(id, new Raw(Collections.unmodifiableMap(needs), r.getLong("gold")));
        }
        return Collections.unmodifiableMap(out);
    }

    /** 같은 등급 방어구를 몇 벌 입으면 더 붙는 능력치: 등급 id → 벌 수 → 능력치 */
    private static Map<String, Map<Integer, Stats>> sets(FileConfiguration c, Map<String, Tier> tiers) {
        var out = new LinkedHashMap<String, Map<Integer, Stats>>();
        var ss = c.getConfigurationSection("sets");
        if (ss != null) for (var id : ss.getKeys(false)) {
            if (!tiers.containsKey(id)) throw new IllegalArgumentException("gear.yml: sets." + id + " 는 weapon-tiers 에 없는 등급");
            var steps = new java.util.TreeMap<Integer, Stats>();
            var s = ss.getConfigurationSection(id);
            for (var n : s.getKeys(false)) steps.put(Integer.parseInt(n), new Stats(s.getDouble(n + ".hp"), s.getDouble(n + ".defense"), s.getDouble(n + ".attack"), s.getDouble(n + ".crit")));
            out.put(id, Collections.unmodifiableMap(steps));
        }
        return Collections.unmodifiableMap(out);
    }

    /** 방어구·장신구 등급: 무기 등급과 이름·레벨·색이 같고 드는 재료만 다르다 */
    private static Awakening awakening(FileConfiguration c, Map<String, Part> parts) {
        var a = c.getConfigurationSection("awakening");
        if (a == null) return new Awakening(0, 1, 0, Map.of(), 0);
        return new Awakening(a.getInt("max"), a.getInt("level", 1), a.getDouble("power"), cost(a, parts, "gear.yml: awakening"), a.getLong("gold"));
    }

    private static Map<String, Tier> gearTiers(FileConfiguration c, String key, List<Tier> tiers, Map<String, Part> parts) {
        var out = new LinkedHashMap<String, Tier>();
        for (var t : tiers) {
            var s = c.getConfigurationSection(key + "." + t.id());
            out.put(t.id(), new Tier(t.id(), t.name(), t.level(), 1, s == null ? Map.of() : cost(s, parts, "gear.yml: " + key + "." + t.id()),
                    s == null ? 0 : s.getLong("gold"), t.color(), t.craft(), Map.of()));
        }
        return out;
    }

    /** cost: {재료 id: 개수} */
    private static Map<String, Integer> cost(org.bukkit.configuration.ConfigurationSection s, Map<String, Part> parts, String where) {
        var cost = new LinkedHashMap<String, Integer>();
        var cs = s.getConfigurationSection("cost");
        if (cs != null) for (var part : cs.getKeys(false)) {
            if (!parts.containsKey(part)) throw new IllegalArgumentException(where + ".cost 에 materials 에 없는 재료: " + part);
            if (cs.getInt(part) < 1) throw new IllegalArgumentException(where + ".cost." + part + " 는 1 이상");
            cost.put(part, cs.getInt(part));
        }
        return Collections.unmodifiableMap(cost);
    }

    private static int color(String s, String where) {
        try {
            return Integer.parseInt((s == null ? "#ffaa00" : s).replace("#", ""), 16);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(where + ".color 는 #RRGGBB 형식");
        }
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
                WeaponType.valueOf(spec.substring(7));
                return;
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(where + " 없는 무기 종류");
            }
        }
        var m = Material.matchMaterial(spec);
        if (m == null || !m.isItem()) throw new IllegalArgumentException(where + " 알 수 없는 아이템");
    }
}
