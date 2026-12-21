package kr.jhrpg.plugin;

import kr.jhrpg.plugin.GearConfig.ShopEntry;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;

/** /상점: gear.yml 의 shop 목록을 골드로 산다. 클릭 1번 = 1묶음 구매. */
public final class Shop implements Listener, CommandExecutor {
    private final JhRpgPlugin plugin;

    public Shop(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    /** 보여 줄 때 쓴 목록을 들고 있어, 열린 사이에 /rpg reload 되어도 화면과 가격이 어긋나지 않는다 */
    static final class Screen implements InventoryHolder {
        List<ShopEntry> entries;
        Inventory inventory;

        @Override
        public Inventory getInventory() { return inventory; }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    public void open(Player p) {
        var s = new Screen();
        s.entries = plugin.gearConfig().shop();
        s.inventory = plugin.getServer().createInventory(s, 54, Component.text("상점"));
        for (int i = 0; i < s.entries.size(); i++) {
            var entry = s.entries.get(i);
            var icon = item(entry.spec(), entry.amount(), false);
            icon.editMeta(m -> {
                var lore = new ArrayList<Component>(m.hasLore() ? m.lore() : List.of());
                lore.add(Component.empty());
                lore.add(Weapons.line("가격 " + entry.price() + "G", NamedTextColor.GOLD));
                lore.add(Weapons.line("클릭하여 구매", NamedTextColor.YELLOW));
                m.lore(lore);
            });
            s.inventory.setItem(i, icon);
        }
        renderGold(p, s);
        p.openInventory(s.inventory);
    }

    private void renderGold(Player p, Screen s) {
        var profile = plugin.profiles().get(p);
        var gold = ItemStack.of(Material.GOLD_INGOT);
        gold.editMeta(m -> m.displayName(Weapons.line("보유 골드 " + (profile == null ? 0 : profile.gold()) + "G", NamedTextColor.GOLD)));
        s.inventory.setItem(49, gold);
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

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Screen s)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != s.inventory) return;
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= s.entries.size()) return;
        var entry = s.entries.get(slot);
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
        var name = item.getItemMeta().hasDisplayName() ? item.getItemMeta().displayName() : Component.translatable(item.translationKey());
        p.sendMessage(plugin.config().message("shop-bought", ph("price", entry.price()))
                .append(Component.space()).append(name).append(Component.text(" x" + item.getAmount(), NamedTextColor.GRAY)));
        renderGold(p, s);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Screen) e.setCancelled(true);
    }
}
