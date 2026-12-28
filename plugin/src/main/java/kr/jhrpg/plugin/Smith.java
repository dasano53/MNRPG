package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import kr.jhrpg.core.Enhancement;
import kr.jhrpg.core.Hammering;
import kr.jhrpg.plugin.Jobs.Job;
import kr.jhrpg.plugin.Rolls.Kind;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;
import static kr.jhrpg.plugin.Weapons.line;

/**
 * 대장간 (/대장간): 세공, 각인, 혈월 무기 각성, 분해와 대장장이 의뢰.
 * - 대장장이 레벨이 높으면 강화 성공률이 오르고 세공·각인 품질이 좋아진다.
 * - 의뢰: 곁의 대장장이가 망치질(숫자 키 순서대로 누르기)을 하면, 잠시 동안 맡긴 사람의 강화·세공에 그 대장장이의 솜씨가 붙는다.
 *   장비는 맡긴 사람의 손을 떠나지 않으므로 잃어버리거나 가로챌 수 없다. 수고비는 망치질이 끝날 때 건네진다.
 */
@SuppressWarnings("UnstableApiUsage")
public final class Smith implements Listener, CommandExecutor {
    /** 숫자 하나에 주는 시간(틱). 첫 숫자는 준비 시간을 더 준다 */
    private static final int KEYS = 6, KEY_TICKS = 32, READY_TICKS = 60;

    /** 맡긴 사람이 받고 있는 도움. level: 대장장이 레벨, power: 망치질 배율 */
    private record Help(UUID smith, int level, double power, long until) {}

    private static final class Session {
        final UUID customer;
        final long fee;
        final Hammering hammering;
        final boolean[] ok = new boolean[KEYS];
        int index, left = READY_TICKS;
        ScheduledTask task;

        Session(UUID customer, long fee, Hammering hammering) {
            this.customer = customer;
            this.fee = fee;
            this.hammering = hammering;
        }

        int hits() {
            int n = 0;
            for (var b : ok) if (b) n++;
            return n;
        }
    }

    private final JhRpgPlugin plugin;
    private final Map<UUID, Help> helps = new HashMap<>();
    /** 망치질 중인 대장장이 */
    private final Map<UUID, Session> sessions = new HashMap<>();

    Smith(JhRpgPlugin plugin) { this.plugin = plugin; }

    private RpgConfig.Smithing cfg() { return plugin.config().smithing(); }

    // ── 솜씨 ──

    /** 지금 받고 있는 도움. 대장장이가 멀어지거나 나가면 null */
    private Help help(Player p) {
        var h = helps.get(p.getUniqueId());
        if (h == null) return null;
        var smith = plugin.getServer().getPlayer(h.smith);
        if (h.until <= System.currentTimeMillis() || smith == null) {
            helps.remove(p.getUniqueId());
            return null;
        }
        return near(p, smith) ? h : null;
    }

    private boolean near(Player a, Player b) {
        return a.getWorld().equals(b.getWorld()) && a.getLocation().distance(b.getLocation()) <= cfg().helpRange();
    }

    /** 자기 솜씨와 돕는 대장장이의 솜씨 가운데 나은 쪽, 레벨 단위 (Lv.1 = 0) */
    private double skill(Player p) {
        var h = help(p);
        double own = plugin.jobs().skill(p, Job.SMITH) - 1;
        return h == null ? own : Math.max(own, (h.level - 1) * h.power);
    }

    /** 세공·각인 품질에 쓰는 솜씨 0~1 */
    double luck(Player p) { return skill(p) / plugin.jobsConfig().levelCap(); }

    /** 이 사람의 제작에 솜씨를 보태는 대장장이(승급한 광부): 자기 자신이나 지금 돕는 사람, 없으면 null */
    Player master(Player p) {
        if (plugin.careers().smithLevels(p) > 0) return p;
        var h = help(p);
        var smith = h == null ? null : plugin.getServer().getPlayer(h.smith);
        return smith != null && plugin.careers().smithLevels(smith) > 0 ? smith : null;
    }

    /** 제작 창에 보일 한 줄 */
    Component craftLine(Player p) {
        var master = master(p);
        return master == null ? line("대장장이가 만들거나 도우면 좋은 세공 옵션이 붙습니다.", NamedTextColor.GRAY)
                : line((master == p ? "내" : master.getName() + "의") + " 솜씨로 좋은 세공 옵션이 붙습니다.", NamedTextColor.AQUA);
    }

