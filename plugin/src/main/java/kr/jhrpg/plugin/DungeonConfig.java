package kr.jhrpg.plugin;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.EntityType;

import java.util.*;

/** dungeons.yml(던전·사냥터·몬스터)을 읽은 불변 스냅샷. 잘못된 값은 로드할 때 바로 알려준다. */
public record DungeonConfig(Map<String, DungeonDef> dungeons, Map<String, FieldDef> fields, Map<String, MobDef> mobs, CodexRules codex) {

    /** 도감: 일반 몬스터 kills 마리 / 보스 bossKills 번 처치로 완성, 완성 항목마다 hp·attack 보너스 */
    public record CodexRules(int kills, int bossKills, double hp, double attack) {}

    public record MobDef(String id, String name, EntityType type, double hp, double damage, double speed,
                         double scale, String model, int slashColor, BossDef boss, List<Drop> drops) {}

    public record BossDef(double intervalSec, double slamRadius, double slamWindup, double slamDamage,
                          double chargeDistance, double chargeWindup, double chargeDamage,
                          String summonMob, int summonCount,
                          int meteorCount, double meteorRadius, double meteorWindup, double meteorDamage,
                          String fx, double hpPerPlayer, List<Pattern> patterns, Fissure fissure, Ring ring, Swords swords, Gaze gaze, Breath breath, Share share, Map<Pattern, Move> moves, Phase2 phase2) {}

    /** 보스 공격 종류. patterns 에 적은 순서대로 돌아가며 쓴다 */
    public enum Pattern {
        SLAM, CHARGE, METEOR, FISSURE, RING, SWORDS, GAZE, BREATH, SHARE,
        // 여기부터 BossMoves: 이름을 소문자로 쓴 칸에 {size, windup, damage, count} 를 적는다
        LEAP, BLIZZARD, GLACIER, CLEAVE, QUAKE, ROOTS, SEEDS, MIRAGE, FOXFIRE, MOONLIGHT, TAILS,
        WHIRLPOOL, BROADSIDE, ANCHOR, ROLL, BURROW, VENOM, SUNDIAL, STRAFE, SCATTER, COMET,
        SHARDS, TOMBS, SHEAR, STALK, BLINK, SALVO, ECLIPSE, LANCES;

        boolean custom() { return ordinal() >= LEAP.ordinal(); }

        /** 둘 이상 있어야 뜻이 있는 공격. 혼자 싸울 때는 건너뛴다 */
        boolean group() { return this == SHARE || this == SCATTER; }
    }

    /** 전용 공격의 수치. size: 원의 반지름이나 길의 반폭(칸), count: 횟수나 개수 */
    public record Move(double size, double windup, double damage, int count) {}

    /** 앞으로 달려 나가는 균열. width 는 길 가운데에서 가장자리까지 */
    public record Fissure(double length, double width, double windup, double damage) {}

    /** 고리 모양 불기둥. 반지름의 절반 안쪽은 안전하다 */
    public record Ring(double radius, double windup, double damage) {}

    /** 발밑으로 떨어지는 검 */
    public record Swords(int count, double radius, double windup, double damage) {}

    /** 노려보기: 터지는 순간 보스 쪽을 보고 있는 사람이 맞는다. 거리와 상관없다 */
    public record Gaze(double windup, double damage) {}

    /** 앞쪽을 왼쪽에서 오른쪽으로 쓸고 가는 불숨. 옆이나 뒤로 돌면 피한다 */
    public record Breath(double length, double windup, double damage) {}

    /** 낙인: 한 사람을 따라다니는 원. 넷(사람이 적으면 모두)이 모이면 damage 씩, 덜 모이면 그만큼 나눠 더 아프게 맞는다 */
    public record Share(double radius, double windup, double damage) {}

    /** 체력 비율이 at 이하가 되면 model 로 갈아입고 공격이 강해진다. text: 그때 보스 이름 뒤에 붙일 말 (없으면 기본 문구) */
    public record Phase2(String model, double at, String text) {}

    /** 던전 테마: 보상 상자 모양(items/chest/<이름>_*)과 빛깔 */
    public enum Theme {
        ASH(0xffb27a), FROST(0x8fe6ff), EMBER(0xff7a2a), MOSS(0x7be05a), MOON(0xffb8dc), TIDE(0x7ff0ea), SUN(0xffc44a), DRAGON(0xff5a3c);

