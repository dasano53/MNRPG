package kr.jhrpg.plugin;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import kr.jhrpg.plugin.DungeonConfig.DungeonDef;
import kr.jhrpg.plugin.DungeonConfig.MobDef;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

import static kr.jhrpg.plugin.RpgConfig.ph;

/**
 * 던전 진행: 입장 → 탐험(기믹 1) → 잡몹 → 시련의 길(기믹 2) → 보스 → 보상 상자 → 귀환. 길은 DungeonSite, 기믹은 DungeonTrials.
 * 던전마다 동시에 한 판(Run)만 돌고, 그 판은 시작한 사람(파티)만 쓴다.
 * 파티장이 시작하면 파티원에게 먼저 묻고(Call), 준비한 사람만 함께 들어간다. 나머지는 나중에 진행 중인 판에 합류할 수 있다.
 * 토벌(raid)은 파티와 상관없이 누구나 진행 중인 판에 합류하고, 사람이 많을수록 보스가 튼튼해진다.
 * 심연: 정해진 레벨부터 같은 던전을 단계(tier)마다 더 어렵게 연다. 기믹 없이 싸움터에서 시작하고, 앞 단계를 깬 사람만 다음 단계에 들어간다.
 * 심연 기록은 플레이어 데이터 jhrpg:abyss = "던전:깬 단계;…".
 * 보스전에서는 목숨이 셋이다. 다 쓴 사람은 남은 사람의 싸움을 지켜보고, 모두 다 쓰면 끝난다.
 * 틈: 보스를 잡으면 가끔 열린다. 손을 대면 다른 던전 보스의 그림자와 목숨 하나로 싸우고, 져도 던전 보상은 그대로다.
 * 보스 앞까지 가 본 사람은 쓰러져도 잠시 동안 보스 문 앞에서 다시 시작한다.
 * 던전 월드는 처음 켤 때 설계도대로 한 번에 만들어진다. 설계를 바꾸면 월드 폴더를 옮겨야 새로 지어진다.
 */
public final class Dungeons implements Listener, TabExecutor {
    static final String WORLD = "jh_depths";
    static final int FLOOR_Y = 64;
    /** 보상 상자를 열 수 있는 시간과, 연 뒤 저절로 돌아가기까지(초) */
    private static final int CHEST_SEC = 60, RETURN_SEC = 30;
    /** 토벌 보스의 체력이 이 비율 아래면 처음 온 사람은 합류할 수 없다 (막판에 보상만 받는 것을 막는다) */
    private static final double LATE = 0.3;
    /** 보스 문 앞에서 다시 시작할 수 있는 시간, 먼저 닿은 사람이 나머지를 기다리는 시간(초) */
    static final int PASS_MIN = 20, GATHER_SEC = 8;
    /** 숨은 상자가 다시 채워지는 시간(분). 들락거리며 상자만 여는 것을 막는다 */
    private static final int CHEST_MIN = 30;
    /** 한 판의 보스전에서 쓰러질 수 있는 횟수 */
    static final int LIVES = 3;
    /** 다시 일어난 뒤 다치지 않는 시간(틱) */
    private static final int SAFE = 60;
    /** 파티원에게 준비됐는지 묻고 기다리는 시간(초) */
    private static final int CALL_SEC = 20;
    /** 보스가 쓰러지고 틈이 열리기까지(틱, 보스의 마지막 말이 끝난 뒤), 그림자의 색 */
    private static final int RIFT_AT = 130, SHADOW = 0x9a78d8;

    /** 파티장이 던전을 누른 뒤 파티원의 답을 기다리는 중 */
    private static final class Call {
        final UUID leader;
        final Parties.Party party;
        final String id;
        final int tier;
        final Set<UUID> waiting = new HashSet<>(), ready = new LinkedHashSet<>();
        int left = CALL_SEC;
        ScheduledTask timer;

        Call(UUID leader, Parties.Party party, String id, int tier) {
            this.leader = leader;
            this.party = party;
            this.id = id;
            this.tier = tier;
        }
    }

    private final JhRpgPlugin plugin;
    private final NamespacedKey runKey, mobKey, abyssKey;
    private final Map<String, Run> runs = new HashMap<>();
    private final Map<UUID, Run> byPlayer = new HashMap<>();
    private final Defeat defeat;
    private final Map<Parties.Party, Call> calls = new HashMap<>();

    private final Map<String, DungeonSite> sites = new java.util.concurrent.ConcurrentHashMap<>();
    /** 사람 → 던전 id → 보스 문 앞에서 시작할 수 있는 마감 시각 */
    private final Map<UUID, Map<String, Long>> passes = new HashMap<>();
    /** "던전:상자 번호:사람" → 다시 열 수 있는 시각 */
    private final Map<String, Long> looted = new HashMap<>();

    /** SHADOW: 틈에서 나온 그림자와 싸우는 중 (그 뒤 다시 CLEAR), COUNTDOWN: 보스 문 앞 대기, EXPLORE·WAVE·TRIAL: 보스 앞까지의 길 */
    enum Phase { EXPLORE, WAVE, TRIAL, COUNTDOWN, BOSS, CLEAR, SHADOW }

    final class Run implements Arena {
        final DungeonDef def;
        /** 심연 단계. 보통 던전은 0 */
        final int tier;
        final Parties.Party party; // 혼자면 null
        final Set<UUID> players = new LinkedHashSet<>();
        final Map<UUID, Location> returns = new HashMap<>();
        final Set<UUID> mobs = new HashSet<>();
        final DungeonSite site;
        Phase phase = Phase.EXPLORE;
        DungeonTrials.Trial trial;
        boolean closed;
        int wave = -1;
        /** 보스가 나오기까지 남은 초. -1 이면 아직 아무도 보스방에 들어가지 않았다 */
        int countdown = -1;
        Boss boss;
        RewardChest chest;
        Rift rift;
        /** 아직 보상을 받지 않은 사람. 상자는 한 번만 열리고 그때 모두 받는다 */
        final Set<UUID> unclaimed = new HashSet<>();
        /** 판을 저절로 닫는 예약 */
        ScheduledTask closing;
        /** 이 판에 한 번이라도 들어온 사람. 쓰러져 나가도 다시 합류할 수 있다 */
        final Set<UUID> known = new HashSet<>();
        /** 보스전에서 쓰러진 횟수. 나갔다 와도 남는다 */
        private final Map<UUID, Integer> falls = new HashMap<>();
        /** 보스전에서 쓰러진 까닭 */
        private final Map<UUID, List<Defeat.Cause>> causes = new HashMap<>();
        private final Tale tale;
        final List<ScheduledTask> tasks = new ArrayList<>();

        Run(DungeonDef def, int tier, Parties.Party party) {
            this.def = def;
            this.tier = tier;
            this.party = party;
            this.site = site(def);
            this.tale = def.tale().isEmpty() ? null : new Tale(def.tale());
        }

        /** 다시 시작하는 자리: 0 입구, 1 싸움터 앞, 2 시련 앞, 3 보스 문 앞 */
        int stage() { return phase == Phase.EXPLORE ? 0 : phase == Phase.WAVE ? 1 : phase == Phase.TRIAL ? 2 : 3; }

        int lives(Player p) { return LIVES - falls.getOrDefault(p.getUniqueId(), 0); }

        /** 아직 싸울 수 있는 사람이 있다 */
        boolean standing() { return online().stream().anyMatch(p -> lives(p) > 0); }

        /** 쓰러지면 목숨이 줄어드는 싸움을 하는 중 */
        boolean fighting() { return phase == Phase.BOSS || phase == Phase.SHADOW; }

        /** 보스 문 앞에서 다시 시작할 자격은 같은 던전의 같은 단계에만 통한다 */
        String passKey() { return def.id() + ":" + tier; }

        @Override
        public String name() { return def.name(); }

        @Override
        public boolean raid() { return def.raid(); }

        @Override
        public Location center() { return arenaCenter(def).add(0.5, 1, 0.5); }

        @Override
        public double radius() { return def.arenaRadius(); }

