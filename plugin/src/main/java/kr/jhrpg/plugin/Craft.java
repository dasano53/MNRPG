package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import kr.jhrpg.core.WeaponType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

import static kr.jhrpg.plugin.RpgConfig.ph;
import static kr.jhrpg.plugin.Weapons.line;

/**
 * 최종 장비 제작 창 (/제작). gear.yml 에서 craft: true 인 등급을 만든다.
 * 바로 아래 등급의 같은 장비를 주 손에 들고 만들며, 그 장비가 바뀌므로 강화 수치가 이어진다.
 */
@SuppressWarnings("UnstableApiUsage")
public final class Craft {
    private final JhRpgPlugin plugin;

    Craft(JhRpgPlugin plugin) { this.plugin = plugin; }

    /** 제작으로 만드는 등급, 없으면 null */
    GearConfig.Tier tier() {
        return plugin.gearConfig().tiers().stream().filter(GearConfig.Tier::craft).findFirst().orElse(null);
    }

    /** 만들 수 있는 것마다 재료가 되는 바로 아래 등급 장비 */
    private List<ItemStack> bases(GearConfig.Tier tier) {
        var tiers = plugin.gearConfig().tiers();
        var base = tiers.get(tiers.indexOf(tier) - 1);
        var out = new ArrayList<ItemStack>();
        for (var type : WeaponType.values()) out.add(plugin.weapons().create(type, base));
        for (var def : plugin.gearConfig().gear().values()) {
            var next = plugin.gearConfig().next(def);
            if (next != null && next.tier().craft()) out.add(plugin.gear().create(def));
        }
        return out;
    }

    /** 만들 장비 고르기 */
    public void open(Player p) {
        var tier = tier();
        if (tier == null) {
            p.sendMessage(line("지금은 제작할 수 있는 장비가 없습니다.", NamedTextColor.RED));
            return;
        }
        var color = TextColor.color(tier.color());
        var buttons = new ArrayList<ActionButton>();
        for (var base : bases(tier)) {
            var up = plugin.weapons().upgrade(base);
            var tip = new ArrayList<Component>(List.of(line("재료 장비: " + up.from(), NamedTextColor.WHITE)));
            tip.addAll(plugin.weapons().costLines(p, up.tier()));
            buttons.add(plugin.ui().button(line(up.to(), color), tip, 134, pl -> open(pl, base)));
        }
        plugin.ui().show(p, Board.Art.FORGE, List.of(Ui.text(
                line(tier.name() + " 장비", color).append(line("  보스 재료를 모아 만드는 최종 장비", NamedTextColor.WHITE)),
                line("마우스를 올리면 필요한 재료가 보입니다.", NamedTextColor.GRAY))), buttons, 3, null);
    }

    private void open(Player p, ItemStack base) {
        var up = plugin.weapons().upgrade(base);
        if (up == null || !up.tier().craft()) return;
        var tier = up.tier();
        boolean held = held(p, up) != null;
        var info = new ArrayList<Component>(up.change());
        info.add(line(up.from() + (held ? " (주 손에 듦)" : " 을(를) 주 손에 들어야 함"), held ? NamedTextColor.WHITE : NamedTextColor.RED));
        info.addAll(plugin.weapons().costLines(p, tier));
        info.add(line("강화 수치는 이어지고 반드시 성공합니다.", NamedTextColor.GRAY));
        boolean can = held && plugin.weapons().missing(p, tier) == null;
        var tips = tier.cost().keySet().stream().map(plugin.gearConfig().parts()::get)
                .map(part -> line(part.name() + ": " + part.from(), TextColor.color(part.color()))).toList();
        var result = up.apply().apply(base.clone());
        plugin.ui().show(p, Board.Art.FORGE_ITEM, result, List.of(Ui.text(info)), List.of(),
                List.of(plugin.ui().button(line("제작하기", can ? TextColor.color(tier.color()) : NamedTextColor.GRAY), tips, 150, pl -> craft(pl, base))),
                1, this::open);
    }

    /** 주 손에 든 장비로 같은 것을 만들 수 있으면 그 길, 아니면 null */
    private Weapons.Upgrade held(Player p, Weapons.Upgrade wanted) {
        var up = plugin.weapons().upgrade(p.getInventory().getItemInMainHand());
        return up != null && up.to().equals(wanted.to()) && up.from().equals(wanted.from()) ? up : null;
    }

    /** 누른 순간의 손과 재료로 다시 확인하고 만든다 */
    private void craft(Player p, ItemStack base) {
        var up = plugin.weapons().upgrade(base);
        if (up == null || !up.tier().craft()) return;
        var tier = up.tier();
        var missing = held(p, up) == null ? up.from() + "을(를) 주 손에 들어 주세요." : plugin.weapons().missing(p, tier);
        if (missing != null) {
            p.sendMessage(line(missing, NamedTextColor.RED));
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.5f);
            open(p, base);
            return;
        }
        if (!Weapons.single(p)) return;
        plugin.weapons().pay(p, tier);
        plugin.smith().worked(p, 100);
        plugin.quests().progress(p, QuestConfig.Type.PROMOTE, tier.id(), 1);
        var item = p.getInventory().getItemInMainHand();
        item = up.apply().apply(item);
        p.getInventory().setItemInMainHand(item);
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, 0.8f, 0.7f);
        p.getWorld().playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 0.8f);
        plugin.sprites().play(p.getLocation().add(0, p.getHeight() + 0.8, 0), "item-upgrade", 3, 1, null);
        plugin.getServer().broadcast(plugin.config().message("weapon-crafted", ph("player", p.getName()), ph("weapon", up.to())));
        plugin.ui().show(p, Board.Art.FORGE_SUCCESS, item, List.of(Ui.text(
                line(up.to() + " 완성!", TextColor.color(tier.color())),
                line("강화 수치가 그대로 이어졌습니다.", NamedTextColor.WHITE))), List.of(), List.of(), 1, null);
    }
}
