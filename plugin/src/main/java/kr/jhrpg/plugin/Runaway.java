package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import kr.jhrpg.plugin.DungeonConfig.Drop;
import kr.jhrpg.plugin.DungeonConfig.FieldDef;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 줄행랑 궤짝: 사냥터에서 몬스터를 잡다 보면 가끔 튀어나와 달아나는, 다리 달린 보물 궤짝 (dungeons.yml 의 runaway, 그림 tools/gen_chests.py).
 * 세기와 상관없이 맞은 횟수만 세고, 맞을 때마다 때린 사람에게 골드를 흘린다. 다 맞으면 남은 골드와 그 사냥터의 물건 하나를 때린 사람마다 준다.
 * 맞고 움직이는 몸은 보이지 않는 돼지이고, 궤짝은 그 위에 탄 그림 네 조각이다.
 */
final class Runaway implements Listener {
    private static final TextColor GOLD = TextColor.color(0xffd75e);
    private static final float SCALE = 0.7f, PX = SCALE / 16;
    /** 엉덩이와 경첩의 높이, 경첩이 뒤로 물러난 거리, 다리 사이의 반 (모델 px). gen_chests.py 와 같아야 한다 */
    private static final float HIP = 9, HINGE = 20, BACK = 9, STRIDE = 6;
    /** 한 사람의 공격은 이 틱마다 한 번만 센다. 여러 번 때리는 권능 하나로 끝나지 않게 */
    private static final int HIT_GAP = 6;
    private static final int STEP = 2, LEASH = 28, SEE = 40, OPEN = 30;
    /** 이 안에 아무도 없으면 그만둔다. 사냥터 끝에서 나와 LEASH 만큼 달아나도 가운데 선 사람에게서 벗어나지 않는 거리 */
    private static final int GONE = 64;
    private static final double SPEED = 0.34;

    private final JhRpgPlugin plugin;
    private final Map<UUID, Chest> live = new HashMap<>();

    Runaway(JhRpgPlugin plugin) { this.plugin = plugin; }

    /** 사냥터의 몬스터 하나가 쓰러졌다. 가끔 그 자리에서 궤짝이 튀어나온다 */
    void stir(Location at, FieldDef f) {
        if (ThreadLocalRandom.current().nextDouble() >= plugin.dungeonConfig().runaway().chance()) return;
        if (live.values().stream().anyMatch(c -> c.pig.getWorld() == at.getWorld() && c.pig.getLocation().distanceSquared(at) < SEE * SEE)) return;
        var chest = new Chest(at, f);
        live.put(chest.pig.getUniqueId(), chest);
        chest.runTaskTimer(plugin, STEP, STEP);
    }

    /** 몸이 맞은 것은 모두 여기서 멈춘다. 피해량은 쓰지 않는다 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        var chest = live.get(e.getEntity().getUniqueId());
        if (chest == null) return;
        e.setCancelled(true);
        if (!(e instanceof EntityDamageByEntityEvent by)) return;
        var from = by.getDamager();
        if (from instanceof AbstractArrow arrow) arrow.remove();
        if (from instanceof Projectile shot && shot.getShooter() instanceof Player p) chest.hit(p);
        else if (from instanceof Player p) chest.hit(p);
    }

    @EventHandler(ignoreCancelled = true)
    public void onLeash(PlayerLeashEntityEvent e) { if (live.containsKey(e.getEntity().getUniqueId())) e.setCancelled(true); }

    /** 번개를 맞아도 다른 것으로 바뀌지 않는다 */
    @EventHandler(ignoreCancelled = true)
    public void onTransform(EntityTransformEvent e) { if (live.containsKey(e.getEntity().getUniqueId())) e.setCancelled(true); }

    void shutdown() { List.copyOf(live.values()).forEach(Chest::remove); }

