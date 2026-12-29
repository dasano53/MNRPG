package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.Tag;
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
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 밭두더지: 농부가 대륙의 밭에서 작물을 거두면 가끔 두더지가 이랑 여기저기서 머리를 내민다. 들어가기 전에 때리면 거두던 작물을 되찾는다.
 * 본인에게만 보이고, 놓쳐도 잃는 것은 없다. 확률과 보상은 careers.yml 의 mole, 그림은 tools/gen_moles.py.
 */
@SuppressWarnings("UnstableApiUsage")
final class Moles implements Listener {
    /** chance: 작물 하나를 거둘 때 나올 확률, goods: 한 번 맞힐 때 되찾는 작물, 다 맞히면 stones 일반 세공석과 exp 직업 경험치 */
    record MoleDef(double chance, int goods, int stones, int exp) {}

    /** 머리를 내미는 횟수와, 차례마다 내밀고 있는 틱 */
    static final int[] UP = {30, 26, 24, 20, 18, 15};
    /** 흙이 들썩이는 틱, 맞고 어지러운 틱, 다음까지 쉬는 틱 */
    static final int RUSTLE = 10, DIZZY = 12, GAP = 8;
    static final long AGAIN_MS = 90_000;
    private static final TextColor SOIL = TextColor.color(0xD9A066);
    private static final double NEAR = 1.3, FAR = 3;
    /** 모델의 바닥은 가운데의 13px 아래다. 흙더미는 밭 위에, 두더지는 SIZE 배로 키워 DOWN 만큼 땅속에 숨었다 올라온다 */
    private static final float LIFT = 13 / 16f, SIZE = 1.25f, DOWN = 1.45f;

    private final class Game {
        final Player p;
        final ItemStack goods;
        int turn, t, hits;
        /** 이번 차례에 맞은 틱. 안 맞았으면 -1 */
        int hit = -1;
        /** 지금 나온 밭과 바로 앞에 나온 밭 */
        Block at, before;
        ItemDisplay mole, mound;
        Interaction box;
        ScheduledTask task;

        Game(Player p, ItemStack goods) {
            this.p = p;
            this.goods = goods;
        }

        void tick() {
            if (at == null) {
                if (++t < GAP) return;
                at = turn == UP.length ? null : spot(p, before);
                if (at == null) {
                    end();
                    return;
                }
                rustle();
                return;
            }
            var here = at.getLocation().add(0.5, 0.95, 0.5);
            if (p.isDead() || p.getWorld() != at.getWorld() || p.getLocation().distanceSquared(here) > 100) {
                end();
                return;
            }
            t++;
            if (t < RUSTLE) {
                if (t % 3 == 0) p.spawnParticle(Particle.BLOCK, here, 6, 0.25, 0.05, 0.25, Material.FARMLAND.createBlockData());
            } else if (t == RUSTLE) {
                move(0, 3);
                box = own(at.getWorld().spawn(here, Interaction.class, e -> {
                    hide(e);
                    e.setInteractionWidth(0.9f);
                    e.setInteractionHeight(1.35f);
                    e.setResponsive(true);
                }));
                p.playSound(here, Sound.ENTITY_RABBIT_JUMP, 1f, 0.8f);
            } else if (t == (hit >= 0 ? hit + DIZZY : RUSTLE + UP[turn])) {
                box.remove();
                move(-DOWN, 4);
                if (hit < 0) p.playSound(here, Sound.ENTITY_FOX_SNIFF, 1f, 1.5f);
                t = 1000;
            } else if (t == 1005) {
                clear();
                turn++;
                t = 0;
            }
        }

        private void rustle() {
            t = 0;
            hit = -1;
            var base = at.getLocation().add(0.5, 0.94, 0.5);
            // 모델의 앞은 북쪽(-Z)인데 게임이 아이템을 반 바퀴 돌려 그려서, 바라보는 쪽으로 돌리면 얼굴이 사람을 본다
            base.setDirection(p.getLocation().subtract(base).toVector().setY(0));
            mound = own(part(base, "mound", at(0, 1)));
            mole = own(part(base, "up", at(-DOWN, SIZE)));
            p.sendBlockChange(crop(), Material.AIR.createBlockData()); // 훔쳐 간 작물. 이 사람 눈에만 사라진다
            p.playSound(base, Sound.BLOCK_ROOTED_DIRT_BREAK, 1f, 0.8f);
        }

        private Location crop() { return at.getLocation().add(0, 1, 0); }

        private void move(float y, int ticks) {
            mole.setInterpolationDelay(0);
            mole.setInterpolationDuration(ticks);
            mole.setTransformation(at(y, SIZE));
        }

        boolean strike(Entity e) {
            if (!e.equals(box) || hit >= 0 || t < RUSTLE || t >= 1000) return e.equals(box);
            hit = t;
            hits++;
            mole.setItemStack(model("hit"));
            var here = box.getLocation().add(0, 0.9, 0);
            p.spawnParticle(Particle.CRIT, here, 12, 0.25, 0.1, 0.25, 0.2);
            p.spawnParticle(Particle.WAX_ON, here, 6, 0.3, 0.2, 0.3, 0);
            p.playSound(here, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1f, 1.4f);
            p.playSound(here, Sound.ENTITY_RABBIT_HURT, 1f, 0.7f);
            plugin.hud().notice(p, line("두더지 ", SOIL).append(line(hits + " / " + UP.length, NamedTextColor.WHITE)), 1.5);
            return true;
        }