    double successBonus(Player p) { return cfg().successPerLevel() * skill(p); }

    /** 이 사람이 강화할 때의 규칙 (대장장이 솜씨만큼 성공률이 오른다) */
    Enhancement.Rules rules(Player p) { return plugin.config().enhancement().boosted(successBonus(p)); }

    /** 대장일을 했다. 도움을 받았으면 도운 대장장이가 두 배로 배운다 */
    void worked(Player p, int exp) {
        var h = help(p);
        var smith = h == null ? null : plugin.getServer().getPlayer(h.smith);
        if (smith != null) plugin.jobs().addExp(smith, Job.SMITH, exp * 2);
        else plugin.jobs().addExp(p, Job.SMITH, exp);
    }

    /** 강화 창에 보일 솜씨 한 줄, 보탬이 없으면 null */
    Component bonusLine(Player p) {
        double bonus = successBonus(p);
        if (bonus <= 0) return null;
        var h = help(p);
        var smith = h == null ? null : plugin.getServer().getPlayer(h.smith);
        return line("대장장이 솜씨  성공률 +" + Weapons.num(bonus * 100) + "%p" + (smith == null ? ""
                : "  (" + smith.getName() + " · " + (h.until - System.currentTimeMillis()) / 1000 + "초 남음)"), NamedTextColor.AQUA);
    }

    // ── 대장간 창 ──

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    private boolean workable(ItemStack item) { return plugin.weapons().of(item) != null || plugin.gear().of(item) != null; }

    /** 분해하면 나오는 세공석 수. 분해할 수 없는 장비면 0 */
    private int salvage(ItemStack item) {
        var gear = plugin.gear().of(item);
        var tier = plugin.weapons().of(item) != null ? plugin.weapons().tier(item) : gear == null ? null : gear.tier();
        return tier == null ? 0 : cfg().salvage().getOrDefault(tier.id(), 0);
    }

    public void open(Player p) {
        var item = p.getInventory().getItemInMainHand();
        int level = plugin.jobs().level(p, Job.SMITH);
        var buttons = new ArrayList<ActionButton>();
        if (!workable(item)) {
            buttons.add(commissionButton());
            plugin.ui().show(p, Board.Art.FORGE, List.of(Ui.text(
                    line("대장장이 Lv." + level + "  " + plugin.jobs().progress(p, Job.SMITH), NamedTextColor.YELLOW),
                    line("세공·각인·분해할 장비를 주 손에 들고 다시 열어 주세요.", NamedTextColor.WHITE))), buttons, 1, null);
            return;
        }
        var info = new ArrayList<Component>();
        for (var kind : Kind.values()) {
            var lines = plugin.rolls().lines(item, kind);
            if (lines.isEmpty()) info.add(line(kind.display + "  없음", NamedTextColor.GRAY));
            else info.addAll(lines);
        }
        var bonus = bonusLine(p);
        if (bonus != null) info.add(bonus);
        for (var kind : Kind.values()) {
            boolean can = blocked(p, item, kind) == null;
            boolean first = plugin.rolls().get(item, kind).isEmpty();
            buttons.add(plugin.ui().button(line(kind.display + (first ? " 하기" : " 다시 하기"), can ? NamedTextColor.YELLOW : NamedTextColor.GRAY),
                    tip(p, item, kind), 134, pl -> roll(pl, kind)));
        }
        if (plugin.weapons().of(item) != null && plugin.weapons().tier(item).craft() && plugin.gearConfig().awakening().max() > 0) {
            var cost = plugin.weapons().awakenCost(item);
            boolean can = cost != null && plugin.weapons().missing(p, cost) == null;
            buttons.add(plugin.ui().button(line("각성" + (cost == null ? " 완료" : " " + (plugin.weapons().awakened(item) + 1) + "단계"), can ? AWAKEN : NamedTextColor.GRAY),
                    awakenTip(p, item, cost), 134, this::awaken));
        }
        buttons.add(plugin.ui().button(line("계승", inheritBlocked(p) == null ? NamedTextColor.LIGHT_PURPLE : NamedTextColor.GRAY), inheritTip(p), 134, this::openInherit));
        int stones = salvage(item);
        buttons.add(plugin.ui().button(line("분해", stones > 0 ? NamedTextColor.RED : NamedTextColor.GRAY), List.of(
                stones > 0 ? line("장비를 부수고 세공석 " + stones + "개를 얻습니다.", NamedTextColor.WHITE)
                        : line("견습 등급 장비는 분해해도 나오는 것이 없습니다.", NamedTextColor.GRAY)), 134, this::askSalvage));
        buttons.add(commissionButton());
        plugin.ui().show(p, Board.Art.FORGE_ITEM, item, List.of(Ui.text(info)), List.of(), buttons, 2, plugin.enhanceGui()::open);
    }