    private final class Chest extends BukkitRunnable {
        final Pig pig;
        private final FieldDef field;
        private final Location home;
        private final ItemDisplay base, lid, left, right;
        private final TextDisplay label;
        private final Map<ItemDisplay, Transformation> shown = new HashMap<>();
        private final Map<UUID, Integer> hits = new HashMap<>();
        private final Map<UUID, Integer> last = new HashMap<>();
        private final int need = plugin.dungeonConfig().runaway().hits();
        private final double pool;
        private int age, taken, stunned, gape = 10, over = -1;

        Chest(Location at, FieldDef field) {
            this.field = field;
            this.home = at.clone();
            var c = plugin.dungeonConfig();
            pool = c.runaway().worth() * field.spawns().stream().mapToDouble(s -> plugin.config().mobGold().of(c.mobs().get(s.mob()).hp()) * s.weight()).sum() / field.totalWeight();
            var w = at.getWorld();
            pig = w.spawn(at, Pig.class, e -> {
                e.setInvisible(true);
                e.setSilent(true);
                e.setAdult();
                e.setPersistent(false);
                e.setMaximumNoDamageTicks(0);
                e.getAttribute(Attribute.SCALE).setBaseValue(1.3);
                e.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(SPEED);
                e.getAttribute(Attribute.STEP_HEIGHT).setBaseValue(1.1);
                Bukkit.getMobGoals().removeAllGoals(e);
            });
            base = part("base");
            lid = part("lid");
            left = part("leg");
            right = part("leg");
            label = w.spawn(at, TextDisplay.class, d -> {
                d.setBillboard(Display.Billboard.CENTER);
                d.setBackgroundColor(Color.fromARGB(0));
                d.setShadowed(true);
                d.setPersistent(false);
                d.setTransformation(new Transformation(new Vector3f(0, 0.75f, 0), new Quaternionf(), new Vector3f(1), new Quaternionf()));
            });
            pig.addPassenger(label);
            name();
            pose(0);
            w.spawnParticle(Particle.POOF, at.clone().add(0, 0.5, 0), 25, 0.5, 0.4, 0.5, 0.04);
            w.playSound(at, Sound.BLOCK_ENDER_CHEST_OPEN, 1.4f, 1.6f);
            w.playSound(at, Sound.ENTITY_BREEZE_JUMP, 1f, 1.4f);
            var text = Component.text("[줄행랑 궤짝] ", GOLD).append(Component.text("다리 달린 궤짝이 튀어나와 달아납니다! 때릴 때마다 골드를 흘립니다.", NamedTextColor.WHITE));
            for (var p : at.getNearbyPlayers(SEE)) p.sendMessage(text);
        }

        @SuppressWarnings("UnstableApiUsage")
        private ItemDisplay part(String name) {
            var item = ItemStack.of(Material.PAPER);
            item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg", "chest/runaway_" + name));
            var d = pig.getWorld().spawn(pig.getLocation().setRotation(0, 0), ItemDisplay.class, e -> {
                e.setItemStack(item);
                e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                e.setPersistent(false);
                e.setViewRange(1.5f);
                e.setInterpolationDuration(STEP);
            });
            pig.addPassenger(d);
            return d;
        }

        private void name() {
            label.text(Component.text("줄행랑 궤짝", GOLD).append(Component.newline())
                    .append(Component.text("|".repeat(need - taken), NamedTextColor.RED)).append(Component.text("|".repeat(taken), NamedTextColor.DARK_GRAY)));
        }

