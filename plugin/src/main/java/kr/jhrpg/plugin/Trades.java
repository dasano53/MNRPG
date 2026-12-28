package kr.jhrpg.plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 마주 보고 하는 거래: /거래 <이름> 이나 모험가 창의 단추로 청하고, 상대도 같은 명령을 쓰면(채팅의 [거래하기]) 창이 열린다.
 * 올린 물건과 골드는 둘 다 확인할 때까지 각자의 가방에 그대로 있고, 하나라도 바뀌면 두 사람의 확인이 풀린다.
 *
 * 복사 방지는 장터(Bazaar)와 같다: 물건은 먼저 빼고 나중에 넣고, 두 사람의 골드는 한 트랜잭션으로 함께 바꾼다.
 */
final class Trades implements Listener, CommandExecutor {
    /** 한 사람의 칸. 배경 그림(tools/gen_gui.py 의 trade)과 같아야 한다 */
    private static final int COLS = 4, ROWS = 3, TOP = 1, THEIRS = 5, GOLD_ROW = 4, BUTTONS = 5;
    private static final int RANGE = 10;
    /** 한 번에 올릴 수 있는 골드. 금액 칸에 들어가는 자릿수다 */
    static final long MAX_GOLD = 999_999;
    private static final long ASK_MS = 60_000;
    /** 바뀐 뒤 이만큼은 확인을 받지 않는다. 확인을 누르는 순간 물건을 바꿔치기하지 못하게 한다 */
    static final long SETTLE_MS = 1500;
    private static final int[] COINS = {10, 100, 1000, 10_000};
    private static final Material[] COIN_ICONS = {Material.GOLD_NUGGET, Material.RAW_GOLD, Material.GOLD_INGOT, Material.GOLD_BLOCK};

    private record Ask(UUID from, UUID to) {}

    private static final class Side {
        final Player p;
        /** 가방 칸 -> 올린 물건 (올린 개수만큼의 사본) */
        final Map<Integer, ItemStack> items = new LinkedHashMap<>();
        long gold;
        boolean ok;
        ChestUi.Page page;

        Side(Player p) { this.p = p; }
    }

    private static final class Trade {
        final Side a, b;
        long changed = System.currentTimeMillis();
        /** 창을 다시 그리는 동안 닫히는 것은 그만두는 것이 아니다 */
        boolean drawing;

        Trade(Player a, Player b) {
            this.a = new Side(a);
            this.b = new Side(b);
        }

        Side side(Player p) { return a.p.equals(p) ? a : b; }

        Side other(Side s) { return s == a ? b : a; }
    }

    private final JhRpgPlugin plugin;
    private final ProfileStore store;
    private final Map<Ask, Long> asks = new HashMap<>();
    private final Map<UUID, Trade> live = new HashMap<>();

    Trades(JhRpgPlugin plugin, ProfileStore store) {
        this.plugin = plugin;
        this.store = store;
    }

