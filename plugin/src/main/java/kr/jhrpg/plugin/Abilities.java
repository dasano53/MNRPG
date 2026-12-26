package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import kr.jhrpg.core.PlayerProfile;
import kr.jhrpg.core.Stat;
import kr.jhrpg.core.WeaponType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

import static kr.jhrpg.plugin.RpgConfig.ph;
import static kr.jhrpg.plugin.Weapons.line;

/** /능력치: 레벨업 포인트 나누기, 되돌리기, 무기 숙련도. */
@SuppressWarnings("UnstableApiUsage")
final class Abilities implements CommandExecutor {
    private static final int[] STEPS = {1, 5, 10};

    private final JhRpgPlugin plugin;

    Abilities(JhRpgPlugin plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p, 0);
        return true;
    }

    /** @param step 한 번에 쓸 포인트 (STEPS 의 자리) */
    private void open(Player p, int step) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        var f = plugin.config().formula();
        var gear = plugin.gear().stats(p);
        var weapon = plugin.weapons().held(p);
        var body = List.<DialogBody>of(Ui.text(
                line("Lv." + profile.level() + "   전투 포인트 ", NamedTextColor.WHITE).append(line(profile.combatPoints() + "", NamedTextColor.YELLOW))
                        .append(line("   생활 포인트 ", NamedTextColor.WHITE)).append(line(profile.lifePoints() + "", NamedTextColor.YELLOW)),
                line(String.format("최대 체력 %.0f   최대 마나 %.0f   치명타 %.0f%%", f.maxHp(profile) + gear.hp(), f.maxMana(profile),
                        Math.min(1, f.critChance(profile) + gear.crit()) * 100), NamedTextColor.GRAY),
                line(String.format("평타 피해 x%.2f   권능 피해 x%.2f", f.attackMultiplier(profile), f.skillMultiplier(profile))
                        + (weapon == null ? "" : "   숙련 x" + String.format("%.2f", mastery(profile, weapon))), NamedTextColor.GRAY)));
        var buttons = new ArrayList<ActionButton>();
        for (var stat : Stat.values()) {
            int left = points(profile, stat), n = Math.min(STEPS[step], left);
            var label = line(stat.displayName + " ", stat.combat ? NamedTextColor.WHITE : NamedTextColor.AQUA).append(line(profile.stat(stat) + "", NamedTextColor.GOLD));
            if (n > 0) label = label.append(line("  +" + n, NamedTextColor.GREEN));
            buttons.add(plugin.ui().button(label, List.of(line(effect(stat), NamedTextColor.YELLOW),
                    line(stat.combat ? "전투 포인트: 레벨이 오를 때마다 1" : "생활 포인트: 5레벨마다 1", NamedTextColor.GRAY)), 150, pl -> spend(pl, stat, step)));
        }
        buttons.add(plugin.ui().button("한 번에 " + STEPS[step] + "씩", NamedTextColor.GRAY, 150, pl -> open(pl, (step + 1) % STEPS.length)));
        buttons.add(plugin.ui().button("무기 숙련도", NamedTextColor.LIGHT_PURPLE, 150, pl -> openMastery(pl, step)));
        buttons.add(plugin.ui().button("능력치 되돌리기", NamedTextColor.RED, 150, pl -> confirmReset(pl, step)));
        plugin.ui().show(p, Board.Art.ABILITIES, body, buttons, 2, null);
    }

    private static int points(PlayerProfile profile, Stat stat) { return stat.combat ? profile.combatPoints() : profile.lifePoints(); }

    private double mastery(PlayerProfile profile, WeaponType weapon) { return plugin.config().mastery().damageMultiplier(profile.mastery(weapon)); }

    /** 1점의 효과 */
    private String effect(Stat stat) {
        var f = plugin.config().formula();
        int levels = plugin.config().lifePointLevels();
        return switch (stat) {
            case STR -> "1점마다 평타 피해 +" + pct(f.damagePerStr()) + ", 권능 피해 +" + pct(f.damagePerStr() / 2);
            case DEX -> "1점마다 치명타 확률 +" + pct(f.critPerDex()) + "p";
            case INT -> "1점마다 권능 피해 +" + pct(f.skillDamagePerInt()) + ", 최대 마나 +" + Weapons.num(f.manaPerInt()) + ", 초당 마나 회복 +" + f.manaRegenPerInt();
            case VIT -> "1점마다 최대 체력 +" + Weapons.num(f.hpPerVit());
            case MINING -> "1점마다 채광 " + levels + "레벨만큼 강화석·세공석이 잘 나옴";
            case FISHING -> "1점마다 낚시 " + levels + "레벨만큼 강화석·보호권이 잘 나옴";
            case FARMING -> "1점마다 약초가 두 개 나올 확률 +" + pct(plugin.jobsConfig().chancePerLevel() * levels) + "p";
            case COOKING -> "1점마다 요리 " + levels + "레벨만큼 불 맞추기 칸이 넓어짐";
            case SMITHING -> "1점마다 강화 성공률 +" + pct(plugin.config().smithing().successPerLevel() * levels) + "p, 세공·각인 품질도 오름";
        };
    }

    private static String pct(double v) { return Weapons.num(v * 100) + "%"; }

    private void spend(Player p, Stat stat, int step) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        boolean ok = profile.spend(stat, Math.min(STEPS[step], points(profile, stat)));
        if (ok) changed(p, profile);
        p.playSound(p.getLocation(), ok ? Sound.ENTITY_EXPERIENCE_ORB_PICKUP : Sound.ENTITY_VILLAGER_NO, 0.7f, ok ? 1.4f : 1f);
        open(p, step);
    }

    private void changed(Player p, PlayerProfile profile) {
        plugin.profiles().applyAttributes(p);
        plugin.profiles().saveAsync(profile);
    }

    // ── 되돌리기 ──

    private void confirmReset(Player p, int step) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        long cost = plugin.config().statResetCost() * profile.level();
        plugin.ui().confirm(p, Board.Art.ABILITIES, List.of(Ui.text(
                        line("쓴 포인트를 모두 돌려받고 처음부터 다시 나눕니다.", NamedTextColor.WHITE),
                        line("비용 " + String.format("%,d", cost) + "G   (가진 골드 " + String.format("%,d", profile.gold()) + "G)",
                                profile.gold() >= cost ? NamedTextColor.YELLOW : NamedTextColor.RED))),
                Component.text("되돌리기", NamedTextColor.RED), pl -> reset(pl, step), Component.text("그만두기"), pl -> open(pl, step));
    }

    private void reset(Player p, int step) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        boolean any = java.util.Arrays.stream(Stat.values()).anyMatch(s -> profile.stat(s) > 0);
        String error = !any ? "되돌릴 포인트가 없습니다." : !profile.spendGold(plugin.config().statResetCost() * profile.level()) ? "골드가 모자랍니다." : null;
        if (error != null) {
            p.sendMessage(Component.text(error, NamedTextColor.RED));
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1f);
        } else {
            profile.resetStats();
            changed(p, profile);
            p.playSound(p.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 0.7f, 1.5f);
        }
        open(p, step);
    }

    // ── 숙련도 ──

    private void openMastery(Player p, int step) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        var rules = plugin.config().mastery();
        var lines = new ArrayList<Component>();
        lines.add(line("무기를 들고 몬스터를 잡으면 그 무기의 숙련도가 오릅니다.", NamedTextColor.WHITE));
        lines.add(line("1레벨마다 그 무기의 평타·권능 피해 +" + pct(rules.damagePerLevel()) + " (최대 " + rules.maxLevel() + "레벨)", NamedTextColor.GRAY));
        lines.add(Component.empty());
        for (var w : WeaponType.values()) {
            var s = rules.state(profile.mastery(w));
            boolean max = s.need() == 0;
            lines.add(line(w.displayName + "  Lv." + s.level() + "  ", w == plugin.weapons().held(p) ? NamedTextColor.GOLD : NamedTextColor.WHITE)
                    .append(Ui.bar(max ? 1 : (int) (s.exp() * 1000 / s.need()), max ? 1 : 1000, 12, NamedTextColor.LIGHT_PURPLE, NamedTextColor.DARK_GRAY))
                    .append(line(max ? "  최대" : String.format("  %,d / %,d", s.exp(), s.need()), NamedTextColor.GRAY)));
        }
        plugin.ui().show(p, Board.Art.ABILITIES, List.of(Ui.text(lines)), List.of(), 1, pl -> open(pl, step));
    }

    /** 들고 있는 무기의 숙련도를 올린다 */
    void train(Player p, long exp) {
        var weapon = plugin.weapons().held(p);
        var profile = plugin.profiles().get(p);
        if (weapon == null || profile == null || exp <= 0) return;
        var rules = plugin.config().mastery();
        int before = rules.state(profile.mastery(weapon)).level();
        profile.addMastery(weapon, exp);
        int now = rules.state(profile.mastery(weapon)).level();
        if (now == before) return;
        plugin.hud().notice(p, plugin.config().message("mastery-up", ph("weapon", weapon.displayName), ph("level", now)), 3);
        p.playSound(p.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 0.8f, 1.3f);
    }
}
