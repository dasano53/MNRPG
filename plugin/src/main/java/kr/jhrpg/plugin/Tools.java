package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import kr.jhrpg.core.Enhancement;
import kr.jhrpg.plugin.RpgConfig.NodeDef;
import kr.jhrpg.plugin.RpgConfig.NodeEffect;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 곡괭이와 낚싯대 강화. 방식은 무기와 같고(EnhanceGui) 바닐라 도구를 그대로 강화한다.
 * 노드는 config.yml 의 pickaxe-node-effects, rod-node-effects.
 */
final class Tools implements Listener {
    private final JhRpgPlugin plugin;
    private final NamespacedKey speedKey;

    Tools(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.speedKey = new NamespacedKey(plugin, "tool_speed");
    }

    /** 이 도구의 강화 노드, 강화할 수 없는 물건이면 빈 목록 */
    List<NodeDef> nodes(ItemStack item) {
        if (item == null || item.isEmpty()) return List.of();
        return item.getType() == Material.FISHING_ROD ? plugin.config().rodNodeEffects()
                : Tag.ITEMS_PICKAXES.isTagged(item.getType()) ? plugin.config().pickaxeNodeEffects() : List.of();
    }

    /** 이 도구에 강화로 붙은 효과의 합 */
    double sum(ItemStack item, NodeEffect effect) {
        var nodes = nodes(item);
        if (nodes.isEmpty()) return 0;
        var enh = plugin.weapons().enhancement(item);
        double sum = 0;
        for (int i = 0; i < nodes.size(); i++) if (nodes.get(i).effect() == effect) sum += nodes.get(i).perLevel() * enh.node(i);
        return sum;
    }

    /** 쓰고 있는 낚싯대 */
    static ItemStack rod(Player p) {
        var main = p.getInventory().getItemInMainHand();
        return main.getType() == Material.FISHING_ROD ? main : p.getInventory().getItemInOffHand();
    }

    /** 강화한 도구의 설명과 캐는 속도를 다시 적는다. 도구가 아니면 아무것도 안 한다 */
    @SuppressWarnings("UnstableApiUsage")
    void redraw(ItemStack item, Enhancement enh) {
        if (nodes(item).isEmpty()) return;
        int total = Weapons.total(enh);
        item.editMeta(meta -> {
            var lore = new ArrayList<Component>();
            lore.add(Weapons.line("도구" + (total > 0 ? "  강화 +" + total : ""), total > 0 ? NamedTextColor.YELLOW : Weapons.LABEL));
            lore.addAll(plugin.weapons().enhanceLines(item, enh));
            meta.lore(lore);
            if (item.getType() == Material.FISHING_ROD) return;
            // 능력치를 하나라도 적으면 도구의 원래 능력치가 사라지므로 함께 옮겨 적는다
            if (!meta.hasAttributeModifiers()) item.getType().getDefaultAttributeModifiers().forEach(meta::addAttributeModifier);
            meta.removeAttributeModifier(Attribute.BLOCK_BREAK_SPEED);
            double speed = sum(item, NodeEffect.TOOL_SPEED);
            if (speed > 0) meta.addAttributeModifier(Attribute.BLOCK_BREAK_SPEED, new AttributeModifier(speedKey, speed,
                    AttributeModifier.Operation.ADD_SCALAR, EquipmentSlotGroup.MAINHAND));
        });
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay().addHiddenComponents(DataComponentTypes.ATTRIBUTE_MODIFIERS).build());
    }

    /** 던진 순간 입질을 기다리는 시간을 줄인다 */
    @EventHandler(ignoreCancelled = true)
    public void onCast(PlayerFishEvent e) {
        if (e.getState() != PlayerFishEvent.State.FISHING) return;
        double keep = 1 - Math.min(0.8, sum(rod(e.getPlayer()), NodeEffect.TOOL_SPEED));
        var hook = e.getHook();
        hook.setWaitTime((int) (hook.getMinWaitTime() * keep), (int) (hook.getMaxWaitTime() * keep));
    }

    @EventHandler(ignoreCancelled = true)
    public void onWear(PlayerItemDamageEvent e) {
        if (ThreadLocalRandom.current().nextDouble() < sum(e.getItem(), NodeEffect.STURDY)) e.setCancelled(true);
    }
}
