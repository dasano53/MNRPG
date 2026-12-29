package kr.jhrpg.plugin;

import kr.jhrpg.plugin.QuestConfig.Chapter;
import kr.jhrpg.plugin.QuestConfig.Person;
import kr.jhrpg.plugin.QuestConfig.QuestDef;
import kr.jhrpg.plugin.QuestConfig.Type;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 이야기: quests.yml 의 story 에 적은 의뢰를 차례로 저절로 이어 준다.
 * 사냥터에서 단서를 모으고 → 던전 입구를 찾고 → 보스를 쓰러뜨리면 다음 장의 사냥터가 열린다. 진행은 사람마다 따로다.
 * 장마다 만나는 인물(people)이 있고, meet 의뢰는 그 인물의 대화 창을 끝까지 넘기면 끝난다.
 * 어디까지 왔는지는 끝낸 의뢰(Quests 의 quest_done)로 정한다. jhrpg:story_told = 시작을 알린 장
 */
final class Story implements Listener, CommandExecutor {
    /** 입구에서 이만큼 가까이 가면 찾은 것이다 */
    private static final int FOUND = 24;
    private static final int LINE_SEC = 3;
    private static final TextColor NAME = TextColor.color(0xF6C66A), SCENE = TextColor.color(0xB8AFC8);

    private final JhRpgPlugin plugin;
    private final NamespacedKey toldKey;
    /** 아직 들려주지 않은 말 */
    private final Map<UUID, Deque<Component>> talks = new HashMap<>();
    private final Map<UUID, Integer> at = new HashMap<>();
    /** 만나야 하는 인물 머리 위의 느낌표. 그 사람에게만 보인다 */
    private final Map<UUID, TextDisplay> marks = new HashMap<>();
    /** 인물과 대화 중인 자리. 창을 읽는 동안 다치지 않는다. 움직이거나, 싸우거나, TALK_MS 가 지나면 끝난다 */
    private final Map<UUID, Talking> talking = new HashMap<>();
    private record Talking(Location at, long until) {}
    private static final long TALK_MS = 60_000;
    private int sec;

    Story(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.toldKey = new NamespacedKey(plugin, "story_told");
    }

