package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import kr.jhrpg.plugin.DungeonConfig.MobDef;
import kr.jhrpg.plugin.GearConfig.Stats;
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
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

import static kr.jhrpg.plugin.RpgConfig.ph;

/**
 * 몬스터 도감 (/도감).
 * - RPG 몬스터를 처치할 때마다 그 몬스터의 처치 수가 오른다 (플레이어 PDC jhrpg:codex = "id=수;…").
 * - 처음 처치하면 등록, 목표 수(보스는 따로)에 닿으면 완성. 완성한 항목마다 영구 능력치 보너스.
 * - 수확물: 상점에 팔 수 있는 작물·고기·생선·광물을 처음 주우면 등록 (PDC jhrpg:codex_goods = "이름;…"). 한 갈래를 다 모으면 몬스터 하나를 완성한 만큼 보너스.
 * - 보너스는 Gear.stats 에 더해져 체력·공격력 계산에 그대로 들어간다.
 */
public final class Codex implements Listener, CommandExecutor {
    private final JhRpgPlugin plugin;
    private final NamespacedKey key, goodsKey;

    public Codex(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "codex");
        this.goodsKey = new NamespacedKey(plugin, "codex_goods");
    }

    private DungeonConfig cfg() { return plugin.dungeonConfig(); }

    /** 완성에 필요한 처치 수 */
    private int need(MobDef mob) {
        var rules = cfg().codex();
        return mob.boss() != null ? rules.bossKills() : rules.kills();
    }

    // ── 저장 ──

    Map<String, Integer> counts(Player p) {
        var out = new LinkedHashMap<String, Integer>();
        var raw = p.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (raw == null || raw.isEmpty()) return out;
        for (var part : raw.split(";")) {
            var kv = part.split("=", 2);
            if (kv.length != 2) continue;
            try {
                out.put(kv[0], Integer.parseInt(kv[1]));
            } catch (NumberFormatException ignored) {
                // 깨진 항목은 버린다
            }
        }
        return out;
    }

    private void save(Player p, Map<String, Integer> counts) {
        var sj = new StringJoiner(";");
        counts.forEach((id, n) -> sj.add(id + "=" + n));
        p.getPersistentDataContainer().set(key, PersistentDataType.STRING, sj.toString());
    }

    int completed(Player p) {
        var counts = counts(p);
        int n = 0;
        for (var mob : listed()) if (counts.getOrDefault(mob.id(), 0) >= need(mob)) n++;
        return n;
    }

    /** 몬스터와 수확물을 합쳐 등록한 수 (순위) */
    int registered(Player p) { return counts(p).size() + found(p).size(); }

    /** 완성한 항목 수만큼의 영구 보너스 */
    public Stats bonus(Player p) {
        var rules = cfg().codex();
        int n = completed(p) + groups(p);
        return n == 0 ? Stats.NONE : new Stats(rules.hp() * n, 0, rules.attack() * n, 0);
    }

    // ── 처치 ──

    @EventHandler
    public void onKill(EntityDeathEvent e) {
        var p = e.getEntity().getKiller();
        var id = Mobs.idOf(e.getEntity());
        if (p != null && id != null && !plugin.fieldBosses().is(e.getEntity())) record(p, id); // 필드 보스는 함께 싸운 사람 모두에게 FieldBosses 가 적는다
    }

    boolean met(Player p, String mob) { return counts(p).containsKey(mob); }

    void record(Player p, String id) {
        var mob = cfg().mobs().get(id);
        if (mob == null) return;
        var counts = counts(p);
        int before = counts.getOrDefault(id, 0), need = need(mob);
        if (before >= need) return; // 이미 완성: 더 셀 필요 없다
        counts.put(id, before + 1);
        save(p, counts);
        if (before == 0) {
            plugin.hud().notice(p, plugin.config().message("codex-new", ph("name", mob.name())), 2.5);
            p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1.2f);
        }
        if (before + 1 == need) {
            p.sendMessage(plugin.config().message("codex-complete", ph("name", mob.name()), ph("count", completed(p))));
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.2f);
            plugin.profiles().applyAttributes(p);
        }
    }

    // ── 수확물 ──

    private Set<String> found(Player p) {
        var raw = p.getPersistentDataContainer().getOrDefault(goodsKey, PersistentDataType.STRING, "");
        return raw.isEmpty() ? new LinkedHashSet<>() : new LinkedHashSet<>(List.of(raw.split(";")));
    }

    private List<Market.Goods> goods(Market.Group g) { return plugin.marketConfig().goods().stream().filter(o -> o.group() == g).toList(); }

    private boolean complete(Set<String> found, Market.Group g) {
        var all = goods(g);
        return !all.isEmpty() && all.stream().allMatch(o -> found.contains(o.item().name()));
    }

    /** 다 모은 갈래 수 */
    int groups(Player p) {
        var found = found(p);
        return (int) Arrays.stream(Market.Group.values()).filter(g -> complete(found, g)).count();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        var item = e.getItem().getItemStack();
        var good = plugin.marketConfig().goods().stream().filter(o -> o.item() == item.getType()).findFirst().orElse(null);
        if (good == null || !item.isSimilar(ItemStack.of(item.getType()))) return; // 강화석처럼 꾸민 아이템은 뺀다
        var found = found(p);
        if (!found.add(good.item().name())) return;
        p.getPersistentDataContainer().set(goodsKey, PersistentDataType.STRING, String.join(";", found));
        plugin.hud().notice(p, plugin.config().message("codex-goods").append(Component.space()).append(Component.translatable(good.item().translationKey(), NamedTextColor.WHITE)), 2.5);
        p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1.2f);
        if (!complete(found, good.group())) return;
        p.sendMessage(plugin.config().message("codex-group", ph("name", good.group().display)));
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.2f);
        plugin.profiles().applyAttributes(p);
    }

    private void openGoods(Player p) {
        var rules = cfg().codex();
        var found = found(p);
        var all = plugin.marketConfig().goods();
        var body = new ArrayList<Component>();
        body.add(Weapons.line("수확물 " + all.stream().filter(o -> found.contains(o.item().name())).count() + " / " + all.size(), NamedTextColor.GOLD));
        body.add(Weapons.line(String.format("한 갈래를 다 모으면 최대 체력 +%.0f, 공격력 +%.1f%%", rules.hp(), rules.attack() * 100), NamedTextColor.GRAY));
        var groups = Component.empty();
        for (var g : Market.Group.values()) {
            var of = goods(g);
            groups = groups.append(Weapons.line(g.display + " " + of.stream().filter(o -> found.contains(o.item().name())).count() + "/" + of.size() + "   ",
                    complete(found, g) ? NamedTextColor.GREEN : NamedTextColor.WHITE));
        }
        body.add(groups);
        var buttons = new ArrayList<ActionButton>();
        for (var o : all) {
            boolean has = found.contains(o.item().name());
            var name = Component.translatable(o.item().translationKey());
            buttons.add(plugin.ui().button(has ? Ui.sprite(sprite(o.item())).append(Component.text(" ")).append(name.color(NamedTextColor.WHITE))
                            : Ui.sprite("gray_dye").append(Weapons.line(" ???", NamedTextColor.GRAY)),
                    List.of(Weapons.line(o.group().display, NamedTextColor.GOLD), Weapons.line(has ? "상점 판매가 " + o.price() + "G" : "아직 얻지 못했습니다", NamedTextColor.GRAY)), 118, this::openGoods));
        }
        plugin.ui().show(p, Board.Art.HARVEST, List.of(Ui.text(body)), buttons, 3, this::open);
    }

    /** 글자 크기 그림의 이름. 블록 모양 아이템은 아이템 그림이 따로 없다 */
    private static String sprite(Material m) { return m == Material.PUMPKIN ? "pumpkin_pie" : m.getKey().getKey(); }

    // ── 창 ──

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    @SuppressWarnings("UnstableApiUsage")
    public void open(Player p) {
        var rules = cfg().codex();
        var counts = counts(p);
        int done = completed(p);
        var body = new ArrayList<DialogBody>();
        var head = new ArrayList<Component>();
        head.add(Weapons.line("도감 완성 " + done + " / " + listed().size(), NamedTextColor.GOLD));
        head.add(Weapons.line(String.format("항목 하나 완성마다 최대 체력 +%.0f, 공격력 +%.1f%%", rules.hp(), rules.attack() * 100), NamedTextColor.GRAY));
        head.add(Weapons.line("일반 몬스터 " + rules.kills() + "마리, 보스 " + rules.bossKills() + "번 처치로 완성", NamedTextColor.GRAY));
        head.addAll(Gear.statLines(bonus(p)));
        body.add(Ui.text(head));
        var buttons = new ArrayList<ActionButton>();
        long goods = plugin.marketConfig().goods().stream().filter(o -> found(p).contains(o.item().name())).count();
        buttons.add(plugin.ui().button(Ui.sprite("wheat").append(Weapons.line(" 수확물 도감  " + goods + "/" + plugin.marketConfig().goods().size(), NamedTextColor.GOLD)),
                List.of(Weapons.line("작물, 고기, 생선, 광물을 모읍니다", NamedTextColor.GRAY)), 200, this::openGoods));
        for (var mob : listed()) {
            int n = counts.getOrDefault(mob.id(), 0), need = need(mob);
            var tip = new ArrayList<Component>();
            Component label;
            if (n == 0) {
                label = Ui.sprite("gray_dye").append(Weapons.line(" ???", NamedTextColor.GRAY));
                tip.add(Weapons.line("아직 만나지 못한 몬스터", NamedTextColor.GRAY));
            } else {
                boolean complete = n >= need;
                var title = mob.name() + (mob.boss() != null ? " (보스)" : "");
                label = Ui.sprite(mob.type().getKey().getKey() + "_spawn_egg")
                        .append(Weapons.line(" " + title, complete ? NamedTextColor.GOLD : NamedTextColor.WHITE))
                        .append(Weapons.line("  " + Math.min(n, need) + "/" + need, complete ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
                tip.add(Weapons.line(title, NamedTextColor.GOLD));
                tip.add(Weapons.line("체력 " + (int) mob.hp(), NamedTextColor.WHITE));
                if (complete) tip.add(Weapons.line("완성! 보너스 적용 중", NamedTextColor.GREEN));
            }
            tip.add(Weapons.line("출현: " + where(mob), NamedTextColor.GRAY));
            buttons.add(plugin.ui().button(label, tip, 200, this::open));
        }
        plugin.ui().show(p, Board.Art.CODEX, body, buttons, 2, null);
    }

    /** 이 몬스터가 나오는 사냥터·던전 이름들 */
    private String where(MobDef mob) {
        var names = new ArrayList<String>();
        for (var f : cfg().fields().values()) {
            if (f.spawns().stream().anyMatch(sp -> sp.mob().equals(mob.id()))) names.add(f.name());
        }
        for (var d : cfg().dungeons().values()) {
            boolean in = d.boss().equals(mob.id()) || d.waves().stream().flatMap(List::stream).anyMatch(w -> w.mob().equals(mob.id()));
            if (!in) {
                var boss = cfg().mobs().get(d.boss());
                in = boss != null && boss.boss() != null && mob.id().equals(boss.boss().summonMob());
            }
            if (in) names.add(d.name());
        }
        for (var b : cfg().fieldBosses().bosses().values()) if (b.mob().equals(mob.id())) names.add(plugin.continent().places.get(b.place()).name());
        return names.isEmpty() ? "알 수 없음" : String.join(", ", names);
    }

    /** 던전 기믹의 물건(움직이지 않는 것)은 도감에 넣지 않는다 */
    java.util.List<DungeonConfig.MobDef> listed() { return cfg().mobs().values().stream().filter(m -> m.speed() > 0).toList(); }
}