        public final int color;

        Theme(int color) { this.color = color; }
    }

    public record WaveEntry(String mob, int count) {}

    /** item: protect_scroll | skill_card(grade) | gear(id) | core(id: 재료) */
    public record Drop(String item, RpgConfig.Grade grade, String id, int amount, double chance) {}

    public record Rewards(long gold, long exp, List<Drop> drops) {}

    /** raid: 파티가 아니어도 누구나 합류하는 토벌 */
    public record DungeonDef(String id, String name, boolean raid, int minLevel, int arenaX, int arenaRadius, Theme theme,
                             List<List<WaveEntry>> waves, String boss, Rewards rewards) {}

    public record FieldSpawn(String mob, int weight) {}

    /** 사냥터: 본 월드의 원형 구역. 플레이어가 근처에 있으면 max-mobs 까지 respawn 초마다 한 마리씩 채운다. */
    public record FieldDef(String id, String name, String world, int x, int z, int radius, int level,
                           int maxMobs, double respawnSec, List<FieldSpawn> spawns, List<Drop> drops) {
        public int totalWeight() { return spawns.stream().mapToInt(FieldSpawn::weight).sum(); }
    }

    public static DungeonConfig load(FileConfiguration c, GearConfig gears) {
        var mobs = new LinkedHashMap<String, MobDef>();
        var ms = section(c, "mobs");
        for (var id : ms.getKeys(false)) {
            var m = ms.getConfigurationSection(id);
            var where = "dungeons.yml: mobs." + id;
            EntityType type;
            try {
                type = EntityType.valueOf(m.getString("type", "ZOMBIE").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException(where + ".type 잘못됨: " + m.getString("type"));
            }
            if (!type.isAlive() || !type.isSpawnable()) throw new IllegalArgumentException(where + ".type 은 소환 가능한 생명체여야 함");
            BossDef boss = null;
            var b = m.getConfigurationSection("boss");
            if (b != null) {
                boss = new BossDef(b.getDouble("pattern-interval", 6),
                        b.getDouble("slam.radius", 5), b.getDouble("slam.windup", 1.2), b.getDouble("slam.damage", 10),
                        b.getDouble("charge.distance", 10), b.getDouble("charge.windup", 0.8), b.getDouble("charge.damage", 8),
                        b.getString("summon.mob"), b.getInt("summon.count", 0),
                        b.getInt("meteor.count", 0), b.getDouble("meteor.radius", 2.5),
                        b.getDouble("meteor.windup", 1.4), b.getDouble("meteor.damage", 8),
                        b.getString("fx", "ember"), Math.max(0, b.getDouble("hp-per-player", 0)), patterns(b, where),
                        new Fissure(b.getDouble("fissure.length", 14), b.getDouble("fissure.width", 1.6),
                                b.getDouble("fissure.windup", 1.1), b.getDouble("fissure.damage", 10)),
                        new Ring(b.getDouble("ring.radius", 9), b.getDouble("ring.windup", 1.3), b.getDouble("ring.damage", 10)),
                        new Swords(b.getInt("swords.count", 4), b.getDouble("swords.radius", 2.4),
                                b.getDouble("swords.windup", 1.5), b.getDouble("swords.damage", 10)),
                        new Gaze(b.getDouble("gaze.windup", 2.2), b.getDouble("gaze.damage", 10)),
                        new Breath(b.getDouble("breath.length", 16), b.getDouble("breath.windup", 1.4), b.getDouble("breath.damage", 10)),
                        new Share(b.getDouble("share.radius", 4), b.getDouble("share.windup", 3), b.getDouble("share.damage", 10)),
                        moves(b, where),
                        b.getString("phase2.model") == null ? null : new Phase2(b.getString("phase2.model"), b.getDouble("phase2.at", 0.5), b.getString("phase2.text")));
            }
            if (boss == null && m.getDouble("hp", 20) > Mobs.MAX_HP) throw new IllegalArgumentException(where + ".hp 는 1024 이하 (마인크래프트 체력 상한. 보스만 넘길 수 있음)");
            mobs.put(id, new MobDef(id, m.getString("name", id), type, positive(m, "hp", 20, where),
                    m.getDouble("damage", 2), m.getDouble("speed", 0.25), m.getDouble("scale", 1),
                    m.getString("model"), color(m.getString("slash", "#dfe6ee"), where + ".slash"), boss, drops(m.getMapList("drops"), where + ".drops", gears)));
        }
        for (var mob : mobs.values()) {
            if (mob.boss() != null && mob.boss().summonMob() != null && !mobs.containsKey(mob.boss().summonMob()))
                throw new IllegalArgumentException("dungeons.yml: mobs." + mob.id() + ".boss.summon.mob 없는 몬스터: " + mob.boss().summonMob());
        }

        var dungeons = new LinkedHashMap<String, DungeonDef>();
        var ds = section(c, "dungeons");
        for (var id : ds.getKeys(false)) {
            var d = ds.getConfigurationSection(id);
            var where = "dungeons.yml: dungeons." + id;
            var waves = new ArrayList<List<WaveEntry>>();
            for (var wave : d.getList("waves", List.of())) {
                var entries = new ArrayList<WaveEntry>();
                for (var e : (List<?>) wave) {
                    var pair = (List<?>) e;
                    var mob = pair.get(0).toString();
                    if (!mobs.containsKey(mob)) throw new IllegalArgumentException(where + ".waves 에 없는 몬스터: " + mob);
                    entries.add(new WaveEntry(mob, Integer.parseInt(pair.get(1).toString())));
                }
                waves.add(List.copyOf(entries));
            }
            if (waves.isEmpty()) throw new IllegalArgumentException(where + ".waves 가 비어 있음 (보스 앞 싸움터에 나올 몬스터)");
            var boss = d.getString("boss");
            if (boss == null || !mobs.containsKey(boss)) throw new IllegalArgumentException(where + ".boss 없는 몬스터: " + boss);
            if (mobs.get(boss).boss() == null) throw new IllegalArgumentException(where + ".boss 몬스터에 boss: 설정이 없음");

            Theme theme;
            try {
                theme = Theme.valueOf(d.getString("theme", "ash").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException(where + ".theme 잘못됨: " + d.getString("theme") + " (가능: " + Arrays.toString(Theme.values()) + ")");
            }
            int radius = d.getInt("arena-radius", 16);
            if (radius < 12 || radius > 32) throw new IllegalArgumentException(where + ".arena-radius 는 12~32");

            var drops = drops(d.getMapList("rewards.drops"), where + ".rewards.drops", gears);
            dungeons.put(id, new DungeonDef(id, d.getString("name", id), d.getBoolean("raid"), d.getInt("min-level", 1), d.getInt("arena-x", 0), radius, theme,
                    List.copyOf(waves), boss,
                    new Rewards(d.getLong("rewards.gold"), d.getLong("rewards.exp"), drops)));
        }

        var fields = new LinkedHashMap<String, FieldDef>();
        var fs = c.getConfigurationSection("fields"); // 사냥터는 없어도 된다
        if (fs != null) for (var id : fs.getKeys(false)) {
            var f = fs.getConfigurationSection(id);
            var where = "dungeons.yml: fields." + id;
            var spawns = new ArrayList<FieldSpawn>();
            for (var e : f.getList("spawns", List.of())) {
                var pair = (List<?>) e;
                var mob = pair.get(0).toString();
                if (!mobs.containsKey(mob)) throw new IllegalArgumentException(where + ".spawns 에 없는 몬스터: " + mob);
                if (mobs.get(mob).boss() != null) throw new IllegalArgumentException(where + ".spawns 에 보스는 넣을 수 없음: " + mob);
                spawns.add(new FieldSpawn(mob, pair.size() > 1 ? Integer.parseInt(pair.get(1).toString()) : 1));
            }
            if (spawns.isEmpty()) throw new IllegalArgumentException(where + ".spawns 가 비어 있음");
            fields.put(id, new FieldDef(id, f.getString("name", id), f.getString("world", "world"),
                    f.getInt("x"), f.getInt("z"), (int) positive(f, "radius", 24, where), f.getInt("level", 1),
                    (int) positive(f, "max-mobs", 8, where), positive(f, "respawn", 4, where),
                    List.copyOf(spawns), drops(f.getMapList("drops"), where + ".drops", gears)));
        }
        var cx = new CodexRules(Math.max(1, c.getInt("codex.kills", 30)), Math.max(1, c.getInt("codex.boss-kills", 1)),
                c.getDouble("codex.bonus.hp", 1), c.getDouble("codex.bonus.attack", 0.005));
        return new DungeonConfig(Collections.unmodifiableMap(dungeons), Collections.unmodifiableMap(fields),
                Collections.unmodifiableMap(mobs), cx);
    }

    private static int color(String hex, String where) {
        if (!hex.matches("#[0-9a-fA-F]{6}")) throw new IllegalArgumentException(where + " 는 #RRGGBB 형식: " + hex);
        return Integer.parseInt(hex.substring(1), 16);
    }

    /** patterns 를 적지 않으면 강타 → 돌진 (→ 낙하: meteor.count 가 있을 때) */
    private static List<Pattern> patterns(ConfigurationSection b, String where) {
        var names = b.getStringList("patterns");
        if (names.isEmpty()) {
            return b.getInt("meteor.count", 0) > 0 ? List.of(Pattern.SLAM, Pattern.CHARGE, Pattern.METEOR) : List.of(Pattern.SLAM, Pattern.CHARGE);
        }
        try {
            return names.stream().map(n -> Pattern.valueOf(n.toUpperCase(Locale.ROOT))).toList();
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(where + ".boss.patterns 잘못됨: " + names + " (가능: " + Arrays.toString(Pattern.values()) + ")");
        }
    }

    /** patterns 에 적은 전용 공격은 수치도 꼭 적어야 한다 */
    private static Map<Pattern, Move> moves(ConfigurationSection b, String where) {
        var moves = new EnumMap<Pattern, Move>(Pattern.class);
        for (var p : patterns(b, where)) {
            if (!p.custom()) continue;
            var key = p.name().toLowerCase(Locale.ROOT);
            var s = b.getConfigurationSection(key);
            if (s == null) throw new IllegalArgumentException(where + ".boss." + key + " 가 없음 (patterns 에 적은 공격)");
            var at = where + ".boss." + key;
            moves.put(p, new Move(positive(s, "size", 1, at), positive(s, "windup", 0, at), positive(s, "damage", 0, at), Math.max(1, s.getInt("count", 1))));
        }
        return moves;
    }

    /** 드롭표. item: protect_scroll | skill_card(grade 필요) | gear(id 필요, gear.yml 의 장비) | core(id 필요, gear.yml 의 weapon-tiers) */
    static List<Drop> drops(List<Map<?, ?>> list, String where, GearConfig gears) {
        var drops = new ArrayList<Drop>();
        for (var m : list) {
            var item = String.valueOf(m.get("item"));
            RpgConfig.Grade grade = null;
            String id = null;
            if (item.equals("skill_card")) grade = RpgConfig.Grade.valueOf(String.valueOf(m.get("grade")));
            else if (item.equals("gear")) {
                id = String.valueOf(m.get("id"));
                if (!gears.gear().containsKey(id)) throw new IllegalArgumentException(where + " gear.yml 에 없는 장비: " + id);
            } else if (item.equals("core")) {
                id = String.valueOf(m.get("id"));
                if (!gears.parts().containsKey(id)) throw new IllegalArgumentException(where + " gear.yml 의 materials 에 없는 재료: " + id);
            } else if (!item.equals("protect_scroll")) throw new IllegalArgumentException(where + " 알 수 없는 item: " + item);
            drops.add(new Drop(item, grade, id, m.get("amount") == null ? 1 : ((Number) m.get("amount")).intValue(),
                    m.get("chance") == null ? 1 : ((Number) m.get("chance")).doubleValue()));
        }
        return List.copyOf(drops);
    }

    private static ConfigurationSection section(FileConfiguration c, String key) {
        var s = c.getConfigurationSection(key);
        if (s == null) throw new IllegalArgumentException("dungeons.yml: " + key + " 없음");
        return s;
    }

    private static double positive(ConfigurationSection s, String key, double def, String where) {
        double v = s.getDouble(key, def);
        if (v <= 0) throw new IllegalArgumentException(where + "." + key + " 는 0보다 커야 함");
        return v;
    }
}