    private ActionButton commissionButton() {
        return plugin.ui().button(line("대장장이에게 의뢰", NamedTextColor.AQUA), List.of(
                line("곁에 있는 대장장이에게 수고비를 주고 도움을 받습니다.", NamedTextColor.WHITE),
                line("장비는 내 손에 그대로 있습니다.", NamedTextColor.GRAY)), 134, this::openCommission);
    }

    /** 세공·각인을 할 수 없는 까닭, 할 수 있으면 null */
    private String blocked(Player p, ItemStack item, Kind kind) {
        if (kind == Kind.ENGRAVE && !engravable(item)) return "강화 옵션 하나를 끝까지(+" + plugin.config().enhancement().maxLevel() + ") 올린 장비에만 각인할 수 있습니다.";
        if (plugin.weapons().countParts(p, kind.stone) < 1) return stoneName(kind) + "이(가) 없습니다.";
        long gold = plugin.rolls().gold(item, kind);
        var profile = plugin.profiles().get(p);
        return profile == null || profile.gold() < gold ? "골드가 부족합니다. (필요 " + gold + "G)" : null;
    }

    private boolean engravable(ItemStack item) {
        int max = plugin.config().enhancement().maxLevel();
        for (int n : plugin.weapons().enhancement(item).nodes()) if (n >= max) return true;
        return false;
    }

    private String stoneName(Kind kind) { return plugin.gearConfig().parts().get(kind.stone).name(); }

    private List<Component> tip(Player p, ItemStack item, Kind kind) {
        var tip = new ArrayList<Component>();
        tip.add(line("옵션 " + plugin.rolls().rules(kind).lines() + "줄이 무작위로 붙습니다.", NamedTextColor.WHITE));
        tip.addAll(plugin.rolls().poolLines(item, kind));
        if (!plugin.rolls().get(item, kind).isEmpty()) tip.add(line("지금 붙은 " + kind.display + "은(는) 사라집니다.", NamedTextColor.RED));
        var part = plugin.gearConfig().parts().get(kind.stone);
        int have = plugin.weapons().countParts(p, kind.stone);
        tip.add(line(part.name() + " " + have + "/1  (" + part.from() + ")", have > 0 ? TextColor.color(part.color()) : NamedTextColor.RED));
        long gold = plugin.rolls().gold(item, kind);
        var profile = plugin.profiles().get(p);
        tip.add(line("비용 " + gold + "G", profile != null && profile.gold() >= gold ? NamedTextColor.GOLD : NamedTextColor.RED));
        if (kind == Kind.REFINE) tip.add(line("같은 장비를 거듭 세공할수록 비싸집니다.", NamedTextColor.GRAY));
        if (kind == Kind.ENGRAVE && !engravable(item)) tip.add(line(blocked(p, item, kind), NamedTextColor.RED));
        return tip;
    }

