package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.input.DialogInput;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static kr.jhrpg.plugin.Bazaar.fail;
import static kr.jhrpg.plugin.Bazaar.gold;
import static kr.jhrpg.plugin.Bazaar.say;
import static kr.jhrpg.plugin.Weapons.line;

/**
 * 장터의 "구합니다": 사는 사람이 물건, 개수, 1개 값을 올리면 누구나 가진 만큼 나눠 넘긴다.
 * 값은 올릴 때 모두 맡기므로 구하는 사람이 없어도 팔 수 있고, 넘긴 물건은 장터의 받을 것으로 간다.
 * 복사 방지는 장터와 같다: 물건을 가방에서 먼저 빼고, 골드와 줄은 ProfileStore.tx 한 번에 바꾼다. 메인 스레드에서만 만진다.
 */
final class Wanted {
    /** item 은 1개짜리 견본, amount 는 아직 못 구한 개수 */
    private record Want(long id, UUID buyer, String buyerName, ItemStack item, int amount, long each, long until) {
        Want left(int n) { return new Want(id, buyer, buyerName, item, n, each, until); }
    }

    private enum Filter { ALL, HAVE, MINE }

    static final String WORD = "구함";
    private static final int COLS = 9, PER_PAGE = COLS * 3;
    /** 한 번에 구할 수 있는 묶음 수와, 온 서버에 다시 알리기까지의 시간 */
    private static final int STACKS = 10;
    private static final long TELL_MS = 60_000;

    private final JhRpgPlugin plugin;
    private final ProfileStore store;
    private final Bazaar bazaar;
    private final Map<Long, Want> wants = new LinkedHashMap<>();
    private final Map<UUID, Long> told = new HashMap<>();

    Wanted(JhRpgPlugin plugin, ProfileStore store, Bazaar bazaar) throws SQLException {
        this.plugin = plugin;
        this.store = store;
        this.bazaar = bazaar;
        store.tx(c -> {
            try (var st = c.createStatement()) {
                st.execute("""
                        CREATE TABLE IF NOT EXISTS bazaar_want (
                          id INTEGER PRIMARY KEY AUTOINCREMENT, buyer TEXT NOT NULL, buyer_name TEXT NOT NULL,
                          item BLOB NOT NULL, amount INTEGER NOT NULL, each INTEGER NOT NULL, until INTEGER NOT NULL)""");
                var rs = st.executeQuery("SELECT * FROM bazaar_want ORDER BY id");
                while (rs.next()) {
                    long id = rs.getLong("id");
                    var item = Bazaar.read(plugin, rs.getBytes("item"), "bazaar_want " + id);
                    if (item != null) wants.put(id, new Want(id, UUID.fromString(rs.getString("buyer")), rs.getString("buyer_name"), item, rs.getInt("amount"), rs.getLong("each"), rs.getLong("until")));
                }
            }
            return null;
        });
    }

    private RpgConfig.BazaarRules rules() { return plugin.config().bazaar(); }

    private static long total(long each, int n) { return each * n; }

    private long pay(Want w, int n) { return total(w.each, n) - bazaar.fee(total(w.each, n)); }

    private List<Want> mine(Player p) { return wants.values().stream().filter(w -> w.buyer.equals(p.getUniqueId())).toList(); }

    // ── 올리기, 넘기기, 내리기 ──

