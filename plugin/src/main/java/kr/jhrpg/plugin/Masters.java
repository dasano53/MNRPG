package kr.jhrpg.plugin;

import kr.jhrpg.plugin.Careers.Career;
import kr.jhrpg.plugin.QuestConfig.Person;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 숨은 스승: 외딴곳에 사는 네 사람이 자기 직업에서 승급한 사람에게만 수수께끼를 낸다. 답이 되는 물건을 손에 들고 차례로 건네면 비기를 잇는다.
 * 어디에 있는지는 /직업 창의 소문으로만 알 수 있고, 누구나 배울 수 있다. 서버에서 처음 이은 사람은 모두에게 알린다 (Progress).
 * 광부의 비기는 대장장이 솜씨 (Careers.smithLevels), 나머지는 cooking.yml 에 secret 이 적힌 요리다.
 * 저장: 플레이어 PDC jhrpg:secret_<직업> = 푼 수수께끼 수, 비기를 이었으면 LEARNED. 직업을 바꾸면 못 쓰고, 돌아와 다시 승급하면 그대로 쓴다.
 */
final class Masters {
    /** want: 바닐라 아이템, 재료(gear.yml 의 materials) 또는 음식(cooking.yml 의 foods) id */
    record Ask(List<String> say, String want, int amount) {}

    record Master(Career career, Person person, String secret, String rumor, List<Ask> asks, String wrong, String few, List<String> learn) {}

    record MastersConfig(int smithLevels, Map<Career, Master> all) {
        static MastersConfig load(FileConfiguration c, GearConfig gears, CookingConfig cooking, QuestConfig quests) {
            var all = new EnumMap<Career, Master>(Career.class);
            for (var career : Career.values()) {
                var s = c.getConfigurationSection("masters." + career.name());
                if (s == null) continue;
                var where = "careers.yml: masters." + career.name();
                var person = quests.people().get(s.getString("person", ""));
                if (person == null) throw new IllegalArgumentException(where + ".person 이 quests.yml 의 story.people 에 없음");
                var asks = new ArrayList<Ask>();
                for (var a : s.getMapList("asks")) {
                    var ask = new Ask(((List<?>) a.get("say")).stream().map(Object::toString).toList(), String.valueOf(a.get("want")), a.get("amount") instanceof Number n ? n.intValue() : 1);
                    if (!gears.parts().containsKey(ask.want) && !cooking.foods().containsKey(ask.want) && Material.matchMaterial(ask.want) == null) throw new IllegalArgumentException(where + ".asks 없는 물건: " + ask.want);
                    if (ask.say.isEmpty() || ask.amount < 1) throw new IllegalArgumentException(where + ".asks 의 say 와 amount 를 확인하세요");
                    asks.add(ask);
                }
                if (asks.isEmpty() || s.getStringList("learn").isEmpty()) throw new IllegalArgumentException(where + ": asks 와 learn 이 있어야 함");
                all.put(career, new Master(career, person, s.getString("secret", ""), s.getString("rumor", ""), List.copyOf(asks), s.getString("wrong", ""), s.getString("few", ""), List.copyOf(s.getStringList("learn"))));
            }
            return new MastersConfig(Math.max(0, c.getInt("masters.smith-levels")), all);
        }
    }

    private static final int LEARNED = -1;

    private final JhRpgPlugin plugin;

    Masters(JhRpgPlugin plugin) { this.plugin = plugin; }

    private MastersConfig cfg() { return plugin.mastersConfig(); }

    // ── 배운 것 ──

    private NamespacedKey key(Career c) { return new NamespacedKey(plugin, "secret_" + c.name().toLowerCase(Locale.ROOT)); }

    private int step(Player p, Career c) { return p.getPersistentDataContainer().getOrDefault(key(c), PersistentDataType.INTEGER, 0); }

    /** 승급한 자기 직업의 스승에게만 배운다 */
    private boolean worthy(Player p, Career c) { return plugin.careers().career(p) == c && plugin.careers().promoted(p); }

    /** 이 비기를 이었고 지금 쓸 수 있는지 */
    boolean knows(Player p, Career c) { return step(p, c) == LEARNED && worthy(p, c); }

