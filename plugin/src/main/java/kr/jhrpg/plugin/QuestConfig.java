package kr.jhrpg.plugin;

import kr.jhrpg.core.Repeat;
import kr.jhrpg.plugin.DungeonConfig.Rewards;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.*;

/** quests.yml 을 읽은 불변 스냅샷. 다른 설정(몬스터·던전·장비) id 를 확인해야 해서 그것들을 받은 뒤 읽는다. */
public record QuestConfig(Map<String, QuestDef> quests, String speaker, Map<String, Person> people, List<Chapter> chapters, List<String> steps, Map<String, List<Murmur>> murmurs) {

    /** DAILY: 일일 의뢰 완료하기. ARM: 무기를 하나 갖기 (이야기에서만) */
    public enum Type { ARM, KILL, LEVEL, DUNGEON, FIND, MEET, MINE, FISH, HARVEST, LIVESTOCK, COOK, HERB, ENHANCE, REFINE, PROMOTE, AWAKEN, DAILY }

    /** target 이 이것이면 종류를 가리지 않는다 */
    static final String ANY = "any";

    /** 이야기 한 장. no 는 1부터 */
    public record Chapter(int no, String name, List<String> fields, String dungeon, List<String> steps, List<String> intro, List<String> outro) {}

    /** 이야기 인물. 외형은 id 로 찾는다 (tools/gen_npc.py). camp: 곁에 모닥불과 짐을 둔다. before, after: 이야기가 닿기 전과 그 장이 끝난 뒤의 말 */
    public record Person(String id, String name, String title, int x, int z, float yaw, boolean camp, List<String> before, List<String> after) {}

    /** 지나가는 말. 이야기가 from 장에서 to 장 사이인 사람에게만 한다 (모두 끝냈으면 마지막 장 다음 번호) */
    public record Murmur(int from, int to, String say) {}

    /** 이야기에서 이어지는 의뢰인지 (게시판에는 나오지 않는다) */
    boolean story(QuestDef q) { return steps.contains(q.id()); }

    Chapter chapterOf(String quest) { return chapters.stream().filter(c -> c.steps().contains(quest)).findFirst().orElseThrow(); }

    /** 끝낸 의뢰를 보고 지금 할 차례를 찾는다. 가장 멀리 간 곳의 다음이라 중간에 의뢰가 늘어도 되돌아가지 않는다 */
    int storyStep(Set<String> done) {
        for (int i = steps.size(); i > 0; i--) if (done.contains(steps.get(i - 1))) return i;
        return 0;
    }

    /** 이 던전의 입구를 찾는 차례. 없으면 -1 */
    int findStep(String dungeon) {
        for (int i = 0; i < steps.size(); i++) {
            var q = quests.get(steps.get(i));
            if (q.type() == Type.FIND && q.target().equals(dungeon)) return i;
        }
        return -1;
    }

    /** job 이 있으면 그 직업만 받는다. 반복하지 않는 것은 승급 의뢰이고, 마치면 승급한다. jobExp: 보상으로 주는 직업 경험치. meet: 찾아간 인물이 대화 창에서 하는 말 (MEET 만) */
    public record QuestDef(String id, String name, String desc, Type type, String target, int amount,
                           List<String> requires, int minLevel, int maxLevel, Repeat repeat, Rewards rewards, List<String> talk, List<String> meet,
                           Careers.Career job, int jobLevel, int jobMaxLevel, int jobExp) {
        boolean repeats() { return repeat != Repeat.NONE; }

        boolean promotes() { return job != null && !repeats(); }
    }