        private void clear() {
            for (var e : new Entity[]{mole, mound, box}) if (e != null) e.remove();
            if (at != null && p.getWorld() == at.getWorld()) p.sendBlockChange(crop(), crop().getBlock().getBlockData());
            before = at;
            at = null;
        }

        /** 목록에서 먼저 빼므로 두 번 받을 수 없다 */
        void end() {
            if (!games.remove(p.getUniqueId(), this)) return;
            task.cancel();
            clear();
            var text = line("[밭두더지] ", SOIL);
            if (hits == 0) {
                p.sendMessage(text.append(line("두더지가 땅속으로 달아났습니다.", NamedTextColor.GRAY)));
                return;
            }
            var def = plugin.careersConfig().mole();
            boolean all = hits == UP.length;
            int n = hits * def.goods() * (all ? 2 : 1);
            var got = goods.effectiveName().append(line(" " + n + "개", NamedTextColor.WHITE));
            for (int left = n; left > 0; left -= goods.getMaxStackSize()) Jobs.give(p, goods.asQuantity(Math.min(left, goods.getMaxStackSize())));
            if (all) {
                if (def.stones() > 0) {
                    Jobs.give(p, plugin.jobs().stone(def.stones()));
                    got = got.append(line(", 일반 세공석 " + def.stones() + "개", NamedTextColor.WHITE));
                }
                plugin.careers().addExp(p, def.exp());
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.5f);
            } else p.playSound(p.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.8f, 1f);
            p.sendMessage(text.append(line(all ? "모두 맞혔습니다! 되찾은 것: " : UP.length + "번 가운데 " + hits + "번 맞혔습니다. 되찾은 것: ", NamedTextColor.GRAY)).append(got));
        }

        private <T extends Entity> T own(T e) {
            p.showEntity(plugin, e);
            return e;
        }
    }

    private final JhRpgPlugin plugin;
    private final Map<UUID, Game> games = new HashMap<>();
    private final Map<UUID, Long> last = new HashMap<>();

    Moles(JhRpgPlugin plugin) { this.plugin = plugin; }

    /** 농부가 작물 하나를 거뒀다 (Careers) */
    void harvested(Player p, ItemStack goods) {
        if (!Continent.here(p.getWorld()) || ThreadLocalRandom.current().nextDouble() >= plugin.careersConfig().mole().chance()) return;
        if (System.currentTimeMillis() - last.getOrDefault(p.getUniqueId(), 0L) < AGAIN_MS) return;
        start(p, goods);
    }

    /** 나올 자리가 셋은 있어야 시작한다 */
    boolean start(Player p, ItemStack goods) {
        if (games.containsKey(p.getUniqueId()) || spots(p).size() < 3) return false;
        last.put(p.getUniqueId(), System.currentTimeMillis());
        var g = new Game(p, goods.asOne());
        games.put(p.getUniqueId(), g);
        g.task = p.getScheduler().runAtFixedRate(plugin, t -> g.tick(), g::clear, 1, 1);
        p.sendMessage(line("[밭두더지] ", SOIL).append(line("두더지가 작물을 훔치고 있습니다! 머리를 내밀 때 때리세요.", NamedTextColor.WHITE)));
        plugin.hud().notice(p, line("두더지가 나타났다! 머리를 내밀 때 때리세요", SOIL), 2.5);
        return true;
    }

    /** 사람 둘레에서 손이 닿는 밭. 다 자란 작물은 두더지를 가리므로 빈 밭이 있으면 빈 밭만 */
    private static List<Block> spots(Player p) {
        var bare = new ArrayList<Block>();
        var grown = new ArrayList<Block>();
        var o = p.getLocation();
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) for (int y = -2; y <= 0; y++) {
            var b = o.getBlock().getRelative(x, y, z);
            if (b.getType() != Material.FARMLAND) continue;
            double d = Math.hypot(b.getX() + 0.5 - o.getX(), b.getZ() + 0.5 - o.getZ());
            if (d < NEAR || d > FAR) continue;
            var up = b.getRelative(0, 1, 0);
            if (up.isEmpty() || Tag.CROPS.isTagged(up.getType()) && up.getBlockData() instanceof Ageable a && a.getAge() < a.getMaximumAge() / 2) bare.add(b);
            else if (Tag.CROPS.isTagged(up.getType())) grown.add(b);
        }
        if (bare.size() < 3) bare.addAll(grown);
        return bare;
    }

    private static Block spot(Player p, Block before) {
        var all = spots(p);
        if (all.size() > 1) all.remove(before);
        return all.isEmpty() ? null : all.get(ThreadLocalRandom.current().nextInt(all.size()));
    }

    private static Transformation at(float y, float size) { return new Transformation(new Vector3f(0, LIFT * size + y, 0), new Quaternionf(), new Vector3f(size), new Quaternionf()); }

    private static ItemStack model(String name) {
        var item = ItemStack.of(Material.PAPER);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg", "mole/" + name));
        return item;
    }

    private static void hide(Entity e) {
        e.setVisibleByDefault(false);
        e.setPersistent(false);
    }

    private static ItemDisplay part(Location at, String name, Transformation shape) {
        return at.getWorld().spawn(at, ItemDisplay.class, e -> {
            hide(e);
            e.setItemStack(model(name));
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setTransformation(shape);
        });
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
