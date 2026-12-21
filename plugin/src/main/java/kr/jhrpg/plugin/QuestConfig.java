package kr.jhrpg.plugin;

import kr.jhrpg.plugin.DungeonConfig.Rewards;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.*;

/** quests.yml 을 읽은 불변 스냅샷. 다른 설정(몬스터·던전·장비) id 를 확인해야 해서 그것들을 받은 뒤 읽는다. */
public record QuestConfig(Map<String, QuestDef> quests) {

    public enum Type { KILL, LEVEL, DUNGEON }

    public record QuestDef(String id, String name, String desc, Type type, String target, int amount,
                           List<String> requires, int minLevel, boolean daily, Rewards rewards) {}

    public static QuestConfig load(FileConfiguration c, DungeonConfig dungeons, Set<String> gearIds) {
        var quests = new LinkedHashMap<String, QuestDef>();
        var qs = c.getConfigurationSection("quests");
        if (qs != null) for (var id : qs.getKeys(false)) {
            var q = qs.getConfigurationSection(id);
            var where = "quests.yml: quests." + id;
            Type type;
            try {
                type = Type.valueOf(q.getString("type", "").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(where + ".type 잘못됨 (kill | level | dungeon)");
            }
            var target = q.getString("target");
            switch (type) {
                case KILL -> {
                    if (target == null || !(target.equals("any") || dungeons.mobs().containsKey(target)))
                        throw new IllegalArgumentException(where + ".target 없는 몬스터: " + target);
                }
                case DUNGEON -> {
                    if (target == null || !dungeons.dungeons().containsKey(target))
                        throw new IllegalArgumentException(where + ".target 없는 던전: " + target);
                }
                case LEVEL -> target = null;
            }
            int amount = q.getInt("amount", 1);
            if (amount <= 0) throw new IllegalArgumentException(where + ".amount 는 1 이상");
            var rewards = new Rewards(q.getLong("rewards.gold"), q.getLong("rewards.exp"),
                    DungeonConfig.drops(q.getMapList("rewards.drops"), where + ".rewards.drops", gearIds));
            quests.put(id, new QuestDef(id, q.getString("name", id), q.getString("desc", ""), type, target, amount,
                    List.copyOf(q.getStringList("requires")), q.getInt("min-level", 1), q.getBoolean("daily"), rewards));
        }
        for (var q : quests.values()) {
            for (var r : q.requires()) {
                if (!quests.containsKey(r)) throw new IllegalArgumentException("quests.yml: quests." + q.id() + ".requires 없는 의뢰: " + r);
            }
        }
        return new QuestConfig(Collections.unmodifiableMap(quests));
    }
}
