package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.DyedItemColor;
import net.kyori.adventure.key.Key;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 스킬 이펙트: 리소스팩의 평면 텍스처(jhrpg:fx/*)를 아이템 디스플레이로 띄우고
 * 클라이언트 보간으로 돌리거나 키운 뒤 지운다. 셰이더 없이 동작한다.
 */
public final class Effects {
    /** 텍스처에서 궤적 바깥 반지름이 차지하는 비율 (gen_hud.py 의 r_out) */
    private static final float SLASH_R = 0.47f, RING_R = 0.49f;
    private static final float HALF_PI = (float) (Math.PI / 2);

    private final JhRpgPlugin plugin;

    public Effects(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    /** 움직임이 끝난 뒤 남아 있는 틱 */
    private static final int LINGER = 3;

    /**
     * 베기 궤적. center 를 중심으로 yaw 방향 앞쪽에 반지름 radius 의 초승달을 그리고,
     * sweepDeg 만큼 휘두르듯 돌린다. roll 은 기울기(라디안, 0 = 수평, ±π/2 = 수직).
     */
    public void slash(Location center, float yawDeg, float roll, double radius, int color, float sweepDeg, int ticks) {
        slash(center, yawDeg, roll, radius, color, sweepDeg, ticks, ticks + LINGER);
    }

    /** life: 나타나서 사라질 때까지의 틱. 휘두르는 시간(ticks)보다 1 이상 커야 끝까지 돈다 */
    public void slash(Location center, float yawDeg, float roll, double radius, int color, float sweepDeg, int ticks, int life) {
        slash("jhrpg:fx/slash", center, yawDeg, roll, radius, color, sweepDeg, ticks, life);
    }

    /** 몬스터의 평타 궤적: 플레이어 것(4틱)보다 옅고 짧다(3틱) */
    public void mobSlash(Location center, float yawDeg, float roll, double radius, int color) {
        slash("jhrpg:fx/slash_soft", center, yawDeg, roll, radius, color, 120, 2, 3);
    }

    private void slash(String model, Location center, float yawDeg, float roll, double radius, int color, float sweepDeg, int ticks, int life) {
        float s = (float) (radius / SLASH_R);
        float yaw = (float) Math.toRadians(yawDeg);
        float half = (float) Math.toRadians(sweepDeg / 2);
        var start = new Transformation(new Vector3f(), rot(yaw + half, roll), new Vector3f(s * 0.75f), new Quaternionf());
        var end = new Transformation(new Vector3f(), rot(yaw - half, roll), new Vector3f(s), new Quaternionf());
        play(center, model, color, start, end, ticks, life);
    }

    /** 플레이어 발 기준 앞으로 forward, 위로 up 만큼 떨어진 지점 (수평 방향만 본다) */
    public static Location inFront(org.bukkit.entity.Player p, double forward, double up) {
        var dir = p.getLocation().getDirection().setY(0);
        if (dir.lengthSquared() < 1e-6) dir = new org.bukkit.util.Vector(0, 0, 1);
        return p.getLocation().add(dir.normalize().multiply(forward)).add(0, up, 0);
    }

    /** 바닥 충격파 고리: 작게 시작해 radius 까지 퍼진다 */
    public void ring(Location ground, double radius, int color, int ticks) {
        float s = (float) (radius / RING_R);
        var flat = new Quaternionf().rotateX(HALF_PI);
        var at = ground.clone().add(0, 0.1, 0);
        var start = new Transformation(new Vector3f(), flat, new Vector3f(s * 0.15f), new Quaternionf());
        var end = new Transformation(new Vector3f(), new Quaternionf(flat), new Vector3f(s), new Quaternionf());
        play(at, "jhrpg:fx/ring", color, start, end, ticks, ticks + LINGER);
    }

    /** 앞(+Z)이 yaw 를 향하고, 앞 방향 축으로 roll 만큼 기운 평면 */
    private static Quaternionf rot(float yaw, float roll) {
        return new Quaternionf().rotateY(-yaw).rotateZ(roll).rotateX(HALF_PI);
    }

    @SuppressWarnings("UnstableApiUsage")
    private void play(Location at, String model, int color, Transformation start, Transformation end, int ticks, int life) {
        var item = ItemStack.of(Material.PAPER);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key(model));
        item.setData(DataComponentTypes.DYED_COLOR, DyedItemColor.dyedItemColor(Color.fromRGB(color & 0xFFFFFF)));
        var spawnAt = at.clone();
        spawnAt.setYaw(0);
        spawnAt.setPitch(0);
        var display = at.getWorld().spawn(spawnAt, ItemDisplay.class, d -> {
            d.setItemStack(item);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setPersistent(false);
            d.setViewRange(2f);
            // 컬링 판정 크기: 0 이면 중심점이 시야 밖일 때 통째로 안 그려진다
            float size = end.getScale().x() * 1.2f;
            d.setDisplayWidth(size);
            d.setDisplayHeight(size);
            d.setTransformation(start);
        });
        // 다음 틱에 목표 모양을 주면 클라이언트가 ticks 동안 부드럽게 보간한다
        display.getScheduler().runDelayed(plugin, t -> {
            display.setInterpolationDelay(0);
            display.setInterpolationDuration(ticks);
            display.setTransformation(end);
        }, null, 1L);
        display.getScheduler().runDelayed(plugin, t -> display.remove(), null, life);
    }
}
