package kr.jhrpg.plugin;

import kr.jhrpg.plugin.QuestConfig.QuestDef;
import kr.jhrpg.plugin.QuestConfig.Type;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.time.LocalDate;
import java.util.*;

import static kr.jhrpg.plugin.RpgConfig.ph;

/**
 * 의뢰(퀘스트). 게시판(/의뢰 또는 게시판지기 NPC)에서 받고, 조건을 채우면 다시 게시판에서 보상을 받는다.
 * 진행 상태는 플레이어 PDC 에 문자열로 저장한다:
 *   jhrpg:quest_active = "id=진행도;..."   jhrpg:quest_done = "id=완료한 날(epochDay);..."
 */
public final class Quests implements Listener, CommandExecutor {
    enum State { LOCKED, AVAILABLE, ACTIVE, READY, DONE }

    private final JhRpgPlugin plugin;
    private final NamespacedKey activeKey, doneKey;

    public Quests(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.activeKey = new NamespacedKey(plugin, "quest_active");
        this.doneKey = new NamespacedKey(plugin, "quest_done");
    }

    private Map<String, QuestDef> defs() { return plugin.questConfig().quests(); }

    // ── 저장 ──

    private Map<String, Integer> read(Player p, NamespacedKey key) {
        var out = new LinkedHashMap<String, Integer>();
        var raw = p.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (raw == null || raw.isEmpty()) return out;
        for (var part : raw.split(";")) {
            var kv = part.split("=", 2);
            if (kv.length != 2) continue;
            try {
                out.put(kv[0], Integer.parseInt(kv[1]));
            } catch (NumberFormatException ignored) {
                // 손상된 항목은 버린다
            }
        }
        return out;
    }

    private void write(Player p, NamespacedKey key, Map<String, Integer> map) {
        var sj = new StringJoiner(";");
        map.forEach((k, v) -> sj.add(k + "=" + v));
        p.getPersistentDataContainer().set(key, PersistentDataType.STRING, sj.toString());
    }

    private static int today() { return (int) LocalDate.now().toEpochDay(); }

    // ── 상태 ──

    private int level(Player p) {
        var profile = plugin.profiles().get(p);
        return profile == null ? 0 : profile.level();
    }

    private int progressOf(Player p, QuestDef q, Map<String, Integer> active) {
        return q.type() == Type.LEVEL ? Math.min(q.amount(), level(p)) : active.getOrDefault(q.id(), 0);
    }

    State state(Player p, QuestDef q, Map<String, Integer> active, Map<String, Integer> done) {
        if (active.containsKey(q.id())) return progressOf(p, q, active) >= q.amount() ? State.READY : State.ACTIVE;
        var doneDay = done.get(q.id());
        if (doneDay != null && (!q.daily() || doneDay >= today())) return State.DONE;
        if (level(p) < q.minLevel()) return State.LOCKED;
        for (var r : q.requires()) if (!done.containsKey(r)) return State.LOCKED;
        return State.AVAILABLE;
    }

    // ── 진행 ──

