package kr.jhrpg.plugin;

import kr.jhrpg.core.PlayerProfile;
import kr.jhrpg.core.SkillBook;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 5틱마다 마나 회복 + 이미지 HUD.
 * - 액션바: [체력 막대] [장착 권능 4칸] [마나 막대]  (리소스팩 폰트 jhrpg:hud 글리프)
 * - 상단 알림창: 보스바 2줄 (윗줄 = 장식 틀, 아랫줄 = 글자). WHITE 보스바 막대는 리소스팩에서 투명.
 * 셰이더는 쓰지 않는다.
 */
public final class Hud implements Runnable {
    private static final long PERIOD_TICKS = 5;
    private final JhRpgPlugin plugin;

    private record Notice(BossBar frame, BossBar text, long until) {}
    private final Map<UUID, Notice> notices = new ConcurrentHashMap<>();

    public Hud(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        var cfg = plugin.config();
        long now = System.currentTimeMillis();
        for (var p : plugin.getServer().getOnlinePlayers()) {
            var profile = plugin.profiles().get(p);
            if (profile == null) continue;
            double maxMana = cfg.formula().maxMana(profile);
            profile.setMana(Math.min(maxMana, profile.mana() + cfg.formula().manaRegenPerSec() * PERIOD_TICKS / 20.0));

            var weapon = plugin.weapons().held(p);
            boolean locked = Skills.shieldLocked(p, weapon);
            if (locked) {
                // 방패는 검 계열 전용: 다른 무기와 같이 들면 강한 구속
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, (int) PERIOD_TICKS + 5, 3, false, false, true));
            }
            p.sendActionBar(actionBar(p, profile, maxMana, locked));

            var n = notices.get(p.getUniqueId());
            if (n != null && n.until() < now) hideNotice(p);
        }
    }

    private Component actionBar(Player p, PlayerProfile profile, double maxMana, boolean locked) {
        var cfg = plugin.config();
        var maxHp = p.getAttribute(Attribute.MAX_HEALTH);
        double hpMax = maxHp == null ? 20 : maxHp.getValue();
        var b = Component.text();

        b.append(Component.text("Lv." + profile.level() + " ", NamedTextColor.YELLOW));
        bar(b, Glyphs.HP_BASE, p.getHealth() / hpMax, (int) Math.ceil(p.getHealth()) + "/" + (int) hpMax);
        b.append(Glyphs.space(4));

        var weapon = plugin.weapons().held(p);
        var loadout = weapon == null ? new String[SkillBook.SLOTS] : profile.skills().loadout(weapon);
        for (int i = 0; i < SkillBook.SLOTS; i++) {
            var skill = loadout[i] == null ? null : cfg.skillById().get(loadout[i]);
            b.append(Glyphs.glyph(Glyphs.SLOT_BASE + i, NamedTextColor.WHITE));
            if (skill != null) {
                long ms = plugin.skills().cooldowns.remainingMillis(Skills.cooldownKey(p, skill));
                boolean ready = ms == 0 && !locked && profile.mana() >= skill.mana();
                // 아이콘: 칸 안쪽 (3, 3)
                b.append(Glyphs.space(-Glyphs.SLOT_ADV + 3));
                b.append(Glyphs.glyph(Glyphs.ICON_BASE + skill.type().ordinal(), ready ? skill.grade().color : NamedTextColor.DARK_GRAY));
                b.append(Glyphs.space(Glyphs.SLOT_ADV - 3 - Glyphs.ICON_ADV));
                if (ms > 0) {
                    b.append(Glyphs.space(-Glyphs.SLOT_ADV));
                    b.append(Glyphs.glyph(Glyphs.SLOT_DIM, NamedTextColor.WHITE));
                    centered(b, String.valueOf((ms + 999) / 1000), Glyphs.SLOT_W, Glyphs.SLOT_ADV, NamedTextColor.WHITE);
                }
            }
            b.append(Glyphs.space(2));
        }

        b.append(Glyphs.space(2));
        bar(b, Glyphs.MP_BASE, profile.mana() / maxMana, (int) profile.mana() + "/" + (int) maxMana);
        b.append(Component.text(" " + profile.gold() + "G", NamedTextColor.GOLD));
        var food = plugin.cooking().remaining(p);
        if (food != null) b.append(Component.text(" 음식 " + food, NamedTextColor.GREEN));
        return b.build();
    }

    /** 막대 글리프 + 가운데 숫자 */
    private static void bar(TextComponent.Builder b, int base, double ratio, String label) {
        int step = (int) Math.round(Math.max(0, Math.min(1, ratio)) * 20);
        b.append(Glyphs.glyph(base + step, NamedTextColor.WHITE));
        centered(b, label, Glyphs.BAR_W, Glyphs.BAR_ADV, NamedTextColor.WHITE);
    }

    /** 방금 그린 폭 boxW(advance boxAdv) 칸의 가운데에 글자를 겹쳐 쓰고, 칸 끝으로 돌아온다 */
    private static void centered(TextComponent.Builder b, String text, int boxW, int boxAdv, NamedTextColor color) {
        int w = Glyphs.textWidth(text);
        int start = (boxW - w) / 2;
        b.append(Glyphs.space(start - boxAdv));
        b.append(Component.text(text, color));
        b.append(Glyphs.space(boxAdv - start - w));
    }

    // ── 상단 알림창 ──

    /** 화면 위쪽 장식 틀 안에 글자를 seconds 초 동안 띄운다 */
    public void notice(Player p, Component text, double seconds) {
        hideNotice(p);
        var frame = BossBar.bossBar(Glyphs.glyph(Glyphs.BANNER, NamedTextColor.WHITE), 0f, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS);
        var line = BossBar.bossBar(text, 0f, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS);
        p.showBossBar(frame); // 먼저 띄운 줄이 위 → 틀 위에 글자가 겹쳐 그려진다
        p.showBossBar(line);
        notices.put(p.getUniqueId(), new Notice(frame, line, System.currentTimeMillis() + (long) (seconds * 1000)));
    }

    public void hideNotice(Player p) {
        var n = notices.remove(p.getUniqueId());
        if (n == null) return;
        p.hideBossBar(n.frame());
        p.hideBossBar(n.text());
    }

    public long period() {
        return PERIOD_TICKS;
    }
}
