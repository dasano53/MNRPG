package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** 미리보기: 눈앞에 무기나, 등과 머리를 꾸민 자기 모습의 마네킹을 세워 천천히 돌린다. 보는 사람에게만 보이고, 웅크리면 보던 창으로 돌아간다. */
final class Showcase implements Listener {
    private static final int SECONDS = 12, STEP = 10;
    /** 무기 그림은 대각선으로 놓여 있어 이만큼 기울이면 날이 위를 본다 */
    private static final float UPRIGHT = (float) Math.toRadians(-45), TURN = (float) Math.toRadians(45), SIZE = 0.8f;
    private static final double FAR = 2.6, NEAR = 1.3;

    private record View(Entity display, boolean menu, Consumer<Player> back) {}

    private final JhRpgPlugin plugin;
    private final Map<UUID, View> views = new HashMap<>();

    Showcase(JhRpgPlugin plugin) { this.plugin = plugin; }

    /** @param back 웅크렸을 때 다시 열 창 */
    void open(Player p, ItemStack item, Consumer<Player> back) {
        var display = p.getWorld().spawn(spot(p), ItemDisplay.class, d -> {
            d.setVisibleByDefault(false);
            d.setPersistent(false);
            d.setItemStack(item);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTransformation(turned(0));
            d.setInterpolationDuration(STEP);
        });
        show(p, display, item.getItemMeta().displayName(), back, n -> {
            display.setInterpolationDelay(0);
            display.setTransformation(turned(n));
        });
    }

    /** 갑옷은 뒷모습부터, 투구는 앞모습부터 보여 준다 */
    void wear(Player p, ItemStack armor, Component name, boolean helmet, Consumer<Player> back) {
        var at = spot(p);
        at.setY(p.getY());
        if (helmet) at.setYaw(at.getYaw() + 180);
        var doll = p.getWorld().spawn(at, Mannequin.class, m -> {
            m.setVisibleByDefault(false);
            m.setPersistent(false);
            m.setProfile(ResolvableProfile.resolvableProfile(p.getPlayerProfile()));
            m.setDescription(null);
            m.setImmovable(true);
            m.setGravity(false);
            m.setInvulnerable(true);
            m.setCollidable(false);
            if (helmet) m.getEquipment().setHelmet(armor);
            else m.getEquipment().setChestplate(armor);
            m.setBodyYaw(at.getYaw());
        });
        show(p, doll, name, back, n -> {
            doll.setRotation(at.getYaw() + n * 30, 0);
            doll.setBodyYaw(at.getYaw() + n * 30);
        });
    }

    private void show(Player p, Entity display, Component name, Consumer<Player> back, IntConsumer turn) {
        close(p);
        boolean menu = plugin.menu().inside(p);
        p.closeInventory();
        var id = p.getUniqueId();
        p.showEntity(plugin, display);
        views.put(id, new View(display, menu, back));
        p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_NETHERITE, 0.8f, 0.8f);
        plugin.hud().notice(p, name.append(Weapons.line("  웅크리면 창으로", NamedTextColor.GRAY)), 4);
        int[] n = {0};
        display.getScheduler().runAtFixedRate(plugin, t -> {
            if (++n[0] * STEP > SECONDS * 20 || !p.isOnline() || p.getWorld() != display.getWorld() || p.getLocation().distanceSquared(display.getLocation()) > 100) {
                t.cancel();
                if (views.get(id) instanceof View v && v.display == display) views.remove(id);
                display.remove();
                return;
            }
            turn.accept(n[0]);
        }, null, 2, STEP);
    }

    /** 보는 쪽으로 조금 앞. 벽이 있으면 그 앞까지만 */
    private static Location spot(Player p) {
        var eye = p.getEyeLocation();
        var hit = p.getWorld().rayTraceBlocks(eye, eye.getDirection(), FAR + 0.6);
        double far = hit == null ? FAR : Math.max(NEAR, hit.getHitPosition().distance(eye.toVector()) - 0.6);
        var at = eye.clone().add(eye.getDirection().multiply(far));
        at.setPitch(0);
        return at;
    }

    private static Transformation turned(int step) {
        return new Transformation(new Vector3f(), new Quaternionf().rotateY(step * TURN).rotateZ(UPRIGHT), new Vector3f(SIZE), new Quaternionf());
    }

    private View close(Player p) {
        var v = views.remove(p.getUniqueId());
        if (v != null) v.display.remove();
        return v;
    }

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent e) {
        var p = e.getPlayer();
        var v = e.isSneaking() ? close(p) : null;
        if (v != null) p.getScheduler().run(plugin, t -> { // 웅크린 입력으로 메뉴 기억이 지워진 뒤에 되살린다
            if (v.menu) plugin.menu().enter(p);
            v.back.accept(p);
        }, null);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { close(e.getPlayer()); }
}
