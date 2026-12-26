package kr.jhrpg.plugin;

import kr.jhrpg.core.PlayerProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static kr.jhrpg.plugin.RpgConfig.ph;
import static kr.jhrpg.plugin.Weapons.line;

/** /판매 (상점 창의 팔기): sell.yml 에 적힌 작물·고기·생선·광물과, 완성한 요리(값은 cooking.yml)를 골드로 판다. */
public final class Market implements CommandExecutor {
    enum Group {
        CROP("농작물"), MEAT("고기"), FISH("생선"), ORE("광물");

        final String display;

        Group(String display) { this.display = display; }
    }

    record Goods(Material item, Group group, long price) {}

    /** 창의 물건 칸 (9 x 3) */
    private static final int COLS = 9, SLOTS = COLS * 3;
    /** 한 번 누를 때 파는 개수 */
    private static final int[] UNITS = {64, 10, Integer.MAX_VALUE};

    public record MarketConfig(List<Goods> goods, double jobBonus) {
        static MarketConfig load(FileConfiguration c) {
            var goods = new ArrayList<Goods>();
            for (var g : Group.values()) {
                var sec = c.getConfigurationSection("prices." + g.name());
                if (sec != null) for (var name : sec.getKeys(false)) {
                    var m = Material.matchMaterial(name);
                    if (m == null || !m.isItem()) throw new IllegalArgumentException("sell.yml: 없는 아이템: " + name);
                    long price = sec.getLong(name);
                    if (price < 1) throw new IllegalArgumentException("sell.yml: " + name + " 의 값은 1 이상");
                    if (goods.stream().anyMatch(o -> o.item == m)) throw new IllegalArgumentException("sell.yml: 두 번 적힌 아이템: " + name);
                    goods.add(new Goods(m, g, price));
                }
            }
            if (goods.size() > SLOTS) throw new IllegalArgumentException("sell.yml: 물건은 " + SLOTS + "개까지");
            double bonus = c.getDouble("job-bonus", 0.1);
            if (bonus < 0) throw new IllegalArgumentException("sell.yml: job-bonus 는 0 이상");
            return new MarketConfig(List.copyOf(goods), bonus);
        }
    }

    private final JhRpgPlugin plugin;

