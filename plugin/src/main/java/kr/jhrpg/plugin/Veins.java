package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 결 두드리기: 광부가 대륙의 광석을 캐면 가끔 그 자리에 결정이 돋고, 겉에 결이 하나씩 반짝인다. 사라지기 전에 결을 겨눠 때리면 광석을 더 얻는다.
 * 결 하나에 한 번만 칠 수 있어 마구 때리면 빗나간다. 본인에게만 보이고, 놓쳐도 잃는 것은 없다.
 * 확률과 보상은 careers.yml 의 vein, 그림은 tools/gen_veins.py.
 */
@SuppressWarnings("UnstableApiUsage")
final class Veins implements Listener {
    /** 결이 반짝이는 틱. 차례마다 짧아진다 */
    static final int[] UP = {36, 32, 28, 24, 20};
    /** 다음 결까지 쉬는 틱, 멀리 선 사람을 기다리는 틱 */
    static final int GAP = 10, WAIT = 120;
    static final long AGAIN_MS = 90_000;
    /** 손이 닿는 거리, 결에서 이만큼 안을 겨누면 맞은 것, 결이 광석의 면에서 떠 있는 높이, 맞는 상자의 크기 */
    static final double REACH = 2.9, AIM = 0.19, LIFT = 0.27, BOX = 1.6;
    private static final TextColor STONE = TextColor.color(0xB8A8FF);

    private final class Game {
        final Player p;
        final ItemStack goods;
        /** 광석의 면 한가운데와 면이 보는 쪽, 면 위의 두 방향 */
        final Location face;
        final Vector out, right, up;
        ItemDisplay rock, mark;
        Interaction box;
        /** 지금 결의 자리 (면 위의 좌표) */
        double x, y;
        int turn, t, hits;
        boolean told;
        ScheduledTask task;

        Game(Player p, Block ore, BlockFace side, ItemStack goods) {
            this.p = p;
            this.goods = goods;
            out = side.getDirection();
            up = side.getModY() == 0 ? new Vector(0, 1, 0) : new Vector(0, 0, 1);
            right = up.getCrossProduct(out);
            face = ore.getLocation().add(0.5, 0.5, 0.5).add(out.clone().multiply(0.5));
            face.setYaw(0);
            face.setPitch(0);
            var item = Moles.model("vein/rock");
            item.setData(DataComponentTypes.CUSTOM_MODEL_DATA, CustomModelData.customModelData().addColor(color(goods)));
            rock = show(face, item, 0.1f);
            box = ore.getWorld().spawn(ore.getLocation().add(0.5, 0.5 - BOX / 2, 0.5), Interaction.class, e -> {
                Moles.hide(e);
                e.setInteractionWidth((float) BOX);
                e.setInteractionHeight((float) BOX);
            });
            p.showEntity(plugin, box);
            p.playSound(face, Sound.BLOCK_AMETHYST_CLUSTER_PLACE, 1f, 0.7f);
        }

        void tick() {
            if (p.isDead() || p.getWorld() != face.getWorld() || p.getEyeLocation().distanceSquared(face) > 64) {
                end();
                return;
            }
            t++;
            if (mark != null) {
                if (t == 2) resize(mark, 0.3f, UP[turn] - 2);
                else if (t >= UP[turn]) next();
                return;
            }
            if (t == 2 && turn == 0) resize(rock, 1, 6);
            if (t < GAP) return;
            if (turn == UP.length) {
                end();
            } else if (p.getEyeLocation().distance(face) > REACH) {
                if (!told) plugin.hud().notice(p, line("더 가까이 다가가 반짝이는 결을 치세요", STONE), 3);
                told = true;
                if (t > WAIT) end();
            } else flash();
        }

        private void flash() {
            double px = x, py = y;
            var rnd = ThreadLocalRandom.current();
            do {
                x = rnd.nextDouble(-0.3, 0.3);
                y = rnd.nextDouble(-0.3, 0.3);
            } while (Math.hypot(x - px, y - py) < 0.3);
            t = 0;
            mark = show(spot(), Moles.model("vein/mark"), 1);
            p.playSound(mark.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.6f);
        }

        Location spot() { return face.clone().add(right.clone().multiply(x)).add(up.clone().multiply(y)).add(out.clone().multiply(LIFT)); }

        /** 눈이 보는 곧은 줄이 결 가까이를 지나는가 */
        private boolean aimed() {
            var eye = p.getEyeLocation();
            return eye.getDirection().crossProduct(spot().subtract(eye).toVector()).length() <= AIM;
        }

        boolean strike(Entity e) {
            if (!e.equals(box)) return false;
            if (mark == null) return true;
            var at = mark.getLocation();
            if (aimed()) {
                hits++;
                p.spawnParticle(Particle.ITEM, at, 14, 0.08, 0.08, 0.08, 0.12, goods);
                p.spawnParticle(Particle.CRIT, at, 10, 0.1, 0.1, 0.1, 0.25);
                p.playSound(at, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1f, 0.8f + hits * 0.15f);
                p.playSound(at, Sound.BLOCK_ANVIL_LAND, 0.25f, 1.2f + hits * 0.15f);
                resize(rock, 1 + hits * 0.04f, 3);
                plugin.hud().notice(p, line("결 ", STONE).append(line(hits + " / " + UP.length, NamedTextColor.WHITE)), 1.5);
            } else {
                p.playSound(at, Sound.BLOCK_STONE_HIT, 1f, 0.6f);
                plugin.hud().notice(p, line("빗나갔습니다", NamedTextColor.GRAY), 1);
            }
            next();
            return true;
        }

