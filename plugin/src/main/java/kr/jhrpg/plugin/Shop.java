package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import kr.jhrpg.plugin.GearConfig.ShopEntry;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;

/** /상점 (Dialog 창): gear.yml 의 shop 목록을 골드로 산다. 목록 → 물건 창(그림·설명) → 구매. */
public final class Shop implements CommandExecutor {
    private final JhRpgPlugin plugin;

    public Shop(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    private long gold(Player p) {
        var profile = plugin.profiles().get(p);
        return profile == null ? 0 : profile.gold();
    }

    private static Component name(ItemStack item) {
        var meta = item.getItemMeta();
        return meta != null && meta.hasDisplayName() ? meta.displayName() : Component.translatable(item.translationKey());
    }

    public void open(Player p) {
        long gold = gold(p);
        var buttons = new ArrayList<ActionButton>();
        for (var entry : plugin.gearConfig().shop()) {
            var icon = item(entry.spec(), entry.amount(), false);
            var meta = icon.getItemMeta();
            var tip = new ArrayList<Component>(meta != null && meta.hasLore() ? meta.lore() : List.of());
            var label = Component.text().append(name(icon))
                    .append(Component.text(icon.getAmount() > 1 ? " x" + icon.getAmount() : "", NamedTextColor.GRAY))
                    .append(Component.text("  " + entry.price() + "G", gold >= entry.price() ? NamedTextColor.GOLD : NamedTextColor.RED))
                    .build();
            buttons.add(plugin.ui().button(label, tip, 190, pl -> detail(pl, entry)));
        }
        plugin.ui().show(p, Board.Art.SHOP, List.of(Ui.text(
                Weapons.line("보유 골드 " + gold + "G", NamedTextColor.GOLD),
                Weapons.line("물건을 눌러 자세히 보고 살 수 있습니다.", NamedTextColor.GRAY))), buttons, 2, null);
    }

    private void detail(Player p, ShopEntry entry) {
        var icon = item(entry.spec(), entry.amount(), false);
        long gold = gold(p);
        var desc = new ArrayList<Component>();
        desc.add(name(icon).append(Component.text(icon.getAmount() > 1 ? " x" + icon.getAmount() : "", NamedTextColor.GRAY)));
        desc.add(Weapons.line("가격 " + entry.price() + "G  (보유 " + gold + "G)", gold >= entry.price() ? NamedTextColor.GOLD : NamedTextColor.RED));
        if (icon.getItemMeta() != null && icon.getItemMeta().hasLore()) desc.addAll(icon.getItemMeta().lore());
        var buy = plugin.ui().button(Component.text("구매  " + entry.price() + "G", NamedTextColor.YELLOW), List.of(), 160, pl -> {
            buy(pl, entry);
            detail(pl, entry);
        });
        plugin.ui().show(p, Board.Art.SHOP_ITEM, icon, List.of(Ui.text(desc)), List.of(), List.of(buy), 1, this::open);
    }

    /**
     * 상점/드롭 공용 아이템 만들기. spec: protect_scroll | enhance_stone | skill_card:<등급> | gear:<id> | 바닐라 아이템.
     * forReal=false 면 진열용(스킬 카드는 어떤 권능이 나올지 모르니 대표 그림만).
     */
    ItemStack item(String spec, int amount, boolean forReal) {
        if (spec.equals("protect_scroll")) return plugin.enhanceGui().protectScroll(amount);
        if (spec.equals("enhance_stone")) return plugin.jobs().stone(amount);
        if (spec.startsWith("gear:")) {
            var item = plugin.gear().create(plugin.gearConfig().gear().get(spec.substring(5)));
            item.setAmount(amount);
            return item;
        }
        if (spec.startsWith("skill_card:")) {
            var grade = RpgConfig.Grade.valueOf(spec.substring(11));
            var pool = plugin.config().skillById().values().stream().filter(sk -> sk.grade() == grade).toList();
            if (forReal) {
                if (pool.isEmpty()) return null;
                var card = plugin.skills().card(pool.get(ThreadLocalRandom.current().nextInt(pool.size())));
                card.setAmount(amount);
                return card;
            }
            var icon = ItemStack.of(Material.PAPER, amount);
            icon.editMeta(m -> {
                m.displayName(Weapons.line("[" + grade.displayName + "] 무작위 권능 카드", grade.color));
                m.lore(Weapons.lines(NamedTextColor.GRAY, grade.displayName + " 등급 권능 중 하나가 나옵니다."));
            });
            return icon;
        }
        return ItemStack.of(Material.matchMaterial(spec), amount);
    }

    private void buy(Player p, ShopEntry entry) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        var item = item(entry.spec(), entry.amount(), true);
        if (item == null) return;
        if (p.getInventory().firstEmpty() == -1) {
            p.sendMessage(plugin.config().message("shop-full"));
            return;
        }
        if (!profile.spendGold(entry.price())) {
            p.sendMessage(plugin.config().message("shop-no-gold", ph("price", entry.price())));
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            return;
        }
        for (var left : p.getInventory().addItem(item).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
        p.sendMessage(plugin.config().message("shop-bought", ph("price", entry.price()))
                .append(Component.space()).append(name(item)).append(Component.text(" x" + item.getAmount(), NamedTextColor.GRAY)));
    }
}
