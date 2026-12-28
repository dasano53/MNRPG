package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import kr.jhrpg.core.Enhancement;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;
import static kr.jhrpg.plugin.Weapons.line;

/**
 * 강화기 (Dialog 창). 주 손에 든 장비를 강화한다.
 * 노드 버튼을 누르면 그 순간 손에 든 장비로 강화하고 창을 다시 연다. 아이템은 손에서 옮기지 않는다.
 * 보호권은 인벤토리에서 꺼내 쓴다 ("보호권 사용" 체크).
 */
@SuppressWarnings("UnstableApiUsage")
public final class EnhanceGui {
    private final JhRpgPlugin plugin;
    private final NamespacedKey scrollKey;

    public EnhanceGui(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.scrollKey = new NamespacedKey(plugin, "protect_scroll");
    }

    // ── 보호권 ──

    public ItemStack protectScroll(int amount) {
        var item = ItemStack.of(Material.PAPER, amount);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg:protect_scroll"));
        item.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        item.editPersistentDataContainer(pdc -> pdc.set(scrollKey, PersistentDataType.BOOLEAN, true));
        item.editMeta(meta -> {
            meta.displayName(line("장비 보호권", NamedTextColor.AQUA));
            meta.lore(Weapons.lines(NamedTextColor.GRAY, "인벤토리에 가지고 있으면", "파괴 위험이 있는 강화에서 1장 쓰고", "장비 파괴를 막는다."));
        });
        return item;
    }

    private boolean isScroll(ItemStack item) {
        return item != null && !item.isEmpty() && item.getPersistentDataContainer().has(scrollKey);
    }

    private int countScrolls(Player p) {
        int n = 0;
        for (var item : p.getInventory().getStorageContents()) if (isScroll(item)) n += item.getAmount();
        return n;
    }

    private boolean takeScroll(Player p) {
        var contents = p.getInventory().getStorageContents();
        for (var item : contents) {
            if (isScroll(item)) {
                item.setAmount(item.getAmount() - 1);
                p.getInventory().setStorageContents(contents);
                return true;
            }
        }
        return false;
    }

    private boolean enhanceable(ItemStack item) {
        return !plugin.weapons().nodes(item).isEmpty();
    }

    // ── 창 ──

    public void open(Player p) {
        var cfg = plugin.config();
        var rules = plugin.smith().rules(p);
        var item = p.getInventory().getItemInMainHand();
        if (!enhanceable(item)) {
            plugin.ui().show(p, Board.Art.FORGE, List.of(Ui.text(
                    line("강화할 무기·방어구·장신구·곡괭이·낚싯대를 주 손에 들고 다시 열어 주세요.", NamedTextColor.WHITE),
                    line("강화에는 골드만 듭니다. 보호권은 상점에서 살 수 있습니다.", NamedTextColor.GRAY))), craftButton(), 1, null);
            return;
        }
        var enh = plugin.weapons().enhancement(item);
        var profile = plugin.profiles().get(p);
        long gold = profile == null ? 0 : profile.gold();
        int scrolls = countScrolls(p);
        var defs = plugin.weapons().nodes(item);
        int nodes = Math.min(defs.size(), rules.nodes());

        var info = new ArrayList<Component>();
        for (int i = 0; i < nodes; i++) {
            int level = enh.node(i);
            info.add(line(defs.get(i).name() + " +" + level + "  ", NamedTextColor.GOLD)
                    .append(line(Weapons.stars(level, rules.maxLevel()), NamedTextColor.YELLOW)));
        }
        info.add(line("기회 " + enh.attemptsLeft() + "/" + rules.attempts(), enh.attemptsLeft() > 0 ? NamedTextColor.GREEN : NamedTextColor.RED)
                .append(line("  ·  " + gold + "G  ·  보호권 " + scrolls, NamedTextColor.WHITE)));
        var skill = plugin.smith().bonusLine(p);
        if (skill != null) info.add(skill);
        var body = List.of(Ui.text(info));

        var inputs = new ArrayList<DialogInput>();
        if (scrolls > 0) inputs.add(DialogInput.bool("scroll",
                line("파괴 위험 단계에서 보호권 1장 사용 (보유 " + scrolls + "장)", NamedTextColor.AQUA)).initial(true).build());

        var buttons = new ArrayList<ActionButton>();
        for (int i = 0; i < nodes; i++) {
            var def = defs.get(i);
            int level = enh.node(i);
            boolean max = level >= rules.maxLevel();
            boolean can = !max && enh.attemptsLeft() > 0;
            var tip = tip(p, item, i, scrolls > 0);
            boolean danger = can && level >= rules.destroyFrom() && scrolls == 0; // 보호권을 깜빡하고 누르지 않게 버튼에 바로 적는다
            var label = line(def.name() + " +" + level + (max ? " (최대)" : " ▶ +" + (level + 1)) + (danger ? " 파괴 위험" : ""),
                    danger ? NamedTextColor.RED : can ? NamedTextColor.YELLOW : NamedTextColor.GRAY);
            int node = i;
            buttons.add(plugin.ui().button(label, tip, 134, (pl, view) -> {
                enhance(pl, node, Boolean.TRUE.equals(view.getBoolean("scroll")));
            }));
        }
        var up = plugin.weapons().upgrade(item);
        if (up != null && !up.tier().craft()) {
            var missing = plugin.weapons().missing(p, up.tier());
            buttons.add(plugin.ui().button(line("승급 ▶ " + up.to(), missing == null ? TextColor.color(up.tier().color()) : NamedTextColor.GRAY),
                    promoteTip(p, up), 134, this::promote));
        }
        if (up != null) buttons.addAll(craftButton());
        buttons.add(plugin.ui().button(line("초기화", NamedTextColor.RED), List.of(
                line("강화를 모두 0 으로, 기회를 " + rules.attempts() + "번으로 되돌립니다.", NamedTextColor.WHITE),
                line("비용 " + cfg.enhanceResetCost() + "G", gold >= cfg.enhanceResetCost() ? NamedTextColor.GOLD : NamedTextColor.RED)), 134, this::askReset));
        if (plugin.tools().nodes(item).isEmpty()) buttons.add(plugin.ui().button(line("세공·각인·의뢰", NamedTextColor.AQUA), List.of(
                line("장비에 무작위 옵션을 붙이거나 분해합니다.", NamedTextColor.WHITE),
                line("대장장이에게 도움을 부탁할 수도 있습니다.", NamedTextColor.GRAY)), 134, plugin.smith()::open));
        plugin.ui().show(p, Board.Art.FORGE_ITEM, item, body, inputs, buttons, nodes, null);
    }

