package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import kr.jhrpg.core.WeaponType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

import static kr.jhrpg.plugin.RpgConfig.ph;
import static kr.jhrpg.plugin.Weapons.line;

/**
 * 최종 무기 제작 창 (/제작). gear.yml 에서 craft: true 인 등급을 만든다.
 * 같은 종류의 바로 아래 등급 무기를 주 손에 들고 만들며, 그 무기가 바뀌므로 강화 수치가 이어진다.
 */
@SuppressWarnings("UnstableApiUsage")
public final class Craft {
    private final JhRpgPlugin plugin;

    Craft(JhRpgPlugin plugin) { this.plugin = plugin; }

    /** 제작으로 만드는 등급, 없으면 null */
    GearConfig.Tier tier() {
        return plugin.gearConfig().tiers().stream().filter(GearConfig.Tier::craft).findFirst().orElse(null);
    }

    private GearConfig.Tier base(GearConfig.Tier tier) {
        var tiers = plugin.gearConfig().tiers();
        return tiers.get(tiers.indexOf(tier) - 1);
    }

    /** 무기 고르기 */
    public void open(Player p) {
        var tier = tier();
        if (tier == null) {
            p.sendMessage(line("지금은 제작할 수 있는 무기가 없습니다.", NamedTextColor.RED));
            return;
        }
        var info = new ArrayList<Component>();
        info.add(line(tier.name() + " 무기", TextColor.color(tier.color())).append(line("  재료를 모아 만드는 최종 무기", NamedTextColor.WHITE)));
        info.addAll(plugin.weapons().costLines(p, tier));
        var buttons = new ArrayList<ActionButton>();
        for (var type : WeaponType.values()) buttons.add(plugin.ui().button(line(tier.weaponName(type), TextColor.color(tier.color())),
                List.of(line("재료 무기: " + base(tier).weaponName(type), NamedTextColor.GRAY)), 134, pl -> open(pl, type)));
        plugin.ui().show(p, Board.Art.FORGE, List.of(Ui.text(info)), buttons, 3, null);
    }

    private void open(Player p, WeaponType type) {
        var tier = tier();
        if (tier == null) return;
        var base = base(tier);
        boolean held = holds(p, type, base);
        double damage = plugin.config().weapons().get(type).damage();
        var info = new ArrayList<Component>();
        info.add(line(String.format("공격력 %.1f ▶ %.1f", damage * base.power(), damage * tier.power()), NamedTextColor.GREEN));
        info.add(line(base.weaponName(type) + (held ? " (주 손에 듦)" : " 을(를) 주 손에 들어야 함"), held ? NamedTextColor.WHITE : NamedTextColor.RED));
        info.addAll(plugin.weapons().costLines(p, tier));
        info.add(line("강화 수치는 이어지고 반드시 성공합니다.", NamedTextColor.GRAY));
        boolean can = held && plugin.weapons().missing(p, tier) == null;
        var tips = tier.cost().keySet().stream().map(plugin.gearConfig().parts()::get)
                .map(part -> line(part.name() + ": " + part.from(), TextColor.color(part.color()))).toList();
        plugin.ui().show(p, Board.Art.FORGE_ITEM, plugin.weapons().create(type, tier), List.of(Ui.text(info)), List.of(),
                List.of(plugin.ui().button(line("제작하기", can ? TextColor.color(tier.color()) : NamedTextColor.GRAY), tips, 150, pl -> craft(pl, type))),
                1, this::open);
    }

    private boolean holds(Player p, WeaponType type, GearConfig.Tier base) {
        var item = p.getInventory().getItemInMainHand();
        return plugin.weapons().of(item) == type && plugin.weapons().tier(item).equals(base);
    }

    /** 누른 순간의 손과 재료로 다시 확인하고 만든다 */
    private void craft(Player p, WeaponType type) {
        var tier = tier();
        if (tier == null) return;
        var missing = holds(p, type, base(tier)) ? plugin.weapons().missing(p, tier) : base(tier).weaponName(type) + "을(를) 주 손에 들어 주세요.";
        if (missing != null) {
            p.sendMessage(line(missing, NamedTextColor.RED));
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.5f);
            open(p, type);
            return;
        }
        plugin.weapons().pay(p, tier);
        var item = p.getInventory().getItemInMainHand();
        plugin.weapons().promote(item, tier);
        p.getInventory().setItemInMainHand(item);
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, 0.8f, 0.7f);
        p.getWorld().playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 0.8f);
        plugin.sprites().play(p.getLocation().add(0, p.getHeight() + 0.8, 0), "item-upgrade", 3, 1, null);
        plugin.getServer().broadcast(plugin.config().message("weapon-crafted", ph("player", p.getName()), ph("weapon", tier.weaponName(type))));
        plugin.ui().show(p, Board.Art.FORGE_SUCCESS, item, List.of(Ui.text(
                line(tier.weaponName(type) + " 완성!", TextColor.color(tier.color())),
                line("강화 수치가 그대로 이어졌습니다.", NamedTextColor.WHITE))), List.of(), List.of(), 1, null);
    }
}
