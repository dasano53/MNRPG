package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.*;

/**
 * 파티 (/파티). 서버 메모리에만 있고, 나가거나 접속을 끊으면 빠진다.
 * - 파티원끼리는 서로 피해를 주지 않는다.
 * - 몬스터 처치 보상(경험치·골드)은 가까운 파티원과 나눈다 (Combat).
 * - 파티장은 모집 글을 올릴 수 있고(/파티 모집), 조건이 맞는 사람은 허락 없이 바로 합류한다.
 * - 파티장은 떨어진 파티원을 곁으로 부를 수 있다 (PartyCall).
 * - 파티장이 던전에 들어가면 파티원에게 묻고, 준비한 사람이 함께 들어간다 (Dungeons).
 */
public final class Parties implements Listener, TabExecutor {
    private static final long INVITE_MS = 60_000;
    /** 모집 글을 모두에게 알리는 간격. 자주 고쳐 올려도 채팅이 넘치지 않게 한다 */
    private static final long CALL_MS = 60_000;
    private static final String HUNT = "사냥터", FIELD_BOSS = "필드 보스";

    /** 모집 글. dungeon 은 던전이 아니면 null */
    private record Wanted(String goal, String dungeon, int level, String note) {}

    public static final class Party {
        UUID leader;
        final Set<UUID> members = new LinkedHashSet<>();
        /** 추방된 사람은 모집 글로 다시 들어오지 못한다 (초대는 된다) */
        private final Set<UUID> kicked = new HashSet<>();
        private Wanted wanted;
        /** 마지막 부름. 부른 적이 없으면 null */
        PartyCall.Call call;

        Party(UUID leader) {
            this.leader = leader;
            members.add(leader);
        }

        public boolean isLeader(Player p) { return leader.equals(p.getUniqueId()); }

        public List<Player> online() {
            return members.stream().map(Bukkit::getPlayer).filter(Objects::nonNull).toList();
        }
    }

    private record Invite(Party party, long expires) {}

    private final JhRpgPlugin plugin;
    private final Map<UUID, Party> byPlayer = new HashMap<>();
    private final Map<UUID, Invite> invites = new HashMap<>();
    /** 모집 글을 알린 때 */
    private final Map<UUID, Long> called = new HashMap<>();
    private final PartyCall gather;

    public Parties(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.gather = new PartyCall(plugin, this);
    }

    public Party of(Player p) { return byPlayer.get(p.getUniqueId()); }

    /**
     * 처치 보상을 나눌 사람들: 처치자 + 같은 월드에서 share-range 안에 살아 있는 파티원.
     * 파티가 없으면 처치자 혼자.
     */
    public List<Player> shareGroup(Player killer, Location at) {
        var party = of(killer);
        if (party == null) return List.of(killer);
        double range = plugin.config().party().shareRange();
        var out = new ArrayList<Player>();
        out.add(killer);
        for (var m : party.online()) {
            if (m.equals(killer) || m.isDead() || !m.getWorld().equals(at.getWorld())) continue;
            if (m.getLocation().distanceSquared(at) <= range * range) out.add(m);
        }
        return out;
    }