    // ── 청하기 ──

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (!(sender instanceof Player p)) return true;
        var to = a.length == 0 ? null : Bukkit.getPlayerExact(a[0]);
        if (a.length == 0) say(p, line("/거래 <이름> 으로 가까이 있는 사람에게 거래를 청합니다.", NamedTextColor.GRAY));
        else if (to == null || !p.canSee(to)) fail(p, "접속 중인 사람이 아닙니다: " + a[0]);
        else ask(p, to);
        return true;
    }

    /** 두 사람이 마주 보고 거래할 수 없는 까닭. 할 수 있으면 null */
    private String apart(Player p, Player to) {
        for (var q : List.of(p, to)) {
            if (plugin.profiles().get(q) == null || q.isDead() || q.getGameMode() == GameMode.SPECTATOR) return "지금은 거래할 수 없습니다.";
            if (q.getWorld().getName().equals(Dungeons.WORLD)) return "던전 안에서는 거래할 수 없습니다.";
            if (plugin.archery().playing(q)) return "활터 놀이가 끝난 뒤에 거래할 수 있습니다.";
        }
        return p.getWorld() != to.getWorld() || p.getLocation().distance(to.getLocation()) > RANGE ? to.getName() + " 님과 " + RANGE + "칸 안에 있어야 합니다." : null;
    }

    /** 지금 거래를 청할 수 없는 까닭. 청할 수 있으면 null */
    String cannot(Player p, Player to) {
        return p.equals(to) ? "자신과는 거래할 수 없습니다."
                : live.containsKey(p.getUniqueId()) ? "이미 거래하고 있습니다."
                : live.containsKey(to.getUniqueId()) ? to.getName() + " 님은 다른 사람과 거래하고 있습니다."
                : apart(p, to);
    }

    /** 거래를 청한다. 상대가 이미 청해 두었으면 창을 연다 */
    void ask(Player p, Player to) {
        var why = cannot(p, to);
        if (why != null) {
            fail(p, why);
            return;
        }
        long now = System.currentTimeMillis();
        asks.values().removeIf(until -> until < now);
        if (asks.remove(new Ask(to.getUniqueId(), p.getUniqueId())) != null) {
            asks.remove(new Ask(p.getUniqueId(), to.getUniqueId()));
            var t = new Trade(p, to);
            live.put(p.getUniqueId(), t);
            live.put(to.getUniqueId(), t);
            draw(t);
            return;
        }
        if (asks.putIfAbsent(new Ask(p.getUniqueId(), to.getUniqueId()), now + ASK_MS) != null) {
            fail(p, "이미 청했습니다. " + to.getName() + " 님의 답을 기다려 주세요.");
            return;
        }
        say(p, line(to.getName() + " 님에게 거래를 청했습니다.", NamedTextColor.GREEN));
        say(to, line(p.getName() + " 님이 거래를 청합니다. ", NamedTextColor.YELLOW)
                .append(line("[거래하기]", NamedTextColor.GREEN).clickEvent(ClickEvent.runCommand("/거래 " + p.getName()))).append(line(" (60초)", NamedTextColor.GRAY)));
        to.playSound(to.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1.2f);
    }

    // ── 창 ──

    /** 두 사람의 창을 새로 그린다 */
    private void draw(Trade t) {
        t.drawing = true;
        for (var s : List.of(t.a, t.b)) {
            s.page = page(t, s);
            s.page.open(s.p);
        }
        t.drawing = false;
        for (var s : List.of(t.a, t.b)) if (s.p.getOpenInventory().getTopInventory().getHolder(false) != s.page) {
            end(t, line("창을 열 수 없어 거래를 그만두었습니다.", NamedTextColor.GRAY));
            return;
        }
    }

    private ChestUi.Page page(Trade t, Side me) {
        var you = t.other(me);
        var art = new ChestUi.Art(ChestUi.TRADE_TOP, ChestUi.TRADE_BODY);
        if (me.ok) art.put(5, ChestUi.TRADE_READY, 76);
        if (you.ok) art.put(95, ChestUi.TRADE_READY, 76);
        art.put(97, me.ok ? ChestUi.TRADE_OK + 1 : ChestUi.TRADE_OK, 72);
        art.number(29, String.format("%,d", me.gold), TextColor.color(0xFFE9A8)).number(101, String.format("%,d", you.gold), TextColor.color(0xFFE9A8));

        var ui = new ChestUi.Page(6, art).set(0, 0, ChestUi.blank(List.of(line("그만두기", NamedTextColor.RED))), Player::closeInventory);
        ui.set(4, 2, ChestUi.blank(List.of(line("거래하는 법", NamedTextColor.GOLD), line("가방의 물건을 누르면 모두 올립니다", NamedTextColor.WHITE), line("우클릭하면 하나씩 올립니다", NamedTextColor.WHITE),
                line("올린 물건을 누르면 내립니다", NamedTextColor.WHITE), line("둘 다 확인하면 바뀝니다", NamedTextColor.YELLOW))), null);
        int i = 0;
        for (var item : me.items.values()) ui.set(i % COLS, TOP + i++ / COLS, item.clone(), null);
        i = 0;
        for (var item : you.items.values()) ui.set(THEIRS + i % COLS, TOP + i++ / COLS, item.clone(), null);
        ui.set(0, GOLD_ROW, face(me, "나"), null).set(8, GOLD_ROW, face(you, you.p.getName()), null);
        for (int n = 0; n < COINS.length; n++) ui.set(n, BUTTONS, ChestUi.label(ItemStack.of(COIN_ICONS[n]), List.of(line(Bazaar.gold(COINS[n]), NamedTextColor.GOLD),
                line("누르면 더 올립니다", NamedTextColor.WHITE), line("우클릭하면 내립니다", NamedTextColor.GRAY), line("가진 골드 " + Bazaar.gold(plugin.profiles().get(me.p).gold()), NamedTextColor.GRAY))), null);
        for (int col = THEIRS; col < 9; col++) ui.set(col, BUTTONS, ChestUi.blank(me.ok ? List.of(line("확인 취소", NamedTextColor.YELLOW), line("상대의 확인을 기다리고 있습니다", NamedTextColor.GRAY))
                : List.of(line("확인", NamedTextColor.GREEN), line("둘 다 확인하면 바로 바뀌고 되돌릴 수 없습니다", NamedTextColor.GRAY))), p -> agree(t, me));
        return ui.tap((p, bag, slot, right) -> tap(t, me, bag, slot, right));
    }

    private ItemStack face(Side s, String name) {
        var item = ItemStack.of(Material.PLAYER_HEAD);
        item.editMeta(SkullMeta.class, m -> m.setOwningPlayer(s.p));
        return ChestUi.label(item, List.of(line(name, NamedTextColor.WHITE), line("Lv." + plugin.profiles().get(s.p).level(), NamedTextColor.YELLOW), s.ok ? line("확인했습니다", NamedTextColor.GREEN) : line("고르는 중", NamedTextColor.GRAY)));
    }

    private void tap(Trade t, Side me, boolean bag, int slot, boolean right) {
        if (live.get(me.p.getUniqueId()) != t) return;
        if (bag) offer(t, me, slot, right);
        else if (slot / 9 == BUTTONS && slot % 9 < COINS.length) {
            long max = Math.min(MAX_GOLD, plugin.profiles().get(me.p).gold()), now = Math.clamp(me.gold + (right ? -1 : 1) * COINS[slot % 9], 0, max);
            if (now != me.gold) {
                me.gold = now;
                changed(t);
            } else if (!right) fail(me.p, max == MAX_GOLD ? "한 번에 " + Bazaar.gold(MAX_GOLD) + " 까지 올릴 수 있습니다." : "가진 골드를 모두 올렸습니다.");
        } else if (slot / 9 >= TOP && slot / 9 < TOP + ROWS && slot % 9 < COLS) {
            int n = (slot / 9 - TOP) * COLS + slot % 9;
            if (n >= me.items.size()) return;
            var from = List.copyOf(me.items.keySet()).get(n);
            var item = me.items.get(from);
            if (right && item.getAmount() > 1) item.setAmount(item.getAmount() - 1);
            else me.items.remove(from);
            changed(t);
        }
    }

    /** 가방의 물건을 올린다. 물건은 가방에 그대로 있다 */
    private void offer(Trade t, Side me, int slot, boolean one) {
        var item = slot < 0 || slot >= me.p.getInventory().getStorageContents().length ? null : me.p.getInventory().getItem(slot);
        if (item == null || item.isEmpty()) return;
        var before = me.items.get(slot);
        int n = one ? (before == null ? 0 : before.getAmount()) + 1 : item.getAmount();
        if (n > item.getAmount() || (before != null && before.getAmount() == n)) return;
        if (plugin.archery().borrowed(item)) fail(me.p, "빌린 물건은 올릴 수 없습니다.");
        else if (before == null && me.items.size() == COLS * ROWS) fail(me.p, "한 번에 " + COLS * ROWS + "가지까지 올릴 수 있습니다.");
        else {
            me.items.put(slot, item.asQuantity(n));
            changed(t);
        }
    }

    private void changed(Trade t) {
        t.a.ok = t.b.ok = false;
        t.changed = System.currentTimeMillis();
        for (var s : List.of(t.a, t.b)) s.p.playSound(s.p.getLocation(), Sound.ITEM_BUNDLE_INSERT, 0.7f, 1.1f);
        draw(t);
    }

    private void agree(Trade t, Side me) {
        if (live.get(me.p.getUniqueId()) != t) return;
        if (!me.ok) {
            if (System.currentTimeMillis() - t.changed < SETTLE_MS) {
                fail(me.p, "방금 바뀌었습니다. 다시 살펴보고 눌러 주세요.");
                return;
            }
            if (t.a.items.isEmpty() && t.b.items.isEmpty() && t.a.gold == 0 && t.b.gold == 0) {
                fail(me.p, "올린 것이 없습니다.");
                return;
            }
        }
        me.ok = !me.ok;
        for (var s : List.of(t.a, t.b)) s.p.playSound(s.p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, me.ok ? 1.6f : 0.8f);
        if (t.a.ok && t.b.ok) finish(t);
        else draw(t);
    }

    // ── 맞바꾸기 ──

    /** 바꿀 수 없는 까닭. 바꿀 수 있으면 null */
    private String problem(Side s, Side other) {
        var bag = s.p.getInventory().getStorageContents();
        for (var e : s.items.entrySet()) {
            var now = bag[e.getKey()];
            if (now == null || !now.isSimilar(e.getValue()) || now.getAmount() < e.getValue().getAmount()) {
                s.items.remove(e.getKey());
                return s.p.getName() + " 님의 가방이 바뀌어 물건 하나를 내렸습니다.";
            }
            bag[e.getKey()] = rest(now, e.getValue());
        }
        long gold = plugin.profiles().get(s.p).gold();
        if (gold < s.gold) {
            s.gold = gold;
            return s.p.getName() + " 님의 골드가 모자랍니다.";
        }
        var room = Bukkit.createInventory(null, bag.length);
        room.setContents(bag);
        return room.addItem(copies(other)).isEmpty() ? null : s.p.getName() + " 님의 가방에 빈 칸이 모자랍니다.";
    }

    private static ItemStack rest(ItemStack now, ItemStack given) { return now.getAmount() == given.getAmount() ? null : now.asQuantity(now.getAmount() - given.getAmount()); }

    private static ItemStack[] copies(Side s) { return s.items.values().stream().map(ItemStack::clone).toArray(ItemStack[]::new); }

    private void finish(Trade t) {
        var a = t.a;
        var b = t.b;
        var why = apart(a.p, b.p);
        if (why != null) {
            end(t, line("서로 떨어져 거래를 그만두었습니다.", NamedTextColor.GRAY));
            return;
        }
        why = problem(a, b);
        if (why == null) why = problem(b, a);
        if (why != null) {
            for (var s : List.of(a, b)) fail(s.p, why);
            changed(t);
            return;
        }
        var pa = plugin.profiles().get(a.p);
        var pb = plugin.profiles().get(b.p);
        var before = Map.of(a, clones(a.p), b, clones(b.p));
        for (var s : List.of(a, b)) {
            var inv = s.p.getInventory();
            s.items.forEach((slot, item) -> inv.setItem(slot, rest(inv.getItem(slot), item)));
            s.p.saveData();
        }
        move(pa, pb, a.gold, b.gold);
        try {
            store.tx(c -> {
                store.save(pa);
                store.save(pb);
                return null;
            });
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "거래 저장 실패", e);
            move(pa, pb, -a.gold, -b.gold);
            before.forEach((s, bag) -> {
                s.p.getInventory().setStorageContents(bag);
                s.p.saveData();
            });
            end(t, line("저장하지 못해 거래하지 않았습니다. 관리자에게 알려 주세요.", NamedTextColor.RED));
            return;
        }
        for (var s : List.of(a, b)) {
            for (var item : copies(t.other(s))) Jobs.give(s.p, item);
            s.p.saveData();
            s.p.playSound(s.p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.5f);
        }
        plugin.getLogger().info("거래: " + a.p.getName() + " " + list(a) + " <-> " + b.p.getName() + " " + list(b));
        end(t, null);
        for (var s : List.of(a, b)) {
            var got = t.other(s);
            say(s.p, line(got.p.getName() + " 님과 거래를 마쳤습니다.", NamedTextColor.GREEN));
            for (var item : got.items.values()) say(s.p, line("받음: ", NamedTextColor.GRAY).append(Bazaar.name(item)));
            if (got.gold > 0) say(s.p, line("받음: ", NamedTextColor.GRAY).append(line(Bazaar.gold(got.gold), NamedTextColor.GOLD)));
        }
    }

    private static ItemStack[] clones(Player p) {
        var bag = p.getInventory().getStorageContents();
        for (int i = 0; i < bag.length; i++) if (bag[i] != null) bag[i] = bag[i].clone();
        return bag;
    }

    /** a 가 give, b 가 back 을 내고 서로 받는다. 음수면 되돌린다. 두 사람 모두 낼 만큼 있는지는 먼저 살핀다 */
    private static void move(kr.jhrpg.core.PlayerProfile a, kr.jhrpg.core.PlayerProfile b, long give, long back) {
        long net = give - back; // 차이만 옮겨도 결과가 같다
        if (net > 0) {
            if (!a.spendGold(net)) throw new IllegalStateException("거래 골드 부족");
            b.addGold(net);
        } else if (net < 0) {
            if (!b.spendGold(-net)) throw new IllegalStateException("거래 골드 부족");
            a.addGold(-net);
        }
    }

    private static String list(Side s) {
        var out = new ArrayList<String>();
        for (var item : s.items.values()) out.add(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(Bazaar.name(item)));
        if (s.gold > 0) out.add(Bazaar.gold(s.gold));
        return out.toString();
    }

    // ── 끝내기 ──

    /** 거래를 끝내고 창을 닫는다. 물건은 가방에서 나간 적이 없으므로 돌려줄 것이 없다 */
    private void end(Trade t, Component why) {
        for (var s : List.of(t.a, t.b)) {
            if (!live.remove(s.p.getUniqueId(), t)) continue;
            if (why != null) say(s.p, why);
            s.p.getScheduler().run(plugin, x -> { // 닫히는 도중에는 다시 닫지 않는다
                if (s.p.getOpenInventory().getTopInventory().getHolder(false) == s.page) s.p.closeInventory();
            }, null);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        var t = live.get(e.getPlayer().getUniqueId());
        if (t != null && !t.drawing) end(t, line(e.getPlayer().getName() + " 님이 거래를 그만두었습니다.", NamedTextColor.GRAY));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        var id = e.getPlayer().getUniqueId();
        var t = live.get(id);
        if (t != null) end(t, line(e.getPlayer().getName() + " 님이 접속을 끊었습니다.", NamedTextColor.GRAY));
        asks.keySet().removeIf(a -> a.from.equals(id) || a.to.equals(id));
    }

    private static void say(Player p, Component text) { p.sendMessage(Component.text("[거래] ", NamedTextColor.GOLD).append(text)); }

    private static void fail(Player p, String text) {
        say(p, line(text, NamedTextColor.RED));
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
    }
}