    private void fail(Player p, String why) {
        p.sendMessage(line(why, NamedTextColor.RED));
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.8f, 0.5f);
    }

    /** 누른 순간 손에 든 장비로 다시 확인하고 옵션을 새로 붙인다 */
    private void roll(Player p, Kind kind) {
        var held = p.getInventory().getItemInMainHand();
        if (!workable(held)) {
            open(p);
            return;
        }
        var why = blocked(p, held, kind);
        if (why != null) {
            fail(p, why);
            open(p);
            return;
        }
        if (!Weapons.single(p)) return;
        var item = p.getInventory().getItemInMainHand();
        long gold = plugin.rolls().gold(item, kind);
        plugin.weapons().takeParts(p, Map.of(kind.stone, 1));
        plugin.profiles().get(p).spendGold(gold);
        plugin.rolls().reroll(item, kind, luck(p), ThreadLocalRandom.current());
        p.getInventory().setItemInMainHand(item);
        worked(p, kind == Kind.REFINE ? 10 : 50);
        if (kind == Kind.REFINE) plugin.quests().progress(p, QuestConfig.Type.REFINE, null, 1);
        boolean great = plugin.rolls().get(item, kind).stream().anyMatch(r -> r.grade() == RpgConfig.Grade.LEGENDARY);
        p.playSound(p.getLocation(), Sound.BLOCK_GRINDSTONE_USE, 0.8f, 1.2f);
        p.playSound(p.getLocation(), great ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.9f, 1.2f);
        plugin.sprites().play(p.getLocation().add(0, p.getHeight() + 0.8, 0), "item-upgrade", great ? 2 : 1.2, 1, null);
        var again = blocked(p, item, kind);
        plugin.ui().show(p, Board.Art.FORGE_SUCCESS, item, List.of(Ui.text(plugin.rolls().lines(item, kind))), List.of(), List.of(
                plugin.ui().button(line(kind.display + " 다시 하기", again == null ? NamedTextColor.YELLOW : NamedTextColor.GRAY), tip(p, item, kind), 150, pl -> roll(pl, kind)),
                plugin.ui().button("대장간으로", NamedTextColor.WHITE, 150, this::open)), 2, null);
    }

    // ── 각성 ──

    private static final TextColor AWAKEN = TextColor.color(0xFFC44A);

    private List<Component> awakenTip(Player p, ItemStack item, GearConfig.Tier cost) {
        if (cost == null) return List.of(line("끝까지 각성한 무기입니다.", AWAKEN));
        int now = plugin.weapons().awakened(item);
        double base = plugin.config().weapons().get(plugin.weapons().of(item)).damage();
        var tip = new ArrayList<Component>();
        tip.add(line(String.format("공격력 %.1f ▶ %.1f", base * plugin.weapons().power(cost, now), base * plugin.weapons().power(cost, now + 1)), NamedTextColor.GREEN));
        tip.addAll(plugin.weapons().costLines(p, cost));
        for (var id : cost.cost().keySet()) tip.add(line("얻는 곳: " + plugin.gearConfig().parts().get(id).from(), NamedTextColor.GRAY));
        tip.add(line("반드시 성공하고, 강화·세공·각인은 그대로 남습니다.", NamedTextColor.GRAY));
        return tip;
    }

    /** 누른 순간 손에 든 무기로 다시 확인하고 한 단계 각성한다 */
    private void awaken(Player p) {
        var cost = plugin.weapons().awakenCost(p.getInventory().getItemInMainHand());
        var why = cost == null ? "더 각성할 수 없는 장비입니다." : plugin.weapons().missing(p, cost);
        if (why != null) {
            fail(p, why);
            open(p);
            return;
        }
        if (!Weapons.single(p)) return;
        plugin.weapons().pay(p, cost);
        var item = p.getInventory().getItemInMainHand();
        plugin.weapons().awaken(item);
        p.getInventory().setItemInMainHand(item);
        worked(p, 100);
        int level = plugin.weapons().awakened(item);
        plugin.quests().progress(p, QuestConfig.Type.AWAKEN, null, 1);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.6f, 1.4f);
        p.getWorld().playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 0.8f);
        plugin.sprites().play(p.getLocation().add(0, p.getHeight() + 0.8, 0), "item-upgrade", 3, 1, null);
        var name = plugin.weapons().tier(item).weaponName(plugin.weapons().of(item));
        plugin.getServer().broadcast(plugin.config().message("weapon-awakened", ph("player", p.getName()), ph("weapon", name), ph("level", level)));
        plugin.ui().show(p, Board.Art.FORGE_SUCCESS, item, List.of(Ui.text(line(name + " 각성 " + level + "단계!", AWAKEN),
                line("공격력 +" + Weapons.num(plugin.gearConfig().awakening().power() * level * 100) + "%", NamedTextColor.WHITE))), List.of(), List.of(
                plugin.ui().button("대장간으로", NamedTextColor.WHITE, 150, this::open)), 1, null);
    }

    // ── 계승: 가방에 있는 장비의 강화와 세공을 손에 든 장비로 옮긴다. 각인은 옮기지 않는다 ──

    private String inheritBlocked(Player p) {
        if (master(p) == null) return "대장장이(승급한 광부)이거나 대장장이의 도움을 받는 동안에만 할 수 있습니다.";
        if (plugin.weapons().countParts(p, GearConfig.INHERIT_STONE) < 1) return plugin.gearConfig().parts().get(GearConfig.INHERIT_STONE).name() + "이 없습니다.";
        var profile = plugin.profiles().get(p);
        return profile == null || profile.gold() < cfg().inheritGold() ? "골드가 부족합니다. (필요 " + cfg().inheritGold() + "G)" : null;
    }

    private List<Component> inheritTip(Player p) {
        var part = plugin.gearConfig().parts().get(GearConfig.INHERIT_STONE);
        int have = plugin.weapons().countParts(p, GearConfig.INHERIT_STONE);
        var profile = plugin.profiles().get(p);
        return List.of(line("가방에 있는 장비의 강화와 세공을 손에 든 장비로 옮깁니다.", NamedTextColor.WHITE),
                line("각인은 옮겨지지 않습니다. 무기는 무기끼리, 방어구는 방어구끼리, 장신구는 장신구끼리.", NamedTextColor.GRAY),
                line(part.name() + " " + have + "/1  (" + part.from() + ")", have > 0 ? TextColor.color(part.color()) : NamedTextColor.RED),
                line("비용 " + cfg().inheritGold() + "G", profile != null && profile.gold() >= cfg().inheritGold() ? NamedTextColor.GOLD : NamedTextColor.RED),
                line("대장장이만 할 수 있습니다 (도움을 받아도 됩니다)", master(p) != null ? NamedTextColor.GREEN : NamedTextColor.RED));
    }

    /** 무기 0, 방어구 1, 장신구 2, 장비가 아니면 -1 */
    private int family(ItemStack item) {
        if (plugin.weapons().of(item) != null) return 0;
        var gear = plugin.gear().of(item);
        return gear == null ? -1 : gear.slot().accessory() ? 2 : 1;
    }

    private boolean tuned(ItemStack item) { return Weapons.total(plugin.weapons().enhancement(item)) > 0 || !plugin.rolls().get(item, Kind.REFINE).isEmpty(); }

    private void openInherit(Player p) {
        var target = p.getInventory().getItemInMainHand();
        var why = !workable(target) ? "옮겨 받을 장비를 주 손에 들어 주세요." : inheritBlocked(p);
        if (why != null) {
            fail(p, why);
            open(p);
            return;
        }
        var buttons = new ArrayList<ActionButton>();
        var bag = p.getInventory().getStorageContents();
        for (int i = 0; i < bag.length; i++) {
            var item = bag[i];
            if (i == p.getInventory().getHeldItemSlot() || item == null || item.isEmpty() || item.getAmount() != 1 || family(item) != family(target) || !tuned(item)) continue;
            int slot = i;
            var shown = item.clone();
            var to = target.asOne();
            buttons.add(plugin.ui().button(item.getItemMeta().displayName(), item.getItemMeta().lore(), 200, pl -> askInherit(pl, slot, shown, to)));
        }
        plugin.ui().show(p, Board.Art.FORGE_ITEM, target, List.of(Ui.text(buttons.isEmpty()
                ? line("가방에 강화하거나 세공한 같은 종류의 장비가 없습니다.", NamedTextColor.GRAY)
                : line("강화와 세공을 넘겨줄 장비를 고르세요.", NamedTextColor.WHITE))), List.of(), buttons, 1, this::open);
    }

    private void askInherit(Player p, int slot, ItemStack from, ItemStack to) {
        var body = new ArrayList<Component>();
        body.add(Component.empty().append(from.getItemMeta().displayName()).append(line("  ▶  ", NamedTextColor.GRAY)).append(to.getItemMeta().displayName()));
        body.add(line("넘겨준 장비의 강화와 세공은 처음으로 돌아갑니다. 되돌릴 수 없습니다.", NamedTextColor.GRAY));
        if (tuned(to)) body.add(line("받는 장비에 있던 강화와 세공은 사라집니다!", NamedTextColor.RED));
        plugin.ui().confirm(p, Board.Art.FORGE, List.of(Ui.text(body)), line("계승하기", NamedTextColor.LIGHT_PURPLE), pl -> inherit(pl, slot, from, to),
                line("그만두기", NamedTextColor.WHITE), this::open);
    }

    /** 창을 연 뒤에 가방이 바뀌었을 수 있으니 두 장비와 값을 다시 확인한다 */
    private void inherit(Player p, int slot, ItemStack from, ItemStack to) {
        var inv = p.getInventory();
        var source = inv.getItem(slot);
        if (slot == inv.getHeldItemSlot() || source == null || !source.equals(from) || !inv.getItemInMainHand().isSimilar(to)) {
            fail(p, "장비가 바뀌어 계승하지 않았습니다.");
            return;
        }
        var why = inheritBlocked(p);
        if (why != null) {
            fail(p, why);
            return;
        }
        if (!Weapons.single(p)) return;
        var target = inv.getItemInMainHand();
        plugin.weapons().takeParts(p, Map.of(GearConfig.INHERIT_STONE, 1));
        plugin.profiles().get(p).spendGold(cfg().inheritGold());
        plugin.rolls().moveRefine(source, target);
        plugin.weapons().setEnhancement(target, plugin.weapons().enhancement(source));
        plugin.weapons().setEnhancement(source, new Enhancement(plugin.config().enhancement()));
        inv.setItem(slot, source);
        inv.setItemInMainHand(target);
        worked(p, 60);
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1, 0.8f);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.1f);
        plugin.sprites().play(p.getLocation().add(0, p.getHeight() + 0.8, 0), "item-upgrade", 2, 1, null);
        plugin.ui().show(p, Board.Art.FORGE_SUCCESS, target, List.of(Ui.text(line("강화와 세공을 이어받았습니다!", NamedTextColor.LIGHT_PURPLE))), List.of(), List.of(
                plugin.ui().button("대장간으로", NamedTextColor.WHITE, 150, this::open)), 1, null);
    }

    // ── 분해 ──

    private void askSalvage(Player p) {
        var item = p.getInventory().getItemInMainHand().asOne();
        int stones = salvage(item);
        if (stones == 0) {
            open(p);
            return;
        }
        var body = new ArrayList<Component>();
        body.add(Component.empty().append(item.getItemMeta().displayName()).append(line(" 을(를) 부숩니다.", NamedTextColor.WHITE)));
        body.add(line("세공석 " + stones + "개를 얻습니다. 되돌릴 수 없습니다.", NamedTextColor.GRAY));
        if (plugin.weapons().awakened(item) > 0) body.add(line("각성한 무기입니다! 심장은 돌아오지 않습니다.", NamedTextColor.RED));
        if (Weapons.total(plugin.weapons().enhancement(item)) > 0 || !plugin.rolls().get(item, Kind.REFINE).isEmpty())
            body.add(line("강화하거나 세공한 장비입니다!", NamedTextColor.RED));
        plugin.ui().confirm(p, Board.Art.FORGE, List.of(Ui.text(body)), line("분해하기", NamedTextColor.RED), pl -> salvageHeld(pl, item),
                line("그만두기", NamedTextColor.WHITE), this::open);
    }

    private void salvageHeld(Player p, ItemStack shown) {
        var held = p.getInventory().getItemInMainHand();
        if (!held.isSimilar(shown)) {
            fail(p, "손에 든 장비가 바뀌어 분해하지 않았습니다.");
            return;
        }
        int stones = salvage(held);
        p.getInventory().setItemInMainHand(held.getAmount() > 1 ? held.asQuantity(held.getAmount() - 1) : null);
        Jobs.give(p, plugin.weapons().part(plugin.gearConfig().parts().get(Kind.REFINE.stone), stones));
        worked(p, 5 * stones);
        p.sendMessage(line("분해해서 세공석 " + stones + "개를 얻었습니다.", NamedTextColor.GREEN));
        p.playSound(p.getLocation(), Sound.BLOCK_ANVIL_DESTROY, 0.6f, 1.2f);
        p.getWorld().spawnParticle(Particle.CRIT, p.getLocation().add(0, 1, 0), 20, 0.4, 0.4, 0.4, 0.1);
    }

    // ── 의뢰 ──

    void openCommission(Player p) {
        var near = p.getWorld().getPlayers().stream().filter(o -> o != p && !o.isDead() && p.canSee(o) && near(p, o))
                .sorted(java.util.Comparator.comparingInt((Player o) -> -plugin.jobs().level(o, Job.SMITH))).limit(6).toList();
        if (near.isEmpty()) {
            plugin.ui().show(p, Board.Art.FORGE, List.of(Ui.text(
                    line("가까이에 있는 사람이 없습니다.", NamedTextColor.WHITE),
                    line("대장장이 곁(" + (int) cfg().helpRange() + "칸 안)에서 다시 열어 주세요.", NamedTextColor.GRAY))), List.of(), 1, this::open);
            return;
        }
        var buttons = near.stream().map(o -> {
            int level = plugin.jobs().level(o, Job.SMITH);
            double perfect = cfg().successPerLevel() * (plugin.jobs().skill(o, Job.SMITH) - 1) * 100;
            boolean master = plugin.careers().smithLevels(o) > 0;
            return plugin.ui().button(line(o.getName() + (master ? "  대장장이" : "") + "  Lv." + level, NamedTextColor.YELLOW), List.of(
                    line("강화 성공률 +" + Weapons.num(perfect * 0.5) + " ~ " + Weapons.num(perfect * 1.2) + "%p", NamedTextColor.GREEN),
                    line("세공·각인 품질도 좋아집니다.", NamedTextColor.WHITE),
                    line(master ? "제작한 장비에 좋은 세공 옵션이 붙습니다." : "승급한 대장장이가 아니라 제작에는 보탬이 없습니다.", master ? NamedTextColor.AQUA : NamedTextColor.GRAY)), 150, (pl, view) -> ask(pl, o.getUniqueId(), view.getText("fee")));
        }).toList();
        plugin.ui().show(p, Board.Art.FORGE, null, List.of(Ui.text(
                        line("맡길 사람을 고르세요. 망치질이 끝나면 " + cfg().helpSeconds() / 60 + "분 동안 도움을 받습니다.", NamedTextColor.WHITE),
                        line("장비와 재료는 그대로 내가 가지고, 수고비만 건네집니다.", NamedTextColor.GRAY))),
                List.of(DialogInput.text("fee", line("수고비 (G)", NamedTextColor.GOLD)).initial("0").maxLength(9).build()), buttons, 2, this::open);
    }

    private void ask(Player p, UUID smithId, String feeText) {
        long fee;
        try {
            fee = Long.parseLong(feeText == null || feeText.isBlank() ? "0" : feeText.strip());
        } catch (NumberFormatException e) {
            fee = -1;
        }
        var smith = plugin.getServer().getPlayer(smithId);
        var profile = plugin.profiles().get(p);
        if (fee < 0) fail(p, "수고비는 0 이상의 숫자로 적어 주세요.");
        else if (profile == null || profile.gold() < fee) fail(p, "수고비로 낼 골드가 부족합니다.");
        else if (smith == null || !near(p, smith)) fail(p, "그 사람이 가까이에 없습니다.");
        else if (sessions.containsKey(smithId)) fail(p, smith.getName() + " 님은 다른 장비를 두드리는 중입니다.");
        else {
            long agreed = fee;
            var id = p.getUniqueId();
            smith.sendMessage(line("[대장간] ", NamedTextColor.GOLD).append(line(p.getName(), NamedTextColor.WHITE))
                    .append(line(" 님이 대장일을 맡기려 합니다. 수고비 " + fee + "G  ", NamedTextColor.GRAY))
                    .append(line("[눌러서 수락]", NamedTextColor.GREEN).decorate(TextDecoration.UNDERLINED)
                            .clickEvent(ClickEvent.callback(a -> smith.getScheduler().run(plugin, t -> accept(smith, id, agreed), null),
                                    ClickCallback.Options.builder().uses(1).lifetime(Duration.ofSeconds(60)).build()))));
            smith.playSound(smith.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 1.2f);
            p.sendMessage(line("[대장간] " + smith.getName() + " 님에게 부탁했습니다. 1분 안에 수락하면 시작합니다.", NamedTextColor.GOLD));
        }
    }

    /** 대장장이가 수락했다: 망치질을 시작한다 */
    private void accept(Player smith, UUID customerId, long fee) {
        var customer = plugin.getServer().getPlayer(customerId);
        if (customer == null || !near(smith, customer)) {
            fail(smith, "맡긴 사람이 가까이에 없습니다.");
            return;
        }
        if (smith.isDead() || sessions.containsKey(smith.getUniqueId())) return;
        var s = new Session(customerId, fee, Hammering.of(KEYS, smith.getInventory().getHeldItemSlot() + 1, ThreadLocalRandom.current()));
        sessions.put(smith.getUniqueId(), s);
        smith.closeInventory();
        plugin.hud().notice(smith, line("화면에 나오는 숫자 키를 차례로 누르세요", NamedTextColor.YELLOW), 5);
        customer.sendMessage(line("[대장간] " + smith.getName() + " 님이 망치질을 시작합니다.", NamedTextColor.GOLD));
        s.task = smith.getScheduler().runAtFixedRate(plugin, t -> {
            if (s.left-- <= 0) strike(smith, s, 0);
            else if (s.left % 4 == 0) draw(smith, s);
        }, null, 1, 1);
    }

    private void draw(Player smith, Session s) {
        var row = Component.empty();
        for (int i = 0; i < KEYS; i++) {
            var color = i < s.index ? s.ok[i] ? NamedTextColor.GREEN : NamedTextColor.RED : i == s.index ? NamedTextColor.YELLOW : NamedTextColor.DARK_GRAY;
            row = row.append(line((i == s.index ? "[" + s.hammering.keys()[i] + "]" : " " + s.hammering.keys()[i] + " ") + " ", color));
        }
        int cells = Math.ceilDiv(Math.min(s.left, KEY_TICKS) * 10, KEY_TICKS);
        smith.showTitle(Title.title(line(String.valueOf(s.hammering.keys()[s.index]), NamedTextColor.GOLD).decorate(TextDecoration.BOLD),
                row, Title.Times.times(Duration.ZERO, Duration.ofMillis(500), Duration.ZERO)));
        smith.sendActionBar(Ui.bar(cells, 10, 10, NamedTextColor.GOLD, NamedTextColor.DARK_GRAY));
    }

    /** 숫자 키를 눌렀거나(key 1~9) 시간이 다 됐다(key 0) */
    private void strike(Player smith, Session s, int key) {
        boolean ok = key == s.hammering.keys()[s.index];
        s.ok[s.index++] = ok;
        smith.getWorld().playSound(smith.getLocation(), ok ? Sound.BLOCK_ANVIL_PLACE : Sound.BLOCK_ANVIL_LAND, 0.6f, ok ? 1.4f + s.index * 0.05f : 0.6f);
        if (ok) smith.getWorld().spawnParticle(Particle.LAVA, smith.getEyeLocation().add(smith.getLocation().getDirection()), 4);
        s.left = KEY_TICKS;
        if (s.index < KEYS) draw(smith, s);
        else finish(smith, s);
    }

    private void finish(Player smith, Session s) {
        stop(smith);
        var customer = plugin.getServer().getPlayer(s.customer);
        if (customer == null || !near(smith, customer)) {
            fail(smith, "맡긴 사람이 떠나 의뢰가 취소됐습니다.");
            return;
        }
        var from = plugin.profiles().get(customer);
        var to = plugin.profiles().get(smith);
        if (from == null || to == null || !from.spendGold(s.fee)) {
            fail(smith, "맡긴 사람의 골드가 모자라 의뢰가 취소됐습니다.");
            fail(customer, "수고비가 모자라 의뢰가 취소됐습니다.");
            return;
        }
        to.addGold(s.fee);
        int hits = s.hits();
        double power = s.hammering.power(hits);
        helps.put(s.customer, new Help(smith.getUniqueId(), plugin.jobs().skill(smith, Job.SMITH), power, System.currentTimeMillis() + cfg().helpSeconds() * 1000L));
        plugin.jobs().addExp(smith, Job.SMITH, 5 + hits * 2);
        var word = hits == KEYS ? "완벽한 망치질!" : hits >= 4 ? "좋은 망치질" : "서툰 망치질";
        smith.showTitle(Title.title(Component.empty(), line(word + "  (" + hits + "/" + KEYS + ")", hits == KEYS ? NamedTextColor.GOLD : NamedTextColor.WHITE),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(1500), Duration.ofMillis(300))));
        if (s.fee > 0) smith.sendMessage(line("[대장간] 수고비 " + s.fee + "G 를 받았습니다.", NamedTextColor.GOLD));
        customer.sendMessage(line("[대장간] " + smith.getName() + " 님의 " + word + " " + cfg().helpSeconds() / 60 + "분 동안 강화·세공·제작을 하세요.", NamedTextColor.GOLD));
        customer.playSound(customer.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1.3f);
        plugin.enhanceGui().open(customer);
    }

    private void stop(Player smith) {
        var s = sessions.remove(smith.getUniqueId());
        if (s != null && s.task != null) s.task.cancel();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onKey(PlayerItemHeldEvent e) {
        var s = sessions.get(e.getPlayer().getUniqueId());
        if (s == null) return;
        e.setCancelled(true); // 들고 있는 것은 바뀌지 않는다
        strike(e.getPlayer(), s, e.getNewSlot() + 1);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        stop(e.getPlayer());
        helps.remove(e.getPlayer().getUniqueId());
    }
}
