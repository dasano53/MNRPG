package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.key.Key;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** 보스방의 허공에 벌어진 틈 (그림 tools/gen_rift.py). 가는 금에서 양옆으로 벌어진다. 누르면 무슨 일이 생기는지는 Dungeons 가 정한다. */
final class Rift {
    /** 그림 한 변의 길이(칸) */
    private static final float SIZE = 5f;
    private static final int OPEN = 24;

    /** 틈 아래의 바닥 */
    final Location at;
    private final ItemDisplay tear;
    private final Interaction button;

    @SuppressWarnings("UnstableApiUsage")
    Rift(JhRpgPlugin plugin, Location at) {
        this.at = at;
        var item = ItemStack.of(Material.PAPER);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg", "rift"));
        var w = at.getWorld();
        tear = w.spawn(at.clone().add(0, SIZE / 2 + 0.2, 0), ItemDisplay.class, d -> {
            d.setItemStack(item);
            d.setBillboard(Display.Billboard.VERTICAL);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setPersistent(false);
            d.setViewRange(2f);
            d.setTransformation(shape(0.04f));
        });
        button = w.spawn(at, Interaction.class, i -> {
            i.setInteractionWidth(2.6f);
            i.setInteractionHeight(4.6f);
            i.setResponsive(true);
            i.setPersistent(false);
        });
        w.playSound(at, Sound.BLOCK_END_PORTAL_SPAWN, 0.8f, 0.6f);
        w.playSound(at, Sound.ENTITY_ENDERMAN_STARE, 0.6f, 0.5f);
        tear.getScheduler().runDelayed(plugin, t -> { // 다음 틱에 목표 모양을 주면 클라이언트가 부드럽게 벌린다
            tear.setInterpolationDelay(0);
            tear.setInterpolationDuration(OPEN);
            tear.setTransformation(shape(1));
        }, null, 2L);
        tear.getScheduler().runAtFixedRate(plugin, t -> {
            w.spawnParticle(Particle.REVERSE_PORTAL, tear.getLocation(), 10, 0.5, 1.3, 0.5, 0.03);
            if (tear.getTicksLived() % 40 < 5) w.playSound(at, Sound.BLOCK_PORTAL_AMBIENT, 0.4f, 0.5f);
        }, null, 5L, 5L);
    }

    private static Transformation shape(float open) {
        return new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(SIZE * open, SIZE, SIZE * 0.2f), new Quaternionf());
    }

    boolean is(Entity e) { return e.getUniqueId().equals(button.getUniqueId()); }

    void remove() {
        tear.remove();
        button.remove();
    }
}
