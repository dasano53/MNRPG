package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import kr.jhrpg.core.Enhancement;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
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
        return plugin.weapons().of(item) != null || plugin.gear().of(item) != null;
    }

    /** 무기는 무기 노드, 방어구·장신구는 장비 노드 */
    private List<RpgConfig.NodeDef> effects(ItemStack item) {
        var cfg = plugin.config();
        return item != null && plugin.gear().of(item) != null ? cfg.gearNodeEffects() : cfg.nodeEffects();
    }

    // ── 창 ──

    public void open(Player p) {
        var cfg = plugin.config();
        var rules = cfg.enhancement();
        var item = p.getInventory().getItemInMainHand();
        if (!enhanceable(item)) {
            plugin.ui().show(p, Board.Art.FORGE, List.of(Ui.text(
                    line("강화할 무기·방어구·장신구를 주 손에 들고 다시 열어 주세요.", NamedTextColor.WHITE),
                    line("강화석은 채광·낚시(/직업), 보호권은 상점에서 얻을 수 있습니다.", NamedTextColor.GRAY))), List.of(), 1, null);
            return;
        }
        var enh = plugin.weapons().enhancement(item);
        var profile = plugin.profiles().get(p);
        long gold = profile == null ? 0 : profile.gold();
        int stones = plugin.jobs().countStones(p);
        int scrolls = countScrolls(p);
        var defs = effects(item);
        int nodes = Math.min(defs.size(), rules.nodes());

        var nodeLines = new ArrayList<Component>();
        for (int i = 0; i < nodes; i++) {
            var def = defs.get(i);
            int level = enh.node(i);
            nodeLines.add(line(def.name() + " +" + level + "  ", NamedTextColor.GOLD)
                    .append(line(Weapons.stars(level, rules.maxLevel()), NamedTextColor.YELLOW)));
        }
        nodeLines.add(line("남은 강화 기회 " + enh.attemptsLeft() + "/" + rules.attempts(),
                enh.attemptsLeft() > 0 ? NamedTextColor.GREEN : NamedTextColor.RED));

        var body = new ArrayList<DialogBody>();
        body.add(Ui.text(nodeLines));
        body.add(Ui.text(
                line("보유  " + gold + "G   강화석 " + stones + "개   보호권 " + scrolls + "장", NamedTextColor.WHITE),
                line("성공: 노드 +1   실패: 기회와 재료만 소모", NamedTextColor.GRAY),
                line("노드마다 최대 +" + rules.maxLevel() + ", +" + rules.destroyFrom() + " 부터 실패 시 파괴 위험", NamedTextColor.GRAY)));

        var inputs = new ArrayList<DialogInput>();
        if (scrolls > 0) inputs.add(DialogInput.bool("scroll",
                line("파괴 위험 단계에서 보호권 1장 사용 (보유 " + scrolls + "장)", NamedTextColor.AQUA)).initial(true).build());

        var buttons = new ArrayList<ActionButton>();
        for (int i = 0; i < nodes; i++) {
            var def = defs.get(i);
            int level = enh.node(i);
            boolean max = level >= rules.maxLevel();
            boolean can = !max && enh.attemptsLeft() > 0;
            var tip = new ArrayList<Component>();
            tip.add(line("현재 " + Weapons.effectText(def.effect(), def.perLevel() * level), NamedTextColor.WHITE));
            if (max) {
                tip.add(line("최대 단계입니다.", NamedTextColor.GOLD));
            } else {
                tip.add(line("다음 " + Weapons.effectText(def.effect(), def.perLevel() * (level + 1)), NamedTextColor.GRAY));
                tip.add(line(String.format("성공 확률 %.0f%%", rules.successAt(level) * 100), NamedTextColor.GREEN));
                if (level >= rules.destroyFrom()) tip.add(line(scrolls > 0 ? "보호권으로 파괴를 막을 수 있음"
                        : String.format("실패 시 파괴 확률 %.0f%% — 보호권 없음!", rules.destroyChance() * 100),
                        scrolls > 0 ? NamedTextColor.AQUA : NamedTextColor.RED));
                long cost = cfg.enhanceCost(level);
                tip.add(line("비용 " + cost + "G", gold >= cost ? NamedTextColor.GOLD : NamedTextColor.RED));
                int need = cfg.stoneCost(level);
                if (need > 0) tip.add(line("강화석 " + need + "개", stones >= need ? NamedTextColor.LIGHT_PURPLE : NamedTextColor.RED));
            }
            var label = line(def.name() + " +" + level + (max ? " (최대)" : " ▶ +" + (level + 1)),
                    can ? NamedTextColor.YELLOW : NamedTextColor.GRAY);
            int node = i;
            buttons.add(plugin.ui().button(label, tip, 134, (pl, view) -> {
                attempt(pl, node, Boolean.TRUE.equals(view.getBoolean("scroll")));
                open(pl);
            }));
        }
        plugin.ui().show(p, Board.Art.FORGE_ITEM, item, body, inputs, buttons, nodes, null);
    }

    private void attempt(Player p, int node, boolean wantScroll) {
        var cfg = plugin.config();
        var rules = cfg.enhancement();
        var item = p.getInventory().getItemInMainHand();
        if (!enhanceable(item)) {
            p.sendMessage(cfg.message("enhance-no-weapon"));
            sound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f);
            return;
        }
        Enhancement enh = plugin.weapons().enhancement(item);
        int level = enh.node(node);
        if (enh.attemptsLeft() <= 0 || level >= rules.maxLevel()) {
            sound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f);
            return;
        }
        long cost = cfg.enhanceCost(level);
        int stones = cfg.stoneCost(level);
        var profile = plugin.profiles().get(p);
        if (profile == null || profile.gold() < cost) {
            p.sendMessage(cfg.message("enhance-no-gold", ph("cost", cost)));
            sound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f);
            return;
        }
        if (!plugin.jobs().takeStones(p, stones)) {
            p.sendMessage(cfg.message("enhance-no-stone", ph("count", stones)));
            sound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f);
            return;
        }
        boolean useScroll = level >= rules.destroyFrom() && wantScroll && takeScroll(p);
        profile.spendGold(cost);

        var result = enh.attempt(node, useScroll, rules, ThreadLocalRandom.current());
        var nodeName = effects(item).get(node).name();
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
    }

    private static void sound(Player p, Sound sound, float pitch) {
        p.playSound(p.getLocation(), sound, 0.8f, pitch);
    }
}