        @Override
        public Tale tale() { return phase == Phase.SHADOW ? null : tale; }

        @Override
        public LivingEntity spawnMob(MobDef mob, Location at) { // 그림자는 이 던전의 부하를 부른다
            return Dungeons.this.spawnMob(this, phase == Phase.SHADOW ? cfg().mobs().get(def.waves().getFirst().getFirst().mob()) : mob, at);
        }

        @Override
        public List<Player> online() {
            return players.stream().map(Bukkit::getPlayer).filter(Objects::nonNull).toList();
        }

        @Override
        public void notice(Component text, double seconds) {
            for (var p : online()) plugin.hud().notice(p, text, seconds);
        }
    }

    public Dungeons(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.runKey = new NamespacedKey(plugin, "dungeon_run");
        this.mobKey = new NamespacedKey(plugin, "dungeon_mob");
        this.abyssKey = new NamespacedKey(plugin, "abyss");
        this.defeat = new Defeat(plugin);
    }

    private DungeonConfig cfg() {
        return plugin.dungeonConfig();
    }

    // ── 명령 ──

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("플레이어만 쓸 수 있습니다.");
            return true;
        }
        var msg = plugin.config();
        var sub = args.length == 0 ? "" : args[0];
        switch (sub) {
            case "입장", "enter" -> {
                if (args.length < 2) {
                    p.sendMessage(Component.text("사용법: /던전 입장 <id>", NamedTextColor.RED));
                    return true;
                }
                enter(p, args[1], args.length > 2 && args[2].matches("\\d{1,3}") ? Integer.parseInt(args[2]) : 0);
            }
            case "퇴장", "leave" -> {
                if (!byPlayer.containsKey(p.getUniqueId())) p.sendMessage(msg.message("dungeon-not-in"));
                else leave(p, true);
            }
            case "다시", "again" -> {
                if (args.length > 1) defeat.again(p, args[1], args.length > 2 && args[2].matches("\\d{1,3}") ? Integer.parseInt(args[2]) : 0);
            }
            case "준비", "ready" -> answer(p, true);
            case "안감", "skip" -> answer(p, false);
            default -> {
                p.sendMessage(msg.message("dungeon-list-header"));
                for (var d : cfg().dungeons().values()) {
                    if (plugin.story().gateOpen(p, d.id())) p.sendMessage(msg.message("dungeon-list-entry", ph("name", d.name()), ph("level", d.minLevel()), ph("id", d.id())));
                }
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) return List.of("입장", "퇴장", "준비", "안감");
        if (args.length == 2 && args[0].equals("입장")) return List.copyOf(cfg().dungeons().keySet());
        return List.of();
    }

    // ── 입장/퇴장 ──

    /** 깬 심연 단계: 던전 id → 단계 */
    private Map<String, Integer> depths(Player p) {
        var out = new LinkedHashMap<String, Integer>();
        for (var part : p.getPersistentDataContainer().getOrDefault(abyssKey, PersistentDataType.STRING, "").split(";")) {
            var kv = part.split(":");
            if (kv.length == 2) out.put(kv[0], Integer.parseInt(kv[1]));
        }
        return out;
    }

    int depth(Player p, String id) { return depths(p).getOrDefault(id, 0); }

    /** 모든 던전에서 깬 단계의 합. 순위에 쓴다 */
    int depth(Player p) { return depths(p).values().stream().mapToInt(Integer::intValue).sum(); }

    /** 이 사람이 못 들어가는 까닭. 들어갈 수 있으면 null */
    String barred(Player p, DungeonDef def, int tier) {
        return !plugin.story().gateOpen(p, def.id()) ? "아직 입구를 찾지 못함" : !levelOk(p, def) ? "Lv." + def.minLevel() + " 미만"
                : tier > depth(p, def.id()) + 1 ? "심연 " + (tier - 1) + "단계를 깨지 않음" : null;
    }

    /** tier: 심연 단계. 보통 던전은 0 */
    public void enter(Player p, String id, int tier) { enter(p, id, tier, false); }

    /** called: 파티원에게 이미 물었다 */
    private void enter(Player p, String id, int tier, boolean called) {
        var msg = plugin.config();
        var def = cfg().dungeons().get(id);
        if (def != null && tier > 0) def = tier > cfg().abyss().tiers().size() ? null : cfg().abyss().dungeon(def, tier);
        if (def == null) {
            p.sendMessage(msg.message("dungeon-unknown", ph("id", id)));
            return;
        }
        if (byPlayer.containsKey(p.getUniqueId())) {
            p.sendMessage(msg.message("dungeon-already"));
            return;
        }
        if (!plugin.story().gateOpen(p, id)) {
            p.sendMessage(Component.text("아직 이 던전의 입구를 찾지 못했습니다. (/이야기)", NamedTextColor.RED));
            return;
        }
        if (!levelOk(p, def)) {
            p.sendMessage(msg.message("dungeon-level", ph("name", def.name()), ph("level", def.minLevel())));
            return;
        }
        var party = plugin.parties().of(p);
        var run = runs.get(id);
        if (run != null && run.tier != tier && (def.raid() || run.party != null && run.party == party)) { // 파티나 토벌은 이미 열린 단계에 합류한다
            def = run.def;
            tier = run.tier;
        }
        var why = barred(p, def, tier);
        if (why != null) {
            p.sendMessage(Component.text(def.name() + "에 들어갈 수 없습니다: " + why, NamedTextColor.RED));
            return;
        }
        if (run != null) { // 진행 중인 판: 같은 파티만 합류
            if (run.phase == Phase.CLEAR || run.phase == Phase.SHADOW) p.sendMessage(msg.message("dungeon-busy"));
            else if (run.lives(p) <= 0) p.sendMessage(Component.text("목숨을 모두 써서 이 판이 끝날 때까지 다시 들어갈 수 없습니다.", NamedTextColor.RED));
            else if (!def.raid() && (run.party == null || run.party != party)) p.sendMessage(msg.message("dungeon-occupied"));
            else if (def.raid() && run.boss != null && run.boss.hpRatio() < LATE && !run.known.contains(p.getUniqueId()))
                p.sendMessage(msg.message("raid-late"));
            else join(run, p);
            return;
        }
        boolean leader = party != null && party.isLeader(p);
        if (party != null && !leader && !def.raid()) {
            p.sendMessage(msg.message("dungeon-party-leader"));
            return;
        }
        if (leader && !called && call(p, party, def, tier)) return;
        run = new Run(def, tier, party);
        runs.put(id, run);
        long until = passes.getOrDefault(p.getUniqueId(), Map.of()).getOrDefault(run.passKey(), 0L);
        open(run, until > System.currentTimeMillis());
        join(run, p);
        if (def.raid()) {
            var call = msg.message("raid-open", ph("player", p.getName()), ph("name", def.name()))
                    .clickEvent(ClickEvent.runCommand("/던전 입장 " + def.id() + (tier > 0 ? " " + tier : "")));
            for (var x : Bukkit.getOnlinePlayers()) if (!byPlayer.containsKey(x.getUniqueId()) && barred(x, def, tier) == null) x.sendMessage(call);
        }
    }

    /** 함께 갈 수 있는 파티원에게 준비됐는지 묻는다. 물을 사람이 없으면 false (바로 들어간다) */
    private boolean call(Player p, Parties.Party party, DungeonDef def, int tier) {
        if (calls.containsKey(party)) {
            p.sendMessage(Component.text("[파티] 이미 파티원의 답을 기다리고 있습니다.", NamedTextColor.YELLOW));
            return true;
        }
        var call = new Call(p.getUniqueId(), party, def.id(), tier);
        for (var m : party.online()) {
            if (m.equals(p)) continue;
            String reason = byPlayer.containsKey(m.getUniqueId()) ? "다른 던전에 있음" : m.isDead() ? "쓰러져 있음" : barred(m, def, tier);
            if (reason == null) call.waiting.add(m.getUniqueId());
            else tell(party, plugin.config().message("dungeon-party-skip", ph("name", m.getName()), ph("reason", reason)));
        }
        if (call.waiting.isEmpty()) return false;
        calls.put(party, call);
        p.sendMessage(Component.text("[파티] 파티원에게 준비됐는지 물었습니다. (" + CALL_SEC + "초)", NamedTextColor.YELLOW));
        var yes = Component.text("[준비]", NamedTextColor.GREEN).clickEvent(ClickEvent.runCommand("/던전 준비"));
        var no = Component.text("[이번엔 안 감]", NamedTextColor.RED).clickEvent(ClickEvent.runCommand("/던전 안감"));
        for (var id : call.waiting) {
            var m = Bukkit.getPlayer(id);
            m.sendMessage(Component.text("[파티] " + p.getName() + " 님이 " + def.name() + "에 함께 가자고 합니다. ", NamedTextColor.YELLOW)
                    .append(yes).append(Component.space()).append(no));
            m.playSound(m.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.5f);
            plugin.ui().confirm(m, Board.Art.DUNGEONS, List.of(Ui.text(
                            Component.text(def.name(), NamedTextColor.GOLD),
                            Component.text(p.getName() + " 님이 함께 가자고 합니다.", NamedTextColor.WHITE),
                            Component.text(CALL_SEC + "초 안에 답해 주세요. 나중에 합류할 수도 있습니다.", NamedTextColor.GRAY))),
                    Component.text("준비", NamedTextColor.GREEN), pl -> answer(pl, true),
                    Component.text("이번엔 안 감", NamedTextColor.RED), pl -> answer(pl, false));
        }
        call.timer = Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> {
            call.waiting.removeIf(id -> Bukkit.getPlayer(id) == null || !party.members.contains(id) || byPlayer.containsKey(id));
            if (--call.left <= 0 || call.waiting.isEmpty()) depart(call);
        }, 20L, 20L);
        return true;
    }

    private void answer(Player p, boolean yes) {
        var party = plugin.parties().of(p);
        var call = calls.get(party);
        if (call == null || !call.waiting.remove(p.getUniqueId())) {
            var run = !yes || party == null ? null : runs.values().stream().filter(r -> r.party == party).findFirst().orElse(null);
            if (run != null) enter(p, run.def.id(), run.tier); // 늦게 눌렀지만 파티는 이미 들어갔다
            else p.sendMessage(Component.text("[파티] 지금은 답할 던전이 없습니다.", NamedTextColor.GRAY));
            return;
        }
        if (yes) call.ready.add(p.getUniqueId());
        tell(party, Component.text("[파티] " + p.getName() + (yes ? " 님이 준비했습니다." : " 님은 이번에 가지 않습니다.")
                + (call.waiting.isEmpty() ? "" : " (남은 답 " + call.waiting.size() + ")"), yes ? NamedTextColor.GREEN : NamedTextColor.GRAY));
        if (call.waiting.isEmpty()) depart(call);
    }

    /** 답을 다 받았거나 시간이 다 됐다: 파티장이 판을 열고 준비한 사람이 따라 들어간다 */
    private void depart(Call call) {
        call.timer.cancel();
        calls.remove(call.party);
        var p = Bukkit.getPlayer(call.leader);
        if (p != null && !p.isDead() && call.party.isLeader(p) && call.party.members.contains(call.leader)) enter(p, call.id, call.tier, true);
        var run = byPlayer.get(call.leader);
        if (run == null || !run.def.id().equals(call.id)) {
            tell(call.party, Component.text("[파티] 파티장이 들어가지 못해 출발하지 않았습니다.", NamedTextColor.RED));
            return;
        }
        for (var id : call.ready) {
            var m = Bukkit.getPlayer(id);
            if (m != null && !m.isDead() && call.party.members.contains(id)) enter(m, call.id, run.tier, true);
        }
    }

    private static void tell(Parties.Party party, Component text) {
        for (var m : party.online()) m.sendMessage(text);
    }

    private boolean levelOk(Player p, DungeonDef def) {
        var profile = plugin.profiles().get(p);
        return profile != null && profile.level() >= def.minLevel();
    }

    private void join(Run run, Player p) {
        var def = run.def;
        var msg = plugin.config();
        run.players.add(p.getUniqueId());
        boolean first = run.known.add(p.getUniqueId());
        run.returns.put(p.getUniqueId(), p.getWorld().getName().equals(WORLD) ? mainSpawn() : p.getLocation()); // 나가는 이동이 끝나기 전에 다시 들어올 수 있다
        byPlayer.put(p.getUniqueId(), run);
        p.teleportAsync(run.phase == Phase.BOSS || run.phase == Phase.CLEAR ? playerSpawn(def) : checkpoint(run)).thenAccept(ok -> {
            if (ok && first && def.voice() != null && run.boss == null && byPlayer.get(p.getUniqueId()) == run) welcome(p, def);
        });
        p.setPlayerTime(hour(def), false);
        p.sendMessage(msg.message("dungeon-enter", ph("name", def.name())));
        if (run.tale != null) for (int i = 0; i < run.tale.told; i++) p.sendMessage(tale(run, i));
        if (run.trial != null) hint(run, p);
        if (run.boss != null) {
            run.boss.crowd(run.players.size());
            run.boss.showBar(p);
        }
    }

    /** 들어가 있는 던전 이름. 밖이면 null */
    String nameOf(Player p) {
        var run = byPlayer.get(p.getUniqueId());
        return run == null ? null : run.def.name();
    }

    boolean inside(Player p) { return byPlayer.containsKey(p.getUniqueId()); }

    /** 판에서 뺀다. teleport 면 들어오기 전 자리로 돌려보낸다. */
    public void leave(Player p, boolean teleport) {
        var run = byPlayer.remove(p.getUniqueId());
        if (run == null) return;
        if (run.unclaimed.remove(p.getUniqueId())) giveRewards(p, run.def); // 상자를 열지 않고 나가도 보상은 받는다
        run.players.remove(p.getUniqueId());
        var back = run.returns.remove(p.getUniqueId());
        if (run.boss != null) run.boss.hideBar(p);
        plugin.hud().hideNotice(p);
        p.resetPlayerTime();
        if (p.getGameMode() == GameMode.SPECTATOR) p.setGameMode(GameMode.SURVIVAL);
        if (teleport) {
            p.teleportAsync(back != null ? back : mainSpawn());
            p.sendMessage(plugin.config().message("dungeon-left"));
        }
        if (run.players.isEmpty()) reset(run);
        else if (run.phase == Phase.SHADOW && !run.standing()) shadowGone(run);
        else if (run.phase == Phase.BOSS && !run.standing()) // 싸울 사람이 없으면 지켜보던 사람도 돌아간다
            for (var x : run.online()) if (!x.isDead() && byPlayer.get(x.getUniqueId()) == run) {
                x.sendMessage(plugin.config().message("dungeon-fallen"));
                lost(run, x);
                leave(x, true);
            }
    }

    /** 이 파티가 열어 둔 판이 있는지 */
    boolean open(Parties.Party party, String id) {
        var run = runs.get(id);
        return run != null && run.party == party;
    }

    private void lost(Run run, Player p) {
        defeat.show(p, run.def, run.tier, run.passKey(), cfg().mobs().get(run.def.boss()).name(), run.boss.hpRatio(), run.causes.getOrDefault(p.getUniqueId(), List.of()));
    }

    /** 남은 일반 몬스터(소환된 부하 포함)를 없앤다 */
    private void removeMobs(Run run) {
        for (var id : run.mobs) {
            var e = Bukkit.getEntity(id);
            if (e != null) e.remove();
        }
        run.mobs.clear();
    }

    /** 판을 정리한다: 몬스터·보스 제거, 예약 작업 취소 */
    private void reset(Run run) {
        if (run.closed) return;
        run.closed = true;
        run.tasks.forEach(ScheduledTask::cancel);
        run.tasks.clear();
        if (run.boss != null) run.boss.remove();
        if (run.chest != null) run.chest.remove();
        if (run.rift != null) run.rift.remove();
        if (run.trial != null) run.trial.stop();
        removeMobs(run);
        for (var id : List.copyOf(run.players)) {
            var p = Bukkit.getPlayer(id);
            if (p != null) leave(p, true);
        }
        runs.remove(run.def.id(), run);
        chunks(run.def, (x, z) -> world().removePluginChunkTicket(x, z, plugin));
    }

    public void shutdown() {
        for (var run : List.copyOf(runs.values())) reset(run);
    }

    // ── 진행 ──

    /** 새 판: 문을 닫고 첫 기믹을 놓는다. pass 면 보스 문 앞에서 시작한다 */
    private void open(Run run, boolean pass) {
        chunks(run.def, (x, z) -> world().addPluginChunkTicket(x, z, plugin));
        for (int i = 0; i < 3; i++) gate(run, i, !pass);
        chestsBack(run);
        if (run.tale != null && (pass || run.tier > 0)) run.tale.told = Tale.LINES; // 길을 걷지 않으니 들어올 때 모두 들려준다 (join)
        if (pass) run.phase = Phase.COUNTDOWN;
        else if (run.tier > 0) run.phase = Phase.WAVE;
        else {
            run.trial = DungeonTrials.first(this, run);
            run.trial.start();
        }
        run.tasks.add(Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> tick(run), 2L, 2L));
    }

    private void tick(Run run) {
        var site = run.site;
        boolean road = run.stage() < 3;
        for (var p : run.online()) {
            if (p.getGameMode() == GameMode.SPECTATOR && run.fighting() && run.lives(p) <= 0) { // 지켜보는 사람은 보스방을 벗어나지 못한다
                var c = run.center();
                if (!p.getWorld().equals(c.getWorld()) || p.getLocation().distance(c) > run.radius() + 8) p.teleport(playerSpawn(run.def));
                continue;
            }
            if (p.isDead()) continue;
            if (!p.getWorld().getName().equals(WORLD)) { // 나가는 이동이 다시 들어온 뒤에 끝났다
                toCheckpoint(run, p);
                continue;
            }
            double y = p.getY() - FLOOR_Y, z = p.getZ();
            if (y < -4) { // 구덩이에 빠졌다
                trap(p, 0.15);
                p.setFallDistance(0);
                p.setFireTicks(0);
                toCheckpoint(run, p);
                continue;
            }
            if (run.tale != null && run.tale.told < Tale.LINES && z < tellZ(site, run.tale.told)) hear(run);
            if (run.phase == Phase.WAVE && run.wave < 0 && z < site.b1 - 5) nextWave(run);
            if (run.phase == Phase.COUNTDOWN && run.countdown < 0 && z < site.r - 1) startCountdown(run);
        }
        var trial = run.trial;
        if (trial == null) return;
        trial.t++;
        trial.tick();
        if (trial.done && road) advance(run);
    }

    /** 옛이야기 i 번째 줄이 들리는 자리: 탐험 구역 가운데, 싸움터 끝, 시련의 길 가운데 */
    private static int tellZ(DungeonSite s, int i) { return i == 0 ? (s.a0 + s.a1) / 2 : i == 1 ? s.b0 + 4 : (s.c0 + s.c1) / 2; }

    private static Component tale(Run run, int i) {
        return Component.text("[옛이야기] ", NamedTextColor.GOLD).append(run.tale.line(i));
    }

    /** 처음 발을 들인 사람에게 던전의 이름과 한마디를 크게 보여 준다. 심연의 단계는 이름이 길어져 뺀다 */
    private void welcome(Player p, DungeonDef def) {
        p.showTitle(Title.title(Component.text(cfg().dungeons().get(def.id()).name(), NamedTextColor.GOLD, TextDecoration.BOLD), Component.text(def.voice().enter(), NamedTextColor.WHITE),
                Title.Times.times(Duration.ofMillis(500), Duration.ofMillis(2500), Duration.ofMillis(700))));
        p.playSound(p.getLocation(), Sound.AMBIENT_CAVE, 0.8f, 0.8f);
    }

    /** 던전의 누군가가 모두에게 하는 말. 놓쳐도 다시 읽게 채팅에도 남긴다 */
    private void say(Run run, String mob, String line, Sound sound) {
        var text = Component.text(cfg().mobs().get(mob).name() + ": ", NamedTextColor.GOLD).append(Component.text(line, NamedTextColor.WHITE));
        for (var p : run.online()) {
            p.sendMessage(text);
            p.showTitle(Title.title(Component.empty(), text, Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(2000), Duration.ofMillis(400))));
            p.playSound(p.getLocation(), sound, 0.8f, 0.7f);
        }
    }

    /** 앞선 사람이 닿으면 모두에게 다음 줄을 들려준다 */
    private void hear(Run run) {
        int i = run.tale.told++;
        run.notice(run.tale.line(i), 7);
        for (var p : run.online()) {
            p.sendMessage(tale(run, i));
            p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1f, 0.7f);
        }
    }

    /** 기믹을 풀거나 잡몹을 다 잡았다: 다음 문이 열린다 */
    private void advance(Run run) {
        int i = run.stage();
        if (run.trial != null) run.trial.stop();
        run.trial = null;
        if (run.tier > 0) { // 심연은 시련의 길을 건너뛴다
            run.phase = Phase.COUNTDOWN;
            gate(run, 2, false);
            for (var p : run.online()) toCheckpoint(run, p);
            run.notice(Component.text("보스 문 앞으로 옮겨졌습니다. 들어가면 싸움이 시작됩니다", NamedTextColor.GOLD), 5);
            behindDoor(run);
            return;
        }
        gate(run, i, false);
        for (var p : run.online()) p.playSound(p.getLocation(), Sound.BLOCK_END_PORTAL_SPAWN, 0.5f, 1.6f);
        if (i == 0) {
            run.phase = Phase.WAVE;
            run.notice(Component.text("문이 열렸습니다. 북쪽으로 나아가세요", NamedTextColor.GREEN), 4);
        } else if (i == 1) {
            run.phase = Phase.TRIAL;
            run.trial = DungeonTrials.second(this, run);
            run.trial.start();
            for (var p : run.online()) hint(run, p);
        } else {
            run.phase = Phase.COUNTDOWN;
            run.notice(Component.text("보스의 방이 열렸습니다. 들어가면 싸움이 시작됩니다", NamedTextColor.GOLD), 5);
            behindDoor(run);
        }
    }

    private void behindDoor(Run run) {
        if (run.def.voice() != null) say(run, run.def.boss(), run.def.voice().door(), Sound.ENTITY_WARDEN_HEARTBEAT);
    }

    private void hint(Run run, Player p) {
        plugin.hud().notice(p, Component.text(run.trial.goal(), NamedTextColor.WHITE), 8);
        p.sendMessage(Component.text("[기믹] ", NamedTextColor.GOLD).append(Component.text(run.trial.goal(), NamedTextColor.WHITE)));
    }

    /** 정보창에 보일 지금 할 일. 던전 밖이면 null */
    String objective(Player p) {
        var run = byPlayer.get(p.getUniqueId());
        if (run == null) return null;
        return switch (run.phase) {
            case EXPLORE, TRIAL -> run.trial == null ? "" : run.trial.status();
            case WAVE -> run.wave < 0 ? "열린 문으로 들어가기" : "남은 적 " + run.mobs.size() + "  (" + (run.wave + 1) + "/" + run.def.waves().size() + ")";
            case COUNTDOWN -> "보스의 방으로 들어가기";
            case SHADOW -> run.lives(p) > 0 ? "그림자 물리치기" : "지켜보는 중";
            case BOSS -> run.lives(p) > 0 ? "보스전  목숨 " + "♥".repeat(run.lives(p)) + "♡".repeat(LIVES - run.lives(p)) : "지켜보는 중";
            case CLEAR -> run.unclaimed.isEmpty() ? "/던전 퇴장 으로 나가기" : "보상 상자 열기";
        };
    }

    /** 첫 사람이 보스방에 들어왔다: 잠시 기다린 뒤 모두 불러들이고 문을 닫는다 */
    private void startCountdown(Run run) {
        run.countdown = run.online().size() > 1 ? GATHER_SEC : 3;
        run.tasks.add(Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> {
            if (run.countdown == 0) {
                t.cancel();
                gate(run, 2, true);
                for (var p : run.online()) {
                    if (p.getZ() > run.site.r - 1 || !p.getWorld().getName().equals(WORLD)) p.teleportAsync(playerSpawn(run.def));
                    passes.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>()).put(run.passKey(), System.currentTimeMillis() + PASS_MIN * 60_000L);
                }
                spawnBoss(run);
                return;
            }
            run.notice(plugin.config().message("dungeon-countdown", ph("name", cfg().mobs().get(run.def.boss()).name()), ph("sec", run.countdown)), 1.2);
            for (var p : run.online()) p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1.2f);
            run.countdown--;
        }, 1L, 20L));
    }

    // ── 길 위의 것들 ──

    JhRpgPlugin plugin() { return plugin; }

    DungeonSite site(DungeonDef def) { return sites.computeIfAbsent(def.id(), k -> DungeonSite.of(def)); }

    Location at(Run run, double x, double y, double z) { return new Location(world(), run.def.arenaX() + x, FLOOR_Y + y, z); }

    org.bukkit.block.Block block(Run run, int x, int y, int z) { return world().getBlockAt(run.def.arenaX() + x, FLOOR_Y + y, z); }

    void trap(Player p, double share) { DungeonTrials.trap(p, share); }

    private Location checkpoint(Run run) {
        var at = at(run, 0.5, 1, run.site.checkpoint(run.stage()) + 0.5);
        at.setYaw(180);
        return at;
    }

    void toCheckpoint(Run run, Player p) { p.teleport(run.fighting() || run.phase == Phase.CLEAR ? playerSpawn(run.def) : checkpoint(run)); }

    /** 문을 막거나 연다 */
    private void gate(Run run, int i, boolean shut) {
        int z = run.site.gateZ(i);
        var d = Canvas.data(shut ? run.site.gate : "air");
        for (int x = -DungeonSite.GATE_HALF; x <= DungeonSite.GATE_HALF; x++) for (int y = 1; y <= DungeonSite.GATE_H; y++) {
            var b = block(run, x, y, z);
            if (!shut && !b.getType().isAir()) b.getWorld().spawnParticle(Particle.BLOCK, b.getLocation().add(0.5, 0.5, 0.5), 6, 0.3, 0.3, 0.3, b.getBlockData());
            var n = d;
            if (shut && d instanceof org.bukkit.block.data.MultipleFacing m && m.getAllowedFaces().size() == 4) { // 창살은 옆으로 잇는다
                m = (org.bukkit.block.data.MultipleFacing) m.clone();
                m.setFace(org.bukkit.block.BlockFace.EAST, true);
                m.setFace(org.bukkit.block.BlockFace.WEST, true);
                n = m;
            }
            b.setBlockData(n, false);
        }
    }

    /** 살아 있는 것이 설 수 있는 가까운 자리에 부하를 부른다 */
    LivingEntity spawnNear(Run run, String mob, double x, double z) {
        for (int i = 0; i < 12; i++) {
            double a = i * 2.4, q = i * 0.5;
            int bx = (int) Math.floor(x + Math.cos(a) * q), bz = (int) Math.floor(z + Math.sin(a) * q);
            if (block(run, bx, 0, bz).isSolid() && block(run, bx, 1, bz).isPassable() && block(run, bx, 2, bz).isPassable() && !block(run, bx, 1, bz).isLiquid()) {
                var at = at(run, bx + 0.5, 1, bz + 0.5);
                at.getWorld().spawnParticle(Particle.POOF, at, 12, 0.3, 0.6, 0.3, 0.02);
                return spawnMob(run, cfg().mobs().get(mob), at);
            }
        }
        return null;
    }

    /** 부숴야 하는 기믹 물건: 움직이지 않고 보이지 않는 몸. 모습은 기믹이 따로 띄운다 */
    LivingEntity spawnNode(Run run, String mob, Location at) {
        var e = Mobs.spawn(cfg().mobs().get(mob), at, ent -> {
            ent.getPersistentDataContainer().set(runKey, PersistentDataType.STRING, run.def.id());
            ent.setAI(false);
            ent.setSilent(true);
            ent.setInvisible(true);
        });
        run.mobs.add(e.getUniqueId());
        return e;
    }

    private void chestsBack(Run run) { for (var c : run.site.chests) block(run, c[0], c[1], c[2]).setBlockData(Canvas.data("chest[facing=" + (c[0] < 0 ? "east" : "west") + "]"), false); }

    /** 숨은 상자: 한 사람이 열면 함께 온 사람이 모두 골드와 이 던전 몬스터의 잡템을 받는다. 다시 받기까지의 시간은 사람마다 잰다 */
    private boolean loot(Run run, Player p, int x, int y, int z) {
        for (int i = 0; i < run.site.chests.size(); i++) {
            var c = run.site.chests.get(i);
            if (c[0] != x || c[1] != y || c[2] != z) continue;
            long now = System.currentTimeMillis();
            looted.values().removeIf(until -> until < now);
            var chest = run.def.id() + ":" + i + ":";
            var takers = run.online().stream().filter(q -> looted.putIfAbsent(chest + q.getUniqueId(), now + CHEST_MIN * 60_000L) == null).toList();
            if (!takers.contains(p)) p.sendMessage(Component.text("비어 있습니다. 숨은 상자는 " + CHEST_MIN + "분마다 다시 채워집니다.", NamedTextColor.GRAY));
            if (takers.isEmpty()) return true;
            var rnd = ThreadLocalRandom.current();
            var drops = new ArrayList<DungeonConfig.Drop>();
            for (var wave : run.def.waves()) for (var w : wave) for (var d : cfg().mobs().get(w.mob()).drops())
                if (drops.stream().noneMatch(o -> o.id().equals(d.id()))) drops.add(new DungeonConfig.Drop("core", null, d.id(), 2 + rnd.nextInt(4), 1));
            drops.add(new DungeonConfig.Drop("core", null, "refine_stone", 1, 0.25));
            drops.add(new DungeonConfig.Drop("protect_scroll", null, null, 1, 0.3));
            for (var q : takers) {
                var got = Mobs.grant(plugin, q, new DungeonConfig.Rewards(60 + run.def.minLevel() * 20L, 0, drops));
                q.playSound(q.getLocation(), Sound.BLOCK_CHEST_OPEN, 1f, 0.9f);
                q.sendMessage(Component.text("[숨은 상자] ", NamedTextColor.GOLD).append(Component.text(String.join(", ", got), NamedTextColor.WHITE)));
            }
            at(run, 0, 0, 0).getWorld().spawnParticle(Particle.HAPPY_VILLAGER, at(run, x + 0.5, y + 1, z + 0.5), 15, 0.4, 0.3, 0.4);
            return true;
        }
        return false;
    }

    /** 던전 월드의 블록은 부수거나 쓸 수 없고, 누르면 기믹에 전해진다 */
    @EventHandler(priority = EventPriority.LOW)
    public void onUse(org.bukkit.event.player.PlayerInteractEvent e) {
        var b = e.getClickedBlock();
        var p = e.getPlayer();
        if (b == null || !b.getWorld().getName().equals(WORLD) || p.getGameMode() == GameMode.CREATIVE && !byPlayer.containsKey(p.getUniqueId())) return;
        if (e.getAction() == org.bukkit.event.block.Action.PHYSICAL) { e.setCancelled(true); return; }
        if (e.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) return;
        e.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        var run = byPlayer.get(p.getUniqueId());
        if (run == null || e.getHand() != EquipmentSlot.HAND) return;
        int x = b.getX() - run.def.arenaX(), y = b.getY() - FLOOR_Y, z = b.getZ();
        if (loot(run, p, x, y, z) || run.trial != null && run.trial.click(p, x, y, z)) e.setCancelled(true);
    }

    private static boolean keeps(Player p, org.bukkit.block.Block b) { return b.getWorld().getName().equals(WORLD) && p.getGameMode() != GameMode.CREATIVE; }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(org.bukkit.event.block.BlockBreakEvent e) { if (keeps(e.getPlayer(), e.getBlock())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(org.bukkit.event.block.BlockPlaceEvent e) { if (keeps(e.getPlayer(), e.getBlock())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onBucket(org.bukkit.event.player.PlayerBucketEmptyEvent e) { if (keeps(e.getPlayer(), e.getBlock())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onBucket(org.bukkit.event.player.PlayerBucketFillEvent e) { if (keeps(e.getPlayer(), e.getBlock())) e.setCancelled(true); }

    /** 물과 용암은 그린 자리에 머물고, 불도 번지지 않는다 */
    @EventHandler(ignoreCancelled = true)
    public void onFlow(org.bukkit.event.block.BlockFromToEvent e) { if (e.getBlock().getWorld().getName().equals(WORLD)) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onSpread(org.bukkit.event.block.BlockSpreadEvent e) { if (e.getBlock().getWorld().getName().equals(WORLD)) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onFade(org.bukkit.event.block.BlockFadeEvent e) { if (e.getBlock().getWorld().getName().equals(WORLD)) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(org.bukkit.event.block.BlockBurnEvent e) { if (e.getBlock().getWorld().getName().equals(WORLD)) e.setCancelled(true); }

    private void nextWave(Run run) {
        if (run.closed) return;
        if (++run.wave == 0) removeMobs(run); // 탐험 구역에 남은 부하는 치운다
        var waves = run.def.waves();
        if (run.wave >= waves.size()) {
            advance(run);
            return;
        }
        run.notice(plugin.config().message("dungeon-wave", ph("wave", run.wave + 1), ph("total", waves.size())), 3);
        for (var p : run.online()) p.playSound(p.getLocation(), Sound.EVENT_RAID_HORN, 0.7f, 1.2f);
        if (run.wave == 0 && run.def.voice() != null) say(run, waves.getFirst().getFirst().mob(), run.def.voice().foe(), Sound.ENTITY_VINDICATOR_CELEBRATE);
        var rnd = ThreadLocalRandom.current();
        for (var entry : waves.get(run.wave)) {
            var def = cfg().mobs().get(entry.mob());
            int count = (int) Math.round(entry.count() * (1 + 0.4 * (run.online().size() - 1))); // 사람이 많으면 더 나온다
            for (int i = 0; i < count; i++) spawnNear(run, def.id(), rnd.nextDouble(-8, 8), run.site.b0 + 5 + rnd.nextDouble(16));
        }
    }

    /** 등장 예고: 붉은 선이 보스가 나올 자리로 모여든다 */
    private static final int WARNING = 50;

    private void spawnBoss(Run run) {
        removeMobs(run);
        run.phase = Phase.BOSS;
        var at = arenaCenter(run.def).add(0.5, 1, -0.4 * run.def.arenaRadius());
        at.setYaw(0);
        for (var p : run.online()) p.showTitle(Title.title(Component.text("경고", NamedTextColor.RED, TextDecoration.BOLD), Component.text("거대한 기운이 다가옵니다", NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1900), Duration.ofMillis(300))));
        int[] t = {0};
        run.tasks.add(Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, task -> {
            if (t[0] >= WARNING) {
                task.cancel();
                appear(run, at);
                return;
            }
            double left = 1 - t[0] / (double) WARNING, far = run.def.arenaRadius() * 0.55;
            for (int i = 0; i < 12; i++) {
                double a = Math.PI * i / 6 + left;
                for (double r = far * left; r < far * left + 4 && r < far; r += 0.5)
                    at.getWorld().spawnParticle(Particle.DUST, at.getX() + Math.cos(a) * r, at.getY() + 0.15, at.getZ() + Math.sin(a) * r, 1, Boss.WARN_DUST);
            }
            if (t[0] % 10 == 0) for (var p : run.online()) p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 2f, (float) (1.4 - left * 0.6));
            t[0] += 2;
        }, 1L, 2L));
    }

    private void appear(Run run, Location at) {
        var def = scaled(run, cfg().mobs().get(run.def.boss()));
        at.getWorld().strikeLightningEffect(at);
        var entity = spawnMob(run, def, at);
        run.boss = new Boss(plugin, run, entity, def);
        run.notice(plugin.config().message("dungeon-boss", ph("boss", def.name())), 4);
        for (var p : run.online()) {
            run.boss.showBar(p);
            p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.6f, 0.7f);
        }
    }

    private MobDef scaled(Run run, MobDef def) { return run.tier > 0 ? cfg().abyss().mob(def, run.tier) : def; }

    LivingEntity spawnMob(Run run, MobDef base, Location at) {
        var def = base.boss() == null ? scaled(run, base) : base; // 보스는 appear 가 맞춰서 넘긴다
        var e = Mobs.spawn(def, at, ent -> {
            var pdc = ent.getPersistentDataContainer();
            pdc.set(runKey, PersistentDataType.STRING, run.def.id());
            pdc.set(mobKey, PersistentDataType.STRING, def.id());
        });
        run.mobs.add(e.getUniqueId());
        plugin.mobModels().attach(e, def);
        if (e instanceof Mob mob) mob.setTarget(run.nearest(e.getLocation()));
        return e;
    }

    private void clear(Run run) {
        run.phase = Phase.CLEAR;
        removeMobs(run);
        wake(run);
        for (var id : run.known) passes.getOrDefault(id, new HashMap<>()).remove(run.passKey()); // 다음 판은 처음부터
        run.notice(plugin.config().message("dungeon-chest"), 8);
        for (var p : run.online()) p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        run.unclaimed.addAll(run.players);
        for (var p : run.online()) {
            plugin.titles().onClear(p, run.def.id());
            if (run.tier > 0) deeper(p, run);
            defeat.cleared(p, run.passKey());
        }
        plugin.progress().onRecord(run.def, run.tier, run.online(), run.boss.seconds());
        plugin.progress().onClear(run.def, run.online());
        // 보스가 쓰러지는 동작이 끝난 뒤 가운데에 상자가 내려온다
        run.tasks.add(Bukkit.getGlobalRegionScheduler().runDelayed(plugin,
                t -> run.chest = new RewardChest(plugin, arenaCenter(run.def).add(0.5, 1, 0.5), run.def.theme()), 40L));
        // 격파 글자가 사라진 뒤
        if (run.def.voice() != null) run.tasks.add(Bukkit.getGlobalRegionScheduler().runDelayed(plugin, t -> say(run, run.def.boss(), run.def.voice().end(), Sound.BLOCK_BELL_RESONATE), 70L));
        closeAfter(run, CHEST_SEC);
        if (ThreadLocalRandom.current().nextDouble() < cfg().rift().chance()) run.tasks.add(Bukkit.getGlobalRegionScheduler().runDelayed(plugin, t -> openRift(run), RIFT_AT));
    }

    /** 지켜보던 사람도 함께 보상을 받는다 */
    private void wake(Run run) {
        for (var p : run.online()) if (p.getGameMode() == GameMode.SPECTATOR && run.lives(p) <= 0) {
            p.setGameMode(GameMode.SURVIVAL);
            p.teleport(playerSpawn(run.def));
        }
    }

    // ── 틈 ──

    /** 보상 상자 옆에 틈이 벌어진다. 손대지 않으면 판이 닫힐 때까지 그대로다 */
    private void openRift(Run run) {
        var at = arenaCenter(run.def).add(0.45 * run.def.arenaRadius(), 1, -0.2 * run.def.arenaRadius());
        run.rift = new Rift(plugin, at);
        run.notice(Component.text("틈이 벌어졌습니다. ", NamedTextColor.LIGHT_PURPLE).append(Component.text("누군가 이쪽을 들여다봅니다", NamedTextColor.WHITE)), 6);
        for (var p : run.online()) p.sendMessage(Component.text("[틈] ", NamedTextColor.LIGHT_PURPLE)
                .append(Component.text("우클릭하면 다른 던전의 그림자가 건너옵니다. 이기면 보상을 더 받습니다. 목숨은 하나이고, 져도 던전 보상은 그대로입니다.", NamedTextColor.WHITE)));
        closeAfter(run, CHEST_SEC);
    }

    private void callShadow(Run run) {
        if (run.phase != Phase.CLEAR || run.rift == null) return;
        var at = run.rift.at;
        run.rift.remove();
        run.rift = null;
        run.phase = Phase.SHADOW;
        run.closing.cancel();
        run.chest.show(false);
        for (var id : run.players) run.falls.put(id, LIVES - 1);
        var others = cfg().dungeons().values().stream().filter(d -> !d.raid() && !d.id().equals(run.def.id())).toList(); // 토벌 보스는 여럿이 맞서는 몸집이라 뺀다
        var other = others.get(ThreadLocalRandom.current().nextInt(others.size()));
        var def = cfg().rift().shadow(scaled(run, cfg().mobs().get(run.def.boss())), cfg().mobs().get(other.boss()));
        var boss = run.boss = new Boss(plugin, run, spawnMob(run, def, at), def);
        boss.shade(SHADOW);
        for (var p : run.online()) boss.showBar(p);
        run.tasks.add(Bukkit.getGlobalRegionScheduler().runDelayed(plugin, t -> {
            if (run.phase == Phase.SHADOW && run.boss == boss) shadowGone(run);
        }, 20L * cfg().rift().limit()));
    }

    private void shadowSlain(Run run) {
        shadowEnd(run);
        for (var p : run.online()) {
            var got = Mobs.grant(plugin, p, cfg().rift().rewards(run.def));
            p.sendMessage(Component.text("[틈] ", NamedTextColor.LIGHT_PURPLE).append(Component.text(String.join(", ", got), NamedTextColor.WHITE)));
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 0.8f);
        }
        run.notice(Component.text("그림자를 물리쳤습니다! ", NamedTextColor.LIGHT_PURPLE).append(Component.text("틈의 보상을 받았습니다", NamedTextColor.WHITE)), 6);
    }

    /** 시간이 다 됐거나 싸울 사람이 없다 */
    private void shadowGone(Run run) {
        run.boss.remove();
        shadowEnd(run);
        run.notice(Component.text("그림자가 틈 너머로 돌아갔습니다. ", NamedTextColor.GRAY).append(Component.text("던전 보상은 그대로입니다", NamedTextColor.WHITE)), 6);
    }

    private void shadowEnd(Run run) {
        run.phase = Phase.CLEAR;
        run.chest.show(true);
        removeMobs(run);
        wake(run);
        closeAfter(run, run.unclaimed.isEmpty() ? RETURN_SEC : CHEST_SEC);
    }

    /** 심연을 깬 기록. 새 단계면 알린다 */
    private void deeper(Player p, Run run) {
        var all = depths(p);
        if (all.getOrDefault(run.def.id(), 0) >= run.tier) return;
        all.put(run.def.id(), run.tier);
        p.getPersistentDataContainer().set(abyssKey, PersistentDataType.STRING, all.entrySet().stream().map(e -> e.getKey() + ":" + e.getValue()).collect(Collectors.joining(";")));
        boolean last = run.tier == cfg().abyss().tiers().size();
        p.sendMessage(Component.text("[심연] ", NamedTextColor.LIGHT_PURPLE).append(Component.text(run.def.name() + " 첫 격파! " + (last ? "이 던전의 심연을 모두 깼습니다." : "다음 단계가 열렸습니다."), NamedTextColor.WHITE)));
    }

    private void closeAfter(Run run, int sec) {
        if (run.closing != null) run.closing.cancel();
        run.tasks.add(run.closing = Bukkit.getGlobalRegionScheduler().runDelayed(plugin, t -> reset(run), 20L * sec));
    }

    /** 한 사람이 열면 함께 깬 사람이 모두 보상을 받는다 */
    private void openChest(Run run) {
        if (run.phase != Phase.CLEAR || run.unclaimed.isEmpty()) return;
        for (var p : run.online()) {
            if (run.unclaimed.remove(p.getUniqueId())) run.chest.open(p, giveRewards(p, run.def));
            p.sendMessage(plugin.config().message("dungeon-exit"));
        }
        run.unclaimed.clear();
        run.notice(plugin.config().message("dungeon-return", ph("sec", RETURN_SEC)), 10);
        closeAfter(run, RETURN_SEC);
    }

    private List<String> giveRewards(Player p, DungeonDef def) {
        var got = Mobs.grant(plugin, p, def.rewards());
        p.sendMessage(plugin.config().message("dungeon-reward", ph("list", String.join(", ", got))));
        plugin.quests().progress(p, QuestConfig.Type.DUNGEON, def.id(), 1);
        return got;
    }

    // ── 이벤트 ──

    @EventHandler
    public void onChest(PlayerInteractEntityEvent e) {
        var run = byPlayer.get(e.getPlayer().getUniqueId());
        if (run == null || e.getHand() != EquipmentSlot.HAND) return;
        if (run.chest != null && run.chest.is(e.getRightClicked())) openChest(run);
        else if (run.rift != null && run.rift.is(e.getRightClicked())) callShadow(run);
        else return;
        e.setCancelled(true);
    }

    /** 체력 상한을 넘는 보스 (필드 보스도): 다른 계산이 끝난 피해를 나눈다. 체력바는 비율이라 그대로 맞는다 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBossHurt(EntityDamageEvent e) {
        var boss = Boss.of(e.getEntity());
        if (boss != null) e.setDamage(e.getDamage() * boss.open / boss.toughness());
    }

    /** 보스에게 실제로 들어간 피해를 때린 사람 앞으로 적는다. 남은 체력을 넘는 몫은 세지 않는다 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBossHit(EntityDamageEvent e) {
        var boss = Boss.of(e.getEntity());
        if (boss == null || !(e.getDamageSource().getCausingEntity() instanceof Player p)) return;
        boss.hurtBy(p, Math.min(e.getFinalDamage(), boss.entity.getHealth()) * boss.toughness());
    }

    @EventHandler
    public void onMobDeath(EntityDeathEvent e) {
        var id = e.getEntity().getPersistentDataContainer().get(runKey, PersistentDataType.STRING);
        if (id == null) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        var run = runs.get(id);
        if (run == null || !run.mobs.remove(e.getEntity().getUniqueId())) return;
        if (run.boss != null && run.boss.is(e.getEntity())) {
            run.boss.onDeath();
            run.boss.report(run.known.stream().map(Bukkit::getPlayer).filter(Objects::nonNull).toList());
            if (run.phase == Phase.SHADOW) shadowSlain(run);
            else clear(run);
            return;
        }
        if (run.trial != null) run.trial.died(e.getEntity());
        if (run.phase == Phase.WAVE && run.wave >= 0 && run.mobs.isEmpty()) {
            run.tasks.add(Bukkit.getGlobalRegionScheduler().runDelayed(plugin, t -> nextWave(run), 40L));
        }
    }

    /** 던전 몬스터는 참가자만 노린다 (서로 싸우지 않게) */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetEvent e) {
        if (e.getTarget() == null || !e.getEntity().getPersistentDataContainer().has(runKey)) return;
        if (!(e.getTarget() instanceof Player)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTransform(EntityTransformEvent e) {
        if (e.getEntity().getPersistentDataContainer().has(runKey)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCombust(EntityCombustEvent e) {
        if (e.getEntity().getPersistentDataContainer().has(runKey)) e.setCancelled(true);
    }

    /** 보스전에서 쓰러지면 목숨이 하나 준다. 남은 사람이 없으면 잠시 뒤 저절로 일어나 돌아간다 */
    @EventHandler(ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent e) {
        var p = e.getEntity();
        var run = byPlayer.get(p.getUniqueId());
        if (run == null || !run.fighting()) return;
        run.falls.merge(p.getUniqueId(), 1, Integer::sum);
        var by = Defeat.cause(e.getDamageSource().getCausingEntity());
        if (by != null && run.phase == Phase.BOSS) run.causes.computeIfAbsent(p.getUniqueId(), id -> new ArrayList<>()).add(by);
        int left = run.lives(p);
        var text = Component.text("[던전] ", NamedTextColor.GOLD).append(Component.text(p.getName() + " 님이 쓰러졌습니다. ", NamedTextColor.WHITE))
                .append(Component.text(left > 0 ? "남은 목숨 " + left : "목숨을 모두 썼습니다", NamedTextColor.RED));
        for (var x : run.online()) x.sendMessage(text);
        if (run.phase == Phase.SHADOW) {
            if (!run.standing()) shadowGone(run);
        } else if (!run.standing()) run.tasks.add(Bukkit.getGlobalRegionScheduler().runDelayed(plugin, t -> {
            for (var x : run.online()) if (x.isDead()) x.spigot().respawn();
        }, 60L));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent e) {
        var p = e.getPlayer();
        var run = byPlayer.get(p.getUniqueId());
        if (run == null) return;
        boolean boss = run.fighting();
        if (!boss && run.phase != Phase.CLEAR) { // 보스를 만나기 전에는 가까운 자리에서 다시 일어난다
            e.setRespawnLocation(checkpoint(run));
            return;
        }
        boolean out = boss && run.lives(p) <= 0;
        if (!out || run.standing()) {
            e.setRespawnLocation(playerSpawn(run.def));
            p.getScheduler().run(plugin, t -> {
                if (byPlayer.get(p.getUniqueId()) != run) return;
                p.setNoDamageTicks(SAFE);
                if (!out || !run.fighting()) return;
                p.setGameMode(GameMode.SPECTATOR);
                p.sendMessage(Component.text("목숨을 모두 썼습니다. 남은 사람이 이기면 보상을 함께 받습니다. 먼저 나가려면 /던전 퇴장", NamedTextColor.GRAY));
            }, null);
            return;
        }
        var back = run.returns.get(p.getUniqueId());
        if (back != null) e.setRespawnLocation(back);
        p.sendMessage(plugin.config().message("dungeon-fallen"));
        lost(run, p);
        leave(p, false);
    }

    /** Profiles 가 프로필을 저장하고 비우기 전에 (안 연 상자의 보상이 저장되도록) */
    @EventHandler(priority = EventPriority.LOW)
    public void onQuit(PlayerQuitEvent e) {
        leave(e.getPlayer(), true);
    }

    /** 판 밖에서 던전 월드에 접속하면(서버가 꺼졌다 켜진 경우 등) 본 월드로 보낸다 */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        var p = e.getPlayer();
        if (!p.getWorld().getName().equals(WORLD) || byPlayer.containsKey(p.getUniqueId())) return;
        if (p.getGameMode() == GameMode.SPECTATOR) p.setGameMode(GameMode.SURVIVAL); // 지켜보던 중에 서버가 꺼졌다
        p.teleportAsync(mainSpawn());
    }

    // ── 월드·경기장 ──

    private Location mainSpawn() {
        var home = plugin.town().home();
        return home != null ? home : Bukkit.getWorlds().getFirst().getSpawnLocation();
    }

    World world() {
        var w = Bukkit.getWorld(WORLD);
        if (w == null) {
            w = new WorldCreator(WORLD).generator(new Builder()).biomeProvider(new Mood()).generateStructures(false).createWorld();
            w.setGameRule(GameRules.KEEP_INVENTORY, true);
            w.setGameRule(GameRules.SPAWN_MOBS, false);
            w.setGameRule(GameRules.ADVANCE_TIME, false);
            w.setGameRule(GameRules.ADVANCE_WEATHER, false);
            w.setGameRule(GameRules.MOB_GRIEFING, false);
            w.setGameRule(GameRules.LOCATOR_BAR, false);
            w.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
            w.setTime(18000);
            w.setStorm(false);
        }
        return w;
    }

    Location arenaCenter(DungeonDef def) { return new Location(world(), def.arenaX(), FLOOR_Y, 0); }

    private Location playerSpawn(DungeonDef def) {
        var at = arenaCenter(def).add(0.5, 1, 0.72 * def.arenaRadius());
        at.setYaw(180);
        return at;
    }

    /** 던전 안에서 보이는 하늘의 시각 */
    private static long hour(DungeonDef def) {
        return switch (def.theme()) {
            case SUN -> 6000;
            case MOSS -> 23200;
            case TIDE -> 12700;
            default -> 18000;
        };
    }

    private interface Chunks { void at(int x, int z); }

    private void chunks(DungeonDef def, Chunks out) {
        var site = site(def);
        for (int x = def.arenaX() - 37 >> 4; x <= def.arenaX() + 37 >> 4; x++) for (int z = -def.arenaRadius() - 8 >> 4; z <= site.a1 + 7 >> 4; z++) out.at(x, z);
    }

    /** 서버를 켤 때: 아직 안 지은 던전을 미리 지어 둔다. 이미 있으면 읽기만 한다 */
    void start() {
        var w = world();
        for (var def : cfg().dungeons().values()) chunks(def, (x, z) -> w.getChunkAtAsync(x, z));
    }

    /** 이 x 근처의 던전. 던전은 x 축을 따라 200칸 넘게 떨어져 있다 */
    private DungeonDef near(int x) {
        for (var d : cfg().dungeons().values()) if (Math.abs(x - d.arenaX()) < 60) return d;
        return null;
    }

    private final class Builder extends ChunkGenerator {
        private final Map<String, Canvas> drawings = new java.util.concurrent.ConcurrentHashMap<>();
        private final Map<String, java.util.concurrent.atomic.AtomicInteger> left = new java.util.concurrent.ConcurrentHashMap<>();

        @Override
        public void generateSurface(org.bukkit.generator.WorldInfo info, Random random, int cx, int cz, ChunkData data) {
            var def = near(cx * 16 + 8);
            if (def == null || cz < -4 || cz * 16 > site(def).a1 + 8) return;
            var art = drawings.computeIfAbsent(def.id(), k -> DungeonSite.of(def).draw());
            // 그림의 원점은 보스방 가운데라서, 청크 경계와 어긋난 만큼 옮겨 읽는다
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = DungeonSite.DEPTH - 2; y <= 40; y++) {
                var b = art.get(cx * 16 + x - def.arenaX(), y, cz * 16 + z);
                if (b != null && !b.getMaterial().isAir()) data.setBlock(x, FLOOR_Y + y, z, b);
            }
            if (left.computeIfAbsent(def.id(), k -> { var n = new java.util.concurrent.atomic.AtomicInteger(); chunks(def, (x, z) -> n.incrementAndGet()); return n; }).decrementAndGet() == 0) drawings.remove(def.id());
        }
    }

    /** 던전마다 다른 공기: 안개 색과 떠다니는 재·꽃잎 */
    private final class Mood extends org.bukkit.generator.BiomeProvider {
        private static final List<org.bukkit.block.Biome> ALL = List.of(org.bukkit.block.Biome.THE_VOID, org.bukkit.block.Biome.BASALT_DELTAS, org.bukkit.block.Biome.FROZEN_PEAKS, org.bukkit.block.Biome.CRIMSON_FOREST,
                org.bukkit.block.Biome.LUSH_CAVES, org.bukkit.block.Biome.CHERRY_GROVE, org.bukkit.block.Biome.WARM_OCEAN, org.bukkit.block.Biome.DESERT, org.bukkit.block.Biome.NETHER_WASTES);

        @Override
        public org.bukkit.block.Biome getBiome(org.bukkit.generator.WorldInfo info, int x, int y, int z) {
            var def = near(x);
            return ALL.get(def == null ? 0 : def.theme().ordinal() + 1);
        }

        @Override
        public List<org.bukkit.block.Biome> getBiomes(org.bukkit.generator.WorldInfo info) { return ALL; }
    }
}