    // ── 초기화 ──

    private void askReset(Player p) {
        var item = p.getInventory().getItemInMainHand().asOne();
        long cost = plugin.config().enhanceResetCost();
        var profile = plugin.profiles().get(p);
        String why = !enhanceable(item) ? "강화할 장비를 주 손에 들어 주세요." : plugin.weapons().enhancement(item).attemptsLeft() == plugin.config().enhancement().attempts() ? "아직 강화하지 않은 장비입니다."
                : profile == null || profile.gold() < cost ? "골드가 부족합니다. (필요 " + cost + "G)" : null;
        if (why != null) {
            p.sendMessage(line(why, NamedTextColor.RED));
            sound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f);
            open(p);
            return;
        }
        plugin.ui().confirm(p, Board.Art.FORGE, List.of(Ui.text(Component.empty().append(item.effectiveName()).append(line(" 의 강화를 처음으로 되돌립니다.", NamedTextColor.WHITE)),
                line("지금까지 올린 단계가 모두 사라집니다! 비용 " + cost + "G", NamedTextColor.RED))), line("초기화", NamedTextColor.RED), pl -> reset(pl, item), line("그만두기", NamedTextColor.WHITE), this::open);
    }

    /** shown: 물어볼 때 손에 들고 있던 장비 */
    private void reset(Player p, ItemStack shown) {
        var profile = plugin.profiles().get(p);
        if (!p.getInventory().getItemInMainHand().isSimilar(shown)) {
            p.sendMessage(line("손에 든 장비가 바뀌어 초기화하지 않았습니다.", NamedTextColor.RED));
            return;
        }
        if (profile == null || !Weapons.single(p) || !profile.spendGold(plugin.config().enhanceResetCost())) return;
        var held = p.getInventory().getItemInMainHand();
        plugin.weapons().setEnhancement(held, new Enhancement(plugin.config().enhancement()));
        p.getInventory().setItemInMainHand(held);
        sound(p, Sound.BLOCK_GRINDSTONE_USE, 0.8f);
        open(p);
    }

    /** 최종 무기 제작 창으로 가는 버튼 (제작 등급이 있을 때만) */
    private List<ActionButton> craftButton() {
        var tier = plugin.craft().tier();
        return tier == null ? List.of() : List.of(plugin.ui().button(line(tier.name() + " 장비 제작", TextColor.color(tier.color())),
                List.of(line("보스 재료를 모아 최종 장비를 만듭니다.", NamedTextColor.GRAY)), 134, plugin.craft()::open));
    }

    // ── 승급 ──

    private List<Component> promoteTip(Player p, Weapons.Upgrade up) {
        var tip = new ArrayList<Component>(up.change());
        tip.add(line("강화 수치는 그대로, 강화 기회 +" + Weapons.PROMOTE_ATTEMPTS, NamedTextColor.WHITE));
        tip.add(line("반드시 성공합니다.", NamedTextColor.GRAY));
        tip.addAll(plugin.weapons().costLines(p, up.tier()));
        return tip;
    }

    /** 누른 순간 손에 든 장비를 다음 등급으로 올린다 */
    private void promote(Player p) {
        var up = plugin.weapons().upgrade(p.getInventory().getItemInMainHand());
        if (up == null || up.tier().craft()) {
            open(p);
            return;
        }
        var tier = up.tier();
        var missing = plugin.weapons().missing(p, tier);
        if (missing != null) {
            p.sendMessage(line(missing, NamedTextColor.RED));
            sound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f);
            open(p);
            return;
        }
        if (!Weapons.single(p)) return;
        plugin.weapons().pay(p, tier);
        plugin.smith().worked(p, 20);
        plugin.quests().progress(p, QuestConfig.Type.PROMOTE, tier.id(), 1);
        var item = p.getInventory().getItemInMainHand();
        item = up.apply().apply(item);
        p.getInventory().setItemInMainHand(item);
        sound(p, Sound.BLOCK_ANVIL_USE, 0.8f);
        sound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.2f);
        plugin.sprites().play(p.getLocation().add(0, p.getHeight() + 0.8, 0), "item-upgrade", 2, 1, null);
        plugin.ui().show(p, Board.Art.FORGE_SUCCESS, item, List.of(Ui.text(
                line(up.to() + " (으)로 승급했습니다!", TextColor.color(tier.color())),
                line("강화 기회 " + plugin.weapons().enhancement(item).attemptsLeft() + "/" + plugin.config().enhancement().attempts(), NamedTextColor.WHITE))),
                List.of(), List.of(plugin.ui().button("강화 창으로", NamedTextColor.WHITE, 150, this::open)), 1, null);
    }

    /** 노드 버튼 설명: 지금·다음 효과, 확률, 비용 */
    private List<Component> tip(Player p, ItemStack item, int node, boolean scroll) {
        var cfg = plugin.config();
        var rules = plugin.smith().rules(p);
        var def = plugin.weapons().nodes(item).get(node);
        int level = plugin.weapons().enhancement(item).node(node);
        var profile = plugin.profiles().get(p);
        var tip = new ArrayList<Component>();
        tip.add(line("현재 " + plugin.weapons().nodeText(item, def, level), NamedTextColor.WHITE));
        if (level >= rules.maxLevel()) {
            tip.add(line("최대 단계입니다.", NamedTextColor.GOLD));
            return tip;
        }
        tip.add(line("다음 " + plugin.weapons().nodeText(item, def, level + 1), NamedTextColor.GRAY));
        tip.add(line(String.format("성공 확률 %.0f%%", rules.successAt(level) * 100), NamedTextColor.GREEN));
        tip.add(line("실패하면 기회와 골드만 사라집니다.", NamedTextColor.GRAY));
        if (level >= rules.destroyFrom()) tip.add(line(scroll ? "보호권으로 파괴를 막을 수 있음"
                : String.format("실패 시 파괴 확률 %.0f%% — 보호권 없음!", rules.destroyChance() * 100),
                scroll ? NamedTextColor.AQUA : NamedTextColor.RED));
        long cost = cfg.enhanceCost(level);
        tip.add(line("비용 " + cost + "G", profile != null && profile.gold() >= cost ? NamedTextColor.GOLD : NamedTextColor.RED));
        return tip;
    }

    /** 강화하고 결과 창을 띄운다. 강화하지 못했으면 강화 창으로 돌아간다. */
    private void enhance(Player p, int node, boolean wantScroll) {
        var before = p.getInventory().getItemInMainHand().asOne();
        var result = attempt(p, node, wantScroll);
        if (result == null) {
            open(p);
            return;
        }
        var cfg = plugin.config();
        var rules = plugin.smith().rules(p);
        var def = plugin.weapons().nodes(before).get(node);
        int old = plugin.weapons().enhancement(before).node(node);
        var name = before.effectiveName();
        if (result == Enhancement.Result.DESTROYED) {
            plugin.ui().show(p, Board.Art.FORGE_BREAK, List.of(Ui.text(
                    Component.empty().append(name).append(line(" 이(가) 부서졌습니다.", NamedTextColor.RED)),
                    line("보호권이 있으면 파괴를 막을 수 있습니다.", NamedTextColor.GRAY))), List.of(), 1, null);
            return;
        }
        var item = p.getInventory().getItemInMainHand();
        var enh = plugin.weapons().enhancement(item);
        int level = enh.node(node);
        boolean ok = result == Enhancement.Result.SUCCESS;
        var body = List.of(Ui.text(
                ok ? line(def.name() + " +" + old + " ▶ +" + level, NamedTextColor.GOLD)
                        : line(def.name() + " +" + level + " 유지", NamedTextColor.GRAY),
                line(Weapons.stars(level, rules.maxLevel()), NamedTextColor.YELLOW),
                ok ? line(plugin.weapons().nodeText(item, def, old) + " ▶ " + plugin.weapons().nodeText(item, def, level), NamedTextColor.GREEN)
                        : line("골드와 기회만 사라졌습니다.", NamedTextColor.GRAY),
                line("남은 기회 " + enh.attemptsLeft() + "/" + rules.attempts(), enh.attemptsLeft() > 0 ? NamedTextColor.WHITE : NamedTextColor.RED)));
        var buttons = new ArrayList<ActionButton>();
        if (level < rules.maxLevel() && enh.attemptsLeft() > 0) {
            boolean scroll = wantScroll && countScrolls(p) > 0;
            boolean danger = level >= rules.destroyFrom() && !scroll;
            buttons.add(plugin.ui().button(line(String.format("한 번 더  %.0f%%", rules.successAt(level) * 100) + (danger ? " (파괴 위험)" : ""),
                    danger ? NamedTextColor.RED : NamedTextColor.YELLOW), tip(p, item, node, scroll), 150, pl -> enhance(pl, node, wantScroll)));
        }
        buttons.add(plugin.ui().button("강화 창으로", NamedTextColor.WHITE, 150, this::open));
        plugin.ui().show(p, ok ? Board.Art.FORGE_SUCCESS : Board.Art.FORGE_FAIL, item, body, List.of(), buttons, buttons.size(), null);
    }

    /** 골드를 쓰고 강화한다. 조건이 모자라 시도하지 못했으면 null. */
    private Enhancement.Result attempt(Player p, int node, boolean wantScroll) {
        var cfg = plugin.config();
        var rules = plugin.smith().rules(p);
        var item = p.getInventory().getItemInMainHand();
        if (!enhanceable(item)) {
            p.sendMessage(cfg.message("enhance-no-weapon"));
            sound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f);
            return null;
        }
        if (!Weapons.single(p)) return null;
        item = p.getInventory().getItemInMainHand();
        Enhancement enh = plugin.weapons().enhancement(item);
        int level = enh.node(node);
        if (enh.attemptsLeft() <= 0 || level >= rules.maxLevel()) {
            sound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f);
            return null;
        }
        long cost = cfg.enhanceCost(level);
        var profile = plugin.profiles().get(p);
        if (profile == null || profile.gold() < cost) {
            p.sendMessage(cfg.message("enhance-no-gold", ph("cost", cost)));
            sound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f);
            return null;
        }
        boolean useScroll = level >= rules.destroyFrom() && wantScroll && takeScroll(p);
        profile.spendGold(cost);

        var result = enh.attempt(node, useScroll, rules, ThreadLocalRandom.current());
        plugin.smith().worked(p, 4 + 2 * level);
        plugin.quests().progress(p, QuestConfig.Type.ENHANCE, null, 1);
        var nodeName = plugin.weapons().nodes(item).get(node).name();
        switch (result) {
            case SUCCESS -> {
                plugin.weapons().setEnhancement(item, enh);
                p.getInventory().setItemInMainHand(item);
                p.sendMessage(cfg.message("enhance-success", ph("node", nodeName), ph("level", enh.node(node))));
                sound(p, Sound.BLOCK_ANVIL_USE, 1.3f);
                sound(p, Sound.ENTITY_PLAYER_LEVELUP, 1.6f);
                plugin.sprites().play(p.getLocation().add(0, p.getHeight() + 0.8, 0), "item-upgrade", 1.4, 1, null);
            }
            case FAIL -> {
                plugin.weapons().setEnhancement(item, enh);
                p.getInventory().setItemInMainHand(item);
                p.sendMessage(cfg.message("enhance-fail", ph("node", nodeName), ph("level", enh.node(node))));
                if (useScroll) p.sendMessage(cfg.message("enhance-protected"));
                sound(p, Sound.BLOCK_ANVIL_LAND, 0.7f);
            }
            case DESTROYED -> {
                p.getInventory().setItemInMainHand(null);
                p.sendMessage(cfg.message("enhance-destroyed"));
                sound(p, Sound.ENTITY_ITEM_BREAK, 0.6f);
            }
            default -> { }
        }
        return result;
    }

    private static void sound(Player p, Sound sound, float pitch) {
        p.playSound(p.getLocation(), sound, 0.8f, pitch);
    }
}