    public Market(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    /** n 개를 팔 때 받는 골드 */
    private long worth(Player p, Goods g, int n) {
        return Math.round(g.price * n * (1 + (plugin.careers().sellsBetter(p, g.group) ? plugin.marketConfig().jobBonus() : 0)));
    }

    private static String gold(long n) { return String.format(Locale.ROOT, "%,dG", n); }

    public void open(Player p) { open(p, 0); }

    private void open(Player p, int unit) {
        var goods = plugin.marketConfig().goods();
        var ui = new ChestUi.Page(5, plugin.shop().art(p))
                .set(0, 0, ChestUi.closeIcon(), Player::closeInventory)
                .set(0, 4, ChestUi.label(ItemStack.of(Material.CHEST), List.of(line("물건 사기", NamedTextColor.YELLOW),
                        line("상점으로 돌아갑니다", NamedTextColor.GRAY))), plugin.shop()::open);
        for (int i = 0; i < goods.size(); i++) {
            var g = goods.get(i);
            ui.set(i % COLS, 1 + i / COLS, display(p, g, unit), pl -> {
                sell(pl, List.of(g), UNITS[unit]);
                open(pl, unit);
            });
        }
        ui.set(1, 4, ChestUi.label(ItemStack.of(Material.COOKED_BEEF), List.of(line("요리 팔기", NamedTextColor.GOLD),
                line("가방에 있는 완성한 요리를 팝니다", NamedTextColor.GRAY))), pl -> dishes(pl, unit));
        unitButton(ui, unit, this::open);
        long all = goods.stream().mapToLong(g -> worth(p, g, Cooking.have(p, g.item))).sum();
        ui.set(8, 4, ChestUi.label(ItemStack.of(Material.GOLD_INGOT), List.of(line("모두 팔기", NamedTextColor.GOLD),
                line("받을 골드 : " + gold(all), all > 0 ? NamedTextColor.YELLOW : NamedTextColor.GRAY),
                line("가방에서 팔 수 있는 물건을 전부 팝니다", NamedTextColor.GRAY))), pl -> {
            sell(pl, goods, Integer.MAX_VALUE);
            open(pl, unit);
        });
        ui.open(p);
    }

    /** 한 번에 파는 개수를 바꾸는 단추 */
    private static void unitButton(ChestUi.Page ui, int unit, java.util.function.ObjIntConsumer<Player> reopen) {
        int next = (unit + 1) % UNITS.length;
        ui.set(7, 4, ChestUi.label(ItemStack.of(Material.HOPPER), List.of(line("한 번에 " + unitName(unit) + " 팔기", NamedTextColor.GOLD),
                line("누르면 " + unitName(next) + "(으)로 바꿉니다", NamedTextColor.GRAY))), pl -> reopen.accept(pl, next));
    }

    private static String unitName(int unit) { return UNITS[unit] == Integer.MAX_VALUE ? "가진 만큼" : UNITS[unit] + "개"; }

    private ItemStack display(Player p, Goods g, int unit) {
        int have = Cooking.have(p, g.item), n = Math.min(have, UNITS[unit]);
        var text = new ArrayList<Component>();
        text.add(name(g).color(have > 0 ? NamedTextColor.WHITE : NamedTextColor.GRAY));
        text.add(line(g.group.display, Weapons.LABEL));
        text.add(line("판매가 : ", NamedTextColor.GOLD).append(line("1개 " + gold(g.price), NamedTextColor.YELLOW)));
        if (plugin.careers().sellsBetter(p, g.group))
            text.add(line("직업 이점 : +" + Weapons.num(plugin.marketConfig().jobBonus() * 100) + "%", NamedTextColor.GREEN));
        text.add(line("가진 개수 : " + have, NamedTextColor.GRAY));
        text.add(n == 0 ? line("팔 물건이 없습니다", NamedTextColor.RED) : line("누르면 " + n + "개를 " + gold(worth(p, g, n)) + "에 팝니다", NamedTextColor.GRAY));
        return ChestUi.label(ItemStack.of(g.item, Math.clamp(have, 1, g.item.getMaxStackSize())), text);
    }

    // ── 요리 ──

    /** 품질이 좋을수록 비싸고, 요리사는 자기 재료로 만든 요리를 더 비싸게 판다. 넣은 약초는 값에 들지 않는다 */
    private long worth(Player p, Cooking.Meal m, int n) {
        return Math.round(m.food().price() * m.quality().power * n * (1 + (plugin.careers().sellsBetter(p, m.food()) ? plugin.marketConfig().jobBonus() : 0)));
    }

    /** 가방의 팔 수 있는 요리: 같은 것끼리 모은 개수. 열쇠는 1개짜리 아이템 */
    private Map<ItemStack, Integer> dishes(Player p) {
        var out = new LinkedHashMap<ItemStack, Integer>();
        for (var item : p.getInventory().getStorageContents()) {
            var meal = plugin.cooking().meal(item);
            if (meal != null && meal.food().price() > 0) out.merge(item.asOne(), item.getAmount(), Integer::sum);
        }
        return out;
    }

    private void dishes(Player p, int unit) {
        var have = dishes(p);
        var ui = new ChestUi.Page(5, plugin.shop().art(p))
                .set(0, 0, ChestUi.closeIcon(), Player::closeInventory)
                .set(0, 4, ChestUi.label(ItemStack.of(Material.CHEST), List.of(line("재료 팔기", NamedTextColor.YELLOW),
                        line("작물·고기·생선·광물로 돌아갑니다", NamedTextColor.GRAY))), pl -> open(pl, unit));
        if (have.isEmpty()) ui.set(4, 2, ChestUi.label(ItemStack.of(Material.BOWL), List.of(line("팔 수 있는 요리가 없습니다", NamedTextColor.WHITE),
                line("화덕(훈연기)에서 요리를 만들어 오세요", NamedTextColor.GRAY))), null);
        int i = 0;
        long all = 0;
        for (var entry : have.entrySet()) {
            var item = entry.getKey();
            var meal = plugin.cooking().meal(item);
            int count = entry.getValue(), n = Math.min(count, UNITS[unit]);
            all += worth(p, meal, count);
            if (i >= SLOTS) continue;
            var icon = item.asQuantity(Math.min(count, item.getMaxStackSize()));
            icon.editMeta(m -> {
                var lore = new ArrayList<Component>(m.hasLore() ? m.lore() : List.of());
                lore.add(Component.empty());
                lore.add(line("판매가 : ", NamedTextColor.GOLD).append(line("1개 " + gold(worth(p, meal, 1)), NamedTextColor.YELLOW)));
                if (plugin.careers().sellsBetter(p, meal.food())) lore.add(line("직업 이점 : +" + Weapons.num(plugin.marketConfig().jobBonus() * 100) + "%", NamedTextColor.GREEN));
                lore.add(line("누르면 " + n + "개를 " + gold(worth(p, meal, n)) + "에 팝니다", NamedTextColor.GRAY));
                m.lore(lore);
            });
            ui.set(i % COLS, 1 + i / COLS, icon, pl -> {
                sellDishes(pl, List.of(item), UNITS[unit]);
                dishes(pl, unit);
            });
            i++;
        }
        unitButton(ui, unit, this::dishes);
        ui.set(8, 4, ChestUi.label(ItemStack.of(Material.GOLD_INGOT), List.of(line("요리 모두 팔기", NamedTextColor.GOLD),
                line("받을 골드 : " + gold(all), all > 0 ? NamedTextColor.YELLOW : NamedTextColor.GRAY))), pl -> {
            sellDishes(pl, List.copyOf(dishes(pl).keySet()), Integer.MAX_VALUE);
            dishes(pl, unit);
        });
        ui.open(p);
    }

    private void sellDishes(Player p, List<ItemStack> kinds, int limit) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        var have = dishes(p);
        long sum = 0;
        int count = 0;
        for (var kind : kinds) {
            int n = Math.min(have.getOrDefault(kind, 0), limit);
            if (n == 0) continue;
            Cooking.take(p, kind, n);
            sum += worth(p, plugin.cooking().meal(kind), n);
            count += n;
        }
        sold(p, profile, sum, count, kinds.size() == 1 ? kinds.getFirst().getItemMeta().displayName() : line("요리", NamedTextColor.WHITE));
    }

