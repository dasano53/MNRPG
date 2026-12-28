package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import kr.jhrpg.plugin.DungeonConfig.Theme;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 던전 테마에 맞춘 보상 상자. 하늘에서 내려와 놓이고, 처음 누른 사람 때 뚜껑이 열린다. 누가 무엇을 받는지는 Dungeons 가 정한다.
 * 모델(tools/gen_chests.py)은 몸통과 뚜껑 두 개이고, 둘 다 뒤쪽 경첩이 모델의 가운데(8, 8, 8)다. 그래서 뚜껑은 제자리에서 돌리면 열린다.
 */
final class RewardChest {
    private static final float SCALE = 1.5f;
    /** 경첩의 높이와, 상자 가운데에서 뒤로 물러난 거리 (모델 px). gen_chests.py 와 같아야 한다 */
    private static final double HINGE_Y = 13 / 16.0, HINGE_BACK = 9 / 16.0;
    private static final int FALL = 8;
    /** 누르는 자리의 크기 */
    private static final float WIDTH = 2.6f, HEIGHT = 2.2f;

    private final JhRpgPlugin plugin;
    private final Theme theme;
    private final Location center;
    private final List<Entity> parts = new ArrayList<>();
    private final ItemDisplay lid;
    private final Interaction button;
    private boolean open;

    /** @param floor 상자가 놓일 바닥. 바라보는 방향(yaw)이 상자의 앞 */
    RewardChest(JhRpgPlugin plugin, Location floor, Theme theme) {
        this.plugin = plugin;
        this.theme = theme;
        this.center = floor.clone();
        center.setPitch(0);
        var hinge = center.clone().subtract(center.getDirection().multiply(HINGE_BACK * SCALE)).add(0, HINGE_Y * SCALE, 0);
        part("base", hinge);
        lid = part("lid", hinge);
        button = center.getWorld().spawn(center, Interaction.class, i -> {
            i.setInteractionWidth(WIDTH);
            i.setInteractionHeight(HEIGHT);
            i.setResponsive(true);
            i.setPersistent(false);
        });
        parts.add(button);
        plugin.effects().ring(center, 3, theme.color, FALL);
        center.getWorld().playSound(center, Sound.ENTITY_BREEZE_SLIDE, 1f, 0.6f);
        later(FALL + 2, () -> {
            center.getWorld().playSound(center, Sound.BLOCK_VAULT_OPEN_SHUTTER, 1.4f, 0.7f);
            center.getWorld().playSound(center, Sound.BLOCK_ANVIL_LAND, 0.6f, 0.6f);
            dust(40, 1.4, 0.2);
            plugin.effects().ring(center, 4, theme.color, 8);
        });
    }

    @SuppressWarnings("UnstableApiUsage")
    private ItemDisplay part(String name, Location hinge) {
        var item = ItemStack.of(Material.PAPER);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg", "chest/" + theme.name().toLowerCase(Locale.ROOT) + "_" + name));
        var d = hinge.getWorld().spawn(hinge, ItemDisplay.class, e -> {
            e.setItemStack(item);
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setPersistent(false);
            e.setViewRange(2f);
            e.setBrightness(new Display.Brightness(10, 10));
            e.setDisplayWidth(6);
            e.setDisplayHeight(20);
            e.setTransformation(shape(9, 0));
        });
        parts.add(d);
        move(d, shape(0, 0), FALL);
        return d;
    }

    /** lift: 바닥에서 뜬 높이, angle: 뚜껑을 연 각도(도) */
    private static Transformation shape(float lift, float angle) {
        return new Transformation(new Vector3f(0, lift, 0), new Quaternionf().rotateX((float) Math.toRadians(-angle)),
                new Vector3f(SCALE), new Quaternionf());
    }

    /** 다음 틱에 목표 모양을 주면 클라이언트가 ticks 동안 부드럽게 움직인다 */
    private void move(Display d, Transformation to, int ticks) {
        later(2, () -> {
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(ticks);
            d.setTransformation(to);
        });
    }

    /** 상자가 치워졌으면 하지 않는다 */
    private void later(long ticks, Runnable job) {
        plugin.getServer().getRegionScheduler().runDelayed(plugin, center, t -> {
            if (!parts.isEmpty()) job.run();
        }, ticks);
    }

    /** 그림자와 싸우는 동안 시야와 공격을 가리지 않게 감춘다 */
    void show(boolean on) {
        for (var e : parts) if (e instanceof Display d) d.setViewRange(on ? 2f : 0f);
        button.setInteractionWidth(on ? WIDTH : 0);
        button.setInteractionHeight(on ? HEIGHT : 0);
    }

    boolean is(Entity e) {
        return e.getUniqueId().equals(button.getUniqueId());
    }

    /** 처음 열릴 때 한 번만 뚜껑이 열린다. 받은 보상 이름은 p 에게만 상자 위로 떠오른다 */
    void open(Player p, List<String> got) {
        var w = center.getWorld();
        if (!open) {
            open = true;
            move(lid, shape(0, 105), 7);
            w.playSound(center, Sound.BLOCK_ENDER_CHEST_OPEN, 1.2f, 0.7f);
            w.playSound(center, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.5f, 0.8f);
            plugin.effects().ring(center, 3.5, theme.color, 10);
            dust(60, 0.7, 1.2);
        }
        for (int i = 0; i < got.size(); i++) {
            var text = Component.text(got.get(i), i == 0 ? TextColor.color(theme.color) : NamedTextColor.WHITE);
            var from = center.clone().add(0, 1.2, 0);
            var label = w.spawn(from, TextDisplay.class, d -> {
                d.setVisibleByDefault(false);
                d.text(text);
                d.setBillboard(Display.Billboard.CENTER);
                d.setBackgroundColor(Color.fromARGB(110, 0, 0, 0));
                d.setBrightness(new Display.Brightness(15, 15));
                d.setPersistent(false);
                d.setTeleportDuration(12);
            });
            p.showEntity(plugin, label);
            parts.add(label);
            var to = from.clone().add(0, 1.1 + (got.size() - i) * 0.3, 0);
            later(2 + i * 3L, () -> label.teleportAsync(to));
            later(110, label::remove);
        }
    }

    private void dust(int count, double spread, double up) {
        center.getWorld().spawnParticle(Particle.DUST, center.clone().add(0, 0.3 + up, 0), count, spread, 0.3 + up / 3, spread,
                new Particle.DustOptions(Color.fromRGB(theme.color), 1.5f));
    }

    void remove() {
        parts.forEach(Entity::remove);
        parts.clear();
    }
}
