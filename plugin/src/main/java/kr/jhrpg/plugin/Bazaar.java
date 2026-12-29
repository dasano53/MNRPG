package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.input.DialogInput;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * /장터: 플레이어끼리 물건을 사고판다. 올린 물건은 가방에서 빠져 players.db 의 bazaar 에 맡겨지고,
 * 판 값과 돌려받을 물건은 bazaar_mail 에 쌓였다가 "받을 것"에서 찾는다 (접속하지 않은 사람에게도 팔 수 있다).
 *
 * 복사 방지: 맡긴 물건은 DB 의 줄 하나뿐이고, 그 줄을 지운 사람만 물건을 받는다. 골드와 줄은 한 트랜잭션으로 함께 바뀐다.
 * 가방과 DB 는 따로 저장되므로 물건은 늘 "먼저 빼고 나중에 넣는다". 그 사이에 서버가 죽으면 늘어나지 않고 없어진다.
 * 메모리의 목록은 메인 스레드에서만 만진다. 거래는 드물어 DB 쓰기도 그 자리에서 한다.
 */
@SuppressWarnings("UnstableApiUsage")
final class Bazaar implements Listener, CommandExecutor {
    private record Listing(long id, UUID seller, String sellerName, ItemStack item, long price, long until) {}

    /** 받을 것 하나: 물건(item) 아니면 골드 */
    record Mail(long id, UUID owner, ItemStack item, long gold) {}

    private enum Filter {
        ALL("전체"), FOOD("요리"), GEAR("장비"), ETC("재료·기타"), MINE("내가 올린 물건");

        final String display;

        Filter(String display) { this.display = display; }
    }

    private static final int COLS = 9, PER_PAGE = COLS * 3;
    /** 책이나 상자에 큰 내용을 담아 DB 를 키우지 못하게 한다 */
    static final int MAX_BYTES = 30_000;

    private final JhRpgPlugin plugin;
    private final ProfileStore store;
    private final Map<Long, Listing> listings = new LinkedHashMap<>();
    private final Map<Long, Mail> mails = new LinkedHashMap<>();
    private final Wanted wanted;

    Bazaar(JhRpgPlugin plugin, ProfileStore store) throws SQLException {
        this.plugin = plugin;
        this.store = store;
        store.tx(c -> {
            try (var st = c.createStatement()) {
                st.execute("""
                        CREATE TABLE IF NOT EXISTS bazaar (
                          id INTEGER PRIMARY KEY AUTOINCREMENT, seller TEXT NOT NULL, seller_name TEXT NOT NULL,
                          item BLOB NOT NULL, price INTEGER NOT NULL, until INTEGER NOT NULL)""");
                st.execute("""
                        CREATE TABLE IF NOT EXISTS bazaar_mail (
                          id INTEGER PRIMARY KEY AUTOINCREMENT, owner TEXT NOT NULL, item BLOB, gold INTEGER NOT NULL)""");
                var rs = st.executeQuery("SELECT * FROM bazaar ORDER BY id");
                while (rs.next()) {
                    var item = read(plugin, rs.getBytes("item"), "bazaar " + rs.getLong("id"));
                    if (item != null) listings.put(rs.getLong("id"), new Listing(rs.getLong("id"), UUID.fromString(rs.getString("seller")),
                            rs.getString("seller_name"), item, rs.getLong("price"), rs.getLong("until")));
                }
                rs = st.executeQuery("SELECT * FROM bazaar_mail ORDER BY id");
                while (rs.next()) {
                    var bytes = rs.getBytes("item");
                    var item = bytes == null ? null : read(plugin, bytes, "bazaar_mail " + rs.getLong("id"));
                    if (bytes == null || item != null)
                        mails.put(rs.getLong("id"), new Mail(rs.getLong("id"), UUID.fromString(rs.getString("owner")), item, rs.getLong("gold")));
                }
            }
            return null;
        });
        this.wanted = new Wanted(plugin, store, this);
    }