    /** 비기를 하나라도 이은 적이 있는지 (칭호) */
    boolean any(Player p) {
        for (var c : Career.values()) if (step(p, c) == LEARNED) return true;
        return false;
    }

    /** 비기로 더해지는 대장장이 솜씨 */
    int smithLevels(Player p) { return knows(p, Career.MINER) ? cfg().smithLevels : 0; }

    /** /직업 창에 보일 소문이나 이은 비기. 승급하기 전이면 null */
    Component note(Player p) {
        var m = cfg().all.get(plugin.careers().career(p));
        if (m == null || !plugin.careers().promoted(p)) return null;
        return knows(p, m.career) ? line("비기 「" + m.secret + "」  " + effect(m), NamedTextColor.LIGHT_PURPLE)
                : line("소문: " + m.rumor + (step(p, m.career) > 0 ? " (수수께끼 " + step(p, m.career) + "/" + m.asks.size() + ")" : ""), NamedTextColor.AQUA);
    }

    private String effect(Master m) {
        return m.career == Career.MINER ? "강화·세공·각인 솜씨 +" + cfg().smithLevels + "레벨"
                : "요리 창에 " + String.join(", ", plugin.cookingConfig().foods().values().stream().filter(f -> f.secret() == m.career).map(CookingConfig.FoodDef::name).toList()) + " 추가";
    }

    // ── 대화 ──

    /** 이 사람이 스승이고 배울 자격이 있으면 이어서 이야기하고 true. 아니면 Story 가 평소의 말을 한다 */
    boolean talk(Player p, Person who) {
        for (var m : cfg().all.values()) {
            if (!m.person.equals(who)) continue;
            if (!worthy(p, m.career) || step(p, m.career) == LEARNED) return false;
            ask(p, m);
            return true;
        }
        return false;
    }

    private void ask(Player p, Master m) {
        int n = Math.min(step(p, m.career), m.asks.size() - 1); // 수수께끼를 줄여도 마지막 것부터 잇는다
        plugin.story().page(p, m.person, m.asks.get(n).say, 0, "손에 든 것 건네기", pl -> give(pl, m, n));
    }

    private void give(Player p, Master m, int n) {
        if (!worthy(p, m.career) || Math.min(step(p, m.career), m.asks.size() - 1) != n || step(p, m.career) == LEARNED) return; // 창을 띄워 둔 사이에 바뀌었다
        var ask = m.asks.get(n);
        var item = p.getInventory().getItemInMainHand();
        boolean right = matches(item, ask.want);
        if (!right || item.getAmount() < ask.amount) {
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 0.9f);
            plugin.story().page(p, m.person, List.of(right ? m.few : m.wrong), 0, "대화 마치기", pl -> { });
            return;
        }
        item.setAmount(item.getAmount() - ask.amount);
        boolean last = n + 1 == m.asks.size();
        p.getPersistentDataContainer().set(key(m.career), PersistentDataType.INTEGER, last ? LEARNED : n + 1);
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_YES, 0.8f, 1f);
        if (!last) {
            ask(p, m);
            return;
        }
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1f);
        p.spawnParticle(Particle.ENCHANT, p.getLocation().add(0, 1.2, 0), 60, 0.6, 0.8, 0.6, 0.5);
        p.sendMessage(line("[비기] ", NamedTextColor.LIGHT_PURPLE).append(line("「" + m.secret + "」을(를) 이었습니다. " + effect(m), NamedTextColor.WHITE)));
        plugin.progress().onSecret(p, m);
        plugin.story().page(p, m.person, m.learn, 0, "대화 마치기", pl -> { });
    }

    private boolean matches(ItemStack item, String want) {
        if (item.isEmpty()) return false;
        if (plugin.gearConfig().parts().containsKey(want)) return plugin.weapons().isPart(item, want);
        if (plugin.cookingConfig().foods().containsKey(want)) {
            var meal = plugin.cooking().meal(item);
            return meal != null && meal.food().id().equals(want);
        }
        return item.isSimilar(ItemStack.of(Material.matchMaterial(want))); // 이름이 붙거나 꾸며진 아이템은 받지 않는다
    }
}
