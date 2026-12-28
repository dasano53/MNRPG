package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 귀한 전리품: 사냥터에서 드물게(RARE 이하) 나온 것은 쓰러뜨린 자리에 빛기둥과 이름으로 서 있고, 주인이 다가가면 가방에 들어온다.
 * 주인에게만 보인다. 물건은 바닥에 놓이지 않고 여기서 들고 있어서 남이 줍거나 사라지지 않는다.
 * 멀리 가거나, 월드를 옮기거나, 시간이 지나거나, 나가거나, 서버가 꺼지면 가방으로 보낸다. 빛기둥 그림은 tools/gen_loot.py.
 */
@SuppressWarnings("UnstableApiUsage")
final class Loot implements Listener {
    /** 이 확률 이하로 나온 것만 빛난다. GRAND 이하면 기둥이 더 높고 소리가 크다 */
    static final double RARE = 0.02, GRAND = 0.008;
    private static final int STEP = 4, SECONDS = 60, DELAY = 15;
    private static final double REACH = 1.6, FAR = 40;

    private static final class Drop {
        final Player owner;
        final ItemStack item;
        final Location at;
        final List<Entity> parts = new ArrayList<>();
        int ticks;

        Drop(Player owner, ItemStack item, Location at) {
            this.owner = owner;
            this.item = item;
            this.at = at;
        }
    }

    private final JhRpgPlugin plugin;
    private final List<Drop> drops = new ArrayList<>();

    Loot(JhRpgPlugin plugin) { this.plugin = plugin; }

    void start() { plugin.getServer().getGlobalRegionScheduler().runAtFixedRate(plugin, t -> tick(), STEP, STEP); }

    void drop(Player owner, ItemStack item, Location at, double chance) {
        boolean grand = chance <= GRAND;
        var d = new Drop(owner, item, at.clone());
        d.at.setRotation(0, 0);
        var name = item.effectiveName();
        var color = java.util.Objects.requireNonNullElse(tint(name), NamedTextColor.WHITE);
        float tall = grand ? 2.4f : 1.5f; // 모델 하나가 3칸
        var beam = ItemStack.of(Material.PAPER);
        beam.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg", "loot/beam"));
        beam.setData(DataComponentTypes.CUSTOM_MODEL_DATA, CustomModelData.customModelData().addColor(Color.fromRGB(color.value())).build());
        d.parts.add(show(d, 0, ItemDisplay.class, e -> {
            e.setItemStack(beam);
            e.setTransformation(new Transformation(new Vector3f(0, 1.5f * tall, 0), new Quaternionf(), new Vector3f(1.3f, tall, 1.3f), new Quaternionf()));
            e.setViewRange(1.5f);
        }));
        d.parts.add(show(d, 0.7, ItemDisplay.class, e -> {
            e.setItemStack(item);
            e.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.65f), new Quaternionf()));
        }));
        d.parts.add(show(d, 1.25, TextDisplay.class, e -> {
            e.text(item.getAmount() > 1 ? name.append(line(" x" + item.getAmount(), NamedTextColor.WHITE)) : name);
            e.setShadowed(true);
            e.setSeeThrough(true);
        }));
        drops.add(d);
        owner.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, grand ? 0.8f : 1.3f);
        if (grand) owner.playSound(at, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.5f, 1.5f);
        owner.sendMessage(line("[전리품] ", TextColor.color(0xFFD75E)).append(name).append(line(": 빛기둥으로 다가가면 줍습니다.", NamedTextColor.GRAY)));
    }

    /** 이름의 색. effectiveName 은 이름을 게임 등급색으로 한 겹 감싸므로 안쪽 조각의 색이 먼저다 */
    static TextColor tint(Component name) {
        for (var part : name.children()) if (tint(part) != null) return tint(part);
        return name.color();
    }

    private <T extends Display> T show(Drop d, double up, Class<T> type, java.util.function.Consumer<T> look) {
        var e = d.at.getWorld().spawn(d.at.clone().add(0, up, 0), type, x -> {
            x.setVisibleByDefault(false);
            x.setPersistent(false);
            x.setBillboard(Display.Billboard.VERTICAL);
            x.setBrightness(new Display.Brightness(15, 15));
            look.accept(x);
        });
        d.owner.showEntity(plugin, e);
        return e;
    }

    private void tick() {
        for (var d : List.copyOf(drops)) {
            d.ticks += STEP;
            if (d.owner.isDead() || d.ticks < DELAY) continue;
            var p = d.owner.getLocation();
            boolean here = p.getWorld() == d.at.getWorld();
            double flat = here ? Math.hypot(p.getX() - d.at.getX(), p.getZ() - d.at.getZ()) : FAR;
            if (flat <= REACH && Math.abs(p.getY() - d.at.getY()) < 3) take(d, null);
            else if (flat >= FAR || d.ticks >= SECONDS * 20) take(d, "두고 온 전리품을 가방에 넣었습니다: ");
        }
    }

    /** 목록에서 먼저 빼므로 두 번 받을 수 없다 */
    private void take(Drop d, String note) {
        if (!drops.remove(d)) return;
        d.parts.forEach(Entity::remove);
        Component name = d.item.effectiveName();
        Jobs.give(d.owner, d.item);
        d.owner.playSound(d.owner.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.7f, 1.2f);
        if (note != null) d.owner.sendMessage(line("[전리품] ", TextColor.color(0xFFD75E)).append(line(note, NamedTextColor.GRAY)).append(name));
    }

    /** 사람 파일이 저장되기 전에 넣는다 */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) { for (var d : List.copyOf(drops)) if (d.owner.equals(e.getPlayer())) take(d, null); }

    void shutdown() { for (var d : List.copyOf(drops)) take(d, null); }
}