    private void post(Player p, ItemStack sample, long n, long each) {
        var profile = plugin.profiles().get(p);
        if (profile == null || p.isDead()) return;
        int most = STACKS * sample.getMaxStackSize();
        if (n < 1 || n > most) {
            fail(p, "개수는 1부터 " + most + " 까지 적어 주세요.");
            return;
        }
        if (each < 1 || each > rules().maxPrice() / n) {
            fail(p, "값은 1G 부터, 모두 합쳐 " + gold(rules().maxPrice()) + " 까지 적을 수 있습니다.");
            return;
        }
        if (mine(p).size() >= rules().maxListings()) {
            fail(p, "구하는 물건은 한 번에 " + rules().maxListings() + "가지까지 올릴 수 있습니다.");
            return;
        }
        long sum = total(each, (int) n);
        if (!profile.spendGold(sum)) {
            fail(p, "맡길 골드가 부족합니다. (" + gold(sum) + " 필요)");
            return;
        }
        var want = bazaar.attempt(p, c -> {
            store.save(profile);
            return insert(c, p, sample, (int) n, each, System.currentTimeMillis() + rules().days() * 86_400_000L);
        });
        if (want == null) {
            profile.addGold(sum);
            return;
        }
        wants.put(want.id, want);
        p.playSound(p.getLocation(), Sound.BLOCK_BELL_USE, 0.8f, 1.2f);
        var text = Bazaar.name(sample.asQuantity((int) n)).append(line("  1개 " + gold(each), NamedTextColor.GOLD));
        say(p, Component.text("구한다고 올렸습니다: ", NamedTextColor.GREEN).append(text).append(line("  (" + gold(sum) + " 를 맡겼습니다)", NamedTextColor.GRAY)));
        long now = System.currentTimeMillis();
        if (now - told.getOrDefault(p.getUniqueId(), 0L) < TELL_MS) return;
        told.put(p.getUniqueId(), now);
        for (var other : Bukkit.getOnlinePlayers()) if (other != p)
            say(other, Component.text(p.getName() + " 님이 구합니다: ", NamedTextColor.WHITE).append(text).append(line("  [넘기러 가기]", NamedTextColor.YELLOW)).clickEvent(ClickEvent.runCommand("/장터 " + WORD)));
    }

    private static Want insert(Connection c, Player p, ItemStack sample, int n, long each, long until) throws SQLException {
        try (var ps = c.prepareStatement("INSERT INTO bazaar_want(buyer, buyer_name, item, amount, each, until) VALUES(?,?,?,?,?,?)")) {
            ps.setString(1, p.getUniqueId().toString());
            ps.setString(2, p.getName());
            ps.setBytes(3, sample.serializeAsBytes());
            ps.setInt(4, n);
            ps.setLong(5, each);
            ps.setLong(6, until);
            ps.executeUpdate();
        }
        return new Want(Bazaar.lastId(c), p.getUniqueId(), p.getName(), sample, n, each, until);
    }

    /** 가방에서 n 개를 넘기고 값을 바로 받는다 */
    private void fill(Player p, long id, long count) {
        var w = wants.get(id);
        var profile = plugin.profiles().get(p);
        if (profile == null || p.isDead()) return;
        if (w == null || w.until <= System.currentTimeMillis()) {
            fail(p, "이미 다 구했거나 내려간 물건입니다.");
            return;
        }
        if (w.buyer.equals(p.getUniqueId())) return;
        if (count < 1 || count > w.amount) {
            fail(p, "개수는 1부터 " + w.amount + " 까지 적어 주세요.");
            return;
        }
        int n = (int) count;
        if (Cooking.have(p, w.item) < n) {
            fail(p, "가방에 그만큼 없습니다.");
            return;
        }
        long pay = pay(w, n);
        Cooking.take(p, w.item, n);
        p.saveData();
        profile.addGold(pay);
        var mails = bazaar.attempt(p, c -> {
            if (n == w.amount) Bazaar.delete(c, "bazaar_want", id);
            else try (var ps = c.prepareStatement("UPDATE bazaar_want SET amount=? WHERE id=? AND amount=?")) {
                ps.setInt(1, w.amount - n);
                ps.setLong(2, id);
                ps.setInt(3, w.amount);
                if (ps.executeUpdate() != 1) throw new SQLException("bazaar_want 의 개수가 다름: " + id);
            }
            store.save(profile);
            var out = new ArrayList<Bazaar.Mail>();
            for (var stack : stacks(w.item, n)) out.add(Bazaar.insertMail(c, w.buyer, stack, 0));
            return out;
        });
        if (mails == null) {
            profile.spendGold(pay);
            for (var stack : stacks(w.item, n)) Jobs.give(p, stack);
            p.saveData();
            return;
        }
        if (n == w.amount) wants.remove(id);
        else wants.put(id, w.left(w.amount - n));
        mails.forEach(bazaar::arrived);
        var item = Bazaar.name(w.item.asQuantity(n));
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
        say(p, Component.text("넘겼습니다: ", NamedTextColor.GREEN).append(item).append(line("  " + gold(pay), NamedTextColor.GOLD)));
        var buyer = Bukkit.getPlayer(w.buyer);
        if (buyer != null) {
            say(buyer, Component.text(p.getName() + " 님이 넘겼습니다: ", NamedTextColor.GREEN).append(item)
                    .append(line(n == w.amount ? "  모두 구했습니다" : "  남은 개수 " + (w.amount - n), NamedTextColor.GRAY)).append(line(" (/장터 의 받을 것에서 찾으세요)", NamedTextColor.GOLD)));
            buyer.playSound(buyer.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.5f);
        }
    }