    /** 읽지 못한 물건은 목록에서만 빼고 DB 에는 남겨 둔다 */
    static ItemStack read(JhRpgPlugin plugin, byte[] bytes, String where) {
        try {
            return ItemStack.deserializeBytes(bytes);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "맡긴 물건을 읽지 못했습니다: " + where, e);
            return null;
        }
    }

    private RpgConfig.BazaarRules rules() { return plugin.config().bazaar(); }

    // ── DB ──

    static void delete(Connection c, String table, long id) throws SQLException {
        try (var ps = c.prepareStatement("DELETE FROM " + table + " WHERE id=?")) {
            ps.setLong(1, id);
            if (ps.executeUpdate() != 1) throw new SQLException(table + " 에 없는 줄: " + id);
        }
    }

    private static Listing insertListing(Connection c, Player seller, ItemStack item, long price, long until) throws SQLException {
        try (var ps = c.prepareStatement("INSERT INTO bazaar(seller, seller_name, item, price, until) VALUES(?,?,?,?,?)")) {
            ps.setString(1, seller.getUniqueId().toString());
            ps.setString(2, seller.getName());
            ps.setBytes(3, item.serializeAsBytes());
            ps.setLong(4, price);
            ps.setLong(5, until);
            ps.executeUpdate();
        }
        return new Listing(lastId(c), seller.getUniqueId(), seller.getName(), item, price, until);
    }

    static Mail insertMail(Connection c, UUID owner, ItemStack item, long gold) throws SQLException {
        try (var ps = c.prepareStatement("INSERT INTO bazaar_mail(owner, item, gold) VALUES(?,?,?)")) {
            ps.setString(1, owner.toString());
            ps.setBytes(2, item == null ? null : item.serializeAsBytes());
            ps.setLong(3, gold);
            ps.executeUpdate();
        }
        return new Mail(lastId(c), owner, item, gold);
    }

    static long lastId(Connection c) throws SQLException {
        try (var st = c.createStatement(); var rs = st.executeQuery("SELECT last_insert_rowid()")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /** 실패하면 아무것도 바뀌지 않고 null */
    <T> T attempt(Player p, ProfileStore.Work<T> work) {
        try {
            return store.tx(work);
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "장터 저장 실패", e);
            if (p != null) say(p, "저장하지 못해 취소했습니다. 관리자에게 알려 주세요.", NamedTextColor.RED);
            return null;
        }
    }

    // ── 거래 ──

    /** 손에 든 물건(shown 과 같은 것) n 개를 모두 합쳐 price 에 올린다 */
    private void list(Player p, ItemStack shown, int n, long price) {
        var held = p.getInventory().getItemInMainHand();
        if (p.isDead() || !held.isSimilar(shown) || n < 1 || held.getAmount() < n) {
            fail(p, "손에 든 물건이 바뀌었습니다. 다시 올려 주세요.");
            return;
        }
        if (price < 1 || price > rules().maxPrice()) {
            fail(p, "값은 1G 부터 " + gold(rules().maxPrice()) + " 까지 적을 수 있습니다.");
            return;
        }
        if (listings.values().stream().filter(l -> l.seller.equals(p.getUniqueId())).count() >= rules().maxListings()) {
            fail(p, "물건은 한 번에 " + rules().maxListings() + "개까지 올릴 수 있습니다.");
            return;
        }
        var item = held.asQuantity(n);
        if (item.serializeAsBytes().length > MAX_BYTES) {
            fail(p, "안에 든 것이 너무 많아 올릴 수 없는 물건입니다.");
            return;
        }
        var before = held.clone();
        p.getInventory().setItemInMainHand(held.getAmount() == n ? null : held.asQuantity(held.getAmount() - n));
        p.saveData();
        var listing = attempt(p, c -> insertListing(c, p, item, price, System.currentTimeMillis() + rules().days() * 86_400_000L));
        if (listing == null) {
            p.getInventory().setItemInMainHand(before);
            p.saveData();
            return;
        }
        listings.put(listing.id, listing);
        p.playSound(p.getLocation(), Sound.ITEM_BUNDLE_DROP_CONTENTS, 1f, 1f);
        say(p, Component.text("물건을 올렸습니다: ", NamedTextColor.GREEN).append(name(item)).append(Component.text("  " + gold(price), NamedTextColor.GOLD)));
    }

    private void buy(Player p, long id) {
        var l = listings.get(id);
        var profile = plugin.profiles().get(p);
        if (profile == null || p.isDead()) return;
        if (l == null || l.until <= System.currentTimeMillis()) {
            fail(p, "이미 팔렸거나 내려간 물건입니다.");
            return;
        }
        if (l.seller.equals(p.getUniqueId())) return;
        if (p.getInventory().firstEmpty() == -1) {
            fail(p, "가방에 빈 칸이 없습니다.");
            return;
        }
        if (!profile.spendGold(l.price)) {
            fail(p, "골드가 부족합니다. (" + gold(l.price) + " 필요)");
            return;
        }
        long pay = l.price - fee(l.price);
        var mail = attempt(p, c -> {
            delete(c, "bazaar", id);
            store.save(profile);
            return insertMail(c, l.seller, null, pay);
        });
        if (mail == null) {
            profile.addGold(l.price);
            return;
        }
        listings.remove(id);
        mails.put(mail.id, mail);
        give(p, l.item);
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
        say(p, Component.text("샀습니다: ", NamedTextColor.GREEN).append(name(l.item)).append(Component.text("  " + gold(l.price), NamedTextColor.GOLD)));
        var seller = Bukkit.getPlayer(l.seller);
        if (seller != null) {
            say(seller, Component.text("팔렸습니다: ", NamedTextColor.GREEN).append(name(l.item))
                    .append(Component.text("  " + gold(pay) + " (/장터 의 받을 것에서 찾으세요)", NamedTextColor.GOLD)));
            seller.playSound(seller.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.5f);
        }
    }

    /** 자기가 올린 물건을 내려 돌려받는다 */
    private void cancel(Player p, long id) {
        var l = listings.get(id);
        if (l == null || !l.seller.equals(p.getUniqueId()) || p.isDead()) {
            fail(p, "이미 팔렸거나 내려간 물건입니다.");
            return;
        }
        if (p.getInventory().firstEmpty() == -1) {
            fail(p, "가방에 빈 칸이 없습니다.");
            return;
        }
        var done = attempt(p, c -> {
            delete(c, "bazaar", id);
            return true;
        });
        if (done == null) return;
        listings.remove(id);
        give(p, l.item);
        say(p, Component.text("물건을 내렸습니다: ", NamedTextColor.GRAY).append(name(l.item)));
    }

    private void give(Player p, ItemStack item) {
        Jobs.give(p, item.clone());
        p.saveData();
    }

    /** DB 에 적은 받을 것을 목록에도 넣는다 */
    void arrived(Mail mail) { mails.put(mail.id, mail); }

    private List<Mail> mails(Player p) { return mails.values().stream().filter(m -> m.owner.equals(p.getUniqueId())).toList(); }

    /** 판 값은 모두, 물건은 가방에 들어가는 만큼 받는다 */
    private void claim(Player p) {
        var profile = plugin.profiles().get(p);
        if (profile == null || p.isDead()) return;
        var mine = mails(p);
        if (mine.isEmpty()) {
            fail(p, "받을 것이 없습니다.");
            return;
        }
        var money = mine.stream().filter(m -> m.item == null).toList();
        long sum = money.stream().mapToLong(Mail::gold).sum();
        if (!money.isEmpty()) {
            profile.addGold(sum);
            var done = attempt(p, c -> {
                for (var m : money) delete(c, "bazaar_mail", m.id);
                store.save(profile);
                return true;
            });
            if (done == null) {
                profile.spendGold(sum);
                return;
            }
            money.forEach(m -> mails.remove(m.id));
            say(p, gold(sum) + " 를 받았습니다.", NamedTextColor.GOLD);
        }
        for (var m : mine) {
            if (m.item == null) continue;
            if (p.getInventory().firstEmpty() == -1) {
                fail(p, "가방에 빈 칸이 없어 물건을 다 받지 못했습니다.");
                return;
            }
            var done = attempt(p, c -> {
                delete(c, "bazaar_mail", m.id);
                return true;
            });
            if (done == null) return;
            mails.remove(m.id);
            give(p, m.item);
        }
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 0.9f);
    }

    /** 기한이 지난 물건은 올린 사람의 받을 것으로 옮긴다 */
    private void expire() {
        long now = System.currentTimeMillis();
        wanted.expire(now);
        for (var l : listings.values().stream().filter(l -> l.until <= now).toList()) {
            var mail = attempt(null, c -> {
                delete(c, "bazaar", l.id);
                return insertMail(c, l.seller, l.item, 0);
            });
            if (mail == null) return;
            listings.remove(l.id);
            mails.put(mail.id, mail);
        }
    }

    long fee(long price) { return (long) Math.floor(price * rules().fee()); }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        var p = e.getPlayer();
        p.getScheduler().runDelayed(plugin, t -> {
            expire();
            var mine = mails(p);
            if (!mine.isEmpty()) say(p, "장터에서 받을 것이 " + mine.size() + "개 있습니다. (/장터)", NamedTextColor.YELLOW);
        }, null, 90L);
    }

    // ── 창 ──

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) {
            if (a.length > 0 && a[0].equals(Wanted.WORD)) wanted.open(p);
            else open(p);
        }
        return true;
    }

    void open(Player p) { open(p, Filter.ALL, 0); }

    private boolean matches(Player p, Listing l, Filter f) {
        boolean food = plugin.cooking().meal(l.item) != null, gear = !food && l.item.getMaxStackSize() == 1;
        return switch (f) {
            case ALL -> true;
            case FOOD -> food;
            case GEAR -> gear;
            case ETC -> !food && !gear;
            case MINE -> l.seller.equals(p.getUniqueId());
        };
    }

    private void open(Player p, Filter filter, int wanted) {
        expire();
        var shown = listings.values().stream().filter(l -> matches(p, l, filter)).sorted(Comparator.comparingLong(Listing::id).reversed()).toList();
        int last = Math.max(0, (shown.size() - 1) / PER_PAGE), page = Math.min(wanted, last);
        var ui = new ChestUi.Page(5, plugin.shop().art(p, ChestUi.BAZAAR_TOP, ChestUi.BAZAAR_BODY)).exit(0, p, plugin.menu());
        if (page > 0) ui.set(7, 0, ChestUi.icon("gui/prev", List.of(line("이전 쪽 (" + page + "/" + (last + 1) + ")", NamedTextColor.WHITE))), pl -> open(pl, filter, page - 1));
        if (page < last) ui.set(8, 0, ChestUi.icon("gui/next", List.of(line("다음 쪽 (" + (page + 2) + "/" + (last + 1) + ")", NamedTextColor.WHITE))), pl -> open(pl, filter, page + 1));
        int gifts = plugin.gifts().count(p);
        ui.set(1, 0, ChestUi.icon("gui/parcel_0", List.of(line(gifts > 0 ? "선물함 (풀지 않은 선물 " + gifts + "개)" : "선물함", NamedTextColor.GOLD),
                line("물건과 골드를 싸서 보내고 받습니다", NamedTextColor.GRAY))), plugin.gifts()::open);
        ui.set(2, 0, this.wanted.button(p), this.wanted::open);
        if (shown.isEmpty()) ui.set(4, 2, ChestUi.label(ItemStack.of(Material.CHEST), List.of(line("올라온 물건이 없습니다", NamedTextColor.WHITE),
                line("팔고 싶은 물건을 손에 들고 왼쪽 아래를 누르세요", NamedTextColor.GRAY))), null);
        for (int i = 0; i < PER_PAGE && page * PER_PAGE + i < shown.size(); i++) {
            var l = shown.get(page * PER_PAGE + i);
            ui.set(i % COLS, 1 + i / COLS, display(p, l), pl -> confirm(pl, l, filter, page));
        }
        ui.set(0, 4, ChestUi.label(ItemStack.of(Material.WRITABLE_BOOK), List.of(line("손에 든 물건 올리기", NamedTextColor.GOLD),
                line("개수와 값을 적습니다", NamedTextColor.GRAY),
                line(rules().days() + "일 동안 팔리지 않으면 돌아옵니다", NamedTextColor.GRAY),
                line("팔리면 수수료 " + Weapons.num(rules().fee() * 100) + "% 를 뗍니다", NamedTextColor.GRAY))), pl -> form(pl));
        var next = switch (filter) {
            case ALL -> Filter.FOOD;
            case FOOD -> Filter.GEAR;
            case GEAR -> Filter.ETC;
            case ETC, MINE -> Filter.ALL;
        };
        ui.set(1, 4, ChestUi.label(ItemStack.of(Material.HOPPER), List.of(line("보는 중: " + filter.display, NamedTextColor.GOLD),
                line("누르면 " + next.display + "(으)로 바꿉니다", NamedTextColor.GRAY))), pl -> open(pl, next, 0));
        long mine = listings.values().stream().filter(l -> l.seller.equals(p.getUniqueId())).count();
        ui.set(7, 4, ChestUi.label(ItemStack.of(Material.BARREL), List.of(line("내가 올린 물건 " + mine + " / " + rules().maxListings(), NamedTextColor.GOLD),
                line("눌러서 보고 내릴 수 있습니다", NamedTextColor.GRAY))), pl -> open(pl, Filter.MINE, 0));
        var mail = mails(p);
        long sum = mail.stream().mapToLong(Mail::gold).sum(), items = mail.stream().filter(m -> m.item != null).count();
        ui.set(8, 4, ChestUi.label(ItemStack.of(mail.isEmpty() ? Material.GOLD_NUGGET : Material.GOLD_INGOT), List.of(line("받을 것", NamedTextColor.GOLD),
                line("골드 : " + gold(sum), sum > 0 ? NamedTextColor.YELLOW : NamedTextColor.GRAY),
                line("물건 : " + items + "개", items > 0 ? NamedTextColor.YELLOW : NamedTextColor.GRAY))), pl -> {
            claim(pl);
            open(pl, filter, page);
        });
        ui.open(p);
    }

    private ItemStack display(Player p, Listing l) {
        var icon = l.item.clone();
        boolean own = l.seller.equals(p.getUniqueId());
        var profile = plugin.profiles().get(p);
        icon.editMeta(m -> {
            var lore = new ArrayList<Component>(m.hasLore() ? m.lore() : List.of());
            if (!lore.isEmpty()) lore.add(Component.empty());
            lore.add(line("값 : ", NamedTextColor.GOLD).append(line(gold(l.price), profile != null && profile.gold() >= l.price ? NamedTextColor.YELLOW : NamedTextColor.RED)));
            if (l.item.getAmount() > 1) lore.add(line("1개에 약 " + gold(Math.round((double) l.price / l.item.getAmount())), NamedTextColor.GRAY));
            lore.add(line("판매자 : " + l.sellerName, NamedTextColor.GRAY));
            lore.add(line("남은 시간 : " + left(l.until), NamedTextColor.GRAY));
            lore.add(own ? line("누르면 내릴 수 있습니다", NamedTextColor.AQUA) : line("누르면 살 수 있습니다", NamedTextColor.GRAY));
            m.lore(lore);
        });
        return icon;
    }

    static String left(long until) {
        long hours = Math.max(0, until - System.currentTimeMillis()) / 3_600_000;
        return hours >= 24 ? hours / 24 + "일 " + hours % 24 + "시간" : hours > 0 ? hours + "시간" : "1시간 안";
    }

    private void confirm(Player p, Listing l, Filter filter, int page) {
        boolean own = l.seller.equals(p.getUniqueId());
        plugin.ui().confirm(p, Board.Art.BAZAAR, List.of(Ui.item(l.item.clone(), List.of(name(l.item),
                        line(own ? "이 물건을 내릴까요?" : gold(l.price) + " 에 살까요?", NamedTextColor.WHITE)))),
                line(own ? "내리기" : "사기", NamedTextColor.GREEN), pl -> {
                    if (own) cancel(pl, l.id);
                    else buy(pl, l.id);
                    open(pl, filter, page);
                }, line("취소", NamedTextColor.GRAY), pl -> open(pl, filter, page));
    }

    /** 개수와 값을 적는 창 */
    private void form(Player p) {
        var held = p.getInventory().getItemInMainHand();
        if (held.isEmpty()) {
            fail(p, "팔 물건을 손에 들고 다시 눌러 주세요.");
            return;
        }
        if (plugin.archery().borrowed(held)) {
            fail(p, "빌린 물건은 팔 수 없습니다.");
            return;
        }
        var shown = held.clone();
        var count = DialogInput.text("count", Component.text("개수 (가진 것 " + shown.getAmount() + "개)")).initial(String.valueOf(shown.getAmount())).maxLength(3).build();
        var price = DialogInput.text("price", Component.text("모두 합친 값 (골드)")).maxLength(12).build();
        var send = plugin.ui().button(Component.text("장터에 올리기", NamedTextColor.GREEN), List.of(), 150, (pl, view) -> {
            long n = number(view.getText("count")), gold = number(view.getText("price"));
            if (n < 1 || n > shown.getAmount()) fail(pl, "개수는 1부터 " + shown.getAmount() + " 까지 적어 주세요.");
            else if (gold < 1) fail(pl, "값을 숫자로 적어 주세요.");
            else list(pl, shown, (int) n, gold);
            open(pl);
        });
        plugin.ui().show(p, Board.Art.BAZAAR, null, List.of(Ui.item(shown.clone(), List.of(name(shown),
                line("팔리면 수수료 " + Weapons.num(rules().fee() * 100) + "% 를 뗀 값을 받습니다.", NamedTextColor.GRAY)))), List.of(count, price), List.of(send), 1, this::open);
    }

    /** "1,500" 도 받는다. 숫자가 아니면 -1 */
    static long number(String text) {
        var digits = text == null ? "" : text.replaceAll("[,\\sGg]", "");
        return digits.matches("[0-9]{1,12}") ? Long.parseLong(digits) : -1;
    }

    // ── 글 ──

    static String gold(long n) { return String.format(Locale.ROOT, "%,dG", n); }

    static Component name(ItemStack item) {
        var meta = item.getItemMeta();
        var name = meta != null && meta.hasDisplayName() ? meta.displayName()
                : Component.translatable(item.translationKey(), NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false);
        return Component.empty().append(name).append(line(" x" + item.getAmount(), NamedTextColor.GRAY));
    }

    static void say(Player p, Component text) { p.sendMessage(Component.text("[장터] ", NamedTextColor.GOLD).append(text)); }

    private static void say(Player p, String text, NamedTextColor color) { say(p, Component.text(text, color)); }

    static void fail(Player p, String text) {
        say(p, text, NamedTextColor.RED);
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
    }
}
