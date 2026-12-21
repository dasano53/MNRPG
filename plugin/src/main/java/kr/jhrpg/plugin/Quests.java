package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import kr.jhrpg.plugin.QuestConfig.QuestDef;
import kr.jhrpg.plugin.QuestConfig.Type;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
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

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    private static String badge(State state) {
        return switch (state) {
            case READY -> "[완료] ";
            case ACTIVE -> "[진행] ";
            case AVAILABLE -> "[새 의뢰] ";
            case LOCKED -> "[잠김] ";
            case DONE -> "[끝] ";
        };
    }

    private static NamedTextColor color(State state) {
        return switch (state) {
            case READY -> NamedTextColor.GREEN;
            case ACTIVE -> NamedTextColor.AQUA;
            case AVAILABLE -> NamedTextColor.YELLOW;
            default -> NamedTextColor.GRAY;
        };
    }

    /** 의뢰 한 줄 설명 (목록 버튼 툴팁·상세 창 공용) */
    private List<Component> describe(Player p, QuestDef q, State state, Map<String, Integer> active, Map<String, Integer> done) {
        var lines = new ArrayList<Component>();
        lines.add(Weapons.line(q.desc(), NamedTextColor.WHITE));
        if (state == State.ACTIVE || state == State.READY)
            lines.add(Weapons.line("진행 " + progressOf(p, q, active) + " / " + q.amount(), NamedTextColor.AQUA));
        else if (q.type() != Type.LEVEL)
            lines.add(Weapons.line("목표 " + q.amount() + (q.type() == Type.KILL ? "마리" : "회"), NamedTextColor.GRAY));
        lines.add(Weapons.line("보상: " + rewardText(q), NamedTextColor.GOLD));
        lines.add(switch (state) {
            case LOCKED -> Weapons.line(lockReason(p, q, done), NamedTextColor.RED);
            case AVAILABLE -> Weapons.line(q.daily() ? "매일 받을 수 있는 의뢰" : "받을 수 있는 의뢰", NamedTextColor.YELLOW);
            case ACTIVE -> Weapons.line("진행 중", NamedTextColor.GRAY);
            case READY -> Weapons.line("조건 달성! 보상을 받으세요", NamedTextColor.GREEN);
            case DONE -> Weapons.line(q.daily() ? "오늘 완료함 (내일 다시)" : "완료함", NamedTextColor.DARK_GRAY);
        });
        return lines;
    }

    /** 게시판: 의뢰 목록. 완료 가능한 것부터 보여 준다. */
    public void open(Player p) {
        var active = read(p, activeKey);
        var done = read(p, doneKey);
        var list = new ArrayList<>(defs().values());
        list.sort(Comparator.comparingInt(q -> switch (state(p, q, active, done)) {
            case READY -> 0;
            case ACTIVE -> 1;
            case AVAILABLE -> 2;
            case LOCKED -> 3;
            case DONE -> 4;
        }));
        var buttons = new ArrayList<ActionButton>();
        for (var q : list) {
            var state = state(p, q, active, done);
            buttons.add(plugin.ui().button(Weapons.line(badge(state) + q.name(), color(state)),
                    describe(p, q, state, active, done), 190, pl -> detail(pl, q.id())));
        }
        plugin.ui().show(p, "의뢰 게시판", List.of(Ui.text(
                Weapons.line("의뢰를 눌러 자세히 보고 받거나 보상을 받습니다.", NamedTextColor.GRAY))), buttons, 2, null);
    }

    private void detail(Player p, String id) {
        var q = defs().get(id);
        if (q == null) {
            open(p);
            return;
        }
        var active = read(p, activeKey);
        var done = read(p, doneKey);
        var state = state(p, q, active, done);
        var lines = new ArrayList<Component>();
        lines.add(Weapons.line(badge(state) + q.name(), color(state)));
        lines.addAll(describe(p, q, state, active, done));
        var buttons = new ArrayList<ActionButton>();
        switch (state) {
            case AVAILABLE -> buttons.add(plugin.ui().button("수락하기", NamedTextColor.YELLOW, 150, pl -> {
                act(pl, id, State.AVAILABLE);
                open(pl);
            }));
            case READY -> buttons.add(plugin.ui().button("보상 받기", NamedTextColor.GREEN, 150, pl -> {
                act(pl, id, State.READY);
                open(pl);
            }));
            case ACTIVE -> buttons.add(plugin.ui().button("포기하기", NamedTextColor.RED, 150, pl ->
                    plugin.ui().confirm(pl, "의뢰 포기", List.of(Ui.text(Weapons.line("'" + q.name() + "' 의뢰를 포기할까요? 진행도가 사라집니다.", NamedTextColor.WHITE))),
                            Weapons.line("포기", NamedTextColor.RED), pp -> {
                                act(pp, id, State.ACTIVE);
                                open(pp);
                            },
                            Weapons.line("취소", NamedTextColor.GRAY), pp -> detail(pp, id))));
            default -> { }
        }
        plugin.ui().show(p, "의뢰", List.of(Ui.text(lines)), buttons, 1, this::open);
    }

    /** 버튼을 누른 순간의 상태가 창을 띄울 때와 같을 때만 처리한다 (오래된 창 버튼 방지) */
    private void act(Player p, String id, State expected) {
        var q = defs().get(id);
        if (q == null) return;
        var active = read(p, activeKey);
        var done = read(p, doneKey);
        if (state(p, q, active, done) != expected) return;
        switch (expected) {
            case AVAILABLE -> {
                active.put(q.id(), 0);
                write(p, activeKey, active);
                p.sendMessage(plugin.config().message("quest-accept", ph("name", q.name())));
                p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1f);
            }
            case ACTIVE -> {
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
            default -> { }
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
}