    void start() { Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> tick(), 20, 20); }

    private QuestConfig cfg() { return plugin.questConfig(); }

    // ── 어디까지 왔나 ──

    /** 지금 할 의뢰의 차례. 다 끝냈으면 steps 의 길이 */
    int step(Player p) { return at.computeIfAbsent(p.getUniqueId(), id -> cfg().storyStep(plugin.quests().done(p).keySet())); }

    /** 끝낸 의뢰가 바뀌었다 */
    void forget(Player p) { at.remove(p.getUniqueId()); }

    /** 지금 할 이야기 의뢰. 다 끝냈으면 null */
    QuestDef current(Player p) {
        int n = step(p);
        return n < cfg().steps().size() ? cfg().quests().get(cfg().steps().get(n)) : null;
    }

    /** 지금 장. 다 끝냈으면 null */
    Chapter chapter(Player p) {
        var q = current(p);
        return q == null ? null : cfg().chapterOf(q.id());
    }

    int chapterNo(Player p) {
        var c = chapter(p);
        return c == null ? cfg().chapters().size() + 1 : c.no();
    }

    /** 이 사냥터가 열리는 장. 이야기에 없는 사냥터는 null */
    Chapter chapterOfField(String field) {
        return cfg().chapters().stream().filter(c -> c.fields().contains(field)).findFirst().orElse(null);
    }

    boolean fieldOpen(Player p, String field) {
        var c = chapterOfField(field);
        return c == null || c.no() <= chapterNo(p);
    }

    /** 던전 입구를 찾았는지. 이야기에 없는 던전은 언제나 열려 있다 */
    boolean gateOpen(Player p, String dungeon) {
        int find = cfg().findStep(dungeon);
        return find < 0 || step(p) > find;
    }

    /** 지금 이 던전의 입구를 찾는 중인지 */
    boolean seeking(Player p, String dungeon) {
        var q = current(p);
        return q != null && q.type() == Type.FIND && q.target().equals(dungeon) && plugin.quests().active(p).containsKey(q.id());
    }

    /** 지금 찾아가야 하는 인물. 없으면 null */
    Person meeting(Player p) {
        var q = current(p);
        return q != null && q.type() == Type.MEET && plugin.quests().state(p, q) == Quests.State.ACTIVE ? cfg().people().get(q.target()) : null;
    }

    // ── 진행 ──

    private void tick() {
        sec++;
        for (var p : Bukkit.getOnlinePlayers()) {
            if (plugin.profiles().get(p) == null) continue;
            plugin.book().give(p);
            speak(p);
            advance(p);
            point(p, meeting(p));
        }
    }

    private void advance(Player p) {
        var q = current(p);
        plugin.quests().keepOnly(p, q);
        if (q == null) return;
        var chapter = cfg().chapterOf(q.id());
        if (p.getPersistentDataContainer().getOrDefault(toldKey, PersistentDataType.INTEGER, 0) < chapter.no()) {
            if (plugin.dungeons().inside(p) || p.isDead()) return; // 던전에서 나온 뒤에 새 장을 연다
            announce(p, chapter);
        }
        switch (plugin.quests().state(p, q)) {
            case AVAILABLE -> {
                plugin.quests().begin(p, q);
                p.sendMessage(tag().append(line(q.name(), NamedTextColor.WHITE)).append(line("  목표: " + plugin.quests().target(q), NamedTextColor.YELLOW)).append(line("  [모험 일지 열기]", NamedTextColor.AQUA)
                        .hoverEvent(line("누르면 모험 일지가 열립니다", NamedTextColor.GRAY)).clickEvent(ClickEvent.runCommand("/jhrpg:story"))));
                p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1f);
                say(p, q.talk());
                guide(p, q);
            }
            case ACTIVE -> {
                if (q.type() == Type.FIND) seek(p, q);
                if (q.type() == Type.ARM) { // 처음 들어온 순간에는 광장의 상인이 아직 불려 오지 않아 자리를 모를 수 있다
                    var shop = plugin.atlas().spotFor(p, q);
                    if (shop != null && !plugin.atlas().leading(p, shop)) plugin.atlas().lead(p, shop);
                }
            }
            case READY -> {
                plugin.quests().finish(p, q);
                forget(p);
                if (chapter.steps().getLast().equals(q.id())) say(p, chapter.outro());
                else { // 장의 마지막은 던전이라 클리어 글이 뜬다
                    var next = current(p);
                    plugin.continent().hush(p, 4);
                    p.showTitle(Title.title(Component.text("✔ " + q.name(), NamedTextColor.GREEN), Component.text("다음  ", NAME).append(Component.text(next.name(), NamedTextColor.WHITE)),
                            Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1800), Duration.ofMillis(400))));
                }
            }
            default -> { }
        }
    }

    private void announce(Player p, Chapter c) {
        p.getPersistentDataContainer().set(toldKey, PersistentDataType.INTEGER, c.no());
        plugin.continent().hush(p, 6);
        p.showTitle(Title.title(Component.text("제" + c.no() + "장", NAME), Component.text(c.name(), NamedTextColor.WHITE)));
        p.playSound(p.getLocation(), Sound.BLOCK_BELL_RESONATE, 0.8f, 0.8f);
        if (c.no() > 1) p.sendMessage(tag().append(line("새 지역이 열렸습니다  ", NamedTextColor.GREEN)).append(line(fields(c), NamedTextColor.WHITE)));
        say(p, c.intro());
    }

    private String fields(Chapter c) {
        return c.fields().stream().map(f -> plugin.dungeonConfig().fields().get(f)).map(f -> f.name() + " Lv." + f.level()).collect(Collectors.joining(", "));
    }

    private void guide(Player p, QuestDef q) {
        var spot = plugin.atlas().spotFor(p, q);
        if (spot != null) plugin.atlas().lead(p, spot);
    }

    /** 입구 위로 빛기둥을 보여 주고, 가까이 가면 찾은 것으로 친다 */
    private void seek(Player p, QuestDef q) {
        var gate = plugin.continent().gate(q.target());
        if (gate == null || !p.getWorld().getName().equals(Continent.WORLD)) return;
        double far = Math.hypot(p.getX() - gate.x(), p.getZ() - gate.z());
        var def = plugin.dungeonConfig().dungeons().get(q.target());
        if (far <= FOUND) {
            plugin.atlas().stop(p);
            plugin.quests().progress(p, Type.FIND, q.target(), 1);
            plugin.hud().notice(p, Component.text("던전 입구 발견  ", NAME).append(Component.text(def.name(), NamedTextColor.WHITE, TextDecoration.BOLD)), 5);
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1f);
        } else if (far < 160) beam(p, gate.x() + 0.5, gate.y() + 24, gate.z() + 0.5, def.theme().color);
    }

    private static void beam(Player p, double x, double y, double z, int color) {
        var dust = new Particle.DustOptions(Color.fromRGB(color), 4);
        for (int i = 0; i < 50; i += 2) p.spawnParticle(Particle.DUST, x, y + i, z, 4, 0.6, 0.6, 0.6, 0, dust, true);
    }

    /** 찾아갈 인물을 알려 준다: 멀면 빛기둥, 가까우면 머리 위의 느낌표 */
    private void point(Player p, Person who) {
        var world = Bukkit.getWorld(Continent.WORLD);
        var at = who == null || p.getWorld() != world ? null : plugin.continent().stand(world, who).add(0, 3.5, 0);
        double far = at == null ? 0 : Math.hypot(p.getX() - at.getX(), p.getZ() - at.getZ());
        if (at != null && far >= 24 && far < 160) beam(p, at.getX(), at.getY() + 4, at.getZ(), NAME.value());
        var mark = marks.get(p.getUniqueId());
        if (mark != null && (at == null || far > 48 || !mark.isValid() || mark.getLocation().distanceSquared(at) > 1)) {
            mark.remove();
            marks.remove(p.getUniqueId());
            mark = null;
        }
        if (mark != null || at == null || far > 40) return;
        marks.put(p.getUniqueId(), world.spawn(at, TextDisplay.class, t -> {
            t.setPersistent(false);
            t.setVisibleByDefault(false);
            t.text(Component.text("!", NAME, TextDecoration.BOLD));
            t.setBillboard(Display.Billboard.CENTER);
            t.setBackgroundColor(Color.fromARGB(0));
            t.setShadowed(true);
            t.setBrightness(new Display.Brightness(15, 15));
            t.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(3), new Quaternionf()));
        }));
        p.showEntity(plugin, marks.get(p.getUniqueId()));
    }

    // ── 인물과 나누는 대화 ──

    /** 만나는 차례면 이야기를 들려주고 다음으로 잇는다. 아니면 지금까지의 진행에 맞는 말을 한다 */
    void talk(Player p, Person who) {
        if (who == null || plugin.profiles().get(p) == null || plugin.masters().talk(p, who) || plugin.archery().talk(p, who)) return;
        if (who.equals(meeting(p))) {
            page(p, who, current(p).meet(), 0, END, pl -> { if (who.equals(meeting(pl))) plugin.quests().progress(pl, Type.MEET, who.id(), 1); });
            return;
        }
        var lines = who.before();
        for (int i = step(p) - 1; i >= 0; i--) {
            var q = cfg().quests().get(cfg().steps().get(i));
            if (q.type() != Type.MEET || !q.target().equals(who.id())) continue;
            lines = cfg().chapterOf(q.id()).no() < chapterNo(p) ? who.after() : q.meet();
            break;
        }
        page(p, who, lines, 0, END, pl -> { });
    }

    private static final String END = "대화 마치기";

    /** 대화 창 한 쪽. 마지막 쪽의 단추(close)를 눌러야 end 가 불린다 */
    void page(Player p, Person who, List<String> lines, int n, String close, java.util.function.Consumer<Player> end) {
        boolean last = n == lines.size() - 1;
        talking.put(p.getUniqueId(), new Talking(p.getLocation(), System.currentTimeMillis() + TALK_MS));
        p.playSound(p.getLocation(), n == 0 ? Sound.ENTITY_VILLAGER_AMBIENT : Sound.ITEM_BOOK_PAGE_TURN, 0.5f, 1.2f);
        var s = lines.get(n);
        var text = List.of(line(who.title() + " " + who.name(), NAME).append(line("   " + (n + 1) + "/" + lines.size(), NamedTextColor.DARK_GRAY)),
                s.startsWith("*") ? Component.text(s.substring(1), SCENE, TextDecoration.ITALIC) : line(s, NamedTextColor.WHITE));
        plugin.ui().show(p, Board.Art.STORY, face(who.id(), who.name()), List.of(Ui.text(text)), List.of(),
                List.of(plugin.ui().button(last ? close : "다음 ▶", last ? NamedTextColor.GREEN : NamedTextColor.YELLOW, 200, last ? pl -> {
                    talking.remove(pl.getUniqueId());
                    end.accept(pl);
                } : pl -> page(pl, who, lines, n + 1, close, end))), 1, null);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        if (e.getDamageSource().getCausingEntity() instanceof Player from) talking.remove(from.getUniqueId());
        var t = talking.get(e.getEntity().getUniqueId());
        if (t == null) return;
        var now = e.getEntity().getLocation();
        if (System.currentTimeMillis() < t.until && now.getWorld() == t.at.getWorld() && now.distanceSquared(t.at) < 2.25) e.setCancelled(true);
        else talking.remove(e.getEntity().getUniqueId());
    }

    private static ItemStack face(String id, String name) {
        var item = Town.prop("npc/" + id + "_face");
        item.setData(DataComponentTypes.ITEM_NAME, Component.text(name, NAME));
        return item;
    }

    // ── 말 ──

    private static Component tag() { return line("[이야기] ", NAME); }

    private void say(Player p, List<String> lines) {
        var queue = talks.computeIfAbsent(p.getUniqueId(), id -> new ArrayDeque<>());
        for (var s : lines) queue.add(s.startsWith("*") ? Component.text("  ").append(spoken(s)) : spoken(s));
    }

    /** "*장면", "가온: 말"(그 인물의 말), 나머지는 speaker 의 말 */
    Component spoken(String s) {
        if (s.startsWith("*")) return Component.text(s.substring(1), SCENE, TextDecoration.ITALIC);
        int cut = s.indexOf(": ");
        boolean named = cut > 0 && cfg().people().values().stream().anyMatch(w -> w.name().equals(s.substring(0, cut)));
        return line((named ? s.substring(0, cut) : cfg().speaker()) + "  ", NAME).append(line(named ? s.substring(cut + 2) : s, NamedTextColor.WHITE));
    }

    private void speak(Player p) {
        if (sec % LINE_SEC != 0) return;
        var queue = talks.get(p.getUniqueId());
        if (queue == null || queue.isEmpty()) return;
        p.sendMessage(queue.poll());
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_AMBIENT, 0.25f, 1.5f);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        talks.remove(e.getPlayer().getUniqueId());
        talking.remove(e.getPlayer().getUniqueId());
        var mark = marks.remove(e.getPlayer().getUniqueId());
        if (mark != null) mark.remove();
        forget(e.getPlayer());
    }

    // ── 창 ──

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) plugin.book().open(p);
        return true;
    }

    /** 게시판에 쓰는 제목 */
    Component label(Player p) {
        var c = chapter(p);
        return c == null ? line("모험 일지  모두 끝냈습니다", NAME) : line("모험 일지  제" + c.no() + "장 " + c.name(), NAME);
    }

    /** 관리자: 그 장의 처음으로 옮긴다. 마지막 장 다음 번호면 모두 끝낸 것으로 */
    void jump(Player p, int no) {
        if (no < 1 || no > cfg().chapters().size() + 1) throw new IllegalArgumentException("장 번호는 1 ~ " + (cfg().chapters().size() + 1));
        plugin.quests().setStory(p, cfg().chapters().stream().filter(c -> c.no() < no).mapToInt(c -> c.steps().size()).sum());
        p.getPersistentDataContainer().set(toldKey, PersistentDataType.INTEGER, no - 1);
        talks.remove(p.getUniqueId());
        forget(p);
    }
}