    // ── 명령 ──

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        var sub = args.length == 0 ? "정보" : args[0];
        var target = args.length >= 2 ? Bukkit.getPlayerExact(args[1]) : null;
        switch (sub) {
            case "만들기", "create" -> create(p);
            case "초대", "invite" -> {
                if (target == null) say(p, "접속 중인 플레이어 이름을 적어 주세요. /파티 초대 <이름>", NamedTextColor.RED);
                else invite(p, target);
            }
            case "수락", "accept" -> accept(p);
            case "거절", "deny" -> deny(p);
            case "나가기", "leave" -> {
                if (of(p) == null) say(p, "파티에 있지 않습니다.", NamedTextColor.RED);
                else leave(p);
            }
            case "추방", "kick" -> kick(p, args.length >= 2 ? args[1] : null);
            case "위임", "leader" -> {
                if (target == null) say(p, "접속 중인 파티원 이름을 적어 주세요. /파티 위임 <이름>", NamedTextColor.RED);
                else promote(p, target);
            }
            case "모집", "find" -> find(p);
            case "합류", "join" -> join(p, args.length >= 2 ? args[1] : "");
            case "부르기", "call" -> gather.call(p);
            case "이동", "go" -> gather.go(p);
            case "채팅", "chat", "c" -> chat(p, String.join(" ", Arrays.copyOfRange(args, Math.min(1, args.length), args.length)));
            default -> info(p);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) return List.of("정보", "만들기", "초대", "수락", "거절", "나가기", "추방", "위임", "모집", "합류", "부르기", "이동", "채팅");
        if (args.length == 2 && List.of("초대", "추방", "위임", "합류").contains(args[0])) {
            return Bukkit.getOnlinePlayers().stream().map(Player::getName).filter(n -> n.startsWith(args[1])).toList();
        }
        return List.of();
    }

    private void create(Player p) {
        if (of(p) != null) {
            say(p, "이미 파티에 있습니다. (/파티 나가기)", NamedTextColor.RED);
            return;
        }
        byPlayer.put(p.getUniqueId(), new Party(p.getUniqueId()));
        say(p, "파티를 만들었습니다. /파티 초대 <이름> 으로 초대하세요.", NamedTextColor.GREEN);
    }

    /** 초대할 수 없는 까닭. 초대할 수 있으면 null */
    String cannotInvite(Player p, Player target) {
        var party = of(p);
        if (party != null && !party.isLeader(p)) return "파티장만 초대할 수 있습니다.";
        if (target.equals(p) || of(target) != null) return target.getName() + " 님은 이미 파티에 있습니다.";
        return party != null && full(party) ? "파티가 가득 찼습니다. (최대 " + plugin.config().party().maxSize() + "명)" : null;
    }

    void invite(Player p, Player target) {
        var why = cannotInvite(p, target);
        if (why != null) {
            say(p, why, NamedTextColor.RED);
            return;
        }
        if (of(p) == null) create(p); // 파티가 없으면 바로 만들어 준다
        var party = of(p);
        invites.put(target.getUniqueId(), new Invite(party, System.currentTimeMillis() + INVITE_MS));
        say(p, target.getName() + " 님을 초대했습니다.", NamedTextColor.GREEN);
        say(target, p.getName() + " 님이 파티에 초대했습니다. /파티 수락 또는 /파티 거절 (60초)", NamedTextColor.YELLOW);
        target.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.5f);
        plugin.ui().confirm(target, Board.Art.PARTY_INVITE, List.of(Ui.text(
                        Component.text(p.getName() + " 님이 파티에 초대했습니다.", NamedTextColor.WHITE),
                        Component.text("파티원 " + party.members.size() + "명 · 60초 안에 답해 주세요", NamedTextColor.GRAY))),
                Component.text("수락", NamedTextColor.GREEN), this::accept,
                Component.text("거절", NamedTextColor.RED), this::deny);
    }

    private void deny(Player p) {
        if (invites.remove(p.getUniqueId()) != null) say(p, "초대를 거절했습니다.", NamedTextColor.GRAY);
    }

    private void accept(Player p) {
        var inv = invites.remove(p.getUniqueId());
        if (inv == null || inv.expires() < System.currentTimeMillis() || inv.party().members.isEmpty()) {
            say(p, "받은 초대가 없습니다.", NamedTextColor.RED);
            return;
        }
        if (of(p) != null) {
            say(p, "이미 파티에 있습니다. (/파티 나가기)", NamedTextColor.RED);
            return;
        }
        var party = inv.party();
        if (party.members.size() >= plugin.config().party().maxSize()) {
            say(p, "파티가 가득 찼습니다.", NamedTextColor.RED);
            return;
        }
        add(party, p);
    }

    private void add(Party party, Player p) {
        party.members.add(p.getUniqueId());
        byPlayer.put(p.getUniqueId(), party);
        invites.remove(p.getUniqueId());
        broadcast(party, p.getName() + " 님이 파티에 들어왔습니다.", NamedTextColor.GREEN);
        if (party.wanted != null && full(party)) {
            party.wanted = null;
            broadcast(party, "파티가 가득 차서 모집을 마쳤습니다.", NamedTextColor.YELLOW);
        }
    }

    private boolean full(Party party) { return party.members.size() >= plugin.config().party().maxSize(); }

    // ── 모집 ──

    private List<Party> wanting() { return byPlayer.values().stream().distinct().filter(x -> x.wanted != null).toList(); }

    /** 이 글로 들어갈 수 없는 까닭. 들어갈 수 있으면 null */
    private String refused(Player p, Party party) {
        var w = party.wanted;
        var profile = plugin.profiles().get(p);
        if (w == null || profile == null) return "모집이 끝났습니다";
        if (party.kicked.contains(p.getUniqueId())) return "추방된 파티입니다";
        if (profile.level() < w.level) return "Lv." + w.level + " 부터";
        var def = w.dungeon == null ? null : plugin.dungeonConfig().dungeons().get(w.dungeon);
        return def == null ? null : plugin.dungeons().barred(p, def, 0);
    }

    private static Component title(Wanted w) {
        return Component.text(w.goal, NamedTextColor.GOLD).append(Component.text(w.level > 1 ? "  Lv." + w.level + " 이상" : "", NamedTextColor.YELLOW));
    }

    /** /파티 모집: 올라온 글과 글 올리기 */
    private void find(Player p) {
        var mine = of(p);
        var lines = new ArrayList<Component>();
        var buttons = new ArrayList<ActionButton>();
        for (var party : wanting()) {
            var leader = Bukkit.getPlayer(party.leader);
            if (leader == null) continue;
            var w = party.wanted;
            var why = party == mine ? "내 파티" : refused(p, party);
            lines.add(title(w).append(Component.text("  " + leader.getName() + "  " + party.members.size() + "/" + plugin.config().party().maxSize(), NamedTextColor.AQUA))
                    .append(Component.text(why == null ? "" : "  (" + why + ")", NamedTextColor.GRAY)));
            if (!w.note.isEmpty()) lines.add(Component.text("\"" + w.note + "\"", NamedTextColor.WHITE));
            var name = leader.getName();
            if (mine == null && why == null) buttons.add(plugin.ui().button(Component.text("합류: " + name, NamedTextColor.GREEN), List.of(), 150, pl -> join(pl, name)));
        }
        if (lines.isEmpty()) {
            lines.add(Component.text("올라온 모집 글이 없습니다.", NamedTextColor.GRAY));
            lines.add(Component.text("글을 올리면 조건이 맞는 사람들에게 알리고, 누구나 바로 합류할 수 있습니다.", NamedTextColor.GRAY));
        }
        if (mine == null || mine.isLeader(p)) {
            if (mine == null || !full(mine)) buttons.add(plugin.ui().button(mine != null && mine.wanted != null ? "글 고치기" : "모집 글 올리기", NamedTextColor.YELLOW, 150, this::goals));
            if (mine != null && mine.wanted != null) buttons.add(plugin.ui().button("글 내리기", NamedTextColor.RED, 150, pl -> {
                var party = of(pl);
                if (party != null && party.isLeader(pl)) party.wanted = null;
                find(pl);
            }));
        }
        plugin.ui().show(p, Board.Art.PARTY_FIND, List.of(Ui.text(lines)), buttons, 2, this::info);
    }

    /** 무엇을 하러 갈지 고르기. 던전은 자기가 들어갈 수 있는 것만 */
    private void goals(Player p) {
        var buttons = new ArrayList<ActionButton>();
        for (var d : plugin.dungeonConfig().dungeons().values()) {
            if (plugin.dungeons().barred(p, d, 0) == null) buttons.add(plugin.ui().button(d.name(), NamedTextColor.GOLD, 150, pl -> form(pl, d.name(), d.id(), d.minLevel())));
        }
        for (var g : List.of(HUNT, FIELD_BOSS)) buttons.add(plugin.ui().button(g, NamedTextColor.GREEN, 150, pl -> form(pl, g, null, 1)));
        plugin.ui().show(p, Board.Art.PARTY_FIND, List.of(Ui.text(Component.text("어디에 함께 갈 사람을 찾을까요?", NamedTextColor.WHITE))), buttons, 2, this::find);
    }

    private void form(Player p, String goal, String dungeon, int level) {
        var inputs = List.<DialogInput>of(DialogInput.text("level", Component.text("받을 레벨 (이상)")).initial(String.valueOf(level)).maxLength(3).build(),
                DialogInput.text("note", Component.text("한마디 (비워도 됩니다)")).maxLength(Gifts.NOTE).build());
        var post = plugin.ui().button(Component.text("올리기", NamedTextColor.GREEN), List.of(), 150, (pl, view) -> {
            var typed = view.getText("level");
            int min = typed != null && typed.trim().matches("\\d{1,3}") ? Integer.parseInt(typed.trim()) : level;
            post(pl, new Wanted(goal, dungeon, Math.max(level, min), Gifts.clean(view.getText("note"))));
        });
        plugin.ui().show(p, Board.Art.PARTY_FIND, null, List.of(Ui.text(Component.text(goal, NamedTextColor.GOLD),
                Component.text("조건이 맞는 사람은 묻지 않고 바로 들어옵니다.", NamedTextColor.GRAY))), inputs, List.of(post), 1, this::goals);
    }

    /** 글을 올리고, 들어올 수 있는 사람에게만 알린다. 파티가 없으면 만든다 */
    private void post(Player p, Wanted w) {
        if (of(p) == null) create(p);
        var party = of(p);
        if (!party.isLeader(p)) {
            say(p, "파티장만 모집할 수 있습니다.", NamedTextColor.RED);
            return;
        }
        if (full(party)) {
            say(p, "파티가 가득 찼습니다.", NamedTextColor.RED);
            return;
        }
        party.wanted = w;
        say(p, "모집 글을 올렸습니다. 가득 차거나 글을 내리면 끝납니다. (/파티 모집)", NamedTextColor.GREEN);
        long now = System.currentTimeMillis();
        if (now - called.getOrDefault(p.getUniqueId(), 0L) < CALL_MS) return;
        called.put(p.getUniqueId(), now);
        var text = Component.text("[파티 모집] ", NamedTextColor.AQUA).append(Component.text(p.getName() + " 님이 함께할 사람을 찾습니다: ", NamedTextColor.WHITE)).append(title(w))
                .append(Component.text(w.note.isEmpty() ? "" : "  \"" + w.note + "\"", NamedTextColor.WHITE))
                .append(Component.text("  [합류하기]", NamedTextColor.GREEN).clickEvent(ClickEvent.runCommand("/파티 합류 " + p.getName())));
        for (var x : Bukkit.getOnlinePlayers()) if (of(x) == null && refused(x, party) == null) x.sendMessage(text);
    }

    private void join(Player p, String name) {
        var leader = Bukkit.getPlayerExact(name);
        var party = leader == null ? null : of(leader);
        var why = of(p) != null ? "이미 파티에 있습니다. (/파티 나가기)" : party == null ? "모집이 끝났습니다" : full(party) ? "파티가 가득 찼습니다." : refused(p, party);
        if (why != null) {
            say(p, "들어갈 수 없습니다: " + why, NamedTextColor.RED);
            return;
        }
        add(party, p);
        for (var m : party.online()) if (!m.equals(p)) m.playSound(m.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.5f);
        info(p);
    }

    /** 파티에서 뺀다. 파티장이 나가면 다음 사람이 파티장이 된다. */
    public void leave(Player p) {
        var party = byPlayer.remove(p.getUniqueId());
        if (party == null) return;
        party.members.remove(p.getUniqueId());
        say(p, "파티에서 나왔습니다.", NamedTextColor.GRAY);
        if (party.members.isEmpty()) return;
        broadcast(party, p.getName() + " 님이 파티를 떠났습니다.", NamedTextColor.GRAY);
        if (party.leader.equals(p.getUniqueId())) {
            party.leader = party.members.iterator().next();
            var next = Bukkit.getPlayer(party.leader);
            broadcast(party, (next == null ? "?" : next.getName()) + " 님이 새 파티장입니다.", NamedTextColor.YELLOW);
        }
    }

    private void kick(Player p, String name) {
        var party = of(p);
        if (party == null || !party.isLeader(p)) {
            say(p, "파티장만 추방할 수 있습니다.", NamedTextColor.RED);
            return;
        }
        var target = name == null ? null : party.online().stream().filter(m -> m.getName().equalsIgnoreCase(name)).findFirst().orElse(null);
        if (target == null || target.equals(p)) {
            say(p, "추방할 파티원 이름을 적어 주세요. /파티 추방 <이름>", NamedTextColor.RED);
            return;
        }
        party.kicked.add(target.getUniqueId());
        leave(target);
    }

    private void promote(Player p, Player target) {
        var party = of(p);
        if (party == null || !party.isLeader(p)) {
            say(p, "파티장만 위임할 수 있습니다.", NamedTextColor.RED);
            return;
        }
        if (of(target) != party || target.equals(p)) {
            say(p, target.getName() + " 님은 파티원이 아닙니다.", NamedTextColor.RED);
            return;
        }
        party.leader = target.getUniqueId();
        broadcast(party, target.getName() + " 님이 새 파티장입니다.", NamedTextColor.YELLOW);
    }

    private void chat(Player p, String text) {
        var party = of(p);
        if (party == null) {
            say(p, "파티에 있지 않습니다.", NamedTextColor.RED);
            return;
        }
        if (text.isBlank()) return;
        var line = Component.text("[파티] ", NamedTextColor.AQUA)
                .append(Component.text(p.getName() + ": ", NamedTextColor.WHITE))
                .append(Component.text(text, NamedTextColor.AQUA));
        for (var m : party.online()) m.sendMessage(line);
    }

    /** /파티: 파티 창. 파티원 상태와, 할 수 있는 일(만들기·초대·추방·위임·나가기)을 버튼으로 */
    private void info(Player p) {
        var party = of(p);
        var buttons = new ArrayList<ActionButton>();
        var lines = new ArrayList<Component>();
        if (party == null) {
            lines.add(Component.text("파티가 없습니다.", NamedTextColor.GRAY));
            lines.add(Component.text("파티를 만들거나 다른 사람을 초대하면 던전에 함께 들어가고 처치 보상을 나눕니다.", NamedTextColor.GRAY));
            lines.add(Component.text("웅크린 채 다른 사람을 우클릭하면 장비를 보고 바로 초대할 수 있습니다.", NamedTextColor.GRAY));
            buttons.add(plugin.ui().button("파티 만들기", NamedTextColor.GREEN, 150, pl -> { create(pl); info(pl); }));
            buttons.add(plugin.ui().button("초대하기", NamedTextColor.YELLOW, 150, this::inviteForm));
            buttons.add(findButton());
            plugin.ui().show(p, Board.Art.PARTY, List.of(Ui.text(lines)), buttons, 2, null);
            return;
        }
        boolean leader = party.isLeader(p);
        lines.add(Component.text("파티원 " + party.members.size() + " / " + plugin.config().party().maxSize(), NamedTextColor.AQUA));
        for (var id : party.members) {
            var m = Bukkit.getPlayer(id);
            var profile = m == null ? null : plugin.profiles().get(m);
            var line = Component.text((party.leader.equals(id) ? "★ " : "   ") + (m == null ? "(접속 끊김)" : m.getName()),
                    party.leader.equals(id) ? NamedTextColor.GOLD : NamedTextColor.WHITE);
            if (m != null && profile != null) {
                var max = m.getAttribute(Attribute.MAX_HEALTH);
                line = line.append(Component.text("  Lv." + profile.level(), NamedTextColor.YELLOW))
                        .append(Component.text(String.format("  ♥ %.0f/%.0f", m.getHealth(), max == null ? 20 : max.getValue()), NamedTextColor.RED));
            }
            lines.add(line);
            if (leader && m != null && !m.equals(p)) {
                var name = m.getName();
                buttons.add(plugin.ui().button(Component.text("위임: " + name, NamedTextColor.GOLD), List.of(), 150, pl -> {
                    var t = Bukkit.getPlayerExact(name);
                    if (t != null) promote(pl, t);
                    info(pl);
                }));
                buttons.add(plugin.ui().button(Component.text("추방: " + name, NamedTextColor.RED), List.of(), 150, pl -> {
                    kick(pl, name);
                    info(pl);
                }));
            }
        }
        lines.add(Component.text("파티 채팅: /파티 채팅 <말>", NamedTextColor.GRAY));
        if (leader) buttons.add(plugin.ui().button("초대하기", NamedTextColor.YELLOW, 150, this::inviteForm));
        buttons.add(findButton());
        if (leader && party.members.size() > 1) buttons.add(plugin.ui().button("파티원 부르기", NamedTextColor.GREEN, 150, gather::call));
        if (!leader && PartyCall.live(party)) buttons.add(plugin.ui().button("파티장에게 이동", NamedTextColor.GREEN, 150, gather::go));
        buttons.add(plugin.ui().button("파티 나가기", NamedTextColor.RED, 150, pl ->
                plugin.ui().confirm(pl, Board.Art.PARTY_LEAVE, List.of(Ui.text(Component.text("파티에서 나갈까요?", NamedTextColor.WHITE))),
                        Component.text("나가기", NamedTextColor.RED), pp -> { if (of(pp) != null) leave(pp); },
                        Component.text("취소", NamedTextColor.GRAY), this::info)));
        plugin.ui().show(p, Board.Art.PARTY, List.of(Ui.text(lines)), buttons, 2, null);
    }

    private ActionButton findButton() {
        int n = wanting().size();
        return plugin.ui().button("파티 모집" + (n > 0 ? " (" + n + ")" : ""), NamedTextColor.AQUA, 150, this::find);
    }

    /** 이름을 적어 초대하는 창 */
    private void inviteForm(Player p) {
        var input = DialogInput.text("name", Component.text("초대할 플레이어 이름")).maxLength(16).build();
        var send = plugin.ui().button(Component.text("초대 보내기", NamedTextColor.GREEN), List.of(), 150, (pl, view) -> {
            var name = view.getText("name");
            var target = name == null ? null : Bukkit.getPlayerExact(name.trim());
            if (target == null) say(pl, "접속 중인 플레이어를 찾을 수 없습니다: " + name, NamedTextColor.RED);
            else invite(pl, target);
            info(pl);
        });
        plugin.ui().show(p, Board.Art.PARTY_INVITE, null, List.of(Ui.text(Component.text("접속 중인 플레이어 이름을 적어 주세요.", NamedTextColor.GRAY))),
                List.of(input), List.of(send), 1, this::info);
    }

    static void say(Player p, String text, NamedTextColor color) {
        p.sendMessage(Component.text("[파티] ", NamedTextColor.AQUA).append(Component.text(text, color)));
    }

    private static void broadcast(Party party, String text, NamedTextColor color) {
        for (var m : party.online()) say(m, text, color);
    }

    // ── 이벤트 ──

    /** 파티원끼리 피해 없음 (평타·화살 등) */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFriendlyFire(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Player attacker = e.getDamager() instanceof Player p ? p
                : e.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Player p ? p : null;
        if (attacker == null || attacker.equals(victim)) return;
        var party = of(attacker);
        if (party != null && party == of(victim)) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        invites.remove(e.getPlayer().getUniqueId());
        leave(e.getPlayer());
    }
}