    private static List<ItemStack> stacks(ItemStack item, int n) {
        var out = new ArrayList<ItemStack>();
        for (int left = n; left > 0; left -= item.getMaxStackSize()) out.add(item.asQuantity(Math.min(left, item.getMaxStackSize())));
        return out;
    }

    /** 못 구한 만큼의 골드를 돌려받는다 */
    private void cancel(Player p, long id) {
        var w = wants.get(id);
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        if (w == null || !w.buyer.equals(p.getUniqueId())) {
            fail(p, "이미 다 구했거나 내려간 물건입니다.");
            return;
        }
        long back = total(w.each, w.amount);
        profile.addGold(back);
        var done = bazaar.attempt(p, c -> {
            Bazaar.delete(c, "bazaar_want", id);
            store.save(profile);
            return true;
        });
        if (done == null) {
            profile.spendGold(back);
            return;
        }
        wants.remove(id);
        say(p, Component.text("그만 구합니다: ", NamedTextColor.GRAY).append(Bazaar.name(w.item.asQuantity(w.amount))).append(line("  " + gold(back) + " 를 돌려받았습니다", NamedTextColor.GOLD)));
    }

    /** 기한이 지나면 남은 골드를 받을 것으로 옮긴다 */
    void expire(long now) {
        for (var w : wants.values().stream().filter(w -> w.until <= now).toList()) {
            var mail = bazaar.attempt(null, c -> {
                Bazaar.delete(c, "bazaar_want", w.id);
                return Bazaar.insertMail(c, w.buyer, null, total(w.each, w.amount));
            });
            if (mail == null) return;
            wants.remove(w.id);
            bazaar.arrived(mail);
        }
    }

    // ── 창 ──

    /** 장터 창의 단추 */
    ItemStack button(Player p) {
        long can = wants.values().stream().filter(w -> fits(p, w, Filter.HAVE)).count();
        return ChestUi.label(ItemStack.of(Material.BELL), List.of(line("구합니다 (" + wants.size() + ")", NamedTextColor.GOLD),
                line("다른 사람이 구하는 물건을 넘기거나, 필요한 물건을 구합니다", NamedTextColor.GRAY),
                line(can > 0 ? "지금 넘길 수 있는 것 " + can + "가지" : "지금 넘길 수 있는 것이 없습니다", can > 0 ? NamedTextColor.GREEN : NamedTextColor.GRAY)));
    }

    private boolean fits(Player p, Want w, Filter f) {
        boolean own = w.buyer.equals(p.getUniqueId());
        return switch (f) {
            case ALL -> true;
            case HAVE -> !own && Cooking.have(p, w.item) > 0;
            case MINE -> own;
        };
    }

    void open(Player p) { open(p, Filter.ALL, 0); }

    private ChestUi.Page page(Player p) { return new ChestUi.Page(5, plugin.shop().art(p, ChestUi.WANTED_TOP, ChestUi.WANTED_BODY)); }

