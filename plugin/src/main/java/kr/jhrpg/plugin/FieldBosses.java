package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import kr.jhrpg.plugin.DungeonConfig.FieldBoss;
import kr.jhrpg.plugin.DungeonConfig.MobDef;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetEvent;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 필드 보스: 정해진 시각마다 대륙의 제단에 보스 하나가 나타나 누구나 함께 싸우고, 깎은 체력만큼 보상을 나눈다 (dungeons.yml 의 field-bosses).
 * 제단 밖에서는 때릴 수 없고, 제단이 20초 동안 비면 보스는 체력을 되찾는다.
 */
final class FieldBosses implements Listener, CommandExecutor {
    /** 제단의 싸움터 반지름과, 싸우는 사람으로 치는 거리 */
    private static final double RADIUS = 20, REACH = 25;
    private static final int REST_SEC = 20;
    /** 이만큼은 깎아야 보상을 받는다. 스치기만 하고 받아 가지 못하게 */
    private static final double MIN_SHARE = 0.01;

    private record Plan(FieldBoss def, long at) {}

    private final JhRpgPlugin plugin;
    private Plan plan;
    private Fight fight;

    FieldBosses(JhRpgPlugin plugin) { this.plugin = plugin; }

    private DungeonConfig.FieldBosses cfg() { return plugin.dungeonConfig().fieldBosses(); }