    private static Component name(Goods g) { return Component.translatable(g.item.translationKey()).decoration(TextDecoration.ITALIC, false); }

    /** 물건마다 limit 개까지 판다. 이름이 붙거나 꾸며진 아이템은 팔지 않는다 (Cooking.have) */
    private void sell(Player p, List<Goods> goods, int limit) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        long sum = 0;
        int count = 0;
        for (var g : goods) {
            int n = Math.min(Cooking.have(p, g.item), limit);
            if (n == 0) continue;
            Cooking.take(p, g.item, n);
            sum += worth(p, g, n);
            count += n;
        }
        sold(p, profile, sum, count, goods.size() == 1 ? name(goods.getFirst()) : line("가방의 물건", NamedTextColor.WHITE));
    }

    /** 이미 꺼낸 물건의 값을 치른다. count 가 0 이면 팔 것이 없었던 것 */
    private void sold(Player p, PlayerProfile profile, long sum, int count, Component what) {
        if (count == 0) {
            p.sendMessage(plugin.config().message("sell-none"));
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            return;
        }
        profile.addGold(sum);
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 0.9f);
        p.sendMessage(plugin.config().message("sell-done", ph("price", gold(sum))).append(Component.space())
                .append(what).append(line(" x" + count, NamedTextColor.GRAY)));
    }
}