    /** 처치/클리어가 일어났을 때 맞는 진행 중 의뢰를 1 올린다 */
    public void progress(Player p, Type type, String target) {
        var active = read(p, activeKey);
        if (active.isEmpty()) return;
        boolean changed = false;
        for (var entry : active.entrySet()) {
            var q = defs().get(entry.getKey());
            if (q == null || q.type() != type || entry.getValue() >= q.amount()) continue;
            if (!(q.target().equals(target) || (type == Type.KILL && q.target().equals("any")))) continue;
            int now = entry.getValue() + 1;
            entry.setValue(now);
            changed = true;
            if (now >= q.amount()) {
                plugin.hud().notice(p, plugin.config().message("quest-ready", ph("name", q.name())), 4);
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.6f);
            } else {
                p.sendActionBar(plugin.config().message("quest-progress", ph("name", q.name()), ph("now", now), ph("max", q.amount())));
            }
        }
        if (changed) write(p, activeKey, active);
    }

    @EventHandler
    public void onKill(EntityDeathEvent e) {
        var killer = e.getEntity().getKiller();
        var id = Mobs.idOf(e.getEntity());
        if (killer != null && id != null) progress(killer, Type.KILL, id);
    }

    // ── 게시판 창 ──

    static final class Screen implements InventoryHolder {
        final List<String> ids = new ArrayList<>();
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
        s.inventory = plugin.getServer().createInventory(s, 54, Component.text("의뢰 게시판"));
        render(p, s);
        p.openInventory(s.inventory);
    }

    @SuppressWarnings("UnstableApiUsage")
    private void render(Player p, Screen s) {
        s.inventory.clear();
        s.ids.clear();
        var active = read(p, activeKey);
        var done = read(p, doneKey);
        for (var q : defs().values()) {
            if (s.ids.size() >= 54) break;
            var state = state(p, q, active, done);
            var icon = ItemStack.of(switch (state) {
                case LOCKED -> Material.GRAY_DYE;
                case AVAILABLE -> Material.PAPER;
                case ACTIVE -> Material.WRITABLE_BOOK;
                case READY -> Material.ENCHANTED_BOOK;
                case DONE -> Material.BOOK;
            });
            var lore = new ArrayList<Component>();
            lore.add(Weapons.line(q.desc(), NamedTextColor.WHITE));
            if (state == State.ACTIVE || state == State.READY)
                lore.add(Weapons.line("진행 " + progressOf(p, q, active) + " / " + q.amount(), NamedTextColor.AQUA));
            else if (q.type() != Type.LEVEL)
                lore.add(Weapons.line("목표 " + q.amount() + (q.type() == Type.KILL ? "마리" : "회"), NamedTextColor.GRAY));
            lore.add(Weapons.line("보상: " + rewardText(q), NamedTextColor.GOLD));
            lore.add(Component.empty());
            lore.add(switch (state) {
                case LOCKED -> Weapons.line(lockReason(p, q, done), NamedTextColor.RED);
                case AVAILABLE -> Weapons.line("클릭하여 수락", NamedTextColor.YELLOW);
                case ACTIVE -> Weapons.line("진행 중 · Shift+클릭으로 포기", NamedTextColor.GRAY);
                case READY -> Weapons.line("클릭하여 보상 받기!", NamedTextColor.GREEN);
                case DONE -> Weapons.line(q.daily() ? "오늘 완료함 (내일 다시)" : "완료함", NamedTextColor.DARK_GRAY);
            });
            var color = switch (state) {
                case READY -> NamedTextColor.GREEN;
                case ACTIVE -> NamedTextColor.AQUA;
                case AVAILABLE -> NamedTextColor.YELLOW;
                default -> NamedTextColor.GRAY;
            };
            icon.editMeta(m -> {
                m.displayName(Weapons.line(q.name(), color));
                m.lore(lore);
            });
            s.inventory.setItem(s.ids.size(), icon);
            s.ids.add(q.id());
        }
    }

    private String lockReason(Player p, QuestDef q, Map<String, Integer> done) {
        if (level(p) < q.minLevel()) return "Lv." + q.minLevel() + " 부터";
        for (var r : q.requires()) {
            if (!done.containsKey(r)) {
                var req = defs().get(r);
                return "먼저: " + (req == null ? r : req.name());
            }
        }
        return "";
    }

    private static String rewardText(QuestDef q) {
        var parts = new ArrayList<String>();
        var r = q.rewards();
        if (r.gold() > 0) parts.add(r.gold() + "G");
        if (r.exp() > 0) parts.add("경험치 " + r.exp());
        for (var d : r.drops()) {
            var name = switch (d.item()) {
                case "protect_scroll" -> "장비 보호권";
                case "gear" -> "장비";
                default -> d.grade().displayName + " 권능 카드";
            };
            parts.add(d.chance() < 1 ? name + "(" + Math.round(d.chance() * 100) + "%)" : name);
        }
        return String.join(", ", parts);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Screen s)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != s.inventory) return;
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= s.ids.size()) return;
        var q = defs().get(s.ids.get(slot));
        if (q == null) return;
        var active = read(p, activeKey);
        var done = read(p, doneKey);
        switch (state(p, q, active, done)) {
            case AVAILABLE -> {
                active.put(q.id(), 0);
                write(p, activeKey, active);
                p.sendMessage(plugin.config().message("quest-accept", ph("name", q.name())));
                p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1f);
            }
            case ACTIVE -> {
                if (!e.isShiftClick()) return;
                active.remove(q.id());
                write(p, activeKey, active);
                p.sendMessage(plugin.config().message("quest-abandon", ph("name", q.name())));
            }
            case READY -> {
                active.remove(q.id());
                write(p, activeKey, active);
                done.put(q.id(), today());
                write(p, doneKey, done);
                var got = Mobs.grant(plugin, p, q.rewards());
                p.sendMessage(plugin.config().message("quest-complete", ph("name", q.name()), ph("list", String.join(", ", got))));
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1.2f);
            }
            default -> {
                return;
            }
        }
        render(p, s);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Screen) e.setCancelled(true);
    }
}
