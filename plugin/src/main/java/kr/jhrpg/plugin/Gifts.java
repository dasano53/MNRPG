package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.input.DialogInput;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Particle;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * /선물함: 물건과 골드를 보자기에 싸서 다른 사람에게 보낸다. 접속하지 않은 사람에게도 보낼 수 있고, 풀어 보기 전에는 속이 보이지 않는다.
 * 운영자는 /rpg gift 로 모두에게 보낼 수 있다. 꾸러미는 players.db 의 gifts 에 있다.
 *
 * 복사 방지는 장터(Bazaar)와 같다: 물건은 먼저 빼고 나중에 넣고, 골드와 DB 의 줄은 한 트랜잭션으로 함께 바꾼다.
 */
@SuppressWarnings("UnstableApiUsage")
final class Gifts implements Listener, CommandExecutor {
    /** @param from 보낸 사람. 운영자가 보낸 것은 null */
    private record Gift(long id, UUID owner, UUID from, String fromName, String note, ItemStack item, long gold, long sent) {}

    record Target(UUID id, String name) {}

    private static final int COLS = 9, SHOWN = COLS * 3, WRAPS = 4;
    static final int NOTE = 40;
    /** 한 사람이 같은 사람에게 보내 두고 아직 풀지 않은 꾸러미의 수. 장난으로 가득 채우지 못하게 한다 */
    private static final int WAITING = 5;
    private static final String STAFF = "운영진";

    private final JhRpgPlugin plugin;
    private final ProfileStore store;
    /** 메인 스레드에서만 만진다 */
    private final Map<Long, Gift> gifts = new LinkedHashMap<>();

    Gifts(JhRpgPlugin plugin, ProfileStore store) throws SQLException {
        this.plugin = plugin;
        this.store = store;
        store.tx(c -> {
            try (var st = c.createStatement()) {
                st.execute("""
                        CREATE TABLE IF NOT EXISTS gifts (
                          id INTEGER PRIMARY KEY AUTOINCREMENT, owner TEXT NOT NULL, sender TEXT, sender_name TEXT NOT NULL,
                          note TEXT NOT NULL, item BLOB, gold INTEGER NOT NULL, sent INTEGER NOT NULL)""");
                var rs = st.executeQuery("SELECT * FROM gifts ORDER BY id");
                while (rs.next()) {
                    long id = rs.getLong("id");
                    var bytes = rs.getBytes("item");
                    var item = bytes == null ? null : Bazaar.read(plugin, bytes, "gifts " + id);
                    if (bytes != null && item == null) continue;
                    var from = rs.getString("sender");
                    gifts.put(id, new Gift(id, UUID.fromString(rs.getString("owner")), from == null ? null : UUID.fromString(from),
                            rs.getString("sender_name"), rs.getString("note"), item, rs.getLong("gold"), rs.getLong("sent")));
                }
            }
            return null;
        });
    }

    private static Gift insert(Connection c, UUID owner, UUID from, String fromName, String note, ItemStack item, long gold) throws SQLException {
        long now = System.currentTimeMillis();
        try (var ps = c.prepareStatement("INSERT INTO gifts(owner, sender, sender_name, note, item, gold, sent) VALUES(?,?,?,?,?,?,?)")) {
            ps.setString(1, owner.toString());
            ps.setString(2, from == null ? null : from.toString());
            ps.setString(3, fromName);
            ps.setString(4, note);
            ps.setBytes(5, item == null ? null : item.serializeAsBytes());
            ps.setLong(6, gold);
            ps.setLong(7, now);
            ps.executeUpdate();
        }
        return new Gift(Bazaar.lastId(c), owner, from, fromName, note, item, gold, now);
    }