        private void next() {
            mark.remove();
            mark = null;
            turn++;
            t = 0;
        }

        private void clear() { for (var e : new Entity[]{rock, mark, box}) if (e != null) e.remove(); }

        /** 목록에서 먼저 빼므로 두 번 받을 수 없다 */
        void end() {
            if (!games.remove(p.getUniqueId(), this)) return;
            task.cancel();
            clear();
            p.playSound(face, Sound.BLOCK_AMETHYST_BLOCK_BREAK, 1f, 0.8f);
            var text = line("[결 두드리기] ", STONE);
            if (hits == 0) {
                p.sendMessage(text.append(line("결정이 도로 굳어 버렸습니다.", NamedTextColor.GRAY)));
                return;
            }
            var def = plugin.careersConfig().vein();
            boolean all = hits == UP.length;
            int n = hits * def.goods();
            Jobs.give(p, goods.asQuantity(n));
            var got = goods.effectiveName().append(line(" " + n + "개", NamedTextColor.WHITE));
            if (all) {
                if (def.stones() > 0) {
                    Jobs.give(p, plugin.jobs().stone(def.stones()));
                    got = got.append(line(", 일반 세공석 " + def.stones() + "개", NamedTextColor.WHITE));
                }
                plugin.careers().addExp(p, def.exp());
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.5f);
            }
            p.sendMessage(text.append(line(all ? "결을 모두 맞혔습니다! 얻은 것: " : UP.length + "번 가운데 " + hits + "번 맞혔습니다. 얻은 것: ", NamedTextColor.GRAY)).append(got));
        }

        private ItemDisplay show(Location at, ItemStack item, float size) {
            var e = Moles.part(at, item, shape(size));
            e.setBrightness(new Display.Brightness(13, 13)); // 굴속에서도 보이게
            p.showEntity(plugin, e);
            return e;
        }

        private void resize(ItemDisplay e, float size, int ticks) {
            e.setInterpolationDelay(0);
            e.setInterpolationDuration(ticks);
            e.setTransformation(shape(size));
        }

        /** 게임이 아이템을 반 바퀴 돌려 그려서 모델의 앞은 남쪽(+Z)을 본다. 그것을 면이 보는 쪽으로 돌린다 */
        private Transformation shape(float size) {
            return new Transformation(new Vector3f(), new Quaternionf().rotationTo(new Vector3f(0, 0, 1), out.toVector3f()), new Vector3f(size), new Quaternionf());
        }
    }

    private final JhRpgPlugin plugin;
    private final Map<UUID, Game> games = new HashMap<>();
    private final Map<UUID, Long> last = new HashMap<>();

    Veins(JhRpgPlugin plugin) { this.plugin = plugin; }

    private static Color color(ItemStack goods) {
        return Color.fromRGB(switch (goods.getType()) {
            case COAL -> 0x70708C;
            case RAW_COPPER -> 0xF08850;
            case RAW_IRON -> 0xF0CCA8;
            case RAW_GOLD -> 0xFFD850;
            case REDSTONE -> 0xFF4838;
            case LAPIS_LAZULI -> 0x4A78FF;
            case EMERALD -> 0x3CE880;
            case DIAMOND -> 0x68F0F8;
            default -> 0xC8B8FF;
        });
    }

    /** 광부가 광석 하나를 캤다 (Careers). 블록은 아직 광석이고 다음 틱에 조약돌이 된다 (Continent) */
    void mined(Player p, Block ore, ItemStack goods) {
        if (!Continent.here(ore.getWorld()) || ThreadLocalRandom.current().nextDouble() >= plugin.careersConfig().vein().chance()) return;
        if (System.currentTimeMillis() - last.getOrDefault(p.getUniqueId(), 0L) < AGAIN_MS) return;
        var seen = p.rayTraceBlocks(6);
        if (seen != null && ore.equals(seen.getHitBlock()) && seen.getHitBlockFace() != null) start(p, ore, seen.getHitBlockFace(), goods);
    }

    boolean start(Player p, Block ore, BlockFace side, ItemStack goods) {
        if (games.containsKey(p.getUniqueId())) return false;
        last.put(p.getUniqueId(), System.currentTimeMillis());
        var g = new Game(p, ore, side, goods.asOne());
        games.put(p.getUniqueId(), g);
        g.task = p.getScheduler().runAtFixedRate(plugin, t -> g.tick(), g::clear, 1, 1);
        p.sendMessage(line("[결 두드리기] ", STONE).append(line("깨진 자리에 결정이 돋았습니다! 반짝이는 결을 겨눠 치세요. 결 하나에 한 번뿐입니다.", NamedTextColor.WHITE)));
        plugin.hud().notice(p, line("반짝이는 결을 겨눠 치세요", STONE), 2.5);
        return true;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHit(PrePlayerAttackEntityEvent e) {
        var g = games.get(e.getPlayer().getUniqueId());
        if (g != null && g.strike(e.getAttacked())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTouch(PlayerInteractEntityEvent e) {
        var g = games.get(e.getPlayer().getUniqueId());
        if (g != null && g.strike(e.getRightClicked())) e.setCancelled(true);
    }

    /** 사람 파일이 저장되기 전에 넣는다 */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        var g = games.get(e.getPlayer().getUniqueId());
        if (g != null) g.end();
    }

    void shutdown() { for (var g : List.copyOf(games.values())) g.end(); }
}
