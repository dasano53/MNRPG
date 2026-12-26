package kr.jhrpg.core;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.random.RandomGenerator;

import static org.junit.jupiter.api.Assertions.*;

class CoreTest {
    final Leveling leveling = new Leveling(100, 1.5);

    @Test
    void levelUpGivesCombatPointEachLevelAndLifePointEvery5() {
        var p = new PlayerProfile(UUID.randomUUID());
        long total = 0;
        for (int lv = 1; lv < 10; lv++) total += leveling.expToNext(lv);
        assertEquals(9, p.addExp(total, leveling, 99));
        assertEquals(10, p.level());
        assertEquals(9, p.combatPoints());
        assertEquals(2, p.lifePoints()); // 5, 10
        assertEquals(0, p.exp());
    }

    @Test
    void levelCapStopsLevelingAndKeepsOneLevelOfExp() {
        var p = new PlayerProfile(UUID.randomUUID());
        p.addExp(1_000_000, leveling, 20);
        assertEquals(20, p.level());
        assertEquals(leveling.expToNext(20), p.exp());
        // 토벌로 상한이 풀리면 쌓인 경험치로 바로 한 레벨만 오른다
        assertEquals(1, p.addExp(0, leveling, 30));
        assertEquals(0, p.exp());
    }

    @Test
    void spendingRespectsPointKind() {
        var p = new PlayerProfile(UUID.randomUUID());
        p.restore(5, 0, 2, 1, Map.of());
        assertTrue(p.spend(Stat.STR, 2));
        assertFalse(p.spend(Stat.STR, 1));
        assertTrue(p.spend(Stat.MINING, 1));
        assertFalse(p.spend(Stat.COOKING, 1));
        assertEquals(2, p.stat(Stat.STR));
    }

    @Test
    void statFormula() {
        var f = new StatFormula(20, 2, 100, 5, 2, 0.06, 0.02, 0.03, 0.01, 1.5);
        var p = new PlayerProfile(UUID.randomUUID());
        p.restore(10, 0, 0, 0, Map.of(Stat.VIT, 5, Stat.STR, 10, Stat.DEX, 200));
        assertEquals(30, f.maxHp(p));
        assertEquals(1.2, f.attackMultiplier(p), 1e-9);
        assertEquals(1.0, f.critChance(p)); // 상한 1.0
    }

    @Test
    void cooldownUsesInjectedClock() {
        var now = new AtomicLong(1000);
        var c = new Cooldowns(now::get);
        c.start("a", 500);
        assertFalse(c.ready("a"));
        now.set(1499);
        assertEquals(1, c.remainingMillis("a"));
        now.set(1500);
        assertTrue(c.ready("a"));
    }

    @Test
    void enhancementConsumesAttemptsAndCapsNodes() {
        var rules = new Enhancement.Rules(3, 3, 2, 99, new double[]{1.0}, 0);
        var e = new Enhancement(rules);
        var rng = RandomGenerator.of("L64X128MixRandom");
        assertEquals(Enhancement.Result.SUCCESS, e.attempt(0, false, rules, rng));
        assertEquals(Enhancement.Result.SUCCESS, e.attempt(0, false, rules, rng));
        assertEquals(Enhancement.Result.MAXED, e.attempt(0, false, rules, rng)); // 시도 횟수 안 씀
        assertEquals(Enhancement.Result.SUCCESS, e.attempt(1, false, rules, rng));
        assertEquals(Enhancement.Result.NO_ATTEMPTS, e.attempt(2, false, rules, rng));
    }

    @Test
    void protectionScrollPreventsDestruction() {
        var rules = new Enhancement.Rules(100, 1, 8, 0, new double[]{0.0}, 1.0);
        var e = new Enhancement(rules);
        var rng = RandomGenerator.of("L64X128MixRandom");
        assertEquals(Enhancement.Result.FAIL, e.attempt(0, true, rules, rng));
        assertEquals(Enhancement.Result.DESTROYED, e.attempt(0, false, rules, rng));
        assertEquals(Enhancement.Result.NO_ATTEMPTS, e.attempt(0, true, rules, rng));
    }