        @Override
        public void run() {
            age += STEP;
            if (!pig.isValid()) {
                remove();
                return;
            }
            if (over >= 0) {
                pose(0);
                if ((over += STEP) > OPEN) {
                    pig.getWorld().spawnParticle(Particle.POOF, pig.getLocation().add(0, 0.5, 0), 25, 0.5, 0.4, 0.5, 0.04);
                    remove();
                }
                return;
            }
            var near = pig.getLocation().getNearbyPlayers(GONE, p -> p.getGameMode() != GameMode.SPECTATOR && !p.isDead());
            if (near.isEmpty() || age >= plugin.dungeonConfig().runaway().seconds() * 20) {
                escape(near);
                return;
            }
            if (stunned > 0) stunned -= STEP;
            else if (age % 8 == 0 || !pig.getPathfinder().hasPath()) flee(near);
            boolean moving = stunned <= 0 && pig.getPathfinder().hasPath();
            pose(moving ? 1 : 0);
            if (moving && age % 6 == 0) {
                pig.getWorld().playSound(pig.getLocation(), Sound.BLOCK_WOOD_STEP, 0.8f, 1.5f);
                pig.getWorld().spawnParticle(Particle.WAX_ON, pig.getLocation().add(0, 0.8, 0), 2, 0.3, 0.3, 0.3, 0);
            }
        }

        /** 둘러본 자리 가운데 사람에게서 가장 먼 곳으로. 태어난 자리에서 너무 멀리 가지는 않는다 */
        private void flee(Collection<Player> near) {
            var rnd = ThreadLocalRandom.current();
            var here = pig.getLocation();
            var spots = new TreeMap<Double, Location>(Comparator.reverseOrder());
            for (int i = 0; i < 10; i++) {
                double a = rnd.nextDouble(Math.PI * 2), r = rnd.nextDouble(6, 11);
                var at = Fields.stand(here.getWorld(), (int) Math.floor(here.getX() + Math.cos(a) * r), (int) Math.floor(here.getZ() + Math.sin(a) * r));
                if (at == null || Math.abs(at.getY() - here.getY()) > 5 || plugin.fields().quiet(at)) continue;
                double danger = near.stream().mapToDouble(p -> Math.min(p.getLocation().distance(at), p.getLocation().distance(here.clone().add(at).multiply(0.5)) * 1.5)).min().orElse(0);
                spots.put(danger - Math.max(0, at.distance(home) - LEASH) * 2, at);
            }
            for (var at : spots.values()) if (pig.getPathfinder().moveTo(at, 1)) return;
        }

        void hit(Player p) {
            if (over >= 0 || age - last.getOrDefault(p.getUniqueId(), -HIT_GAP) < HIT_GAP) return;
            var profile = plugin.profiles().get(p);
            if (profile == null) return;
            last.put(p.getUniqueId(), age);
            hits.merge(p.getUniqueId(), 1, Integer::sum);
            taken++;
            gape = 6;
            var at = pig.getLocation();
            long gold = Math.max(1, Math.round(pool * (1 - LEFT) / need));
            profile.addGold(gold);
            Combat.rise(plugin, at.clone().add(0, 1.6, 0), Component.text("+" + gold + "G", GOLD));
            coins(at, 10);
            at.getWorld().playSound(at, Sound.BLOCK_CHEST_LOCKED, 1f, 1.5f);
            p.playSound(at, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 0.8f + 0.8f * taken / need);
            name();
            if (taken >= need) burst(at);
            else if (taken % 3 == 0) { // 세 번 맞을 때마다 발이 꼬인다
                stunned = 14;
                pig.getPathfinder().stopPathfinding();
                at.getWorld().playSound(at, Sound.ENTITY_ARMADILLO_ROLL, 1f, 1.4f);
            }
        }

        /** 뚜껑이 활짝 열리고, 때린 사람마다 때린 만큼의 골드와 물건 하나를 받는다 */
        private void burst(Location at) {
            over = 0;
            label.remove();
            pig.getPathfinder().stopPathfinding();
            var w = at.getWorld();
            coins(at, 60);
            w.spawnParticle(Particle.WAX_ON, at.clone().add(0, 1, 0), 30, 0.7, 0.6, 0.7, 0);
            w.playSound(at, Sound.BLOCK_ENDER_CHEST_OPEN, 1.4f, 0.8f);
            w.playSound(at, Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.5f);
            hits.forEach((id, n) -> {
                var p = Bukkit.getPlayer(id);
                var profile = p == null ? null : plugin.profiles().get(p);
                if (profile == null) return;
                long gold = Math.max(1, Math.round(pool * LEFT * n / need));
                profile.addGold(gold);
                var got = Mobs.rollDrops(plugin, p, prize());
                p.sendMessage(Component.text("[줄행랑 궤짝] ", GOLD).append(Component.text("궤짝이 활짝 열렸습니다: " + gold + "G" + (got.isEmpty() ? "" : ", " + String.join(", ", got)), NamedTextColor.WHITE)));
            });
        }