    void start() {
        for (var id : cfg().bosses().keySet()) place(id);
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> tick(), 20, 20);
    }

    void shutdown() { if (fight != null) fight.close(); }

    private Continent.Place place(String id) {
        var p = plugin.continent().places.get(id);
        if (p == null || !p.kind().equals("altar")) throw new IllegalStateException("dungeons.yml: field-bosses 의 제단이 continent.yml 에 없음: " + id);
        return p;
    }

    private MobDef mob(FieldBoss def) { return plugin.dungeonConfig().mobs().get(def.mob()); }

    boolean is(org.bukkit.entity.Entity e) { return fight != null && fight.boss.is(e); }

    // ── 시각 ──

    private long next(long now) {
        long period = cfg().every() * 60_000L;
        return (now / period + 1) * period;
    }

    private void tick() {
        long now = System.currentTimeMillis();
        if (fight != null) {
            fight.tick(now);
            return;
        }
        if (plan == null) {
            long at = next(now);
            if (at - now > cfg().notice() * 60_000L) return;
            var def = choose();
            if (def != null) announce(new Plan(def, at), now);
        } else if (now >= plan.at) {
            var def = plan.def;
            plan = null;
            if (!Bukkit.getOnlinePlayers().isEmpty()) fight = new Fight(def);
        }
    }

    /** 접속한 사람 하나를 골라 그 레벨에 맞는 가장 센 보스. 모두 레벨이 모자라면 null */
    private FieldBoss choose() {
        var fit = new ArrayList<FieldBoss>();
        for (var p : Bukkit.getOnlinePlayers()) {
            var profile = plugin.profiles().get(p);
            if (profile != null) cfg().bosses().values().stream().filter(b -> b.level() <= profile.level()).max(java.util.Comparator.comparingInt(FieldBoss::level)).ifPresent(fit::add);
        }
        return fit.isEmpty() ? null : fit.get(ThreadLocalRandom.current().nextInt(fit.size()));
    }

    private void announce(Plan next, long now) {
        plan = next;
        long min = Math.max(1, Math.round((next.at - now) / 60_000.0));
        shout(next.def, Component.text(min + "분 뒤 " + place(next.def.place()).name() + "에 나타납니다.", NamedTextColor.WHITE));
    }

    private void shout(FieldBoss def, Component text) {
        Bukkit.broadcast(Component.text("[필드 보스] ", NamedTextColor.RED).append(Component.text(mob(def).name(), NamedTextColor.GOLD, TextDecoration.BOLD))
                .append(Component.text(" Lv." + def.level() + "  ", NamedTextColor.GRAY)).append(text)
                .append(Component.text("  [길 안내]", NamedTextColor.YELLOW)).clickEvent(ClickEvent.runCommand("/fieldboss " + def.place())).hoverEvent(HoverEvent.showText(Component.text("누르면 제단까지 길을 안내합니다"))));
        for (var p : Bukkit.getOnlinePlayers()) p.playSound(p.getLocation(), Sound.EVENT_RAID_HORN, 1f, 0.8f);
    }

    /** 정보창 한 줄. 알린 뒤부터 끝날 때까지 */
    Component line() {
        var def = fight != null ? fight.def : plan != null ? plan.def : null;
        if (def == null) return null;
        long left = Math.max(0, (fight != null ? fight.until : plan.at) - System.currentTimeMillis()) / 1000;
        return Component.text(" ☠ " + mob(def).name() + " ", NamedTextColor.RED).append(Component.text(String.format(fight != null ? "%d:%02d 남음" : "%d:%02d 뒤", left / 60, left % 60), NamedTextColor.YELLOW));
    }

    /** 접속자 목록 한 줄. 알리기 전에는 나올 시각만 */
    Component soon() {
        var line = line();
        return line != null ? line : Component.text("다음 필드 보스 " + clock(), NamedTextColor.GRAY);
    }

    /** 다음 필드 보스가 나올 시각 */
    private String clock() { return DateTimeFormatter.ofPattern("HH:mm").format(LocalTime.ofInstant(java.time.Instant.ofEpochMilli(plan != null ? plan.at : next(System.currentTimeMillis())), ZoneId.systemDefault())); }

    // ── 창 ──

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        if (args.length > 0 && cfg().bosses().containsKey(args[0])) plugin.atlas().lead(p, args[0]);
        else open(p);
        return true;
    }

    void open(Player p) {
        var def = fight != null ? fight.def : plan != null ? plan.def : null;
        var at = clock();
        var buttons = new ArrayList<ActionButton>();
        for (var b : cfg().bosses().values()) {
            var tip = new ArrayList<Component>();
            tip.add(Weapons.line(place(b.place()).name() + "에 나타납니다", NamedTextColor.WHITE));
            tip.add(Weapons.line("보상 " + b.rewards().gold() + "G, 경험치 " + b.rewards().exp() + " 외 (기여도에 따라 0.4~2배)", NamedTextColor.GRAY));
            tip.add(Weapons.line("누르면 제단까지 길 안내", NamedTextColor.YELLOW));
            buttons.add(plugin.ui().button(Weapons.line(mob(b).name() + "  Lv." + b.level(), b == def ? NamedTextColor.RED : NamedTextColor.GOLD), tip, 200, q -> plugin.atlas().lead(q, b.place())));
        }
        plugin.ui().show(p, Board.Art.DUNGEONS, List.of(Ui.text(
                Weapons.line(fight != null ? "지금 " + mob(def).name() + "과(와) 싸우는 중입니다!" : def != null ? at + " 에 " + mob(def).name() + " 출현" : "다음 출현 " + at, NamedTextColor.GOLD),
                Weapons.line(cfg().every() + "분마다 접속한 모험가의 레벨에 맞는 하나가 나타납니다. 누구나 함께 싸울 수 있습니다.", NamedTextColor.GRAY))), buttons, 1, null);
    }

    /** 관리자: 지금 바로 부른다 */
    void call(CommandSender by, String id) {
        var def = cfg().bosses().get(id);
        if (def == null || fight != null) {
            by.sendMessage(Component.text(fight != null ? "이미 필드 보스가 나와 있습니다." : "사용법: /rpg boss <" + String.join("|", cfg().bosses().keySet()) + ">", NamedTextColor.RED));
            return;
        }
        plan = null;
        fight = new Fight(def);
    }

    // ── 싸움 ──

    private final class Fight implements Arena {
        final FieldBoss def;
        final Continent.Place place;
        final Location center;
        final long until = System.currentTimeMillis() + cfg().limit() * 60_000L;
        final Boss boss;
        private final Set<UUID> near = new HashSet<>();
        private int empty;

        Fight(FieldBoss def) {
            this.def = def;
            this.place = place(def.place());
            var world = Bukkit.getWorld(Continent.WORLD);
            this.center = new Location(world, place.x() + 0.5, place.y() + 1, place.z() + 0.5);
            chunks(world, true);
            world.strikeLightningEffect(center);
            boss = new Boss(plugin, this, spawnMob(mob(def), center), mob(def));
            shout(def, Component.text(place.name() + "에 나타났습니다! " + cfg().limit() + "분 안에 물리치세요.", NamedTextColor.WHITE));
        }

        private void chunks(World w, boolean hold) {
            int r = (int) REACH + 4;
            for (int x = place.x() - r >> 4; x <= place.x() + r >> 4; x++) for (int z = place.z() - r >> 4; z <= place.z() + r >> 4; z++) {
                if (hold) w.addPluginChunkTicket(x, z, plugin);
                else w.removePluginChunkTicket(x, z, plugin);
            }
        }

        void tick(long now) {
            if (!boss.entity.isValid() || now >= until) { // 시간이 다 됐거나 알 수 없는 까닭으로 사라졌다
                shout(def, Component.text("아무도 쓰러뜨리지 못해 떠났습니다.", NamedTextColor.GRAY));
                close();
                return;
            }
            var here = online();
            for (var p : here) if (near.add(p.getUniqueId())) boss.showBar(p);
            near.removeIf(id -> {
                var p = Bukkit.getPlayer(id);
                if (p != null && here.contains(p)) return false;
                if (p != null) boss.hideBar(p);
                return true;
            });
            empty = here.isEmpty() ? empty + 1 : 0;
            if (empty == REST_SEC) boss.rest();
            var at = boss.entity.getLocation();
            if (!boss.busy && (here.isEmpty() && at.distanceSquared(center) > 9 || Math.hypot(at.getX() - center.getX(), at.getZ() - center.getZ()) > RADIUS || Math.abs(at.getY() - center.getY()) > 3)) boss.entity.teleport(center);
        }

        /** 보스와 붙잡아 둔 땅을 놓는다 */
        void close() {
            for (var id : near) if (Bukkit.getPlayer(id) instanceof Player p) boss.hideBar(p);
            boss.remove();
            chunks(center.getWorld(), false);
            fight = null;
        }

        @Override
        public String name() { return place.name(); }

        @Override
        public boolean raid() { return true; }

        @Override
        public Location center() { return center.clone(); }

        @Override
        public double radius() { return RADIUS; }

        @Override
        public List<Player> online() {
            return center.getWorld().getPlayers().stream().filter(p -> !p.isDead() && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) && plugin.profiles().get(p) != null
                    && Math.abs(p.getY() - center.getY()) < 16 && Math.hypot(p.getX() - center.getX(), p.getZ() - center.getZ()) <= REACH).toList();
        }

        @Override
        public void notice(Component text, double seconds) { for (var p : online()) plugin.hud().notice(p, text, seconds); }

        @Override
        public LivingEntity spawnMob(MobDef mob, Location at) { return Mobs.spawn(mob, at, e -> {}); }
    }

    // ── 이벤트 ──

    /** 제단 안에서 싸우는 사람의 공격만 통한다. 사람이 아닌 것이 준 피해도 받지 않는다 */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        if (!is(e.getEntity()) || e.getCause() == EntityDamageEvent.DamageCause.KILL) return;
        var by = e.getDamageSource().getCausingEntity();
        if (by instanceof Player p && fight.online().contains(p)) return;
        e.setCancelled(true);
        if (by instanceof Player p) plugin.hud().notice(p, Component.text("제단 안으로 들어가야 싸울 수 있습니다", NamedTextColor.RED), 2);
    }

    /** 함께 때린 사람이 많을수록 튼튼해진다. 구경하는 사람은 세지 않는다 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageEvent e) { if (is(e.getEntity())) fight.boss.crowd(fight.boss.shares().size()); }

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetEvent e) {
        if (is(e.getEntity()) && e.getTarget() != null && !(e.getTarget() instanceof Player p && fight.online().contains(p))) e.setCancelled(true);
    }

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        if (!is(e.getEntity())) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        var done = fight;
        fight = null;
        var boss = done.boss;
        for (var id : done.near) if (Bukkit.getPlayer(id) instanceof Player p) boss.hideBar(p);
        boss.onDeath();
        var shares = boss.shares();
        var crowd = new java.util.LinkedHashSet<Player>(done.online());
        for (var id : shares.keySet()) if (Bukkit.getPlayer(id) instanceof Player p) crowd.add(p);
        boss.report(crowd);
        if (!shares.isEmpty()) shout(done.def, Component.text("격파! 기여도 1위 " + boss.nameOf(shares.keySet().iterator().next()) + "  (" + shares.size() + "명 참가)", NamedTextColor.WHITE));
        shares.forEach((id, share) -> {
            var p = Bukkit.getPlayer(id);
            if (p == null) return;
            if (share < MIN_SHARE) {
                p.sendMessage(Component.text("기여도가 1% 에 못 미쳐 보상을 받지 못했습니다.", NamedTextColor.GRAY));
                return;
            }
            plugin.codex().record(p, done.def.mob());
            var got = Mobs.grant(plugin, p, done.def.rewards().times(Math.clamp(share * shares.size(), 0.4, 2)));
            p.sendMessage(Component.text("[필드 보스 보상] ", NamedTextColor.GOLD).append(Component.text(String.join(", ", got), NamedTextColor.WHITE)));
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        });
        Bukkit.getGlobalRegionScheduler().runDelayed(plugin, t -> { if (fight == null || fight.place != done.place) done.chunks(done.center.getWorld(), false); }, 60L); // 쓰러지는 동작이 끝난 뒤
    }
}