    /** 실패하면 아무것도 바뀌지 않고 null */
    private <T> T attempt(ProfileStore.Work<T> work) {
        try {
            return store.tx(work);
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "선물함 저장 실패", e);
            return null;
        }
    }

    private List<Gift> of(Player p) { return gifts.values().stream().filter(g -> g.owner.equals(p.getUniqueId())).toList(); }

    int count(Player p) { return of(p).size(); }

    // ── 보내기 ──

    /** 접속 중이 아니어도 한 번이라도 들어온 사람이면 찾는다 */
    private Target find(String name) {
        var p = Bukkit.getPlayerExact(name);
        if (p != null) return new Target(p.getUniqueId(), p.getName());
        try {
            return store.findPlayer(name);
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "이름을 찾지 못했습니다", e);
            return null;
        }
    }

    /** 손에 든 물건(shown 과 같은 것) n 개와 골드를 보낸다. shown 이 null 이면 골드만 */
    private void send(Player p, Target to, ItemStack shown, int n, long gold, String note) {
        var profile = plugin.profiles().get(p);
        if (profile == null || p.isDead() || (n < 1 && gold < 1)) return;
        if (gifts.values().stream().filter(g -> g.owner.equals(to.id) && p.getUniqueId().equals(g.from)).count() >= WAITING) {
            fail(p, to.name + " 님이 아직 풀지 않은 선물이 " + WAITING + "개 있습니다. 풀어 본 뒤에 다시 보내 주세요.");
            return;
        }
        var held = p.getInventory().getItemInMainHand();
        if (n > 0 && (!held.isSimilar(shown) || held.getAmount() < n)) {
            fail(p, "손에 든 물건이 바뀌었습니다. 다시 싸 주세요.");
            return;
        }
        var item = n > 0 ? held.asQuantity(n) : null;
        if (item != null && item.serializeAsBytes().length > Bazaar.MAX_BYTES) {
            fail(p, "안에 든 것이 너무 많아 보낼 수 없는 물건입니다.");
            return;
        }
        if (gold > 0 && !profile.spendGold(gold)) {
            fail(p, "골드가 부족합니다.");
            return;
        }
        var before = held.clone();
        if (item != null) {
            p.getInventory().setItemInMainHand(held.getAmount() == n ? null : held.asQuantity(held.getAmount() - n));
            p.saveData();
        }
        var gift = attempt(c -> {
            if (gold > 0) store.save(profile);
            return insert(c, to.id, p.getUniqueId(), p.getName(), note, item, gold);
        });
        if (gift == null) {
            if (gold > 0) profile.addGold(gold);
            if (item != null) {
                p.getInventory().setItemInMainHand(before);
                p.saveData();
            }
            fail(p, "저장하지 못해 보내지 않았습니다. 관리자에게 알려 주세요.");
            return;
        }
        gifts.put(gift.id, gift);
        p.playSound(p.getLocation(), Sound.ITEM_BUNDLE_INSERT, 1f, 0.9f);
        say(p, line(to.name + " 님에게 선물을 보냈습니다.", NamedTextColor.GREEN));
        arrived(gift);
    }

    private void arrived(Gift g) {
        var to = Bukkit.getPlayer(g.owner);
        if (to == null) return;
        to.playSound(to.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1.4f);
        say(to, link(g.fromName + " 님이 선물을 보냈습니다. [선물함 열기]"));
    }

    /** /rpg gift: 운영진 이름으로 한 사람이나 모두(한 번이라도 들어온 사람)에게. 보낸 수를 돌려준다 */
    int staff(String name, ItemStack item, long gold, String note) {
        var to = new LinkedHashSet<UUID>();
        if (name.equals("모두")) {
            try {
                for (var row : store.ranking()) to.add(row.id());
            } catch (SQLException e) {
                throw new IllegalArgumentException("플레이어 목록을 읽지 못했습니다.", e);
            }
            for (var p : Bukkit.getOnlinePlayers()) to.add(p.getUniqueId()); // 처음 들어와 아직 순위에 적히지 않은 사람
        } else {
            var one = find(name);
            if (one == null) throw new IllegalArgumentException("플레이어를 찾을 수 없습니다.");
            to.add(one.id);
        }
        var sent = attempt(c -> {
            var out = new ArrayList<Gift>();
            for (var id : to) out.add(insert(c, id, null, STAFF, clean(note), item, gold));
            return out;
        });
        if (sent == null) throw new IllegalArgumentException("저장하지 못해 보내지 않았습니다.");
        for (var g : sent) {
            gifts.put(g.id, g);
            arrived(g);
        }
        return sent.size();
    }

    // ── 풀기 ──

    private void unwrap(Player p, long id) {
        var g = gifts.get(id);
        var profile = plugin.profiles().get(p);
        if (g == null || !g.owner.equals(p.getUniqueId()) || profile == null || p.isDead()) return;
        if (g.item != null && p.getInventory().firstEmpty() == -1) {
            fail(p, "가방에 빈 칸이 없습니다.");
            return;
        }
        profile.addGold(g.gold);
        var done = attempt(c -> {
            Bazaar.delete(c, "gifts", id);
            if (g.gold > 0) store.save(profile);
            return true;
        });
        if (done == null) {
            profile.spendGold(g.gold);
            fail(p, "저장하지 못해 풀지 못했습니다. 관리자에게 알려 주세요.");
            return;
        }
        gifts.remove(id);
        if (g.item != null) {
            Jobs.give(p, g.item.clone());
            p.saveData();
        }
        p.playSound(p.getLocation(), Sound.ITEM_BUNDLE_DROP_CONTENTS, 1f, 1.1f);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.5f, 1.6f);
        p.getWorld().spawnParticle(Particle.WAX_ON, p.getLocation().add(0, 1, 0), 14, 0.5, 0.5, 0.5, 0);

        var text = new ArrayList<Component>();
        if (g.item != null) text.add(Bazaar.name(g.item));
        if (g.gold > 0) text.add(line(Bazaar.gold(g.gold), NamedTextColor.GOLD));
        if (!g.note.isEmpty()) text.add(line("\"" + g.note + "\"", NamedTextColor.WHITE));
        text.add(line(g.fromName + " 님이 보냄", NamedTextColor.GRAY));
        var buttons = new ArrayList<io.papermc.paper.registry.data.dialog.ActionButton>();
        if (g.from != null && Bukkit.getPlayer(g.from) != null) buttons.add(plugin.ui().button("고맙다고 전하기", NamedTextColor.GREEN, 150, pl -> {
            var from = Bukkit.getPlayer(g.from);
            if (from != null) {
                say(from, line(pl.getName() + " 님이 선물을 풀어 보고 고마워합니다.", NamedTextColor.LIGHT_PURPLE));
                from.playSound(from.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1.8f);
            }
            open(pl);
        }));
        plugin.ui().show(p, Board.Art.GIFT, null, List.of(Ui.item(g.item != null ? g.item.clone() : ItemStack.of(Material.GOLD_INGOT), text)), List.of(), buttons, 1, this::open);
    }

    // ── 창 ──

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (!(sender instanceof Player p) || plugin.profiles().get(p) == null) return true;
        if (a.length == 0) open(p);
        else form(p, a[0]);
        return true;
    }

    void open(Player p) {
        var mine = of(p);
        var ui = new ChestUi.Page(5, plugin.shop().art(p, ChestUi.GIFT_TOP, ChestUi.GIFT_BODY)).exit(0, p, plugin.menu());
        if (mine.isEmpty()) ui.set(4, 2, ChestUi.label(ItemStack.of(Material.BUNDLE), List.of(line("받은 선물이 없습니다", NamedTextColor.WHITE))), null);
        for (int i = 0; i < Math.min(SHOWN, mine.size()); i++) {
            var g = mine.get(i);
            var text = new ArrayList<Component>(List.of(line(g.fromName + " 님의 선물", g.from == null ? NamedTextColor.AQUA : NamedTextColor.GOLD)));
            if (!g.note.isEmpty()) text.add(line("\"" + g.note + "\"", NamedTextColor.WHITE));
            text.add(line(ago(g.sent), NamedTextColor.GRAY));
            text.add(line("누르면 풀어 봅니다", NamedTextColor.YELLOW));
            ui.set(i % COLS, 1 + i / COLS, ChestUi.icon("gui/parcel_" + g.id % WRAPS, text), pl -> unwrap(pl, g.id));
        }
        ui.set(0, 4, ChestUi.label(ItemStack.of(Material.WRITABLE_BOOK), List.of(line("선물 보내기", NamedTextColor.GOLD),
                line("손에 든 물건이나 골드를 싸서 보냅니다", NamedTextColor.GRAY),
                line("접속하지 않은 사람에게도 보낼 수 있습니다", NamedTextColor.GRAY))), pl -> form(pl, ""));
        if (mine.size() > SHOWN) ui.set(8, 4, ChestUi.label(ItemStack.of(Material.CHEST), List.of(line("선물 " + (mine.size() - SHOWN) + "개가 더 있습니다", NamedTextColor.WHITE),
                line("풀어 보면 이어서 보입니다", NamedTextColor.GRAY))), null);
        ui.open(p);
    }

    private static String ago(long at) {
        long min = Math.max(0, System.currentTimeMillis() - at) / 60_000;
        return min < 1 ? "방금" : min < 60 ? min + "분 전" : min < 1440 ? min / 60 + "시간 전" : min / 1440 + "일 전";
    }

    /** 선물을 싸는 창. name 은 받을 사람 칸에 미리 적어 둘 이름 */
    void form(Player p, String name) {
        var hand = p.getInventory().getItemInMainHand();
        if (plugin.archery().borrowed(hand)) {
            fail(p, "빌린 물건은 보낼 수 없습니다.");
            return;
        }
        var shown = hand.isEmpty() ? null : hand.clone();
        var inputs = new ArrayList<DialogInput>();
        inputs.add(DialogInput.text("to", Component.text("받을 사람")).initial(name.length() > 16 ? "" : name).maxLength(16).build());
        if (shown != null) inputs.add(DialogInput.text("count", Component.text("개수 (가진 것 " + shown.getAmount() + "개, 0 이면 골드만)")).initial(String.valueOf(shown.getAmount())).maxLength(3).build());
        inputs.add(DialogInput.text("gold", Component.text("함께 넣을 골드")).initial("0").maxLength(12).build());
        inputs.add(DialogInput.text("note", Component.text("한마디 (비워도 됩니다)")).maxLength(NOTE).build());
        var wrap = plugin.ui().button(Component.text("보자기에 싸기", NamedTextColor.GREEN), List.of(), 150, (pl, view) -> {
            var typed = view.getText("to");
            long n = shown == null ? 0 : Bazaar.number(view.getText("count")), gold = Bazaar.number(view.getText("gold"));
            check(pl, typed == null ? "" : typed.trim(), shown, n, gold, clean(view.getText("note")));
        });
        plugin.ui().show(p, Board.Art.GIFT, null, List.of(shown == null ? Ui.text(line("손에 든 물건이 없어 골드만 보냅니다", NamedTextColor.GRAY))
                : Ui.item(shown.clone(), List.of(Bazaar.name(shown)))), inputs, List.of(wrap), 1, this::open);
    }

    /** 적은 것을 살피고, 받을 사람의 이름을 다시 보여 주며 묻는다 */
    private void check(Player p, String name, ItemStack shown, long n, long gold, String note) {
        var to = name.isEmpty() ? null : find(name);
        String wrong = to == null ? "그런 이름으로 들어온 사람이 없습니다."
                : to.id.equals(p.getUniqueId()) ? "자신에게는 보낼 수 없습니다."
                : n < 0 || (shown != null && n > shown.getAmount()) ? "개수를 다시 적어 주세요."
                : gold < 0 ? "골드를 숫자로 적어 주세요."
                : n == 0 && gold == 0 ? "물건이나 골드를 넣어 주세요."
                : gold > plugin.profiles().get(p).gold() ? "골드가 부족합니다." : null;
        if (wrong != null) {
            fail(p, wrong);
            return;
        }
        var text = new ArrayList<Component>();
        if (n > 0) text.add(Bazaar.name(shown.asQuantity((int) n)));
        if (gold > 0) text.add(line(Bazaar.gold(gold), NamedTextColor.GOLD));
        text.add(line(to.name + " 님에게 보낼까요? 되돌릴 수 없습니다.", NamedTextColor.WHITE));
        plugin.ui().confirm(p, Board.Art.GIFT, List.of(Ui.item(n > 0 ? shown.asQuantity((int) n) : ItemStack.of(Material.GOLD_INGOT), text)),
                line("보내기", NamedTextColor.GREEN), pl -> send(pl, to, shown, (int) n, gold, note), line("취소", NamedTextColor.GRAY), this::open);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        var p = e.getPlayer();
        p.getScheduler().runDelayed(plugin, t -> {
            int n = count(p);
            if (n > 0) say(p, link("풀지 않은 선물이 " + n + "개 있습니다. [선물함 열기]"));
        }, null, 95L);
    }

    // ── 글 ──

    /** 한 줄의 보통 글자만 남긴다 */
    static String clean(String s) {
        var out = s == null ? "" : s.replaceAll("[§\\p{Cntrl}]", "").trim();
        return out.length() > NOTE ? out.substring(0, NOTE) : out;
    }

    private static Component link(String text) { return line(text, NamedTextColor.YELLOW).clickEvent(ClickEvent.runCommand("/선물함")); }

    private static void say(Player p, Component text) { p.sendMessage(Component.text("[선물함] ", NamedTextColor.GOLD).append(text)); }

    private static void fail(Player p, String text) {
        say(p, line(text, NamedTextColor.RED));
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
    }
}