    private void open(Player p, Filter filter, int wanted) {
        expire(System.currentTimeMillis());
        var shown = wants.values().stream().filter(w -> fits(p, w, filter)).sorted(Comparator.comparingLong(Want::id).reversed()).toList();
        int last = Math.max(0, (shown.size() - 1) / PER_PAGE), page = Math.min(wanted, last);
        var ui = page(p).set(0, 0, ChestUi.icon("gui/prev", List.of(line("장터로", NamedTextColor.YELLOW))), bazaar::open);
        turn(ui, page, last, (pl, n) -> open(pl, filter, n));
        if (shown.isEmpty()) ui.set(4, 2, ChestUi.label(ItemStack.of(Material.BELL), List.of(line(filter == Filter.HAVE ? "가진 물건을 구하는 사람이 없습니다" : "구하는 물건이 없습니다", NamedTextColor.WHITE),
                line("필요한 물건이 있으면 왼쪽 아래를 누르세요", NamedTextColor.GRAY))), null);
        for (int i = 0; i < PER_PAGE && page * PER_PAGE + i < shown.size(); i++) {
            var w = shown.get(page * PER_PAGE + i);
            ui.set(i % COLS, 1 + i / COLS, display(p, w), pl -> press(pl, w, filter, page));
        }
        ui.set(0, 4, ChestUi.label(ItemStack.of(Material.WRITABLE_BOOK), List.of(line("물건 구하기", NamedTextColor.GOLD),
                line("물건을 고르고 개수와 1개 값을 적습니다", NamedTextColor.GRAY),
                line("값은 미리 맡기고, 못 구한 만큼은 돌려받습니다", NamedTextColor.GRAY),
                line(rules().days() + "일이 지나면 저절로 내려갑니다", NamedTextColor.GRAY))), pl -> pick(pl, 0));
        ui.set(1, 4, ChestUi.label(ItemStack.of(Material.HOPPER), List.of(line("보는 중: " + (filter == Filter.HAVE ? "내가 가진 물건만" : "전체"), NamedTextColor.GOLD),
                line("누르면 " + (filter == Filter.HAVE ? "전체를" : "내가 가진 물건만") + " 봅니다", NamedTextColor.GRAY))), pl -> open(pl, filter == Filter.HAVE ? Filter.ALL : Filter.HAVE, 0));
        ui.set(7, 4, ChestUi.label(ItemStack.of(Material.BARREL), List.of(line("내가 구하는 물건 " + mine(p).size() + " / " + rules().maxListings(), NamedTextColor.GOLD),
                line("눌러서 보고 내릴 수 있습니다", NamedTextColor.GRAY))), pl -> open(pl, Filter.MINE, 0));
        ui.open(p);
    }

    private static void turn(ChestUi.Page ui, int page, int last, java.util.function.ObjIntConsumer<Player> go) {
        if (page > 0) ui.set(7, 0, ChestUi.icon("gui/prev", List.of(line("이전 쪽 (" + page + "/" + (last + 1) + ")", NamedTextColor.WHITE))), pl -> go.accept(pl, page - 1));
        if (page < last) ui.set(8, 0, ChestUi.icon("gui/next", List.of(line("다음 쪽 (" + (page + 2) + "/" + (last + 1) + ")", NamedTextColor.WHITE))), pl -> go.accept(pl, page + 1));
    }

    private ItemStack display(Player p, Want w) {
        int have = Cooking.have(p, w.item);
        boolean own = w.buyer.equals(p.getUniqueId());
        var icon = w.item.asQuantity(Math.min(w.amount, w.item.getMaxStackSize()));
        icon.editMeta(m -> {
            var lore = new ArrayList<Component>(m.hasLore() ? m.lore() : List.of());
            if (!lore.isEmpty()) lore.add(Component.empty());
            lore.add(line("1개 값 : ", NamedTextColor.GOLD).append(line(gold(w.each), NamedTextColor.YELLOW)));
            lore.add(line("구하는 개수 : " + w.amount, NamedTextColor.WHITE));
            lore.add(line("구하는 사람 : " + w.buyerName, NamedTextColor.GRAY));
            lore.add(line("남은 시간 : " + Bazaar.left(w.until), NamedTextColor.GRAY));
            if (own) lore.add(line("누르면 그만 구하고 골드를 돌려받습니다", NamedTextColor.AQUA));
            else {
                lore.add(line("가진 개수 : " + have, have > 0 ? NamedTextColor.GREEN : NamedTextColor.GRAY));
                lore.add(have > 0 ? line("누르면 넘길 수 있습니다", NamedTextColor.YELLOW) : line("가방에 없는 물건입니다", NamedTextColor.RED));
            }
            m.lore(lore);
        });
        return icon;
    }

