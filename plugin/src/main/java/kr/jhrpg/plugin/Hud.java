package kr.jhrpg.plugin;

import kr.jhrpg.core.PlayerProfile;
import kr.jhrpg.core.SkillBook;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 5틱마다 마나 회복 + 이미지 HUD.
 * - 액션바: 핫바 왼쪽에 [레벨 보석] [체력 막대] 와 그 밑의 [골드] [음식], 오른쪽에 [마나 막대] 와 그 밑의 [장착 권능 4칸].
 *   채팅은 화면 밑에서 40 위부터 그려지므로 모두 그 아래에 놓는다. 그러지 않으면 채팅 글과 겹친다.
 * - 짧은 알림(say): 막대와 함께 액션바의 제자리에 잠시 띄운다. sendActionBar 를 바로 부르면 막대에 덮여 읽을 수 없다
 * - 경험치: 대륙과 던전에서는 기본 경험치 막대 자리에 이 게임의 경험치를 보여 준다 (화면에만. 실제 마크 경험치는 그대로)
 *  (리소스팩 폰트 jhrpg:hud 글리프)
 * - 상단 알림창: 보스바 2줄 (윗줄 = 장식 틀, 아랫줄 = 글자). WHITE 보스바 막대는 리소스팩에서 투명.
 * 셰이더는 쓰지 않는다.
 */
public final class Hud implements Runnable {
    private static final long PERIOD_TICKS = 5;
    private final JhRpgPlugin plugin;

    private record Notice(BossBar frame, BossBar text, long until) {}
    private final Map<UUID, Notice> notices = new ConcurrentHashMap<>();
    private record Say(Component text, int width, long until) {}
    private final Map<UUID, Say> says = new ConcurrentHashMap<>();
    /** 화면 가운데에서 왼쪽 묶음과 오른쪽 묶음이 시작하는 곳. 가장 좁은 창(427)에서도 화면 안에 든다 */
    private static final int LEFT = -212, RIGHT = 95;
    private final Set<UUID> rpgExp = ConcurrentHashMap.newKeySet();

    public Hud(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        var cfg = plugin.config();
        long now = System.currentTimeMillis();
        says.values().removeIf(s -> s.until < now);
        for (var p : plugin.getServer().getOnlinePlayers()) {
            var profile = plugin.profiles().get(p);
            if (profile == null) continue;
            double maxMana = cfg.formula().maxMana(profile);
            profile.setMana(Math.min(maxMana, profile.mana() + cfg.formula().manaRegen(profile) * PERIOD_TICKS / 20.0));

            var weapon = plugin.weapons().held(p);
            boolean locked = Skills.shieldLocked(p, weapon);
            if (locked) {
                // 방패는 검 계열 전용: 다른 무기와 같이 들면 강한 구속
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, (int) PERIOD_TICKS + 5, 3, false, false, true));
            }
            p.sendActionBar(actionBar(p, profile, maxMana, locked));
            exp(p, profile);

