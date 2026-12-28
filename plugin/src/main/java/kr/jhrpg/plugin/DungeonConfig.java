package kr.jhrpg.plugin;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.EntityType;

import java.util.*;

/** dungeons.yml(던전·사냥터·몬스터)을 읽은 불변 스냅샷. 잘못된 값은 로드할 때 바로 알려준다. */
public record DungeonConfig(Map<String, DungeonDef> dungeons, Map<String, FieldDef> fields, Map<String, MobDef> mobs, CodexRules codex, Abyss abyss, FieldBosses fieldBosses,
                            List<Drop> firstClear, Rift rift, Runaway runaway) {

    /** 도감: 일반 몬스터 kills 마리 / 보스 bossKills 번 처치로 완성, 완성 항목마다 hp·attack 보너스 */
    public record CodexRules(int kills, int bossKills, double hp, double attack) {}

    /** 심연: level 부터 여는 던전의 어려운 단계. 어느 던전이든 같은 단계면 보스의 체력과 세기, 보상이 같다 */
    public record Abyss(int level, List<Tier> tiers) {
        /** 던전 def 의 n 단계 (1부터) */
        DungeonDef dungeon(DungeonDef def, int n) {
            return new DungeonDef(def.id(), def.name() + " · 심연 " + n + "단계", def.raid(), level, def.arenaX(), def.arenaRadius(), def.theme(), def.waves(), def.boss(), def.tale(), def.voice(), tiers.get(n - 1).rewards());
        }

        MobDef mob(MobDef def, int n) {
            var t = tiers.get(n - 1);
            return def.boss() != null ? def.with(t.hp(), t.damage(), def.boss().harder(t, t.damage() / def.damage())) : def.with(t.mobHp(), t.mobDamage(), null);
        }
    }

    /** hp, damage: 보스의 체력과 평타. interval: 공격 간격 배율, extra: 공격 횟수 더하기, enrage: 광폭화하는 체력 비율, changed: 2단계 모습으로 시작. text: 앞 단계에서 더해지는 것 */
    public record Tier(double hp, double damage, double mobHp, double mobDamage, double interval, int extra, double enrage, boolean changed, String text, Rewards rewards) {}

    /** 필드 보스: every 분마다(정각 기준) 하나가 나타나고 notice 분 전에 알린다. limit 분 안에 잡지 못하면 떠난다. 열쇠는 제단(continent.yml 의 지명 id) */
    public record FieldBosses(int every, int notice, int limit, Map<String, FieldBoss> bosses) {}

    public record FieldBoss(String place, String mob, int level, Rewards rewards) {}

    /**
     * 틈: 보스를 잡으면 chance 로 열리고, 손을 대면 다른 던전 보스의 그림자가 건너온다.
     * 그림자의 체력은 이 던전 보스의 hp 배이고 limit 초 뒤에 돌아간다. 이기면 던전 보상의 share 배와 drops 를 받는다
     */
    public record Rift(double chance, double hp, double share, int limit, List<Drop> drops) {
        Rewards rewards(DungeonDef def) {
            var part = def.rewards().times(share);
            var all = new ArrayList<>(part.drops());
            all.addAll(drops);
            return new Rewards(part.gold(), part.exp(), List.copyOf(all));
        }

        /** host 만큼의 세기와 공격 간격으로 싸우는 other 의 그림자. id 는 host 의 것이라 잡템과 의뢰는 그 던전의 보스로 친다 */
        MobDef shadow(MobDef host, MobDef other) {
            var same = new Tier(0, 0, 0, 0, host.boss().intervalSec() / other.boss().intervalSec(), 0, 0.25, false, "", null);
            return new MobDef(host.id(), "그림자 " + other.name().substring(other.name().lastIndexOf(' ') + 1), other.type(), host.hp() * hp, host.damage(), other.speed(), other.scale(), other.model(),
                    other.slashColor(), other.boss().harder(same, host.damage() / other.damage()), other.drops());
        }
    }

    /** 줄행랑 궤짝: 사냥터 몬스터를 잡을 때 chance 로 나와 seconds 초 동안 달아난다. hits 번 맞으면 열린다. worth: 모두 합친 골드가 그 사냥터 몬스터 몇 마리 몫인지 */
    public record Runaway(double chance, int seconds, int hits, double worth) {}

    public record MobDef(String id, String name, EntityType type, double hp, double damage, double speed,
                         double scale, String model, int slashColor, BossDef boss, List<Drop> drops) {
        MobDef with(double hp, double damage, BossDef boss) { return new MobDef(id, name, type, hp, damage, speed, scale, model, slashColor, boss, drops); }
    }

    public record BossDef(double intervalSec, double slamRadius, double slamWindup, double slamDamage,
                          double chargeDistance, double chargeWindup, double chargeDamage,
                          String summonMob, int summonCount,
                          int meteorCount, double meteorRadius, double meteorWindup, double meteorDamage,
                          String fx, double hpPerPlayer, List<Pattern> patterns, Fissure fissure, Ring ring, Swords swords, Gaze gaze, Breath breath, Share share, Map<Pattern, Move> moves, Phase2 phase2, double enrageAt) {
        /** 심연 단계만큼 강하게. k: 피해 배율. 2단계 모습이 없는 보스는 changed 면 처음부터 광폭화한다 */
        BossDef harder(Tier t, double k) {
            var harder = new EnumMap<Pattern, Move>(Pattern.class);
            moves.forEach((p, m) -> harder.put(p, new Move(m.size(), m.windup(), m.damage() * k, Math.max(1, m.count() + (p.shelter() ? -t.extra() : t.extra())))));
            return new BossDef(intervalSec * t.interval(), slamRadius, slamWindup, slamDamage * k, chargeDistance, chargeWindup, chargeDamage * k,
                    summonMob, summonCount + t.extra(), meteorCount == 0 ? 0 : meteorCount + t.extra(), meteorRadius, meteorWindup, meteorDamage * k, fx, hpPerPlayer, patterns,
                    new Fissure(fissure.length(), fissure.width(), fissure.windup(), fissure.damage() * k), new Ring(ring.radius(), ring.windup(), ring.damage() * k),
                    new Swords(swords.count() + t.extra(), swords.radius(), swords.windup(), swords.damage() * k), new Gaze(gaze.windup(), gaze.damage() * k),
                    new Breath(breath.length(), breath.windup(), breath.damage() * k), new Share(share.radius(), share.windup(), share.damage() * k), harder,
                    t.changed() && phase2 != null ? new Phase2(phase2.model(), 1, phase2.text()) : phase2, t.changed() && phase2 == null ? 1 : t.enrage());
        }
    }

    /** 보스 공격 종류. patterns 에 적은 순서대로 돌아가며 쓴다 */
    public enum Pattern {
        SLAM, CHARGE, METEOR, FISSURE, RING, SWORDS, GAZE, BREATH, SHARE,
        // 여기부터 BossMoves: 이름을 소문자로 쓴 칸에 {size, windup, damage, count} 를 적는다
        LEAP, BLIZZARD, GLACIER, CLEAVE, QUAKE, ROOTS, SEEDS, MIRAGE, FOXFIRE, MOONLIGHT, TAILS,
        WHIRLPOOL, BROADSIDE, ANCHOR, ROLL, BURROW, VENOM, SUNDIAL, STRAFE, SCATTER, COMET,
        SHARDS, TOMBS, SHEAR, STALK, BLINK, SALVO, ECLIPSE, LANCES,
        BOULDER, STAMPEDE, CAGE, GALE, PINCER, RECALL;

        boolean custom() { return ordinal() >= LEAP.ordinal(); }

        /** count 가 숨을 자리의 수인 공격. 적을수록 어렵다 */
        boolean shelter() { return this == MOONLIGHT || this == TOMBS; }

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

    public record Rewards(long gold, long exp, List<Drop> drops) {
        /** k 배의 보상. 아이템은 평균 개수가 k 배가 되게 나눈다 */
        Rewards times(double k) {
            var out = new ArrayList<Drop>();
            for (var d : drops) {
                double n = d.amount() * d.chance() * k;
                int whole = (int) Math.floor(n + 1e-6);
                if (whole > 0) out.add(new Drop(d.item(), d.grade(), d.id(), whole, 1));
                if (n - whole > 1e-6) out.add(new Drop(d.item(), d.grade(), d.id(), 1, n - whole));
            }
            return new Rewards(Math.round(gold * k), Math.round(exp * k), List.copyOf(out));
        }
    }

    /** 던전의 목소리. enter: 들어올 때 이름 아래, foe: 첫 무리의 외침, door: 문 너머 보스의 말, end: 보스의 마지막 말 */
    public record Voice(String enter, String foe, String door, String end) {}

    /** raid: 파티가 아니어도 누구나 합류하는 토벌. voice 는 없으면 null */
    public record DungeonDef(String id, String name, boolean raid, int minLevel, int arenaX, int arenaRadius, Theme theme,
                             List<List<WaveEntry>> waves, String boss, List<Tale.Line> tale, Voice voice, Rewards rewards) {}

    public record FieldSpawn(String mob, int weight) {}

    /** 사냥터: 본 월드의 원형 구역. 플레이어가 근처에 있으면 max-mobs 까지 respawn 초마다 한 마리씩 채운다. */
    public record FieldDef(String id, String name, String intro, String world, int x, int z, int radius, int level,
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
                        b.getString("phase2.model") == null ? null : new Phase2(b.getString("phase2.model"), b.getDouble("phase2.at", 0.5), b.getString("phase2.text")), 0.25);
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
                    List.copyOf(waves), boss, tale(d, where), voice(d.getConfigurationSection("voice"), where),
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
            fields.put(id, new FieldDef(id, f.getString("name", id), f.getString("intro"), f.getString("world", "world"),
                    f.getInt("x"), f.getInt("z"), (int) positive(f, "radius", 24, where), f.getInt("level", 1),
                    (int) positive(f, "max-mobs", 8, where), positive(f, "respawn", 4, where),
                    List.copyOf(spawns), drops(f.getMapList("drops"), where + ".drops", gears)));
        }
        var cx = new CodexRules(Math.max(1, c.getInt("codex.kills", 30)), Math.max(1, c.getInt("codex.boss-kills", 1)),
                c.getDouble("codex.bonus.hp", 1), c.getDouble("codex.bonus.attack", 0.005));
        return new DungeonConfig(Collections.unmodifiableMap(dungeons), Collections.unmodifiableMap(fields),
                Collections.unmodifiableMap(mobs), cx, abyss(section(c, "abyss"), gears), fieldBosses(section(c, "field-bosses"), mobs, gears),
                drops(c.getMapList("first-clear"), "dungeons.yml: first-clear", gears), rift(section(c, "rift"), gears), runaway(section(c, "runaway")));
    }

    private static Runaway runaway(ConfigurationSection r) {
        var where = "dungeons.yml: runaway";
        double chance = r.getDouble("chance");
        if (chance < 0 || chance > 1) throw new IllegalArgumentException(where + ".chance 는 0~1");
        return new Runaway(chance, (int) positive(r, "seconds", 25, where), (int) positive(r, "hits", 10, where), positive(r, "worth", 12, where));
    }

    private static Rift rift(ConfigurationSection r, GearConfig gears) {
        var where = "dungeons.yml: rift";
        double chance = r.getDouble("chance");
        if (chance < 0 || chance > 1) throw new IllegalArgumentException(where + ".chance 는 0~1");
        return new Rift(chance, positive(r, "hp", 0.3, where), positive(r, "share", 0.5, where), (int) positive(r, "limit", 150, where), drops(r.getMapList("drops"), where + ".drops", gears));
    }

    private static Voice voice(ConfigurationSection v, String where) {
        if (v == null) return null;
        for (var k : List.of("enter", "foe", "door", "end")) if (v.getString(k, "").isBlank()) throw new IllegalArgumentException(where + ".voice." + k + " 가 비어 있음");
        return new Voice(v.getString("enter"), v.getString("foe"), v.getString("door"), v.getString("end"));
    }

    /** 옛이야기 세 줄. 없으면 보스가 묻지 않는다 */
    private static List<Tale.Line> tale(ConfigurationSection d, String where) {
        var out = new ArrayList<Tale.Line>();
        for (var m : d.getMapList("tale")) {
            if (!(m.get("text") instanceof String text) || !(m.get("ask") instanceof String ask) || !text.contains("{c}"))
                throw new IllegalArgumentException(where + ".tale 은 {text: '… {c} 등불 …', ask: …} 여야 함: " + m);
            out.add(new Tale.Line(text, ask));
        }
        if (!out.isEmpty() && out.size() != Tale.LINES) throw new IllegalArgumentException(where + ".tale 은 " + Tale.LINES + "줄이어야 함");
        return List.copyOf(out);
    }

    private static FieldBosses fieldBosses(ConfigurationSection c, Map<String, MobDef> mobs, GearConfig gears) {
        var out = new LinkedHashMap<String, FieldBoss>();
        for (var id : section(c, "bosses", "dungeons.yml: field-bosses.bosses").getKeys(false)) {
            var b = c.getConfigurationSection("bosses." + id);
            var where = "dungeons.yml: field-bosses.bosses." + id;
            var mob = mobs.get(b.getString("mob", ""));
            if (mob == null || mob.boss() == null) throw new IllegalArgumentException(where + ".mob 은 boss: 설정이 있는 몬스터여야 함: " + b.getString("mob"));
            out.put(id, new FieldBoss(id, mob.id(), b.getInt("level", 1), new Rewards(b.getLong("gold"), b.getLong("exp"), drops(b.getMapList("drops"), where + ".drops", gears))));
        }
        if (out.isEmpty()) throw new IllegalArgumentException("dungeons.yml: field-bosses.bosses 가 비어 있음");
        int every = (int) positive(c, "every", 60, "dungeons.yml: field-bosses"), notice = c.getInt("notice", 5), limit = (int) positive(c, "limit", 15, "dungeons.yml: field-bosses");
        if (notice < 1 || notice + limit >= every) throw new IllegalArgumentException("dungeons.yml: field-bosses 는 notice + limit 이 every 보다 작아야 함");
        return new FieldBosses(every, notice, limit, Collections.unmodifiableMap(out));
    }

    private static Abyss abyss(ConfigurationSection a, GearConfig gears) {
        var tiers = new ArrayList<Tier>();
        for (var id : section(a, "tiers", "dungeons.yml: abyss.tiers").getKeys(false)) {
            var where = "dungeons.yml: abyss.tiers." + id;
            var t = a.getConfigurationSection("tiers." + id);
            if (!id.equals(String.valueOf(tiers.size() + 1))) throw new IllegalArgumentException(where + " 단계는 1부터 차례로 적어야 함");
            tiers.add(new Tier(positive(t, "hp", 0, where), positive(t, "damage", 0, where), Math.min(Mobs.MAX_HP, positive(t, "mob-hp", 0, where)), positive(t, "mob-damage", 0, where),
                    positive(t, "interval", 1, where), Math.max(0, t.getInt("extra")), t.getDouble("enrage", 0.25), t.getBoolean("changed"), t.getString("text", ""),
                    new Rewards(t.getLong("gold"), 0, drops(t.getMapList("drops"), where + ".drops", gears))));
        }
        return new Abyss(a.getInt("level", 50), List.copyOf(tiers));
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
        return section(c, key, "dungeons.yml: " + key);
    }

    private static ConfigurationSection section(ConfigurationSection c, String key, String where) {
        var s = c.getConfigurationSection(key);
        if (s == null) throw new IllegalArgumentException(where + " 없음");
        return s;
    }

    private static double positive(ConfigurationSection s, String key, double def, String where) {
        double v = s.getDouble(key, def);
        if (v <= 0) throw new IllegalArgumentException(where + "." + key + " 는 0보다 커야 함");
        return v;
    }
}