    /** 확률 시뮬레이션: 설정한 성공률과 실제 결과가 맞는지 (원조 서버의 '확률 오류' 재발 방지용) */
    @Test
    void successRateMatchesConfigOverManyTrials() {
        var rules = new Enhancement.Rules(1, 1, 8, 99, new double[]{0.3}, 0);
        var rng = RandomGenerator.of("L64X128MixRandom");
        int ok = 0, n = 100_000;
        for (int i = 0; i < n; i++) {
            if (new Enhancement(rules).attempt(0, false, rules, rng) == Enhancement.Result.SUCCESS) ok++;
        }
        assertEquals(0.3, ok / (double) n, 0.01);
    }

    @Test
    void resetGivesBackEveryPoint() {
        var p = new PlayerProfile(UUID.randomUUID());
        p.restore(11, 0, 10, 2, java.util.Map.of());
        assertTrue(p.spend(Stat.STR, 7));
        assertTrue(p.spend(Stat.MINING, 2));
        assertFalse(p.spend(Stat.COOKING, 1));
        p.resetStats();
        assertEquals(10, p.combatPoints());
        assertEquals(2, p.lifePoints());
        assertEquals(0, p.stat(Stat.STR));
    }

    @Test
    void masteryLevelsStopAtMax() {
        var m = new Mastery(new Leveling(100, 1), 3, 0.01); // 100, 200, 300
        assertEquals(new Mastery.State(0, 99, 100), m.state(99));
        assertEquals(new Mastery.State(1, 0, 200), m.state(100));
        assertEquals(new Mastery.State(2, 299, 300), m.state(599));
        assertEquals(new Mastery.State(3, 0, 0), m.state(1_000_000));
        assertEquals(1.03, m.damageMultiplier(1_000_000), 1e-9);
    }

    @Test
    void goldCannotGoNegative() {
        var p = new PlayerProfile(UUID.randomUUID());
        p.addGold(100);
        assertTrue(p.spendGold(60));
        assertFalse(p.spendGold(50));
        assertEquals(40, p.gold());
        assertThrows(IllegalArgumentException.class, () -> p.addGold(-1));
    }

    @Test
    void skillLoadoutOnlyEquipsLearnedSkillsWithoutDuplicates() {
        var b = new SkillBook();
        assertFalse(b.equip(WeaponType.SWORD, 0, "a"));      // 안 배운 스킬
        b.learn("a");
        b.learn("b");
        assertTrue(b.equip(WeaponType.SWORD, 0, "a"));
        assertTrue(b.equip(WeaponType.SWORD, 2, "a"));       // 같은 스킬을 옮기면 원래 칸은 빈다
        assertNull(b.slot(WeaponType.SWORD, 0));
        assertEquals("a", b.slot(WeaponType.SWORD, 2));
        assertNull(b.slot(WeaponType.DAGGER, 2));             // 무기마다 따로
        assertFalse(b.equip(WeaponType.SWORD, SkillBook.SLOTS, "b"));
        assertEquals(0, b.firstEmpty(WeaponType.SWORD));
    }

    @Test
    void skillBookSurvivesSaveAndLoad() {
        var b = new SkillBook();
        b.learn("a"); b.learn("b");
        b.equip(WeaponType.BOW, 1, "a");
        b.equip(WeaponType.BOW, 3, "b");
        var copy = new SkillBook();
        copy.restore(b.encodeLearned(), b.encodeLoadouts() + ";NOPE=x|y");
        assertEquals(b.learned(), copy.learned());
        assertArrayEquals(b.loadout(WeaponType.BOW), copy.loadout(WeaponType.BOW));
        assertArrayEquals(new String[SkillBook.SLOTS], copy.loadout(WeaponType.SWORD));
    }
}
