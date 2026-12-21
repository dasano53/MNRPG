package kr.jhrpg.plugin;

import net.kyori.adventure.text.Component;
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
 * - 파티장이 던전에 들어가면 파티원이 함께 들어간다 (Dungeons).
 */
public final class Parties implements Listener, TabExecutor {
    private static final long INVITE_MS = 60_000;

    public static final class Party {
        UUID leader;
        final Set<UUID> members = new LinkedHashSet<>();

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

    public Parties(JhRpgPlugin plugin) {
        this.plugin = plugin;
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
            case "거절", "deny" -> {
                if (invites.remove(p.getUniqueId()) != null) say(p, "초대를 거절했습니다.", NamedTextColor.GRAY);
            }
            case "나가기", "leave" -> {
                if (of(p) == null) say(p, "파티에 있지 않습니다.", NamedTextColor.RED);
                else leave(p);
            }
            case "추방", "kick" -> kick(p, args.length >= 2 ? args[1] : null);
            case "위임", "leader" -> {
                if (target == null) say(p, "접속 중인 파티원 이름을 적어 주세요. /파티 위임 <이름>", NamedTextColor.RED);
                else promote(p, target);
            }
            case "채팅", "chat", "c" -> chat(p, String.join(" ", Arrays.copyOfRange(args, Math.min(1, args.length), args.length)));
            default -> info(p);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) return List.of("정보", "만들기", "초대", "수락", "거절", "나가기", "추방", "위임", "채팅");
        if (args.length == 2 && List.of("초대", "추방", "위임").contains(args[0])) {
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

    private void invite(Player p, Player target) {
        var party = of(p);
        if (party == null) { // 파티가 없으면 바로 만들어 준다
            create(p);
            party = of(p);
        }
        if (!party.isLeader(p)) {
            say(p, "파티장만 초대할 수 있습니다.", NamedTextColor.RED);
            return;
        }
        if (target.equals(p) || of(target) != null) {
            say(p, target.getName() + " 님은 이미 파티에 있습니다.", NamedTextColor.RED);
            return;
        }
        if (party.members.size() >= plugin.config().party().maxSize()) {
            say(p, "파티가 가득 찼습니다. (최대 " + plugin.config().party().maxSize() + "명)", NamedTextColor.RED);
            return;
        }
        invites.put(target.getUniqueId(), new Invite(party, System.currentTimeMillis() + INVITE_MS));
        say(p, target.getName() + " 님을 초대했습니다.", NamedTextColor.GREEN);
        say(target, p.getName() + " 님이 파티에 초대했습니다. /파티 수락 또는 /파티 거절 (60초)", NamedTextColor.YELLOW);
        target.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.5f);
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
        party.members.add(p.getUniqueId());
        byPlayer.put(p.getUniqueId(), party);
        broadcast(party, p.getName() + " 님이 파티에 들어왔습니다.", NamedTextColor.GREEN);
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

    private void info(Player p) {
        var party = of(p);
        if (party == null) {
            say(p, "파티가 없습니다. /파티 만들기 또는 /파티 초대 <이름>", NamedTextColor.GRAY);
            return;
        }
        p.sendMessage(Component.text("── 파티 (" + party.members.size() + "/" + plugin.config().party().maxSize() + ") ──", NamedTextColor.AQUA));
        for (var id : party.members) {
            var m = Bukkit.getPlayer(id);
            var profile = m == null ? null : plugin.profiles().get(m);
            var line = Component.text((party.leader.equals(id) ? "★ " : "  ") + (m == null ? "(접속 끊김)" : m.getName()),
                    party.leader.equals(id) ? NamedTextColor.GOLD : NamedTextColor.WHITE);
            if (m != null && profile != null) {
                var max = m.getAttribute(Attribute.MAX_HEALTH);
                line = line.append(Component.text("  Lv." + profile.level(), NamedTextColor.YELLOW))
                        .append(Component.text(String.format("  ♥ %.0f/%.0f", m.getHealth(), max == null ? 20 : max.getValue()), NamedTextColor.RED));
            }
            p.sendMessage(line);
        }
        p.sendMessage(Component.text("초대 · 수락 · 나가기 · 추방 · 위임 · 채팅 <말>", NamedTextColor.GRAY));
    }

    private static void say(Player p, String text, NamedTextColor color) {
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
