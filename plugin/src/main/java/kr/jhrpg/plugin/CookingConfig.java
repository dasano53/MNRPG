package kr.jhrpg.plugin;

import kr.jhrpg.plugin.GearConfig.Stats;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** cooking.yml: 음식과 레시피 */
public record CookingConfig(int eatCooldown, Map<String, FoodDef> foods) {
    public record FoodDef(String id, String name, int level, int exp, int amount, double heal, double mana,
                          Stats buff, int minutes, Map<Material, Integer> needs) {
        boolean hasBuff() { return minutes > 0; }
    }

    public static CookingConfig load(FileConfiguration c) {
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
            if (amount < 1) throw new IllegalArgumentException(where + ".amount 는 1 이상");
            foods.put(id, new FoodDef(id, f.getString("name", id), Math.max(1, f.getInt("level", 1)), Math.max(0, f.getInt("exp", 1)), amount,
                    ratio(f, "heal", where), ratio(f, "mana", where), buff, minutes, Collections.unmodifiableMap(needs)));
        }
        return new CookingConfig(Math.max(0, c.getInt("eat-cooldown", 10)), Collections.unmodifiableMap(foods));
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