    private void press(Player p, Want w, Filter filter, int page) {
        if (w.buyer.equals(p.getUniqueId())) {
            plugin.ui().confirm(p, Board.Art.BAZAAR, List.of(Ui.item(w.item.clone(), List.of(Bazaar.name(w.item.asQuantity(w.amount)), line("그만 구하고 " + gold(total(w.each, w.amount)) + " 를 돌려받을까요?", NamedTextColor.WHITE)))),
                    line("그만 구하기", NamedTextColor.GREEN), pl -> {
                        cancel(pl, w.id);
                        open(pl, filter, page);
                    }, line("취소", NamedTextColor.GRAY), pl -> open(pl, filter, page));
            return;
        }
        int most = Math.min(Cooking.have(p, w.item), w.amount);
        if (most == 0) {
            fail(p, "가방에 없는 물건입니다.");
            return;
        }
        var count = DialogInput.text("count", Component.text("넘길 개수 (" + most + "개까지)")).initial(String.valueOf(most)).maxLength(4).build();
        var send = plugin.ui().button(Component.text("넘기기", NamedTextColor.GREEN), List.of(), 150, (pl, view) -> {
            fill(pl, w.id, Bazaar.number(view.getText("count")));
            open(pl, filter, page);
        });
        plugin.ui().show(p, Board.Art.BAZAAR, null, List.of(Ui.item(w.item.clone(), List.of(Bazaar.name(w.item.asQuantity(w.amount)),
                line(w.buyerName + " 님이 1개에 " + gold(w.each) + " 에 구합니다", NamedTextColor.WHITE),
                line(most + "개를 넘기면 수수료를 떼고 " + gold(pay(w, most)), NamedTextColor.GRAY)))), List.of(count), List.of(send), 1, pl -> open(pl, filter, page));
    }

    /** 고를 수 있는 물건: 상인이 사는 것, 일반 세공석, gear.yml 의 재료와 잡템 */
    private List<ItemStack> goods() {
        var out = new ArrayList<ItemStack>();
        for (var g : plugin.marketConfig().goods()) out.add(ItemStack.of(g.item()));
        out.add(plugin.jobs().stone(1));
        for (var part : plugin.gearConfig().parts().values()) out.add(plugin.weapons().part(part, 1));
        out.removeIf(i -> i.getMaxStackSize() == 1);
        return out;
    }

    private void pick(Player p, int page) {
        var goods = goods();
        var ui = page(p).set(0, 0, ChestUi.icon("gui/prev", List.of(line("구합니다로", NamedTextColor.YELLOW))), this::open);
        turn(ui, page, (goods.size() - 1) / PER_PAGE, this::pick);
        for (int i = 0; i < PER_PAGE && page * PER_PAGE + i < goods.size(); i++) {
            var item = goods.get(page * PER_PAGE + i);
            ui.set(i % COLS, 1 + i / COLS, item, pl -> form(pl, item, page));
        }
        ui.set(0, 4, ChestUi.label(ItemStack.of(Material.LEAD), List.of(line("손에 든 것과 같은 물건 구하기", NamedTextColor.GOLD),
                line("목록에 없는 물건이나 요리를 견본으로 보여 줍니다", NamedTextColor.GRAY),
                line("견본은 그대로 가지고 있습니다", NamedTextColor.GRAY))), pl -> {
            var held = pl.getInventory().getItemInMainHand();
            var why = held.isEmpty() ? "구할 물건의 견본을 손에 들고 눌러 주세요." : plugin.archery().borrowed(held) ? "빌린 물건은 구할 수 없습니다."
                    : held.getMaxStackSize() == 1 ? "겹쳐지지 않는 물건은 하나하나 달라서 구할 수 없습니다." : held.serializeAsBytes().length > Bazaar.MAX_BYTES ? "구할 수 없는 물건입니다." : null;
            if (why != null) fail(pl, why);
            else form(pl, held.asOne(), page);
        });
        ui.open(p);
    }

    /** 개수와 1개 값을 적는 창 */
    private void form(Player p, ItemStack sample, int page) {
        var count = DialogInput.text("count", Component.text("개수 (" + STACKS * sample.getMaxStackSize() + "개까지)")).initial(String.valueOf(sample.getMaxStackSize())).maxLength(4).build();
        var each = DialogInput.text("each", Component.text("1개 값 (골드)")).maxLength(12).build();
        var send = plugin.ui().button(Component.text("맡기고 구하기", NamedTextColor.GREEN), List.of(), 150, (pl, view) -> {
            post(pl, sample, Bazaar.number(view.getText("count")), Bazaar.number(view.getText("each")));
            open(pl);
        });
        plugin.ui().show(p, Board.Art.BAZAAR, null, List.of(Ui.item(sample.clone(), List.of(Bazaar.name(sample),
                line("개수 x 1개 값의 골드를 미리 맡깁니다.", NamedTextColor.GRAY)))), List.of(count, each), List.of(send), 1, pl -> pick(pl, page));
    }
}