            var n = notices.get(p.getUniqueId());
            if (n != null && n.until() < now) hideNotice(p);
        }
    }

    /** 야생으로 가면 마크 경험치를 돌려 보여 준다 (마법 부여에 쓰므로) */
    private void exp(Player p, PlayerProfile profile) {
        if (p.getWorld().getName().equals(Continent.WORLD) || plugin.dungeons().inside(p)) {
            boolean max = profile.level() >= plugin.progress().levelCap();
            p.sendExperienceChange(max ? 1 : Math.clamp((float) profile.exp() / plugin.config().leveling().expToNext(profile.level()), 0, 1), 0);
            rpgExp.add(p.getUniqueId());
        } else if (rpgExp.remove(p.getUniqueId())) p.sendExperienceChange(p.getExp(), p.getLevel());
    }

    /** 액션바 자리에 짧은 글을 seconds 초 동안 띄운다 */
    void say(Player p, Component text, double seconds) {
        says.put(p.getUniqueId(), new Say(text, Board.width(PlainTextComponentSerializer.plainText().serialize(text)), System.currentTimeMillis() + (long) (seconds * 1000)));
        var profile = plugin.profiles().get(p);
        if (profile == null) p.sendActionBar(text);
        else p.sendActionBar(actionBar(p, profile, plugin.config().formula().maxMana(profile), Skills.shieldLocked(p, plugin.weapons().held(p))));
    }

    void say(Player p, Component text) { say(p, text, 1.6); }

    /** 전체 폭이 0 이 되게 이어 붙여, 글자의 시작이 늘 화면 한가운데다 */
    private Component actionBar(Player p, PlayerProfile profile, double maxMana, boolean locked) {
        var cfg = plugin.config();
        var maxHp = p.getAttribute(Attribute.MAX_HEALTH);
        double hpMax = maxHp == null ? 20 : maxHp.getValue();
        var b = Component.text();

        // 왼쪽: 레벨, 체력, 골드, 음식
        b.append(Glyphs.space(LEFT)).append(Glyphs.glyph(Glyphs.GEM, NamedTextColor.WHITE));
        centered(b, "bar", String.valueOf(profile.level()), Glyphs.GEM_W, Glyphs.GEM_ADV, NamedTextColor.YELLOW);
        b.append(Glyphs.space(2));
        bar(b, Glyphs.HP_BASE, Glyphs.HP_LABEL_W, p.getHealth() / hpMax, (int) Math.ceil(p.getHealth()) + "/" + (int) hpMax);
        b.append(Glyphs.space(-Glyphs.GEM_ADV - 2 - Glyphs.BAR_ADV));
        icon(b, Glyphs.COIN, "gold", String.format("%,d", profile.gold()), NamedTextColor.GOLD);
        var food = plugin.cooking().remaining(p);
        if (food != null) icon(b, Glyphs.BOWL, "food", food, NamedTextColor.GREEN);

        // 오른쪽: 마나, 권능
        b.append(Glyphs.space(RIGHT - LEFT));
        bar(b, Glyphs.MP_BASE, Glyphs.MP_LABEL_W, profile.mana() / maxMana, (int) profile.mana() + "/" + (int) maxMana);
        b.append(Glyphs.space(-Glyphs.BAR_ADV));
        var weapon = plugin.weapons().held(p);
        var loadout = weapon == null ? new String[SkillBook.SLOTS] : profile.skills().loadout(weapon);
        var busy = weapon == null ? null : plugin.skills().busy(p, weapon);
        for (int i = 0; i < SkillBook.SLOTS; i++) {
            var skill = loadout[i] == null ? null : cfg.skillById().get(loadout[i]);
            // 지금 쓰면 연계가 되는 칸은 테두리가 밝은 초록이 된다
            b.append(Glyphs.glyph(Glyphs.SLOT_BASE + i, skill != null && busy == null && plugin.skills().ready(p, skill) != null ? NamedTextColor.GREEN : NamedTextColor.WHITE));
            if (skill != null) {
                long ms = busy != null ? busy.ms() : plugin.skills().cooldowns.remainingMillis(Skills.cooldownKey(p, skill));
                boolean ready = ms == 0 && !locked && profile.mana() >= skill.mana();
                // 아이콘: 칸 안쪽 (3, 3)
                b.append(Glyphs.space(-Glyphs.SLOT_ADV + 3));
                b.append(Glyphs.skill(skill.id(), ready ? NamedTextColor.WHITE : NamedTextColor.DARK_GRAY));
                b.append(Glyphs.space(Glyphs.SLOT_ADV - 3 - Glyphs.ICON_ADV));
                if (ms > 0) {
                    b.append(Glyphs.space(-Glyphs.SLOT_ADV));
                    b.append(Glyphs.glyph(Glyphs.SLOT_DIM, NamedTextColor.WHITE));
                    centered(b, "slot", String.valueOf((ms + 999) / 1000), Glyphs.SLOT_W, Glyphs.SLOT_ADV, NamedTextColor.WHITE);
                }
            }
            b.append(Glyphs.space(2));
        }
        b.append(Glyphs.space(-RIGHT - SkillBook.SLOTS * (Glyphs.SLOT_ADV + 2)));

        var say = says.get(p.getUniqueId());
        if (say != null) b.append(Glyphs.space(-(say.width / 2))).append(say.text).append(Glyphs.space(say.width / 2 - say.width));
        return b.build();
    }

    /** 그림과 숫자를 쓰고 처음 자리로 돌아온다 */
    private static void icon(TextComponent.Builder b, int glyph, String row, String text, NamedTextColor color) {
        b.append(Glyphs.glyph(glyph, NamedTextColor.WHITE)).append(Glyphs.space(3)).append(Glyphs.low(row, text, color));
        b.append(Glyphs.space(-Glyphs.COIN_ADV - 3 - Glyphs.textWidth(text)));
    }

    /** 막대 글리프 + 가운데 숫자 */
    private static void bar(TextComponent.Builder b, int base, int labelW, double ratio, String label) {
        int step = (int) Math.round(Math.max(0, Math.min(1, ratio)) * 20);
        b.append(Glyphs.glyph(base + step, NamedTextColor.WHITE));
        centered(b, "bar", label, labelW, Glyphs.BAR_ADV, NamedTextColor.WHITE);
    }

    /** 방금 그린 폭 boxW(advance boxAdv) 칸의 가운데에 글자를 겹쳐 쓰고, 칸 끝으로 돌아온다 */
    private static void centered(TextComponent.Builder b, String row, String text, int boxW, int boxAdv, NamedTextColor color) {
        int w = Glyphs.textWidth(text);
        int start = (boxW - w) / 2;
        b.append(Glyphs.space(start - boxAdv));
        b.append(Glyphs.low(row, text, color));
        b.append(Glyphs.space(boxAdv - start - w));
    }

    /** 화면 가운데의 큰 글자. 굵은 글씨는 같은 글자를 어긋나게 두 번 그리고 그림자도 네 배로 커져 겹쳐 보이므로, 보통 굵기에 옅은 그림자를 쓴다 */
    static Component big(String text, net.kyori.adventure.text.format.TextColor color) {
        return Component.text(text, color).shadowColor(net.kyori.adventure.text.format.ShadowColor.shadowColor(0, 0, 0, 90));
    }

    // ── 상단 알림창 ──

    /** 화면 위쪽 장식 틀 안에 글자를 seconds 초 동안 띄운다 */
    public void notice(Player p, Component text, double seconds) {
        hideNotice(p);
        boolean wide = Board.width(PlainTextComponentSerializer.plainText().serialize(text)) > Glyphs.BANNER_ROOM;
        var art = wide ? Glyphs.glyph(Glyphs.BANNER_WIDE, NamedTextColor.WHITE).append(Glyphs.space(-1)).append(Glyphs.glyph(Glyphs.BANNER_WIDE + 1)) : Glyphs.glyph(Glyphs.BANNER, NamedTextColor.WHITE);
        var frame = BossBar.bossBar(art, 0f, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS);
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
