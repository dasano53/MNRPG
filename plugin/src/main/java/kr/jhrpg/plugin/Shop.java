package kr.jhrpg.plugin;

import kr.jhrpg.plugin.GearConfig.Goods;
import kr.jhrpg.plugin.GearConfig.ShopEntry;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;

/** /상점 (상자형 창): gear.yml 의 shop 목록을 골드로 산다. 물건을 누르면 바로 산다. */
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

    private static final int COLS = Goods.COLS, ROWS = Goods.ROWS, PER_PAGE = COLS * ROWS;

    public void open(Player p) { open(p, Goods.GEAR); }

    /** 상점 틀과 지갑의 골드 (사기·팔기 공용) */
    ChestUi.Art art(Player p) { return art(p, ChestUi.SHOP_TOP, ChestUi.SHOP_BODY); }

    ChestUi.Art art(Player p, int top, int body) {
        long gold = gold(p);
        var digits = String.format(Locale.ROOT, "%,d", gold);
        if (digits.length() > 9) digits = Long.toString(gold); // 표시 칸에 9글자까지 들어간다
        return new ChestUi.Art(top, body).number(64, digits, TextColor.color(0xFFE9A8));
    }

    /** 맨 윗줄은 갈래, 가운데 세 줄은 물건, 맨 아랫줄은 지갑과 팔기 */
    private void open(Player p, Goods goods) {
        long gold = gold(p);
        var art = art(p);
        for (var g : Goods.values()) art.put(25 + g.ordinal() * 36, ChestUi.SHOP_TAB + g.ordinal() * 2 + (g == goods ? 0 : 1), 36);
        var page = new ChestUi.Page(2 + ROWS, art).exit(0, p, plugin.menu())
                .set(7, ROWS + 1, ChestUi.label(ItemStack.of(Material.WHEAT), List.of(Weapons.line("물건 팔기", NamedTextColor.GOLD),
                        Weapons.line("작물·고기·생선·광물을 골드로 바꿉니다", NamedTextColor.GRAY))), plugin.market()::open)
                .set(8, ROWS + 1, ChestUi.icon("gui/sell", List.of(Weapons.line("잡템 팔기", NamedTextColor.GOLD),
                        Weapons.line("몬스터에게서 얻은 잡템을 골드로 바꿉니다", NamedTextColor.GRAY))), this::sell);
        for (var g : Goods.values()) {
            var tip = ChestUi.blank(List.of(Weapons.line(g.display, g == goods ? NamedTextColor.YELLOW : NamedTextColor.WHITE), Weapons.line(g.tip, NamedTextColor.GRAY)));
            for (int c = 1; c <= 2; c++) page.set(g.ordinal() * 2 + c, 0, tip, q -> open(q, g));
        }
        var rows = plugin.gearConfig().shop().get(goods);
        for (int row = 0; row < rows.size(); row++) for (int col = 0; col < rows.get(row).size(); col++) {
            var entry = rows.get(row).get(col);
            page.set(col, 1 + row, display(entry, gold), q -> {
                buy(q, entry);
                open(q, goods);
            });
        }
        page.open(p);
    }

    // ── 잡템 팔기 ──

    /** 가진 잡템을 종류마다 한 칸씩. 누르면 그 종류를 모두 판다 */
    void sell(Player p) {
        var digits = String.format(Locale.ROOT, "%,d", gold(p));
        if (digits.length() > 9) digits = Long.toString(gold(p));
        var ui = new ChestUi.Page(2 + ROWS, new ChestUi.Art(ChestUi.SHOP_TOP, ChestUi.SHOP_BODY).number(64, digits, TextColor.color(0xFFE9A8)))
                .exit(0, p, plugin.menu())
                .set(7, 0, ChestUi.icon("gui/prev", List.of(Weapons.line("상점으로", NamedTextColor.WHITE))), this::open);
        int slot = 0;
        long all = 0;
        for (var part : plugin.gearConfig().parts().values()) {
            int n = part.price() <= 0 ? 0 : plugin.weapons().countParts(p, part.id());
            if (n == 0 || slot >= PER_PAGE) continue;
            boolean keep = plugin.gearConfig().craftable(part.id());
            if (!keep) all += part.price() * n;
            var icon = plugin.weapons().part(part, Math.min(64, n));
            icon.editMeta(m -> {
                var lore = new ArrayList<>(m.lore());
                lore.add(Component.empty());
                lore.add(Weapons.line(String.format(Locale.ROOT, "%d개 모두 팔면 %,dG", n, part.price() * n), NamedTextColor.YELLOW));
                if (keep) lore.add(Weapons.line("승급 재료라서 한꺼번에 팔기에서는 빠집니다", NamedTextColor.AQUA));
                lore.add(Weapons.line("누르면 바로 팝니다", NamedTextColor.GRAY));
                m.lore(lore);
            });
            ui.set(slot % COLS, 1 + slot / COLS, icon, pl -> { sold(pl, List.of(part.id())); sell(pl); });
            slot++;
        }
        var tip = all > 0 ? List.of(Weapons.line("잡템 모두 팔기", NamedTextColor.GOLD), Weapons.line(String.format(Locale.ROOT, "받는 골드 %,dG", all), NamedTextColor.YELLOW), Weapons.line("승급 재료로 쓰는 것은 남깁니다", NamedTextColor.GRAY))
                : List.of(Weapons.line("한꺼번에 팔 잡템이 없습니다", NamedTextColor.GRAY));
        ui.set(8, ROWS + 1, ChestUi.icon("gui/sell", tip), pl -> {
            sold(pl, plugin.gearConfig().parts().values().stream().filter(x -> x.price() > 0 && !plugin.gearConfig().craftable(x.id())).map(GearConfig.Part::id).toList());
            sell(pl);
        });
        ui.open(p);
    }

    /** 이 종류들을 있는 만큼 판다. 값은 누른 순간의 개수로 다시 센다 */
    private void sold(Player p, List<String> ids) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        long sum = 0;
        int count = 0;
        for (var id : ids) {
            int n = plugin.weapons().countParts(p, id);
            if (n == 0) continue;
            plugin.weapons().takeParts(p, java.util.Map.of(id, n));
            sum += plugin.gearConfig().parts().get(id).price() * n;
            count += n;
        }
        if (count == 0) return;
        profile.addGold(sum);
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 0.8f);
        p.sendMessage(Component.text(String.format(Locale.ROOT, "잡템 %d개를 팔아 %,dG 를 받았습니다.", count, sum), NamedTextColor.GOLD));
    }

    /** 진열용 아이템: 원래 설명 아래에 가격을 붙인다 */
    private ItemStack display(ShopEntry entry, long gold) {
        var icon = item(entry.spec(), entry.amount(), false);
        boolean enough = gold >= entry.price();
        icon.editMeta(m -> {
            var lore = new ArrayList<Component>(m.hasLore() ? m.lore() : List.of());
            if (!lore.isEmpty()) lore.add(Component.empty());
            lore.add(Weapons.line("구매가 : ", NamedTextColor.GOLD)
                    .append(Weapons.line(entry.price() == 0 ? "무료" : String.format(Locale.ROOT, "%,dG", entry.price()), enough ? NamedTextColor.YELLOW : NamedTextColor.RED)));
            lore.add(enough ? Weapons.line("누르면 바로 삽니다", NamedTextColor.GRAY) : Weapons.line("골드가 부족합니다", NamedTextColor.RED));
            m.lore(lore);
        });
        return icon;
    }

    /**
     * 상점/드롭 공용 아이템 만들기. spec: protect_scroll | enhance_stone | skill_card:<등급> | gear:<id> | weapon:<종류> | 바닐라 아이템.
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
        if (spec.startsWith("weapon:")) return plugin.weapons().create(kr.jhrpg.core.WeaponType.valueOf(spec.substring(7)));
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
        var item = ItemStack.of(Material.matchMaterial(spec), amount);
        if (Lands.livestock(item) != null) item.editMeta(m -> m.lore(Weapons.lines(NamedTextColor.GRAY, "내 땅(/땅)의 바닥에 쓰면 한 마리가 나옵니다.",
                "울타리를 먼저 두르세요. 땅 밖으로 나가면 잡을 수 없습니다.", "두 마리에게 먹이를 주면 새끼를 낳습니다.")));
        return item;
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
        plugin.weapons().giveArrow(p);
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
        p.sendMessage(plugin.config().message("shop-bought", ph("price", entry.price()))
                .append(Component.space()).append(name(item)).append(Component.text(" x" + item.getAmount(), NamedTextColor.GRAY)));
    }
}
