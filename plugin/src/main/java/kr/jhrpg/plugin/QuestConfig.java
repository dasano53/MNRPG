package kr.jhrpg.plugin;

import kr.jhrpg.core.Repeat;
import kr.jhrpg.plugin.DungeonConfig.Rewards;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.*;

/** quests.yml 을 읽은 불변 스냅샷. 다른 설정(몬스터·던전·장비) id 를 확인해야 해서 그것들을 받은 뒤 읽는다. */
public record QuestConfig(Map<String, QuestDef> quests) {

    /** DAILY: 일일 의뢰 완료하기 */
    public enum Type { KILL, LEVEL, DUNGEON, MINE, FISH, HARVEST, LIVESTOCK, COOK, HERB, ENHANCE, REFINE, AWAKEN, DAILY }

    /** target 이 이것이면 종류를 가리지 않는다 */
    static final String ANY = "any";

    /** job 이 있으면 그 직업만 받는다. 반복하지 않는 것은 승급 의뢰이고, 마치면 승급한다. jobExp: 보상으로 주는 직업 경험치 */
    public record QuestDef(String id, String name, String desc, Type type, String target, int amount,
                           List<String> requires, int minLevel, int maxLevel, Repeat repeat, Rewards rewards,
                           Careers.Career job, int jobLevel, int jobMaxLevel, int jobExp) {
        boolean repeats() { return repeat != Repeat.NONE; }

        boolean promotes() { return job != null && !repeats(); }
    }

    public static QuestConfig load(FileConfiguration c, DungeonConfig dungeons, GearConfig gears, CookingConfig cooking) {
        var quests = new LinkedHashMap<String, QuestDef>();
        var qs = c.getConfigurationSection("quests");
        if (qs != null) for (var id : qs.getKeys(false)) {
            var q = qs.getConfigurationSection(id);
            var where = "quests.yml: quests." + id;
            Type type;
            try {
                type = Type.valueOf(q.getString("type", "").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(where + ".type 잘못됨 " + java.util.Arrays.toString(Type.values()).toLowerCase(Locale.ROOT));
            }
            var target = q.getString("target");
            switch (type) {
                case KILL -> {
                    if (target == null || !(target.equals(ANY) || dungeons.mobs().containsKey(target)))
                        throw new IllegalArgumentException(where + ".target 없는 몬스터: " + target);
                }
                case DUNGEON -> {
                    if (target == null || !(target.equals(ANY) || dungeons.dungeons().containsKey(target)))
                        throw new IllegalArgumentException(where + ".target 없는 던전: " + target);
                }
                case COOK -> {
                    if (target == null) target = ANY;
                    if (!target.equals(ANY) && !cooking.foods().containsKey(target)) throw new IllegalArgumentException(where + ".target 없는 음식: " + target);
                }
                default -> target = ANY;
            }
            int amount = q.getInt("amount", 1);
            if (amount <= 0) throw new IllegalArgumentException(where + ".amount 는 1 이상");
            boolean daily = q.getBoolean("daily"), weekly = q.getBoolean("weekly");
            if (daily && weekly) throw new IllegalArgumentException(where + " daily 와 weekly 는 함께 쓸 수 없음");
            var repeat = daily ? Repeat.DAILY : weekly ? Repeat.WEEKLY : Repeat.NONE;
            if (type == Type.LEVEL && repeat != Repeat.NONE) throw new IllegalArgumentException(where + " 레벨 의뢰는 반복할 수 없음");
            int minLevel = q.getInt("min-level", 1), maxLevel = q.getInt("max-level", Integer.MAX_VALUE);
            if (maxLevel < minLevel) throw new IllegalArgumentException(where + ".max-level 이 min-level 보다 작음");
            var rewards = new Rewards(q.getLong("rewards.gold"), q.getLong("rewards.exp"),
                    DungeonConfig.drops(q.getMapList("rewards.drops"), where + ".rewards.drops", gears));
            Careers.Career job = null;
            try {
                if (q.isSet("job")) job = Careers.Career.valueOf(q.getString("job", ""));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(where + ".job 잘못됨 " + java.util.Arrays.toString(Careers.Career.values()));
            }
            if (job == null && q.isSet("rewards.job-exp")) throw new IllegalArgumentException(where + " rewards.job-exp 는 job 이 있는 의뢰에만 쓸 수 있음");
            quests.put(id, new QuestDef(id, q.getString("name", id), q.getString("desc", ""), type, target, amount,
                    List.copyOf(q.getStringList("requires")), minLevel, maxLevel, repeat, rewards, job, q.getInt("job-level", 1),
                    q.getInt("job-max-level", Integer.MAX_VALUE), Math.max(0, q.getInt("rewards.job-exp"))));
        }
        for (var q : quests.values()) {
            for (var r : q.requires()) {
                if (!quests.containsKey(r)) throw new IllegalArgumentException("quests.yml: quests." + q.id() + ".requires 없는 의뢰: " + r);
            }
        }
        return new QuestConfig(Collections.unmodifiableMap(quests));
    }
}