    public static QuestConfig load(FileConfiguration c, DungeonConfig dungeons, GearConfig gears, CookingConfig cooking) {
        var people = new LinkedHashMap<String, Person>();
        var ps = c.getConfigurationSection("story.people");
        if (ps != null) for (var id : ps.getKeys(false)) {
            var q = ps.getConfigurationSection(id);
            for (var k : List.of("before", "after")) if (q.getStringList(k).isEmpty()) throw new IllegalArgumentException("quests.yml: story.people." + id + "." + k + " 가 비었음");
            people.put(id, new Person(id, q.getString("name", id), q.getString("title", ""), q.getInt("x"), q.getInt("z"), (float) q.getDouble("yaw"), q.getBoolean("camp"),
                    List.copyOf(q.getStringList("before")), List.copyOf(q.getStringList("after"))));
        }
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
                case FIND -> {
                    if (target == null || !dungeons.dungeons().containsKey(target))
                        throw new IllegalArgumentException(where + ".target 없는 던전: " + target);
                }
                case MEET -> {
                    if (target == null || !people.containsKey(target)) throw new IllegalArgumentException(where + ".target 없는 인물: " + target);
                    if (q.getStringList("meet").isEmpty()) throw new IllegalArgumentException(where + ".meet 가 비었음");
                }
                case PROMOTE -> {
                    if (target == null) target = ANY;
                    var tier = target;
                    if (!tier.equals(ANY) && gears.tiers().stream().noneMatch(t -> t.id().equals(tier)))
                        throw new IllegalArgumentException(where + ".target 없는 등급: " + target);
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
                    List.copyOf(q.getStringList("requires")), minLevel, maxLevel, repeat, rewards, List.copyOf(q.getStringList("talk")), List.copyOf(q.getStringList("meet")), job, q.getInt("job-level", 1),
                    q.getInt("job-max-level", Integer.MAX_VALUE), Math.max(0, q.getInt("rewards.job-exp"))));
        }
        for (var q : quests.values()) {
            for (var r : q.requires()) {
                if (!quests.containsKey(r)) throw new IllegalArgumentException("quests.yml: quests." + q.id() + ".requires 없는 의뢰: " + r);
            }
        }
        var chapters = new ArrayList<Chapter>();
        var steps = new ArrayList<String>();
        for (var m : c.getMapList("story.chapters")) {
            var ch = new Chapter(chapters.size() + 1, String.valueOf(m.get("name")), strings(m.get("fields")), String.valueOf(m.get("dungeon")),
                    strings(m.get("steps")), strings(m.get("intro")), strings(m.get("outro")));
            var where = "quests.yml: story " + ch.no() + "장";
            for (var f : ch.fields()) if (!dungeons.fields().containsKey(f)) throw new IllegalArgumentException(where + " fields 에 없는 사냥터: " + f);
            if (!dungeons.dungeons().containsKey(ch.dungeon())) throw new IllegalArgumentException(where + " dungeon 에 없는 던전: " + ch.dungeon());
            if (ch.steps().isEmpty()) throw new IllegalArgumentException(where + " steps 가 비었음");
            if (ch.steps().size() > Book.STEPS) throw new IllegalArgumentException(where + " steps 는 " + Book.STEPS + "개까지 (모험 일지의 칸)");
            for (var s : ch.steps()) {
                if (!quests.containsKey(s) || quests.get(s).repeats()) throw new IllegalArgumentException(where + " steps 에 쓸 수 없는 의뢰: " + s);
                if (steps.contains(s)) throw new IllegalArgumentException(where + " steps 에 두 번 나온 의뢰: " + s);
                steps.add(s);
            }
            chapters.add(ch);
        }
        for (var q : quests.values()) {
            if ((q.type() == Type.FIND || q.type() == Type.MEET || q.type() == Type.ARM) && !steps.contains(q.id())) throw new IllegalArgumentException("quests.yml: quests." + q.id() + " find, meet, arm 의뢰는 story 의 steps 에 있어야 함");
        }
        return new QuestConfig(Collections.unmodifiableMap(quests), c.getString("story.speaker", ""), Collections.unmodifiableMap(people), List.copyOf(chapters), List.copyOf(steps), murmurs(c, people.keySet(), chapters.size() + 1));
    }

    private static Map<String, List<Murmur>> murmurs(FileConfiguration c, Set<String> people, int last) {
        var out = new HashMap<String, List<Murmur>>();
        var ms = c.getConfigurationSection("story.murmurs");
        if (ms != null) for (var who : ms.getKeys(false)) {
            var where = "quests.yml: story.murmurs." + who;
            if (!people.contains(who) && Arrays.stream(Town.Role.values()).noneMatch(r -> r.name().toLowerCase(Locale.ROOT).equals(who))) throw new IllegalArgumentException(where + " 는 없는 사람");
            var list = new ArrayList<Murmur>();
            for (var o : ms.getList(who, List.of())) {
                var m = o instanceof Map<?, ?> q ? new Murmur(((Number) q.get("from")).intValue(), ((Number) q.get("to")).intValue(), String.valueOf(q.get("say"))) : new Murmur(1, last, String.valueOf(o));
                if (m.from() < 1 || m.from() > m.to() || m.to() > last) throw new IllegalArgumentException(where + " 의 from, to 는 1 ~ " + last + ": " + m.say());
                list.add(m);
            }
            out.put(who, List.copyOf(list));
        }
        return Collections.unmodifiableMap(out);
    }

    private static List<String> strings(Object list) {
        return list instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of();
    }
}
