package kr.jhrpg.plugin;

import kr.jhrpg.core.Enhancement;
import kr.jhrpg.core.Leveling;
import kr.jhrpg.core.Mastery;
import kr.jhrpg.core.StatFormula;
import kr.jhrpg.core.WeaponType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.*;

/** config.yml 을 읽어 만든 불변 스냅샷. /rpg reload 하면 통째로 새로 만든다. */
public record RpgConfig(
        int levelCap,
        Map<String, Integer> capRaids,
        Leveling leveling,
        double expPerMobHealth,
        MobGold mobGold,
        StatFormula formula, long statResetCost, int lifePointLevels, Mastery mastery,
        Enhancement.Rules enhancement,
        long enhanceCostBase,
        long enhanceResetCost,
        double maxSpeed,
        List<NodeDef> nodeEffects,
        NodeDef fastNode,
        List<NodeDef> gearNodeEffects,
        List<NodeDef> pickaxeNodeEffects,
        List<NodeDef> rodNodeEffects,
        Map<WeaponType, WeaponDef> weapons,
        Map<WeaponType, List<SkillDef>> skills,
        Map<String, SkillDef> skillById,
        Links links,
        PartyRules party,
        Smithing smithing,
        LandRules land,
        BazaarRules bazaar,
        Map<String, String> messages) {

    /** 파티: 최대 인원, 처치 보상을 나누는 거리, 함께한 사람 1명당 보상 보너스 비율 */
    public record PartyRules(int maxSize, double shareRange, double shareBonus) {}

    /** 처치 골드: 체력이 softHealth 를 넘으면 체력이 k 배일 때 골드는 k^softPower 배만 는다 (센 몬스터의 골드가 끝없이 커지지 않게) */
    public record MobGold(double perHealth, double softHealth, double softPower) {
        public double of(double hp) { return perHealth * (hp <= softHealth ? hp : softHealth * Math.pow(hp / softHealth, softPower)); }

        static MobGold load(FileConfiguration c) {
            return new MobGold(c.getDouble("gold-per-mob-health", 0.5), Math.max(1, c.getDouble("gold-soft-health", 20)), Math.clamp(c.getDouble("gold-soft-power", 0.75), 0, 1));
        }
    }

    /** 장터: 수수료 비율, 한 사람이 올릴 수 있는 수, 올려 두는 날수, 가장 비싼 값 */
    public record BazaarRules(double fee, int maxListings, int days, long maxPrice) {
        static BazaarRules load(FileConfiguration c) {
            return new BazaarRules(Math.clamp(c.getDouble("bazaar.fee", 0.05), 0, 1), Math.max(1, c.getInt("bazaar.max-listings", 10)),
                    Math.max(1, c.getInt("bazaar.days", 3)), Math.max(1, c.getLong("bazaar.max-price", 100_000_000)));
        }
    }

    /** 땅: 값, 주인 말고 함께할 수 있는 사람 수, 한 땅에서 기를 수 있는 가축 수 */
    public record LandRules(long price, int maxMembers, int maxLivestock) {
        static LandRules load(FileConfiguration c) {
            return new LandRules(Math.max(0, c.getLong("land.price", 2000)), Math.max(0, c.getInt("land.max-members", 5)), Math.max(0, c.getInt("land.max-livestock", 20)));
        }
    }

    /** color: 스킬 이펙트 색 (0xRRGGBB) */
    public record WeaponDef(Material material, double damage, double speed, String model, int color) {}

    /** 무기 노드: ATTACK/SPEED/CRIT/SKILL, 도구 노드: TOOL_SPEED/LUCK/STURDY, 방어구·장신구 노드: HP(최대 체력 +)/DEFENSE(받는 피해 -)/ATTACK/CRIT */
    public enum NodeEffect { ATTACK, CRIT, SKILL, HP, DEFENSE, /** 권능 재사용 대기 감소. 세공·각인에만 쓴다 */ COOLDOWN, SPEED, TOOL_SPEED, LUCK, STURDY }

    /** 세공·각인 하나의 규칙. weapon/gear: 옵션마다 {가장 낮은 값, 가장 높은 값} */
    public record RollRules(int lines, long gold, double goldStep, long goldMax, Map<NodeEffect, double[]> weapon, Map<NodeEffect, double[]> gear) {
        static RollRules load(FileConfiguration c, String name) {
            var s = "smithing." + name + ".";
            long gold = c.getLong(s + "gold");
            return new RollRules(Math.max(1, c.getInt(s + "lines", 1)), gold, Math.max(1, c.getDouble(s + "gold-step", 1)), c.getLong(s + "gold-max", gold),
                    pool(c, "smithing." + name + "-weapon", EnumSet.of(NodeEffect.ATTACK, NodeEffect.CRIT, NodeEffect.SKILL, NodeEffect.COOLDOWN)),
                    pool(c, "smithing." + name + "-gear", EnumSet.of(NodeEffect.HP, NodeEffect.DEFENSE, NodeEffect.ATTACK, NodeEffect.CRIT)));
        }

        private static Map<NodeEffect, double[]> pool(FileConfiguration c, String key, EnumSet<NodeEffect> allowed) {
            var s = c.getConfigurationSection(key);
            if (s == null || s.getKeys(false).isEmpty()) throw new IllegalArgumentException("config.yml: " + key + " 없음");
            var out = new EnumMap<NodeEffect, double[]>(NodeEffect.class);
            for (var id : s.getKeys(false)) {
                var range = s.getDoubleList(id);
                var effect = allowed.stream().filter(e -> e.name().equals(id)).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("config.yml: " + key + " 에 쓸 수 없는 효과: " + id));
                if (range.size() != 2 || range.get(0) > range.get(1)) throw new IllegalArgumentException("config.yml: " + key + "." + id + " 는 [낮은 값, 높은 값]");
                out.put(effect, new double[]{range.get(0), range.get(1)});
            }
            return Collections.unmodifiableMap(out);
        }
    }

    /** 대장간. salvage: 장비 등급 id → 분해하면 나오는 세공석, craftQuality: 장비 등급 id → 대장장이가 제작할 때 붙는 세공의 품질 범위 */
    public record Smithing(RollRules refine, RollRules engrave, Map<String, Integer> salvage,
                           double successPerLevel, int helpSeconds, double helpRange, Map<String, double[]> craftQuality, long inheritGold) {
        /** {가장 낮은 품질, 가장 높은 품질} */
        double[] quality(String tier) { return craftQuality.getOrDefault(tier, new double[]{0, 0.4}); }

        static Smithing load(FileConfiguration c) {
            var salvage = new HashMap<String, Integer>();
            var s = c.getConfigurationSection("smithing.salvage");
            if (s != null) for (var id : s.getKeys(false)) salvage.put(id, Math.max(0, s.getInt(id)));
            var quality = new HashMap<String, double[]>();
            var q = c.getConfigurationSection("smithing.craft-quality");
            if (q != null) for (var id : q.getKeys(false)) {
                var v = q.getDoubleList(id);
                if (v.size() != 2 || v.get(0) < 0 || v.get(0) > v.get(1) || v.get(1) > 1) throw new IllegalArgumentException("config.yml: smithing.craft-quality." + id + " 는 [낮은 값, 높은 값] (0~1)");
                quality.put(id, new double[]{v.get(0), v.get(1)});
            }
            return new Smithing(RollRules.load(c, "refine"), RollRules.load(c, "engrave"), Map.copyOf(salvage),
                    Math.max(0, c.getDouble("smithing.success-per-level", 0.003)), Math.max(30, c.getInt("smithing.help-seconds", 180)),
                    Math.max(4, c.getDouble("smithing.help-range", 12)), Map.copyOf(quality), Math.max(0, c.getLong("smithing.inherit-gold", 5000)));
        }
    }

    public record NodeDef(String name, NodeEffect effect, double perLevel) {}

    /** 노드 i 를 현재 레벨에서 1회 시도하는 비용 */
    public long enhanceCost(int level) {
        return enhanceCostBase * (level + 1);
    }

    public enum SkillType { DASH, SLAM, FLURRY, VOLLEY, RAIN, HEAL, LEAP, GUARD, JUDGMENT, FISSURE, SWORDFALL, BOLT, FIELD,
        COUNTER, BARRIER, SUMMON, BUFF, EXECUTE, BARRAGE, VENOM, BLINK, BOOMERANG, PULL, CHAIN, TRAP }

    /** 권능 등급. COMMON 은 처음부터 알고, 나머지는 스킬 카드로 배운다. */
    public enum Grade {
        COMMON("일반", NamedTextColor.WHITE), RARE("희귀", NamedTextColor.AQUA),
        EPIC("영웅", NamedTextColor.LIGHT_PURPLE), LEGENDARY("전설", NamedTextColor.GOLD);

        public final String displayName;
        public final NamedTextColor color;

        Grade(String displayName, NamedTextColor color) {
            this.displayName = displayName;
            this.color = color;
        }
    }

    public record SkillDef(String id, String name, WeaponType weapon, Grade grade, SkillType type,
                           double power, double range, int hits, double cooldownSec, double mana,
                           double invulnSec, double durationSec, double health, String throwModel, String desc) {}

    /** 권능 연계: from 다음에 to 를 쓰면 나가는 마무리 */
    public record Link(String id, String name, SkillDef from, SkillDef to, double power, double range) {}

    /** window: 이어 써야 하는 시간(ms), byTo: 나중에 쓰는 권능 id -> 연계 */
    public record Links(long window, Map<String, Link> byTo) {
        static Links load(FileConfiguration c, Map<String, SkillDef> skills) {
            var out = new LinkedHashMap<String, Link>();
            for (var m : c.getMapList("power-links.list")) {
                SkillDef from = skills.get(str(m, "from")), to = skills.get(str(m, "to"));
                if (from == null || to == null || from == to || from.weapon() != to.weapon() || out.put(to.id(), new Link(str(m, "id"), str(m, "name"), from, to, num(m, "power", 1), num(m, "range", 3))) != null)
                    throw new IllegalArgumentException("config.yml: power-links 의 권능이 없거나 무기가 다르거나 겹침: " + m);
            }
            return new Links((long) (c.getDouble("power-links.window", 4) * 1000), Collections.unmodifiableMap(out));
        }
    }

    public static RpgConfig load(FileConfiguration c) {
        var s = c.getConfigurationSection("stats");
        var formula = new StatFormula(
                s.getDouble("base-hp"), s.getDouble("hp-per-vit"),
                s.getDouble("base-mana"), s.getDouble("mana-per-int"), s.getDouble("mana-regen-per-sec"), s.getDouble("mana-regen-per-int"),
                s.getDouble("damage-per-str"), s.getDouble("skill-damage-per-int"),
                s.getDouble("crit-per-dex"), s.getDouble("crit-multiplier"));

        var e = c.getConfigurationSection("enhancement");
        var chances = e.getDoubleList("success-chance").stream().mapToDouble(Double::doubleValue).toArray();
        var enhancement = new Enhancement.Rules(e.getInt("attempts"), e.getInt("nodes"), e.getInt("max-level"),
                e.getInt("destroy-from"), chances, e.getDouble("destroy-chance"));
        if (chances.length == 0) throw new IllegalArgumentException("config.yml: enhancement.success-chance 비어 있음");
        var fast = e.getConfigurationSection("fast-node");
        if (fast == null) throw new IllegalArgumentException("config.yml: enhancement.fast-node 없음");

        var weapons = new EnumMap<WeaponType, WeaponDef>(WeaponType.class);
        var skills = new EnumMap<WeaponType, List<SkillDef>>(WeaponType.class);
        var skillById = new LinkedHashMap<String, SkillDef>();
        for (var type : WeaponType.values()) {
            var w = c.getConfigurationSection("weapons." + type.name());
            if (w == null) throw new IllegalArgumentException("config.yml: weapons." + type + " 없음");
            var material = Material.matchMaterial(w.getString("material", "IRON_SWORD"));
            if (material == null) throw new IllegalArgumentException("config.yml: weapons." + type + ".material 잘못됨");
            int color;
            try {
                color = Integer.parseInt(w.getString("color", "#ffffff").replace("#", ""), 16);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("config.yml: weapons." + type + ".color 는 #RRGGBB 형식");
            }
            weapons.put(type, new WeaponDef(material, w.getDouble("damage"), w.getDouble("speed"), w.getString("model"), color));

            var list = new ArrayList<SkillDef>();
            for (var m : c.getMapList("powers." + type.name())) {
                var def = new SkillDef(
                        str(m, "id"), str(m, "name"), type,
                        Grade.valueOf(m.get("grade") == null ? "COMMON" : m.get("grade").toString()),
                        SkillType.valueOf(str(m, "type")),
                        num(m, "power", 1), num(m, "range", 4), (int) num(m, "hits", 1),
                        num(m, "cooldown", 5), num(m, "mana", 0),
                        num(m, "invuln", 0), num(m, "duration", 0), num(m, "health", 0),
                        m.get("throw") == null ? null : m.get("throw").toString(),
                        m.get("desc") == null ? "" : m.get("desc").toString());
                if (skillById.put(def.id(), def) != null)
                    throw new IllegalArgumentException("config.yml: 권능 id 중복: " + def.id());
                list.add(def);
            }
            skills.put(type, List.copyOf(list));
        }

        var messages = new HashMap<String, String>();
        ConfigurationSection msg = c.getConfigurationSection("messages");
        if (msg != null) for (var k : msg.getKeys(false)) messages.put(k, msg.getString(k));

        var capRaids = new LinkedHashMap<String, Integer>(); // 토벌 id -> 처음 깨면 열리는 상한
        var raids = c.getConfigurationSection("level-cap-raids");
        if (raids != null) for (var id : raids.getKeys(false)) capRaids.put(id, raids.getInt(id));

        return new RpgConfig(
                c.getInt("level-cap", 20), Collections.unmodifiableMap(capRaids),
                new Leveling(c.getDouble("leveling.base"), c.getDouble("leveling.exponent")),
                c.getDouble("exp-per-mob-health", 1),
                MobGold.load(c),
                formula, Math.max(0, s.getLong("reset-cost-per-level", 100)), Math.max(0, s.getInt("life-point-levels", 2)),
                new Mastery(new Leveling(c.getDouble("mastery.base", 300), c.getDouble("mastery.exponent", 1.5)),
                        Math.max(0, c.getInt("mastery.max-level", 20)), c.getDouble("mastery.damage-per-level", 0.01)),
                enhancement, e.getLong("cost-base", 50),
                Math.max(0, e.getLong("reset-cost", 2000)), e.getDouble("max-speed", 2.2),
                nodes(c, "node-effects", enhancement.nodes(), EnumSet.of(NodeEffect.ATTACK, NodeEffect.SPEED, NodeEffect.CRIT, NodeEffect.SKILL)), node(fast.getValues(false)),
                nodes(c, "gear-node-effects", enhancement.nodes(), EnumSet.of(NodeEffect.HP, NodeEffect.DEFENSE, NodeEffect.ATTACK, NodeEffect.CRIT)),
                nodes(c, "pickaxe-node-effects", enhancement.nodes(), EnumSet.of(NodeEffect.TOOL_SPEED, NodeEffect.LUCK, NodeEffect.STURDY)),
                nodes(c, "rod-node-effects", enhancement.nodes(), EnumSet.of(NodeEffect.TOOL_SPEED, NodeEffect.LUCK, NodeEffect.STURDY)),
                weapons, skills, Collections.unmodifiableMap(skillById), Links.load(c, skillById),
                new PartyRules(Math.max(2, c.getInt("party.max-size", 4)), Math.max(0, c.getDouble("party.share-range", 32)),
                        Math.max(0, c.getDouble("party.share-bonus", 0.1))),
                Smithing.load(c),
                LandRules.load(c),
                BazaarRules.load(c),
                messages);
    }

    private static NodeDef node(Map<?, ?> m) { return new NodeDef(str(m, "name"), NodeEffect.valueOf(str(m, "effect")), num(m, "per-level", 0)); }

    private static List<NodeDef> nodes(FileConfiguration c, String key, int count, EnumSet<NodeEffect> allowed) {
        var out = c.getMapList("enhancement." + key).stream().map(RpgConfig::node).toList();
        if (out.size() != count) throw new IllegalArgumentException("config.yml: enhancement." + key + " 개수(" + out.size() + ")가 nodes(" + count + ")와 다름");
        for (var n : out) if (!allowed.contains(n.effect())) throw new IllegalArgumentException("config.yml: enhancement." + key + " 에 쓸 수 없는 효과: " + n.effect());
        return out;
    }

    public Component message(String key, TagResolver... placeholders) {
        return MiniMessage.miniMessage().deserialize(messages.getOrDefault(key, key), placeholders);
    }

    public static TagResolver ph(String name, Object value) {
        return Placeholder.unparsed(name, String.valueOf(value));
    }

    private static String str(Map<?, ?> m, String k) {
        var v = m.get(k);
        if (v == null) throw new IllegalArgumentException("config.yml 스킬에 " + k + " 없음: " + m);
        return v.toString();
    }

    private static double num(Map<?, ?> m, String k, double def) {
        return m.get(k) instanceof Number n ? n.doubleValue() : def;
    }
}