        /** 그 사냥터의 드롭표에서 하나. 잘 나오는 것이 여기서도 잘 나온다 */
        private List<Drop> prize() {
            if (field.drops().isEmpty()) return List.of();
            double roll = ThreadLocalRandom.current().nextDouble(field.drops().stream().mapToDouble(Drop::chance).sum());
            var pick = field.drops().getLast();
            for (var d : field.drops()) if ((roll -= d.chance()) < 0) { pick = d; break; }
            return List.of(new Drop(pick.item(), pick.grade(), pick.id(), pick.amount(), 1));
        }

        private void escape(Collection<Player> near) {
            var at = pig.getLocation();
            at.getWorld().spawnParticle(Particle.POOF, at.clone().add(0, 0.5, 0), 30, 0.5, 0.4, 0.5, 0.05);
            at.getWorld().playSound(at, Sound.BLOCK_ENDER_CHEST_CLOSE, 1.2f, 1.4f);
            for (var p : near) p.sendMessage(Component.text("[줄행랑 궤짝] ", GOLD).append(Component.text("궤짝이 땅속으로 숨어 버렸습니다.", NamedTextColor.GRAY)));
            remove();
        }

        private void coins(Location at, int n) {
            at.getWorld().spawnParticle(Particle.ITEM, at.clone().add(0, 1.1, 0), n, 0.2, 0.2, 0.2, 0.16, ItemStack.of(Material.GOLD_NUGGET));
        }

        /** 네 조각을 제자리에 놓는다. 조각은 돼지에 타고 있어 앉은 높이만큼 내리고, 도는 것은 모양으로 한다 */
        private void pose(float run) {
            var turn = new Quaternionf().rotateY((float) Math.toRadians(-pig.getBodyYaw()));
            float beat = (float) Math.sin(age * 0.9) * run, seat = (float) (base.getY() - pig.getY());
            float bob = Math.abs(beat) * 1.6f, open = over >= 0 ? 105 : gape > 0 ? 45 : 8 + 8 * beat;
            if (gape > 0) gape -= STEP;
            put(base, turn, seat, 0, HINGE + bob, -BACK, 0);
            put(lid, turn, seat, 0, HINGE + bob, -BACK, -open);
            put(left, turn, seat, STRIDE, HIP + bob, 0, 55 * beat);
            put(right, turn, seat, -STRIDE, HIP + bob, 0, -55 * beat);
        }

        private void put(ItemDisplay d, Quaternionf turn, float seat, float x, float y, float z, float swing) {
            var at = turn.transform(new Vector3f(x * PX, y * PX, z * PX)).sub(0, seat, 0);
            var to = new Transformation(at, new Quaternionf(turn).rotateX((float) Math.toRadians(swing)), new Vector3f(SCALE), new Quaternionf());
            if (to.equals(shown.put(d, to))) return; // 같은 모양을 다시 보내면 바로 앞의 움직임이 처음부터 되풀이된다
            d.setInterpolationDelay(0);
            d.setTransformation(to);
        }

        void remove() {
            cancel();
            live.remove(pig.getUniqueId());
            for (var e : List.of(base, lid, left, right, label, pig)) e.remove();
        }
    }

    /** 다 맞았을 때 한꺼번에 쏟는 몫. 나머지는 맞을 때마다 나눠 흘린다 */
    private static final double LEFT = 0.4;
}
