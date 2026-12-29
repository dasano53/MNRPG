package kr.jhrpg.plugin;

import kr.jhrpg.plugin.GearConfig.Stats;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** cooking.yml: 음식과 레시피, 약초. herbMinutes: 원래 버프가 없는 음식에 약초를 넣었을 때 이어지는 시간(분) */
public record CookingConfig(int eatCooldown, Map<String, FoodDef> foods, int herbMinutes, Map<String, Herb> herbs, Signature.Rules own) {
    /** 음식 하나에 넣을 수 있는 가장 많은 약초 */
    static final int MAX_STRENGTH = 3;

    /** 약초. id 는 gear.yml 의 materials, blocks: 캐면 나오는 꽃, buff: 음식 하나에 1개 넣을 때 더해지는 능력치 */
    public record Herb(String id, String name, int color, Set<Material> blocks, Stats buff) {}

    /** secret: 이 직업의 비기를 이은 사람에게만 보이고 만들 수 있다 (Masters). 누구나 만드는 음식은 null. look: 그림, maker: 손맛 요리를 정한 사람 (보통 음식은 null) */
    public record FoodDef(String id, String name, int level, int exp, int amount, long price, double heal, double mana,
                          Stats buff, int minutes, Map<Material, Integer> needs, Careers.Career secret, String look, String maker) {
        boolean hasBuff() { return minutes > 0; }
    }

    /** 음식 id 로 찾는다. 손맛 요리의 id 에는 배합이 모두 들어 있다. 없으면 null */
    FoodDef food(String id) { return Signature.owned(id) ? Signature.food(id, this) : foods.get(id); }

    public static CookingConfig load(FileConfiguration c, GearConfig gears) {
        var foods = new LinkedHashMap<String, FoodDef>();
        var all = c.getConfigurationSection("foods");
        if (all != null) for (var id : all.getKeys(false)) {
            var where = "cooking.yml: foods." + id;
            var f = all.getConfigurationSection(id);
            if (f == null || !id.matches("[a-z0-9_]+")) throw new IllegalArgumentException(where + " 형식 잘못됨");
            var needs = new LinkedHashMap<Material, Integer>();
            var ns = f.getConfigurationSection("needs");
            if (ns != null) for (var name : ns.getKeys(false)) {
                var m = Material.matchMaterial(name);
                int n = ns.getInt(name);
                if (m == null || !m.isItem() || n < 1) throw new IllegalArgumentException(where + ".needs 잘못됨: " + name);
                needs.put(m, n);
            }
            if (needs.isEmpty()) throw new IllegalArgumentException(where + ".needs 가 없음");
            var buff = stats(f.getConfigurationSection("buff"));
            int minutes = f.getInt("minutes", 0), amount = f.getInt("amount", 1);
            if (buff.equals(Stats.NONE) != (minutes <= 0)) throw new IllegalArgumentException(where + ": buff 와 minutes 는 함께 있어야 함");
            Careers.Career secret;
            try {
                secret = f.contains("secret") ? Careers.Career.valueOf(f.getString("secret")) : null;
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(where + ".secret 없는 직업: " + f.getString("secret"));
            }
            if (amount < 1) throw new IllegalArgumentException(where + ".amount 는 1 이상");
            foods.put(id, new FoodDef(id, f.getString("name", id), Math.max(1, f.getInt("level", 1)), Math.max(0, f.getInt("exp", 1)), amount, Math.max(0, f.getLong("price")),
                    ratio(f, "heal", where), ratio(f, "mana", where), buff, minutes, Collections.unmodifiableMap(needs), secret, id, null));
        }
        var herbs = new LinkedHashMap<String, Herb>();
        var hs = c.getConfigurationSection("herbs");
        if (hs != null) for (var id : hs.getKeys(false)) {
            var where = "cooking.yml: herbs." + id;
            var part = gears.parts().get(id);
            if (part == null) throw new IllegalArgumentException(where + ": gear.yml 의 materials 에 없는 재료");
            var blocks = EnumSet.noneOf(Material.class);
            for (var name : hs.getStringList(id + ".blocks")) {
                var m = Material.matchMaterial(name);
                if (m == null || !m.isBlock()) throw new IllegalArgumentException(where + ".blocks 잘못됨: " + name);
                blocks.add(m);
            }
            var buff = stats(hs.getConfigurationSection(id + ".buff"));
            if (blocks.isEmpty() || buff.equals(Stats.NONE)) throw new IllegalArgumentException(where + ": blocks 와 buff 가 있어야 함");
            herbs.put(id, new Herb(id, part.name(), part.color(), blocks, buff));
        }
        return new CookingConfig(Math.max(0, c.getInt("eat-cooldown", 10)), Collections.unmodifiableMap(foods),
                Math.max(1, c.getInt("herb-minutes", 5)), Collections.unmodifiableMap(herbs), Signature.Rules.load(c.getConfigurationSection("own")));
    }

    private static Stats stats(ConfigurationSection s) {
        return s == null ? Stats.NONE : new Stats(s.getDouble("hp"), s.getDouble("defense"), s.getDouble("attack"), s.getDouble("crit"));
    }

    private static double ratio(ConfigurationSection s, String key, String where) {
        double v = s.getDouble(key);
        if (v < 0 || v > 1) throw new IllegalArgumentException(where + "." + key + " 는 0~1");
        return v;
    }
}
